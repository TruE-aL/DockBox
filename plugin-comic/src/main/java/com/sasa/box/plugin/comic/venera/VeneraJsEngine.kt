package com.sasa.box.plugin.comic.venera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.source.SourceAccountState
import com.sasa.box.kernel.source.SourceField
import com.sasa.box.kernel.source.SourceFieldOption
import com.sasa.box.kernel.source.SourceFieldType
import com.sasa.box.kernel.source.SourceLoginMethod
import com.sasa.box.plugin.comic.network.PersistentCookieJar
import com.whl.quickjs.wrapper.JSArray
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.JSFunction
import com.whl.quickjs.wrapper.JSObject
import com.whl.quickjs.wrapper.QuickJSContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Comment
import org.jsoup.nodes.DataNode
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.nio.charset.Charset
import java.security.MessageDigest
import java.security.spec.PKCS8EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

class VeneraJsException(message: String, cause: Throwable? = null) : Exception(message, cause)

private val MODIFY_IMAGE_WRAPPER = """
(function() {
  globalThis.__dockboxModifyResult = null;
  globalThis.__dockboxModifyError = null;
  try {
    if (typeof Image === 'undefined') throw new Error('Image API unavailable');
    globalThis.Image = Image;
    var fn = (new Function(globalThis.__dockboxModifyScript + "\n; return typeof modifyImage === 'function' ? modifyImage : null;"))();
    if (typeof fn !== 'function') throw new Error('modifyImage is not defined');
    var image = new Image(globalThis.__dockboxModifyKey);
    var output = fn(image);
    if (output && typeof output.then === 'function') throw new Error('async modifyImage is not supported');
    globalThis.__dockboxModifyResult = (output && output.key != null) ? output.key : null;
  } catch (e) {
    globalThis.__dockboxModifyError = (e && e.stack) ? String(e.stack) : String(e);
  }
})();
""".trimIndent()

private data class NativeImageSlot(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
)

/**
 * Venera `Image` 原生操作的最小实现，对应 init.js 里的 Image 类：
 * copyRange / copyAndRotate90 / fillImageAt / fillImageRangeAt / getWidth / getHeight / emptyImage。
 */
private class NativeImageStore {
    val images = HashMap<Int, NativeImageSlot>()
    private var nextKey = 0

    fun put(image: NativeImageSlot): Int {
        val key = nextKey++
        images[key] = image
        return key
    }

    fun handle(message: Map<*, *>): Any? {
        fun keyOf(): Int = (message["key"] as? Number)?.toInt() ?: -1
        fun intOf(name: String): Int = (message[name] as? Number)?.toInt() ?: 0
        return when (message["function"]?.toString()) {
            "copyRange" -> {
                val src = images[keyOf()] ?: return null
                val x = intOf("x")
                val y = intOf("y")
                val width = intOf("width")
                val height = intOf("height")
                if (x < 0 || y < 0 || width < 0 || height < 0 ||
                    x + width > src.width || y + height > src.height
                ) return null
                val data = IntArray(width * height)
                for (row in 0 until height) {
                    System.arraycopy(src.pixels, (y + row) * src.width + x, data, row * width, width)
                }
                put(NativeImageSlot(width, height, data))
            }
            "copyAndRotate90" -> {
                val src = images[keyOf()] ?: return null
                val data = IntArray(src.width * src.height)
                for (j in 0 until src.height) {
                    val srcRow = j * src.width
                    for (i in 0 until src.width) {
                        data[i * src.height + src.height - j - 1] = src.pixels[srcRow + i]
                    }
                }
                put(NativeImageSlot(src.height, src.width, data))
            }
            "fillImageAt" -> {
                val dst = images[keyOf()] ?: return null
                val src = images[(message["image"] as? Number)?.toInt() ?: -1] ?: return null
                val x = intOf("x")
                val y = intOf("y")
                if (x < 0 || y < 0 || x + src.width > dst.width || y + src.height > dst.height) return null
                for (row in 0 until src.height) {
                    System.arraycopy(
                        src.pixels,
                        row * src.width,
                        dst.pixels,
                        (y + row) * dst.width + x,
                        src.width,
                    )
                }
                null
            }
            "fillImageRangeAt" -> {
                val dst = images[keyOf()] ?: return null
                val src = images[(message["image"] as? Number)?.toInt() ?: -1] ?: return null
                val x = intOf("x")
                val y = intOf("y")
                val srcX = intOf("srcX")
                val srcY = intOf("srcY")
                val width = intOf("width")
                val height = intOf("height")
                if (x < 0 || y < 0 || srcX < 0 || srcY < 0 ||
                    width < 0 || height < 0 ||
                    x + width > dst.width || y + height > dst.height ||
                    srcX + width > src.width || srcY + height > src.height
                ) return null
                for (row in 0 until height) {
                    System.arraycopy(
                        src.pixels,
                        (srcY + row) * src.width + srcX,
                        dst.pixels,
                        (y + row) * dst.width + x,
                        width,
                    )
                }
                null
            }
            "getWidth" -> images[keyOf()]?.width
            "getHeight" -> images[keyOf()]?.height
            "emptyImage" -> {
                val width = intOf("width")
                val height = intOf("height")
                if (width <= 0 || height <= 0 || width.toLong() * height > 64_000_000L) return null
                put(NativeImageSlot(width, height, IntArray(width * height)))
            }
            else -> null
        }
    }
}

data class VeneraSettingMeta(
    val key: String,
    val title: String,
    val type: String,
    val defaultValue: String,
    val defaultType: String,
    val options: List<Pair<String, String>>,
    val description: String?,
)

data class VeneraExploreMeta(
    val index: Int,
    val title: String,
    val type: String,
)

data class VeneraAccountMeta(
    val hasPassword: Boolean,
    val webLoginUrl: String?,
    val hasCheckStatus: Boolean,
    val hasOnLoginSuccess: Boolean,
    val cookieFields: List<String>?,
    val hasCookieValidate: Boolean,
    val registerWebsite: String?,
    val hasLogout: Boolean,
)

data class VeneraSourceMeta(
    val name: String,
    val key: String,
    val version: String,
    val minAppVersion: String?,
    val url: String,
    val settings: List<VeneraSettingMeta>,
    val explore: List<VeneraExploreMeta>,
    val hasSearch: Boolean,
    val account: VeneraAccountMeta?,
    val hasCategory: Boolean,
    val hasFavorites: Boolean,
    val hasComments: Boolean,
    val hasThumbnailLoader: Boolean,
)

data class VeneraComic(
    val id: String,
    val title: String,
    val subtitle: String?,
    val cover: String?,
    val coverHeaders: Map<String, String>,
    val tags: List<String>,
    val description: String?,
    val maxPage: Int? = null,
)

data class VeneraChapter(
    val id: String,
    val title: String,
    val group: String?,
)

data class VeneraDetail(
    val comic: VeneraComic,
    val chapters: List<VeneraChapter>,
    val tagMap: Map<String, List<String>>,
    val subId: String?,
)

data class VeneraPages(
    val keys: List<String>,
    val urls: List<String>,
    val hasImageLoader: Boolean,
)

data class VeneraResolvedImage(
    val url: String,
    val headers: Map<String, String>,
    val hasTransform: Boolean,
    val modifyImage: String? = null,
    val hasFallback: Boolean = false,
)

data class VeneraPageResult(
    val comics: List<VeneraComic>,
    val maxPage: Any?,
)

/**
 * 在宿主提供的 QuickJS 上运行 Venera ComicSource（JavaScript）。
 *
 * 每个源实例独占一个引擎线程与 QuickJS 上下文：
 * - QuickJS 是单线程的，所有访问都串行投递到专用线程
 * - 原生桥 `sendMessage` 同步执行 HTTP / HTML / 加密等操作，JS 侧用 await 等待
 * - 数据与会话 Cookie 按源 key 持久化到宿主私有目录
 */
