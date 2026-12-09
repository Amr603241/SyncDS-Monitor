package com.dataspace.syncds.monitor.core.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }

@Singleton
class VaultStorage private constructor(
    private val context: Context?,
    private val memoryOnly: Boolean,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context, memoryOnly = false)

    private val memoryMap = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val prefs: SharedPreferences? by lazy { if (memoryOnly || context == null) null else createSafePrefs(context) }

    private val _themeMode = MutableStateFlow(loadThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    @Suppress("DEPRECATION")
    private fun createSafePrefs(ctx: Context): SharedPreferences {
        return runCatching {
            val masterKey = MasterKey.Builder(ctx)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                ctx,
                "syncds_vault_v2",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrElse {
            // Automatic fallback if Android Keystore throws KeyStoreException / AEADBadTagException.
            ctx.getSharedPreferences("syncds_vault_v2_fallback", Context.MODE_PRIVATE)
        }
    }

    fun saveApiKey(serverId: String, apiKey: String) {
        prefs?.edit()?.putString("key_$serverId", apiKey)?.apply() ?: run { memoryMap["key_$serverId"] = apiKey }
    }

    fun getApiKey(serverId: String): String? = prefs?.getString("key_$serverId", null) ?: memoryMap["key_$serverId"]

    fun saveCertFingerprint(serverId: String, fingerprint: String) {
        val norm = normalizeFingerprint(fingerprint)
        prefs?.edit()?.putString("cert_$serverId", norm)?.apply() ?: run { memoryMap["cert_$serverId"] = norm }
    }

    fun getCertFingerprint(serverId: String): String? = prefs?.getString("cert_$serverId", null) ?: memoryMap["cert_$serverId"]

    fun deleteServerSecrets(serverId: String) {
        prefs?.edit()?.remove("key_$serverId")?.remove("cert_$serverId")?.apply()
        memoryMap.remove("key_$serverId")
        memoryMap.remove("cert_$serverId")
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs?.edit()?.putString("theme_mode", mode.name)?.apply() ?: run { memoryMap["theme_mode"] = mode.name }
        _themeMode.value = mode
    }

    private fun loadThemeMode(): ThemeMode {
        val raw = prefs?.getString("theme_mode", ThemeMode.SYSTEM.name) ?: memoryMap["theme_mode"] ?: ThemeMode.SYSTEM.name
        return runCatching { ThemeMode.valueOf(raw) }.getOrDefault(ThemeMode.SYSTEM)
    }

    companion object {
        fun inMemoryForTest(): VaultStorage = VaultStorage(context = null, memoryOnly = true)

        fun normalizeFingerprint(raw: String): String =
            raw.lowercase().replace(":", "").replace(" ", "").trim()
    }
}
