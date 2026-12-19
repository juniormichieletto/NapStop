package com.napstop.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.napstop.AudioRoutingMode
import com.napstop.ui.theme.BackgroundDark
import com.napstop.ui.theme.OnSecondaryDark
import com.napstop.ui.theme.TelemetryTypography
import com.napstop.ui.theme.WakeAmberDeep
import com.napstop.ui.theme.WakeAmberGlow
import kotlin.math.roundToInt

/**
 * Full-screen Wake-Up Alert overlay shown when entering the stop geofence (or during Test Alarm preview).
 * Features pulsing amber radar rings, Slide-to-Dismiss gesture (preventing groggy accidental taps),
 * Snooze / Closer Alert action, and live audio-routing status.
 */
@Composable
fun WakeUpAlertOverlay(
    destinationTitle: String,
    distanceText: String,
    audioRoutingMode: AudioRoutingMode,
    isTestPreview: Boolean,
    onDismissAlarm: () -> Unit,
    onSnoozeAlarm: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Allow back dismissal only in Test Preview; live wake-ups require intentional slide/snooze
    BackHandler(enabled = true) {
        if (isTestPreview) {
            onDismissAlarm()
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "wakeup_radar")
    val ring1Progress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring_1"
    )
    val ring2Progress by infiniteTransition.animateFloat(
        initialValue = 0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring_2"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        WakeAmberDeep,
                        BackgroundDark,
                        BackgroundDark
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 28.dp)
            .testTag("wakeup_alert_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Status Badges
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isTestPreview) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "TEST PREVIEW",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }
                    AudioRoutingBadge(mode = audioRoutingMode)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Center Radar Pulse + Destination Info
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier.size(152.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val maxRadius = size.minDimension / 2f
                        val p1 = ring1Progress % 1f
                        val p2 = ring2Progress % 1f

                        drawCircle(
                            color = WakeAmberGlow.copy(alpha = (1f - p1) * 0.45f),
                            radius = maxRadius * (0.35f + 0.65f * p1),
                            style = Stroke(width = 4.dp.toPx())
                        )
                        drawCircle(
                            color = WakeAmberGlow.copy(alpha = (1f - p2) * 0.45f),
                            radius = maxRadius * (0.35f + 0.65f * p2),
                            style = Stroke(width = 4.dp.toPx())
                        )
                    }

                    Surface(
                        shape = CircleShape,
                        color = WakeAmberGlow,
                        shadowElevation = 12.dp,
                        modifier = Modifier.size(84.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.NotificationsActive,
                                contentDescription = "Wake up alarm ringing",
                                tint = OnSecondaryDark,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = "WAKE UP · APPROACHING STOP",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = WakeAmberGlow
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = destinationTitle.ifBlank { "Your Destination" },
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = if (isTestPreview) "Gentle fade-in preview active" else "$distanceText remaining",
                    style = TelemetryTypography.cardMetric,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Bottom Interactive Actions: Slide-to-Dismiss + Snooze
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                SlideToDismissTrack(
                    onDismissComplete = onDismissAlarm,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(14.dp))

                if (!isTestPreview) {
                    OutlinedButton(
                        onClick = onSnoozeAlarm,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("snooze_alarm_button"),
                        shape = RoundedCornerShape(26.dp),
                        border = BorderStroke(1.dp, WakeAmberGlow.copy(alpha = 0.55f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = WakeAmberGlow)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Snooze,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Snooze · Alert Closer",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                } else {
                    TextButton(
                        onClick = onDismissAlarm,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("stop_preview_button")
                    ) {
                        Text(
                            text = "End Preview",
                            color = WakeAmberGlow,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideToDismissTrack(
    onDismissComplete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val thumbSize = 58.dp
    val trackHeight = 68.dp
    val horizontalPadding = 5.dp

    BoxWithConstraints(
        modifier = modifier
            .height(trackHeight)
            .clip(RoundedCornerShape(34.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .semantics(mergeDescendants = true) {
                contentDescription = "Slide to dismiss wake-up alarm"
                role = Role.Button
                onClick(label = "Dismiss alarm") {
                    onDismissComplete()
                    true
                }
            }
            .testTag("slide_to_dismiss_track")
    ) {
        val density = LocalDensity.current
        val maxDragPx = with(density) {
            (maxWidth - thumbSize - horizontalPadding * 2).toPx().coerceAtLeast(1f)
        }
        var dragOffsetPx by remember { mutableFloatStateOf(0f) }
        val dragFraction = (dragOffsetPx / maxDragPx).coerceIn(0f, 1f)

        // Amber fill following thumb
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WakeAmberGlow.copy(alpha = 0.14f + 0.35f * dragFraction))
        )

        // Center prompt text fading as thumb slides right
        Text(
            text = "Slide to Wake Up",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = (1f - dragFraction * 1.4f).coerceIn(0f, 1f)),
            modifier = Modifier.align(Alignment.Center)
        )

        // Draggable Thumb Pill
        Surface(
            shape = CircleShape,
            color = WakeAmberGlow,
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(horizontal = horizontalPadding)
                .offset { IntOffset(dragOffsetPx.roundToInt(), 0) }
                .size(thumbSize)
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        dragOffsetPx = (dragOffsetPx + delta).coerceIn(0f, maxDragPx)
                    },
                    onDragStopped = {
                        if (dragOffsetPx >= maxDragPx * 0.72f) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onDismissComplete()
                        } else {
                            dragOffsetPx = 0f
                        }
                    }
                )
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = "Drag right to dismiss",
                    tint = OnSecondaryDark,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}
