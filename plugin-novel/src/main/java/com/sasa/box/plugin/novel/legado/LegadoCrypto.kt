package com.sasa.box.plugin.novel.legado

import java.net.URLDecoder
import java.net.URL
import java.nio.charset.Charset
import java.security.Key
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.interfaces.RSAKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 纯 JVM 的 Base64 实现，兼容 Android Base64 flags（默认/NOWRAP/URL_SAFE/NO_PADDING）。 */
internal object LegadoBase64 {
    private const val STANDARD = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private const val URL_SAFE = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    const val DEFAULT = 0
    const val NO_PADDING = 1
    const val NO_WRAP = 2
    const val CRLF = 4
    const val URL_SAFE_FLAG = 8

    fun encode(bytes: ByteArray, flags: Int = NO_WRAP): String {
        val alphabet = if (flags and URL_SAFE_FLAG != 0) URL_SAFE else STANDARD
        val sb = StringBuilder((bytes.size + 2) / 3 * 4)
        val wrap = flags and NO_WRAP == 0
        val crlf = flags and CRLF != 0
        var lineLen = 0
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i++].toInt() and 0xFF
            val b1 = if (i < bytes.size) bytes[i++].toInt() and 0xFF else -1
            val b2 = if (i < bytes.size) bytes[i++].toInt() and 0xFF else -1
            sb.append(alphabet[b0 shr 2])
            val idx1 = (b0 and 0x03) shl 4 or (if (b1 >= 0) b1 shr 4 else 0)
            sb.append(alphabet[idx1 and 0x3F])
            if (b1 >= 0) {
                val idx2 = (b1 and 0x0F) shl 2 or (if (b2 >= 0) b2 shr 6 else 0)
                sb.append(alphabet[idx2 and 0x3F])
            } else if (flags and NO_PADDING == 0) {
                sb.append('=')
            }
            if (b2 >= 0) {
                sb.append(alphabet[b2 and 0x3F])
            } else if (flags and NO_PADDING == 0) {
                sb.append('=')
            }
            if (wrap && i < bytes.size) {
                // Android 的 NO_WRAP 未设置时每 76 字符换行
                lineLen += 4
                if (lineLen >= 76) {
                    sb.append(if (crlf) "\r\n" else "\n")
                    lineLen = 0
                }
            }
        }
        return sb.toString()
    }

    fun decode(str: String, flags: Int = DEFAULT): ByteArray {
        val alphabet = if (flags and URL_SAFE_FLAG != 0) URL_SAFE else STANDARD
        val reverse = IntArray(128) { -1 }
        for (i in alphabet.indices) reverse[alphabet[i].code] = i
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in str) {
            if (c == '=' || c == '\n' || c == '\r' || c == ' ' || c == '\t') continue
            val v = if (c.code < 128) reverse[c.code] else -1
            if (v < 0) continue
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }
}

internal object LegadoEncoding {
    private const val HEX = "0123456789abcdef"

    fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    fun fromHex(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0) { "Hex input must contain an even number of characters" }
        return ByteArray(clean.length / 2) { index ->
            clean.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    fun digest(algorithm: String, data: ByteArray): ByteArray =
        MessageDigest.getInstance(algorithm).digest(data)

    fun hmac(algorithm: String, key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance(algorithm)
        mac.init(SecretKeySpec(key, algorithm))
        return mac.doFinal(data)
    }

    /** Legado EncoderUtils.escape 的兼容实现。 */
    fun escape(src: String): String {
        val tmp = StringBuilder()
        for (char in src) {
            val charCode = char.code
            if (charCode in 48..57 || charCode in 65..90 || charCode in 97..122) {
                tmp.append(char)
                continue
            }
            val prefix = when {
                charCode < 16 -> "%0"
                charCode < 256 -> "%"
                else -> "%u"
            }
            tmp.append(prefix).append(charCode.toString(16))
        }
        return tmp.toString()
    }

    fun md5(str: String): String = toHex(digest("MD5", str.toByteArray()))
    fun md5_16(str: String): String = md5(str).substring(8, 24)

    fun encodeURI(str: String, charset: String = "UTF-8"): String =
        runCatching { java.net.URLEncoder.encode(str, charset) }.getOrDefault("")

    fun base64Encode(str: String, flags: Int = LegadoBase64.NO_WRAP): String =
        LegadoBase64.encode(str.toByteArray(), flags)

    fun base64Encode(bytes: ByteArray, flags: Int = LegadoBase64.NO_WRAP): String =
        LegadoBase64.encode(bytes, flags)

    fun base64Decode(str: String, flags: Int = LegadoBase64.DEFAULT): String =
        String(LegadoBase64.decode(str, flags), Charsets.UTF_8)

    fun base64Decode(str: String, charset: String): String =
        String(LegadoBase64.decode(str, LegadoBase64.DEFAULT), charset(charset))
}

class LegadoSymmetricCrypto(
    algorithm: String,
    key: ByteArray?,
) {
    private val transformation = if (algorithm.contains('/')) algorithm else "$algorithm/ECB/PKCS5Padding"
    private val keyAlgorithm = algorithm.substringBefore('/')
    private val secretKey: SecretKeySpec = key?.let {
        val normalized = when {
            keyAlgorithm.equals("DES", true) && it.size > 8 -> it.copyOf(8)
            keyAlgorithm.equals("DESede", true) && it.size > 24 -> it.copyOf(24)
            else -> it
        }
        SecretKeySpec(normalized, keyAlgorithm)
    } ?: SecretKeySpec(KeyGenerator.getInstance(keyAlgorithm).generateKey().encoded, keyAlgorithm)

    private var iv: ByteArray? = null

    fun setIv(iv: ByteArray): LegadoSymmetricCrypto {
        this.iv = iv.copyOf()
        return this
    }

    private fun cipher(mode: Int): Cipher = Cipher.getInstance(transformation).apply {
        val iv = this@LegadoSymmetricCrypto.iv
        if (iv == null || transformation.contains("/ECB/", true)) {
            init(mode, secretKey)
        } else {
            init(mode, secretKey, IvParameterSpec(iv))
        }
    }

    fun encrypt(data: ByteArray): ByteArray = cipher(Cipher.ENCRYPT_MODE).doFinal(data)
    fun encrypt(data: String): ByteArray = encrypt(data.toByteArray())
    fun encrypt(data: String, charset: String?): ByteArray =
        encrypt(data.toByteArray(charset?.let(Charset::forName) ?: Charsets.UTF_8))

    fun decrypt(data: ByteArray): ByteArray = cipher(Cipher.DECRYPT_MODE).doFinal(data)

    fun decrypt(data: String): ByteArray {
        val bytes = if (LegadoUrls.isHex(data)) LegadoEncoding.fromHex(data) else LegadoBase64.decode(data)
        return decrypt(bytes)
    }

    fun decryptStr(data: ByteArray): String = String(decrypt(data), Charsets.UTF_8)
    fun decryptStr(data: String): String = String(decrypt(data), Charsets.UTF_8)
    fun encryptBase64(data: ByteArray): String = LegadoBase64.encode(encrypt(data), LegadoBase64.NO_WRAP)
    fun encryptBase64(data: String): String =
        LegadoBase64.encode(encrypt(data.toByteArray()), LegadoBase64.NO_WRAP)

    fun encryptBase64(data: String, charset: String?): String =
        LegadoBase64.encode(
            encrypt(data.toByteArray(charset?.let { Charset.forName(it) } ?: Charsets.UTF_8)),
            LegadoBase64.NO_WRAP,
        )

    fun encryptHex(data: ByteArray): String = LegadoEncoding.toHex(encrypt(data))
    fun encryptHex(data: String): String = LegadoEncoding.toHex(encrypt(data.toByteArray()))
    fun decryptHex(data: String): ByteArray = decrypt(LegadoEncoding.fromHex(data))
    fun decryptBase64(data: String): ByteArray = decrypt(LegadoBase64.decode(data))
    fun encryptStr(data: ByteArray): String = String(encrypt(data), Charsets.UTF_8)
    fun encryptStr(data: String): String = String(encrypt(data.toByteArray()), Charsets.UTF_8)
}

class LegadoAsymmetricCrypto(private val algorithm: String) {
    private val keyAlgorithm = algorithm.substringBefore('/').let { name ->
        val separator = name.lowercase().lastIndexOf("with")
        (if (separator >= 0) name.substring(separator + 4) else name).let {
            if (it.equals("ECDSA", true)) "EC" else it
        }
    }
    private var publicKey: PublicKey
    private var privateKey: PrivateKey

