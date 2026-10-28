package eu.kanade.tachiyomi.network

import okhttp3.CookieJar
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * Mihon 网络兼容层。
 *
 * 第三方源里常见写法：
 * ```
 * client.newCall(request).execute()
 * client.newCall(request).await()      // ← 这个需要扩展函数
 * ```
 * 所以除了 OkHttpClient，还要提供 `.await()` 扩展。
 */
object NetworkHelper {

    /**
     * 全局共享的 OkHttpClient。
     *
     * 注意：Mihon 的 NetworkHelper 是懒加载单例，
     * 第三方源通过 `NetworkHelper.client` 拿。这里保持一致。
     */
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .cookieJar(CookieJar.NO_COOKIES)
            .build()
    }

    /** 默认请求头。Mihon 里是 Chrome UA */
    val defaultHeaders: Headers by lazy {
        Headers.Builder()
            .add("User-Agent", USER_AGENT)
            .build()
    }

    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    /** 同步执行，供源内部使用 */
    fun execute(request: Request): Response = client.newCall(request).execute()
}