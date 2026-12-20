package com.napstop

import android.app.Notification
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.napstop.util.CommuteFormatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

class LocationAlarmService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var notificationManager: NotificationManager
    private var wakeLock: PowerManager.WakeLock? = null

    private val channelId = "NapStopTrackingChannel"
    private val alertChannelId = "NapStopWakeUpAlarmChannel_v2"
    private val notificationId = 1

    private var isAlarmTriggered = false

    override fun onCreate() {
        super.onCreate()
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        notificationManager = getSystemService(NotificationManager::class.java)

        // Acquire partial WakeLock to keep location checks alive during Doze / screen-off naps
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "NapStop::BackgroundLocationWakeLock"
            ).apply {
                acquire(4 * 60 * 60 * 1000L) // 4-hour safety timeout
            }
            Log.d("LocationAlarmService", "Partial WakeLock acquired.")
        } catch (e: Exception) {
            Log.e("LocationAlarmService", "Failed to acquire WakeLock", e)
        }

        createNotificationChannels()

        AppRepository.isAlarmActive.onEach { isActive ->
            if (!isActive) {
                isAlarmTriggered = false
                stopSelf()
            }
        }.launchIn(serviceScope)

        AppRepository.alarmState.onEach { state ->
            if (state is AlarmState.Snoozed) {
                isAlarmTriggered = false
            }
        }.launchIn(serviceScope)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundService()
        requestLocationUpdates()
        return START_STICKY
    }

    private fun buildMainPendingIntent(): PendingIntent {
        val notificationIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            this,
            0,
            notificationIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun buildFullScreenAlarmPendingIntent(): PendingIntent {
        val wakeIntent = Intent(this, AlarmWakeActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NO_USER_ACTION or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        return PendingIntent.getActivity(
            this,
            100,
            wakeIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun buildFullScreenAlarmPendingIntent(): PendingIntent {
        val wakeIntent = Intent(this, AlarmWakeActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NO_USER_ACTION or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        return PendingIntent.getActivity(
            this,
            100,
            wakeIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun buildActionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, AlarmStopReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun startForegroundService() {
        val stopLabel = AppRepository.targetName.value.ifBlank { "your stop" }

        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("NapStop Active · $stopLabel")
            .setContentText("Monitoring GPS approach — rest easy")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(buildMainPendingIntent())
            .addAction(
                0,
                "Stop Nap",
                buildActionPendingIntent(AlarmStopReceiver.ACTION_STOP_ALARM, 1)
            )
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(notificationId, notification)
        }
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(locationResult: LocationResult) {
            val location = locationResult.lastLocation ?: return
            AppRepository.currentLocation.value = location
            AppRepository.recordTrailPoint(location)

            checkAlarmCondition(location)
            updateNotificationWithDistance(location)
        }
    }

    private fun requestLocationUpdates() {
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000)
            .setMinUpdateIntervalMillis(2000)
            .build()

        try {
            fusedLocationClient.requestLocationUpdates(
                locationRequest,
                locationCallback,
                Looper.getMainLooper()
            )
        } catch (e: SecurityException) {
            Log.e("LocationAlarmService", "Missing location permissions", e)
        }
    }

    private fun checkAlarmCondition(currentLoc: Location) {
        val targetPos = AppRepository.targetLocation.value ?: return
        if (!AppRepository.isAlarmActive.value) return
        if (isAlarmTriggered) return

        val settings = AppRepository.currentSettings.value
        val targetLoc = Location("").apply {
            latitude = targetPos.latitude
            longitude = targetPos.longitude
        }
        val distanceInMeters = currentLoc.distanceTo(targetLoc)

        // Dynamic radius using user's configured warning buffer minutes
        val customRadius = AppRepository.customRadius.value
        val computedRadius = if (customRadius != null) {
            customRadius
        } else {
            val speed = if (currentLoc.hasSpeed()) currentLoc.speed else 0f
            CommuteFormatters.computeDynamicRadius(
                speedMps = speed,
                bufferMinutes = settings.autoBufferMinutes
            )
        }
        AppRepository.dynamicRadius.value = computedRadius

        val state = AppRepository.alarmState.value
        if (state is AlarmState.Snoozed) {
            val snoozeExpired = System.currentTimeMillis() >= state.resumeAtMillis
            val closerThreshold = state.reducedRadiusMeters ?: (computedRadius * 0.5f)
            if (snoozeExpired || distanceInMeters <= closerThreshold) {
                triggerAlarm()
            }
            return
        }

        if (distanceInMeters <= computedRadius) {
            triggerAlarm()
        }
    }

    private fun triggerAlarm() {
        isAlarmTriggered = true
        val settings = AppRepository.currentSettings.value

        AppRepository.triggerRinging(isTestPreview = false)
        AlarmController.startAlarm(this, settings)

        val stopLabel = AppRepository.targetName.value.ifBlank { "your destination" }
        val fullScreenPendingIntent = buildFullScreenAlarmPendingIntent()

        val alertNotification = NotificationCompat.Builder(this, alertChannelId)
            .setContentTitle("Wake Up — Approaching $stopLabel")
            .setContentText("You have entered your NapStop wake-up zone.")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setContentIntent(fullScreenPendingIntent)
            .addAction(
                0,
                "Snooze",
                buildActionPendingIntent(AlarmStopReceiver.ACTION_SNOOZE_ALARM, 2)
            )
            .addAction(
                0,
                "Dismiss",
                buildActionPendingIntent(AlarmStopReceiver.ACTION_STOP_ALARM, 1)
            )
            .build()

        notificationManager.notify(AlarmStopReceiver.ALERT_NOTIFICATION_ID, alertNotification)
    }

    private fun updateNotificationWithDistance(location: Location) {
        val targetPos = AppRepository.targetLocation.value ?: return
        if (!AppRepository.isAlarmActive.value) return

        val settings = AppRepository.currentSettings.value
        val targetLoc = Location("").apply {
            latitude = targetPos.latitude
            longitude = targetPos.longitude
        }
        val distance = location.distanceTo(targetLoc)
        val radius = AppRepository.customRadius.value ?: AppRepository.dynamicRadius.value
        val speed = if (location.hasSpeed()) location.speed else null
        val etaMinutes = CommuteFormatters.estimateMinutesToTrigger(distance, radius, speed)

        val distanceText = CommuteFormatters.formatDistance(distance, settings.useImperialUnits)
        val radiusText = CommuteFormatters.formatRadius(radius, settings.useImperialUnits)
        val etaText = CommuteFormatters.formatEta(etaMinutes, speed != null && speed >= 1.2f)
        val stopLabel = AppRepository.targetName.value.ifBlank { "Your Stop" }

        val statusSuffix = if (AppRepository.alarmState.value is AlarmState.Snoozed) {
            "Snoozed"
        } else {
            "Trigger at $radiusText"
        }

        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("$stopLabel · $distanceText away ($etaText)")
            .setContentText("NapStop · $statusSuffix")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(buildMainPendingIntent())
            .addAction(
                0,
                "Stop Nap",
                buildActionPendingIntent(AlarmStopReceiver.ACTION_STOP_ALARM, 1)
            )
            .setOngoing(true)
            .build()

        notificationManager.notify(notificationId, notification)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                channelId,
                "NapStop Active Tracking",
                NotificationManager.IMPORTANCE_LOW
            )
            val alertChannel = NotificationChannel(
                alertChannelId,
                "NapStop Wake-Up Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Full-screen wake-up alarms when approaching your stop"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setBypassDnd(true)
                setSound(null, null)
                enableVibration(false)
            }
            notificationManager.createNotificationChannel(serviceChannel)
            notificationManager.createNotificationChannel(alertChannel)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (e: Exception) {
            Log.e("LocationAlarmService", "Failed to release WakeLock", e)
        }
        serviceScope.cancel()
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
