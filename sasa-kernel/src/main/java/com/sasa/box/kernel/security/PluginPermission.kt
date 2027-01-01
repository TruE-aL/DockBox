package com.sasa.box.kernel.security

/**
 * 插件可声明的权限枚举。
 *
 * 本轮只做声明、签名与确认页展示；后续版本会在 PluginContext / HTTP / 运行时入口
 * 按 manifest.permissions 做白名单硬隔离。
 */
enum class PluginPermission(val id: String) {
    NETWORK("network"),
    STORAGE("storage"),
    RUNTIME_PYTHON("runtime.python"),
    WEBVIEW("webview");

    companion object {
        fun fromId(id: String): PluginPermission? = entries.firstOrNull { it.id == id }
    }
}
