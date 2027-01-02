package com.sasa.box.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.lang.reflect.InvocationTargetException
import java.util.zip.ZipInputStream

class DiagnosticExporterTest {

    private val env = DiagnosticEnvironment(
        appVersion = "0.2.1",
        appVersionCode = 20100,
        androidApi = 35,
        abis = "arm64-v8a,x86_64",
        kernelVersion = "1.0.0",
    )

    private fun entry(): DiagnosticEntry {
        val raw = """
            Authorization: Bearer topsecret-token
            Cookie: SESSION=secret-cookie-value
            password=secret-password
            https://source.example.com/chapter?id=1&token=query-secret
            -----BEGIN PRIVATE KEY-----
            TEST_PRIVATE_KEY_MATERIAL
            -----END PRIVATE KEY-----
        """.trimIndent()
        val root = NoSuchMethodError("PluginManifest.<init>(...DefaultConstructorMarker)V")
        val thrown = IllegalStateException("导入失败：$raw", InvocationTargetException(root))
        return DiagnosticEntry(
            timestampMs = 1_700_000_000_000L,
            timestampUtc = ExceptionFormatter.utcTimestamp(1_700_000_000_000L),
            level = DiagnosticLevel.ERROR,
            category = "plugin",
            operation = "import",
            thread = "main",
            message = ExceptionFormatter.safeMessage("安装 host.comic 失败：$raw"),
            throwable = ExceptionFormatter.formatThrowable(thrown),
            reportId = "r-test-001",
            appVersion = env.appVersion,
            appVersionCode = env.appVersionCode,
            androidApi = env.androidApi,
            abis = env.abis,
            kernelVersion = env.kernelVersion,
            pluginId = "host.comic",
            pluginVersion = "1.6.0",
        )
    }

    @Test
    fun `text export contains version plugin info and no secrets`() {
        val text = DiagnosticExporter.buildText(
            entries = listOf(entry()),
            environment = env,
            plugins = listOf("host.comic v1.6.0", "host.novel v2.0.0"),
            exportedAtUtc = "2027-01-02T00:00:00.000Z",
        )
        assertTrue(text.contains("0.2.1"))
        assertTrue(text.contains("20100"))
        assertTrue(text.contains("host.comic v1.6.0"))
        assertTrue(text.contains("r-test-001"))
        assertTrue(text.contains("NoSuchMethodError"))
        assertFalse(text.contains("topsecret-token"))
        assertFalse(text.contains("secret-cookie-value"))
        assertFalse(text.contains("secret-password"))
        assertFalse(text.contains("query-secret"))
        assertFalse(text.contains("TEST_PRIVATE_KEY_MATERIAL"))
        assertTrue(text.contains("DockBox 诊断报告"))
    }

    @Test
    fun `zip export is readable and safe`() {
        val bytes = DiagnosticExporter.buildZipBytes(
            entries = listOf(entry()),
            environment = env,
            plugins = listOf("host.comic v1.6.0"),
            exportedAtUtc = "2027-01-02T00:00:00.000Z",
        )
        val files = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                files[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertTrue(files.containsKey("README.txt"))
        assertTrue(files.containsKey("diagnostics.jsonl"))
        val all = files.values.joinToString("\n")
        assertTrue(all.contains("0.2.1"))
        assertTrue(all.contains("host.comic"))
        assertFalse(all.contains("topsecret-token"))
        assertFalse(all.contains("secret-cookie-value"))
        assertFalse(all.contains("TEST_PRIVATE_KEY_MATERIAL"))
    }
}
