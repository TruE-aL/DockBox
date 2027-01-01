package uy.kohesive.injekt.api

import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.serialization.json.Json
import uy.kohesive.injekt.MihonInjektHolder
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type

/** Injekt 兼容 API：仅保留扩展实际会调用到的部分。 */
interface TypeReference<T> {
    fun getType(): Type
}

/**
 * 扩展里的 `Injekt.get<T>()` 是 Kotlin inline 函数，会在扩展 APK 内生成一个
 * 继承本类的匿名子类，并把泛型 T 写在 Signature 注解里。
 * 这里通过反射读取泛型父类参数，与真实 Injekt 行为一致。
 */
abstract class FullTypeReference<T> : TypeReference<T> {

    private val resolvedType: Type = resolve()

    override fun getType(): Type = resolvedType

    private fun resolve(): Type {
        var cls: Class<*>? = javaClass
        var guard = 0
        while (cls != null && cls != Any::class.java && guard++ < 16) {
            val superType = cls.genericSuperclass
            if (superType is ParameterizedType) {
                val raw = superType.rawType as? Class<*>
                if (raw != null && FullTypeReference::class.java.isAssignableFrom(raw)) {
                    val arg = superType.actualTypeArguments.firstOrNull()
                    if (arg is Class<*>) return arg
                    if (arg is ParameterizedType && arg.rawType is Class<*>) return arg.rawType as Class<*>
                }
            }
            cls = when (superType) {
                is Class<*> -> superType
                is ParameterizedType -> superType.rawType as? Class<*>
                else -> null
            }
        }
        error("无法解析 Injekt 类型：${javaClass.name}")
    }
}

interface InjektFactory {
    fun <R> getInstance(type: Type): R

    fun <R> getInstanceOrNull(type: Type): R? = runCatching { getInstance<R>(type) }.getOrNull()

    fun <R> getInstanceOrElse(type: Type, default: R): R =
        getInstanceOrNull(type) ?: default

    fun <R> getInstanceOrElse(type: Type, default: () -> R): R =
        getInstanceOrNull(type) ?: default()
}

class InjektionException(message: String) : RuntimeException(message)

/**
 * 最小 Injekt 容器：只负责扩展常用的宿主对象绑定
 * （Application/Context、Json、NetworkHelper/OkHttpClient）。
 */
class InjektScope : InjektFactory {

    override fun <R> getInstance(type: Type): R {
        val raw = when (type) {
            is Class<*> -> type
            is ParameterizedType -> type.rawType as? Class<*>
            else -> null
        }
        val context = MihonInjektHolder.appContext
        val value: Any? = when {
            raw == null -> null
            context != null && raw.isInstance(context) -> context
            raw == Json::class.java -> MihonInjektHolder.json
            raw == NetworkHelper::class.java -> NetworkHelper.shared
            raw == okhttp3.OkHttpClient::class.java -> NetworkHelper.shared.client
            else -> null
        }
        if (value != null) {
            @Suppress("UNCHECKED_CAST")
            return value as R
        }
        throw InjektionException("DockBox 兼容层未提供 Injekt 绑定：$type")
    }
}
