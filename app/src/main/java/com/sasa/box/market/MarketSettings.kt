package com.sasa.box.market

import android.content.Context

/** 市场索引源配置：默认官方索引，可增删多个 HTTP(S) 索引。 */
object MarketSettings {

    const val DEFAULT_INDEX_URL =
        "https://raw.githubusercontent.com/TruE-aL/DockBox-plugins/main/market.json"

    private const val PREFS = "dockbox_market"
    private const val KEY_INDEXES = "index_urls"

    fun indexUrls(context: Context): List<String> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = prefs.getStringSet(KEY_INDEXES, null)
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?: return listOf(DEFAULT_INDEX_URL)
        return if (stored.isEmpty()) listOf(DEFAULT_INDEX_URL) else stored.sorted()
    }

    fun setIndexUrls(context: Context, urls: List<String>) {
        val normalized = urls.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .ifEmpty { listOf(DEFAULT_INDEX_URL) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_INDEXES, normalized.toSet())
            .apply()
    }

    fun addIndexUrl(context: Context, url: String): Boolean {
        val trimmed = url.trim()
        if (!isValidIndexUrl(trimmed)) return false
        setIndexUrls(context, indexUrls(context) + trimmed)
        return true
    }

    fun removeIndexUrl(context: Context, url: String) {
        setIndexUrls(context, indexUrls(context) - url)
    }

    fun reset(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_INDEXES)
            .apply()
    }

    fun isValidIndexUrl(url: String): Boolean =
        url.startsWith("https://") || url.startsWith("http://")
}
