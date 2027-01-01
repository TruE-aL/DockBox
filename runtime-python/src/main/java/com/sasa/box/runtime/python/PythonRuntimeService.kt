package com.sasa.box.runtime.python

import com.sasa.box.kernel.runtime.RuntimeService

/**
 * 内置 Python 运行时服务契约。
 *
 * 由 Chaquopy 在编译期提供 CPython 解释器与依赖，运行期只负责执行
 * hipy / CatVod 系的 Python 源。它不参与插件树，不能被卸载或替换，
 * 因此 HOST 插件必须把它当作宿主能力来依赖，而不是当作可下载插件。
 */
interface PythonRuntimeService : RuntimeService {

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
     * Python.start() 是重量级操作，宿主应在首次真正需要源时才调用。
     */
    fun start(port: Int = DEFAULT_PORT): StartResult

    /** 是否已经启动并完成 setup */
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
        /** 运行时服务 id，用于 kernel.runtime("python") 查询 */
        const val RUNTIME_ID = "python"

        /** hipy 默认端口，与 base/localProxy.pyc 里的 `_proxy_port = 9978` 一致 */
        const val DEFAULT_PORT = 9978
    }
}
