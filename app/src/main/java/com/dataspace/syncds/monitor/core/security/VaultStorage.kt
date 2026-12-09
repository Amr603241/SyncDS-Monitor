package com.dataspace.syncds.monitor.core.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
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

    private val memoryMap = ConcurrentHashMap<String, String>()
    @Volatile
    private var prefs: SharedPreferences? = if (memoryOnly || context == null) null else createSafePrefs(context)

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
                VAULT_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrElse {
            // Wipe corrupted vault file and KeyStore entry, then fall back to clean MODE_PRIVATE storage.
            purgeCorruptedVault(ctx)
            ctx.getSharedPreferences(VAULT_FALLBACK_FILE, Context.MODE_PRIVATE)
        }
    }

    private fun purgeCorruptedVault(ctx: Context) {
        runCatching { ctx.deleteSharedPreferences(VAULT_FILE) }
        runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore")
            ks.load(null)
            if (ks.containsAlias(MasterKey.DEFAULT_MASTER_KEY_ALIAS)) {
                ks.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
            }
        }
    }

    private fun <T> withSafePrefs(fallback: T, block: (SharedPreferences) -> T): T {
        val current = prefs ?: return fallback
        return try {
            block(current)
        } catch (_: Throwable) {
            val ctx = context ?: return fallback
            purgeCorruptedVault(ctx)
            val clean = ctx.getSharedPreferences(VAULT_FALLBACK_FILE, Context.MODE_PRIVATE)
            prefs = clean
            runCatching { block(clean) }.getOrDefault(fallback)
        }
    }

    fun saveApiKey(serverId: String, apiKey: String) {
        memoryMap["key_$serverId"] = apiKey
        withSafePrefs(Unit) { it.edit().putString("key_$serverId", apiKey).apply() }
    }

    fun getApiKey(serverId: String): String? =
        withSafePrefs(memoryMap["key_$serverId"]) { it.getString("key_$serverId", null) }
            ?: memoryMap["key_$serverId"]

    fun saveCertFingerprint(serverId: String, fingerprint: String) {
        val norm = normalizeFingerprint(fingerprint)
        memoryMap["cert_$serverId"] = norm
        withSafePrefs(Unit) { it.edit().putString("cert_$serverId", norm).apply() }
    }

    fun getCertFingerprint(serverId: String): String? =
        withSafePrefs(memoryMap["cert_$serverId"]) { it.getString("cert_$serverId", null) }
            ?: memoryMap["cert_$serverId"]

    fun deleteServerSecrets(serverId: String) {
        memoryMap.remove("key_$serverId")
        memoryMap.remove("cert_$serverId")
        withSafePrefs(Unit) { it.edit().remove("key_$serverId").remove("cert_$serverId").apply() }
    }

    fun setThemeMode(mode: ThemeMode) {
        memoryMap["theme_mode"] = mode.name
        withSafePrefs(Unit) { it.edit().putString("theme_mode", mode.name).apply() }
        _themeMode.value = mode
    }

    private fun loadThemeMode(): ThemeMode {
        val raw = withSafePrefs(memoryMap["theme_mode"]) { it.getString("theme_mode", ThemeMode.SYSTEM.name) }
            ?: ThemeMode.SYSTEM.name
        return runCatching { ThemeMode.valueOf(raw) }.getOrDefault(ThemeMode.SYSTEM)
    }

    companion object {
        private const val VAULT_FILE = "syncds_vault_v2"
        private const val VAULT_FALLBACK_FILE = "syncds_vault_v2_fallback"

        fun inMemoryForTest(): VaultStorage = VaultStorage(context = null, memoryOnly = true)

        fun createWithBrokenKeyStoreForTest(brokenPrefs: SharedPreferences): VaultStorage {
            return VaultStorage(context = null, memoryOnly = false).apply {
                prefs = brokenPrefs
            }
        }

        fun normalizeFingerprint(raw: String): String =
            raw.lowercase().replace(":", "").replace(" ", "").trim()
    }
}
