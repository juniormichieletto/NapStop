package com.napstop

import android.location.Location
import com.napstop.util.JourneyTrailRecorder
import kotlinx.coroutines.flow.MutableStateFlow
import org.osmdroid.util.GeoPoint

sealed interface AlarmState {
    data object Idle : AlarmState
    data class Armed(
        val startDistanceMeters: Float? = null,
        val startedAtMillis: Long = System.currentTimeMillis()
    ) : AlarmState

    data class Ringing(
        val triggeredAtMillis: Long = System.currentTimeMillis(),
        val isTestPreview: Boolean = false
    ) : AlarmState

    data class Snoozed(
        val resumeAtMillis: Long,
        val reducedRadiusMeters: Float? = null
    ) : AlarmState
}

object AppRepository {
    // The target destination
    val targetLocation = MutableStateFlow<GeoPoint?>(null)

    // Friendly target title & secondary subtitle
    val targetName = MutableStateFlow("")
    val targetSubtitle = MutableStateFlow("")

    // Custom radius if the user specified one, null if dynamic
    val customRadius = MutableStateFlow<Float?>(null)

    // Whether the alarm is currently active (armed, ringing, or snoozed)
    val isAlarmActive = MutableStateFlow(false)

    // Rich lifecycle state for Nap Mode, Wake-Up screen, and Snooze
    val alarmState = MutableStateFlow<AlarmState>(AlarmState.Idle)

    // The user's current location (updated by foreground/service)
    val currentLocation = MutableStateFlow<Location?>(null)

    // Distance-filtered breadcrumb trail recorded during an active nap session
    val journeyTrail = MutableStateFlow<List<GeoPoint>>(emptyList())

    // The dynamic radius in meters that we trigger the alarm on
    val dynamicRadius = MutableStateFlow(500f)

    // Dimmed OLED sleep screen toggle during Active Nap Mode
    val isOledSleepMode = MutableStateFlow(false)

    // Latest persisted settings mirrored for non-Compose consumers (Service & AlarmController)
    val currentSettings = MutableStateFlow(UserSettings())

    fun armAlarm(
        startDistanceMeters: Float?,
        originPoint: GeoPoint? = currentLocation.value?.let { GeoPoint(it.latitude, it.longitude) }
    ) {
        isAlarmActive.value = true
        isOledSleepMode.value = false
        journeyTrail.value = if (originPoint != null) listOf(originPoint) else emptyList()
        alarmState.value = AlarmState.Armed(
            startDistanceMeters = startDistanceMeters,
            startedAtMillis = System.currentTimeMillis()
        )
    }

    fun recordTrailPoint(location: Location) {
        if (!isAlarmActive.value) return
        val accuracy = if (location.hasAccuracy()) location.accuracy else null
        recordTrailGeoPoint(GeoPoint(location.latitude, location.longitude), accuracy)
    }

    fun recordTrailGeoPoint(point: GeoPoint, accuracyMeters: Float? = null) {
        if (!isAlarmActive.value) return
        val updated = JourneyTrailRecorder.appendPointIfValid(
            existing = journeyTrail.value,
            candidate = point,
            accuracyMeters = accuracyMeters
        )
        if (updated !== journeyTrail.value) {
            journeyTrail.value = updated
        }
    }

    fun triggerRinging(isTestPreview: Boolean = false) {
        isOledSleepMode.value = false
        if (!isTestPreview) {
            isAlarmActive.value = true
        }
        alarmState.value = AlarmState.Ringing(
            triggeredAtMillis = System.currentTimeMillis(),
            isTestPreview = isTestPreview
        )
    }

    fun snoozeAlarm(snoozeDurationMs: Long = 90_000L, reducedRadiusMeters: Float? = null) {
        val currentState = alarmState.value
        if (currentState is AlarmState.Ringing && currentState.isTestPreview) {
            disarmAll()
            return
        }
        isAlarmActive.value = true
        isOledSleepMode.value = false
        alarmState.value = AlarmState.Snoozed(
            resumeAtMillis = System.currentTimeMillis() + snoozeDurationMs,
            reducedRadiusMeters = reducedRadiusMeters
        )
    }

    fun disarmAll() {
        isAlarmActive.value = false
        isOledSleepMode.value = false
        journeyTrail.value = emptyList()
        alarmState.value = AlarmState.Idle
    }
}
