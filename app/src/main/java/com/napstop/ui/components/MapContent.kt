package com.napstop.ui.components

import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RectF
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
import com.napstop.util.JourneyTrailRecorder
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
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
 * Lightweight single-pass Osmdroid Canvas overlay that renders:
 * - The Start origin marker + subtle pill label where the active nap began.
 * - Spaced passed breadcrumb checkpoint dots along the traveled route.
 * Uses pre-allocated Paint/Point objects to avoid per-frame allocations while panning/zooming.
 */
private class BreadcrumbDotsOverlay(private val density: Float) : Overlay() {
    var originPoint: GeoPoint? = null
    var checkpointDots: List<GeoPoint> = emptyList()
    var darkStyle: Boolean = true

    private val screenPoint = Point()
    private val pillRect = RectF()

    private val dotOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dotInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = AndroidColor.rgb(56, 189, 248) // Transit Sky #38BDF8
    }
    private val originHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = AndroidColor.argb(72, 56, 189, 248)
    }
    private val originCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = AndroidColor.WHITE
    }
    private val originStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = AndroidColor.rgb(56, 189, 248)
    }
    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10.5f * density
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val projection = mapView.projection ?: return

        dotOuterPaint.color = if (darkStyle) {
            AndroidColor.rgb(11, 17, 26)
        } else {
            AndroidColor.WHITE
        }
        labelBgPaint.color = if (darkStyle) {
            AndroidColor.argb(215, 15, 23, 35)
        } else {
            AndroidColor.argb(230, 255, 255, 255)
        }
        labelTextPaint.color = if (darkStyle) {
            AndroidColor.rgb(226, 232, 240)
        } else {
            AndroidColor.rgb(15, 23, 42)
        }

        val outerDotRadius = 5.5f * density
        val innerDotRadius = 3.5f * density

        // 1. Draw spaced passed breadcrumb dots
        for (dot in checkpointDots) {
            projection.toPixels(dot, screenPoint)
            canvas.drawCircle(screenPoint.x.toFloat(), screenPoint.y.toFloat(), outerDotRadius, dotOuterPaint)
            canvas.drawCircle(screenPoint.x.toFloat(), screenPoint.y.toFloat(), innerDotRadius, dotInnerPaint)
        }

        // 2. Draw Origin "Start" dot & subtle label
        val origin = originPoint ?: return
        projection.toPixels(origin, screenPoint)
        val ox = screenPoint.x.toFloat()
        val oy = screenPoint.y.toFloat()

        canvas.drawCircle(ox, oy, 11f * density, originHaloPaint)
        canvas.drawCircle(ox, oy, 6f * density, originCorePaint)
        canvas.drawCircle(ox, oy, 6f * density, originStrokePaint)

        val label = "Start"
        val textWidth = labelTextPaint.measureText(label)
        val padH = 6f * density
        val padV = 3f * density
        val pillTop = oy + 10f * density
        val pillBottom = pillTop + labelTextPaint.textSize + padV * 2f
        pillRect.set(
            ox - textWidth / 2f - padH,
            pillTop,
            ox + textWidth / 2f + padH,
            pillBottom
        )
        canvas.drawRoundRect(pillRect, 8f * density, 8f * density, labelBgPaint)
        canvas.drawText(label, ox, pillBottom - padV - 1.5f * density, labelTextPaint)
    }
}

