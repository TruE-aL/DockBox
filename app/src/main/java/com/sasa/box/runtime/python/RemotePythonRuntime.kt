package com.sasa.box.runtime.python

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Looper
import com.sasa.box.kernel.runtime.RuntimeService
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 主 App 侧的 Python 运行时客户端。
 *
 * 方案 A：Chaquopy 不再打进主 APK，而是作为独立侧载的运行时 APK
 * （applicationId = com.sasa.box.runtime.python）提供。
 * 这里通过 Binder 连接它的 PythonRuntimeHostService，对上层仍暴露同一个
 * PythonRuntimeService 接口，影视插件与内核无需感知进程边界。
 *
 * 约定：所有 Binder 调用都是同步的，调用方应运行在后台线程；
 * 若在主线程调用会直接返回不可用，避免阻塞 UI 导致 ANR。
 */
class RemotePythonRuntime(private val appContext: Context) :
    PythonRuntimeService, RuntimeService {

    override val id: String = PythonRuntimeService.RUNTIME_ID
    override val name: String = "Python 运行时"
    override val version: String = "外部运行时 APK / Chaquopy CPython 3.11"
    override val description: String =
        "通过独立侧载的 Python 运行时 APK 提供 CPython 能力；未安装时影视 Python 源不可用。"
    override val builtin: Boolean = false

    @Volatile
    private var service: IPythonRuntime? = null

    @Volatile
    private var connectedPackage: String? = null

    private var bindLatch: CountDownLatch? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = IPythonRuntime.Stub.asInterface(binder)
            connectedPackage = name?.packageName
            bindLatch?.countDown()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            connectedPackage = null
        }

        override fun onBindingDied(name: ComponentName?) {
            service = null
            connectedPackage = null
        }
    }

    @Synchronized
    private fun getService(): IPythonRuntime? {
        service?.let { return it }
        // bindService 回调走主线程，主线程同步等待会死锁。
        if (Looper.myLooper() == Looper.getMainLooper()) return null

        val latch = CountDownLatch(1)
        bindLatch = latch
        val intent = Intent().apply {
            component = ComponentName(RUNTIME_PACKAGE, SERVICE_CLASS)
        }
        val bound = runCatching {
            appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bound) {
            bindLatch = null
            return null
        }
        val connected = runCatching { latch.await(5, TimeUnit.SECONDS) }.getOrDefault(false)
        bindLatch = null
        if (!connected) {
            runCatching { appContext.unbindService(connection) }
            return null
        }
        return service
    }

    private fun unavailableMessage(): String =
        "无法连接 Python 运行时 APK，请先安装 DockBox Python 运行时（$RUNTIME_PACKAGE）"

    override fun start(port: Int): PythonRuntimeService.StartResult {
        val remote = getService()
            ?: return PythonRuntimeService.StartResult(ok = false, error = unavailableMessage())
        return runCatching { PythonRuntimeCodec.decodeStart(remote.start(port)) }
            .getOrElse {
                PythonRuntimeService.StartResult(
                    ok = false,
                    error = it.message ?: it.javaClass.simpleName,
                )
            }
    }

    override val isReady: Boolean
        get() = runCatching { getService()?.isReady == true }.getOrDefault(false)

    override fun loadSpider(
        key: String,
        cls: String?,
        ext: String?,
    ): PythonRuntimeService.Result<String> {
        val remote = getService()
            ?: return PythonRuntimeService.Result(false, error = unavailableMessage())
        return runCatching {
            PythonRuntimeCodec.decodeStringResult(
                remote.loadSpider(key, cls.orEmpty(), ext.orEmpty()),
            )
        }.getOrElse {
            PythonRuntimeService.Result(false, error = it.message ?: it.javaClass.simpleName)
        }
    }

    override fun invoke(
        key: String?,
        method: String,
        vararg args: Any?,
    ): PythonRuntimeService.Result<String> {
        val remote = getService()
            ?: return PythonRuntimeService.Result(false, error = unavailableMessage())
        return runCatching {
            val argsJson = PythonRuntimeCodec.encodeArgs(args)
            PythonRuntimeCodec.decodeStringResult(remote.invoke(key.orEmpty(), method, argsJson))
        }.getOrElse {
            PythonRuntimeService.Result(false, error = it.message ?: it.javaClass.simpleName)
        }
    }

    override fun proxyInvoke(params: Map<String, String>?): Array<Any?>? {
        val remote = getService() ?: return null
        return runCatching {
            val json = remote.proxyInvoke(PythonRuntimeCodec.encodeParams(params))
            PythonRuntimeCodec.decodeProxyResult(json)
        }.getOrNull()
    }

    override fun t4Api(): String? {
        val remote = getService() ?: return null
        return runCatching { remote.t4Api().takeIf { it.isNotBlank() } }.getOrNull()
    }

    override fun selfCheck(): String {
        val remote = getService()
            ?: return """{"ready":false,"error":"${unavailableMessage()}"}"""
        return runCatching { remote.selfCheck() }.getOrElse {
            """{"ready":false,"error":"${it.message}"}"""
        }
    }

    override fun logs(): List<String> {
        val remote = getService() ?: return emptyList()
        return runCatching { remote.logs() }.getOrDefault(emptyList())
    }

    override fun clear(): PythonRuntimeService.Result<Unit> {
        val remote = getService()
            ?: return PythonRuntimeService.Result(false, error = unavailableMessage())
        return runCatching { PythonRuntimeCodec.decodeUnitResult(remote.clear()) }
            .getOrElse { PythonRuntimeService.Result(false, error = it.message) }
    }

    override fun setConfig(jsonStr: String?): PythonRuntimeService.Result<Unit> {
        val remote = getService()
            ?: return PythonRuntimeService.Result(false, error = unavailableMessage())
        return runCatching {
            PythonRuntimeCodec.decodeUnitResult(remote.setConfig(jsonStr.orEmpty()))
        }.getOrElse { PythonRuntimeService.Result(false, error = it.message) }
    }

    override fun setRecentPyKey(key: String?): PythonRuntimeService.Result<Unit> {
        val remote = getService()
            ?: return PythonRuntimeService.Result(false, error = unavailableMessage())
        return runCatching {
            PythonRuntimeCodec.decodeUnitResult(remote.setRecentPyKey(key.orEmpty()))
        }.getOrElse { PythonRuntimeService.Result(false, error = it.message) }
    }

    override fun close() {
        service = null
        runCatching { appContext.unbindService(connection) }
    }

    companion object {
        const val RUNTIME_PACKAGE = "com.sasa.box.runtime.python"
        const val SERVICE_CLASS = "com.sasa.box.runtime.python.PythonRuntimeHostService"
    }
}
