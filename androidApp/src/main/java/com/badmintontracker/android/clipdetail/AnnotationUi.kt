package com.badmintontracker.android.clipdetail

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.badmintontracker.android.ui.components.CourtsideHeading
import com.badmintontracker.android.ui.components.ErrorBanner
import com.badmintontracker.android.ui.components.VolleyaButton
import com.badmintontracker.android.ui.components.VolleyaButtonVariant
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.components.courtsidePanel
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.shared.model.AnnotationLabel
import com.badmintontracker.shared.model.LabelColor
import kotlinx.coroutines.launch

internal fun formatTimestamp(seconds: Float): String {
    val total = kotlin.math.round(seconds).toInt().coerceAtLeast(0)
    val m = total / 60
    val s = total % 60
    return "%d:%02d".format(m, s)
}

@Composable
internal fun AnnotationRow(
    timestampSeconds: Float,
    body: String,
    labelName: String?,
    labelColor: String?,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .courtsideContentWidth()
            .padding(horizontal = VolleyaSpacing.page, vertical = 4.dp)
            .courtsidePanel(inset = 0.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatTimestamp(timestampSeconds),
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f), CircleShape)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            labelName?.takeIf { it.isNotBlank() }?.let { name ->
                LabelBadge(name = name, colorKey = labelColor)
            }
            if (body.isNotBlank()) {
                Text(
                    text = body,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete note",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Where the note in an [AddAnnotationSheet] has got to. */
sealed interface NoteSave {
    data object Editing : NoteSave
    data object Saving : NoteSave
    data class Failed(val message: String) : NoteSave
    data object Saved : NoteSave
}

/**
 * Picks a label for a note and takes its text. Closes itself once [save] is
 * [NoteSave.Saved] and stays open on the text until then, so a note that could not
 * be saved is still there to be added again.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AddAnnotationSheet(
    labels: List<AnnotationLabel>,
    save: NoteSave,
    onDismiss: () -> Unit,
    onConfirm: (body: String, label: AnnotationLabel?) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var body by rememberSaveable { mutableStateOf("") }
    var labelId by rememberSaveable { mutableStateOf<String?>(null) }
    val label = labels.firstOrNull { it.id == labelId }
    var hiding by remember { mutableStateOf(false) }
    val saving = save == NoteSave.Saving || save == NoteSave.Saved
    val canAdd = !hiding && !saving && (label != null || body.isNotBlank())

    fun hideThen(action: () -> Unit) {
        if (hiding) return
        hiding = true
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            if (!sheetState.isVisible) action() else hiding = false
        }
    }

    LaunchedEffect(save) {
        if (save != NoteSave.Saved) return@LaunchedEffect
        // A drag that interrupts the slide must not leave a saved note open.
        try { sheetState.hide() } finally { onDismiss() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // Pinned rather than left to surfaceContainerLow (the same bgSecondary
        // value today): see AddMatchSheet for the full reasoning.
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier
                .courtsideContentWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = VolleyaSpacing.page)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CourtsideHeading(title = "Add note", icon = VolleyaIcons.PencilSquare)

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                labels.forEach { candidate ->
                    LabelChip(
                        label = candidate,
                        selected = label?.id == candidate.id,
                        onClick = { if (!saving) labelId = candidate.id.takeIf { it != label?.id } },
                    )
                }
            }

            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                // Read only rather than disabled, which would drop the keyboard
                // and move the sheet under a coach about to try again.
                readOnly = saving,
                placeholder = { Text("Note (optional)") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )

            if (save is NoteSave.Failed) ErrorBanner(save.message)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                VolleyaButton(text = "Cancel", onClick = { hideThen { onDismiss() } }, variant = VolleyaButtonVariant.Secondary)
                Spacer(Modifier.width(8.dp))
                VolleyaButton(text = "Add", onClick = { onConfirm(body, label) }, enabled = canAdd, loading = saving)
            }
        }
    }
}

/**
 * A label to pick, chosen in its own swatch so the chip and the badge it
 * becomes share a colour; unselected chips sit on `surfaceContainer` (`raised`)
 * so they stand clear of the `surfaceVariant` bottom sheet.
 */
@Composable
private fun LabelChip(label: AnnotationLabel, selected: Boolean, onClick: () -> Unit) {
    val swatch = LabelColor.from(label.colorKey)
    val shape = RoundedCornerShape(VolleyaRadius.pill)
    val container = if (selected) {
        swatch?.let { Color(it.background.toInt()) } ?: MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val content = if (selected) {
        swatch?.let { Color(it.foreground.toInt()) } ?: MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val borderColor = if (selected) Color.Transparent else MaterialTheme.colorScheme.outline
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.name,
            style = MaterialTheme.typography.labelMedium,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clip(shape)
                .background(container, shape)
                .border(1.dp, borderColor, shape)
                .indication(interaction, LocalIndication.current)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}