/**
 * Premium flicker-free Osmdroid Map component:
 * - Midnight night-map tile styling when darkMapEnabled is true.
 * - Persistent reusable overlays (target pin, live location dot, geofence circle, dashed sightline).
 * - Live Journey Breadcrumb Trail (glowing solid cyan traveled path + Start marker + spaced passed dots).
 * - Adaptive geofence & sightline color (Transit Sky during setup -> Warm Amber when armed).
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
    journeyTrail: List<GeoPoint> = emptyList(),
    showJourneyTrail: Boolean = true,
    initialCenter: GeoPoint? = null,
    initialZoom: Double = 14.5,
    forceCenterTrigger: Long = 0L,
    explicitCenterPoint: GeoPoint? = null,
    onTargetSelected: (GeoPoint) -> Unit
) {
    val context = LocalContext.current
    val latestOnTargetSelected by rememberUpdatedState(onTargetSelected)
    val density = context.resources.displayMetrics.density

    val midnightFilter = remember { createMidnightMapColorFilter() }

    val mapView = remember {
        MapView(context).apply {
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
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

    val trailGlowPolyline = remember(mapView) {
        Polyline(mapView).apply {
            outlinePaint.color = AndroidColor.argb(72, 56, 189, 248) // Soft Transit Sky glow
            outlinePaint.strokeWidth = 18f
            outlinePaint.strokeCap = Paint.Cap.ROUND
            outlinePaint.strokeJoin = Paint.Join.ROUND
            infoWindow = null
        }
    }

    val trailCorePolyline = remember(mapView) {
        Polyline(mapView).apply {
            outlinePaint.color = AndroidColor.argb(235, 56, 189, 248) // Crisp Transit Sky core
            outlinePaint.strokeWidth = 7f
            outlinePaint.strokeCap = Paint.Cap.ROUND
            outlinePaint.strokeJoin = Paint.Join.ROUND
            infoWindow = null
        }
    }

    val breadcrumbDotsOverlay = remember(mapView, density) {
        BreadcrumbDotsOverlay(density)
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
        breadcrumbDotsOverlay.darkStyle = darkMapEnabled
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
    LaunchedEffect(
        targetLocation,
        currentLocation,
        dynamicRadius,
        customRadius,
        isAlarmActive,
        journeyTrail,
        showJourneyTrail,
        darkMapEnabled
    ) {
        InfoWindow.closeAllInfoWindowsOn(mapView)

        val orderedOverlays = mutableListOf<Overlay>()
        orderedOverlays.add(eventsOverlay)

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

        // 1. Geofence Polygon (base layer)
        if (targetLocation != null) {
            geofencePolygon.points = Polygon.pointsAsCircle(targetLocation, activeRadius)
            geofencePolygon.fillPaint.color = fillColor
            geofencePolygon.outlinePaint.color = strokeColor
            orderedOverlays.add(geofencePolygon)
        }

        // 2. Dashed Sightline Polyline connecting live location ahead to destination
        val currentGeo = currentLocation?.let { GeoPoint(it.latitude, it.longitude) }
        if (targetLocation != null && currentGeo != null) {
            sightlinePolyline.setPoints(listOf(currentGeo, targetLocation))
            sightlinePolyline.outlinePaint.color = if (isAlarmActive) {
                AndroidColor.argb(205, 245, 158, 11)
            } else {
                AndroidColor.argb(175, 56, 189, 248)
            }
            orderedOverlays.add(sightlinePolyline)
        }

        // 3. Live Journey Breadcrumb Trail (passed path + Start marker + spaced checkpoint dots)
        if (isAlarmActive && showJourneyTrail && journeyTrail.isNotEmpty()) {
            val renderPoints = if (currentGeo != null) {
                journeyTrail + currentGeo
            } else {
                journeyTrail
            }
            if (renderPoints.size >= 2) {
                trailGlowPolyline.setPoints(renderPoints)
                trailCorePolyline.setPoints(renderPoints)
                orderedOverlays.add(trailGlowPolyline)
                orderedOverlays.add(trailCorePolyline)
            }

            breadcrumbDotsOverlay.darkStyle = darkMapEnabled
            breadcrumbDotsOverlay.originPoint = journeyTrail.first()
            breadcrumbDotsOverlay.checkpointDots =
                JourneyTrailRecorder.selectVisibleBreadcrumbDots(renderPoints)
            orderedOverlays.add(breadcrumbDotsOverlay)
        }

        // 4. Target Pin Marker
        if (targetLocation != null) {
            targetMarker.position = targetLocation
            orderedOverlays.add(targetMarker)
        }

        // 5. Live Current Location Marker (top layer)
        if (currentGeo != null) {
            currentMarker.position = currentGeo
            orderedOverlays.add(currentMarker)
        }

        mapView.overlays.clear()
        mapView.overlays.addAll(orderedOverlays)
        mapView.invalidate()
    }

    AndroidView(factory = { mapView }, modifier = modifier.fillMaxSize())
}
