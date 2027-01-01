package com.sasa.box.plugin.zero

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
 * Chaquopy 桥：DockBox 侧对 hipy（归零box 的 Python 框架）的唯一入口。
 *
 * 设计要点
 * ────────
 * 1. **单例 + 惰性启动**：Python.start() 是重量级操作，只在首次使用时做。
 * 2. **所有跨语言调用都返回 JSON 字符串**：避免在 Kotlin 侧处理 Python 对象的
 *    生命周期（PyObject 需要手动 close，容易泄漏）。
 * 3. **异常绝不外抛**：Python 侧任何错误都包成 `BridgeResult`，
 *    让上层插件决定怎么提示用户，而不是崩溃。
 * 4. **assets 里的 pyc 会被 Chaquopy 解压到 files 目录**，我们把那个路径
 *    传给 `zero_bridge.setup()`，让 Python 能 import 它们。
 *
 * 与 AVBox 的对应关系
 * ──────────────────
 * AVBox 定义了 `com.github.catvod.crawler.python.IPyLoader` 接口但从未实现。
 * 本类就是那个缺失的实现。方法名对齐，便于迁移：
 *
 *   IPyLoader.clear()          -> clear()
 *   IPyLoader.setConfig()      -> setConfig()
 *   IPyLoader.setRecentPyKey() -> setRecentPyKey()
 *   IPyLoader.getSpider()      -> getSpider()
 *   IPyLoader.proxyInvoke()    -> proxyInvoke()
 */
object ZeroBridge {

    private const val TAG = "ZeroBridge"

    /** hipy 默认端口，与 base/localProxy.pyc 里的 `_proxy_port = 9978` 一致 */
    const val DEFAULT_PORT = 9978

    @Volatile
    private var python: Python? = null

    @Volatile
    private var bridge: PyObject? = null

    @Volatile
    private var setupResult: SetupResult? = null

    private val gson = Gson()

    /** setup() 的结果 */
    data class SetupResult(
        val ok: Boolean,
        val pythonVersion: String? = null,
        val port: Int = DEFAULT_PORT,
        val assetsDir: String? = null,
        val cacheDir: String? = null,
        val error: String? = null,
    )

    /** 通用的调用结果 */
    data class BridgeResult<T>(
        val ok: Boolean,
        val data: T? = null,
        val error: String? = null,
    )

    // ────────────────────────────────────────────────────────────
    // 启动
    // ────────────────────────────────────────────────────────────

    /**
     * 启动 Python 并完成 setup。幂等。
     *
     * @param context 任意 Context（内部会取 applicationContext）
     * @param port    本地代理端口，默认 [DEFAULT_PORT]
     */
    @Synchronized
    fun start(context: Context, port: Int = DEFAULT_PORT): SetupResult {
        setupResult?.let { return it }

        val appContext = context.applicationContext
        return try {
            // 1. 启动 CPython（Chaquopy 的 AndroidPlatform 会配置好 stdlib 路径）
            if (!Python.isStarted()) {
                Python.start(AndroidPlatform(appContext))
            }
            val py = Python.getInstance()
            python = py

            // 2. 拿到 zero_bridge 模块。它来自 src/main/python/zero_bridge.py，
            //    Chaquopy 会把它编译进 APK 的 Python 资源里。
            val module = py.getModule("zero_bridge")
            bridge = module

            // 3. 找出 pyc 在磁盘上的真实位置。
            //    Chaquopy 把 assets 原样保留在 APK 里，Python 无法直接 import，
            //    所以我们需要把它们解压到可写目录。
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
            val result = SetupResult(ok = false, error = err)
            setupResult = result
            result
        }
    }

