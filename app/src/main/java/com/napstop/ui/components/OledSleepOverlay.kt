package com.napstop.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.napstop.ui.theme.OledDimAccent
import com.napstop.ui.theme.OledDimText
import com.napstop.ui.theme.OledPureBlack
import com.napstop.ui.theme.TelemetryTypography
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure-black battery-saving OLED Sleep Dimmer overlay for night transit naps.
 * Displays dimmed time, destination, distance remaining, and approach progress without cabin glare.
 */
@Composable
fun OledSleepOverlay(
    destinationTitle: String,
    distanceText: String,
    etaText: String,
    approachProgress: Float,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onExit)

    var clockText by remember { mutableStateOf(formatCurrentTime()) }
    LaunchedEffect(Unit) {
        while (true) {
            clockText = formatCurrentTime()
            delay(15_000L)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OledPureBlack)
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { onExit() })
            }
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 24.dp)
            .testTag("oled_sleep_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Bedtime,
                    contentDescription = null,
                    tint = OledDimAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "NAPSTOP · SLEEP MODE",
                    style = MaterialTheme.typography.labelSmall,
                    color = OledDimText
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            Text(
                text = clockText,
                style = MaterialTheme.typography.displayLarge,
                color = OledDimText.copy(alpha = 0.88f)
            )

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = destinationTitle.ifBlank { "Selected Destination" },
                style = MaterialTheme.typography.titleLarge,
                color = OledDimText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(24.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "REMAINING",
                        style = MaterialTheme.typography.labelSmall,
                        color = OledDimText.copy(alpha = 0.6f)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = distanceText,
                        style = TelemetryTypography.heroMetric,
                        color = OledDimAccent
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "ETA",
                        style = MaterialTheme.typography.labelSmall,
                        color = OledDimText.copy(alpha = 0.6f)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = etaText,
                        style = TelemetryTypography.heroMetric,
                        color = OledDimText.copy(alpha = 0.85f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            LinearProgressIndicator(
                progress = { approachProgress.coerceIn(0.03f, 1f) },
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = OledDimAccent.copy(alpha = 0.7f),
                trackColor = OledDimText.copy(alpha = 0.18f),
                strokeCap = StrokeCap.Round
            )

            Spacer(modifier = Modifier.height(44.dp))

            OutlinedButton(
                onClick = onExit,
                modifier = Modifier
                    .height(50.dp)
                    .testTag("exit_oled_button"),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, OledDimText.copy(alpha = 0.35f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = OledDimText)
            ) {
                Icon(
                    imageVector = Icons.Default.WbSunny,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Wake Screen")
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "Double-tap anywhere to restore map",
                style = MaterialTheme.typography.bodySmall,
                color = OledDimText.copy(alpha = 0.45f)
            )
        }
    }
}

private fun formatCurrentTime(): String {
    val formatter = SimpleDateFormat("HH:mm", Locale.getDefault())
    return formatter.format(Date())
}
