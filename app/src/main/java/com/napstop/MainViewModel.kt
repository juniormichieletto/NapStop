package com.napstop

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = SavedAlarmRepository(
        dao = DatabaseProvider.savedAlarmDao,
        recentSearchDao = DatabaseProvider.recentSearchDao
    )
    private val settingsRepository = SettingsRepository(application.applicationContext)

    val savedAlarms: StateFlow<List<SavedAlarm>> = repository.allAlarms
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val recentSearches: StateFlow<List<RecentSearch>> =
        (repository.recentSearches ?: emptyFlow())
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val userSettings: StateFlow<UserSettings> = settingsRepository.settingsFlow
        .onEach { settings ->
            AppRepository.currentSettings.value = settings
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = UserSettings()
        )

    fun saveAlarm(
        name: String,
        latitude: Double,
        longitude: Double,
        radius: Float = 500f,
        id: Int = 0,
        category: StopCategory = StopCategory.PIN,
        isPaused: Boolean = false
    ) {
        viewModelScope.launch {
            repository.insertAlarm(
                SavedAlarm(
                    id = id,
                    name = name.ifBlank {
                        "Stop (${String.format(Locale.US, "%.4f", latitude)}, ${String.format(Locale.US, "%.4f", longitude)})"
                    },
                    latitude = latitude,
                    longitude = longitude,
                    radius = radius,
                    isPaused = isPaused,
                    category = category.name
                )
            )
        }
    }

    fun toggleAlarmPaused(alarmId: Int, currentlyPaused: Boolean) {
        viewModelScope.launch {
            repository.setPausedState(alarmId, !currentlyPaused)
        }
    }

    fun deleteAlarm(alarm: SavedAlarm) {
        viewModelScope.launch {
            repository.deleteAlarm(alarm)
        }
    }

    fun recordRecentSearch(
        title: String,
        subtitle: String = "",
        latitude: Double? = null,
        longitude: Double? = null
    ) {
        viewModelScope.launch {
            repository.saveRecentSearch(title, subtitle, latitude, longitude)
        }
    }

    fun clearRecentSearches() {
        viewModelScope.launch {
            repository.clearRecentSearches()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setDarkMapEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDarkMapEnabled(enabled) }
    }

    fun setShowJourneyTrail(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setShowJourneyTrail(enabled) }
    }

    fun setUseImperialUnits(useImperial: Boolean) {
        viewModelScope.launch { settingsRepository.setUseImperialUnits(useImperial) }
    }

    fun setAlertTone(tone: AlertTone) {
        viewModelScope.launch { settingsRepository.setAlertTone(tone) }
    }

    fun setVibrationPattern(pattern: VibrationPattern) {
        viewModelScope.launch { settingsRepository.setVibrationPattern(pattern) }
    }

    fun setGentleFadeIn(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setGentleFadeIn(enabled) }
    }

    fun setHeadphoneOnlySafety(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setHeadphoneOnlySafety(enabled) }
    }

    fun setAutoBufferMinutes(minutes: Int) {
        viewModelScope.launch { settingsRepository.setAutoBufferMinutes(minutes) }
    }

    fun saveLastViewport(lat: Double, lon: Double, zoom: Double = 14.5) {
        viewModelScope.launch { settingsRepository.saveLastViewport(lat, lon, zoom) }
    }

    fun markOnboardingCompleted() {
        viewModelScope.launch { settingsRepository.setOnboardingCompleted(true) }
    }
}
