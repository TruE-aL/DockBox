package com.sasa.box.market

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * 市场索引解析器（纯 JVM，无 Android 依赖，便于 JVM 单测）。
 *
 * 单个条目的格式错误只会跳过该条目并记录 warning，不影响同一索引里其它插件。
 */
object MarketIndexParser {

    const val SUPPORTED_SCHEMA_MAX = 2

    data class Result(
        val index: MarketIndex,
        val warnings: List<String> = emptyList(),
    )

    fun parse(jsonText: String, indexUrl: String): Result {
        val root = runCatching { JsonParser.parseString(jsonText) }.getOrElse {
            throw IllegalArgumentException("市场索引不是合法 JSON：${it.message ?: it.javaClass.simpleName}")
        }
        if (!root.isJsonObject) throw IllegalArgumentException("市场索引必须是 JSON 对象")
        val obj = root.asJsonObject

        val schemaVersion = intField(obj, "schemaVersion")
            ?: intField(obj, "schema")
            ?: 1
        if (schemaVersion !in 1..SUPPORTED_SCHEMA_MAX) {
            throw IllegalArgumentException("不支持的市场索引 schemaVersion=$schemaVersion（支持 1..$SUPPORTED_SCHEMA_MAX）")
        }

        val pluginsElement = obj.get("plugins")
        if (pluginsElement == null || !pluginsElement.isJsonArray) {
            throw IllegalArgumentException("市场索引缺少 plugins 数组")
        }
        val baseDir = indexUrl.substringBeforeLast('/', "")
        val warnings = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        val plugins = mutableListOf<MarketPlugin>()
        pluginsElement.asJsonArray.forEachIndexed { index, element ->
            val item = element.takeIf { it.isJsonObject }?.asJsonObject
            if (item == null) {
                warnings += "plugins[$index] 不是对象，已跳过"
                return@forEachIndexed
            }
            val parsed = runCatching { parsePlugin(item, baseDir) }
            parsed.onSuccess { plugin ->
                if (!seen.add(plugin.id)) {
                    warnings += "市场索引存在重复插件 id=${plugin.id}，已保留首次出现的条目"
                } else {
                    plugins += plugin
                }
            }.onFailure { error ->
                val id = str(item, "id") ?: "#$index"
                warnings += "插件 $id 解析失败，已跳过：${error.message ?: error.javaClass.simpleName}"
            }
        }

        val kernel = obj.get("kernel")?.takeIf { it.isJsonObject }?.asJsonObject
        return Result(
            index = MarketIndex(
                schemaVersion = schemaVersion,
                updatedAt = str(obj, "updatedAt"),
                kernelVersion = kernel?.let { str(it, "version") },
                kernelDownloadUrl = kernel?.let { str(it, "downloadUrl") },
                plugins = plugins,
            ),
            warnings = warnings,
        )
    }

    private fun parsePlugin(obj: JsonObject, baseDir: String): MarketPlugin {
        val id = required(obj, "id")
        val name = required(obj, "name")
        val version = required(obj, "version")
        val rawUrl = required(obj, "url")
        val sha256 = required(obj, "sha256").trim().removePrefix("sha256:").removePrefix("SHA256:").lowercase()
        if (!Regex("[0-9a-f]{64}").matches(sha256)) {
            throw IllegalArgumentException("sha256 必须是 64 位十六进制")
        }
        val kind = required(obj, "kind").uppercase()
        if (kind != "HOST" && kind != "ADDON") throw IllegalArgumentException("kind 必须是 HOST 或 ADDON")
        val url = resolveUrl(baseDir, rawUrl)
        val parentId = str(obj, "parentId")
        val extensionPointId = str(obj, "extensionPointId")
        if (parentId != null && extensionPointId.isNullOrBlank()) {
            throw IllegalArgumentException("声明 parentId 时必须提供 extensionPointId")
        }
        return MarketPlugin(
            id = id,
            name = name,
            kind = kind,
            contentType = str(obj, "contentType"),
            version = version,
            engine = str(obj, "engine") ?: "dex",
            url = url,
            size = longField(obj, "size") ?: 0L,
            sha256 = sha256,
            minKernel = str(obj, "minKernel") ?: "1.0.0",
            parentId = parentId,
            extensionPointId = extensionPointId,
            dependsOn = stringList(obj, "dependsOn"),
            permissions = stringList(obj, "permissions"),
            signature = str(obj, "signature"),
            pubkeyId = str(obj, "pubkeyId"),
            author = str(obj, "author"),
            description = str(obj, "description"),
            userTitle = str(obj, "userTitle"),
            userBenefit = str(obj, "userBenefit"),
            userSteps = str(obj, "userSteps"),
            userNeed = str(obj, "userNeed"),
            group = str(obj, "group"),
            icon = str(obj, "icon"),
            abis = stringList(obj, "abis"),
            i18n = parseLocalized(obj),
        )
    }

