package com.napstop

import com.napstop.util.CommuteFormatters
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommuteFormattersAndRoutingTest {

    @After
    fun tearDown() {
        AppRepository.disarmAll()
    }

    @Test
    fun formatDistance_handlesMetricAndImperial() {
        assertEquals("450 m", CommuteFormatters.formatDistance(450f, useImperial = false))
        assertEquals("2.4 km", CommuteFormatters.formatDistance(2400f, useImperial = false))
        assertEquals("1.0 mi", CommuteFormatters.formatDistance(1609.344f, useImperial = true))
        assertEquals("328 ft", CommuteFormatters.formatDistance(100f, useImperial = true))
        assertEquals("--", CommuteFormatters.formatDistance(null, useImperial = false))
    }

    @Test
    fun computeApproachProgress_clampsCleanly() {
        assertEquals(
            0.5f,
            CommuteFormatters.computeApproachProgress(
                initialDistanceMeters = 2500f,
                currentDistanceMeters = 1500f,
                triggerRadiusMeters = 500f
            ),
            0.01f
        )
        assertEquals(
            1f,
            CommuteFormatters.computeApproachProgress(
                initialDistanceMeters = 2500f,
                currentDistanceMeters = 200f,
                triggerRadiusMeters = 500f
            ),
            0.01f
        )
        assertEquals(
            0f,
            CommuteFormatters.computeApproachProgress(
                initialDistanceMeters = 2500f,
                currentDistanceMeters = 3000f,
                triggerRadiusMeters = 500f
            ),
            0.01f
        )
    }

    @Test
    fun computeDynamicRadius_respectsBufferMinutes() {
        // 15 m/s * 180s = 2700m
        assertEquals(2700f, CommuteFormatters.computeDynamicRadius(15f, bufferMinutes = 3), 0.1f)
        // Stationary falls back to minimum 500m
        assertEquals(500f, CommuteFormatters.computeDynamicRadius(0f, bufferMinutes = 2), 0.1f)
    }

    @Test
    fun audioRouting_respectsHeadphonesAndSafetyLock() {
        val defaultSettings = UserSettings()
        assertEquals(
            AudioRoutingMode.HEADPHONES_PRIVATE,
            AlarmController.determineAudioRouting(headphoneConnected = true, settings = defaultSettings)
        )
        assertEquals(
            AudioRoutingMode.SPEAKER_ALARM,
            AlarmController.determineAudioRouting(headphoneConnected = false, settings = defaultSettings)
        )

        val lockedSettings = UserSettings(headphoneOnlySafety = true)
        assertEquals(
            AudioRoutingMode.HEADPHONE_SAFETY_VIBRATION_ONLY,
            AlarmController.determineAudioRouting(headphoneConnected = false, settings = lockedSettings)
        )
        assertEquals(
            AudioRoutingMode.HEADPHONES_PRIVATE,
            AlarmController.determineAudioRouting(headphoneConnected = true, settings = lockedSettings)
        )

        val silentSettings = UserSettings(alertTone = AlertTone.SILENT_VIBRATE)
        assertEquals(
            AudioRoutingMode.SILENT_VIBRATION_ONLY,
            AlarmController.determineAudioRouting(headphoneConnected = true, settings = silentSettings)
        )
    }

    @Test
    fun appRepository_alarmStateLifecycleTransitions() {
        AppRepository.armAlarm(startDistanceMeters = 3000f)
        assertTrue(AppRepository.isAlarmActive.value)
        assertTrue(AppRepository.alarmState.value is AlarmState.Armed)

        AppRepository.triggerRinging(isTestPreview = false)
        assertTrue(AppRepository.alarmState.value is AlarmState.Ringing)

        AppRepository.snoozeAlarm(snoozeDurationMs = 60_000L, reducedRadiusMeters = 250f)
        assertTrue(AppRepository.isAlarmActive.value)
        assertTrue(AppRepository.alarmState.value is AlarmState.Snoozed)

        AppRepository.disarmAll()
        assertFalse(AppRepository.isAlarmActive.value)
        assertEquals(AlarmState.Idle, AppRepository.alarmState.value)
    }
}
