package com.sasa.box.network

import android.content.Context
import com.sasa.box.ui.calm.CalmImageLoader
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 宿主统一的封面/阅读图片 OkHttpClient。
 *
 * 必须在 CleartextPlatformBridge.install() 之后初始化：这样 OkHttp 的全局 Platform
 * 已是明文白名单桥，http:// 封面源与其它网络请求遵循同一套 allowed/pending 策略。
 * 传入 CalmImageLoader 后由 sasa-ui 共享（含内存 LRU、磁盘缓存与取消）。
 */
object DockBoxImageHttp {

    private const val COVER_CACHE_DIR = "covers"
    private const val COVER_CACHE_BYTES = 64L * 1024L * 1024L

    @Volatile
    private var client: OkHttpClient? = null

    fun init(context: Context): OkHttpClient {
        client?.let { return it }
        synchronized(this) {
            client?.let { return it }
            val created = OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
            val coverDir = File(context.applicationContext.cacheDir, COVER_CACHE_DIR)
            CalmImageLoader.init(
                httpClient = created,
                diskCacheDir = coverDir,
                diskLimitBytes = COVER_CACHE_BYTES,
            )
            client = created
            return created
        }
    }

    fun requireClient(): OkHttpClient =
        client ?: error("DockBoxImageHttp 尚未初始化")
}
