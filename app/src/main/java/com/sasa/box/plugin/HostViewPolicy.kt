package com.sasa.box.plugin

import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.security.PluginPermission

/**
 * 宿主对插件自定义 View 的声明式权限检查。
 *
 * 仅对宿主明确识别的场景生效（例如 HostUiProvider / HostDockProvider 返回的 View 树包含 WebView）。
 * 同进程 DEX 插件仍可直接创建 WebView，这属于软隔离边界的一部分。
 */
object HostViewPolicy {

    /** 若包含 WebView 但插件未声明 webview 权限，返回拒绝原因；否则 null。 */
    fun webViewBlockedReason(manifest: PluginManifest?, hasWebView: Boolean): String? {
        if (!hasWebView) return null
        val allowed = manifest?.permissions?.contains(PluginPermission.WEBVIEW.id) == true
        if (allowed) return null
        return "插件 ${manifest?.id ?: "(未知)"} 未声明 webview 权限，已拒绝显示包含 WebView 的自定义页面"
    }
}
