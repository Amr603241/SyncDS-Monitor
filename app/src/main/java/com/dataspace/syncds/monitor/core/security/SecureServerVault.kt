package com.dataspace.syncds.monitor.core.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SecureServerVault @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs: SharedPreferences by lazy {
        runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "syncds_monitor_vault",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrElse {
            // Safe fallback on devices/emulators with broken AndroidKeyStore providers.
            context.getSharedPreferences("syncds_monitor_vault_fallback", Context.MODE_PRIVATE)
        }
    }

    fun saveApiKey(serverId: String, apiKey: String) {
        runCatching {
            prefs.edit().putString("api_key_$serverId", apiKey.trim()).apply()
        }
    }

    fun getApiKey(serverId: String): String? =
        runCatching { prefs.getString("api_key_$serverId", null) }.getOrNull()

    fun saveCertFingerprint(serverId: String, sha256Hex: String) {
        runCatching {
            prefs.edit().putString("cert_fp_$serverId", normalizeFingerprint(sha256Hex)).apply()
        }
    }

    fun getCertFingerprint(serverId: String): String? =
        runCatching { prefs.getString("cert_fp_$serverId", null) }.getOrNull()

    fun removeServerSecrets(serverId: String) {
        runCatching {
            prefs.edit()
                .remove("api_key_$serverId")
                .remove("cert_fp_$serverId")
                .apply()
        }
    }

    companion object {
        fun normalizeFingerprint(fp: String): String =
            fp.replace(":", "").trim().lowercase()
    }
}
