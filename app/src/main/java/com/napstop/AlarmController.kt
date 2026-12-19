package com.napstop

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class AudioRoutingMode {
    HEADPHONES_PRIVATE,
    SPEAKER_ALARM,
    SILENT_VIBRATION_ONLY,
    HEADPHONE_SAFETY_VIBRATION_ONLY
}

object AlarmController {
    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var fadeJob: Job? = null

    fun areHeadphonesConnected(context: Context): Boolean {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            for (device in devices) {
                val type = device.type
                if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        type == AudioDeviceInfo.TYPE_BLE_HEADSET)
                ) {
                    return true
                }
            }
        } else {
            @Suppress("DEPRECATION")
            if (audioManager.isWiredHeadsetOn || audioManager.isBluetoothA2dpOn) {
                return true
            }
        }
        return false
    }

    fun determineAudioRouting(
        headphoneConnected: Boolean,
        settings: UserSettings
    ): AudioRoutingMode {
        return when {
            settings.alertTone == AlertTone.SILENT_VIBRATE -> AudioRoutingMode.SILENT_VIBRATION_ONLY
            headphoneConnected -> AudioRoutingMode.HEADPHONES_PRIVATE
            settings.headphoneOnlySafety -> AudioRoutingMode.HEADPHONE_SAFETY_VIBRATION_ONLY
            else -> AudioRoutingMode.SPEAKER_ALARM
        }
    }

    fun startAlarm(
        context: Context,
        settings: UserSettings = AppRepository.currentSettings.value
    ) {
        if (mediaPlayer?.isPlaying == true) return

        val headphoneConnected = areHeadphonesConnected(context)
        val routingMode = determineAudioRouting(headphoneConnected, settings)

        if (routingMode == AudioRoutingMode.HEADPHONES_PRIVATE ||
            routingMode == AudioRoutingMode.SPEAKER_ALARM
        ) {
            startAudioPlayback(context, routingMode, settings)
        }

        // Start vibration (escalate to STRONG if audio is suppressed for silent/headphone-lock safety)
        val effectivePattern = when {
            routingMode == AudioRoutingMode.SILENT_VIBRATION_ONLY ||
                routingMode == AudioRoutingMode.HEADPHONE_SAFETY_VIBRATION_ONLY -> {
                if (settings.vibrationPattern == VibrationPattern.OFF) {
                    VibrationPattern.STRONG
                } else {
                    settings.vibrationPattern
                }
            }
            else -> settings.vibrationPattern
        }
        startVibration(context, effectivePattern, repeat = true)
    }

    private fun startAudioPlayback(
        context: Context,
        routingMode: AudioRoutingMode,
        settings: UserSettings
    ) {
        try {
            val ringtoneUri = when (settings.alertTone) {
                AlertTone.GENTLE_CHIME ->
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                AlertTone.TRANSIT_PULSE ->
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                AlertTone.CLASSIC_ALARM ->
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                AlertTone.SILENT_VIBRATE -> return
            } ?: return

            val audioAttributes = if (routingMode == AudioRoutingMode.HEADPHONES_PRIVATE) {
                // Route strictly through media stream when headphones are connected to avoid speaker leakage
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            } else {
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            }

            val player = MediaPlayer().apply {
                setDataSource(context, ringtoneUri)
                setAudioAttributes(audioAttributes)
                isLooping = true
                prepare()
                if (settings.gentleFadeIn) {
                    setVolume(0.15f, 0.15f)
                } else {
                    setVolume(1.0f, 1.0f)
                }
                start()
            }
            mediaPlayer = player

            if (settings.gentleFadeIn) {
                fadeJob?.cancel()
                fadeJob = controllerScope.launch {
                    val steps = 16
                    val stepDelayMs = 500L // 8 seconds smooth ramp-up
                    for (step in 1..steps) {
                        delay(stepDelayMs)
                        if (!isActive) break
                        val fraction = 0.15f + (0.85f * (step.toFloat() / steps.toFloat()))
                        try {
                            mediaPlayer?.let { mp ->
                                if (mp.isPlaying) {
                                    mp.setVolume(fraction, fraction)
                                }
                            }
                        } catch (_: IllegalStateException) {
                            break
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun previewVibration(context: Context, pattern: VibrationPattern) {
        if (pattern == VibrationPattern.OFF) return
        startVibration(context, pattern, repeat = false)
    }

    private fun startVibration(context: Context, pattern: VibrationPattern, repeat: Boolean) {
        if (pattern == VibrationPattern.OFF || pattern.timings.isEmpty()) return
        try {
            vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager =
                    context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vibratorManager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }

            val repeatIndex = if (repeat) 0 else -1
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern.timings, repeatIndex))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern.timings, repeatIndex)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun stopAlarm() {
        fadeJob?.cancel()
        fadeJob = null

        mediaPlayer?.let {
            try {
                if (it.isPlaying) {
                    it.stop()
                }
            } catch (_: IllegalStateException) {
            }
            it.release()
        }
        mediaPlayer = null

        try {
            vibrator?.cancel()
        } catch (_: Exception) {
        }
        vibrator = null
    }
}
