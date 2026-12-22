package com.badmintontracker.android.match

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.badmintontracker.android.localanalysis.ClipCutter
import com.badmintontracker.android.localanalysis.LocalAnalysisRunner
import com.badmintontracker.android.localanalysis.LocalAnalysisState
import com.badmintontracker.android.localanalysis.LocalClipPlayerDialog
import com.badmintontracker.android.localanalysis.PanelMessage
import com.badmintontracker.android.ui.components.CourtsideHeading
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.shared.matchlist.rallyLengthText
import com.badmintontracker.shared.matchpage.MatchPageCopy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * The rallies an on-device run cut, drawn using the shared [CourtsideRallyRow]
 * card so device and cloud rallies look identical. Mirrors iOS `DeviceRalliesSection`.
 */
@Composable
fun DeviceRalliesSection(entryId: String, localAnalysis: LocalAnalysisRunner, modifier: Modifier = Modifier) {
    val done by remember(entryId, localAnalysis) {
        localAnalysis.state.map { it[entryId] as? LocalAnalysisState.Done }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(localAnalysis.stateFor(entryId) as? LocalAnalysisState.Done)
    val clips by produceState<List<ClipCutter.Clip>?>(null, entryId, done) {
        value = withContext(Dispatchers.IO) { localAnalysis.storedClips(entryId) }
    }
    var playing by remember { mutableStateOf<ClipCutter.Clip?>(null) }
    playing?.let { LocalClipPlayerDialog(clip = it, title = deviceClipLabel(it), onDismiss = { playing = null }) }
    val loadedClips = clips
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = 16.dp),
    ) {
        if (loadedClips != null && loadedClips.isEmpty()) {
            item(key = "empty") { PanelMessage(MatchPageCopy.DEVICE_CLIPS_EMPTY) }
        }
        if (loadedClips != null && loadedClips.isNotEmpty()) {
            item(key = "device-rallies-heading") {
                CourtsideHeading(
                    title = if (loadedClips.size == 1) "1 rally" else "${loadedClips.size} rallies",
                    modifier = Modifier
                        .courtsideContentWidth()
                        .padding(horizontal = MatchPageGutter, vertical = 8.dp),
                )
            }
        }
        items(loadedClips.orEmpty(), key = { it.index }) { clip ->
            CourtsideRallyRow(
                title = deviceClipTitle(clip),
                meta = deviceClipLength(clip),
                onClick = { playing = clip },
            )
        }
    }
}

/**
 * "Rally #3", the cloud rally row's own name for a rally
 * (`clipRowTitle`), so a device rally and a cloud one are named alike.
 */
internal fun deviceClipTitle(clip: ClipCutter.Clip): String = "Rally #${clip.index}"

/**
 * "7.5s" through the shared formatter the cloud rows use, or null for a clip
 * recovered by filename, whose bounds are unknown.
 */
internal fun deviceClipLength(clip: ClipCutter.Clip): String? =
    if (clip.endSeconds > clip.startSeconds) rallyLengthText(clip.endSeconds - clip.startSeconds) else null

/**
 * The row's two lines on one, "Rally #3 · 7.5s": the clip player's title, so
 * the dialog names the rally the way the row that opened it did.
 */
internal fun deviceClipLabel(clip: ClipCutter.Clip): String =
    listOfNotNull(deviceClipTitle(clip), deviceClipLength(clip)).joinToString(" · ")
