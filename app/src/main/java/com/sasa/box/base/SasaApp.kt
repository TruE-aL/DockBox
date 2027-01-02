package com.sasa.box.base

import android.app.Application
import android.util.Log
import com.sasa.box.diagnostics.CrashHandler
import com.sasa.box.diagnostics.DiagnosticLevel
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.network.CleartextAllowlist
import com.sasa.box.network.CleartextPlatformBridge
import com.sasa.box.network.DockBoxImageHttp
import com.sasa.box.plugin.PluginBootstrap
import com.whl.quickjs.android.QuickJSLoader

/**
 * DockBox Application。
 *
 * 只做一件事：在后台线程初始化插件内核。
 * 相比 AVBox 的 App（KV / BootGuard / HttpClients / EPG / ControlManager /
 * AutoSize / QuickJS / VodImages 一大堆初始化），这里刻意保持极简 ——
 * 那些能力都应该属于各自的插件，不属于内核。
 */
class SasaApp : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        // 诊断日志与崩溃处理器必须尽早安装，覆盖后续所有初始化失败
        Diagnostics.init(this)
        CrashHandler.install()
        // 明文 HTTP 白名单与 OkHttp Platform 包装必须先于任何 OkHttp 客户端创建
        CleartextAllowlist.init(this)
        CleartextPlatformBridge.install()
        // 封面/阅读图片共享 client：必须在明文白名单桥安装之后创建
        DockBoxImageHttp.init(this)
        // QuickJS native 库由宿主进程加载一次；漫画插件里的 Venera JS 源依赖它
        runCatching { QuickJSLoader.init() }
            .onFailure {
                Log.e("DockBox/App", "QuickJS 初始化失败", it)
                Diagnostics.log(
                    DiagnosticLevel.ERROR,
                    "app",
                    "quickjs.init",
                    "QuickJS 初始化失败",
                    it,
                )
            }

        Thread({
            runCatching { PluginBootstrap.init(this) }
                .onFailure {
                    Log.e("DockBox/App", "内核初始化失败", it)
                    Diagnostics.log(
                        DiagnosticLevel.ERROR,
                        "kernel",
                        "bootstrap",
                        "内核初始化失败",
                        it,
                    )
                }
        }, "sasa-kernel-boot").start()
    }

    companion object {
        @Volatile
        lateinit var instance: SasaApp
            private set
    }
}