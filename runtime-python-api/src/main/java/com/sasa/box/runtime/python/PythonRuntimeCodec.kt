package com.sasa.box.runtime.python

import com.google.gson.Gson
import com.google.gson.JsonParser

/**
 * AIDL 字符串载荷编解码。客户端与服务端共用，避免 Parcelable 版本不一致。
 */
object PythonRuntimeCodec {
    private val gson = Gson()

    private data class UnitResult(val ok: Boolean, val error: String? = null)

    fun encodeStart(result: PythonRuntimeService.StartResult): String = gson.toJson(result)

    fun decodeStart(json: String): PythonRuntimeService.StartResult = runCatching {
        gson.fromJson(json, PythonRuntimeService.StartResult::class.java)
    }.getOrNull() ?: PythonRuntimeService.StartResult(ok = false, error = "解析运行时 start 结果失败")

    fun encodeStringResult(result: PythonRuntimeService.Result<String>): String = gson.toJson(result)

    fun decodeStringResult(json: String): PythonRuntimeService.Result<String> = runCatching {
        val obj = JsonParser.parseString(json).asJsonObject
        PythonRuntimeService.Result(
            ok = obj.get("ok")?.asBoolean ?: false,
            data = obj.get("data")?.takeIf { !it.isJsonNull }?.asString,
            error = obj.get("error")?.takeIf { !it.isJsonNull }?.asString,
        )
    }.getOrElse {
        PythonRuntimeService.Result(false, error = "解析运行时结果失败：${it.message}")
    }

    fun encodeUnitResult(result: PythonRuntimeService.Result<Unit>): String =
        gson.toJson(UnitResult(result.ok, result.error))

    fun decodeUnitResult(json: String): PythonRuntimeService.Result<Unit> = runCatching {
        val obj = JsonParser.parseString(json).asJsonObject
        PythonRuntimeService.Result(
            ok = obj.get("ok")?.asBoolean ?: false,
            data = Unit,
            error = obj.get("error")?.takeIf { !it.isJsonNull }?.asString,
        )
    }.getOrElse {
        PythonRuntimeService.Result(false, error = "解析运行时结果失败：${it.message}")
    }

    fun encodeArgs(args: Array<out Any?>): String = gson.toJson(args.toList())

    fun decodeArgs(argsJson: String): Array<Any?> {
        if (argsJson.isBlank()) return emptyArray()
        return runCatching {
            gson.fromJson(argsJson, Array<Any?>::class.java) ?: emptyArray()
        }.getOrDefault(emptyArray())
    }

    fun encodeParams(params: Map<String, String>?): String =
        gson.toJson(params ?: emptyMap<String, String>())

    fun decodeParams(json: String?): Map<String, String> {
        if (json.isNullOrBlank()) return emptyMap()
        return runCatching {
            val array = JsonParser.parseString(json).asJsonObject
            array.entrySet().associate { (k, v) ->
                k to (if (v.isJsonNull) "" else v.asString)
            }
        }.getOrDefault(emptyMap())
    }

    fun encodeProxyResult(result: Array<Any?>?): String? =
        result?.let { gson.toJson(it.toList()) }

    fun decodeProxyResult(json: String?): Array<Any?>? {
        if (json.isNullOrBlank() || json == "null") return null
        return runCatching {
            val list = gson.fromJson(json, List::class.java)
            list?.map { it }?.toTypedArray() ?: emptyArray()
        }.getOrNull()
    }
}
