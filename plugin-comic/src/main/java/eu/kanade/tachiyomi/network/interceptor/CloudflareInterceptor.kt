package eu.kanade.tachiyomi.network.interceptor

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Mihon 默认客户端里的 Cloudflare 拦截器占位实现。
 *
 * 很多扩展会校验默认 client 的 interceptors 里必须存在同名的
 * CloudflareInterceptor（并自行替换/包裹），因此这里必须保留类名与存在性。
 * 目前仅透传请求；后续如需真正破解 5 秒盾可在这一层接入 WebView。
 */
class CloudflareInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        return chain.proceed(chain.request())
    }
}
