package com.sasa.box.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CleartextAllowlistTest {

    @Test
    fun `extracts http domains from text with dedup and port stripping`() {
        val text = """
            base = "http://Example.COM:8080/api"
            mirror = "http://example.com/other"
            secure = "https://secure.example.com"
            local = "http://127.0.0.1:1234/x"
        """.trimIndent()
        assertEquals(
            setOf("example.com", "127.0.0.1"),
            CleartextDomains.httpDomainsInText(text),
        )
        assertEquals("example.com", CleartextDomains.hostFromHttpUrl("http://Example.com/a"))
        assertNull(CleartextDomains.hostFromHttpUrl("https://example.com/a"))
    }

    @Test
    fun `scans file bytes for http domains`() {
        val file = File(System.getProperty("java.io.tmpdir"), "cleartext-scan-${System.nanoTime()}.bin")
        file.writeBytes(byteArrayOf(0, 1, 2) + "const a='http://cdn.example.org/img'".toByteArray())
        try {
            assertEquals(
                setOf("cdn.example.org"),
                CleartextDomains.httpDomainsInFile(file),
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun `allowlist requires explicit approval before domain is permitted`() {
        // 不调用 init（无 Android Context），只验证内存白名单状态机
        val host = "pending-${System.nanoTime()}.example"
        val blocked = CleartextAllowlist.noteDomains(listOf(host))
        assertEquals(setOf(host), blocked)
        assertFalse(CleartextAllowlist.isAllowed(host))
        assertTrue(host in CleartextAllowlist.pendingHosts())

        CleartextAllowlist.approve(host)
        assertTrue(CleartextAllowlist.isAllowed(host))
        assertFalse(host in CleartextAllowlist.pendingHosts())

        CleartextAllowlist.revoke(host)
        assertFalse(CleartextAllowlist.isAllowed(host))
    }

    @Test
    fun `isAllowed normalizes trailing dot and case`() {
        val allowed = setOf("Example.com.")
        assertTrue(CleartextDomains.isAllowed("example.COM", allowed))
        assertFalse(CleartextDomains.isAllowed("other.com", allowed))
    }
}
