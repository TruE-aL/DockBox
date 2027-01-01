package uy.kohesive.injekt

import com.sasa.box.plugin.comic.network.MihonCookieStore
import kotlinx.serialization.json.Json
import uy.kohesive.injekt.api.InjektScope

/**
 * 宿主提供给 Injekt 兼容层的绑定。
 *
 * 由 ComicHostPlugin.onInstall 在加载任何 Mihon 扩展前调用 install(context)。
 */
object MihonInjektHolder {
    @Volatile
    var appContext: android.content.Context? = null

    /** 扩展通常只需要宽松的 Json；忽略未知字段、兼容非严格 JSON。 */
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun install(context: android.content.Context?) {
        appContext = context?.applicationContext ?: context
        appContext?.let { MihonCookieStore.attach(it) }
    }
}

@Suppress("PropertyName", "unused")
val Injekt: InjektScope by lazy { InjektScope() }