    /** 支持 `i18n.en.{name,description,userTitle,userBenefit,userSteps,userNeed}` 与扁平 `xxxEn` 两种写法。 */
    private fun parseLocalized(obj: JsonObject): Map<String, MarketLocalizedText> {
        val result = LinkedHashMap<String, MarketLocalizedText>()
        obj.get("i18n")?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.forEach { (lang, el) ->
            val localized = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            result[lang.lowercase()] = MarketLocalizedText(
                name = str(localized, "name"),
                description = str(localized, "description"),
                userTitle = str(localized, "userTitle"),
                userBenefit = str(localized, "userBenefit"),
                userSteps = str(localized, "userSteps"),
                userNeed = str(localized, "userNeed"),
            )
        }
        val flatEn = MarketLocalizedText(
            name = str(obj, "nameEn"),
            description = str(obj, "descriptionEn"),
            userTitle = str(obj, "userTitleEn"),
            userBenefit = str(obj, "userBenefitEn"),
            userSteps = str(obj, "userStepsEn"),
            userNeed = str(obj, "userNeedEn"),
        )
        val hasFlatEn = listOf(
            flatEn.name, flatEn.description, flatEn.userTitle,
            flatEn.userBenefit, flatEn.userSteps, flatEn.userNeed,
        ).any { it != null }
        if (hasFlatEn) {
            val existing = result["en"]
            result["en"] = if (existing == null) {
                flatEn
            } else {
                MarketLocalizedText(
                    name = existing.name ?: flatEn.name,
                    description = existing.description ?: flatEn.description,
                    userTitle = existing.userTitle ?: flatEn.userTitle,
                    userBenefit = existing.userBenefit ?: flatEn.userBenefit,
                    userSteps = existing.userSteps ?: flatEn.userSteps,
                    userNeed = existing.userNeed ?: flatEn.userNeed,
                )
            }
        }
        return result
    }

    private fun resolveUrl(baseDir: String, raw: String): String {
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        if (baseDir.isBlank()) return raw
        return baseDir.trimEnd('/') + "/" + raw.trimStart('/')
    }

    private fun required(obj: JsonObject, name: String): String =
        str(obj, name)?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("缺少必填字段：$name")

    private fun str(obj: JsonObject, name: String): String? =
        obj.get(name)?.takeUnless { it.isJsonNull }?.takeIf { it.isJsonPrimitive }?.asString

    private fun intField(obj: JsonObject, name: String): Int? =
        obj.get(name)?.takeUnless { it.isJsonNull }?.let {
            runCatching { it.asInt }.getOrNull()
        }

    private fun longField(obj: JsonObject, name: String): Long? =
        obj.get(name)?.takeUnless { it.isJsonNull }?.let {
            runCatching { it.asLong }.getOrNull()
        }

    private fun stringList(obj: JsonObject, name: String): List<String> {
        val element: JsonElement = obj.get(name)?.takeUnless { it.isJsonNull } ?: return emptyList()
        if (!element.isJsonArray) return emptyList()
        val array: JsonArray = element.asJsonArray
        return array.mapNotNull { item ->
            item.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
        }
    }
}
