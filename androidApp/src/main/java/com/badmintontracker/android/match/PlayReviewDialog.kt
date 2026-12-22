package com.badmintontracker.android.match

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.badmintontracker.analysis.player.PlayPreview
import com.badmintontracker.shared.local.CallCandidate
import com.badmintontracker.shared.local.PlayChoice
import com.badmintontracker.shared.local.PlayReview
import com.badmintontracker.shared.local.UnmatchedCall
import com.badmintontracker.shared.local.playPreviewText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PlayReviewDialog(review: PlayReview, close: () -> Unit, saved: () -> Unit) {
    var choice by remember { mutableStateOf<PlayChoice?>(null) }
    var move by remember { mutableStateOf<Pair<UnmatchedCall, CallCandidate>?>(null) }
    var start by remember(choice) { mutableStateOf(choice?.start.orEmpty()) }
    var end by remember(choice) { mutableStateOf(choice?.end.orEmpty()) }
    var reset by remember(choice) { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val item = choice
    val action = move
    val preview by key(item, start, end, reset) {
        produceState<PlayPreview?>(null) {
            if (item != null) value = withContext(Dispatchers.Default) {
                review.preview(item.index, start, end, reset)
            }
        }
    }
    AlertDialog(
        onDismissRequest = close,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        title = { Text(item?.label ?: if (action == null) review.title else "Move saved call?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    action != null -> {
                        Text(action.first.label)
                        Text("Move to ${action.second.label}?")
                    }
                    item != null -> {
                        Text(review.explanation)
                        if (!reset) {
                            OutlinedTextField(start, { start = it }, label = { Text("Start in seconds") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                            OutlinedTextField(end, { end = it }, label = { Text("End in seconds") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                        }
                        item.resetLabel?.let { label ->
                            TextButton(onClick = { reset = !reset }) { Text(if (reset) "Keep editing" else label) }
                        }
                        preview?.let { Text(playPreviewText(it), style = MaterialTheme.typography.titleSmall) }
                            ?: Text("Change the times within the recording. Keep rallies and changes of ends separate.")
                    }
                    else -> {
                        if (review.unmatched.isNotEmpty()) {
                            Text("Unmatched calls", style = MaterialTheme.typography.titleMedium)
                            Text("Review the old time and choose an available replay rally. Each move requires confirmation.")
                            for (old in review.unmatched) {
                                Text(old.label, style = MaterialTheme.typography.titleSmall)
                                if (old.candidates.isEmpty()) Text("No nearby unlabelled rally. This call stays saved.")
                                for (candidate in old.candidates) {
                                    TextButton(onClick = { move = old to candidate }) { Text(candidate.label) }
                                }
                            }
                            HorizontalDivider()
                        }
                        if (review.choices.isNotEmpty()) {
                            Text("Play times", style = MaterialTheme.typography.titleMedium)
                            for (row in review.choices) {
                                TextButton(onClick = { choice = row }) { Text(row.label) }
                            }
                        }
                    }
                }
                if (failed) Text("Could not save. Reopen the match and try again.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            if (item != null || action != null) {
                TextButton(enabled = action != null || preview != null, onClick = {
                    val ok = if (action != null) review.move(action.first.key, action.second.key)
                        else preview?.let(review::applyPreview) == true
                    if (ok) saved() else failed = true
                }) { Text(if (action != null) "Move call" else if (reset) "Confirm reset" else "Apply times") }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (item == null && action == null) close()
                else { choice = null; move = null; failed = false }
            }) { Text(if (item == null && action == null) "Close" else "Back") }
        },
    )
}