    /**
     * 把 APK assets 里 `python-assets/` 下的 pyc 解压到 filesDir。
     *
     * 为什么必须解压
     * ──────────────
     * APK 内的 assets 是 zip 条目，Python 的 import 机制需要真实文件路径。
     * 且 pyc 需要可读的文件系统路径才能被 `importlib` 的 SourceFileLoader 处理。
     *
     * @return 解压后的目录绝对路径
     */
    private fun extractPycAssets(context: Context): String {
        val target = File(context.filesDir, "hipy-pyc")
        // 用 marker 判断是否已解压过（避免每次启动都做 IO）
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

    private const val EXTRACT_MARKER = "python-assets-v2"

    /** 递归复制 assets 下的一棵子树 */
    private fun copyAssetTree(context: Context, assetPath: String, target: File) {
        val children = context.assets.list(assetPath) ?: return
        if (children.isEmpty()) {
            // 是文件
            target.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            return
        }
        // 是目录
        target.mkdirs()
        for (child in children) {
            copyAssetTree(context, "$assetPath/$child", File(target, child))
        }
    }

    private fun parseSetupResult(raw: String): SetupResult {
        return try {
            val obj = JsonParser.parseString(raw).asJsonObject
            SetupResult(
                ok = obj.get("ok")?.asBoolean ?: false,
                pythonVersion = obj.get("python")?.asString,
                port = obj.get("port")?.asInt ?: DEFAULT_PORT,
                assetsDir = obj.get("assets_dir")?.asString,
                cacheDir = obj.get("cache_dir")?.asString,
                error = obj.get("error")?.asString,
            )
        } catch (t: Throwable) {
            SetupResult(ok = false, error = "解析 setup 结果失败: $raw")
        }
    }

    val isReady: Boolean get() = setupResult?.ok == true

    // ────────────────────────────────────────────────────────────
    // IPyLoader 的对应方法
    // ────────────────────────────────────────────────────────────

    /** 对应 `IPyLoader.clear()` */
    @Synchronized
    fun clear(): BridgeResult<Unit> = callRaw("clear") { BridgeResult(true, Unit) }

    /** 对应 `IPyLoader.setConfig(jsonStr)` */
    @Synchronized
    fun setConfig(jsonStr: String?): BridgeResult<Unit> =
        callRaw("set_config", jsonStr ?: "") { BridgeResult(true, Unit) }

    /** 对应 `IPyLoader.setRecentPyKey(key)` */
    @Synchronized
    fun setRecentPyKey(key: String?): BridgeResult<Unit> =
        callRaw("set_recent_py_key", key ?: "") { BridgeResult(true, Unit) }

    /**
     * 对应 `IPyLoader.getSpider(key, cls, ext)`。
     *
     * 注意：返回的不是 Python 对象，而是源的元信息（key + name）。
     * 真正的调用通过 [invoke] 用 method 名字转发。
     * 这样做是因为 PyObject 跨语言传不安全（生命周期难管理）。
     */
    @Synchronized
    fun getSpider(key: String, cls: String? = null, ext: String? = null): BridgeResult<String> {
        val b = bridge ?: return BridgeResult(false, error = "Python 未启动")
        return try {
            val raw = b.callAttr("get_spider", key, cls ?: "", ext ?: "").toString()
            val obj = JsonParser.parseString(raw).asJsonObject
            if (obj.get("ok")?.asBoolean == true) {
                BridgeResult(true, data = obj.get("name")?.asString ?: key)
            } else {
                BridgeResult(false, error = obj.get("error")?.asString)
            }
        } catch (t: Throwable) {
            BridgeResult(false, error = "${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /**
     * 通用方法调用。对应 AVBox `Spider` 的六个方法。
     *
     * @param key     源的 key；多个源并存时按 key 定位，为空时退回最近加载的源
     * @param method  "homeContent" / "homeVideoContent" / "categoryContent" /
     *                "detailContent" / "searchContent" / "playerContent" /
     *                "action" / "liveContent" / "isVideoFormat"
     * @param args    按 Python 侧方法签名顺序排列的参数
     * @return        hipy 返回的 JSON 字符串
     */
    @Synchronized
    fun invoke(key: String?, method: String, vararg args: Any?): BridgeResult<String> {
        val b = bridge ?: return BridgeResult(false, error = "Python 未启动")
        return try {
            val argsJson = gson.toJson(args.toList())
            val raw = if (key.isNullOrBlank()) {
                b.callAttr("invoke", method, argsJson).toString()
            } else {
                b.callAttr("invoke", method, argsJson, key).toString()
            }
            val obj = JsonParser.parseString(raw).asJsonObject
            if (obj.get("ok")?.asBoolean == true) {
                BridgeResult(
                    true,
                    data = obj.get("data")?.takeIf { !it.isJsonNull }?.asString,
                )
            } else {
                val err = obj.get("error")?.asString
                val tb = obj.get("traceback")?.asString
                Log.e(TAG, "invoke($method) failed: $err\n$tb")
                BridgeResult(false, error = err)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "invoke($method) threw", t)
            BridgeResult(false, error = "${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /**
     * 对应 `IPyLoader.proxyInvoke(params)`。
     *
     * 返回 `[statusCode, contentType, data, headers, isBase64]`，
     * 与 AVBox `Spider.proxyLocal()` 的 `Array<Any?>` 契约一致。
     */
    @Synchronized
    fun proxyInvoke(params: Map<String, String>?): Array<Any?>? {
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

    /** `t4_api` 的值：`http://127.0.0.1:{port}/proxy?do=py` */
    @Synchronized
    fun t4Api(): String? {
        val b = bridge ?: return null
        return try {
            b.callAttr("t4_api").toString()
        } catch (t: Throwable) {
            null
        }
    }

    /** 启动自检，返回 JSON 字符串（Python 侧各模块是否可导入） */
    @Synchronized
    fun selfCheck(): String {
        val b = bridge ?: return """{"ready":false,"error":"Python 未启动"}"""
        return try {
            b.callAttr("selfcheck").toString()
        } catch (t: Throwable) {
            """{"ready":false,"error":"${t.message}"}"""
        }
    }

    /** 取回 Python 侧日志（用于打 logcat 或展示到调试页） */
    @Synchronized
    fun logs(): List<String> {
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

    private inline fun callRaw(method: String, vararg args: Any?, onOk: () -> BridgeResult<Unit>): BridgeResult<Unit> {
        val b = bridge ?: return BridgeResult(false, error = "Python 未启动")
        return try {
            b.callAttr(method, *args)
            onOk()
        } catch (t: Throwable) {
            BridgeResult(false, error = "${t.javaClass.simpleName}: ${t.message}")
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
}