package com.sasa.box.runtime.python

import android.content.Context
import android.util.Log
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import java.io.File

/**
 * 内置运行时服务：Chaquopy 提供的 CPython 解释器。
 *
 * 架构定位
 * ────────
 * 它是**编译期内置的运行时服务**，不是插件：
 * 1. 在编译期由 Chaquopy 打进 APK，随进程存在，不参与插件安装/卸载
 * 2. 通过 [PythonRuntimeService] 暴露给 HOST 插件（目前是 host.video）
 * 3. 惰性启动：只有首次加载 Python 源时才调用 Python.start()
 * 4. 所有权不在某个插件里：卸载 host.video 不会带走运行时
 *
 * 设计要点
 * ────────
 * - 所有跨语言调用返回 JSON / 简单类型，避免 PyObject 生命周期泄漏
 * - 异常绝不外抛，统一包成 [PythonRuntimeService.Result]
 * - assets 里的 pyc 解压到私有目录后加入 sys.path，供 Python 侧 import
 */
class ChaquopyPythonRuntime(context: Context) : PythonRuntimeService {

    private val appContext: Context = context.applicationContext

    override val id: String = PythonRuntimeService.RUNTIME_ID

    override val name: String = "Python 运行时"

    override val version: String = "Chaquopy 17.1 / CPython 3.11"

    override val description: String =
        "编译期内置的 CPython 运行时，供 hipy / CatVod 的 Python 源使用；随宿主存在，不可卸载。"

    @Volatile
    private var python: Python? = null

    @Volatile
    private var bridge: PyObject? = null

    @Volatile
    private var setupResult: PythonRuntimeService.StartResult? = null

    private val gson = Gson()

    // ────────────────────────────────────────────────────────────
    // 启动
    // ────────────────────────────────────────────────────────────

    /**
     * 启动 Python 并完成 setup。幂等。
     *
     * @param port 本地代理端口，默认 [PythonRuntimeService.DEFAULT_PORT]
     */
    @Synchronized
    override fun start(port: Int): PythonRuntimeService.StartResult {
        setupResult?.let { return it }

        return try {
            // 1. 启动 CPython（Chaquopy 的 AndroidPlatform 会配置好 stdlib 路径）
            if (!Python.isStarted()) {
                Python.start(AndroidPlatform(appContext))
            }
            val py = Python.getInstance()
            python = py

            // 2. 拿到 zero_bridge 模块。它来自 runtime-python 模块的 src/main/python/zero_bridge.py
            val module = py.getModule("zero_bridge")
            bridge = module

            // 3. 把 assets/python-assets 下的 pyc 解压到可写目录
            val pycDir = extractPycAssets(appContext)
            val filesDir = appContext.filesDir.absolutePath

            // 4. 调 setup()
            val raw = module.callAttr("setup", pycDir, filesDir, port).toString()
            Log.i(TAG, "setup -> $raw")

            val result = parseSetupResult(raw)
            setupResult = result
            result
        } catch (t: Throwable) {
            val err = "${t.javaClass.simpleName}: ${t.message}"
            Log.e(TAG, "start failed", t)
            val result = PythonRuntimeService.StartResult(ok = false, error = err)
            setupResult = result
            result
        }
    }

    private fun extractPycAssets(context: Context): String {
        val target = File(context.filesDir, "hipy-pyc")
        val marker = File(target, ".extracted")
        if (marker.isFile && marker.readText() == EXTRACT_MARKER) {
            return target.absolutePath
        }

        if (target.exists()) target.deleteRecursively()
        target.mkdirs()
        copyAssetTree(context, "python-assets", target)
        marker.writeText(EXTRACT_MARKER)
        Log.i(TAG, "pyc extracted to ${target.absolutePath}")
        return target.absolutePath
    }

