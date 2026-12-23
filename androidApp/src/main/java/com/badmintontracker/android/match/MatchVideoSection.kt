package com.badmintontracker.android.match

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.badmintontracker.android.clipdetail.AddAnnotationSheet
import com.badmintontracker.android.clipdetail.FullscreenLabels
import com.badmintontracker.android.clipdetail.LabelBadge
import com.badmintontracker.android.clipdetail.NoteSave
import com.badmintontracker.android.clipdetail.PlaybackErrorOverlay
import com.badmintontracker.android.clipdetail.PlaybackSettingsSheet
import com.badmintontracker.android.clipdetail.ReplayLabelRow
import com.badmintontracker.android.clipdetail.TransportBar
import com.badmintontracker.android.clipdetail.VideoCard
import com.badmintontracker.android.clipdetail.formatTimestamp
import com.badmintontracker.android.clipdetail.quickTagConfirmation
import com.badmintontracker.android.clipdetail.rememberQuickTagMessage
import com.badmintontracker.android.clipdetail.rememberPlaybackPosition
import com.badmintontracker.android.localvideo.LocalPlayerViewModel
import com.badmintontracker.android.ui.components.CourtsideHeading
import com.badmintontracker.android.ui.components.FullscreenEffect
import com.badmintontracker.android.ui.components.VolleyaButton
import com.badmintontracker.android.ui.components.VolleyaButtonVariant
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.components.courtsidePanel
import com.badmintontracker.android.ui.components.frameExactPlayer
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.shared.localvideo.LocalAnnotation
import com.badmintontracker.shared.localvideo.LocalVideoEntry
import com.badmintontracker.shared.matchpage.MatchPageCopy
import com.badmintontracker.shared.model.AnnotationLabel
import com.badmintontracker.shared.prefs.PlaybackPreferenceRepository

/**
 * What the landscape layout keeps free under the video card, so play is on
 * screen with the frame: the transport row's 60dp play circle
 * (TransportRowLayout.PLAY_CIRCLE), its 16dp top margin and 12dp of air
 * under it. At the 48dp of the pills alone the play circle was cut off.
 */
private val LANDSCAPE_TRANSPORT_ROOM = 88.dp

/** The smallest card landscape will draw, on a page too short for the rule above. */
private val LANDSCAPE_MIN_CARD = 120.dp

private const val ANNOTATION_STORAGE_NOTE =
    "Notes are saved on this phone and are removed if you remove the video from the app."

/**
 * The Match section: the full recording on this phone, with its timestamped
 * notes and the label chips.
 *
 * Fullscreen is hoisted because, in fullscreen, the page drops its own bar,
 * status banner and section row and this section fills the screen: only the
 * page can do that. The player stays remembered here in both layouts, and the
 * page calls this from one place in both, so going fullscreen and back keeps
 * the position. Leaving the section disposes it, which releases the player.
 *
 * [analyzeLabel] is "Analyze" or "Retry" under the player while the match asks
 * for one (the row's own action), else null.
 */
