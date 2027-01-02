package com.sasa.box.kernel.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SecretBoxTest {

    private val keyBytes = ByteArray(32) { (it * 7 + 3).toByte() }
    private val cipher = AesGcmCipher.withRawKey(keyBytes)

    @Test
    fun `encrypt and decrypt roundtrip with random iv`() {
        val plaintext = """{"cookie":"login-token-123","user":"张三"}"""
        val first = cipher.encrypt(plaintext)!!
        val second = cipher.encrypt(plaintext)!!
        assertTrue(first.startsWith(AesGcmCipher.PREFIX))
        assertTrue(second.startsWith(AesGcmCipher.PREFIX))
        assertFalse("相同明文应使用随机 IV 产生不同密文", first == second)
        assertEquals(plaintext, cipher.decrypt(first))
        assertEquals(plaintext, cipher.decrypt(second))
        assertTrue(cipher.isEncrypted(first))
        assertFalse(cipher.isEncrypted(plaintext))
    }

    @Test
    fun `wrong key and tampered ciphertext fail without throwing`() {
        val encrypted = cipher.encrypt("secret")!!
        val wrongKey = AesGcmCipher.withRawKey(ByteArray(32) { 9 })
        assertNull(wrongKey.decrypt(encrypted))
        val tampered = encrypted.dropLast(2) + "AA"
        assertNull(cipher.decrypt(tampered))
        assertNull(cipher.decrypt("dbx1:not-base64:not-base64"))
    }

    @Test
    fun `legacy plaintext file migrates to encrypted on read`() {
        val file = tempFile("cookies.json")
        val legacy = """[{"name":"sid","value":"abc"}]"""
        file.writeText(legacy)
        val logs = mutableListOf<String>()
        val store = EncryptedTextFile(file, cipher) { logs += it }

        assertEquals(legacy, store.read())
        val onDisk = file.readText()
        assertTrue("读后明文应被加密写回", onDisk.startsWith(AesGcmCipher.PREFIX))
        assertTrue(onDisk.contains("dbx1:"))
        assertFalse(onDisk.contains("sid"))
        assertEquals(legacy, cipher.decrypt(onDisk))
        assertTrue(logs.any { it.contains("已加密迁移") })

        // 再次读取走解密路径
        assertEquals(legacy, store.read())
    }

    @Test
    fun `write stores ciphertext and updates content`() {
        val file = tempFile("venera.json")
        val store = EncryptedTextFile(file, cipher)
        store.write("""{"account":"ok"}""")
        val onDisk = file.readText()
        assertTrue(onDisk.startsWith(AesGcmCipher.PREFIX))
        assertEquals("""{"account":"ok"}""", store.read())

        store.write("""{"account":"new"}""")
        assertEquals("""{"account":"new"}""", store.read())
    }

    @Test
    fun `migration failure logs and keeps plaintext so login state is not lost`() {
        val file = tempFile("prefs.json")
        val legacy = """{"token":"keep-me"}"""
        file.writeText(legacy)
        val noopCipher = object : TextCipher {
            override fun encrypt(plaintext: String): String? = null
            override fun decrypt(ciphertext: String): String? = null
            override fun isEncrypted(text: String): Boolean = AesGcmCipher.isEncryptedEnvelope(text)
        }
        val logs = mutableListOf<String>()
        val store = EncryptedTextFile(file, noopCipher) { logs += it }

        assertEquals(legacy, store.read())
        assertEquals("加密失败时原明文必须保留", legacy, file.readText())
        assertTrue(logs.any { it.contains("保留明文") })
    }

    @Test
    fun `fallback is visible in health and retry encrypts after cipher recovers`() {
        val file = tempFile("flaky.json")
        val legacy = """{"token":"retry-me"}"""
        file.writeText(legacy)
        val good = AesGcmCipher.withRawKey(keyBytes)
        val flaky = object : TextCipher {
            var fail = true
            override fun encrypt(plaintext: String): String? =
                if (fail) null else good.encrypt(plaintext)

            override fun decrypt(ciphertext: String): String? = good.decrypt(ciphertext)
            override fun isEncrypted(text: String): Boolean = good.isEncrypted(text)
        }
        val store = EncryptedTextFile(file, flaky)
        assertEquals(legacy, store.read())
        assertEquals(legacy, file.readText())
        assertTrue(
            "降级文件必须出现在 EncryptionHealth 中",
            EncryptionHealth.snapshot().any { it.filePath == file.absolutePath },
        )

        flaky.fail = false
        val remaining = EncryptionHealth.retryAll()
        assertTrue(remaining.none { it.filePath == file.absolutePath })
        assertTrue(file.readText().startsWith(AesGcmCipher.PREFIX))
        assertEquals(legacy, good.decrypt(file.readText()))
        EncryptionHealth.clear(file)
    }

    private fun tempFile(name: String): File =
        File(System.getProperty("java.io.tmpdir"), "dockbox-secret-$name-${System.nanoTime()}").apply {
            parentFile?.mkdirs()
            delete()
        }
}
