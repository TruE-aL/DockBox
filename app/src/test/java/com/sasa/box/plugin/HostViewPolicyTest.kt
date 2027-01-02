package com.sasa.box.plugin

import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HostViewPolicyTest {

    private val baseManifest = PluginManifest(
        id = "host.policy",
        name = "policy",
        version = "1.0.0",
        kind = PluginKind.HOST,
        contentType = ContentType.COMIC,
        engine = "builtin",
    )

    @Test
    fun `view without webview needs no permission`() {
        assertNull(HostViewPolicy.webViewBlockedReason(baseManifest, hasWebView = false))
        assertNull(HostViewPolicy.webViewBlockedReason(null, hasWebView = false))
    }

    @Test
    fun `webview custom view requires declared webview permission`() {
        assertNotNull(HostViewPolicy.webViewBlockedReason(baseManifest, hasWebView = true))
        assertNotNull(HostViewPolicy.webViewBlockedReason(null, hasWebView = true))
        val allowed = baseManifest.copy(permissions = listOf("webview"))
        assertNull(HostViewPolicy.webViewBlockedReason(allowed, hasWebView = true))
    }
}
