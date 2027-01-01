package com.sasa.box.plugin.comic.storage

import android.content.SharedPreferences
import android.util.Log
import com.sasa.box.kernel.security.SecretBox

/**
 * 透明加密 SharedPreferences 包装：字符串值使用 AndroidKeyStore AES/GCM 加密落盘。
 *
 * - 读取旧明文时在首次访问自动加密回写（迁移失败保留明文并记日志，不丢登录态）
 * - 扩展 / androidx.preference 通过 getString/putString 仍看到明文
 * - 非字符串类型（布尔/整数等）保持原样
 */
internal class EncryptedSharedPreferences(
    private val base: SharedPreferences,
) : SharedPreferences by base {

    init {
        migratePlaintext()
    }

    override fun getString(key: String?, defValue: String?): String? {
        val raw = base.getString(key, null) ?: return defValue
        if (!SecretBox.isEncrypted(raw)) return raw
        val decrypted = SecretBox.decrypt(raw)
        if (decrypted == null) {
            Log.w("DockBox/Prefs", "解密偏好失败（保留密文）：$key")
            return defValue
        }
        return decrypted
    }

    override fun edit(): SharedPreferences.Editor = EncryptedEditor(base.edit())

    private fun migratePlaintext() {
        val all = runCatching { base.all }.getOrNull() ?: return
        val editor = base.edit()
        var changed = false
        all.forEach { (key, value) ->
            if (value is String && !SecretBox.isEncrypted(value)) {
                val encrypted = SecretBox.encrypt(value)
                if (encrypted != null) {
                    editor.putString(key, encrypted)
                    changed = true
                } else {
                    Log.w("DockBox/Prefs", "加密偏好失败（保留明文）：$key")
                }
            }
        }
        if (changed) editor.apply()
    }

    private inner class EncryptedEditor(
        private val delegate: SharedPreferences.Editor,
    ) : SharedPreferences.Editor by delegate {

        override fun putString(key: String?, value: String?): SharedPreferences.Editor {
            if (value == null) {
                delegate.putString(key, null)
                return this
            }
            val encrypted = SecretBox.encrypt(value)
            if (encrypted != null) {
                delegate.putString(key, encrypted)
            } else {
                Log.w("DockBox/Prefs", "加密偏好失败（降级明文）：$key")
                delegate.putString(key, value)
            }
            return this
        }
    }
}
