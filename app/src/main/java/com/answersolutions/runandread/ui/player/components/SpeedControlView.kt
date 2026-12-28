package com.answersolutions.runandread.ui.player.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.answersolutions.runandread.ui.settings.components.SPEECH_SPEEDS
import com.answersolutions.runandread.ui.theme.RunAndReadTheme
import com.answersolutions.runandread.ui.theme.normalSpace
import java.text.NumberFormat
import java.util.Locale

/** 1 is "1×", 1.25 is "1.25×". */
fun speedLabel(speed: Float, locale: Locale = Locale.getDefault()): String =
    NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 2 }.format(speed) + "×"

/** The next faster speed. The slowest one follows the fastest. */
fun speedAfter(speed: Float): Float =
    SPEECH_SPEEDS.firstOrNull { it > speed } ?: SPEECH_SPEEDS.first()

/**
 * Playback speed on the player screen: one button for the next speed, one to return to
 * [settingsSpeed], the speed chosen in the settings of the book.
 */
@Composable
fun SpeedControlView(
    speed: Float,
    settingsSpeed: Float,
    onSpeedSelected: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(normalSpace),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
    ) {
        val next = speedAfter(speed)
        SpeedButton(
            label = speedLabel(speed),
            description = "Speed ${speedLabel(speed)}",
            clickLabel = "change to ${speedLabel(next)}",
            isProminent = true,
            onClick = { onSpeedSelected(next) }
        )
        SpeedButton(
            label = speedLabel(settingsSpeed),
            description = "Return to speed ${speedLabel(settingsSpeed)}",
            icon = Icons.Filled.Replay,
            enabled = speed != settingsSpeed,
            onClick = { onSpeedSelected(settingsSpeed) }
        )
    }
}

@Composable
private fun SpeedButton(
    label: String,
    description: String,
    onClick: () -> Unit,
    clickLabel: String? = null,
    icon: ImageVector? = null,
    isProminent: Boolean = false,
    enabled: Boolean = true
) {
    val contentColor = if (isProminent) colorScheme.surface else colorScheme.onSurface
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            // The pill is lower than a comfortable touch target.
            .defaultMinSize(minHeight = 48.dp)
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                onClickLabel = clickLabel,
                role = Role.Button,
                onClick = onClick
            )
            .semantics { contentDescription = description }
            .alpha(if (enabled) 1f else 0.4f)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(CircleShape)
                .background(
                    if (isProminent) colorScheme.primary
                    else colorScheme.primary.copy(alpha = 0.15f)
                )
                // Wide enough for the longest label, so the buttons stay in place between taps.
                .defaultMinSize(minWidth = 80.dp, minHeight = 36.dp)
                .padding(horizontal = 12.dp)
                .clearAndSetSemantics { }
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(16.dp))
            }
            Text(
                text = label,
                maxLines = 1,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = contentColor
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
fun SpeedControlViewPreview() {
    RunAndReadTheme {
        SpeedControlView(speed = 1.5f, settingsSpeed = 1f, onSpeedSelected = {})
    }
}
