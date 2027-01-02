package com.sasa.box.kernel.security

import com.google.gson.JsonParser
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * `.sasap` / `.zip` 插件包的 Ed25519 签名规范与校验实现。
 *
 * ## 规范化摘要（canonical digest）
 * 对 zip 内所有文件条目（排除目录与根目录 `SIGNATURE`）按路径的 UTF-8 字节序升序排列，
 * 依次向 SHA-256 输入：
 * ```
 * path_utf8 || 0x00 || uint64_be(content_length) || content_bytes
 * ```
 * 最后得到 32 字节摘要 `payload`。Ed25519 直接对 `payload` 签名（不做 Ed25519ph，也不再加盐）。
 *
 * ## SIGNATURE 文件
 * 包根目录下的 `SIGNATURE` 为 UTF-8 JSON：
 * ```json
 * {
 *   "algorithm": "ed25519",
 *   "pubkeyId": "618343aac77a05df",
 *   "publicKey": "<SPKI DER 的 Base64>",
 *   "signature": "<64 字节 Ed25519 签名的 Base64>"
 * }
 * ```
 * `pubkeyId` 为 `SHA-256(SPKI DER)` 十六进制前 16 位（小写）。
 *
 * 校验库：BouncyCastle lightweight API（`bcprov-jdk18on`），兼容 minSdk 24（系统 Ed25519 需 API 33+）。
 */
object PluginSignature {

    const val SIGNATURE_ENTRY = "SIGNATURE"
    const val ALGORITHM = "ed25519"
    const val PUBKEY_ID_LENGTH = 16
    private const val MAX_SIGNATURE_BYTES = 64 * 1024
    private const val MAX_ENTRY_BYTES = 64L * 1024 * 1024

    data class Envelope(
        val algorithm: String,
        val pubkeyId: String,
        /** SPKI DER 的 Base64（即 PEM `PUBLIC KEY` 主体去掉换行）。 */
        val publicKeyDerBase64: String,
        /** 64 字节 Ed25519 签名的 Base64。 */
        val signatureBase64: String,
    )

    sealed class VerifyResult {
        abstract val pubkeyId: String?

        /** 包内没有 SIGNATURE 文件：未签名，允许安装但需要风险提示。 */
        data object Unsigned : VerifyResult() {
            override val pubkeyId: String? = null
        }

        /** 签名有效。 */
        data class Verified(
            override val pubkeyId: String,
            val publicKeyDerBase64: String,
            val signatureBase64: String,
        ) : VerifyResult()

        /** 签名存在且格式正确，但密码学校验失败或公钥/指纹不一致。 */
        data class Invalid(
            override val pubkeyId: String?,
            val reason: String,
        ) : VerifyResult()

        /** SIGNATURE 文件格式损坏（JSON/字段/Base64 非法）。 */
        data class Malformed(val reason: String) : VerifyResult() {
            override val pubkeyId: String? = null
        }

        val isVerified: Boolean get() = this is Verified

        val displayStatus: String
            get() = when (this) {
                Unsigned -> com.sasa.box.kernel.plugin.KernelStrings.text("未签名", "Unsigned")
                is Verified -> com.sasa.box.kernel.plugin.KernelStrings.text(
                    "已签名（$pubkeyId）",
                    "Signed ($pubkeyId)",
                )
                is Invalid -> com.sasa.box.kernel.plugin.KernelStrings.text(
                    "签名无效：$reason",
                    "Invalid signature: $reason",
                )
                is Malformed -> com.sasa.box.kernel.plugin.KernelStrings.text(
                    "签名格式错误：$reason",
                    "Malformed signature: $reason",
                )
            }
    }

