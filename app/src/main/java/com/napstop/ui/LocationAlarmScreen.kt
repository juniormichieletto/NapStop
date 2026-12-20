package com.napstop.ui

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.location.Location
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.napstop.AlarmController
import com.napstop.AlarmState
import com.napstop.AlarmStopReceiver
import com.napstop.AppRepository
import com.napstop.LocationAlarmService
import com.napstop.LocationSearchHelper
import com.napstop.MainViewModel
import com.napstop.SearchResult
import com.napstop.StopCategory
import com.napstop.ui.components.ActiveNapPanel
import com.napstop.ui.components.AlarmList
import com.napstop.ui.components.CurrentLocationButton
import com.napstop.ui.components.MapContent
import com.napstop.ui.components.OledSleepOverlay
import com.napstop.ui.components.ReliabilityChecklistSheet
import com.napstop.ui.components.ReliabilityStatusPill
import com.napstop.ui.components.SaveAlarmDialog
import com.napstop.ui.components.SearchLocationBar
import com.napstop.ui.components.SettingsSheet
import com.napstop.ui.components.SetupAlarmPanel
import com.napstop.ui.components.WakeUpAlertOverlay
import com.napstop.ui.model.LocationAlarmUiModel
import com.napstop.ui.model.toUiModel
import com.napstop.ui.theme.TelemetryTypography
import com.napstop.util.CommuteFormatters
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint

