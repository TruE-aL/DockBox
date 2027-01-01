package com.sasa.box.plugin

import android.content.Context
import com.sasa.box.kernel.security.PluginSignature

/**
 * 插件签名公钥的 TOFU（Trust On First Use）信任库。
 *
 * - 内置默认公钥（DockBox 官方 `DockBox-plugins/keys/plugin_signing_public.pem`，
 *   pubkeyId = 618343aac77a05df）天然受信。
 * - 其它 pubkeyId 首次安装时记录公钥；之后同一 id 若出现不同公钥，必须二次确认，
 *   防止攻击者用相同 id 替换公钥。
 * - 记录在 SharedPreferences `dockbox_plugin_trust`，键为 `key:<pubkeyId>`。
 */
sealed interface PluginTrustDecision {
    data object Unsigned : PluginTrustDecision
    data class Trusted(val pubkeyId: String) : PluginTrustDecision
    data class FirstUse(val pubkeyId: String) : PluginTrustDecision
    data class KeyChanged(
        val pubkeyId: String,
        val oldPublicKeyDerBase64: String,
        val newPublicKeyDerBase64: String,
    ) : PluginTrustDecision
}

object PluginTrustStore {

    const val DEFAULT_PUBKEY_ID = "618343aac77a05df"
    const val DEFAULT_PUBLIC_KEY_DER_BASE64 =
        "MCowBQYDK2VwAyEAHInVVFw5K843ZGbVF/sFxchnWvhSXegnQ8PT/eFppSk="

    private const val PREFS = "dockbox_plugin_trust"
    private const val KEY_PREFIX = "key:"

    fun check(
        context: Context,
        result: PluginSignature.VerifyResult,
    ): PluginTrustDecision {
        if (result !is PluginSignature.VerifyResult.Verified) {
            return PluginTrustDecision.Unsigned
        }
        val known = knownKey(context, result.pubkeyId)
            ?: return PluginTrustDecision.FirstUse(result.pubkeyId)
        return if (known == result.publicKeyDerBase64) {
            PluginTrustDecision.Trusted(result.pubkeyId)
        } else {
            PluginTrustDecision.KeyChanged(
                pubkeyId = result.pubkeyId,
                oldPublicKeyDerBase64 = known,
                newPublicKeyDerBase64 = result.publicKeyDerBase64,
            )
        }
    }

    fun remember(
        context: Context,
        result: PluginSignature.VerifyResult,
    ) {
        val verified = result as? PluginSignature.VerifyResult.Verified ?: return
        if (verified.pubkeyId == DEFAULT_PUBKEY_ID &&
            verified.publicKeyDerBase64 == DEFAULT_PUBLIC_KEY_DER_BASE64
        ) {
            return
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PREFIX + verified.pubkeyId, verified.publicKeyDerBase64)
            .apply()
    }

    private fun knownKey(context: Context, pubkeyId: String): String? {
        if (pubkeyId.equals(DEFAULT_PUBKEY_ID, ignoreCase = true)) {
            return DEFAULT_PUBLIC_KEY_DER_BASE64
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PREFIX + pubkeyId, null)
    }
}
