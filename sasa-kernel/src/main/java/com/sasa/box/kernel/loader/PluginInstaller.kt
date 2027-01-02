package com.sasa.box.kernel.loader

import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.security.PluginSignature
import java.io.File
import java.util.zip.ZipFile

/**
 * 插件安装器：把下载好的包解压、校验、落到插件目录。
 *
 * 支持的包格式：
 * - `.sasap` / `.zip`：zip 包，内含 plugin.json + plugin.apk / classes.dex（+ res/）
 * - 不再支持裸 `.dex` 或完整 `.apk`（外部导入统一走 `.sasap` / `.zip`）
 *
 * 安装流程：
 * ```
 * 下载到临时文件 → 校验 sha256 → 解压到临时目录
 *   → 读 plugin.json → 校验清单 → 校验 minKernel
 *   → 原子移动到 plugins/<id>/ → 完成
 * ```
 * 任何一步失败都会清理临时文件，不会留下半个插件。
 */
class PluginInstaller(
    private val pluginRoot: File,
    private val logger: (String) -> Unit = {},
) {

    private val gson = PluginManifest.gson()

    /** 安装结果 */
    data class Result(
        val pluginId: String,
        val version: String,
        val dir: String,
    )

    /** 清单 + 签名校验结果（安全 L0 确认页与 TOFU 展示用）。 */
    data class Inspection(
        val manifest: PluginManifest,
        val signature: PluginSignature.VerifyResult,
    )

    /**
     * 只读取包内清单并校验，不落盘到插件目录（安全 L0 安装确认页用）。
     */
    fun inspect(packageFile: File): PluginManifest = inspectDetailed(packageFile).manifest

    /** 读取清单、校验清单与包签名。签名损坏/篡改会直接抛 [InstallError]；未签名允许但返回 Unsigned。 */
    fun inspectDetailed(packageFile: File): Inspection {
        if (!packageFile.isFile) throw InstallError("安装包不存在：${packageFile.absolutePath}")
        if (packageFile.length() > MAX_PACKAGE_BYTES) {
            throw InstallError("安装包超过大小上限（${MAX_PACKAGE_BYTES / 1024 / 1024}MB）")
        }
        val extension = packageFile.extension.lowercase()
        if (extension != "zip" && extension != "sasap") {
            throw InstallError("只支持 .sasap 或 .zip 插件包（包内需包含 plugin.json）")
        }
        val duplicate = runCatching { PluginSignature.firstDuplicateEntry(packageFile) }
            .getOrElse { throw InstallError("读取压缩包失败：${it.message ?: it.javaClass.simpleName}") }
        if (duplicate != null) {
            throw InstallError("压缩包包含重复条目：$duplicate")
        }
        val manifestText = ZipFile(packageFile).use { zf ->
            val entry = zf.getEntry(DexPluginLoader.MANIFEST_NAME)
                ?: throw InstallError("安装包内缺少 ${DexPluginLoader.MANIFEST_NAME}")
            if (entry.size > MAX_MANIFEST_BYTES) {
                throw InstallError("plugin.json 超过大小上限")
            }
            zf.getInputStream(entry).use { input ->
                val bytes = input.readAtMost(MAX_MANIFEST_BYTES + 1L)
                if (bytes.size.toLong() > MAX_MANIFEST_BYTES) {
                    throw InstallError("plugin.json 超过大小上限")
                }
                bytes.toString(Charsets.UTF_8)
            }
        }
        val manifest = runCatching {
            gson.fromJson(manifestText, PluginManifest::class.java)
        }.getOrNull() ?: throw InstallError("plugin.json 格式错误")
        val errors = manifest.validate()
        if (errors.isNotEmpty()) {
            throw InstallError("插件清单不合规：${errors.joinToString("；")}")
        }
        val signature = PluginSignature.verifyPackage(packageFile)
        when (signature) {
            is PluginSignature.VerifyResult.Invalid ->
                throw InstallError("签名校验失败：${signature.reason}")
            is PluginSignature.VerifyResult.Malformed ->
                throw InstallError("签名格式错误：${signature.reason}")
            else -> Unit
        }
        val declaredKey = manifest.pubkeyId?.trim()?.takeIf { it.isNotEmpty() }
        if (declaredKey != null) {
            when (signature) {
                is PluginSignature.VerifyResult.Verified -> if (!declaredKey.equals(signature.pubkeyId, ignoreCase = true)) {
                    throw InstallError(
                        "清单 pubkeyId=$declaredKey 与签名公钥指纹 ${signature.pubkeyId} 不一致",
                    )
                }
                else -> throw InstallError("清单声明了 pubkeyId=$declaredKey，但包内没有有效签名")
            }
        }
        return Inspection(manifest, signature)
    }

    /** 升级前备份旧插件目录（位于插件根目录下的隐藏目录，scan 会跳过）。 */
    fun backup(pluginId: String): File? {
        val dir = File(pluginRoot, sanitize(pluginId))
        if (!dir.isDirectory) return null
        val backup = File(pluginRoot, ".backup-${sanitize(pluginId)}-${System.currentTimeMillis()}")
        dir.walkTopDown().forEach { runCatching { it.setWritable(true) } }
        dir.copyRecursively(backup, overwrite = true)
        logger("已备份旧插件 ${pluginId} → ${backup.name}")
        return backup
    }

    /** 升级失败时把备份恢复到插件目录。 */
    fun restoreBackup(pluginId: String, backup: File): Boolean {
        val target = File(pluginRoot, sanitize(pluginId))
        return runCatching {
            if (target.exists()) {
                target.walkTopDown().forEach { runCatching { it.setWritable(true) } }
                target.deleteRecursively()
            }
            backup.copyRecursively(target, overwrite = true)
            logger("已恢复旧插件 ${pluginId} ← ${backup.name}")
            true
        }.getOrElse {
            logger("恢复旧插件 ${pluginId} 失败：${it.message}")
            false
        }
    }

    fun deleteBackup(backup: File?) {
        if (backup == null) return
        runCatching {
            backup.walkTopDown().forEach { runCatching { it.setWritable(true) } }
            backup.deleteRecursively()
        }
    }

    /**
     * 安装一个已下载好的包文件。
     *
     * @param packageFile 下载好的 `.sasap` / `.zip`
     * @param expectedSha256 期望的 sha256，为 null 时跳过校验（仅用于本地调试）
     * @param overrideId 覆盖清单里的 id（一般不用）
     * @param allowOverwrite 是否允许覆盖同 id 的已安装目录
     * @throws InstallError 任何一步失败
     */
    fun install(
        packageFile: File,
        expectedSha256: String? = null,
        overrideId: String? = null,
        allowOverwrite: Boolean = true,
    ): Result {
        if (!packageFile.isFile) throw InstallError("安装包不存在：${packageFile.absolutePath}")

        // 1. 完整性校验
        if (expectedSha256 != null) {
            val actual = DexPluginLoader.sha256(packageFile)
            if (!actual.equals(expectedSha256, ignoreCase = true)) {
                throw InstallError("安装包校验失败：期望 $expectedSha256，实际 $actual")
            }
        }
        // 1.5 清单 + 签名校验（安装阶段再验一次，防止 prepare 后包被替换）
        val inspection = inspectDetailed(packageFile)

        val staging = File(pluginRoot, ".staging-${System.currentTimeMillis()}")
        staging.mkdirs()

        try {
            // 2. 解包：只接受 .sasap / .zip
            when (packageFile.extension.lowercase()) {
                "zip", "sasap" -> unzip(packageFile, staging)
                else -> throw InstallError("只支持 .sasap 或 .zip 插件包（包内需包含 plugin.json）")
            }

            // 3. 清单已在 inspectDetailed 中校验
            val manifestFile = File(staging, DexPluginLoader.MANIFEST_NAME)
            if (!manifestFile.isFile) {
                throw InstallError("安装包内缺少 ${DexPluginLoader.MANIFEST_NAME}")
            }
            val manifest = inspection.manifest

            val pluginId = overrideId ?: manifest.id
            val target = File(pluginRoot, sanitize(pluginId))

            // 4. 原子替换：先删旧的，再移动新的
            if (target.exists()) {
                if (!allowOverwrite) {
                    throw InstallError("插件 ${manifest.id} 已安装；外部导入不会覆盖现有版本")
                }
                logger("覆盖安装 ${manifest.id} v${manifest.version}")
                target.deleteRecursively()
            }
            if (!staging.renameTo(target)) {
                // rename 失败时退化为复制
                staging.copyRecursively(target, overwrite = true)
                staging.deleteRecursively()
            }

            logger("已安装 ${manifest.id} v${manifest.version} → ${target.absolutePath}")
            return Result(pluginId, manifest.version, target.absolutePath)
        } catch (e: InstallError) {
            staging.deleteRecursively()
            throw e
        } catch (e: Throwable) {
            staging.deleteRecursively()
            throw InstallError("安装失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** 卸载：删除插件目录 */
    fun uninstall(pluginId: String): Boolean {
        val dir = File(pluginRoot, sanitize(pluginId))
        if (!dir.exists()) return false
        // 目录可能被 setReadOnly，先恢复可写
        dir.walkTopDown().forEach { runCatching { it.setWritable(true) } }
        return dir.deleteRecursively()
    }

    // ────────────────────────────────────────────────

    private fun unzip(zip: File, dest: File) {
        var totalUncompressed = 0L
        var entryCount = 0
        val seenPaths = HashSet<String>()
        ZipFile(zip).use { zf ->
            val entries = zf.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                entryCount++
                if (entryCount > MAX_ENTRY_COUNT) {
                    throw InstallError("压缩包条目数超过上限（$MAX_ENTRY_COUNT）")
                }
                // 防 zip slip，并规范化路径以识别 "plugin.json" 与 "./plugin.json" 这类重复目标
                val rawName = entry.name.replace('\\', '/')
                if (rawName.startsWith("/")) {
                    throw InstallError("非法路径：${entry.name}")
                }
                val segments = rawName.split('/')
                if (segments.any { it == ".." }) {
                    throw InstallError("非法路径：${entry.name}")
                }
                val normalized = segments
                    .filter { it.isNotEmpty() && it != "." }
                    .joinToString("/")
                if (normalized.isEmpty()) {
                    if (entry.isDirectory) continue
                    throw InstallError("非法路径：${entry.name}")
                }
                if (!seenPaths.add(normalized)) {
                    throw InstallError("压缩包包含重复条目：${entry.name}")
                }
                val out = File(dest, normalized)
                if (entry.isDirectory) {
                    out.mkdirs()
                    continue
                }
                if (entry.size > MAX_ENTRY_BYTES) {
                    throw InstallError("压缩包内文件过大：${entry.name}")
                }
                out.parentFile?.mkdirs()
                var entryBytes = 0L
                zf.getInputStream(entry).use { input ->
                    out.outputStream().use { output ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val n = input.read(buffer)
                            if (n <= 0) break
                            entryBytes += n
                            totalUncompressed += n
                            if (entryBytes > MAX_ENTRY_BYTES) {
                                throw InstallError("压缩包内文件过大：${entry.name}")
                            }
                            if (totalUncompressed > MAX_TOTAL_BYTES) {
                                throw InstallError("压缩包解压后总大小超过上限（${MAX_TOTAL_BYTES / 1024 / 1024}MB）")
                            }
                            output.write(buffer, 0, n)
                        }
                    }
                }
            }
        }
    }

    private fun java.io.InputStream.readAtMost(limit: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var read = 0L
        while (read < limit) {
            val n = read(buffer, 0, minOf(buffer.size.toLong(), limit - read).toInt())
            if (n <= 0) break
            out.write(buffer, 0, n)
            read += n
        }
        return out.toByteArray()
    }

    private fun sanitize(id: String): String =
        id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    class InstallError(message: String) : Exception(message)

    companion object {
        const val MAX_PACKAGE_BYTES = 256L * 1024 * 1024
        const val MAX_ENTRY_COUNT = 512
        const val MAX_ENTRY_BYTES = 64L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 128L * 1024 * 1024
        private const val MAX_MANIFEST_BYTES = 1024L * 1024L
    }
}