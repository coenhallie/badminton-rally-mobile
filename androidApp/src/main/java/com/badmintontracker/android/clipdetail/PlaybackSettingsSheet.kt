package com.badmintontracker.android.clipdetail

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.badmintontracker.android.ui.components.CourtsideGlyph
import com.badmintontracker.android.ui.components.FieldLabel
import com.badmintontracker.android.ui.components.LARGE_FONT_SCALE
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.shared.prefs.PlaybackOptions

/**
 * The speed and the skip interval, app-wide, as two rows of pill chips.
 *
 * Reached by the gear on the video card, by the speed readout at the end of the
 * transport row, and by holding a skip pill. The skip buttons are ours rather than Media3's because
 * ExoPlayer bakes its seek increments in at Builder time: a preference change
 * could only reach them by rebuilding the player and losing the playhead.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlaybackSettingsSheet(
    skipSeconds: Int,
    speed: Float,
    onSkipSeconds: (Int) -> Unit,
    onSpeed: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val largeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // Pinned rather than left to surfaceContainerLow (the same bgSecondary
        // value today): see AddMatchSheet for the full reasoning.
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = VolleyaSpacing.page)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!largeFont) {
                    CourtsideGlyph(icon = VolleyaIcons.Sliders)
                }
                Text(
                    text = "Playback",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
            }

            FieldLabel("Speed")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                PlaybackOptions.speedOptions.forEach { option ->
                    SettingsOptionChip(
                        text = PlaybackOptions.formatSpeed(option),
                        selected = option == speed,
                        onClick = { onSpeed(option) },
                    )
                }
            }

            FieldLabel("Skip interval", modifier = Modifier.padding(top = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                PlaybackOptions.skipSecondsOptions.forEach { option ->
                    SettingsOptionChip(
                        text = "${option}s",
                        selected = option == skipSeconds,
                        onClick = { onSkipSeconds(option) },
                    )
                }
            }
        }
    }
}

/**
 * Courtside option pill inside a 48dp minimum touch target: lime fill when
 * selected, raised (`surfaceContainer`) fill when unselected so pills stand
 * clear of the `surfaceVariant` sheet.
 */
@Composable
private fun SettingsOptionChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(VolleyaRadius.pill)
    val container = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer
    val content = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = content,
            maxLines = 1,
            modifier = Modifier
                .clip(shape)
                .background(container, shape)
                .indication(interactionSource, LocalIndication.current)
                .padding(horizontal = 14.dp, vertical = 9.dp),
        )
    }
}
