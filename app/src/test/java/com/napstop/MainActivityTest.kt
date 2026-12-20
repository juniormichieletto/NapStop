package com.napstop

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.napstop.ui.components.PermissionReadinessScreen
import com.napstop.ui.theme.MyApplicationTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.util.GeoPoint
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class MainActivityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setUp() {
        AppRepository.targetLocation.value = null
        AppRepository.targetName.value = ""
        AppRepository.targetSubtitle.value = ""
        AppRepository.customRadius.value = null
        AppRepository.currentLocation.value = null
        AppRepository.dynamicRadius.value = 500f
        AppRepository.disarmAll()
    }

    @Test
    fun mainScreen_rendersEmptyPromptInitially() {
        composeTestRule.setContent {
            MyApplicationTheme {
                MainScreen(hasBackgroundLocation = true)
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Tap on map or search above to set stop").assertExists()
    }

    @Test
    fun mainScreen_showsSetupPanelWhenTargetSelected() {
        composeTestRule.setContent {
            MyApplicationTheme {
                MainScreen(hasBackgroundLocation = true)
            }
        }

        AppRepository.targetLocation.value = GeoPoint(48.8566, 2.3522)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Selected Destination").assertExists()
        composeTestRule.onNodeWithText("Start Alarm").assertExists().assertIsEnabled()
    }

    @Test
    fun mainScreen_transitionsBetweenSetupAndActiveNapMode() {
        AppRepository.targetLocation.value = GeoPoint(48.8566, 2.3522)
        AppRepository.targetName.value = "Gare du Nord"

        composeTestRule.setContent {
            MyApplicationTheme {
                MainScreen(hasBackgroundLocation = true)
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("setup_alarm_panel").assertExists()
        composeTestRule.onNodeWithText("Start Alarm").assertExists().assertIsEnabled()

        // Arm the alarm
        AppRepository.armAlarm(startDistanceMeters = 3200f)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("active_nap_panel").assertExists()
        composeTestRule.onNodeWithText("Alarm Active").assertExists()
        composeTestRule.onNodeWithText("Dim Screen").assertExists().assertIsEnabled()
        composeTestRule.onNodeWithText("Stop").assertExists().assertIsEnabled()
    }

    @Test
    fun mainScreen_oledSleepDimmerAndWakeUpOverlayRender() {
        AppRepository.targetLocation.value = GeoPoint(48.8566, 2.3522)
        AppRepository.targetName.value = "King's Cross"
        AppRepository.armAlarm(startDistanceMeters = 2000f)

        composeTestRule.setContent {
            MyApplicationTheme {
                MainScreen(hasBackgroundLocation = true)
            }
        }

        // Enter OLED Sleep Dimmer
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("oled_sleep_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("oled_sleep_overlay").assertExists()
        composeTestRule.onNodeWithText("Wake Screen").assertExists().performClick()
        composeTestRule.waitForIdle()

        // Trigger Full-Screen Wake-Up Alert preview
        AppRepository.triggerRinging(isTestPreview = true)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("wakeup_alert_overlay").assertExists()
        composeTestRule.onNodeWithText("Slide to Wake Up").assertExists()
        composeTestRule.onNodeWithTag("stop_preview_button").performScrollTo().performClick()
        composeTestRule.mainClock.advanceTimeBy(500)
        composeTestRule.waitForIdle()

        assert(AppRepository.alarmState.value == AlarmState.Idle)
        composeTestRule.onNodeWithTag("wakeup_alert_overlay").assertDoesNotExist()
    }

    @Test
    fun mainScreen_opensSettingsSheet() {
        composeTestRule.setContent {
            MyApplicationTheme {
                MainScreen(hasBackgroundLocation = true)
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("NapStop Settings").assertExists()
        composeTestRule.onNodeWithText("Test Wake-Up Alarm").assertExists()
        composeTestRule.onNodeWithTag("toggle_journey_trail").performScrollTo().assertExists()
    }

    @Test
    fun permissionReadinessScreen_showsActionButtons() {
        var requested = false
        var settingsOpened = false

        composeTestRule.setContent {
            MyApplicationTheme {
                PermissionReadinessScreen(
                    onRequestPermissions = { requested = true },
                    onOpenAppSettings = { settingsOpened = true }
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("grant_permissions_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("open_settings_permissions_button").performScrollTo().performClick()

        assert(requested)
        assert(settingsOpened)
    }

    @Test
    fun reliabilityChecklistSheet_showsFullScreenWakeAlertCheck() {
        var fullScreenSettingsClicked = false

        composeTestRule.setContent {
            MyApplicationTheme {
                com.napstop.ui.components.ReliabilityChecklistSheet(
                    hasBackgroundLocation = true,
                    isIgnoringBatteryOptimizations = true,
                    canUseFullScreenIntent = false,
                    onOpenLocationSettings = {},
                    onOpenBatterySettings = {},
                    onOpenFullScreenIntentSettings = { fullScreenSettingsClicked = true },
                    onDismiss = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Full-Screen Wake Alerts").assertExists()
        composeTestRule.onNodeWithText("Allow").performScrollTo().performClick()
        assert(fullScreenSettingsClicked)
    }
}