    /** 读取包根目录 SIGNATURE 原始文本；不存在返回 null。 */
    fun readSignatureText(packageFile: File): String? {
        ZipFile(packageFile).use { zf ->
            val entry = zf.getEntry(SIGNATURE_ENTRY) ?: return null
            if (entry.isDirectory) return null
            if (entry.size > MAX_SIGNATURE_BYTES) {
                throw IllegalArgumentException("SIGNATURE 文件过大")
            }
            zf.getInputStream(entry).use { input ->
                val bytes = input.readAtMost(MAX_SIGNATURE_BYTES + 1L)
                if (bytes.size > MAX_SIGNATURE_BYTES) {
                    throw IllegalArgumentException("SIGNATURE 文件过大")
                }
                return bytes.toString(Charsets.UTF_8)
            }
        }
    }

    fun parseEnvelope(text: String): Envelope {
        val root = JsonParser.parseString(text)
        if (!root.isJsonObject) throw IllegalArgumentException("SIGNATURE 必须是 JSON 对象")
        val obj = root.asJsonObject
        fun required(name: String): String = obj.get(name)
            ?.takeIf { it.isJsonPrimitive }
            ?.asString
            ?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("SIGNATURE 缺少字段：$name")
        return Envelope(
            algorithm = required("algorithm").lowercase(),
            pubkeyId = required("pubkeyId").lowercase(),
            publicKeyDerBase64 = required("publicKey"),
            signatureBase64 = required("signature"),
        )
    }

