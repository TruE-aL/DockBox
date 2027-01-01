package com.sasa.box.runtime.python

/**
 * 内置/侧载 Python 运行时服务契约。
 *
 * 现在它不再要求运行时编译进主 APK：
 * - 主 App 中的 RemotePythonRuntime 通过 AIDL 连接独立运行时 APK
 * - 运行时 APK 中的 ChaquopyPythonRuntime 在本进程内实现同样的接口
 * 因此影视插件只依赖本接口即可，不感知 Chaquopy 与进程边界。
 */
interface PythonRuntimeService {

    val id: String
    val name: String
    val version: String
    val description: String

    data class StartResult(
        val ok: Boolean,
        val pythonVersion: String? = null,
        val port: Int = DEFAULT_PORT,
        val assetsDir: String? = null,
        val cacheDir: String? = null,
        val error: String? = null,
    )

    data class Result<T>(
        val ok: Boolean,
        val data: T? = null,
        val error: String? = null,
    )

    /**
     * 启动 Python 并完成 setup，幂等。
     */
    fun start(port: Int = DEFAULT_PORT): StartResult

    val isReady: Boolean

    /** 加载一个 spider，返回它的显示名 */
    fun loadSpider(key: String, cls: String? = null, ext: String? = null): Result<String>

    /** 按方法名调用 spider，例如 homeContent / categoryContent / detailContent / playerContent */
    fun invoke(key: String?, method: String, vararg args: Any?): Result<String>

    /** 代理调用，返回 `[statusCode, contentType, data, headers, isBase64]` */
    fun proxyInvoke(params: Map<String, String>?): Array<Any?>?

    /** `t4_api` 的值：`http://127.0.0.1:{port}/proxy?do=py` */
    fun t4Api(): String?

    /** 模块自检，返回 JSON 字符串 */
    fun selfCheck(): String

    /** Python 侧日志 */
    fun logs(): List<String>

    fun clear(): Result<Unit>

    fun setConfig(jsonStr: String?): Result<Unit>

    fun setRecentPyKey(key: String?): Result<Unit>

    companion object {
        const val RUNTIME_ID = "python"
        const val DEFAULT_PORT = 9978
    }
}
