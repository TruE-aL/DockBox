package com.sasa.box.kernel.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 文本加解密抽象，便于 JVM 单测注入软件密钥（生产环境使用 [SecretBox] 的 AndroidKeyStore 实现）。 */
interface TextCipher {
    fun encrypt(plaintext: String): String?
    fun decrypt(ciphertext: String): String?
    fun isEncrypted(text: String): Boolean
}

/** AES/GCM 信封编解码（纯 JCA，可在 JVM 单测中直接用 SecretKeySpec）。 */
class AesGcmCipher(private val key: SecretKey) : TextCipher {

    override fun encrypt(plaintext: String): String? = runCatching {
        val iv = ByteArray(IV_LENGTH).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        PREFIX + iv.toByteString().base64() + ":" + ciphertext.toByteString().base64()
    }.getOrNull()

    override fun decrypt(ciphertext: String): String? {
        if (!ciphertext.startsWith(PREFIX)) return null
        return runCatching {
            val parts = ciphertext.removePrefix(PREFIX).split(':')
            if (parts.size != 2) return null
            val iv = parts[0].decodeBase64()?.toByteArray() ?: return null
            val data = parts[1].decodeBase64()?.toByteArray() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        }.getOrNull()
    }

    override fun isEncrypted(text: String): Boolean = text.startsWith(PREFIX)

    companion object {
        const val PREFIX = "dbx1:"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_LENGTH = 12
        private const val TAG_BITS = 128

        /** 软件密钥（仅单测/调试用；生产必须用 AndroidKeyStore）。 */
        fun withRawKey(keyBytes: ByteArray): AesGcmCipher =
            AesGcmCipher(SecretKeySpec(keyBytes, "AES"))

        fun isEncryptedEnvelope(text: String): Boolean = text.startsWith(PREFIX)
    }
}

/**
 * AndroidKeyStore AES/GCM 主密钥封装。
 *
 * 主密钥别名 `dockbox_master_key_v1` 不可导出；Cookie、登录态与敏感源配置使用该密钥加密落盘。
 */
object SecretBox : TextCipher {

    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "dockbox_master_key_v1"

    @Volatile
    private var cached: AesGcmCipher? = null

    private fun cipher(): AesGcmCipher {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            val key = (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
                ?: generateKey()
            return AesGcmCipher(key).also { cached = it }
        }
    }

    private fun generateKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    override fun encrypt(plaintext: String): String? =
        runCatching { cipher().encrypt(plaintext) }.getOrNull()

    override fun decrypt(ciphertext: String): String? =
        runCatching { cipher().decrypt(ciphertext) }.getOrNull()

    override fun isEncrypted(text: String): Boolean = AesGcmCipher.isEncryptedEnvelope(text)
}

/**
 * 加密文本文件：读取旧明文时自动加密写回并清除明文；加密失败保留明文并记日志，避免丢失登录态。
 *
 * 读写都经过 [cipher]，可用于 Cookie / Venera 数据 / 源配置等文件。
 * 加密失败降级明文会登记到 [EncryptionHealth]，设置页可见并可重试加密。
 */
class EncryptedTextFile(
    private val file: File,
    private val cipher: TextCipher = SecretBox,
    private val logger: (String) -> Unit = {},
) {

    @Synchronized
    fun read(): String? {
        if (!file.isFile) return null
        val text = runCatching { file.readText() }.getOrNull() ?: return null
        if (cipher.isEncrypted(text)) {
            val decrypted = cipher.decrypt(text)
            if (decrypted == null) {
                logger("解密失败（保留密文）：${file.name}")
            }
            return decrypted
        }
        // 旧明文：尝试原地加密迁移；失败保留明文不影响登录态，但登记健康状态
        val encrypted = cipher.encrypt(text)
        if (encrypted != null) {
            runCatching { writeAtomically(encrypted) }
                .onSuccess {
                    logger("已加密迁移：${file.name}")
                    EncryptionHealth.clear(file)
                }
                .onFailure { error ->
                    logger("加密迁移写盘失败（保留明文）：${file.name} ${error.message}")
                    EncryptionHealth.recordFallback(
                        file,
                        "加密迁移写盘失败：${error.message ?: error.javaClass.simpleName}",
                        ::retryEncrypt,
                    )
                }
        } else {
            logger("加密迁移失败（保留明文）：${file.name}")
            EncryptionHealth.recordFallback(file, "加密失败", ::retryEncrypt)
        }
        return text
    }

    @Synchronized
    fun write(plaintext: String) {
        val encrypted = cipher.encrypt(plaintext)
        if (encrypted != null) {
            runCatching { writeAtomically(encrypted) }
                .onSuccess { EncryptionHealth.clear(file) }
                .onFailure { error ->
                    logger("加密写盘失败，降级明文：${file.name} ${error.message}")
                    EncryptionHealth.recordFallback(
                        file,
                        "加密写盘失败：${error.message ?: error.javaClass.simpleName}",
                        ::retryEncrypt,
                    )
                    runCatching { writeAtomically(plaintext) }
                }
        } else {
            logger("加密失败，降级明文：${file.name}")
            EncryptionHealth.recordFallback(file, "加密失败", ::retryEncrypt)
            runCatching { writeAtomically(plaintext) }
        }
    }

    /** 重试把当前文件加密落盘；成功后从 [EncryptionHealth] 移除，失败保留并更新原因。 */
    @Synchronized
    fun retryEncrypt(): Boolean {
        if (!file.isFile) {
            EncryptionHealth.clear(file)
            return true
        }
        val text = runCatching { file.readText() }.getOrNull() ?: return false
        if (cipher.isEncrypted(text)) {
            EncryptionHealth.clear(file)
            return true
        }
        val encrypted = cipher.encrypt(text)
        if (encrypted == null) {
            logger("重试加密失败：${file.name}")
            EncryptionHealth.recordFallback(file, "加密失败", ::retryEncrypt)
            return false
        }
        return runCatching {
            writeAtomically(encrypted)
            EncryptionHealth.clear(file)
            logger("重试加密成功：${file.name}")
            true
        }.getOrElse { error ->
            logger("重试加密写盘失败：${file.name} ${error.message}")
            EncryptionHealth.recordFallback(
                file,
                "重试写盘失败：${error.message ?: error.javaClass.simpleName}",
                ::retryEncrypt,
            )
            false
        }
    }

    private fun writeAtomically(text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.writeText(text)
            tmp.delete()
        }
    }
}
