package com.sasa.box.runtime.python

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * 独立运行时 APK 的 Binder 服务。
 *
 * 进程内持有 ChaquopyPythonRuntime，通过 IPythonRuntime 暴露给主 App。
 * 所有返回值用 JSON 字符串传递，避免 Parcelable 版本耦合。
 */
class PythonRuntimeHostService : Service() {

    private lateinit var runtime: ChaquopyPythonRuntime

    private val binder: IPythonRuntime.Stub = object : IPythonRuntime.Stub() {
        override fun start(port: Int): String =
            PythonRuntimeCodec.encodeStart(runtime.start(port))

        override fun isReady(): Boolean = runtime.isReady

        override fun loadSpider(key: String, cls: String, ext: String): String =
            PythonRuntimeCodec.encodeStringResult(
                runtime.loadSpider(key, cls.ifBlank { null }, ext.ifBlank { null }),
            )

        override fun invoke(key: String, method: String, argsJson: String): String =
            PythonRuntimeCodec.encodeStringResult(
                runtime.invoke(
                    key.ifBlank { null },
                    method,
                    *PythonRuntimeCodec.decodeArgs(argsJson),
                ),
            )

        override fun proxyInvoke(paramsJson: String): String {
            val result = runtime.proxyInvoke(PythonRuntimeCodec.decodeParams(paramsJson))
            return PythonRuntimeCodec.encodeProxyResult(result) ?: "null"
        }

        override fun t4Api(): String = runtime.t4Api().orEmpty()

        override fun selfCheck(): String = runtime.selfCheck()

        override fun logs(): List<String> = runtime.logs()

        override fun clear(): String = PythonRuntimeCodec.encodeUnitResult(runtime.clear())

        override fun setConfig(json: String): String =
            PythonRuntimeCodec.encodeUnitResult(runtime.setConfig(json.ifBlank { null }))

        override fun setRecentPyKey(key: String): String =
            PythonRuntimeCodec.encodeUnitResult(runtime.setRecentPyKey(key.ifBlank { null }))
    }

    override fun onCreate() {
        super.onCreate()
        runtime = ChaquopyPythonRuntime(applicationContext)
    }

    override fun onBind(intent: Intent?): IBinder = binder
}
