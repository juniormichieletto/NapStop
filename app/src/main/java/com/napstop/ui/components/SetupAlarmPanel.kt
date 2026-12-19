package com.napstop.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.napstop.AudioRoutingMode
import com.napstop.ui.theme.TelemetryTypography

private data class QuickRadiusOption(
    val label: String,
    val meters: Float? // null = Smart Auto dynamic
)

/**
 * Stop setup panel displayed inside the bottom sheet before arming a nap alarm.
 */
@Composable
fun SetupAlarmPanel(
    hasTarget: Boolean,
    destinationTitle: String,
    destinationSubtitle: String,
    isAlreadySaved: Boolean,
    distanceText: String,
    etaText: String,
    radiusText: String,
    activeRadiusMeters: Float,
    isDynamicRadius: Boolean,
    autoBufferMinutes: Int,
    useImperialUnits: Boolean,
    audioRoutingMode: AudioRoutingMode,
    onBookmarkClick: () -> Unit,
    onRadiusChange: (Float) -> Unit,
    onResetToDynamic: () -> Unit,
    onStartAlarm: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current

    if (!hasTarget) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .testTag("empty_target_prompt"),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.TouchApp,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp)
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tap on map or search above to set stop",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Or pick one of your bookmarked commute stops below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        return
    }

    val quickOptions = remember(useImperialUnits, autoBufferMinutes) {
        if (useImperialUnits) {
            listOf(
                QuickRadiusOption("Auto (${autoBufferMinutes}m)", null),
                QuickRadiusOption("0.2 mi", 322f),
                QuickRadiusOption("0.5 mi", 805f),
                QuickRadiusOption("1 mi", 1609f),
                QuickRadiusOption("2 mi", 3219f)
            )
        } else {
            listOf(
                QuickRadiusOption("Auto (${autoBufferMinutes}m)", null),
                QuickRadiusOption("250 m", 250f),
                QuickRadiusOption("500 m", 500f),
                QuickRadiusOption("1 km", 1000f),
                QuickRadiusOption("2 km", 2000f)
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("setup_alarm_panel")
    ) {
        // Destination Header + Bookmark Star
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = destinationTitle.ifBlank { "Selected Destination" },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = destinationSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onBookmarkClick,
                modifier = Modifier.testTag("bookmark_stop_button")
            ) {
                Icon(
                    imageVector = if (isAlreadySaved) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = if (isAlreadySaved) "Destination saved" else "Save destination",
                    tint = if (isAlreadySaved) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Telemetry Summary Tiles
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SetupMetricTile("Distance", distanceText, Modifier.weight(1f))
            SetupMetricTile("Est. ETA", etaText, Modifier.weight(1f))
            SetupMetricTile("Radius", radiusText, Modifier.weight(1f))
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Quick Radius Presets (Smart Auto + Fixed)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Wake-Up Zone",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            AudioRoutingBadge(mode = audioRoutingMode)
        }

        Spacer(modifier = Modifier.height(8.dp))

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(quickOptions) { option ->
                val selected = if (option.meters == null) {
                    isDynamicRadius
                } else {
                    !isDynamicRadius && Math.abs(activeRadiusMeters - option.meters) < 35f
                }

                FilterChip(
                    selected = selected,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (option.meters == null) {
                            onResetToDynamic()
                        } else {
                            onRadiusChange(option.meters)
                        }
                    },
                    leadingIcon = if (option.meters == null) {
                        {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    } else {
                        null
                    },
                    label = { Text(option.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                )
            }
        }

        Slider(
            value = activeRadiusMeters.coerceIn(100f, 10000f),
            onValueChange = onRadiusChange,
            valueRange = 100f..10000f,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("radius_slider")
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Primary Start Alarm CTA
        Button(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onStartAlarm()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("start_alarm_button"),
            shape = RoundedCornerShape(18.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Bedtime,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "Start Alarm",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun SetupMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = value,
                style = TelemetryTypography.cardMetric,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
