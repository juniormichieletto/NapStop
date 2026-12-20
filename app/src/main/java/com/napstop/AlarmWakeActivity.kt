package com.napstop

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.napstop.ui.components.WakeUpAlertOverlay
import com.napstop.ui.theme.MyApplicationTheme
import com.napstop.util.CommuteFormatters

/**
 * Dedicated full-screen Wake-Up Alarm Activity launched via NotificationCompat.setFullScreenIntent.
 * Displays directly over the lock screen and turns the display on just like a system alarm clock.
 */
class AlarmWakeActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureLockScreenDisplay()

        setContent {
            val settings by AppRepository.currentSettings.collectAsStateWithLifecycle()
            val alarmState by AppRepository.alarmState.collectAsStateWithLifecycle()
            val targetName by AppRepository.targetName.collectAsStateWithLifecycle()
            val targetLoc by AppRepository.targetLocation.collectAsStateWithLifecycle()
            val currentLoc by AppRepository.currentLocation.collectAsStateWithLifecycle()
            val customRadius by AppRepository.customRadius.collectAsStateWithLifecycle()
            val dynamicRadius by AppRepository.dynamicRadius.collectAsStateWithLifecycle()

            LaunchedEffect(alarmState) {
                if (alarmState !is AlarmState.Ringing) {
                    closeWakeScreen()
                }
            }

            val distanceMeters = remember(currentLoc, targetLoc) {
                val cur = currentLoc
                val tgt = targetLoc
                if (cur != null && tgt != null) {
                    val dest = Location("").apply {
                        latitude = tgt.latitude
                        longitude = tgt.longitude
                    }
                    cur.distanceTo(dest)
                } else {
                    null
                }
            }

            val distanceText = remember(distanceMeters, settings.useImperialUnits) {
                CommuteFormatters.formatDistance(distanceMeters, settings.useImperialUnits)
            }

            val headphonesConnected = remember {
                AlarmController.areHeadphonesConnected(this)
            }
            val audioRoutingMode = remember(headphonesConnected, settings) {
                AlarmController.determineAudioRouting(headphonesConnected, settings)
            }

            val ringingState = alarmState as? AlarmState.Ringing

            MyApplicationTheme(themeMode = settings.themeMode) {
                WakeUpAlertOverlay(
                    destinationTitle = targetName.ifBlank { "Your Destination" },
                    distanceText = distanceText,
                    audioRoutingMode = audioRoutingMode,
                    isTestPreview = ringingState?.isTestPreview == true,
                    onDismissAlarm = { dismissAlarmAndClose() },
                    onSnoozeAlarm = {
                        val activeRadius = customRadius ?: dynamicRadius
                        snoozeAlarmAndClose(activeRadius)
                    }
                )
            }
        }
    }

    private fun configureLockScreenDisplay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun dismissAlarmAndClose() {
        AppRepository.disarmAll()
        AlarmController.stopAlarm()
        val notificationManager =
            getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        notificationManager?.cancel(AlarmStopReceiver.ALERT_NOTIFICATION_ID)
        stopService(Intent(this, LocationAlarmService::class.java))
        closeWakeScreen()
    }

    private fun snoozeAlarmAndClose(activeRadiusMeters: Float) {
        AlarmController.stopAlarm()
        val notificationManager =
            getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        notificationManager?.cancel(AlarmStopReceiver.ALERT_NOTIFICATION_ID)
        val tighterRadius = (activeRadiusMeters * 0.6f).coerceAtLeast(150f)
        AppRepository.snoozeAlarm(
            snoozeDurationMs = 90_000L,
            reducedRadiusMeters = tighterRadius
        )
        closeWakeScreen()
    }

    private fun closeWakeScreen() {
        if (!isFinishing) {
            finishAndRemoveTask()
        }
    }
}
