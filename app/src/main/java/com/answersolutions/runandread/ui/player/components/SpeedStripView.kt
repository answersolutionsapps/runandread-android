package com.answersolutions.runandread.ui.player.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MaterialTheme.colorScheme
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.answersolutions.runandread.ui.settings.components.SPEECH_SPEEDS
import com.answersolutions.runandread.ui.theme.RunAndReadTheme
import com.answersolutions.runandread.ui.theme.largeSpace
import com.answersolutions.runandread.ui.theme.smallSpace
import java.text.NumberFormat
import java.util.Locale

/** 1 is "1×", 1.25 is "1.25×". */
fun speedLabel(speed: Float, locale: Locale = Locale.getDefault()): String =
    NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 2 }.format(speed) + "×"

/** Playback speeds on the player screen, each one tap away. */
@Composable
fun SpeedStripView(
    selectedSpeed: Float,
    onSpeedSelected: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    var isPlaced by remember { mutableStateOf(false) }

    // Keeps the selected speed in the middle, with the next slower and faster beside it.
    LaunchedEffect(selectedSpeed) {
        val index = SPEECH_SPEEDS.indexOf(selectedSpeed)
        if (index < 0) return@LaunchedEffect
        val isVisible = listState.layoutInfo.visibleItemsInfo.any { it.index == index }
        if (!isVisible) listState.scrollToItem(index)
        val layout = listState.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
            ?: return@LaunchedEffect
        val viewportCenter = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
        val offset = viewportCenter - layout.viewportStartOffset - item.size / 2
        if (isPlaced) {
            listState.animateScrollToItem(index, -offset)
        } else {
            listState.scrollToItem(index, -offset)
            isPlaced = true
        }
    }

    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(smallSpace),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(end = largeSpace),
        modifier = modifier
    ) {
        items(SPEECH_SPEEDS) { speed ->
            val isSelected = speed == selectedSpeed
            val label = speedLabel(speed)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    // The pill is lower than a comfortable touch target.
                    .defaultMinSize(minHeight = 48.dp)
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        interactionSource = null,
                        indication = null,
                        onClick = { onSpeedSelected(speed) }
                    )
                    .semantics { contentDescription = "Speed $label" }
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (isSelected) colorScheme.primary
                            else colorScheme.primary.copy(alpha = 0.15f)
                        )
                        .defaultMinSize(minWidth = 48.dp, minHeight = 36.dp)
                        .padding(horizontal = 12.dp)
                ) {
                    Text(
                        text = label,
                        maxLines = 1,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isSelected) colorScheme.surface else colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun SpeedStripViewPreview() {
    RunAndReadTheme {
        SpeedStripView(selectedSpeed = 1f, onSpeedSelected = {})
    }
}
