package com.sasa.box.ui

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.ui.graphics.vector.ImageVector
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest

internal enum class DestinationKind { GENERAL, PLUGINS, MARKET, AGGREGATE, HOST }

internal data class Destination(
    val id: String,
    val title: String,
    val icon: ImageVector,
    val kind: DestinationKind,
    val hostId: String? = null,
    val contentType: ContentType? = null,
    val accentColor: String? = null,
)

internal fun buildDestinations(
    manifests: List<PluginManifest>,
    orderIds: List<String>,
): List<Destination> {
    val fixed = listOf(
        Destination(GENERAL_ID, "通用", Icons.Default.Settings, DestinationKind.GENERAL),
        Destination(PLUGINS_ID, "插件", Icons.Default.Add, DestinationKind.PLUGINS),
        Destination(MARKET_ID, "市场", Icons.Default.Storefront, DestinationKind.MARKET),
        Destination(AGGREGATE_ID, "聚合", Icons.Default.Explore, DestinationKind.AGGREGATE),
    )
    val hosts = manifests
        .filter { it.kind == PluginKind.HOST && it.contentType != null }
        .sortedBy { it.id }
        .map { manifest ->
            val hint = manifest.uiHint
            Destination(
                id = manifest.id,
                title = hint?.title?.takeIf { it.isNotBlank() } ?: manifest.name,
                icon = iconFor(manifest.contentType ?: ContentType.COMIC),
                kind = DestinationKind.HOST,
                hostId = manifest.id,
                contentType = manifest.contentType,
                accentColor = hint?.accentColor,
            )
        }

    val all = fixed + hosts
    val byId = all.associateBy { it.id }
    val ordered = orderIds.mapNotNull { byId[it] }
    return ordered + all.filter { it.id !in orderIds }
}

internal fun sourceLabel(type: ContentType?): String = when (type) {
    ContentType.VIDEO, ContentType.LIVE -> "影视源"
    ContentType.COMIC -> "漫画源"
    ContentType.NOVEL -> "书源"
    ContentType.MUSIC -> "音源"
    null -> "内容源"
}

internal fun iconFor(type: ContentType): ImageVector = when (type) {
    ContentType.VIDEO, ContentType.LIVE -> Icons.Default.Movie
    ContentType.COMIC, ContentType.NOVEL -> Icons.Default.MenuBook
    ContentType.MUSIC -> Icons.Default.MusicNote
}

internal fun loadSidebarOrder(context: Context): List<String> =
    context.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE)
        .getString(KEY_SIDEBAR_ORDER, null)
        ?.split(',')
        ?.filter { it.isNotBlank() }
        .orEmpty()

internal fun saveSidebarOrder(context: Context, ids: List<String>) {
    context.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_SIDEBAR_ORDER, ids.joinToString(","))
        .apply()
}

internal const val DOCKBOX_RELEASE_URL =
    "https://github.com/TruE-aL/DockBox/releases/tag/nightly"
internal const val UI_PREFS = "dockbox_ui"
internal const val KEY_SIDEBAR_ORDER = "sidebar_order"
internal const val GENERAL_ID = "__general"
internal const val PLUGINS_ID = "__plugins"
internal const val MARKET_ID = "__market"
internal const val AGGREGATE_ID = "__aggregate"