    /**
     * 返回第一个重复的文件条目名；没有重复返回 null。
     * 校验与解压必须对同一份条目集合达成共识，重复条目会制造「验签内容≠安装内容」的分歧。
     */
    fun firstDuplicateEntry(packageFile: File): String? {
        ZipFile(packageFile).use { zf ->
            val seen = HashSet<String>()
            val entries = zf.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                if (!seen.add(entry.name)) return entry.name
            }
        }
        return null
    }

    /**
     * 计算规范化摘要。
     *
     * 注意：与 `tools/sign-sasap` 的 Python 实现必须逐字节一致（路径排序、NUL、uint64 大端长度）。
     */
    fun canonicalDigest(packageFile: File): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        ZipFile(packageFile).use { zf ->
            val allEntries = zf.entries().asSequence()
                .filter { !it.isDirectory }
                .toList()
            val seenNames = HashSet<String>()
            allEntries.forEach { entry ->
                if (!seenNames.add(entry.name)) {
                    throw IllegalArgumentException("zip 包含重复条目：${entry.name}")
                }
            }
            val entries = allEntries
                .filter { it.name != SIGNATURE_ENTRY }
                .sortedWith { a, b -> compareUtf8(a.name, b.name) }
            entries.forEach { entry ->
                md.update(entry.name.toByteArray(Charsets.UTF_8))
                md.update(0.toByte())
                val size = entry.size
                if (size < 0) {
                    val bytes = zf.getInputStream(entry).use { it.readBytes() }
                    updateLength(md, bytes.size.toLong())
                    md.update(bytes)
                } else {
                    if (size > MAX_ENTRY_BYTES) {
                        throw IllegalArgumentException("zip 条目过大：${entry.name}")
                    }
                    updateLength(md, size)
                    var count = 0L
                    zf.getInputStream(entry).use { input ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val n = input.read(buffer)
                            if (n <= 0) break
                            count += n
                            md.update(buffer, 0, n)
                        }
                    }
                    if (count != size) {
                        throw IllegalArgumentException("zip 条目长度不一致：${entry.name}")
                    }
                }
            }
        }
        return md.digest()
    }

    /** 校验整个插件包。 */
    fun verifyPackage(packageFile: File): VerifyResult {
        val duplicate = try {
            firstDuplicateEntry(packageFile)
        } catch (e: Throwable) {
            return VerifyResult.Malformed("读取 zip 失败：${e.message ?: e.javaClass.simpleName}")
        }
        if (duplicate != null) {
            return VerifyResult.Malformed("zip 包含重复条目：$duplicate")
        }
        val text = try {
            readSignatureText(packageFile)
        } catch (e: Throwable) {
            return VerifyResult.Malformed("读取 SIGNATURE 失败：${e.message ?: e.javaClass.simpleName}")
        } ?: return VerifyResult.Unsigned

        val envelope = try {
            parseEnvelope(text)
        } catch (e: Throwable) {
            return VerifyResult.Malformed("解析 SIGNATURE 失败：${e.message ?: e.javaClass.simpleName}")
        }
        val digest = try {
            canonicalDigest(packageFile)
        } catch (e: Throwable) {
            return VerifyResult.Malformed("计算规范化摘要失败：${e.message ?: e.javaClass.simpleName}")
        }
        return verifyDigest(digest, envelope)
    }

    /** 用给定摘要与签名信封做验证（单测/复用）。 */
    fun verifyDigest(payload: ByteArray, envelope: Envelope): VerifyResult {
        if (envelope.algorithm != ALGORITHM) {
            return VerifyResult.Malformed("不支持的签名算法：${envelope.algorithm}")
        }
        val der = try {
            envelope.publicKeyDerBase64.decodeBase64()?.toByteArray()
                ?: return VerifyResult.Malformed("publicKey 不是合法 Base64")
        } catch (e: Throwable) {
            return VerifyResult.Malformed("publicKey 不是合法 Base64")
        }
        // pubkeyId 是信任库里的公钥标识，允许在密钥轮换时保持不变（TOFU 会检测同 id 换钥并二次确认）；
        // 默认签名工具仍取公钥指纹前 16 位。
        if (!Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}").matches(envelope.pubkeyId)) {
            return VerifyResult.Malformed("pubkeyId 格式非法：${envelope.pubkeyId}")
        }
        val pubkeyId = envelope.pubkeyId.lowercase()
        val raw = try {
            SubjectPublicKeyInfo.getInstance(der).publicKeyData.bytes
        } catch (e: Throwable) {
            return VerifyResult.Invalid(pubkeyId, "publicKey 不是合法 SPKI DER")
        }
        if (raw.size != 32) {
            return VerifyResult.Invalid(pubkeyId, "publicKey 不是 Ed25519 公钥（长度 ${raw.size}）")
        }
        val signature = try {
            envelope.signatureBase64.decodeBase64()?.toByteArray()
                ?: return VerifyResult.Malformed("signature 不是合法 Base64")
        } catch (e: Throwable) {
            return VerifyResult.Malformed("signature 不是合法 Base64")
        }
        val verifier = Ed25519Signer()
        verifier.init(false, Ed25519PublicKeyParameters(raw, 0))
        verifier.update(payload, 0, payload.size)
        val ok = runCatching { verifier.verifySignature(signature) }.getOrDefault(false)
        return if (ok) {
            VerifyResult.Verified(
                pubkeyId = pubkeyId,
                publicKeyDerBase64 = envelope.publicKeyDerBase64,
                signatureBase64 = envelope.signatureBase64,
            )
        } else {
            VerifyResult.Invalid(pubkeyId, "Ed25519 签名校验失败（包内容可能被篡改）")
        }
    }

    /** 公钥指纹：`SHA-256(SPKI DER)` 十六进制前 16 位。 */
    fun keyIdFromPublicKeyDer(der: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(der)
        return digest.joinToString("") { "%02x".format(it) }.take(PUBKEY_ID_LENGTH)
    }

    fun encodePublicKeyDer(der: ByteArray): String = der.toByteString().base64()

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun updateLength(md: MessageDigest, length: Long) {
        val bytes = ByteArray(8)
        var v = length
        for (i in 7 downTo 0) {
            bytes[i] = (v and 0xffL).toByte()
            v = v ushr 8
        }
        md.update(bytes)
    }

    private fun compareUtf8(a: String, b: String): Int {
        val ba = a.toByteArray(Charsets.UTF_8)
        val bb = b.toByteArray(Charsets.UTF_8)
        val common = minOf(ba.size, bb.size)
        for (i in 0 until common) {
            val x = ba[i].toInt() and 0xff
            val y = bb[i].toInt() and 0xff
            if (x != y) return x - y
        }
        return ba.size - bb.size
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
}
