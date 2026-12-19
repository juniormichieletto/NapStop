package com.napstop.util

import org.osmdroid.util.GeoPoint
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure filtering and sampling logic for NapStop's Live Journey Breadcrumb Trail.
 * Rejects noisy/inaccurate GPS fixes and stationary jitter while preserving a smooth,
 * memory-bounded path and evenly spaced checkpoint dots.
 */
object JourneyTrailRecorder {

    const val MIN_STEP_METERS = 35.0
    const val MAX_ACCURACY_METERS = 50f
    const val MAX_STORED_POINTS = 400
    const val DOT_SPACING_METERS = 150.0
    const val MAX_VISIBLE_DOTS = 24

    fun appendPointIfValid(
        existing: List<GeoPoint>,
        candidate: GeoPoint,
        accuracyMeters: Float? = null
    ): List<GeoPoint> {
        if (accuracyMeters != null && accuracyMeters > MAX_ACCURACY_METERS) {
            return existing
        }

        if (existing.isEmpty()) {
            return listOf(candidate)
        }

        val last = existing.last()
        val movedMeters = haversineMeters(
            last.latitude, last.longitude,
            candidate.latitude, candidate.longitude
        )
        if (movedMeters < MIN_STEP_METERS) {
            return existing
        }

        val updated = existing + candidate
        return if (updated.size <= MAX_STORED_POINTS) {
            updated
        } else {
            downsamplePreservingEnds(updated, MAX_STORED_POINTS)
        }
    }

    /**
     * Selects evenly spaced intermediate checkpoint dots along the traveled trail.
     * Excludes the origin (index 0, rendered as Start marker) and the latest position.
     */
    fun selectVisibleBreadcrumbDots(trail: List<GeoPoint>): List<GeoPoint> {
        if (trail.size < 3) return emptyList()

        val selected = mutableListOf<GeoPoint>()
        var anchor = trail.first()

        // Walk intermediate points [1 .. lastIndex - 1]
        for (i in 1 until trail.lastIndex) {
            val pt = trail[i]
            val distFromAnchor = haversineMeters(
                anchor.latitude, anchor.longitude,
                pt.latitude, pt.longitude
            )
            if (distFromAnchor >= DOT_SPACING_METERS) {
                selected.add(pt)
                anchor = pt
            }
        }

        return if (selected.size <= MAX_VISIBLE_DOTS) {
            selected
        } else {
            // Evenly thin while preserving distribution
            val step = selected.size.toDouble() / MAX_VISIBLE_DOTS.toDouble()
            List(MAX_VISIBLE_DOTS) { idx ->
                selected[(idx * step).toInt().coerceIn(0, selected.lastIndex)]
            }
        }
    }

    private fun downsamplePreservingEnds(points: List<GeoPoint>, maxCount: Int): List<GeoPoint> {
        if (points.size <= maxCount || maxCount < 2) return points
        val result = ArrayList<GeoPoint>(maxCount)
        result.add(points.first())
        val innerTarget = maxCount - 2
        val innerSourceCount = points.size - 2
        val step = innerSourceCount.toDouble() / innerTarget.toDouble()
        for (i in 0 until innerTarget) {
            val sourceIdx = (1 + (i * step).toInt()).coerceIn(1, points.lastIndex - 1)
            result.add(points[sourceIdx])
        }
        result.add(points.last())
        return result
    }

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadiusMeters = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return earthRadiusMeters * c
    }
}
