package com.dataspace.syncds.monitor.core.datastore

import android.content.Context
import android.content.SharedPreferences
import com.dataspace.syncds.monitor.ui.theme.MonitorThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class MonitorSettings(
    val themeMode: MonitorThemeMode = MonitorThemeMode.DARK_SLATE,
    val languageCode: String = "system", // "system", "ar", "en"
    val pollIntervalMinutes: Long = 15L, // 15, 30, 60
    val notifyOfflineDevices: Boolean = true,
    val notifyConflicts: Boolean = true,
    val notifyHealthDrop: Boolean = true,
)

@Singleton
class MonitorPreferences @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("syncds_monitor_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<MonitorSettings> = _settings.asStateFlow()

    private fun readSettings(): MonitorSettings {
        val themeName = prefs.getString("theme_mode", MonitorThemeMode.DARK_SLATE.name)
        val theme = runCatching { MonitorThemeMode.valueOf(themeName ?: "") }
            .getOrDefault(MonitorThemeMode.DARK_SLATE)
        return MonitorSettings(
            themeMode = theme,
            languageCode = prefs.getString("lang_code", "system") ?: "system",
            pollIntervalMinutes = prefs.getLong("poll_minutes", 15L),
            notifyOfflineDevices = prefs.getBoolean("notify_offline", true),
            notifyConflicts = prefs.getBoolean("notify_conflicts", true),
            notifyHealthDrop = prefs.getBoolean("notify_health", true),
        )
    }

    fun setThemeMode(mode: MonitorThemeMode) {
        prefs.edit().putString("theme_mode", mode.name).apply()
        _settings.value = readSettings()
    }

    fun setLanguageCode(code: String) {
        prefs.edit().putString("lang_code", code).apply()
        _settings.value = readSettings()
    }

    fun setPollIntervalMinutes(minutes: Long) {
        prefs.edit().putLong("poll_minutes", minutes).apply()
        _settings.value = readSettings()
    }

    fun setAlertToggles(offline: Boolean, conflicts: Boolean, health: Boolean) {
        prefs.edit()
            .putBoolean("notify_offline", offline)
            .putBoolean("notify_conflicts", conflicts)
            .putBoolean("notify_health", health)
            .apply()
        _settings.value = readSettings()
    }
}
