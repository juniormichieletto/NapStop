package com.napstop

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmStopReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_STOP_ALARM = "com.napstop.ACTION_STOP_ALARM"
        const val ACTION_SNOOZE_ALARM = "com.napstop.ACTION_SNOOZE_ALARM"
        const val ALERT_NOTIFICATION_ID = 2
    }

    override fun onReceive(context: Context, intent: Intent) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

        when (intent.action) {
            ACTION_STOP_ALARM -> {
                AppRepository.disarmAll()
                AlarmController.stopAlarm()
                notificationManager?.cancel(ALERT_NOTIFICATION_ID)
            }
            ACTION_SNOOZE_ALARM -> {
                AlarmController.stopAlarm()
                val currentRadius = AppRepository.customRadius.value ?: AppRepository.dynamicRadius.value
                val tighterRadius = (currentRadius * 0.6f).coerceAtLeast(150f)
                AppRepository.snoozeAlarm(
                    snoozeDurationMs = 90_000L,
                    reducedRadiusMeters = tighterRadius
                )
                notificationManager?.cancel(ALERT_NOTIFICATION_ID)
            }
        }
    }
}
