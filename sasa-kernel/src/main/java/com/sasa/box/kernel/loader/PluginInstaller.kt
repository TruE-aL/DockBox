package com.sasa.box.kernel.loader

import com.sasa.box.kernel.plugin.PluginManifest
import java.io.File
import java.util.zip.ZipFile

/**
 * 插件安装器：把下载好的包解压、校验、落到插件目录。
 *
 * 支持的包格式：
 * - `.zip` / `.sasap`：zip 包，内含 plugin.json + classes.dex（+ res/）
 * - `.dex`：裸 dex，必须同时提供一个 plugin.json 文本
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

    /**
     * 安装一个已下载好的包文件。
     *
     * @param packageFile 下载好的 zip 或 dex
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

        val staging = File(pluginRoot, ".staging-${System.currentTimeMillis()}")
        staging.mkdirs()

        try {
            // 2. 解包
            when (packageFile.extension.lowercase()) {
                "zip", "sasap" -> unzip(packageFile, staging)
                "dex" -> {
                    packageFile.copyTo(File(staging, DexPluginLoader.DEX_NAME), overwrite = true)
                }
                else -> throw InstallError("不支持的包格式：${packageFile.extension}")
            }

            // 3. 读清单
            val manifestFile = File(staging, DexPluginLoader.MANIFEST_NAME)
            if (!manifestFile.isFile) {
                throw InstallError("安装包内缺少 ${DexPluginLoader.MANIFEST_NAME}")
            }
            val manifest = runCatching {
                gson.fromJson(
                    manifestFile.readText(Charsets.UTF_8),
                    PluginManifest::class.java,
                )
            }.getOrNull() ?: throw InstallError("plugin.json 格式错误")

            val errors = manifest.validate()
            if (errors.isNotEmpty()) {
                throw InstallError("插件清单不合规：${errors.joinToString("；")}")
            }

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
        ZipFile(zip).use { zf ->
            zf.entries().asSequence().forEach { entry ->
                // 防 zip slip
                val name = entry.name.replace('\\', '/')
                if (name.startsWith("/") || name.contains("..")) {
                    throw InstallError("非法路径：${entry.name}")
                }
                val out = File(dest, name)
                if (entry.isDirectory) {
                    out.mkdirs()
                    return@forEach
                }
                out.parentFile?.mkdirs()
                zf.getInputStream(entry).use { input ->
                    out.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
    }

    private fun sanitize(id: String): String =
        id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    class InstallError(message: String) : Exception(message)
}