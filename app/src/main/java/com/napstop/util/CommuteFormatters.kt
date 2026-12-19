package com.napstop.util

import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure formatting and journey telemetry helpers for NapStop.
 */
object CommuteFormatters {

    private const val METERS_PER_MILE = 1609.344
    private const val FEET_PER_METER = 3.28084
    private const val MPS_TO_KMH = 3.6f
    private const val MPS_TO_MPH = 2.23694f

    fun formatDistance(distanceMeters: Float?, useImperial: Boolean): String {
        if (distanceMeters == null || distanceMeters < 0f) return "--"
        return if (useImperial) {
            val miles = distanceMeters / METERS_PER_MILE
            if (miles >= 0.2) {
                String.format(Locale.US, "%.1f mi", miles)
            } else {
                val feet = (distanceMeters * FEET_PER_METER).roundToInt()
                "$feet ft"
            }
        } else {
            if (distanceMeters >= 1000f) {
                String.format(Locale.US, "%.1f km", distanceMeters / 1000f)
            } else {
                "${distanceMeters.roundToInt()} m"
            }
        }
    }

    fun formatRadius(radiusMeters: Float, useImperial: Boolean): String {
        return formatDistance(radiusMeters, useImperial)
    }

    fun formatSpeed(speedMps: Float?, useImperial: Boolean): String {
        if (speedMps == null || speedMps < 0f) return "--"
        return if (useImperial) {
            String.format(Locale.US, "%.0f mph", speedMps * MPS_TO_MPH)
        } else {
            String.format(Locale.US, "%.0f km/h", speedMps * MPS_TO_KMH)
        }
    }

    /**
     * Estimates minutes remaining until reaching the wake-up boundary.
     * Uses observed speed when moving (> 1.0 m/s), otherwise falls back to a calm urban transit pace (~9 m/s / 32 km/h)
     * marked as approximate, or returns null if distance is unavailable.
     */
    fun estimateMinutesToTrigger(
        distanceMeters: Float?,
        triggerRadiusMeters: Float,
        speedMps: Float?
    ): Int? {
        if (distanceMeters == null || distanceMeters < 0f) return null
        val distanceToTrigger = max(0f, distanceMeters - triggerRadiusMeters)
        if (distanceToTrigger <= 10f) return 0

        val effectiveSpeed = when {
            speedMps != null && speedMps >= 1.2f -> speedMps
            else -> 8.9f // ~32 km/h urban rail/bus estimate when momentarily stopped at a station
        }
        val seconds = distanceToTrigger / effectiveSpeed
        return max(1, ceil(seconds / 60.0).toInt())
    }

    fun formatEta(minutes: Int?, hasLiveSpeed: Boolean): String {
        if (minutes == null) return "--"
        if (minutes <= 0) return "Now"
        val prefix = if (hasLiveSpeed) "" else "~"
        return if (minutes >= 60) {
            val hrs = minutes / 60
            val mins = minutes % 60
            if (mins == 0) "$prefix${hrs}h" else "$prefix${hrs}h ${mins}m"
        } else {
            "$prefix$minutes min"
        }
    }

    /**
     * Computes progress (0f..1f) from initial armed distance toward the trigger boundary.
     */
    fun computeApproachProgress(
        initialDistanceMeters: Float?,
        currentDistanceMeters: Float?,
        triggerRadiusMeters: Float
    ): Float {
        if (initialDistanceMeters == null || currentDistanceMeters == null) return 0f
        val totalSpan = initialDistanceMeters - triggerRadiusMeters
        if (totalSpan <= 1f) {
            return if (currentDistanceMeters <= triggerRadiusMeters) 1f else 0f
        }
        val covered = initialDistanceMeters - currentDistanceMeters
        return (covered / totalSpan).coerceIn(0f, 1f)
    }

    /**
     * Computes speed-adaptive dynamic trigger radius given auto-buffer minutes.
     */
    fun computeDynamicRadius(speedMps: Float, bufferMinutes: Int, minRadiusMeters: Float = 500f): Float {
        val safeSpeed = max(0f, speedMps)
        val bufferSeconds = bufferMinutes.coerceIn(1, 10) * 60f
        return max(minRadiusMeters, safeSpeed * bufferSeconds)
    }
}
