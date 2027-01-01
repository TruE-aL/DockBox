package com.sasa.box.kernel.security

import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.loader.PluginInstaller
import com.sasa.box.kernel.plugin.PluginManifest
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PluginSignatureTest {

    private val tempDir: File = createTempDir("dockbox-sig")

    @Test
    fun `permissions deserialize with defaults and reject unknown values`() {
        val manifest = PluginManifest.gson().fromJson(
            """
            {
              "id": "host.comic", "name": "漫画", "version": "1.0.0",
              "kind": "HOST", "contentType": "COMIC", "engine": "builtin",
              "permissions": ["network", "webview"]
            }
            """.trimIndent(),
            PluginManifest::class.java,
        )
        assertEquals(listOf("network", "webview"), manifest.permissions)
        assertTrue(manifest.validate().isEmpty())

        val empty = PluginManifest.gson().fromJson(
            """
            {"id":"host.x","name":"x","version":"1","kind":"HOST","contentType":"COMIC","engine":"builtin"}
            """.trimIndent(),
            PluginManifest::class.java,
        )
        assertEquals(emptyList<String>(), empty.permissions)

        val unknown = empty.copy(permissions = listOf("network", "camera"))
        assertTrue(unknown.validate().any { it.contains("未知权限声明") })
    }

    @Test
    fun `signed package verifies and tampering is detected`() {
        val keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val pubDer = keyPair.public.encoded
        val pubKeyId = PluginSignature.keyIdFromPublicKeyDer(pubDer)
        val manifestWithoutKey = """
            {
              "id": "host.comic", "name": "漫画", "version": "1.0.0",
              "kind": "HOST", "contentType": "COMIC", "engine": "builtin",
              "permissions": ["network"]
            }
        """.trimIndent()
        val manifestWithKey = """
            {
              "id": "host.comic", "name": "漫画", "version": "1.0.0",
              "kind": "HOST", "contentType": "COMIC", "engine": "builtin",
              "pubkeyId": "$pubKeyId", "permissions": ["network"]
            }
        """.trimIndent()

        val unsigned = File(tempDir, "unsigned.sasap")
        writeZip(
            unsigned,
            mapOf("plugin.json" to manifestWithoutKey.toByteArray(), "classes.dex" to "DEX".toByteArray()),
        )

        // 未签名包允许安装但标记 Unsigned
        val unsignedInspection = PluginInstaller(tempDir).inspectDetailed(unsigned)
        assertTrue(unsignedInspection.signature is PluginSignature.VerifyResult.Unsigned)

        val signable = File(tempDir, "signable.sasap")
        writeZip(
            signable,
            mapOf("plugin.json" to manifestWithKey.toByteArray(), "classes.dex" to "DEX".toByteArray()),
        )
        val digest = PluginSignature.canonicalDigest(signable)
        val signature = signDigest(keyPair, digest)
        val envelope = PluginSignature.Envelope(
            algorithm = PluginSignature.ALGORITHM,
            pubkeyId = pubKeyId,
            publicKeyDerBase64 = PluginSignature.encodePublicKeyDer(pubDer),
            signatureBase64 = encodeBase64(signature),
        )
        val sigJson = """
            {
              "algorithm": "${envelope.algorithm}",
              "pubkeyId": "${envelope.pubkeyId}",
              "publicKey": "${envelope.publicKeyDerBase64}",
              "signature": "${envelope.signatureBase64}"
            }
        """.trimIndent()
        val signed = File(tempDir, "signed.sasap")
        writeZip(
            signed,
            mapOf(
                "plugin.json" to manifestWithKey.toByteArray(),
                "classes.dex" to "DEX".toByteArray(),
                PluginSignature.SIGNATURE_ENTRY to sigJson.toByteArray(),
            ),
        )

        val verified = PluginSignature.verifyPackage(signed)
        assertTrue("期望验签通过，实际 $verified", verified is PluginSignature.VerifyResult.Verified)
        assertEquals(pubKeyId, verified.pubkeyId)
        val signedInspection = PluginInstaller(tempDir).inspectDetailed(signed)
        assertTrue(signedInspection.signature.isVerified)
        assertEquals("host.comic", signedInspection.manifest.id)

        // 篡改 classes.dex 后签名必须失效
        val tampered = File(tempDir, "tampered.sasap")
        writeZip(
            tampered,
            mapOf(
                "plugin.json" to manifestWithKey.toByteArray(),
                "classes.dex" to "DEX-TAMPERED".toByteArray(),
                PluginSignature.SIGNATURE_ENTRY to sigJson.toByteArray(),
            ),
        )
        val bad = PluginSignature.verifyPackage(tampered)
        assertTrue("篡改包应判为无效，实际 $bad", bad is PluginSignature.VerifyResult.Invalid)
        assertThrows(PluginInstaller.InstallError::class.java) {
            PluginInstaller(tempDir).inspectDetailed(tampered)
        }
    }

    @Test
    fun `manifest declaring pubkeyId without signature is rejected`() {
        val manifest = PluginManifest.gson().fromJson(
            """
            {"id":"host.x","name":"x","version":"1","kind":"HOST","contentType":"COMIC","engine":"builtin","pubkeyId":"0123456789abcdef"}
            """.trimIndent(),
            PluginManifest::class.java,
        )
        val pkg = File(tempDir, "declared-unsigned.sasap")
        val manifestJson = """
            {"id":"host.x","name":"x","version":"1","kind":"HOST","contentType":"COMIC","engine":"builtin","pubkeyId":"0123456789abcdef"}
        """.trimIndent()
        writeZip(pkg, mapOf("plugin.json" to manifestJson.toByteArray(), "classes.dex" to "DEX".toByteArray()))
        assertEquals("0123456789abcdef", manifest.pubkeyId)
        assertThrows(PluginInstaller.InstallError::class.java) {
            PluginInstaller(tempDir).inspectDetailed(pkg)
        }
    }

    @Test
    fun `canonical digest is independent of zip entry order`() {
        val a = File(tempDir, "order-a.sasap")
        val b = File(tempDir, "order-b.sasap")
        writeZip(a, linkedMapOf("plugin.json" to "{}".toByteArray(), "classes.dex" to "D".toByteArray()))
        writeZip(b, linkedMapOf("classes.dex" to "D".toByteArray(), "plugin.json" to "{}".toByteArray()))
        assertTrue(
            PluginSignature.canonicalDigest(a).contentEquals(PluginSignature.canonicalDigest(b)),
        )
    }

    @Test
    fun `key id matches known default fingerprint format`() {
        // 默认签名公钥（DockBox-plugins/keys/plugin_signing_public.pem）的 SPKI DER Base64
        val derBase64 = "MCowBQYDK2VwAyEAHInVVFw5K843ZGbVF/sFxchnWvhSXegnQ8PT/eFppSk="
        val der = derBase64.decodeBase64()?.toByteArray() ?: error("bad base64")
        val keyId = PluginSignature.keyIdFromPublicKeyDer(der)
        assertEquals("618343aac77a05df", keyId)
        assertNotNull(SasaKernel.compareVersion("1.0.0", "1.0.0"))
    }

    private fun signDigest(keyPair: KeyPair, digest: ByteArray): ByteArray {
        val signer = Signature.getInstance("Ed25519")
        signer.initSign(keyPair.private)
        signer.update(digest)
        return signer.sign()
    }

    private fun encodeBase64(bytes: ByteArray): String = bytes.toByteString().base64()

    private fun writeZip(file: File, entries: Map<String, ByteArray>) {
        file.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            entries.forEach { (name, data) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
    }

    private fun createTempDir(prefix: String): File =
        File(System.getProperty("java.io.tmpdir"), "$prefix-${System.nanoTime()}").apply { mkdirs() }
}
