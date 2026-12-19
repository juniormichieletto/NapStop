package com.napstop

import com.napstop.util.JourneyTrailRecorder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.osmdroid.util.GeoPoint

class JourneyTrailRecorderTest {

    @After
    fun tearDown() {
        AppRepository.disarmAll()
    }

    @Test
    fun appendPointIfValid_filtersPoorAccuracyAndSmallJitter() {
        val origin = GeoPoint(51.5000, -0.1000)

        // Poor accuracy (> 50m) is rejected even on empty list
        val rejectedInitial = JourneyTrailRecorder.appendPointIfValid(
            existing = emptyList(),
            candidate = origin,
            accuracyMeters = 80f
        )
        assertTrue(rejectedInitial.isEmpty())

        // Valid origin accepted
        var trail = JourneyTrailRecorder.appendPointIfValid(emptyList(), origin, accuracyMeters = 12f)
        assertEquals(1, trail.size)

        // Tiny jitter (~11m) ignored
        val jitter = GeoPoint(51.5001, -0.1000)
        trail = JourneyTrailRecorder.appendPointIfValid(trail, jitter, accuracyMeters = 10f)
        assertEquals(1, trail.size)

        // Significant movement (~111m) recorded
        val nextStop = GeoPoint(51.5010, -0.1000)
        trail = JourneyTrailRecorder.appendPointIfValid(trail, nextStop, accuracyMeters = 15f)
        assertEquals(2, trail.size)
        assertEquals(nextStop, trail.last())
    }

    @Test
    fun appendPointIfValid_capsAtMaxPointsWhilePreservingEnds() {
        var trail = emptyList<GeoPoint>()
        val totalSteps = 450
        for (i in 0 until totalSteps) {
            // ~55m north per step
            val pt = GeoPoint(51.5000 + i * 0.0005, -0.1000)
            trail = JourneyTrailRecorder.appendPointIfValid(trail, pt, accuracyMeters = 10f)
        }

        assertEquals(JourneyTrailRecorder.MAX_STORED_POINTS, trail.size)
        assertEquals(51.5000, trail.first().latitude, 0.00001)
        assertEquals(51.5000 + (totalSteps - 1) * 0.0005, trail.last().latitude, 0.00001)
    }

    @Test
    fun selectVisibleBreadcrumbDots_spacesCheckpointsAndCapsAtMax() {
        val points = (0..50).map { i ->
            // ~111m per step -> 5.5 km total
            GeoPoint(51.5000 + i * 0.001, -0.1000)
        }

        val dots = JourneyTrailRecorder.selectVisibleBreadcrumbDots(points)
        assertTrue(dots.isNotEmpty())
        assertTrue(dots.size <= JourneyTrailRecorder.MAX_VISIBLE_DOTS)
        // Origin and final live point should never appear in intermediate dots
        assertTrue(dots.none { it == points.first() })
        assertTrue(dots.none { it == points.last() })
    }

    @Test
    fun appRepository_trailLifecycleFollowsAlarmArmAndDisarm() {
        val start = GeoPoint(51.5000, -0.1000)
        val moved = GeoPoint(51.5015, -0.1000)

        // Ignored while idle
        AppRepository.recordTrailGeoPoint(start, accuracyMeters = 10f)
        assertTrue(AppRepository.journeyTrail.value.isEmpty())

        // Seeded when arming
        AppRepository.armAlarm(startDistanceMeters = 2000f, originPoint = start)
        assertEquals(1, AppRepository.journeyTrail.value.size)

        // Appends when moving while armed
        AppRepository.recordTrailGeoPoint(moved, accuracyMeters = 10f)
        assertEquals(2, AppRepository.journeyTrail.value.size)

        // Cleared on disarm
        AppRepository.disarmAll()
        assertTrue(AppRepository.journeyTrail.value.isEmpty())
    }
}
