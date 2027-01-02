package com.sasa.box.network

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** 纯逻辑的明文 HTTP 域名提取与规范化（无 Android 依赖，便于 JVM 单测）。 */
object CleartextDomains {

    private val HTTP_URL_REGEX = Regex(
        """http://([A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?)(?::\d+)?""",
        RegexOption.IGNORE_CASE,
    )

    fun normalizeHost(host: String): String =
        host.trim().trimEnd('.').lowercase()

    fun httpDomainsInText(text: String): Set<String> =
        HTTP_URL_REGEX.findAll(text)
            .map { normalizeHost(it.groupValues[1]) }
            .filter { it.isNotBlank() }
            .toSet()

    fun httpDomainsInFile(file: File, maxBytes: Long = 32L * 1024 * 1024): Set<String> {
        if (!file.isFile) return emptySet()
        return runCatching {
            file.inputStream().use { input ->
                val limit = minOf(file.length(), maxBytes)
                val buffer = ByteArray(8192)
                val out = StringBuilder()
                var read = 0L
                while (read < limit) {
                    val n = input.read(buffer, 0, minOf(buffer.size.toLong(), limit - read).toInt())
                    if (n <= 0) break
                    // ISO-8859-1 保证字节到字符一一对应，http:// ASCII 不会被破坏
                    out.append(String(buffer, 0, n, Charsets.ISO_8859_1))
                    read += n
                }
                httpDomainsInText(out.toString())
            }
        }.getOrDefault(emptySet())
    }

    fun hostFromHttpUrl(url: String): String? {
        if (!url.trim().startsWith("http://", ignoreCase = true)) return null
        return httpDomainsInText(url.trim()).firstOrNull()
    }

    fun isAllowed(host: String, allowed: Set<String>): Boolean {
        val normalized = normalizeHost(host)
        if (normalized.isEmpty()) return false
        return allowed.any { normalizeHost(it) == normalized }
    }
}

/**
 * HTTP 明文白名单（持久化 SharedPreferences `dockbox_network`）。
 *
 * 默认拒绝明文；源导入检测到 http:// 域名时写入 pending，用户在「通用 → HTTP 明文白名单」
 * 确认后才进入 allowed。OkHttp 侧由 [CleartextPlatformBridge] 精确按 host 放行，
 * 系统级 networkSecurityConfig 仍保持默认禁止明文。
 */
object CleartextAllowlist {

    private const val PREFS = "dockbox_network"
    private const val KEY_ALLOWED = "allowed_hosts"
    private const val KEY_PENDING = "pending_hosts"
    private const val NET_TAG = "DockBox/Net"

    @Volatile
    private var appContext: Context? = null

    /** OkHttp Platform 桥接是否安装成功；失败时 UI 与日志必须可见。 */
    @Volatile
    var bridgeInstalled: Boolean = false
        private set

    private val _bridgeError = MutableStateFlow<String?>(null)
    val bridgeErrorFlow: StateFlow<String?> = _bridgeError.asStateFlow()

    @Volatile
    private var cachedAllowed: Set<String> = emptySet()

    @Volatile
    private var cachedPending: Set<String> = emptySet()

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun init(context: Context) {
        appContext = context.applicationContext
        reload()
    }

    /** 由 [CleartextPlatformBridge.install] 回调：桥接成功。 */
    fun onBridgeInstallSuccess() {
        bridgeInstalled = true
        _bridgeError.value = null
        _revision.value += 1
    }

    /** 由 [CleartextPlatformBridge.install] 回调：桥接失败（使用系统默认策略，仅日志与设置页可见）。 */
    fun onBridgeInstallFailed(reason: String) {
        bridgeInstalled = false
        _bridgeError.value = reason
        Log.e(NET_TAG, "明文白名单桥接未生效：$reason")
        _revision.value += 1
    }

    fun allowedHosts(): Set<String> = cachedAllowed

    fun pendingHosts(): Set<String> = cachedPending

    fun isAllowed(host: String): Boolean = CleartextDomains.isAllowed(host, cachedAllowed)

    /** 记录发现的 http 域名到待确认列表，返回仍被阻止（未允许）的域名。 */
    fun noteDomains(domains: Collection<String>): Set<String> {
        val normalized = domains
            .map { CleartextDomains.normalizeHost(it) }
            .filter { it.isNotEmpty() }
            .toSet()
        val blocked = normalized.filterNot { CleartextDomains.isAllowed(it, cachedAllowed) }.toSet()
        if (blocked.isEmpty()) return emptySet()
        val newPending = cachedPending + blocked
        if (newPending != cachedPending) {
            cachedPending = newPending
            persist()
        }
        return blocked
    }

    fun approve(host: String) {
        val normalized = CleartextDomains.normalizeHost(host)
        if (normalized.isEmpty()) return
        cachedAllowed = cachedAllowed + normalized
        cachedPending = cachedPending - normalized
        persist()
    }

    fun deny(host: String) {
        val normalized = CleartextDomains.normalizeHost(host)
        cachedPending = cachedPending - normalized
        persist()
    }

    fun revoke(host: String) {
        val normalized = CleartextDomains.normalizeHost(host)
        cachedAllowed = cachedAllowed - normalized
        persist()
    }

    /** 备份恢复（覆盖模式）：替换已允许域名列表。 */
    fun replaceAllowedHosts(hosts: Collection<String>) {
        cachedAllowed = hosts
            .map { CleartextDomains.normalizeHost(it) }
            .filter { it.isNotEmpty() }
            .toSet()
        cachedPending = cachedPending - cachedAllowed
        persist()
    }

    /** 备份恢复（合并模式）：追加已允许域名。 */
    fun addAllowedHosts(hosts: Collection<String>) {
        val normalized = hosts
            .map { CleartextDomains.normalizeHost(it) }
            .filter { it.isNotEmpty() }
            .toSet()
        if (normalized.isEmpty()) return
        cachedAllowed = cachedAllowed + normalized
        cachedPending = cachedPending - normalized
        persist()
    }

    private fun reload() {
        val prefs = appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        cachedAllowed = prefs?.getStringSet(KEY_ALLOWED, null)
            ?.map { CleartextDomains.normalizeHost(it) }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
        cachedPending = prefs?.getStringSet(KEY_PENDING, null)
            ?.map { CleartextDomains.normalizeHost(it) }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
        _revision.value += 1
    }

    private fun persist() {
        appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            ?.edit()
            ?.putStringSet(KEY_ALLOWED, cachedAllowed.toSet())
            ?.putStringSet(KEY_PENDING, cachedPending.toSet())
            ?.apply()
        _revision.value += 1
    }
}