class VeneraJsEngine(
    val sourceKey: String,
    filesDir: File?,
    private val pluginContext: PluginContext?,
) : Closeable {

    private val safeKey = sourceKey.replace(Regex("[^A-Za-z0-9._-]"), "_")
    private val dataStore: VeneraSourceStore = VeneraSourceStore(
        filesDir?.let { File(File(it, "venera-data").apply { mkdirs() }, "$safeKey.json") },
    )
    private val cookieJar: PersistentCookieJar = PersistentCookieJar(
        filesDir?.let { File(File(it, "venera-cookies").apply { mkdirs() }, "$safeKey.json") },
    )

    /** 单源引擎单线程执行，用 ThreadLocal 传递本次请求手写的 Cookie 给网络拦截器 */
    private val manualCookie = ThreadLocal<String?>()
    private val manualCookieHost = ThreadLocal<String?>()

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .addNetworkInterceptor { chain ->
            // 源脚本手写的 Cookie 与持久 CookieJar 合并（与 Venera 的 CookieManagerSql 行为一致），
            // 只在原始 host 上生效，重定向到其他域名时不泄漏。
            val manual = manualCookie.get()
            val host = manualCookieHost.get()
            val request = chain.request()
            if (manual.isNullOrBlank() ||
                (host != null && !request.url.host.equals(host, ignoreCase = true))
            ) {
                chain.proceed(request)
            } else {
                val existing = request.header("Cookie")
                val merged = if (existing.isNullOrBlank()) manual else "$manual; $existing"
                chain.proceed(request.newBuilder().header("Cookie", merged).build())
            }
        }
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(2, TimeUnit.MINUTES)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val threadName = "dockbox-venera-$safeKey"
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, threadName).apply { isDaemon = true }
    }

    @Volatile
    private var destroyed = false

    private var qjs: QuickJSContext? = null
    private var initialized = false

    private var metadata: VeneraSourceMeta? = null
    private val settingsDefaults = LinkedHashMap<String, Any?>()
    private var sourceInitPending = false

    private val documents = LinkedHashMap<Int, HtmlDocumentState>()

    private class HtmlDocumentState(val doc: Document) {
        val elements = ArrayList<Element?>()
        val nodes = ArrayList<Node?>()
    }

    private fun <T> onEngine(block: () -> T): T {
        if (Thread.currentThread().name == threadName) return block()
        val future = executor.submit(Callable { block() })
        try {
            return future.get()
        } catch (e: ExecutionException) {
            val cause = e.cause ?: e
            if (cause is RuntimeException) throw cause
            throw VeneraJsException(cause.message ?: cause.javaClass.simpleName, cause)
        }
    }

    private fun log(message: String) {
        runCatching { pluginContext?.log("host.comic", message) }
    }

    private fun ensureInit() {
        if (initialized) return
        val ctx = QuickJSContext.create()
        ctx.setMemoryLimit(64 * 1024 * 1024)
        ctx.setEnableStackTrace(true)
        qjs = ctx
        val global = ctx.getGlobalObject()
        global.setProperty("appVersion", APP_VERSION)
        global.setProperty(
            "sendMessage",
            object : JSCallFunction {
                override fun call(vararg args: Any?): Any? = handleSendMessage(args)
            },
        )
        ctx.evaluate(VeneraJsInit.script, "<venera-init>")
        installConsole(ctx)
        initialized = true
    }

    /** 注入 console.*，避免源脚本里的 console.log/error 触发 ReferenceError。 */
    private fun installConsole(ctx: QuickJSContext) {
        val console = ctx.createNewJSObject()
        fun install(name: String) {
            console.setProperty(
                name,
                object : JSCallFunction {
                    override fun call(vararg args: Any?): Any? {
                        val text = args.joinToString(" ") { arg ->
                            when (val value = fromJs(arg)) {
                                null -> "null"
                                is ByteArray -> "[ArrayBuffer ${value.size}]"
                                else -> value.toString()
                            }
                        }
                        log("JS console.$name: $text")
                        return null
                    }
                },
            )
        }
        listOf("log", "info", "warn", "error", "debug").forEach(::install)
        ctx.getGlobalObject().setProperty("console", console)
        runCatching { console.release() }
    }

    // ────────────────────────────────────────────────
    // 源加载与元数据
    // ────────────────────────────────────────────────

    fun loadSource(jsCode: String, className: String): VeneraSourceMeta = onEngine {
        ensureInit()
        val ctx = qjs ?: throw VeneraJsException("JS 引擎尚未初始化")
        val cleaned = jsCode.removePrefix("\uFEFF").replace("\r\n", "\n")
        val script = """
            (function() {
                globalThis.__source = undefined;
                $cleaned
                globalThis.__source = new $className();
                if (!ComicSource.sources) ComicSource.sources = {};
                ComicSource.sources[globalThis.__source.key] = globalThis.__source;
            })();
        """.trimIndent()
        try {
            ctx.evaluate(script, "$className.js")
        } catch (e: Throwable) {
            throw VeneraJsException("加载 Venera 源失败：${cleanError(e)}", e)
        }
        val metaMap = evalValue("__dockboxMeta()", "meta") as? Map<*, *>
            ?: throw VeneraJsException("无法读取源元数据")
        val meta = parseMeta(metaMap)
        metadata = meta
        settingsDefaults.clear()
        meta.settings.forEach { setting ->
            val value: Any? = when (setting.type) {
                "switch" -> setting.defaultValue.equals("true", ignoreCase = true)
                else -> when (setting.defaultType) {
                    "number" -> setting.defaultValue.toLongOrNull()
                        ?: setting.defaultValue.toDoubleOrNull()
                        ?: setting.defaultValue
                    else -> setting.defaultValue
                }
            }
            settingsDefaults[setting.key] = value
        }
        // init() 可能发起网络请求（例如拷贝源刷新 API 地址），延迟到首次使用源时执行，
        // 避免启动恢复已安装源时被慢网络卡住。
        sourceInitPending = true
        val minApp = meta.minAppVersion
        if (!minApp.isNullOrBlank() && compareVersion(minApp, APP_VERSION) > 0) {
            log("Venera 源 ${meta.name} 要求 App 版本 $minApp，当前模拟版本 $APP_VERSION，仍尝试加载")
        }
        meta
    }

    private fun compareVersion(a: String, b: String): Int {
        fun parts(s: String) = s.substringBefore('-').substringBefore('+')
            .split('.').mapNotNull { it.toIntOrNull() }
        val pa = parts(a)
        val pb = parts(b)
        val size = maxOf(pa.size, pb.size)
        for (i in 0 until size) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    private fun parseMeta(map: Map<*, *>): VeneraSourceMeta {
        val settings = (map["settings"] as? List<*>)?.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val key = m["key"]?.toString() ?: return@mapNotNull null
            val options = (m["options"] as? List<*>)?.mapNotNull { option ->
                val om = option as? Map<*, *> ?: return@mapNotNull null
                SourceFieldOption(
                    value = om["value"]?.toString() ?: "",
                    label = om["text"]?.toString() ?: (om["value"]?.toString() ?: ""),
                )
            }.orEmpty()
            VeneraSettingMeta(
                key = key,
                title = m["title"]?.toString() ?: key,
                type = m["type"]?.toString() ?: "input",
                defaultValue = m["defaultValue"]?.toString() ?: "",
                defaultType = m["defaultType"]?.toString() ?: "string",
                options = options.map { it.value to it.label },
                description = m["description"]?.toString()?.takeIf { it.isNotBlank() },
            )
        }.orEmpty()

        val explore = (map["explore"] as? List<*>)?.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            VeneraExploreMeta(
                index = (m["index"] as? Number)?.toInt() ?: return@mapNotNull null,
                title = m["title"]?.toString() ?: "",
                type = m["type"]?.toString() ?: "",
            )
        }.orEmpty()

        val account = (map["account"] as? Map<*, *>)?.let { am ->
            VeneraAccountMeta(
                hasPassword = am["hasPassword"] == true,
                webLoginUrl = am["webLoginUrl"]?.toString()?.takeIf { it.isNotBlank() },
                hasCheckStatus = am["hasCheckStatus"] == true,
                hasOnLoginSuccess = am["hasOnLoginSuccess"] == true,
                cookieFields = (am["cookieFields"] as? List<*>)?.mapNotNull { it?.toString() },
                hasCookieValidate = am["hasCookieValidate"] == true,
                registerWebsite = am["registerWebsite"]?.toString()?.takeIf { it.isNotBlank() },
                hasLogout = am["hasLogout"] == true,
            )
        }

        return VeneraSourceMeta(
            name = map["name"]?.toString()?.takeIf { it.isNotBlank() } ?: sourceKey,
            key = map["key"]?.toString()?.takeIf { it.isNotBlank() } ?: sourceKey,
            version = map["version"]?.toString() ?: "1.0.0",
            minAppVersion = map["minAppVersion"]?.toString()?.takeIf { it.isNotBlank() },
            url = map["url"]?.toString() ?: "",
            settings = settings,
            explore = explore,
            hasSearch = map["hasSearch"] == true,
            account = account,
            hasCategory = map["hasCategory"] == true,
            hasFavorites = map["hasFavorites"] == true,
            hasComments = map["hasComments"] == true,
            hasThumbnailLoader = map["hasThumbnailLoader"] == true,
        )
    }

    // ────────────────────────────────────────────────
    // 内容接口
    // ────────────────────────────────────────────────

    private fun ensureSourceInit() {
        if (!sourceInitPending) return
        sourceInitPending = false
        runCatching {
            callAsync("(typeof __source.init === 'function' ? __source.init() : null)")
        }.onFailure { log("Venera 源 init 失败：${cleanError(it)}") }
    }

    fun loadExplore(index: Int, page: Int): VeneraPageResult = onEngine {
        ensureInit()
        ensureSourceInit()
        val map = callAsync("__dockboxLoadExplore($index, $page)") as? Map<*, *> ?: return@onEngine VeneraPageResult(
            emptyList(),
            null,
        )
        VeneraPageResult(
            comics = parseComics(map["comics"]),
            maxPage = map["maxPage"],
        )
    }

    fun search(query: String, page: Int): VeneraPageResult = onEngine {
        ensureInit()
        ensureSourceInit()
        val map = callAsync("__dockboxSearch(${jsString(query)}, $page)") as? Map<*, *> ?: return@onEngine VeneraPageResult(
            emptyList(),
            null,
        )
        VeneraPageResult(
            comics = parseComics(map["comics"]),
            maxPage = map["maxPage"],
        )
    }

    fun loadDetail(id: String): VeneraDetail = onEngine {
        ensureInit()
        ensureSourceInit()
        val map = callAsync("__dockboxLoadDetail(${jsString(id)})") as? Map<*, *>
            ?: throw VeneraJsException("无法读取漫画详情")
        val rawChapters = map["chapters"] as? List<*>
        val chapters = rawChapters?.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val cid = m["id"]?.toString() ?: return@mapNotNull null
            VeneraChapter(
                id = cid,
                title = m["title"]?.toString() ?: cid,
                group = m["group"]?.toString()?.takeIf { it.isNotBlank() },
            )
        }.orEmpty()
        val tagMap = LinkedHashMap<String, List<String>>()
        (map["tagMap"] as? Map<*, *>)?.forEach { (k, v) ->
            val key = k?.toString() ?: return@forEach
            val list = (v as? List<*>)?.mapNotNull { it?.toString() }.orEmpty()
            if (list.isNotEmpty()) tagMap[key] = list
        }
        val tags = (map["tags"] as? List<*>)?.mapNotNull { it?.toString() }.orEmpty()
        val comic = VeneraComic(
            id = id,
            title = map["title"]?.toString()?.ifBlank { id } ?: id,
            subtitle = map["subtitle"]?.toString()?.takeIf { it.isNotBlank() },
            cover = map["cover"]?.toString()?.takeIf { it.isNotBlank() },
            coverHeaders = parseStringMap(map["coverHeaders"]),
            tags = tags,
            description = map["description"]?.toString()?.takeIf { it.isNotBlank() },
        )
        VeneraDetail(
            comic = comic,
            chapters = chapters,
            tagMap = tagMap,
            subId = map["subId"]?.toString()?.takeIf { it.isNotBlank() },
        )
    }

    fun loadPages(comicId: String, epId: String?): VeneraPages = onEngine {
        ensureInit()
        ensureSourceInit()
        val list = callAsync(
            "__dockboxLoadPages(${jsString(comicId)}, ${jsNullableString(epId)})",
        ) as? List<*> ?: emptyList<Any?>()
        val keys = ArrayList<String>(list.size)
        val urls = ArrayList<String>(list.size)
        list.forEach { item ->
            val map = item as? Map<*, *> ?: return@forEach
            val key = map["key"]?.toString().orEmpty()
            val url = map["url"]?.toString().orEmpty()
            keys.add(key)
            urls.add(url)
        }
        val hasLoader = runCatching { evalValue("__dockboxHasImageLoader()", "hasLoader") == true }.getOrDefault(false)
        VeneraPages(keys = keys, urls = urls, hasImageLoader = hasLoader)
    }

    fun resolveImage(comicId: String, epId: String?, imageKey: String): VeneraResolvedImage = onEngine {
        ensureInit()
        ensureSourceInit()
        val map = callAsync(
            "__dockboxResolveImage(${jsString(comicId)}, ${jsNullableString(epId)}, ${jsString(imageKey)})",
        ) as? Map<*, *> ?: return@onEngine VeneraResolvedImage(imageKey, emptyMap(), false)
        parseResolvedImage(map, imageKey)
    }

    fun resolveImageFallback(comicId: String, epId: String?, imageKey: String): VeneraResolvedImage = onEngine {
        ensureInit()
        ensureSourceInit()
        val map = callAsync(
            "__dockboxResolveImageFallback(${jsString(comicId)}, ${jsNullableString(epId)}, ${jsString(imageKey)})",
        ) as? Map<*, *> ?: return@onEngine VeneraResolvedImage(imageKey, emptyMap(), false)
        parseResolvedImage(map, imageKey)
    }

    private fun parseResolvedImage(map: Map<*, *>, fallbackUrl: String): VeneraResolvedImage =
        VeneraResolvedImage(
            url = map["url"]?.toString()?.takeIf { it.isNotBlank() } ?: fallbackUrl,
            headers = parseStringMap(map["headers"]),
            hasTransform = map["hasTransform"] == true,
            modifyImage = map["modifyImage"]?.toString()?.takeIf { it.isNotBlank() },
            hasFallback = map["hasFallback"] == true,
        )

    /** 当前源 CookieJar 对某个 URL 生效的 Cookie 请求头（图片下载等绕过 JS HTTP 桥时使用）。 */
    fun cookieHeader(url: String): String? {
        val httpUrl = url.toHttpUrlOrNull() ?: return null
        val cookies = runCatching { cookieJar.matching(httpUrl) }.getOrNull().orEmpty()
        if (cookies.isEmpty()) return null
        return cookies.joinToString("; ") { "${it.name}=${it.value}" }
    }

    private fun jsNullableString(value: String?): String =
        if (value == null) "null" else jsString(value)

    fun applyImageTransform(
        imageKey: String,
        bytes: ByteArray,
        applyOnResponse: Boolean = true,
        modifyImageScript: String? = null,
    ): ByteArray? = onEngine {
        ensureInit()
        var current = bytes
        if (applyOnResponse) {
            val ctx = qjs ?: return@onEngine null
            runCatching {
                ctx.getGlobalObject().setProperty("__dockboxTransformInput", current)
            }.getOrNull()
            val result = runCatching {
                callAsync("__dockboxApplyTransform(${jsString(imageKey)}, globalThis.__dockboxTransformInput)")
            }.getOrNull()
            runCatching { ctx.evaluate("globalThis.__dockboxTransformInput = null;", "clean") }
            if (result is ByteArray) current = result
        }
        if (!modifyImageScript.isNullOrBlank()) {
            val modified = runCatching {
                applyModifyImageScript(current, modifyImageScript)
            }.getOrNull()
            if (modified != null) current = modified
        }
        current
    }

    /**
     * 执行 Venera 的 `onImageLoad` 返回的 `modifyImage` 脚本（如 JMComic 的区块重排）。
     *
     * 脚本在一个临时 QuickJS 上下文中运行，只实现 `sendMessage({method:"image"})` 系列像素操作，
     * 与 Venera 的独立 Isolate 生命周期一致；结果编码为 PNG 字节返回给图片缓存。
     */
    private fun applyModifyImageScript(data: ByteArray, script: String): ByteArray? {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: return null
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) {
            bitmap.recycle()
            return null
        }
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()

        val store = NativeImageStore()
        val inputKey = store.put(NativeImageSlot(width, height, pixels))
        val ctx = try {
            QuickJSContext.create()
        } catch (e: Throwable) {
            log("modifyImage 创建上下文失败：${cleanError(e)}")
            return null
        }
        try {
            ctx.setMemoryLimit(64 * 1024 * 1024)
            ctx.setEnableStackTrace(true)
            val global = ctx.getGlobalObject()
            global.setProperty("appVersion", APP_VERSION)
            global.setProperty(
                "sendMessage",
                object : JSCallFunction {
                    override fun call(vararg args: Any?): Any? {
                        val message = fromJs(args.firstOrNull()) as? Map<*, *> ?: return null
                        if (message["method"]?.toString() != "image") return null
                        return store.handle(message)
                    }
                },
            )
            ctx.evaluate(VeneraJsInit.script, "<venera-init-image>")
            installConsole(ctx)
            global.setProperty("__dockboxModifyScript", script)
            global.setProperty("__dockboxModifyKey", inputKey)
            ctx.evaluate(MODIFY_IMAGE_WRAPPER, "<modify-image>")
            val error = fromJs(ctx.evaluate("globalThis.__dockboxModifyError || null", "modify-error"))
            if (error != null && error.toString().isNotBlank()) {
                log("modifyImage 失败：$error")
                return null
            }
            val resultKey = (fromJs(ctx.evaluate("globalThis.__dockboxModifyResult", "modify-result")) as? Number)?.toInt()
                ?: return null
            val output = store.images.remove(resultKey) ?: return null
            store.images.clear()
            val outBitmap = Bitmap.createBitmap(output.width, output.height, Bitmap.Config.ARGB_8888)
            outBitmap.setPixels(output.pixels, 0, output.width, 0, 0, output.width, output.height)
            val out = ByteArrayOutputStream()
            val ok = outBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            outBitmap.recycle()
            return if (ok && out.size() > 0) out.toByteArray() else null
        } catch (e: Throwable) {
            log("modifyImage 异常：${cleanError(e)}")
            return null
        } finally {
            runCatching { ctx.destroy() }
        }
    }

    // ────────────────────────────────────────────────
    // 账号 / 设置
    // ────────────────────────────────────────────────

    fun configFields(): List<SourceField> = onEngine {
        ensureInit()
        val meta = metadata ?: return@onEngine emptyList()
        meta.settings.mapNotNull { setting ->
            when (setting.type) {
                "callback" -> return@mapNotNull null
                "switch" -> {
                    val current = dataStore.settingValue(setting.key)
                    val value = when (current) {
                        null -> settingsDefaults[setting.key]
                        else -> current
                    }
                    SourceField(
                        key = setting.key,
                        title = setting.title,
                        value = (value == true || value?.toString() == "true").toString(),
                        summary = setting.description,
                        type = SourceFieldType.SWITCH,
                    )
                }
                "select" -> {
                    val current = dataStore.settingValue(setting.key) ?: settingsDefaults[setting.key]
                    SourceField(
                        key = setting.key,
                        title = setting.title,
                        value = current?.toString() ?: setting.defaultValue,
                        summary = setting.description,
                        type = SourceFieldType.SELECT,
                        options = setting.options.map { (v, l) -> SourceFieldOption(v, l) },
                    )
                }
                else -> {
                    val current = dataStore.settingValue(setting.key) ?: settingsDefaults[setting.key]
                    val text = current?.toString() ?: setting.defaultValue
                    val secret = isSecretSetting(setting)
                    SourceField(
                        key = setting.key,
                        title = setting.title,
                        value = text,
                        summary = setting.description,
                        type = if (secret) SourceFieldType.PASSWORD else SourceFieldType.TEXT,
                    )
                }
            }
        }
    }

    private fun isSecretSetting(setting: VeneraSettingMeta): Boolean {
        val k = setting.key.lowercase(Locale.ROOT)
        val t = setting.title.lowercase(Locale.ROOT)
        return k.contains("pass") || k.contains("pwd") || k.contains("secret") || k.contains("token") ||
            t.contains("密码") || t.contains("密碼") || t.contains("password")
    }

    fun saveConfigField(key: String, value: String): Boolean = onEngine {
        ensureInit()
        val setting = metadata?.settings?.firstOrNull { it.key == key } ?: return@onEngine false
        val stored: Any? = when (setting.type) {
            "switch" -> value == "true" || value == "1"
            else -> when (setting.defaultType) {
                "number" -> value.toLongOrNull() ?: value.toDoubleOrNull() ?: value
                else -> value
            }
        }
        dataStore.saveSetting(key, stored)
        true
    }

    fun accountState(): SourceAccountState? = onEngine {
        ensureInit()
        val account = metadata?.account ?: return@onEngine null
        val methods = ArrayList<SourceLoginMethod>()
        if (account.hasPassword) methods += SourceLoginMethod.PASSWORD
        if (!account.cookieFields.isNullOrEmpty() && account.hasCookieValidate) {
            methods += SourceLoginMethod.COOKIES
        }
        if (!account.webLoginUrl.isNullOrBlank() && account.hasCheckStatus) {
            methods += SourceLoginMethod.WEBVIEW
        }
        val accountData = dataStore.account()
        val username = (accountData as? List<*>)?.firstOrNull()?.toString()
        SourceAccountState(
            loggedIn = dataStore.hasAccount(),
            methods = methods,
            cookieFields = account.cookieFields.orEmpty(),
            webLoginUrl = account.webLoginUrl,
            registerUrl = account.registerWebsite,
            username = username,
        )
    }

    fun login(username: String, password: String): Result<String> = onEngine {
        ensureInit()
        ensureSourceInit()
        runCatching {
            callAsync("__source.account.login(${jsString(username)}, ${jsString(password)})")
            dataStore.set("account", listOf(username, password))
            "登录成功"
        }.recoverCatching { error ->
            throw VeneraJsException(cleanError(error))
        }
    }

    fun loginWithCookies(values: List<String>): Result<String> = onEngine {
        ensureInit()
        ensureSourceInit()
        runCatching {
            val array = values.joinToString(prefix = "[", postfix = "]") { jsString(it) }
            val result = callAsync("__source.account.loginWithCookies.validate($array)")
            val ok = result == true || result?.toString() == "true"
            if (!ok) throw VeneraJsException("Cookie 校验失败")
            dataStore.set("account", "ok")
            "登录成功"
        }.recoverCatching { error ->
            throw VeneraJsException(cleanError(error))
        }
    }

    fun logout(): Result<Unit> = onEngine {
        ensureInit()
        val account = metadata?.account
        if (account?.hasLogout == true) {
            runCatching { callAsync("__source.account.logout()") }
                .onFailure { log("退出登录回调失败：${cleanError(it)}") }
        }
        dataStore.set("account", null)
        Result.success(Unit)
    }

    fun checkWebLogin(url: String, title: String): Boolean = onEngine {
        ensureInit()
        ensureSourceInit()
        val account = metadata?.account ?: return@onEngine false
        if (!account.hasCheckStatus) return@onEngine false
        runCatching {
            val result = callAsync(
                "__source.account.loginWithWebview.checkStatus(${jsString(url)}, ${jsString(title)})",
            )
            result == true || result?.toString() == "true"
        }.getOrDefault(false)
    }

    fun completeWebLogin(
        url: String,
        cookies: List<Pair<String, String>>,
        localStorage: Map<String, String>,
    ): Result<String> = onEngine {
        ensureInit()
        ensureSourceInit()
        runCatching {
            cookieJar.addPairs(url, cookies)
            dataStore.set("_localStorage", LinkedHashMap<String, Any?>(localStorage))
            val account = metadata?.account
            if (account?.hasOnLoginSuccess == true) {
                runCatching { callAsync("__source.account.loginWithWebview.onLoginSuccess()") }
                    .onFailure { log("onLoginSuccess 回调失败：${cleanError(it)}") }
            }
            dataStore.set("account", "ok")
            "登录成功"
        }.recoverCatching { error ->
            throw VeneraJsException(cleanError(error))
        }
    }

    // ────────────────────────────────────────────────
    // JS 调用与值转换
    // ────────────────────────────────────────────────

    private fun callAsync(expression: String): Any? {
        val ctx = qjs ?: throw VeneraJsException("JS 引擎尚未初始化")
        val script = """
            (function() {
                globalThis.__dockboxResult = undefined;
                globalThis.__dockboxError = null;
                try {
                    var __p = ($expression);
                    Promise.resolve(__p).then(
                        function(v) { globalThis.__dockboxResult = v; },
                        function(e) {
                            globalThis.__dockboxError = (e && e.stack) ? String(e.stack) : String(e);
                        }
                    );
                } catch (e) {
                    globalThis.__dockboxError = (e && e.stack) ? String(e.stack) : String(e);
                }
            })();
        """.trimIndent()
        var evalError: Throwable? = null
        try {
            ctx.evaluate(script, "invoke")
        } catch (e: Throwable) {
            // 源脚本可能自行创建了未处理的 rejected Promise，包装层会抛异常；
            // 只要目标调用的结果或错误已写入全局变量，仍然以目标调用为准。
            evalError = e
        }
        val error = runCatching { evalValue("globalThis.__dockboxError", "error") }.getOrNull()
        if (error != null && error.toString().isNotBlank()) {
            runCatching { ctx.evaluate("globalThis.__dockboxResult = undefined; globalThis.__dockboxError = null;", "clear") }
            throw VeneraJsException(error.toString())
        }
        val result = runCatching { evalValue("globalThis.__dockboxResult", "result") }.getOrNull()
        runCatching { ctx.evaluate("globalThis.__dockboxResult = undefined; globalThis.__dockboxError = null;", "clear") }
        if (evalError != null && result == null) {
            throw VeneraJsException(cleanError(evalError), evalError)
        }
        return result
    }

    private fun evalValue(expression: String, fileName: String = "eval"): Any? {
        val ctx = qjs ?: throw VeneraJsException("JS 引擎尚未初始化")
        val raw = try {
            ctx.evaluate(expression, fileName)
        } catch (e: Throwable) {
            throw VeneraJsException(cleanError(e), e)
        }
        return fromJs(raw)
    }

    private fun cleanError(error: Throwable): String {
        val message = error.message ?: error.javaClass.simpleName
        return message.take(1200)
    }

    private fun jsString(value: String): String =
        Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(value))

    private fun fromJs(value: Any?, depth: Int = 0): Any? {
        if (depth > 32) return null
        return when (value) {
            null -> null
            is String, is Boolean, is Int, is Long, is Double, is Float -> value
            is Short -> value.toInt()
            is Byte -> value.toInt()
            is ByteArray -> value
            is JSFunction -> {
                runCatching { value.release() }
                null
            }
            is JSArray -> {
                val size = value.length()
                val list = ArrayList<Any?>(size)
                for (index in 0 until size) {
                    val item = runCatching { value.get(index) }.getOrNull()
                    list.add(fromJs(item, depth + 1))
                }
                runCatching { value.release() }
                list
            }
            is JSObject -> {
                val map = LinkedHashMap<String, Any?>()
                val names = runCatching { value.getNames() }.getOrNull()
                if (names != null) {
                    val count = names.length()
                    for (index in 0 until count) {
                        val key = runCatching { names.get(index) }.getOrNull() as? String ?: continue
                        val prop = runCatching { value.getProperty(key) }.getOrNull()
                        map[key] = fromJs(prop, depth + 1)
                    }
                    runCatching { names.release() }
                }
                runCatching { value.release() }
                map
            }
            is Map<*, *> -> {
                val map = LinkedHashMap<String, Any?>()
                value.forEach { (k, v) ->
                    if (k != null) map[k.toString()] = fromJs(v, depth + 1)
                }
                map
            }
            is Iterable<*> -> value.map { fromJs(it, depth + 1) }
            else -> value.toString()
        }
    }

    private fun javaToJs(ctx: QuickJSContext, value: Any?): Any? = when (value) {
        null -> null
        is String, is Boolean, is Int, is Long, is Double -> value
        is Float -> value.toDouble()
        is Short -> value.toInt()
        is Byte -> value.toInt()
        is ByteArray -> value
        is JSObject, is JSCallFunction -> value
        is Map<*, *> -> {
            val obj = ctx.createNewJSObject()
            value.forEach { (rawKey, rawValue) ->
                val key = rawKey?.toString() ?: return@forEach
                val converted = javaToJs(ctx, rawValue) ?: return@forEach
                setJsProperty(ctx, obj, key, converted)
            }
            obj
        }
        is Iterable<*> -> {
            val array = ctx.createNewJSArray()
            var index = 0
            value.forEach { item ->
                val converted = javaToJs(ctx, item)
                array.set(converted, index++)
                if (converted is JSObject) runCatching { converted.release() }
            }
            array
        }
        is Array<*> -> {
            val array = ctx.createNewJSArray()
            value.forEachIndexed { index, item ->
                val converted = javaToJs(ctx, item)
                array.set(converted, index)
                if (converted is JSObject) runCatching { converted.release() }
            }
            array
        }
        is Number -> value.toDouble()
        else -> value.toString()
    }

    private fun setJsProperty(ctx: QuickJSContext, obj: JSObject, key: String, value: Any?) {
        when (value) {
            null -> return
            is String -> obj.setProperty(key, value)
            is Int -> obj.setProperty(key, value)
            is Long -> obj.setProperty(key, value)
            is Double -> obj.setProperty(key, value)
            is Boolean -> obj.setProperty(key, value)
            is ByteArray -> obj.setProperty(key, value)
            is JSObject -> {
                obj.setProperty(key, value)
                runCatching { value.release() }
            }
            else -> {
                val converted = javaToJs(ctx, value)
                if (converted != null && converted !== value) {
                    setJsProperty(ctx, obj, key, converted)
                } else {
                    obj.setProperty(key, value.toString())
                }
            }
        }
    }

    // ────────────────────────────────────────────────
    // 原生桥：sendMessage
    // ────────────────────────────────────────────────

    private fun handleSendMessage(args: Array<*>): Any? {
        val message = fromJs(args.firstOrNull()) as? Map<*, *> ?: return null
        val ctx = qjs ?: return null
        return when (message["method"]?.toString()) {
            "log" -> {
                val title = message["title"]?.toString() ?: "JS"
                val content = message["content"]?.toString() ?: ""
                log("[$title] $content")
                null
            }
            "load_data" -> {
                val dataKey = message["data_key"]?.toString().orEmpty()
                javaToJs(ctx, dataStore.get(dataKey))
            }
            "save_data" -> {
                val dataKey = message["data_key"]?.toString().orEmpty()
                if (dataKey != "setting" && dataKey.isNotEmpty()) {
                    dataStore.set(dataKey, message["data"])
                }
                null
            }
            "delete_data" -> {
                val dataKey = message["data_key"]?.toString().orEmpty()
                if (dataKey.isNotEmpty()) dataStore.remove(dataKey)
                null
            }
            "http" -> javaToJs(ctx, handleHttp(message))
            "html" -> javaToJs(ctx, handleHtml(message))
            "convert" -> {
                val result = handleConvert(message)
                when (result) {
                    is ByteArray, is String, null -> result
                    else -> javaToJs(ctx, result)
                }
            }
            "random" -> {
                val min = (message["min"] as? Number)?.toDouble() ?: 0.0
                val max = (message["max"] as? Number)?.toDouble() ?: 1.0
                val value = min + (max - min) * Random.nextDouble()
                if (message["type"]?.toString() == "double") value else value.toLong()
            }
            "cookie" -> javaToJs(ctx, handleCookie(message))
            "uuid" -> UUID.randomUUID().toString()
            "load_setting" -> {
                val settingKey = message["setting_key"]?.toString().orEmpty()
                val stored = dataStore.settingValue(settingKey)
                val value = if (stored != null) stored else settingsDefaults[settingKey]
                if (value == null && !settingsDefaults.containsKey(settingKey)) {
                    log("设置项不存在：$settingKey")
                }
                javaToJs(ctx, value)
            }
            "isLogged" -> dataStore.hasAccount()
            "delay" -> {
                val ms = (message["time"] as? Number)?.toLong() ?: 0L
                if (ms > 0) runCatching { Thread.sleep(ms.coerceAtMost(120_000L)) }
                null
            }
            "UI" -> handleUi(message)
            "getLocale" -> "zh_CN"
            "getPlatform" -> "android"
            "setClipboard" -> null
            "getClipboard" -> null
            "compute" -> javaToJs(ctx, handleCompute(message))
            else -> null
        }
    }

    private fun handleUi(message: Map<*, *>): Any? {
        val function = message["function"]?.toString()
        if (function == "showMessage") {
            log("UI: ${message["message"]}")
            return null
        }
        if (function == "showLoading") return 0L
        if (function == "showDialog") {
            log("UI 对话框：${message["title"]} - ${message["content"]}")
            return null
        }
        if (function == "launchUrl") {
            log("UI 请求打开链接：${message["url"]}")
            return null
        }
        return null
    }

    private fun handleCookie(message: Map<*, *>): Any? {
        val function = message["function"]?.toString()
        val url = message["url"]?.toString().orEmpty()
        return when (function) {
            "set" -> {
                val rawCookies = message["cookies"] as? List<*> ?: emptyList<Any?>()
                val specs = rawCookies.mapNotNull { item ->
                    val map = item as? Map<*, *> ?: return@mapNotNull null
                    val name = map["name"]?.toString() ?: return@mapNotNull null
                    PersistentCookieJar.CookieSpec(
                        name = name,
                        value = map["value"]?.toString() ?: "",
                        domain = map["domain"]?.toString(),
                    )
                }
                cookieJar.addSpecs(url, specs)
                null
            }
            "get" -> {
                val httpUrl = url.toHttpUrlOrNull() ?: return emptyList<Any?>()
                cookieJar.matching(httpUrl).map { cookie ->
                    val map = LinkedHashMap<String, Any?>()
                    map["name"] = cookie.name
                    map["value"] = cookie.value
                    map["domain"] = cookie.domain
                    map["path"] = cookie.path
                    map["expires"] = if (cookie.expiresAt == Long.MAX_VALUE) null else cookie.expiresAt / 1000L
                    map["max-age"] = null
                    map["secure"] = cookie.secure
                    map["httpOnly"] = cookie.httpOnly
                    map["session"] = cookie.expiresAt == Long.MAX_VALUE
                    map
                }
            }
            "delete" -> {
                cookieJar.deleteForUrl(url)
                null
            }
            else -> null
        }
    }

    private fun handleHttp(message: Map<*, *>): Any? {
        val url = message["url"]?.toString().orEmpty()
        val method = (message["http_method"]?.toString() ?: "GET").uppercase(Locale.ROOT)
        val headers = LinkedHashMap<String, String>()
        (message["headers"] as? Map<*, *>)?.forEach { (k, v) ->
            val key = k?.toString() ?: return@forEach
            val value = v?.toString() ?: return@forEach
            headers[key] = value
        }
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            headers["User-Agent"] = DEFAULT_UA
        }
        // 源脚本常手动写 `Accept-Encoding: gzip, deflate, br, zstd`。
        // 若原样透传，OkHttp 不会做透明解压，JS 侧拿到的会是压缩字节导致解析失败；
        // 移除后由 OkHttp 自行协商并透明解压 gzip。
        headers.keys
            .filter { it.equals("Accept-Encoding", ignoreCase = true) || it.equals("http_client", ignoreCase = true) }
            .forEach { headers.remove(it) }
        val manualCookieValue = headers.entries
            .firstOrNull { it.key.equals("Cookie", ignoreCase = true) }
            ?.value
        headers.keys
            .filter { it.equals("Cookie", ignoreCase = true) }
            .forEach { headers.remove(it) }
        val contentType = headers.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value
        val data = message["data"]
        val bytesWanted = message["bytes"] == true
        val body = buildBody(method, data, contentType, headers)
        val response = LinkedHashMap<String, Any?>()
        val responseHeaders = LinkedHashMap<String, String>()
        val requestUrl = url.toHttpUrlOrNull()
        try {
            val builder = Request.Builder().url(url)
            headers.forEach { (key, value) ->
                if (key.isNotBlank()) runCatching { builder.header(key, value) }
            }
            when (method) {
                "GET" -> builder.get()
                "HEAD" -> builder.head()
                "DELETE" -> if (body != null) builder.delete(body) else builder.delete()
                "POST" -> builder.post(body ?: EMPTY_BODY)
                "PUT" -> builder.put(body ?: EMPTY_BODY)
                "PATCH" -> builder.patch(body ?: EMPTY_BODY)
                else -> builder.method(method, body)
            }
            if (!manualCookieValue.isNullOrBlank()) {
                manualCookie.set(manualCookieValue)
                manualCookieHost.set(requestUrl?.host)
            }
            try {
                httpClient.newCall(builder.build()).execute().use { result ->
                    val bytes = result.body.bytes()
                    result.headers.names().forEach { name ->
                        responseHeaders[name.lowercase(Locale.ROOT)] =
                            result.headers.values(name).joinToString(",")
                    }
                    response["status"] = result.code
                    response["headers"] = responseHeaders
                    if (bytesWanted) {
                        response["body"] = bytes
                    } else {
                        response["body"] = String(bytes, charsetOf(result.header("Content-Type")))
                    }
                }
            } finally {
                manualCookie.remove()
                manualCookieHost.remove()
            }
        } catch (e: Throwable) {
            response["status"] = 0
            response["headers"] = emptyMap<String, String>()
            response["error"] = e.message ?: e.javaClass.simpleName
        }
        return response
    }

    private fun buildBody(
        method: String,
        data: Any?,
        contentType: String?,
        headers: MutableMap<String, String>,
    ): RequestBody? {
        if (data == null) return null
        if (method == "GET" || method == "HEAD") return null
        val mediaType = contentType?.toMediaTypeOrNull()
        return when (data) {
            is ByteArray -> data.toRequestBody(mediaType ?: "application/octet-stream".toMediaTypeOrNull())
            is String -> {
                val mt = mediaType ?: "application/x-www-form-urlencoded; charset=utf-8".toMediaTypeOrNull()
                data.toRequestBody(mt)
            }
            is Map<*, *>, is Iterable<*>, is Array<*> -> {
                val text = if (contentType?.contains("application/x-www-form-urlencoded", ignoreCase = true) == true &&
                    data is Map<*, *>
                ) {
                    data.entries.joinToString("&") { (k, v) ->
                        "${encodeComponent(k?.toString() ?: "")}=${encodeComponent(v?.toString() ?: "")}"
                    }
                } else {
                    if (contentType == null) {
                        headers["Content-Type"] = "application/json; charset=utf-8"
                    }
                    VeneraSourceStore.toJsonElement(data).toString()
                }
                text.toRequestBody(
                    mediaType ?: "application/json; charset=utf-8".toMediaTypeOrNull(),
                )
            }
            else -> {
                val mt = mediaType ?: "text/plain; charset=utf-8".toMediaTypeOrNull()
                data.toString().toRequestBody(mt)
            }
        }
    }

    private fun encodeComponent(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8")

    private fun charsetOf(contentType: String?): java.nio.charset.Charset {
        if (contentType == null) return Charsets.UTF_8
        val match = Regex("charset=([^;\\s]+)", RegexOption.IGNORE_CASE).find(contentType)
        val name = match?.groupValues?.getOrNull(1)?.trim('"', '\'') ?: return Charsets.UTF_8
        return runCatching { java.nio.charset.Charset.forName(name) }.getOrDefault(Charsets.UTF_8)
    }

    private fun handleHtml(message: Map<*, *>): Any? {
        val function = message["function"]?.toString() ?: return null
        val docKey = (message["doc"] as? Number)?.toInt()
            ?: (message["key"] as? Number)?.toInt() ?: -1
        when (function) {
            "parse" -> {
                val key = (message["key"] as? Number)?.toInt() ?: return null
                if (documents.size >= 8) {
                    val oldest = documents.keys.firstOrNull()
                    if (oldest != null) documents.remove(oldest)
                }
                val html = message["data"]?.toString() ?: ""
                documents[key] = HtmlDocumentState(Jsoup.parse(html))
                return null
            }
            "dispose" -> {
                documents.remove((message["key"] as? Number)?.toInt())
                return null
            }
        }
        val state = documents[docKey] ?: return null
        when (function) {
            "querySelector" -> {
                val query = message["query"]?.toString() ?: return null
                val element = runCatching { state.doc.selectFirst(query) }.getOrNull() ?: return null
                return addElement(state, element)
            }
            "querySelectorAll" -> {
                val query = message["query"]?.toString() ?: return emptyList<Int>()
                val results = runCatching { state.doc.select(query) }.getOrNull() ?: return emptyList<Int>()
                return results.map { addElement(state, it) }
            }
            "getElementById" -> {
                val id = message["id"]?.toString() ?: return null
                val element = state.doc.getElementById(id) ?: return null
                return addElement(state, element)
            }
            "getText" -> return elementAt(state, message)?.let { elementTextContent(it) } ?: ""
            "getAttributes" -> {
                val element = elementAt(state, message) ?: return emptyMap<String, String>()
                val map = LinkedHashMap<String, String>()
                element.attributes().forEach { attr -> map[attr.key] = attr.value }
                return map
            }
            "dom_querySelector" -> {
                val element = elementAt(state, message) ?: return null
                val query = message["query"]?.toString() ?: return null
                val found = runCatching { element.selectFirst(query) }.getOrNull() ?: return null
                return addElement(state, found)
            }
            "dom_querySelectorAll" -> {
                val element = elementAt(state, message) ?: return emptyList<Int>()
                val query = message["query"]?.toString() ?: return emptyList<Int>()
                val results = runCatching { element.select(query) }.getOrNull() ?: return emptyList<Int>()
                return results.map { addElement(state, it) }
            }
            "getChildren" -> {
                val element = elementAt(state, message) ?: return emptyList<Int>()
                return element.children().map { addElement(state, it) }
            }
            "getNodes" -> {
                val element = elementAt(state, message) ?: return emptyList<Int>()
                return element.childNodes().map { addNode(state, it) }
            }
            "getInnerHTML" -> return elementAt(state, message)?.html() ?: ""
            "getParent" -> {
                val element = elementAt(state, message) ?: return null
                val parent = element.parent() ?: return null
                // Dart package:html 的 Element.parent 只返回父 Element，<html> 的父节点是 Document 时返回 null
                if (parent is Document) return null
                return addElement(state, parent)
            }
            "getClassNames" -> {
                val element = elementAt(state, message) ?: return emptyList<String>()
                return element.classNames().toList()
            }
            "getId" -> return elementAt(state, message)?.id() ?: ""
            "getLocalName" -> return elementAt(state, message)?.tagName() ?: ""
            "getPreviousSibling" -> {
                val element = elementAt(state, message) ?: return null
                val sibling = element.previousElementSibling() ?: return null
                return addElement(state, sibling)
            }
            "getNextSibling" -> {
                val element = elementAt(state, message) ?: return null
                val sibling = element.nextElementSibling() ?: return null
                return addElement(state, sibling)
            }
            "node_text" -> {
                val node = nodeAt(state, message) ?: return ""
                return nodeText(node)
            }
            "node_type" -> {
                val node = nodeAt(state, message) ?: return "unknown"
                return when (node) {
                    is Document -> "document"
                    is Element -> "element"
                    is TextNode -> "text"
                    is Comment -> "comment"
                    else -> "unknown"
                }
            }
            "node_toElement" -> {
                val node = nodeAt(state, message)
                if (node !is Element || node is Document) return null
                return addElement(state, node)
            }
        }
        return null
    }

    private fun elementAt(state: HtmlDocumentState, message: Map<*, *>): Element? {
        val key = (message["key"] as? Number)?.toInt() ?: return null
        return state.elements.getOrNull(key)
    }

    private fun nodeAt(state: HtmlDocumentState, message: Map<*, *>): Node? {
        val key = (message["key"] as? Number)?.toInt() ?: return null
        return state.nodes.getOrNull(key)
    }

    private fun nodeText(node: Node): String = when (node) {
        is TextNode -> node.wholeText
        is DataNode -> node.wholeData
        is Comment -> node.data
        is Element -> elementTextContent(node)
        else -> ""
    }

    /**
     * 对应 DOM 的 textContent / Dart package:html 的 Element.text：
     * 保留原始空白并包含 <script>/<style> 的内容（jsoup 的 Element.text() 会归一化空白且跳过 DataNode，
     * 会导致大量解析内联 script JSON/变量的 Venera 源失败）。
     */
    private fun elementTextContent(element: Element): String {
        val builder = StringBuilder()
        fun appendNode(node: Node) {
            when (node) {
                is TextNode -> builder.append(node.wholeText)
                is DataNode -> builder.append(node.wholeData)
                is Element -> node.childNodes().forEach { appendNode(it) }
            }
        }
        element.childNodes().forEach { appendNode(it) }
        return builder.toString()
    }

    private fun addElement(state: HtmlDocumentState, element: Element): Int {
        state.elements.add(element)
        return state.elements.size - 1
    }

    private fun addNode(state: HtmlDocumentState, node: Node): Int {
        state.nodes.add(node)
        return state.nodes.size - 1
    }

    private fun handleConvert(message: Map<*, *>): Any? {
        val type = message["type"]?.toString() ?: return null
        val isEncode = message["isEncode"] as? Boolean ?: true
        val value = message["value"]
        return runCatching {
            when (type) {
                "utf8" -> if (isEncode) {
                    stringValue(value).toByteArray(Charsets.UTF_8)
                } else {
                    String(bytesValue(value), Charsets.UTF_8)
                }
                "gbk" -> {
                    val charset = Charset.forName("GBK")
                    if (isEncode) stringValue(value).toByteArray(charset) else String(bytesValue(value), charset)
                }
                "base64" -> if (isEncode) {
                    android.util.Base64.encodeToString(bytesValue(value), android.util.Base64.NO_WRAP)
                } else {
                    android.util.Base64.decode(stringValue(value), android.util.Base64.DEFAULT)
                }
                "md5" -> digest("MD5", bytesValue(value))
                "sha1" -> digest("SHA-1", bytesValue(value))
                "sha256" -> digest("SHA-256", bytesValue(value))
                "sha512" -> digest("SHA-512", bytesValue(value))
                "hmac" -> hmac(
                    key = bytesValue(message["key"]),
                    value = bytesValue(value),
                    hash = message["hash"]?.toString() ?: "sha256",
                    asString = message["isString"] == true,
                )
                "aes-ecb" -> aesSimple("AES/ECB/NoPadding", bytesValue(value), bytesValue(message["key"]), null, isEncode)
                "aes-cbc" -> aesSimple(
                    "AES/CBC/NoPadding",
                    bytesValue(value),
                    bytesValue(message["key"]),
                    bytesValue(message["iv"]),
                    isEncode,
                )
                "aes-cfb" -> aesCfb(
                    bytesValue(value),
                    bytesValue(message["key"]),
                    bytesValue(message["iv"]),
                    (message["blockSize"] as? Number)?.toInt() ?: 128,
                    isEncode,
                )
                "aes-ofb" -> aesOfb(
                    bytesValue(value),
                    bytesValue(message["key"]),
                    bytesValue(message["iv"]),
                    (message["blockSize"] as? Number)?.toInt() ?: 128,
                )
                "rsa" -> if (!isEncode) rsaDecrypt(bytesValue(value), stringValue(message["key"])) else null
                else -> value
            }
        }.onFailure {
            log("转换失败($type)：${it.message}")
        }.getOrNull()
    }

    private fun stringValue(value: Any?): String = when (value) {
        null -> ""
        is ByteArray -> String(value, Charsets.UTF_8)
        else -> value.toString()
    }

    private fun bytesValue(value: Any?): ByteArray = when (value) {
        null -> ByteArray(0)
        is ByteArray -> value
        is String -> value.toByteArray(Charsets.UTF_8)
        is List<*> -> ByteArray(value.size) { index ->
            ((value[index] as? Number)?.toInt() ?: 0).toByte()
        }
        else -> value.toString().toByteArray(Charsets.UTF_8)
    }

    private fun digest(algorithm: String, input: ByteArray): ByteArray =
        MessageDigest.getInstance(algorithm).digest(input)

    private fun hmac(key: ByteArray, value: ByteArray, hash: String, asString: Boolean): Any {
        val algorithm = when (hash.lowercase(Locale.ROOT)) {
            "md5" -> "HmacMD5"
            "sha1" -> "HmacSHA1"
            "sha256" -> "HmacSHA256"
            "sha512" -> "HmacSHA512"
            else -> throw IllegalArgumentException("Unsupported hash: $hash")
        }
        val mac = Mac.getInstance(algorithm)
        mac.init(SecretKeySpec(key, algorithm))
        val result = mac.doFinal(value)
        return if (asString) result.joinToString("") { "%02x".format(it.toInt() and 0xFF) } else result
    }

    private fun aesSimple(
        transformation: String,
        value: ByteArray,
        key: ByteArray,
        iv: ByteArray?,
        encrypt: Boolean,
    ): ByteArray {
        val cipher = Cipher.getInstance(transformation)
        val keySpec = SecretKeySpec(key, "AES")
        val mode = if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE
        if (iv != null) {
            cipher.init(mode, keySpec, IvParameterSpec(iv))
        } else {
            cipher.init(mode, keySpec)
        }
        return cipher.doFinal(value)
    }

    private fun aesEcbBlock(value: ByteArray, key: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return cipher.doFinal(value)
    }

    private fun aesCfb(
        value: ByteArray,
        key: ByteArray,
        iv: ByteArray?,
        blockSizeBits: Int,
        encrypt: Boolean,
    ): ByteArray {
        val segment = (blockSizeBits / 8).coerceIn(1, 16)
        val register = ByteArray(16)
        if (iv != null) System.arraycopy(iv, 0, register, 0, minOf(iv.size, 16))
        val out = ByteArray(value.size)
        var offset = 0
        while (offset < value.size) {
            val keystream = aesEcbBlock(register, key)
            val chunk = minOf(segment, value.size - offset)
            val feedback = ByteArray(segment)
            for (i in 0 until chunk) {
                val input = value[offset + i].toInt() and 0xFF
                val result = (input xor (keystream[i].toInt() and 0xFF)).toByte()
                out[offset + i] = result
                feedback[i] = if (encrypt) result else value[offset + i]
            }
            val next = ByteArray(16)
            for (i in 0 until 16) {
                val src = i + segment
                next[i] = if (src < 16) register[src] else feedback[src - 16]
            }
            System.arraycopy(next, 0, register, 0, 16)
            offset += chunk
        }
        return out
    }

    private fun aesOfb(
        value: ByteArray,
        key: ByteArray,
        iv: ByteArray?,
        blockSizeBits: Int,
    ): ByteArray {
        val segment = (blockSizeBits / 8).coerceIn(1, 16)
        val register = ByteArray(16)
        if (iv != null) System.arraycopy(iv, 0, register, 0, minOf(iv.size, 16))
        val out = ByteArray(value.size)
        var offset = 0
        while (offset < value.size) {
            val keystream = aesEcbBlock(register, key)
            val chunk = minOf(segment, value.size - offset)
            for (i in 0 until chunk) {
                val input = value[offset + i].toInt() and 0xFF
                out[offset + i] = (input xor (keystream[i].toInt() and 0xFF)).toByte()
            }
            val next = ByteArray(16)
            for (i in 0 until 16) {
                val src = i + segment
                next[i] = if (src < 16) keystream[src] else keystream[src - 16]
            }
            System.arraycopy(next, 0, register, 0, 16)
            offset += chunk
        }
        return out
    }

    private fun rsaDecrypt(value: ByteArray, base64Key: String): ByteArray? {
        val der = android.util.Base64.decode(base64Key, android.util.Base64.DEFAULT)
        val key = java.security.KeyFactory.getInstance("RSA")
            .generatePrivate(PKCS8EncodedKeySpec(der)) as java.security.interfaces.RSAPrivateKey
        val modulusBytes = (key.modulus.bitLength() + 7) / 8
        if (modulusBytes <= 0) return null
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.DECRYPT_MODE, key)
        val output = java.io.ByteArrayOutputStream()
        var offset = 0
        while (offset < value.size) {
            val chunk = minOf(modulusBytes, value.size - offset)
            output.write(cipher.doFinal(value, offset, chunk))
            offset += chunk
        }
        return output.toByteArray()
    }

    private fun handleCompute(message: Map<*, *>): Any? {
        val code = message["function"]?.toString() ?: return null
        val args = (message["args"] as? List<*>) ?: emptyList<Any?>()
        val ctx = try {
            QuickJSContext.create()
        } catch (e: Throwable) {
            log("compute 创建上下文失败：${cleanError(e)}")
            return null
        }
        try {
            val global = ctx.getGlobalObject()
            global.setProperty("__computeCode", code)
            installConsole(ctx)
            val jsArgs = javaToJs(ctx, args)
            if (jsArgs is JSObject) {
                global.setProperty("__computeArgs", jsArgs)
                runCatching { jsArgs.release() }
            }
            val script = """
                (function() {
                    globalThis.__computeResult = undefined;
                    globalThis.__computeError = null;
                    try {
                        var fn = eval(globalThis.__computeCode);
                        if (typeof fn !== 'function') throw new Error('compute: code is not a function');
                        Promise.resolve(fn.apply(null, globalThis.__computeArgs || [])).then(
                            function(v) { globalThis.__computeResult = v; },
                            function(e) { globalThis.__computeError = (e && e.stack) ? String(e.stack) : String(e); }
                        );
                    } catch (e) {
                        globalThis.__computeError = (e && e.stack) ? String(e.stack) : String(e);
                    }
                })();
            """.trimIndent()
            ctx.evaluate(script, "compute")
            val error = fromJs(ctx.evaluate("globalThis.__computeError || null", "compute-error"))
            if (error != null && error.toString().isNotBlank()) {
                log("compute 执行失败：$error")
                return null
            }
            return fromJs(ctx.evaluate("globalThis.__computeResult", "compute-result"))
        } catch (e: Throwable) {
            log("compute 执行异常：${cleanError(e)}")
            return null
        } finally {
            runCatching { ctx.destroy() }
        }
    }

    private fun parseComics(value: Any?): List<VeneraComic> {
        val list = value as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val id = map["id"]?.toString() ?: return@mapNotNull null
            VeneraComic(
                id = id,
                title = map["title"]?.toString()?.ifBlank { id } ?: id,
                subtitle = map["subtitle"]?.toString()?.takeIf { it.isNotBlank() },
                cover = map["cover"]?.toString()?.takeIf { it.isNotBlank() },
                coverHeaders = parseStringMap(map["coverHeaders"]),
                tags = (map["tags"] as? List<*>)?.mapNotNull { it?.toString() }?.filter { it.isNotBlank() }.orEmpty(),
                description = map["description"]?.toString()?.takeIf { it.isNotBlank() },
                maxPage = (map["maxPage"] as? Number)?.toInt(),
            )
        }
    }

    private fun parseStringMap(value: Any?): Map<String, String> {
        val map = value as? Map<*, *> ?: return emptyMap()
        val result = LinkedHashMap<String, String>()
        map.forEach { (k, v) ->
            val key = k?.toString()?.trim() ?: return@forEach
            if (key.isNotEmpty() && v != null) result[key] = v.toString()
        }
        return result
    }

    // ────────────────────────────────────────────────
    // 生命周期
    // ────────────────────────────────────────────────

    override fun close() {
        if (destroyed) return
        destroyed = true
        runCatching {
            onEngine {
                documents.clear()
                runCatching { qjs?.destroy() }
                qjs = null
                initialized = false
            }
        }
        executor.shutdownNow()
    }

    companion object {
        /** 足够通过 Venera 官方源仓库中现有的 minAppVersion 检查 */
        const val APP_VERSION = "1.9.0"

        private const val DEFAULT_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/119.0.0.0 Safari/537.36"

        private val EMPTY_BODY: RequestBody = ByteArray(0).toRequestBody(null)
    }
}
