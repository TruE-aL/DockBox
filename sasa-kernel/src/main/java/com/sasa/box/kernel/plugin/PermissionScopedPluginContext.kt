package com.sasa.box.kernel.plugin

import com.sasa.box.kernel.runtime.RuntimeService
import com.sasa.box.kernel.security.PluginPermission
import com.sasa.box.kernel.source.SourceFactory

/**
 * 按插件清单 permissions 做声明式软隔离的 [PluginContext] 包装。
 *
 * 仅拦截内核暴露的能力入口：
 * - `http()` 需要 `network`
 * - `runtime("python")` 需要 `runtime.python`
 *
 * 明确边界：DEX 插件与宿主同进程，插件仍可直接 `new OkHttpClient()` 或通过
 * `androidContext()` / 反射绕过这些检查；这里是「声明式软隔离 + 意外防护」，
 * 不是安全沙箱。真正硬隔离需要独立进程（后续选项）。
 */
class PermissionScopedPluginContext(
    private val base: PluginContext,
    private val manifest: PluginManifest,
) : PluginContext {

    private fun requirePermission(permission: PluginPermission, action: String, actionEn: String) {
        if (permission.id !in manifest.permissions) {
            throw SecurityException(
                KernelStrings.text(
                    "插件 ${manifest.id} 未声明 ${permission.id} 权限，无法$action",
                    "Plugin ${manifest.id} does not declare permission ${permission.id}; cannot $actionEn",
                ),
            )
        }
    }

    override fun pluginDataDir(pluginId: String): String = base.pluginDataDir(pluginId)

    override fun cacheDir(): String = base.cacheDir()

    override fun log(pluginId: String, message: String) = base.log(pluginId, message)

    override fun http(): PluginHttp {
        requirePermission(PluginPermission.NETWORK, "访问网络", "access the network")
        return base.http()
    }

    override fun config(key: String): String? = base.config(key)

    override fun putConfig(key: String, value: String?) = base.putConfig(key, value)

    override fun registerSourceFactory(factory: SourceFactory) =
        base.registerSourceFactory(factory)

    override fun <T : Any> extensionsOf(pluginId: String, pointId: String, cls: Class<T>): List<T> =
        base.extensionsOf(pluginId, pointId, cls)

    override fun childrenOf(pluginId: String): List<String> = base.childrenOf(pluginId)

    override fun parentManifestOf(pluginId: String): PluginManifest? =
        base.parentManifestOf(pluginId)

    override fun manifestOf(pluginId: String): PluginManifest? = base.manifestOf(pluginId)

    override fun runtime(id: String): RuntimeService? {
        if (id == "python") {
            requirePermission(PluginPermission.RUNTIME_PYTHON, "使用 Python 运行时", "use the Python runtime")
        }
        return base.runtime(id)
    }

    override fun androidContext(): android.content.Context? = base.androidContext()
}
