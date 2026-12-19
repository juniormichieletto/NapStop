package com.napstop

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.rememberMultiplePermissionsState
import com.napstop.ui.LocationAlarmScreen
import com.napstop.ui.components.MapContent
import com.napstop.ui.components.PermissionReadinessScreen
import com.napstop.ui.theme.MyApplicationTheme
import org.osmdroid.util.GeoPoint

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        setContent {
            val mainViewModel: MainViewModel = viewModel()
            val settings by mainViewModel.userSettings.collectAsStateWithLifecycle()

            MyApplicationTheme(themeMode = settings.themeMode) {
                MyApp(mainViewModel = mainViewModel)
            }
        }
    }
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun MyApp(
    mainViewModel: MainViewModel = viewModel()
) {
    val permissionsList = remember {
        buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val permissionsState = rememberMultiplePermissionsState(permissionsList)
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasBackgroundLocation by remember {
        mutableStateOf(checkBackgroundLocationPermission(context))
    }

    // Re-check background location permission whenever user returns from Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasBackgroundLocation = checkBackgroundLocationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(permissionsState.allPermissionsGranted) {
        if (permissionsState.allPermissionsGranted) {
            mainViewModel.markOnboardingCompleted()
        }
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        if (permissionsState.allPermissionsGranted) {
            MainScreen(
                hasBackgroundLocation = hasBackgroundLocation,
                mainViewModel = mainViewModel
            )
        } else {
            PermissionReadinessScreen(
                onRequestPermissions = { permissionsState.launchMultiplePermissionRequest() },
                onOpenAppSettings = {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                    context.startActivity(intent)
                }
            )
        }
    }
}

private fun checkBackgroundLocationPermission(context: android.content.Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    hasBackgroundLocation: Boolean = true,
    mainViewModel: MainViewModel = viewModel()
) {
    LocationAlarmScreen(
        modifier = modifier,
        hasBackgroundLocation = hasBackgroundLocation,
        mainViewModel = mainViewModel
    )
}

@Composable
fun StatBox(title: String, value: String) {
    com.napstop.ui.StatBox(title = title, value = value)
}

@Composable
fun MapKitDisplay(
    targetLocation: GeoPoint?,
    currentLocation: Location?,
    dynamicRadius: Float,
    customRadius: Float?,
    forceCenterTrigger: Long = 0L,
    explicitCenterPoint: GeoPoint? = null,
    onTargetSelected: (GeoPoint) -> Unit
) {
    MapContent(
        targetLocation = targetLocation,
        currentLocation = currentLocation,
        dynamicRadius = dynamicRadius,
        customRadius = customRadius,
        forceCenterTrigger = forceCenterTrigger,
        explicitCenterPoint = explicitCenterPoint,
        onTargetSelected = onTargetSelected
    )
}
