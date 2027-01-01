package eu.kanade.tachiyomi.source

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceScreen
import com.sasa.box.plugin.comic.storage.EncryptedSharedPreferences
import uy.kohesive.injekt.MihonInjektHolder

/**
 * 可配置源。
 *
 * 不依赖 Mihon 的 Injekt；`getSourcePreferences()` 返回进程内实现，
 * 保证扩展初始化时读取配置不会崩溃。设置界面后续再接入宿主 UI。
 */
interface ConfigurableSource : Source {

    fun getSourcePreferences(): SharedPreferences = MihonCompatPrefs.of(preferenceKey())

    fun setupPreferenceScreen(screen: PreferenceScreen)
}

fun ConfigurableSource.preferenceKey(): String = "source_$id"

fun ConfigurableSource.sourcePreferences(): SharedPreferences = getSourcePreferences()

fun sourcePreferences(key: String): SharedPreferences = MihonCompatPrefs.of(key)

/** 按源 id 直接取持久化偏好（不要求源实现 ConfigurableSource）。 */
fun persistedSourcePreferences(id: Long): SharedPreferences = MihonCompatPrefs.of("source_$id")

internal object MihonCompatPrefs {
    private val stores = mutableMapOf<String, InMemorySharedPreferences>()
    private val encryptedStores = mutableMapOf<String, SharedPreferences>()

    @Synchronized
    fun of(key: String): SharedPreferences {
        val context: Context? = MihonInjektHolder.appContext
        if (context != null) {
            // 写入宿主私有目录，重启后扩展仍能读回账号/密码等登录配置；
            // 字符串值经 AndroidKeyStore AES/GCM 加密落盘，旧明文首访自动迁移
            return encryptedStores.getOrPut(key) {
                EncryptedSharedPreferences(
                    context.getSharedPreferences("dockbox_mihon_$key", Context.MODE_PRIVATE),
                )
            }
        }
        // JVM 单测没有 Android Context，退回内存实现
        return stores.getOrPut(key) { InMemorySharedPreferences() }
    }
}

internal class InMemorySharedPreferences : SharedPreferences {
    private val values = LinkedHashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = LinkedHashMap(values)
    override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
        (values[key] as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
    override fun contains(key: String): Boolean = values.containsKey(key)

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        private val removals = mutableSetOf<String>()
        private var clearAll = false

        override fun putString(key: String, value: String?): SharedPreferences.Editor = apply {
            if (value == null) removals += key else pending[key] = value
        }
        override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor = apply {
            if (values == null) removals += key else pending[key] = values.toSet()
        }
        override fun putInt(key: String, value: Int): SharedPreferences.Editor = apply { pending[key] = value }
        override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply { pending[key] = value }
        override fun putFloat(key: String, value: Float): SharedPreferences.Editor = apply { pending[key] = value }
        override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = apply { pending[key] = value }
        override fun remove(key: String): SharedPreferences.Editor = apply { removals += key }
        override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
        override fun commit(): Boolean {
            apply()
            return true
        }
        override fun apply() {
            synchronized(this@InMemorySharedPreferences) {
                if (clearAll) values.clear()
                removals.forEach { values.remove(it) }
                values.putAll(pending)
            }
        }
    }

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit
}