/**
 * Primary NapStop commuter screen:
 * - Full-bleed Midnight Transit dark/light map with zero-flicker overlays.
 * - Floating search bar with integrated Settings button & compact reliability status pill.
 * - Animated Bottom Sheet switching cleanly between Setup Mode and Active Nap Mode.
 * - Full-screen overlays for OLED Sleep Dimmer and Wake-Up Alert (Slide-to-Dismiss + Snooze).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationAlarmScreen(
    modifier: Modifier = Modifier,
    hasBackgroundLocation: Boolean = true,
    mainViewModel: MainViewModel = viewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    // AppRepository live state
    val targetLoc by AppRepository.targetLocation.collectAsStateWithLifecycle()
    val targetName by AppRepository.targetName.collectAsStateWithLifecycle()
    val targetSubtitle by AppRepository.targetSubtitle.collectAsStateWithLifecycle()
    val isAlarmActive by AppRepository.isAlarmActive.collectAsStateWithLifecycle()
    val alarmState by AppRepository.alarmState.collectAsStateWithLifecycle()
    val currentLocation by AppRepository.currentLocation.collectAsStateWithLifecycle()
    val journeyTrail by AppRepository.journeyTrail.collectAsStateWithLifecycle()
    val dynamicRadius by AppRepository.dynamicRadius.collectAsStateWithLifecycle()
    val customRadius by AppRepository.customRadius.collectAsStateWithLifecycle()
    val isOledSleepMode by AppRepository.isOledSleepMode.collectAsStateWithLifecycle()

    // Persisted ViewModel state
    val savedAlarmsEntities by mainViewModel.savedAlarms.collectAsStateWithLifecycle()
    val recentSearchEntities by mainViewModel.recentSearches.collectAsStateWithLifecycle()
    val userSettings by mainViewModel.userSettings.collectAsStateWithLifecycle()

    // Battery optimization, full-screen wake alert, & headphone live status
    val powerManager = remember { context.getSystemService(Context.POWER_SERVICE) as PowerManager }
    val notificationManager = remember {
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }
    var isIgnoringBatteryOptimizations by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                powerManager.isIgnoringBatteryOptimizations(context.packageName)
            } else {
                true
            }
        )
    }

    var canUseFullScreenIntent by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                notificationManager.canUseFullScreenIntent()
            } else {
                true
            }
        )
    }

    var headphonesConnected by remember {
        mutableStateOf(AlarmController.areHeadphonesConnected(context))
    }

    // Refresh battery optimization, full-screen alert access, & headphone state on ON_RESUME
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isIgnoringBatteryOptimizations = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    powerManager.isIgnoringBatteryOptimizations(context.packageName)
                } else {
                    true
                }
                canUseFullScreenIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    notificationManager.canUseFullScreenIntent()
                } else {
                    true
                }
                headphonesConnected = AlarmController.areHeadphonesConnected(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Live AudioDeviceCallback listener for instant headphone plug/unplug updates
    DisposableEffect(context) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val callback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && audioManager != null) {
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    headphonesConnected = AlarmController.areHeadphonesConnected(context)
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    headphonesConnected = AlarmController.areHeadphonesConnected(context)
                }
            }.also { audioManager.registerAudioDeviceCallback(it, Handler(Looper.getMainLooper())) }
        } else {
            null
        }
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && callback != null) {
                audioManager?.unregisterAudioDeviceCallback(callback)
            }
        }
    }

    // Foreground GPS location stream
    val fusedLocationClient = remember { LocationServices.getFusedLocationProviderClient(context) }
    DisposableEffect(fusedLocationClient) {
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000)
            .setMinUpdateIntervalMillis(2000)
            .build()

        val locationCallback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                locationResult.lastLocation?.let { location ->
                    AppRepository.currentLocation.value = location
                    AppRepository.recordTrailPoint(location)
                }
            }
        }

        try {
            fusedLocationClient.lastLocation.addOnSuccessListener { location ->
                if (location != null) {
                    AppRepository.currentLocation.value = location
                }
            }
            fusedLocationClient.requestLocationUpdates(
                locationRequest,
                locationCallback,
                Looper.getMainLooper()
            )
        } catch (e: SecurityException) {
            Log.e("LocationAlarmScreen", "Missing location permissions for foreground updates", e)
        }

        onDispose { fusedLocationClient.removeLocationUpdates(locationCallback) }
    }

    // Persist last-known viewport once GPS fix arrives
    LaunchedEffect(currentLocation) {
        currentLocation?.let { loc ->
            mainViewModel.saveLastViewport(loc.latitude, loc.longitude)
        }
    }

    // Map camera centering triggers
    var explicitCenterPoint by remember { mutableStateOf<GeoPoint?>(null) }
    var forceCenterTrigger by remember { mutableLongStateOf(0L) }

    // Search UI state
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var displayResults by remember { mutableStateOf(false) }
    var activeSearchJob by remember { mutableStateOf<Job?>(null) }
    var activeSearchJob by remember { mutableStateOf<Job?>(null) }

    // Modal & dialog state
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showReliabilitySheet by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var editingAlarm by remember { mutableStateOf<LocationAlarmUiModel?>(null) }
    var customAlarmLabel by remember { mutableStateOf("") }
    var saveDialogRadius by remember { mutableFloatStateOf(500f) }
    var saveDialogCategory by remember { mutableStateOf(StopCategory.PIN) }

    val savedAlarmUiModels = remember(savedAlarmsEntities, targetLoc, isAlarmActive, userSettings.useImperialUnits) {
        savedAlarmsEntities.map {
            it.toUiModel(
                currentTarget = targetLoc,
                isAlarmActive = isAlarmActive,
                useImperialUnits = userSettings.useImperialUnits
            )
        }
    }

    val recentSearchTitles = remember(recentSearchEntities) {
        recentSearchEntities.map { it.title }
    }

    val initialViewportCenter = remember(userSettings.lastMapLat, userSettings.lastMapLon) {
        val lat = userSettings.lastMapLat
        val lon = userSettings.lastMapLon
        if (lat != null && lon != null) GeoPoint(lat, lon) else null
    }

    // Live Telemetry Calculations
    val activeRadiusMeters = customRadius ?: dynamicRadius

    val currentDistanceMeters = remember(currentLocation, targetLoc) {
        val cur = currentLocation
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

    val liveSpeedMps = remember(currentLocation) {
        currentLocation?.takeIf { it.hasSpeed() }?.speed
    }

    val distanceText = remember(currentDistanceMeters, userSettings.useImperialUnits) {
        CommuteFormatters.formatDistance(currentDistanceMeters, userSettings.useImperialUnits)
    }

    val radiusText = remember(activeRadiusMeters, userSettings.useImperialUnits) {
        CommuteFormatters.formatRadius(activeRadiusMeters, userSettings.useImperialUnits)
    }

    val etaMinutes = remember(currentDistanceMeters, activeRadiusMeters, liveSpeedMps) {
        CommuteFormatters.estimateMinutesToTrigger(
            distanceMeters = currentDistanceMeters,
            triggerRadiusMeters = activeRadiusMeters,
            speedMps = liveSpeedMps
        )
    }

    val etaText = remember(etaMinutes, liveSpeedMps) {
        CommuteFormatters.formatEta(etaMinutes, hasLiveSpeed = liveSpeedMps != null && liveSpeedMps >= 1.2f)
    }

    val approachProgress = remember(alarmState, currentDistanceMeters, activeRadiusMeters) {
        val startDist = (alarmState as? AlarmState.Armed)?.startDistanceMeters
        CommuteFormatters.computeApproachProgress(startDist, currentDistanceMeters, activeRadiusMeters)
    }

    val audioRoutingMode = remember(headphonesConnected, userSettings) {
        AlarmController.determineAudioRouting(headphonesConnected, userSettings)
    }

    val pendingReliabilityChecks = remember(
        hasBackgroundLocation,
        isIgnoringBatteryOptimizations,
        canUseFullScreenIntent
    ) {
        var count = 0
        if (!hasBackgroundLocation && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) count++
        if (!isIgnoringBatteryOptimizations && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) count++
        if (!canUseFullScreenIntent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) count++
        count
    }

    fun performSearch(
        overrideQuery: String? = null,
        moveCameraToTopResult: Boolean = true,
        debounceMs: Long = 0L
    ) {
        val q = (overrideQuery ?: searchQuery).trim()
        activeSearchJob?.cancel()
        if (q.isBlank()) {
            searchResults = emptyList()
            isSearching = false
            return
        }

        val currentGeo = currentLocation?.let { GeoPoint(it.latitude, it.longitude) }
        val instantLocal = LocationSearchHelper.buildLocalMatches(
            query = q,
            savedAlarms = savedAlarmsEntities,
            recentSearches = recentSearchEntities,
            currentLocation = currentGeo
        )
        if (instantLocal.isNotEmpty()) {
            searchResults = instantLocal
        }
        displayResults = true
        if (moveCameraToTopResult) {
            focusManager.clearFocus()
        }

        activeSearchJob = coroutineScope.launch {
            if (debounceMs > 0L) {
                delay(debounceMs)
            }
            isSearching = true
            val results = LocationSearchHelper.searchLocation(
                context = context,
                query = q,
                currentLocation = currentGeo,
                savedAlarms = savedAlarmsEntities,
                recentSearches = recentSearchEntities
            )
            searchResults = results
            isSearching = false
            if (moveCameraToTopResult && results.isNotEmpty()) {
                val first = results.first()
                explicitCenterPoint = first.geoPoint
                forceCenterTrigger = System.currentTimeMillis()
            }
        }
    }

    fun startNapAlarm() {
        val armedTarget = targetLoc
        val armedName = targetName.trim()
        if (armedTarget != null &&
            armedName.isNotBlank() &&
            !armedName.equals("Pinned Stop", ignoreCase = true)
        ) {
            mainViewModel.recordRecentSearch(
                title = armedName,
                subtitle = targetSubtitle,
                latitude = armedTarget.latitude,
                longitude = armedTarget.longitude
            )
        }
        AppRepository.armAlarm(startDistanceMeters = currentDistanceMeters)
        val serviceIntent = Intent(context, LocationAlarmService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(serviceIntent)
        } else {
            context.startService(serviceIntent)
        }
    }

    fun stopAllAlarms() {
        AppRepository.disarmAll()
        AlarmController.stopAlarm()
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        notificationManager?.cancel(AlarmStopReceiver.ALERT_NOTIFICATION_ID)
        context.stopService(Intent(context, LocationAlarmService::class.java))
    }

    fun snoozeActiveAlarm() {
        AlarmController.stopAlarm()
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        notificationManager?.cancel(AlarmStopReceiver.ALERT_NOTIFICATION_ID)
        val tighterRadius = (activeRadiusMeters * 0.6f).coerceAtLeast(150f)
        AppRepository.snoozeAlarm(
            snoozeDurationMs = 90_000L,
            reducedRadiusMeters = tighterRadius
        )
    }

    // Bookmark / Edit Stop Dialog
    if (showSaveDialog) {
        SaveAlarmDialog(
            initialName = customAlarmLabel,
            initialRadius = saveDialogRadius,
            isEditing = editingAlarm != null,
            initialCategory = saveDialogCategory,
            useImperialUnits = userSettings.useImperialUnits,
            onDismiss = {
                showSaveDialog = false
                editingAlarm = null
            },
            onConfirm = { name, radius, category ->
                val currentEdit = editingAlarm
                if (currentEdit != null) {
                    mainViewModel.saveAlarm(
                        name = name,
                        latitude = currentEdit.latitude,
                        longitude = currentEdit.longitude,
                        radius = radius,
                        id = currentEdit.id,
                        category = category,
                        isPaused = currentEdit.isPaused
                    )
                } else {
                    targetLoc?.let {
                        mainViewModel.saveAlarm(
                            name = name,
                            latitude = it.latitude,
                            longitude = it.longitude,
                            radius = radius,
                            category = category
                        )
                        AppRepository.targetName.value = name
                        AppRepository.customRadius.value = radius
                    }
                }
                showSaveDialog = false
                editingAlarm = null
            }
        )
    }

    // Settings Modal Sheet
    if (showSettingsSheet) {
        SettingsSheet(
            settings = userSettings,
            onDismiss = { showSettingsSheet = false },
            onThemeModeChange = mainViewModel::setThemeMode,
            onDarkMapChange = mainViewModel::setDarkMapEnabled,
            onShowJourneyTrailChange = mainViewModel::setShowJourneyTrail,
            onImperialUnitsChange = mainViewModel::setUseImperialUnits,
            onAlertToneChange = mainViewModel::setAlertTone,
            onVibrationPatternChange = mainViewModel::setVibrationPattern,
            onGentleFadeInChange = mainViewModel::setGentleFadeIn,
            onHeadphoneOnlySafetyChange = mainViewModel::setHeadphoneOnlySafety,
            onAutoBufferChange = mainViewModel::setAutoBufferMinutes,
            onTestAlarm = {
                showSettingsSheet = false
                AppRepository.triggerRinging(isTestPreview = true)
                AlarmController.startAlarm(context, userSettings)
            }
        )
    }

    // Background Reliability Checklist Sheet
    if (showReliabilitySheet) {
        ReliabilityChecklistSheet(
            hasBackgroundLocation = hasBackgroundLocation,
            isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
            canUseFullScreenIntent = canUseFullScreenIntent,
            onOpenLocationSettings = {
                try {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                    context.startActivity(intent)
                } catch (e: Exception) {
                    Log.e("LocationAlarmScreen", "Unable to open app settings", e)
                }
            },
            onOpenBatterySettings = {
                try {
                    context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } catch (e: Exception) {
                    Log.e("LocationAlarmScreen", "Unable to open battery settings", e)
                }
            },
            onOpenFullScreenIntentSettings = {
                try {
                    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        }
                    } else {
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        }
                    }
                    context.startActivity(intent)
                } catch (e: Exception) {
                    Log.e("LocationAlarmScreen", "Unable to open full-screen alert settings", e)
                }
            },
            onDismiss = { showReliabilitySheet = false }
        )
    }

    val scaffoldState = rememberBottomSheetScaffoldState()
    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val sheetPeekHeight = when {
        isAlarmActive -> 336.dp
        targetLoc != null -> 360.dp
        else -> 216.dp
    } + navBarBottomPadding

    Box(modifier = modifier.fillMaxSize()) {
        BottomSheetScaffold(
            scaffoldState = scaffoldState,
            sheetPeekHeight = sheetPeekHeight,
            sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            sheetContainerColor = MaterialTheme.colorScheme.surface,
            sheetContentColor = MaterialTheme.colorScheme.onSurface,
            sheetDragHandle = {
                BottomSheetDefaults.DragHandle(
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                )
            },
            sheetContent = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 28.dp)
                            .navigationBarsPadding(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val effectiveTitle = targetName.ifBlank {
                            searchQuery.ifBlank { "Selected Destination" }
                        }
                        val effectiveSubtitle = targetSubtitle.ifBlank {
                            if (currentDistanceMeters != null) {
                                "Pinned stop · $distanceText away"
                            } else {
                                "Pinned map stop"
                            }
                        }

                        val isAlreadySaved = targetLoc != null && savedAlarmsEntities.any {
                            Math.abs(it.latitude - targetLoc!!.latitude) < 0.0001 &&
                                Math.abs(it.longitude - targetLoc!!.longitude) < 0.0001
                        }

                        AnimatedContent(
                            targetState = isAlarmActive,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "sheet_mode_transition"
                        ) { active ->
                            if (active) {
                                ActiveNapPanel(
                                    destinationTitle = effectiveTitle,
                                    distanceText = distanceText,
                                    etaText = etaText,
                                    radiusText = radiusText,
                                    approachProgress = approachProgress,
                                    audioRoutingMode = audioRoutingMode,
                                    isSnoozed = alarmState is AlarmState.Snoozed,
                                    onEnterOledMode = { AppRepository.isOledSleepMode.value = true },
                                    onStopAlarm = { stopAllAlarms() }
                                )
                            } else {
                                SetupAlarmPanel(
                                    hasTarget = targetLoc != null,
                                    destinationTitle = effectiveTitle,
                                    destinationSubtitle = effectiveSubtitle,
                                    isAlreadySaved = isAlreadySaved,
                                    distanceText = distanceText,
                                    etaText = etaText,
                                    radiusText = radiusText,
                                    activeRadiusMeters = activeRadiusMeters,
                                    isDynamicRadius = customRadius == null,
                                    autoBufferMinutes = userSettings.autoBufferMinutes,
                                    useImperialUnits = userSettings.useImperialUnits,
                                    audioRoutingMode = audioRoutingMode,
                                    onBookmarkClick = {
                                        if (!isAlreadySaved) {
                                            editingAlarm = null
                                            customAlarmLabel = targetName.ifBlank { searchQuery }
                                            saveDialogRadius = activeRadiusMeters
                                            saveDialogCategory = StopCategory.PIN
                                            showSaveDialog = true
                                        }
                                    },
                                    onRadiusChange = { AppRepository.customRadius.value = it },
                                    onResetToDynamic = { AppRepository.customRadius.value = null },
                                    onStartAlarm = { startNapAlarm() }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        AlarmList(
                            alarms = savedAlarmUiModels,
                            onAlarmSelected = { alarm ->
                                if (!isAlarmActive) {
                                    AppRepository.targetLocation.value = alarm.geoPoint
                                    AppRepository.targetName.value = alarm.name
                                    AppRepository.targetSubtitle.value = "${alarm.category.label} · Saved stop"
                                    AppRepository.customRadius.value = alarm.radiusMeters.toFloat()
                                    searchQuery = alarm.name
                                    mainViewModel.saveLastViewport(alarm.latitude, alarm.longitude)
                                }
                            },
                            onAlarmEdit = { alarmUi ->
                                editingAlarm = alarmUi
                                customAlarmLabel = alarmUi.name
                                saveDialogRadius = alarmUi.radiusMeters.toFloat()
                                saveDialogCategory = alarmUi.category
                                showSaveDialog = true
                            },
                            onAlarmTogglePause = { alarmUi ->
                                mainViewModel.toggleAlarmPaused(alarmUi.id, alarmUi.isPaused)
                            },
                            onAlarmDeleted = { alarmUi ->
                                savedAlarmsEntities.find { it.id == alarmUi.id }?.let { entity ->
                                    mainViewModel.deleteAlarm(entity)
                                }
                            }
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                MapContent(
                    targetLocation = targetLoc,
                    currentLocation = currentLocation,
                    dynamicRadius = dynamicRadius,
                    customRadius = customRadius,
                    darkMapEnabled = userSettings.darkMapEnabled,
                    isAlarmActive = isAlarmActive,
                    journeyTrail = journeyTrail,
                    showJourneyTrail = userSettings.showJourneyTrail,
                    initialCenter = initialViewportCenter,
                    initialZoom = userSettings.lastMapZoom,
                    forceCenterTrigger = forceCenterTrigger,
                    explicitCenterPoint = explicitCenterPoint,
                    onTargetSelected = { geoPoint ->
                        if (!isAlarmActive) {
                            AppRepository.targetLocation.value = geoPoint
                            AppRepository.targetName.value = "Pinned Stop"
                            AppRepository.targetSubtitle.value = ""
                            searchQuery = ""
                            displayResults = false
                            focusManager.clearFocus()
                            mainViewModel.saveLastViewport(geoPoint.latitude, geoPoint.longitude)
                        }
                    }
                )

                // Top floating bar: Search + Settings + Compact Reliability Pill
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .statusBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    SearchLocationBar(
                        query = searchQuery,
                        onQueryChange = { newQuery ->
                            searchQuery = newQuery
                            if (newQuery.isBlank()) {
                                activeSearchJob?.cancel()
                                isSearching = false
                                searchResults = emptyList()
                            } else {
                                displayResults = true
                                val currentGeo = currentLocation?.let {
                                    GeoPoint(it.latitude, it.longitude)
                                }
                                searchResults = LocationSearchHelper.buildLocalMatches(
                                    query = newQuery,
                                    savedAlarms = savedAlarmsEntities,
                                    recentSearches = recentSearchEntities,
                                    currentLocation = currentGeo
                                )
                                if (newQuery.trim().length >= 3) {
                                    performSearch(
                                        overrideQuery = newQuery,
                                        moveCameraToTopResult = false,
                                        debounceMs = 450L
                                    )
                                } else {
                                    activeSearchJob?.cancel()
                                    isSearching = false
                                }
                            }
                        },
                        onSearch = { performSearch(moveCameraToTopResult = true, debounceMs = 0L) },
                        onClear = {
                            activeSearchJob?.cancel()
                            isSearching = false
                            searchQuery = ""
                            searchResults = emptyList()
                            displayResults = false
                        },
                        isSearching = isSearching,
                        searchResults = searchResults,
                        displayResults = displayResults,
                        useImperialUnits = userSettings.useImperialUnits,
                        recentSearches = recentSearchTitles,
                        onRecentSelected = { selectedQuery ->
                            searchQuery = selectedQuery
                            performSearch(
                                overrideQuery = selectedQuery,
                                moveCameraToTopResult = true,
                                debounceMs = 0L
                            )
                        },
                        onClearRecentSearches = { mainViewModel.clearRecentSearches() },
                        onFocusChanged = { focused ->
                            if (focused && (recentSearchTitles.isNotEmpty() || searchQuery.isNotBlank())) {
                                displayResults = true
                            }
                        },
                        onOpenSettings = { showSettingsSheet = true },
                        onResultSelected = { result ->
                            if (!isAlarmActive) {
                                activeSearchJob?.cancel()
                                isSearching = false
                                AppRepository.targetLocation.value = result.geoPoint
                                AppRepository.targetName.value = result.title.ifBlank { result.name }
                                AppRepository.targetSubtitle.value = result.subtitle
                                if (result.savedRadiusMeters != null) {
                                    AppRepository.customRadius.value = result.savedRadiusMeters
                                }
                                searchQuery = result.title.ifBlank { result.name }
                                displayResults = false
                                mainViewModel.recordRecentSearch(
                                    title = result.title.ifBlank { result.name },
                                    subtitle = result.subtitle,
                                    latitude = result.geoPoint.latitude,
                                    longitude = result.geoPoint.longitude
                                )
                                mainViewModel.saveLastViewport(
                                    result.geoPoint.latitude,
                                    result.geoPoint.longitude
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                    )

                    if (!displayResults && pendingReliabilityChecks > 0) {
                        ReliabilityStatusPill(
                            pendingChecksCount = pendingReliabilityChecks,
                            onClick = { showReliabilitySheet = true },
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }

                // Floating Map Recenter / Target Snap Controls
                CurrentLocationButton(
                    onClick = {
                        currentLocation?.let {
                            explicitCenterPoint = GeoPoint(it.latitude, it.longitude)
                            forceCenterTrigger = System.currentTimeMillis()
                        } ?: targetLoc?.let {
                            explicitCenterPoint = it
                            forceCenterTrigger = System.currentTimeMillis()
                        }
                    },
                    hasTarget = targetLoc != null,
                    onCenterTarget = {
                        targetLoc?.let {
                            explicitCenterPoint = it
                            forceCenterTrigger = System.currentTimeMillis()
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bottom = 8.dp, end = 6.dp)
                )
            }
        }

        // Full-Screen OLED Sleep Dimmer Overlay
        AnimatedVisibility(
            visible = isOledSleepMode && isAlarmActive && alarmState !is AlarmState.Ringing,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            OledSleepOverlay(
                destinationTitle = targetName.ifBlank { "Selected Destination" },
                distanceText = distanceText,
                etaText = etaText,
                approachProgress = approachProgress,
                onExit = { AppRepository.isOledSleepMode.value = false }
            )
        }

        // Full-Screen Wake-Up Alert Overlay (Live Geofence Trigger or Test Preview)
        val ringingState = alarmState as? AlarmState.Ringing
        AnimatedVisibility(
            visible = ringingState != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            if (ringingState != null) {
                WakeUpAlertOverlay(
                    destinationTitle = targetName.ifBlank { "Your Destination" },
                    distanceText = distanceText,
                    audioRoutingMode = audioRoutingMode,
                    isTestPreview = ringingState.isTestPreview,
                    onDismissAlarm = { stopAllAlarms() },
                    onSnoozeAlarm = { snoozeActiveAlarm() }
                )
            }
        }
    }
}

@Composable
fun StatBox(title: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = TelemetryTypography.cardMetric,
            fontWeight = FontWeight.Bold
        )
    }
}