    init {
        val pair = KeyPairGenerator.getInstance(keyAlgorithm).generateKeyPair()
        publicKey = pair.public
        privateKey = pair.private
    }

    fun setPrivateKey(key: ByteArray): LegadoAsymmetricCrypto {
        privateKey = KeyFactory.getInstance(keyAlgorithm).generatePrivate(PKCS8EncodedKeySpec(key))
        return this
    }

    fun setPrivateKey(key: String): LegadoAsymmetricCrypto = setPrivateKey(key.toByteArray())

    fun setPublicKey(key: ByteArray): LegadoAsymmetricCrypto {
        publicKey = KeyFactory.getInstance(keyAlgorithm).generatePublic(X509EncodedKeySpec(key))
        return this
    }

    fun setPublicKey(key: String): LegadoAsymmetricCrypto = setPublicKey(key.toByteArray())

    private fun key(usePublicKey: Boolean): Key = if (usePublicKey) publicKey else privateKey

    private fun crypt(data: ByteArray, usePublicKey: Boolean, mode: Int): ByteArray {
        val key = key(usePublicKey)
        val cipher = Cipher.getInstance(algorithm)
        cipher.init(mode, key)
        if (key !is RSAKey) return cipher.doFinal(data)
        val keySize = (key.modulus.bitLength() + 7) / 8
        val blockSize = if (mode == Cipher.DECRYPT_MODE) keySize else rsaEncryptBlockSize(keySize)
        if (data.size <= blockSize) return cipher.doFinal(data)
        val output = java.io.ByteArrayOutputStream()
        var offset = 0
        while (offset < data.size) {
            output.write(cipher.doFinal(data, offset, minOf(blockSize, data.size - offset)))
            offset += blockSize
        }
        return output.toByteArray()
    }

    private fun rsaEncryptBlockSize(keySize: Int): Int = when {
        algorithm.contains("OAEPWithSHA-512", true) -> keySize - 2 * 64 - 2
        algorithm.contains("OAEPWithSHA-384", true) -> keySize - 2 * 48 - 2
        algorithm.contains("OAEPWithSHA-256", true) -> keySize - 2 * 32 - 2
        algorithm.contains("OAEPWithSHA-224", true) -> keySize - 2 * 28 - 2
        algorithm.contains("OAEPWithSHA-1", true) || algorithm.contains("OAEPPadding", true) -> keySize - 42
        algorithm.contains("NoPadding", true) -> keySize
        else -> keySize - 11
    }

    private fun decode(data: String): ByteArray =
        if (data.length % 2 == 0 && data.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            LegadoEncoding.fromHex(data)
        } else {
            LegadoBase64.decode(data)
        }

    @JvmOverloads
    fun decrypt(data: ByteArray, usePublicKey: Boolean = true): ByteArray =
        crypt(data, usePublicKey, Cipher.DECRYPT_MODE)

    @JvmOverloads
    fun decrypt(data: String, usePublicKey: Boolean = true): ByteArray =
        crypt(decode(data), usePublicKey, Cipher.DECRYPT_MODE)

    @JvmOverloads
    fun decryptStr(data: ByteArray, usePublicKey: Boolean = true): String =
        String(decrypt(data, usePublicKey), Charsets.UTF_8)

    @JvmOverloads
    fun decryptStr(data: String, usePublicKey: Boolean = true): String =
        String(decrypt(data, usePublicKey), Charsets.UTF_8)

    @JvmOverloads
    fun encrypt(data: ByteArray, usePublicKey: Boolean = true): ByteArray =
        crypt(data, usePublicKey, Cipher.ENCRYPT_MODE)

