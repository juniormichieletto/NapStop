package com.napstop.ui.components

import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.location.Location
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.napstop.R
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.infowindow.InfoWindow

/**
 * Midnight-navy tile filter for Osmdroid:
 * Inverts bright daytime OSM map tiles and tints them into a calm, low-glare obsidian navy palette.
 */
private fun createMidnightMapColorFilter(): ColorMatrixColorFilter {
    val invertMatrix = ColorMatrix(
        floatArrayOf(
            -0.88f, 0f, 0f, 0f, 224f,
            0f, -0.88f, 0f, 0f, 232f,
            0f, 0f, -0.82f, 0f, 248f,
            0f, 0f, 0f, 1f, 0f
        )
    )
    val saturationMatrix = ColorMatrix().apply { setSaturation(0.35f) }
    invertMatrix.postConcat(saturationMatrix)
    return ColorMatrixColorFilter(invertMatrix)
}

/**
 * Premium flicker-free Osmdroid Map component:
 * - Midnight night-map tile styling when darkMapEnabled is true.
 * - Persistent reusable overlays (target pin, live location dot, geofence circle, dashed sightline).
 * - Adaptive geofence & sightline color (Transit Sky during setup -> Warm Amber when armed).
 * - Remembers last viewport without locking user panning.
 */
@Composable
fun MapContent(
    targetLocation: GeoPoint?,
    currentLocation: Location?,
    dynamicRadius: Float,
    customRadius: Float?,
    modifier: Modifier = Modifier,
    darkMapEnabled: Boolean = true,
    isAlarmActive: Boolean = false,
    initialCenter: GeoPoint? = null,
    initialZoom: Double = 14.5,
    forceCenterTrigger: Long = 0L,
    explicitCenterPoint: GeoPoint? = null,
    onTargetSelected: (GeoPoint) -> Unit
) {
    val context = LocalContext.current
    val latestOnTargetSelected by rememberUpdatedState(onTargetSelected)

    val midnightFilter = remember { createMidnightMapColorFilter() }

    val mapView = remember {
        MapView(context).apply {
            setMultiTouchControls(true)
            isTilesScaledToDpi = true
            controller.setZoom(initialZoom)
            val fallbackPoint = initialCenter ?: GeoPoint(40.7527, -73.9772)
            controller.setCenter(fallbackPoint)
        }
    }

    // Persistent overlays to avoid full overlay rebuilds & flicker on every GPS update
    val eventsOverlay = remember(mapView) {
        MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                latestOnTargetSelected(p)
                return true
            }

            override fun longPressHelper(p: GeoPoint): Boolean = false
        })
    }

    val geofencePolygon = remember(mapView) {
        Polygon(mapView).apply {
            outlinePaint.strokeWidth = 4f
            infoWindow = null
        }
    }

    val sightlinePolyline = remember(mapView) {
        Polyline(mapView).apply {
            outlinePaint.strokeWidth = 6f
            outlinePaint.pathEffect = DashPathEffect(floatArrayOf(18f, 14f), 0f)
            infoWindow = null
        }
    }

    val targetMarker = remember(mapView) {
        Marker(mapView).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            icon = ContextCompat.getDrawable(context, R.drawable.ic_destination_pin)
            title = "Destination"
            infoWindow = null
            setOnMarkerClickListener { _, _ -> true }
        }
    }

    val currentMarker = remember(mapView) {
        Marker(mapView).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            icon = ContextCompat.getDrawable(context, R.drawable.ic_my_location_dot)
            title = "You"
            infoWindow = null
            setOnMarkerClickListener { _, _ -> true }
        }
    }

    var hasCenteredOnInitialFix by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Apply or remove Midnight Transit dark tile filter dynamically
    LaunchedEffect(darkMapEnabled) {
        mapView.overlayManager.tilesOverlay.setColorFilter(
            if (darkMapEnabled) midnightFilter else null
        )
        mapView.invalidate()
    }

    // Snap once to persisted viewport if provided before GPS fix arrives
    LaunchedEffect(initialCenter) {
        if (initialCenter != null && !hasCenteredOnInitialFix && targetLocation == null && currentLocation == null) {
            mapView.controller.setCenter(initialCenter)
            mapView.controller.setZoom(initialZoom)
        }
    }

    // Center once on first live GPS fix when no destination is selected
    LaunchedEffect(currentLocation) {
        if (currentLocation != null && targetLocation == null && !hasCenteredOnInitialFix) {
            hasCenteredOnInitialFix = true
            mapView.controller.animateTo(GeoPoint(currentLocation.latitude, currentLocation.longitude))
        }
    }

    LaunchedEffect(targetLocation) {
        if (targetLocation != null) {
            mapView.controller.animateTo(targetLocation)
        }
    }

    LaunchedEffect(forceCenterTrigger) {
        if (forceCenterTrigger > 0L && explicitCenterPoint != null) {
            mapView.controller.animateTo(explicitCenterPoint)
        }
    }

    // In-place overlay geometry & color updates (zero flicker)
    LaunchedEffect(targetLocation, currentLocation, dynamicRadius, customRadius, isAlarmActive) {
        InfoWindow.closeAllInfoWindowsOn(mapView)

        if (!mapView.overlays.contains(eventsOverlay)) {
            mapView.overlays.add(0, eventsOverlay)
        }

        val activeRadius = (customRadius ?: dynamicRadius).toDouble()
        val fillColor = if (isAlarmActive) {
            AndroidColor.argb(46, 245, 158, 11)   // Warm Commute Amber (~18%)
        } else {
            AndroidColor.argb(42, 56, 189, 248)   // Luminous Transit Sky (~16%)
        }
        val strokeColor = if (isAlarmActive) {
            AndroidColor.argb(225, 245, 158, 11)
        } else {
            AndroidColor.argb(215, 56, 189, 248)
        }

        // 1. Geofence Polygon & Target Pin
        if (targetLocation != null) {
            geofencePolygon.points = Polygon.pointsAsCircle(targetLocation, activeRadius)
            geofencePolygon.fillPaint.color = fillColor
            geofencePolygon.outlinePaint.color = strokeColor
            if (!mapView.overlays.contains(geofencePolygon)) {
                mapView.overlays.add(geofencePolygon)
            }

            targetMarker.position = targetLocation
            if (!mapView.overlays.contains(targetMarker)) {
                mapView.overlays.add(targetMarker)
            }
        } else {
            mapView.overlays.remove(geofencePolygon)
            mapView.overlays.remove(targetMarker)
        }

        // 2. Dashed Sightline Polyline connecting live location and destination
        if (targetLocation != null && currentLocation != null) {
            val currentGeo = GeoPoint(currentLocation.latitude, currentLocation.longitude)
            sightlinePolyline.setPoints(listOf(currentGeo, targetLocation))
            sightlinePolyline.outlinePaint.color = if (isAlarmActive) {
                AndroidColor.argb(200, 245, 158, 11)
            } else {
                AndroidColor.argb(175, 56, 189, 248)
            }
            if (!mapView.overlays.contains(sightlinePolyline)) {
                mapView.overlays.add(sightlinePolyline)
            }
        } else {
            mapView.overlays.remove(sightlinePolyline)
        }

        // 3. Live Current Location Marker (top layer)
        if (currentLocation != null) {
            currentMarker.position = GeoPoint(currentLocation.latitude, currentLocation.longitude)
            if (!mapView.overlays.contains(currentMarker)) {
                mapView.overlays.add(currentMarker)
            }
        } else {
            mapView.overlays.remove(currentMarker)
        }

        mapView.invalidate()
    }

    AndroidView(factory = { mapView }, modifier = modifier.fillMaxSize())
}
