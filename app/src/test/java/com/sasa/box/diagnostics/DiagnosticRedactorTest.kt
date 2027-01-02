package com.sasa.box.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticRedactorTest {

    @Test
    fun `redacts headers tokens passwords cookies private keys urls and usernames`() {
        val pem = """
            -----BEGIN PRIVATE KEY-----
            MIIEvQIBADANBgkqhkiG9w0BAQEFAASCBKcwggSjAgEAAoIBAQDtestprivatekey
            -----END PRIVATE KEY-----
        """.trimIndent()
        val raw = """
            Authorization: Bearer abc.def.ghi
            Cookie: SESSION=supersecretcookie
            Set-Cookie: token=cookievalue; Path=/
            url=https://example.com/api?token=secret123&page=2
            password=my-secret-pass
            DOCKBOX_PLUGIN_SIGNING_KEY=plugin-private-value
            path=/home/alice/.config/file
            $pem
        """.trimIndent()

        val redacted = DiagnosticRedactor.redact(raw)

        assertFalse(redacted.contains("abc.def.ghi"))
        assertFalse(redacted.contains("supersecretcookie"))
        assertFalse(redacted.contains("cookievalue"))
        assertFalse(redacted.contains("secret123"))
        assertFalse(redacted.contains("my-secret-pass"))
        assertFalse(redacted.contains("plugin-private-value"))
        assertFalse(redacted.contains("MIIEvQIBADANBgkqhkiG9w0BAQEFAASCBKcwggSjAgEAAoIBAQDtestprivatekey"))
        assertFalse(redacted.contains("alice"))
        assertTrue(redacted.contains("<redacted>"))
        assertTrue(redacted.contains("/home/<user>/"))
    }

    @Test
    fun `keeps ordinary diagnostic text`() {
        val text = "插件 host.comic v1.6.0 装载失败：java.lang.NoSuchMethodError"
        assertTrue(DiagnosticRedactor.redact(text).contains("host.comic v1.6.0"))
    }
}