    @JvmOverloads
    fun encrypt(data: String, usePublicKey: Boolean = true): ByteArray =
        crypt(data.toByteArray(), usePublicKey, Cipher.ENCRYPT_MODE)

    @JvmOverloads
    fun encryptHex(data: String, usePublicKey: Boolean = true): String =
        LegadoEncoding.toHex(encrypt(data, usePublicKey))

    @JvmOverloads
    fun encryptHex(data: ByteArray, usePublicKey: Boolean = true): String =
        LegadoEncoding.toHex(encrypt(data, usePublicKey))

    @JvmOverloads
    fun encryptBase64(data: String, usePublicKey: Boolean = true): String =
        LegadoBase64.encode(encrypt(data, usePublicKey), LegadoBase64.NO_WRAP)

    @JvmOverloads
    fun encryptBase64(data: ByteArray, usePublicKey: Boolean = true): String =
        LegadoBase64.encode(encrypt(data, usePublicKey), LegadoBase64.NO_WRAP)

    @JvmOverloads
    fun decryptHex(data: String, usePublicKey: Boolean = true): ByteArray =
        crypt(LegadoEncoding.fromHex(data), usePublicKey, Cipher.DECRYPT_MODE)

    @JvmOverloads
    fun decryptBase64(data: String, usePublicKey: Boolean = true): ByteArray =
        crypt(LegadoBase64.decode(data), usePublicKey, Cipher.DECRYPT_MODE)
}

class LegadoSign(private val algorithm: String) {
    private val keyAlgorithm = algorithm.substringBefore('/').let { name ->
        val separator = name.lowercase().lastIndexOf("with")
        val keyName = if (separator >= 0) name.substring(separator + 4) else name
        if (keyName.equals("ECDSA", true)) "EC" else keyName
    }
    private var privateKey: PrivateKey? = null
    private var publicKey: PublicKey? = null

    fun setPrivateKey(key: ByteArray): LegadoSign {
        privateKey = KeyFactory.getInstance(keyAlgorithm).generatePrivate(PKCS8EncodedKeySpec(key))
        return this
    }

    fun setPrivateKey(key: String): LegadoSign = setPrivateKey(key.toByteArray())

    fun setPublicKey(key: ByteArray): LegadoSign {
        publicKey = KeyFactory.getInstance(keyAlgorithm).generatePublic(X509EncodedKeySpec(key))
        return this
    }

    fun setPublicKey(key: String): LegadoSign = setPublicKey(key.toByteArray())

    fun sign(data: ByteArray): ByteArray = Signature.getInstance(algorithm).run {
        initSign(requireNotNull(privateKey) { "Private key is required for signing" })
        update(data)
        sign()
    }

    fun sign(data: String): ByteArray = sign(data.toByteArray())
    fun signHex(data: ByteArray): String = LegadoEncoding.toHex(sign(data))
    fun signHex(data: String): String = LegadoEncoding.toHex(sign(data))

    fun verify(data: ByteArray, signature: ByteArray): Boolean =
        Signature.getInstance(algorithm).run {
            initVerify(requireNotNull(publicKey) { "Public key is required for verification" })
            update(data)
            verify(signature)
        }
}

class LegadoJsUrl(url: String, baseUrl: String? = null) {
    val host: String
    val origin: String
    val pathname: String
    val searchParams: Map<String, String>?

    init {
        val parsed = if (!baseUrl.isNullOrEmpty()) URL(URL(baseUrl), url) else URL(url)
        host = parsed.host
        val port = if (parsed.port > 0) ":${parsed.port}" else ""
        origin = "${parsed.protocol}://$host$port"
        pathname = parsed.path
        val query = parsed.query
        searchParams = query?.let {
            val map = hashMapOf<String, String>()
            it.split("&").forEach { pair ->
                val kv = pair.split("=", limit = 2)
                map[kv[0]] = runCatching { URLDecoder.decode(kv.getOrElse(1) { "" }, "UTF-8") }
                    .getOrDefault(kv.getOrElse(1) { "" })
            }
            map
        }
    }
}
