package com.napstop

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

enum class ThemeMode(val label: String) {
    DARK("Midnight"),
    LIGHT("Daylight"),
    SYSTEM("System");

    companion object {
        fun fromName(raw: String?): ThemeMode =
            entries.firstOrNull { it.name == raw } ?: DARK
    }
}

enum class AlertTone(val label: String, val description: String) {
    GENTLE_CHIME("Gentle Chime", "Soft notification tone with calm cadence"),
    TRANSIT_PULSE("Transit Pulse", "Clear rhythmic ringtone for noisy trains"),
    CLASSIC_ALARM("Classic Alarm", "Full-strength system alarm sound"),
    SILENT_VIBRATE("Silent Commute", "Vibration only — zero audio playback");

    companion object {
        fun fromName(raw: String?): AlertTone =
            entries.firstOrNull { it.name == raw } ?: GENTLE_CHIME
    }
}

enum class VibrationPattern(val label: String, val timings: LongArray) {
    GENTLE("Gentle", longArrayOf(0, 350, 550, 350, 900)),
    HEARTBEAT("Heartbeat", longArrayOf(0, 220, 140, 420, 800)),
    STRONG("Strong", longArrayOf(0, 800, 350, 800, 350)),
    OFF("Off", longArrayOf());

    companion object {
        fun fromName(raw: String?): VibrationPattern =
            entries.firstOrNull { it.name == raw } ?: HEARTBEAT
    }
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val darkMapEnabled: Boolean = true,
    val showJourneyTrail: Boolean = true,
    val useImperialUnits: Boolean = false,
    val alertTone: AlertTone = AlertTone.GENTLE_CHIME,
    val vibrationPattern: VibrationPattern = VibrationPattern.HEARTBEAT,
    val gentleFadeIn: Boolean = true,
    val headphoneOnlySafety: Boolean = false,
    val autoBufferMinutes: Int = 3,
    val lastMapLat: Double? = null,
    val lastMapLon: Double? = null,
    val lastMapZoom: Double = 14.5,
    val hasCompletedOnboarding: Boolean = false
)

private val Context.napStopDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "napstop_preferences"
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DARK_MAP_ENABLED = booleanPreferencesKey("dark_map_enabled")
        val SHOW_JOURNEY_TRAIL = booleanPreferencesKey("show_journey_trail")
        val USE_IMPERIAL_UNITS = booleanPreferencesKey("use_imperial_units")
        val ALERT_TONE = stringPreferencesKey("alert_tone")
        val VIBRATION_PATTERN = stringPreferencesKey("vibration_pattern")
        val GENTLE_FADE_IN = booleanPreferencesKey("gentle_fade_in")
        val HEADPHONE_ONLY_SAFETY = booleanPreferencesKey("headphone_only_safety")
        val AUTO_BUFFER_MINUTES = intPreferencesKey("auto_buffer_minutes")
        val LAST_MAP_LAT = doublePreferencesKey("last_map_lat")
        val LAST_MAP_LON = doublePreferencesKey("last_map_lon")
        val LAST_MAP_ZOOM = doublePreferencesKey("last_map_zoom")
        val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
    }

    val settingsFlow: Flow<UserSettings> = context.napStopDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            UserSettings(
                themeMode = ThemeMode.fromName(prefs[Keys.THEME_MODE]),
                darkMapEnabled = prefs[Keys.DARK_MAP_ENABLED] ?: true,
                showJourneyTrail = prefs[Keys.SHOW_JOURNEY_TRAIL] ?: true,
                useImperialUnits = prefs[Keys.USE_IMPERIAL_UNITS] ?: false,
                alertTone = AlertTone.fromName(prefs[Keys.ALERT_TONE]),
                vibrationPattern = VibrationPattern.fromName(prefs[Keys.VIBRATION_PATTERN]),
                gentleFadeIn = prefs[Keys.GENTLE_FADE_IN] ?: true,
                headphoneOnlySafety = prefs[Keys.HEADPHONE_ONLY_SAFETY] ?: false,
                autoBufferMinutes = (prefs[Keys.AUTO_BUFFER_MINUTES] ?: 3).coerceIn(1, 10),
                lastMapLat = prefs[Keys.LAST_MAP_LAT],
                lastMapLon = prefs[Keys.LAST_MAP_LON],
                lastMapZoom = prefs[Keys.LAST_MAP_ZOOM] ?: 14.5,
                hasCompletedOnboarding = prefs[Keys.HAS_COMPLETED_ONBOARDING] ?: false
            )
        }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.napStopDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDarkMapEnabled(enabled: Boolean) {
        context.napStopDataStore.edit { it[Keys.DARK_MAP_ENABLED] = enabled }
    }

    suspend fun setShowJourneyTrail(enabled: Boolean) {
        context.napStopDataStore.edit { it[Keys.SHOW_JOURNEY_TRAIL] = enabled }
    }

    suspend fun setUseImperialUnits(useImperial: Boolean) {
        context.napStopDataStore.edit { it[Keys.USE_IMPERIAL_UNITS] = useImperial }
    }

    suspend fun setAlertTone(tone: AlertTone) {
        context.napStopDataStore.edit { it[Keys.ALERT_TONE] = tone.name }
    }

    suspend fun setVibrationPattern(pattern: VibrationPattern) {
        context.napStopDataStore.edit { it[Keys.VIBRATION_PATTERN] = pattern.name }
    }

    suspend fun setGentleFadeIn(enabled: Boolean) {
        context.napStopDataStore.edit { it[Keys.GENTLE_FADE_IN] = enabled }
    }

    suspend fun setHeadphoneOnlySafety(enabled: Boolean) {
        context.napStopDataStore.edit { it[Keys.HEADPHONE_ONLY_SAFETY] = enabled }
    }

    suspend fun setAutoBufferMinutes(minutes: Int) {
        context.napStopDataStore.edit { it[Keys.AUTO_BUFFER_MINUTES] = minutes.coerceIn(1, 10) }
    }

    suspend fun saveLastViewport(lat: Double, lon: Double, zoom: Double = 14.5) {
        context.napStopDataStore.edit {
            it[Keys.LAST_MAP_LAT] = lat
            it[Keys.LAST_MAP_LON] = lon
            it[Keys.LAST_MAP_ZOOM] = zoom
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.napStopDataStore.edit { it[Keys.HAS_COMPLETED_ONBOARDING] = completed }
    }
}
