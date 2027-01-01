package com.sasa.box.plugin.comic.venera

import android.util.Log
import com.sasa.box.kernel.security.EncryptedTextFile
import com.sasa.box.kernel.security.SecretBox
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File

/**
 * Venera 源的持久化数据（等价于 Venera 的 `<key>.data`）。
 *
 * 保存登录 token、`account` 标记、设置项、设备信息、WebView localStorage 等。
 */
class VeneraSourceStore(private val file: File?) {

    private val data = LinkedHashMap<String, Any?>()

    private val storage: EncryptedTextFile? = file?.let {
        EncryptedTextFile(it, SecretBox) { msg ->
            Log.w("DockBox/VeneraStore", msg)
        }
    }

    init {
        load()
    }

    @Synchronized
    fun get(key: String): Any? = data[key]

    @Synchronized
    fun set(key: String, value: Any?) {
        if (value == null) {
            data.remove(key)
        } else {
            data[key] = value
        }
        persist()
    }

    @Synchronized
    fun remove(key: String) {
        if (data.remove(key) != null) persist()
    }

    @Synchronized
    fun hasAccount(): Boolean = data["account"] != null

    @Synchronized
    fun account(): Any? = data["account"]

    @Synchronized
    fun settingValue(key: String): Any? {
        val settings = data["settings"] as? Map<*, *> ?: return null
        return settings[key]
    }

    @Synchronized
    fun saveSetting(key: String, value: Any?) {
        val current = (data["settings"] as? Map<*, *>)
            ?.entries
            ?.associate { it.key.toString() to it.value }
            ?.toMutableMap()
            ?: LinkedHashMap()
        current[key] = value
        data["settings"] = current
        persist()
    }

    private fun load() {
        val store = storage ?: return
        val target = file ?: return
        if (!target.isFile) return
        val text = runCatching { store.read() }.getOrNull() ?: return
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return
        root.forEach { (key, value) ->
            data[key] = fromJsonElement(value)
        }
    }

    private fun persist() {
        val store = storage ?: return
        val payload = buildJsonObject {
            data.forEach { (key, value) ->
                put(key, toJsonElement(value))
            }
        }
        runCatching { store.write(payload.toString()) }
    }

    companion object {
        fun toJsonElement(value: Any?): JsonElement = when (value) {
            null -> JsonNull
            is Boolean -> JsonPrimitive(value)
            is Int -> JsonPrimitive(value)
            is Long -> JsonPrimitive(value)
            is Float -> JsonPrimitive(value.toDouble())
            is Double -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value.toDouble())
            is String -> JsonPrimitive(value)
            is ByteArray -> JsonArray(value.map { JsonPrimitive(it.toInt() and 0xFF) })
            is Map<*, *> -> buildJsonObject {
                value.forEach { (k, v) ->
                    if (k != null) put(k.toString(), toJsonElement(v))
                }
            }
            is Iterable<*> -> JsonArray(value.map { toJsonElement(it) })
            is Array<*> -> JsonArray(value.map { toJsonElement(it) })
            else -> JsonPrimitive(value.toString())
        }

        fun fromJsonElement(element: JsonElement): Any? = when (element) {
            JsonNull -> null
            is JsonPrimitive -> when {
                element.isString -> element.content
                element.booleanOrNull != null -> element.booleanOrNull
                element.longOrNull != null -> element.longOrNull
                element.doubleOrNull != null -> element.doubleOrNull
                else -> element.content
            }
            is JsonArray -> element.map { fromJsonElement(it) }
            is JsonObject -> {
                val map = LinkedHashMap<String, Any?>()
                element.forEach { (key, value) -> map[key] = fromJsonElement(value) }
                map
            }
            else -> null
        }
    }
}
