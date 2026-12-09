package com.dataspace.syncds.monitor.core.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }

/**
 * Dual-layer persistent vault:
 * 1. Primary: AndroidKeyStore EncryptedSharedPreferences.
 * 2. Mirror: AES-256-GCM persistent fallback keyed deterministically to app ID,
 *    preserving API keys and server profiles if KeyStore fails across upgrades.
 */
@Singleton
class VaultStorage private constructor(
    private val context: Context?,
    private val memoryOnly: Boolean,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context, memoryOnly = false)

    private val memoryMap = ConcurrentHashMap<String, String>()
    private val appSecretKey: SecretKeySpec by lazy {
        val seed = (context?.packageName ?: "com.dataspace.syncds.monitor") + "#v2-persistent-vault"
        SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(seed.toByteArray()), "AES")
    }

    @Volatile
    private var primaryPrefs: SharedPreferences? = if (memoryOnly || context == null) null else createPrimaryPrefs(context)
    private val mirrorPrefs: SharedPreferences? by lazy {
        if (memoryOnly || context == null) null
        else context.getSharedPreferences(VAULT_FALLBACK_FILE, Context.MODE_PRIVATE)
    }

    private val _themeMode = MutableStateFlow(loadThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    init {
        migrateLegacyVaultIfNeeded()
    }

    @Suppress("DEPRECATION")
    private fun createPrimaryPrefs(ctx: Context): SharedPreferences? {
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
        }.getOrNull()
    }

    private fun encryptFallback(plain: String): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, appSecretKey, GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = iv + ct
        return "AESV1:" + Base64.getEncoder().encodeToString(combined)
    }

    private fun decryptFallback(raw: String): String? {
        if (!raw.startsWith("AESV1:")) return raw
        return runCatching {
            val combined = Base64.getDecoder().decode(raw.removePrefix("AESV1:"))
            val iv = combined.copyOfRange(0, 12)
            val ct = combined.copyOfRange(12, combined.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, appSecretKey, GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun putValue(key: String, value: String) {
        memoryMap[key] = value
        runCatching { primaryPrefs?.edit()?.putString(key, value)?.apply() }
        runCatching { mirrorPrefs?.edit()?.putString(key, encryptFallback(value))?.apply() }
    }

    private fun getValue(key: String): String? {
        memoryMap[key]?.let { return it }
        val primaryVal = runCatching { primaryPrefs?.getString(key, null) }.getOrNull()
        if (!primaryVal.isNullOrBlank()) return primaryVal
        val mirrorRaw = runCatching { mirrorPrefs?.getString(key, null) }.getOrNull() ?: return null
        return decryptFallback(mirrorRaw)?.also { recovered ->
            memoryMap[key] = recovered
        }
    }

    private fun removeValue(key: String) {
        memoryMap.remove(key)
        runCatching { primaryPrefs?.edit()?.remove(key)?.apply() }
        runCatching { mirrorPrefs?.edit()?.remove(key)?.apply() }
    }

    fun saveApiKey(serverId: String, apiKey: String) = putValue("key_$serverId", apiKey)
    fun getApiKey(serverId: String): String? = getValue("key_$serverId")

    fun saveCertFingerprint(serverId: String, fingerprint: String) =
        putValue("cert_$serverId", normalizeFingerprint(fingerprint))

    fun getCertFingerprint(serverId: String): String? = getValue("cert_$serverId")

    fun saveServersBackup(json: String) {
        putValue("servers_backup_json", json)
        val rk = getOrCreateRecoveryKey()
        val sealed = SyncDsCrypto.encryptAesGcmWithRecoveryKey(rk, json)
        runCatching { mirrorPrefs?.edit()?.putString(KEY_RECOVERY_BACKUP_BLOB, sealed)?.apply() }
    }

    fun getServersBackup(): String? {
        getValue("servers_backup_json")?.let { return it }
        val sealed = runCatching { mirrorPrefs?.getString(KEY_RECOVERY_BACKUP_BLOB, null) }.getOrNull()
        val rk = getValue(KEY_RECOVERY_KEY)
        if (!sealed.isNullOrBlank() && !rk.isNullOrBlank()) {
            return SyncDsCrypto.decryptAesGcmWithRecoveryKey(rk, sealed)?.also { recovered ->
                putValue("servers_backup_json", recovered)
            }
        }
        return null
    }

    /**
     * Silent One-Time Migration: preserves all previously stored servers & keys from
     * legacy AESV1 fallback / primary prefs into the Recovery-Key-backed AESV2 vault.
     */
    fun migrateLegacyVaultIfNeeded() {
        if (getValue(KEY_MIGRATED_V1) == "true") return
        val rk = getOrCreateRecoveryKey()
        val existingBackup = getValue("servers_backup_json")
        if (!existingBackup.isNullOrBlank()) {
            val sealed = SyncDsCrypto.encryptAesGcmWithRecoveryKey(rk, existingBackup)
            runCatching { mirrorPrefs?.edit()?.putString(KEY_RECOVERY_BACKUP_BLOB, sealed)?.apply() }
        }
        putValue(KEY_MIGRATED_V1, "true")
    }

    fun getOrCreateRecoveryKey(): String {
        getValue(KEY_RECOVERY_KEY)?.takeIf { it.isNotBlank() }?.let { return it }
        val generated = SyncDsCrypto.generateRecoveryKey()
        putValue(KEY_RECOVERY_KEY, generated)
        return generated
    }

    fun rotateRecoveryKey(): String {
        val next = SyncDsCrypto.generateRecoveryKey()
        putValue(KEY_RECOVERY_KEY, next)
        getServersBackup()?.let { backup ->
            val sealed = SyncDsCrypto.encryptAesGcmWithRecoveryKey(next, backup)
            runCatching { mirrorPrefs?.edit()?.putString(KEY_RECOVERY_BACKUP_BLOB, sealed)?.apply() }
        }
        return next
    }

    fun exportRecoveryBundle(): String? {
        val backup = getServersBackup() ?: return null
        val rk = getOrCreateRecoveryKey()
        return SyncDsCrypto.encryptAesGcmWithRecoveryKey(rk, backup)
    }

    fun importRecoveryBundle(recoveryKey: String, encryptedBundle: String): String? {
        val plain = SyncDsCrypto.decryptAesGcmWithRecoveryKey(recoveryKey, encryptedBundle) ?: return null
        putValue(KEY_RECOVERY_KEY, recoveryKey.trim())
        putValue("servers_backup_json", plain)
        runCatching { mirrorPrefs?.edit()?.putString(KEY_RECOVERY_BACKUP_BLOB, encryptedBundle)?.apply() }
        return plain
    }

    fun saveClipboardKey(serverId: String, keyBase64: String) = putValue("clipkey_$serverId", keyBase64)
    fun getClipboardKey(serverId: String): String? = getValue("clipkey_$serverId")

    fun deleteServerSecrets(serverId: String) {
        removeValue("key_$serverId")
        removeValue("cert_$serverId")
    }

    fun setThemeMode(mode: ThemeMode) {
        putValue("theme_mode", mode.name)
        _themeMode.value = mode
    }

    private fun loadThemeMode(): ThemeMode {
        val raw = getValue("theme_mode") ?: ThemeMode.SYSTEM.name
        return runCatching { ThemeMode.valueOf(raw) }.getOrDefault(ThemeMode.SYSTEM)
    }

    companion object {
        private const val VAULT_FILE = "syncds_vault_v2"
        private const val VAULT_FALLBACK_FILE = "syncds_vault_v2_fallback"
        private const val KEY_RECOVERY_KEY = "vault_recovery_key_v1"
        private const val KEY_RECOVERY_BACKUP_BLOB = "vault_recovery_backup_aesv2"
        private const val KEY_MIGRATED_V1 = "vault_recovery_migrated_v1"

        fun inMemoryForTest(): VaultStorage = VaultStorage(context = null, memoryOnly = true)

        fun createWithBrokenKeyStoreForTest(brokenPrefs: SharedPreferences): VaultStorage {
            return VaultStorage(context = null, memoryOnly = false).apply {
                primaryPrefs = brokenPrefs
            }
        }

        fun normalizeFingerprint(raw: String): String =
            raw.lowercase().replace(":", "").replace(" ", "").trim()
    }
}
