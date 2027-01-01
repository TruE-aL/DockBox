package com.sasa.box.plugin.comic.network

import android.content.Context
import android.util.Log
import com.sasa.box.kernel.security.EncryptedTextFile
import com.sasa.box.kernel.security.SecretBox
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File

/**
 * 可持久化的 CookieJar（JSON 文件）。
 *
 * 同时服务于 Mihon 扩展与 Venera JS 源：
 * - OkHttp 请求自动存取
 * - 网页登录结束后从 WebView CookieManager 导入
 * - 进程重启后仍然有效（登录态不丢）
 */
class PersistentCookieJar(private val file: File?) : CookieJar {

    private val cookies = ArrayList<Cookie>()

    private val storage: EncryptedTextFile? = file?.let {
        EncryptedTextFile(it, SecretBox) { msg ->
            Log.w("DockBox/Cookies", msg)
        }
    }

    init {
        load()
    }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        cookies.forEach { incoming ->
            this.cookies.removeAll { old ->
                old.name == incoming.name &&
                    old.domain == incoming.domain &&
                    old.path == incoming.path
            }
            this.cookies.add(incoming)
        }
        persist()
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        purgeExpired()
        return cookies.filter { it.matches(url) }
    }

    @Synchronized
    fun matching(url: HttpUrl): List<Cookie> {
        purgeExpired()
        return cookies.filter { it.matches(url) }
    }

    /** 把 WebView 的 `name=value; ...` Cookie 头导入到此 jar。 */
    @Synchronized
    fun addPairs(urlString: String, pairs: List<Pair<String, String>>) {
        val url = urlString.toHttpUrlOrNull() ?: return
        if (pairs.isEmpty()) return
        pairs.forEach { (rawName, rawValue) ->
            val name = rawName.trim()
            if (name.isEmpty()) return@forEach
            val value = rawValue.trim()
            this.cookies.removeAll { old ->
                old.name == name && old.domain == url.host && old.path == "/"
            }
            val built = runCatching {
                Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain(url.host)
                    .path("/")
                    .build()
            }.getOrNull() ?: return@forEach
            this.cookies.add(built)
        }
        persist()
    }

    /** Venera `Cookie` 结构。 */
    data class CookieSpec(
        val name: String,
        val value: String,
        val domain: String? = null,
    )

    @Synchronized
    fun addSpecs(urlString: String, specs: List<CookieSpec>) {
        val url = urlString.toHttpUrlOrNull() ?: return
        if (specs.isEmpty()) return
        specs.forEach { spec ->
            val name = spec.name.trim()
            if (name.isEmpty()) return@forEach
            val rawDomain = spec.domain?.trim()?.trimStart('.')
            val domain = rawDomain?.takeIf { it.isNotEmpty() } ?: url.host
            val hostOnly = rawDomain.isNullOrEmpty()
            this.cookies.removeAll { old ->
                old.name == name && old.domain == domain && old.path == "/"
            }
            val built = runCatching {
                Cookie.Builder()
                    .name(name)
                    .value(spec.value)
                    .apply {
                        if (hostOnly) hostOnlyDomain(domain) else domain(domain)
                    }
                    .path("/")
                    .build()
            }.getOrNull() ?: return@forEach
            this.cookies.add(built)
        }
        persist()
    }

    @Synchronized
    fun deleteForUrl(urlString: String) {
        val url = urlString.toHttpUrlOrNull() ?: return
        val host = url.host
        val removed = this.cookies.removeAll { cookie ->
            val d = cookie.domain
            host == d || host.endsWith(".$d") || d.endsWith(".$host")
        }
        if (removed) persist()
    }

    @Synchronized
    fun clear() {
        if (cookies.isEmpty()) return
        cookies.clear()
        persist()
    }

    @Synchronized
    fun snapshot(): List<Cookie> {
        purgeExpired()
        return cookies.toList()
    }

    private fun purgeExpired() {
        val now = System.currentTimeMillis()
        val removed = cookies.removeAll { cookie ->
            cookie.expiresAt != Long.MAX_VALUE && cookie.expiresAt <= now
        }
        if (removed) persist()
    }

    private fun load() {
        val store = storage ?: return
        val target = file ?: return
        if (!target.isFile) return
        // 旧明文 JSON 文件会自动加密写回后返回明文；已加密则透明解密
        val text = runCatching { store.read() }.getOrNull() ?: return
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonArray ?: return
        root.forEach { element ->
            val obj = element as? JsonObject ?: return@forEach
            parseCookie(obj)?.let { cookies.add(it) }
        }
    }

    private fun parseCookie(obj: JsonObject): Cookie? = runCatching {
        val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return null
        val value = obj["value"]?.jsonPrimitive?.contentOrNull ?: ""
        val domain = obj["domain"]?.jsonPrimitive?.contentOrNull ?: return null
        val path = obj["path"]?.jsonPrimitive?.contentOrNull ?: "/"
        val expiresAt = obj["expiresAt"]?.jsonPrimitive?.longOrNull ?: Long.MAX_VALUE
        val secure = obj["secure"]?.jsonPrimitive?.booleanOrNull ?: false
        val httpOnly = obj["httpOnly"]?.jsonPrimitive?.booleanOrNull ?: false
        val hostOnly = obj["hostOnly"]?.jsonPrimitive?.booleanOrNull ?: false
        val builder = Cookie.Builder()
            .name(name)
            .value(value)
            .apply {
                if (hostOnly) hostOnlyDomain(domain) else domain(domain)
            }
            .path(path)
        if (expiresAt != Long.MAX_VALUE) builder.expiresAt(expiresAt)
        if (secure) builder.secure()
        if (httpOnly) builder.httpOnly()
        builder.build()
    }.getOrNull()

    private fun persist() {
        val store = storage ?: return
        val payload = buildJsonArray {
            cookies.forEach { cookie ->
                add(
                    buildJsonObject {
                        put("name", cookie.name)
                        put("value", cookie.value)
                        put("domain", cookie.domain)
                        put("path", cookie.path)
                        put("expiresAt", cookie.expiresAt)
                        put("secure", cookie.secure)
                        put("httpOnly", cookie.httpOnly)
                        put("hostOnly", cookie.hostOnly)
                    },
                )
            }
        }
        runCatching { store.write(payload.toString()) }
    }
}

/**
 * Mihon 扩展使用的全局 Cookie 存储。安装插件时绑定到宿主私有目录。
 */
object MihonCookieStore {

    @Volatile
    private var current: PersistentCookieJar = PersistentCookieJar(null)

    fun attach(context: Context) {
        runCatching {
            current = PersistentCookieJar(File(context.filesDir, "mihon-cookies.json"))
        }
    }

    val jar: PersistentCookieJar get() = current
}

/** 始终转发到当前 [MihonCookieStore.jar] 的 CookieJar，保证客户端先于安装创建也能持久化。 */
object MihonCookieJar : CookieJar {
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        MihonCookieStore.jar.saveFromResponse(url, cookies)
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        MihonCookieStore.jar.loadForRequest(url)
}