    /** 递归复制 assets 下的一棵子树 */
    private fun copyAssetTree(context: Context, assetPath: String, target: File) {
        val children = context.assets.list(assetPath) ?: return
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            return
        }
        target.mkdirs()
        for (child in children) {
            copyAssetTree(context, "$assetPath/$child", File(target, child))
        }
    }

    private fun parseSetupResult(raw: String): PythonRuntimeService.StartResult {
        return try {
            val obj = JsonParser.parseString(raw).asJsonObject
            PythonRuntimeService.StartResult(
                ok = obj.get("ok")?.asBoolean ?: false,
                pythonVersion = obj.get("python")?.asString,
                port = obj.get("port")?.asInt ?: PythonRuntimeService.DEFAULT_PORT,
                assetsDir = obj.get("assets_dir")?.asString,
                cacheDir = obj.get("cache_dir")?.asString,
                error = obj.get("error")?.asString,
            )
        } catch (t: Throwable) {
            PythonRuntimeService.StartResult(ok = false, error = "解析 setup 结果失败: $raw")
        }
    }

    override val isReady: Boolean get() = setupResult?.ok == true

    // ────────────────────────────────────────────────────────────
    // 源调用
    // ────────────────────────────────────────────────────────────

    @Synchronized
    override fun clear(): PythonRuntimeService.Result<Unit> =
        callRaw("clear") { PythonRuntimeService.Result(true, Unit) }

    @Synchronized
    override fun setConfig(jsonStr: String?): PythonRuntimeService.Result<Unit> =
        callRaw("set_config", jsonStr ?: "") { PythonRuntimeService.Result(true, Unit) }

    @Synchronized
    override fun setRecentPyKey(key: String?): PythonRuntimeService.Result<Unit> =
        callRaw("set_recent_py_key", key ?: "") { PythonRuntimeService.Result(true, Unit) }

    @Synchronized
    override fun loadSpider(
        key: String,
        cls: String?,
        ext: String?,
    ): PythonRuntimeService.Result<String> {
        val b = bridge ?: return PythonRuntimeService.Result(false, error = "Python 未启动")
        return try {
            val raw = b.callAttr("get_spider", key, cls ?: "", ext ?: "").toString()
            val obj = JsonParser.parseString(raw).asJsonObject
            if (obj.get("ok")?.asBoolean == true) {
                PythonRuntimeService.Result(true, data = obj.get("name")?.asString ?: key)
            } else {
                PythonRuntimeService.Result(false, error = obj.get("error")?.asString)
            }
        } catch (t: Throwable) {
            PythonRuntimeService.Result(false, error = "${t.javaClass.simpleName}: ${t.message}")
        }
    }

    @Synchronized
    override fun invoke(
        key: String?,
        method: String,
        vararg args: Any?,
    ): PythonRuntimeService.Result<String> {
        val b = bridge ?: return PythonRuntimeService.Result(false, error = "Python 未启动")
        return try {
            val argsJson = gson.toJson(args.toList())
            val raw = if (key.isNullOrBlank()) {
                b.callAttr("invoke", method, argsJson).toString()
            } else {
                b.callAttr("invoke", method, argsJson, key).toString()
            }
            val obj = JsonParser.parseString(raw).asJsonObject
            if (obj.get("ok")?.asBoolean == true) {
                PythonRuntimeService.Result(
                    true,
                    data = obj.get("data")?.takeIf { !it.isJsonNull }?.asString,
                )
            } else {
                val err = obj.get("error")?.asString
                val tb = obj.get("traceback")?.asString
                Log.e(TAG, "invoke($method) failed: $err\n$tb")
                PythonRuntimeService.Result(false, error = err)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "invoke($method) threw", t)
            PythonRuntimeService.Result(false, error = "${t.javaClass.simpleName}: ${t.message}")
        }
    }

    @Synchronized
    override fun proxyInvoke(params: Map<String, String>?): Array<Any?>? {
        val b = bridge ?: return null
        return try {
            val paramsJson = gson.toJson(params ?: emptyMap<String, String>())
            val raw = b.callAttr("proxy_invoke", paramsJson).toString()
            val obj = JsonParser.parseString(raw).asJsonObject
            if (obj.get("ok")?.asBoolean != true) {
                Log.e(TAG, "proxyInvoke failed: ${obj.get("error")?.asString}")
                return null
            }
            arrayOf<Any?>(
                obj.get("statusCode")?.takeIf { !it.isJsonNull }?.asInt ?: 200,
                obj.get("contentType")?.takeIf { !it.isJsonNull }?.asString ?: "text/plain",
                obj.get("data")?.takeIf { !it.isJsonNull }?.asString,
                jsonToMap(obj.get("headers")?.takeIf { !it.isJsonNull }?.asString),
                obj.get("isBase64")?.asBoolean ?: false,
            )
        } catch (t: Throwable) {
            Log.e(TAG, "proxyInvoke threw", t)
            null
        }
    }

    @Synchronized
    override fun t4Api(): String? {
        val b = bridge ?: return null
        return try {
            b.callAttr("t4_api").toString()
        } catch (t: Throwable) {
            null
        }
    }

    @Synchronized
    override fun selfCheck(): String {
        val b = bridge ?: return """{"ready":false,"error":"Python 未启动"}"""
        return try {
            b.callAttr("selfcheck").toString()
        } catch (t: Throwable) {
            """{"ready":false,"error":"${t.message}"}"""
        }
    }

    @Synchronized
    override fun logs(): List<String> {
        val b = bridge ?: return emptyList()
        return try {
            val py = b.callAttr("get_logs")
            (0 until py.asList().size).map { py.asList()[it].toString() }
        } catch (t: Throwable) {
            emptyList()
        }
    }

    // ────────────────────────────────────────────────────────────
    // 内部
    // ────────────────────────────────────────────────────────────

    private inline fun callRaw(
        method: String,
        vararg args: Any?,
        onOk: () -> PythonRuntimeService.Result<Unit>,
    ): PythonRuntimeService.Result<Unit> {
        val b = bridge ?: return PythonRuntimeService.Result(false, error = "Python 未启动")
        return try {
            b.callAttr(method, *args)
            onOk()
        } catch (t: Throwable) {
            PythonRuntimeService.Result(false, error = "${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun jsonToMap(json: String?): Map<String, String> {
        if (json.isNullOrBlank()) return emptyMap()
        return try {
            gson.fromJson(json, object : TypeToken<Map<String, String>>() {}.type) ?: emptyMap()
        } catch (t: Throwable) {
            emptyMap()
        }
    }

    companion object {
        private const val TAG = "PythonRuntime"
        private const val EXTRACT_MARKER = "python-assets-v2"
    }
}
