package com.badmintontracker.android.clipdetail

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.badmintontracker.android.localanalysis.BackgroundWorkAction
import com.badmintontracker.android.ui.components.FullscreenEffect
import com.badmintontracker.android.ui.components.VolleyaButton
import com.badmintontracker.android.ui.components.VolleyaButtonVariant
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.components.courtsideWindowSize
import com.badmintontracker.android.ui.components.frameExactPlayer
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaVideoOverlay
import com.badmintontracker.shared.model.AnnotationLabel
import com.badmintontracker.shared.model.RallyAnnotation
import com.badmintontracker.shared.prefs.PlaybackPreferenceRepository

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipDetailScreen(
    vm: ClipDetailViewModel,
    playbackPrefs: PlaybackPreferenceRepository,
    onBack: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val orientation = LocalConfiguration.current.orientation
    val windowSize = courtsideWindowSize()
    val isLandscape = windowSize.width > windowSize.height
    val player = remember { frameExactPlayer(ctx) }
    val snackbar = remember { SnackbarHostState() }
    // Saveable, like the sheet's own text: the app can be ended in the background.
    var addDialog by rememberSaveable { mutableStateOf<Float?>(null) }
    var pendingDelete by remember { mutableStateOf<RallyAnnotation?>(null) }
    var isFullscreen by remember { mutableStateOf(false) }

    BackHandler(enabled = isFullscreen) { isFullscreen = false }

    FullscreenEffect(isFullscreen)

    LaunchedEffect(orientation) {
        isFullscreen = (orientation == Configuration.ORIENTATION_LANDSCAPE)
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { vm.onPlayerError() }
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

    LaunchedEffect(state.signedClipUrl) {
        val url = state.signedClipUrl ?: return@LaunchedEffect
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.playWhenReady = false
    }

    LaunchedEffect(Unit) {
        vm.seekTo.collect { ms -> player.seekTo(ms) }
    }

    val tagMessage = rememberQuickTagMessage()

    // In fullscreen the snackbar host is underneath an opaque box, so a failure
    // there is said in the label window instead - the only surface on screen.
    LaunchedEffect(state.actionError) {
        val msg = state.actionError ?: return@LaunchedEffect
        if (isFullscreen) tagMessage.show(msg) else snackbar.showSnackbar(msg)
        vm.clearActionError()
    }

    val positionState = rememberPlaybackPosition(player)
    val speed by playbackPrefs.speed.collectAsStateWithLifecycle()
    val skipSeconds by playbackPrefs.skipSeconds.collectAsStateWithLifecycle()
    var showSettings by remember { mutableStateOf(false) }
    val canAddNote = state.clip != null && state.isOwner
    val addNote: (() -> Unit)? = if (canAddNote) ({ addDialog = player.currentPosition.coerceAtLeast(0L) / 1000f }) else null
    // Tagging is the owner's, like the "+" beside the notes: a viewer of a shared
    // match gets no chips rather than chips that do nothing.
    val tagLabels = if (canAddNote) state.labels else emptyList()
    val tag: (AnnotationLabel) -> Unit = { label ->
        val positionMs = player.currentPosition.coerceAtLeast(0L)
        vm.addAnnotation(positionMs / 1000f, "", label)
        tagMessage.show(quickTagConfirmation(label, positionMs))
    }

    val video: @Composable (Boolean, Dp?) -> Unit = { fullscreen, maxHeight ->
        VideoCard(
            player = player,
            positionProvider = positionState::value,
            onSettingsTap = { showSettings = true },
            maxHeight = maxHeight,
            fullscreen = fullscreen,
            onFullscreenToggle = { isFullscreen = !isFullscreen },
            error = state.error?.let { message ->
                {
                    PlaybackErrorOverlay(message = message, onRetry = vm::onManualRetry)
                }
            },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (!isFullscreen) {
                TopAppBar(
                    title = {},
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    // Only on the non-fullscreen bar: fullscreen playback is
                    // deliberately chrome-free.
                    actions = { BackgroundWorkAction() },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val notesContent: LazyListScope.() -> Unit = {
            if (!isFullscreen) {
                item(key = "labels") {
                    ReplayLabelRow(
                        labels = tagLabels,
                        message = tagMessage.text,
                        onTag = tag,
                        modifier = Modifier
                            .courtsideContentWidth()
                            .padding(top = 16.dp),
                    )
                }
                item(key = "notes_header") {
                    NotesHeader(
                        caption = state.displayTitle?.takeIf { it.isNotBlank() } ?: "Notes",
                        onAdd = addNote,
                        modifier = Modifier
                            .courtsideContentWidth()
                            .padding(top = 16.dp, bottom = 8.dp),
                    )
                }
            }

            when {
                state.isLoading -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                state.annotations.isEmpty() -> item(key = "empty") {
                    Text(
                        "No notes on this clip.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .courtsideContentWidth()
                            .padding(horizontal = VolleyaSpacing.page, vertical = 8.dp),
                    )
                }
                else -> items(state.annotations, key = { it.id }) { a ->
                    AnnotationRow(
                        timestampSeconds = a.timestampSeconds,
                        body = a.body,
                        labelName = a.labelName,
                        labelColor = a.labelColor,
                        onClick = { vm.onAnnotationTap(a) },
                        onDelete = if (state.isOwner) ({ pendingDelete = a }) else null,
                    )
                }
            }
        }

        BoxWithConstraints(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (isLandscape && !isFullscreen) {
                // Non-fullscreen landscape: keep the whole view in one scrolling list so
                // notes remain reachable instead of being starved beneath the video.
                val cardHeight = (maxHeight - LANDSCAPE_TRANSPORT_ROOM).coerceAtLeast(MIN_VIDEO_HEIGHT)
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item(key = "video") {
                        video(false, cardHeight)
                    }
                    item(key = "transport") {
                        TransportBar(
                            player = player,
                            prefs = playbackPrefs,
                            onSettings = { showSettings = true },
                            modifier = Modifier
                                .courtsideContentWidth()
                                .padding(top = 6.dp),
                        )
                    }
                    notesContent()
                }
            } else {
                val portraitMaxVideoHeight = (maxHeight * 0.40f).coerceAtLeast(MIN_VIDEO_HEIGHT)
                Column(modifier = Modifier.fillMaxSize()) {
                    if (!isFullscreen) {
                        video(false, portraitMaxVideoHeight)
                        TransportBar(
                            player = player,
                            prefs = playbackPrefs,
                            onSettings = { showSettings = true },
                            modifier = Modifier
                                .courtsideContentWidth()
                                .padding(top = 6.dp),
                        )
                    }

                    LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        notesContent()
                    }
                }
            }
        }
    }

    if (isFullscreen) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            video(true, null)
            TransportBar(
                player = player,
                prefs = playbackPrefs,
                onSettings = { showSettings = true },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
                overVideo = true,
            )
            FullscreenLabels(labels = tagLabels, prefs = playbackPrefs, message = tagMessage.text, onTag = tag)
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

    // Not before the clip is back: restored with the app, the sheet would be over
    // a clip there is nothing to save to yet.
    addDialog?.takeIf { canAddNote }?.let { ts ->
        AddAnnotationSheet(
            labels = state.labels,
            save = state.noteSave,
            onDismiss = {
                addDialog = null
                vm.closeNote()
            },
            onConfirm = { body, label -> vm.saveNote(ts, body, label) },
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

/**
 * What the card shows in place of the frame when playback failed: the
 * message, and a retry. Over the card rather than instead of it, so the
 * transport under it stays where it was.
 */
@Composable
internal fun PlaybackErrorOverlay(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f)).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = VolleyaVideoOverlay.text,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        VolleyaButton(text = "Retry", onClick = onRetry, variant = VolleyaButtonVariant.Primary, compact = true)
    }
}

private val LANDSCAPE_TRANSPORT_ROOM = 104.dp
private val MIN_VIDEO_HEIGHT = 140.dp