@Composable
fun MatchVideoSection(
    vm: LocalPlayerViewModel,
    entry: LocalVideoEntry,
    playbackPrefs: PlaybackPreferenceRepository,
    fullscreen: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    snackbar: SnackbarHostState,
    analyzeLabel: String?,
    onAnalyze: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val orientation = LocalConfiguration.current.orientation
    val annotations by vm.state.collectAsStateWithLifecycle()
    val labelOptions by vm.labelOptions.collectAsStateWithLifecycle()
    val labelErrorMessage by vm.errorMessage.collectAsStateWithLifecycle()
    val player = remember { frameExactPlayer(ctx) }
    var addDialog by rememberSaveable { mutableStateOf<Float?>(null) }
    var noteSave by remember { mutableStateOf<NoteSave>(NoteSave.Editing) }
    var pendingDelete by remember { mutableStateOf<LocalAnnotation?>(null) }
    var playbackError by remember { mutableStateOf<String?>(null) }

    // The snackbar host is the caller's, passed in so this section can show a
    // playback error through it. In fullscreen the snackbar host sits underneath
    // the opaque black box, so errors surface in the floating label window
    // (when labels are visible) or once fullscreen exits.
    val tagMessage = rememberQuickTagMessage()

    LaunchedEffect(labelErrorMessage, fullscreen, labelOptions.isEmpty()) {
        val msg = labelErrorMessage ?: return@LaunchedEffect
        if (fullscreen) {
            if (labelOptions.isEmpty()) return@LaunchedEffect
            tagMessage.show(msg)
        } else {
            snackbar.showSnackbar(msg)
        }
        vm.errorShown()
    }

    BackHandler(enabled = fullscreen) { onFullscreenChange(false) }

    FullscreenEffect(fullscreen)

    LaunchedEffect(orientation) {
        onFullscreenChange(orientation == Configuration.ORIENTATION_LANDSCAPE)
    }

    DisposableEffect(player) {
        // Local content:// grants can be revoked or the file deleted behind our
        // back - without this listener the player just freezes silently.
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                playbackError = "Couldn't play this video. The file may have been moved or deleted."
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LifecycleStartEffect(player) {
        onStopOrDispose { player.pause() }
    }

    LaunchedEffect(entry.uri) {
        player.setMediaItem(MediaItem.fromUri(entry.uri))
        player.prepare()
        player.playWhenReady = false
    }

    LaunchedEffect(Unit) {
        vm.seekTo.collect { ms -> player.seekTo(ms) }
    }

    val positionState = rememberPlaybackPosition(player)
    val speed by playbackPrefs.speed.collectAsStateWithLifecycle()
    val skipSeconds by playbackPrefs.skipSeconds.collectAsStateWithLifecycle()
    var showSettings by remember { mutableStateOf(false) }

    val tag: (AnnotationLabel) -> Unit = { label ->
        val positionMs = player.currentPosition.coerceAtLeast(0L)
        vm.addAnnotation(positionMs / 1000f, "", label)
        tagMessage.show(quickTagConfirmation(label, positionMs))
    }

    val video: @Composable (Boolean, Dp?) -> Unit = { isFullscreenVideo, maxHeight ->
        VideoCard(
            player = player,
            positionProvider = positionState::value,
            onSettingsTap = { showSettings = true },
            maxHeight = maxHeight,
            fullscreen = isFullscreenVideo,
            onFullscreenToggle = { onFullscreenChange(!fullscreen) },
            error = playbackError?.let { message ->
                {
                    PlaybackErrorOverlay(
                        message = message,
                        onRetry = {
                            playbackError = null
                            player.setMediaItem(MediaItem.fromUri(entry.uri))
                            player.prepare()
                        },
                    )
                }
            },
        )
    }
    val transport: @Composable () -> Unit = {
        TransportBar(
            player = player,
            prefs = playbackPrefs,
            onSettings = { showSettings = true },
            modifier = Modifier.padding(top = 16.dp),
        )
    }
    // What sits under the transport bar, in order, for both layouts below.
    val analyzeButton: @Composable () -> Unit = {
        analyzeLabel?.let { label ->
            VolleyaButton(
                text = label,
                onClick = onAnalyze,
                variant = VolleyaButtonVariant.Primary,
                modifier = Modifier
                    .courtsideContentWidth()
                    .padding(start = MatchPageGutter, end = MatchPageGutter, top = 16.dp),
            )
        }
    }
    val labelRow: @Composable () -> Unit = {
        ReplayLabelRow(
            labels = labelOptions,
            message = tagMessage.text,
            onTag = tag,
            modifier = Modifier.padding(top = 16.dp),
        )
    }
    val details: @Composable () -> Unit = {
        entry.description?.let { description ->
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .courtsideContentWidth()
                    .padding(start = MatchPageGutter, end = MatchPageGutter, top = 22.dp),
            )
        }
        CoachNotesHeader(
            onAdd = { addDialog = player.currentPosition.coerceAtLeast(0L) / 1000f },
        )
    }
    val notes: LazyListScope.() -> Unit = {
        items(annotations, key = { it.id }) { a ->
            CoachNoteRow(
                annotation = a,
                onClick = { vm.onAnnotationTap(a) },
                onDelete = { pendingDelete = a },
            )
        }
    }

    when {
        fullscreen -> Box(modifier.fillMaxSize().background(Color.Black)) {
            video(true, null)
            TransportBar(
                player = player,
                prefs = playbackPrefs,
                onSettings = { showSettings = true },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
                overVideo = true,
            )
            FullscreenLabels(labels = labelOptions, prefs = playbackPrefs, message = tagMessage.text, onTag = tag)
        }
        // Landscape out of fullscreen: BACK has just left fullscreen and the
        // page is short and wide. The card at the full width would be taller
        // than the whole section, so it is held to the height left over once
        // the transport bar is under it, and everything scrolls as one list,
        // so nothing is pushed under the gesture bar or over the section row.
        orientation == Configuration.ORIENTATION_LANDSCAPE -> BoxWithConstraints(modifier.fillMaxSize()) {
            val cardHeight = (maxHeight - LANDSCAPE_TRANSPORT_ROOM).coerceAtLeast(LANDSCAPE_MIN_CARD)
            LazyColumn(Modifier.fillMaxSize()) {
                item(key = "video") { video(false, cardHeight) }
                item(key = "transport") { transport() }
                item(key = "analyze") { analyzeButton() }
                item(key = "labels") { labelRow() }
                item(key = "details") { details() }
                notes()
            }
        }
        // Portrait: pin the video (capped so portrait videos or compact phones
        // never squeeze notes out) and transport bar, and scroll everything
        // underneath in one LazyColumn so tapping a note seeks the visible video.
        else -> BoxWithConstraints(modifier.fillMaxSize()) {
            val maxVideoHeight = (maxHeight * 0.40f).coerceAtLeast(LANDSCAPE_MIN_CARD)
            Column(Modifier.fillMaxSize()) {
                video(false, maxVideoHeight)
                transport()
                LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    item(key = "analyze") { analyzeButton() }
                    item(key = "labels") { labelRow() }
                    item(key = "details") { details() }
                    notes()
                }
            }
        }
    }

    if (showSettings) {
        PlaybackSettingsSheet(
            skipSeconds = skipSeconds,
            speed = speed,
            onSkipSeconds = playbackPrefs::setSkipSeconds,
            onSpeed = playbackPrefs::setSpeed,
            onDismiss = { showSettings = false },
        )
    }

    addDialog?.let { ts ->
        AddAnnotationSheet(
            labels = labelOptions,
            save = noteSave,
            onDismiss = {
                addDialog = null
                noteSave = NoteSave.Editing
            },
            onConfirm = { body, label ->
                // Into this phone's own store, which has it at once.
                vm.addAnnotation(ts, body, label)
                noteSave = NoteSave.Saved
            },
        )
    }

    pendingDelete?.let { a ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            title = { Text("Delete note?") },
            text = {
                Text(
                    if (a.body.isNotBlank()) "\"${a.body}\""
                    else a.labelName?.takeIf { it.isNotBlank() } ?: "This note",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteAnnotation(a.id)
                    pendingDelete = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun CoachNotesHeader(onAdd: () -> Unit) {
    val fontScale = LocalDensity.current.fontScale
    val addNoteButton: @Composable () -> Unit = {
        VolleyaButton(
            text = MatchPageCopy.ADD_NOTE,
            onClick = onAdd,
            variant = VolleyaButtonVariant.Primary,
            compact = true,
            leadingIcon = Icons.Default.Add,
        )
    }
    BoxWithConstraints(modifier = Modifier.courtsideContentWidth()) {
        val stacked = fontScale >= 1.3f || maxWidth < 340.dp
        if (stacked) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = MatchPageGutter, end = MatchPageGutter, top = 14.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CourtsideHeading(
                    title = "Coach notes",
                    icon = VolleyaIcons.PencilSquare,
                    tint = VolleyaTheme.extended.violet,
                )
                addNoteButton()
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = MatchPageGutter, end = MatchPageGutter, top = 14.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CourtsideHeading(
                    title = "Coach notes",
                    icon = VolleyaIcons.PencilSquare,
                    tint = VolleyaTheme.extended.violet,
                    modifier = Modifier.weight(1f),
                )
                addNoteButton()
            }
        }
    }
    Text(
        text = ANNOTATION_STORAGE_NOTE,
        style = MaterialTheme.typography.bodySmall,
        color = VolleyaTheme.extended.textTertiary,
        modifier = Modifier
            .courtsideContentWidth()
            .padding(horizontal = MatchPageGutter)
            .padding(bottom = 8.dp),
    )
}

@Composable
private fun CoachNoteRow(
    annotation: LocalAnnotation,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .courtsideContentWidth()
            .padding(horizontal = MatchPageGutter, vertical = 4.dp)
            .courtsidePanel(inset = 0.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatTimestamp(annotation.timestampSeconds),
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f), CircleShape)
                .padding(horizontal = 8.dp, vertical = 6.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            annotation.labelName?.takeIf { it.isNotBlank() }?.let { name ->
                LabelBadge(name = name, colorKey = annotation.labelColor)
            }
            if (annotation.body.isNotBlank()) {
                Text(
                    text = annotation.body,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = "Delete note",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
