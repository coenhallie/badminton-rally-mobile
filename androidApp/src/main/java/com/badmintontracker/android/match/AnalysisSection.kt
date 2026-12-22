package com.badmintontracker.android.match

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.badmintontracker.analysis.player.CourtAnalysis
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.player.RallyWindow
import com.badmintontracker.analysis.replay.CourtReplay
import com.badmintontracker.android.localanalysis.BasePositionPanel
import com.badmintontracker.android.localanalysis.ClipCutter
import com.badmintontracker.android.localanalysis.ExercisesPanel
import com.badmintontracker.android.localanalysis.HeatmapPanel
import com.badmintontracker.android.localanalysis.LocalAnalysisRunner
import com.badmintontracker.android.localanalysis.LocalAnalysisState
import com.badmintontracker.android.localanalysis.LocalCourtAnalysis
import com.badmintontracker.android.localanalysis.LocalRallyNotebook
import com.badmintontracker.android.localanalysis.LocalReplaySides
import com.badmintontracker.android.localanalysis.PlayerTrackStore
import com.badmintontracker.android.localanalysis.SkeletonPanel
import com.badmintontracker.android.localanalysis.StandaloneReplay
import com.badmintontracker.android.localanalysis.TrackSource
import com.badmintontracker.android.localanalysis.courtReplay
import com.badmintontracker.android.localanalysis.heatmapSource
import com.badmintontracker.android.ui.components.CourtsideTabs
import com.badmintontracker.android.ui.components.VolleyaButton
import com.badmintontracker.android.ui.components.VolleyaButtonVariant
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.components.courtsidePanel
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.shared.analytics.AnalyticsPanel
import com.badmintontracker.shared.analytics.CourtSideNames
import com.badmintontracker.shared.analytics.availablePanels
import com.badmintontracker.shared.analytics.cloudRallyWindows
import com.badmintontracker.shared.analytics.rallyWindowsFor
import com.badmintontracker.shared.analytics.sideToggleLabel
import com.badmintontracker.shared.exercises.DrillProgressRepository
import com.badmintontracker.shared.invites.PlayerInviteCopy
import com.badmintontracker.shared.local.PlayReview
import com.badmintontracker.shared.local.RallyNotebook
import com.badmintontracker.shared.local.RallyReviews
import com.badmintontracker.shared.local.cloudPoseError
import com.badmintontracker.shared.localvideo.LocalVideoRepository
import com.badmintontracker.shared.matchpage.MatchPageCopy
import com.badmintontracker.shared.model.RallyClip
import com.badmintontracker.shared.prefs.PlaybackPreferenceRepository
import com.badmintontracker.shared.prefs.RacketArmPreferenceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Analysis section: what one analysed match has to show, on the match
 * page's Analysis view.
 *
 * Uses [LocalMatchReview] to coordinate panel selection, focused player / court
 * end, heatmap scope, replay mode, and playback timestamp across panels.
 */
@Composable
fun AnalysisSection(
    analysisId: String,
    localAnalysis: LocalAnalysisRunner,
    localVideos: LocalVideoRepository,
    playbackPrefs: PlaybackPreferenceRepository,
    racketArmPrefs: RacketArmPreferenceRepository,
    drillProgress: DrillProgressRepository,
    rallyReviews: RallyReviews,
    cloudClips: List<RallyClip>,
    /** Who stands at each end (`courtSideNames`); null while the match does not say which end Home was at. */
    sideNames: CourtSideNames?,
    focusedPlayerId: String? = null,
    isDoubles: Boolean = false,
    onLinkPlayer: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** Whether the server holds a cloud pose artifact that can be downloaded on demand. */
    hasCloudPose: Boolean = false,
    /** On-demand downloader storing the cloud pose track into the current account's local store. */
    installCloudPose: (suspend (videoId: String, onProgress: (Float) -> Unit) -> Unit)? = null,
    /** Called once an on-demand cloud pose download succeeds so the match list refreshes its disk probe. */
    onCloudPoseInstalled: () -> Unit = {},
    currentUserId: String? = null,
    otherPartyLabel: String? = null,
    isCoach: Boolean = true,
    onSyncDrills: () -> Unit = {},
) {
    val providedReview = LocalMatchReview.current ?: remember(analysisId, focusedPlayerId) { MatchReview() }
    val review = remember(providedReview, analysisId, focusedPlayerId) {
        providedReview.apply { begin(analysisId, focusedPlayerId) }
    }

    val done = localAnalysis.stateFor(analysisId) as? LocalAnalysisState.Done
    var reloadTick by remember(analysisId) { mutableIntStateOf(0) }
    val stored by produceState(StoredAnalysis(), analysisId, done, reloadTick) {
        value = withContext(Dispatchers.IO) {
            val track = localAnalysis.storedTrack(analysisId)
            StoredAnalysis(
                loaded = true,
                track = track,
                replay = track?.courtReplay(),
                clips = if (done?.clips?.isNotEmpty() == true) emptyList() else localAnalysis.storedClips(analysisId),
                hasSkeleton = localAnalysis.hasStoredSkeleton(analysisId),
            )
        }
    }
    val hasSkeleton = stored.hasSkeleton
    val storedTrack = stored.track
    val resolvedSource = remember(done, storedTrack) { heatmapSource(done, storedTrack) }
    val hasTrack = resolvedSource != null
    val trackedSides = remember(resolvedSource) { resolvedSource?.tracks?.map { it.side }.orEmpty() }

    // On-demand cloud pose download for linked players and second phones.
    var downloadAttempt by remember(analysisId) { mutableIntStateOf(0) }
    var downloading by remember(analysisId) { mutableStateOf(false) }
    var downloadCompleted by remember(analysisId) { mutableStateOf(false) }
    var downloadProgress by remember(analysisId) { mutableFloatStateOf(0f) }
    var downloadError by remember(analysisId) { mutableStateOf<String?>(null) }

    LaunchedEffect(analysisId, stored.loaded, hasTrack, hasCloudPose, downloadAttempt) {
        if (!stored.loaded || !hasCloudPose || installCloudPose == null) return@LaunchedEffect
        // Never replace a device analysis. Refresh a cached cloud file only on request.
        if (hasTrack && (storedTrack?.source != TrackSource.CLOUD || downloadAttempt == 0)) return@LaunchedEffect
        if (downloadError != null || downloadCompleted) return@LaunchedEffect
        downloading = true
        downloadProgress = 0f
        try {
            installCloudPose(analysisId) { p -> downloadProgress = p.coerceIn(0f, 1f) }
            downloading = false
            downloadCompleted = true
            reloadTick++
            onCloudPoseInstalled()
        } catch (ce: CancellationException) {
            downloading = false
            throw ce
        } catch (error: Throwable) {
            downloading = false
            downloadError = cloudPoseError(error)
        }
    }

    val awaitingCloudDownload = hasCloudPose &&
        installCloudPose != null &&
        !hasTrack &&
        downloadError == null &&
        !downloadCompleted

    if (downloading || awaitingCloudDownload) {
        Box(modifier.fillMaxSize().padding(horizontal = MatchPageGutter), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (downloadProgress > 0f) {
                    LinearProgressIndicator(
                        progress = { downloadProgress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Text(
                    text = PlayerInviteCopy.ANALYSIS_DOWNLOADING,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    if (!hasTrack && downloadError != null) {
        Box(modifier.fillMaxSize().padding(horizontal = MatchPageGutter), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier.widthIn(max = 300.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = downloadError.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                VolleyaButton(
                    text = PlayerInviteCopy.ANALYSIS_RETRY,
                    onClick = {
                        downloadError = null
                        downloadCompleted = false
                        downloadAttempt++
                    },
                    variant = VolleyaButtonVariant.Secondary,
                    compact = true,
                )
            }
        }
        return
    }

    if (stored.loaded && !hasTrack && downloadCompleted) {
        Box(modifier.fillMaxSize().padding(horizontal = MatchPageGutter), contentAlignment = Alignment.Center) {
            Text(
                text = "No pose data was found for this match.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        return
    }

    val clips = remember(analysisId, done, stored, cloudClips) {
        rallyWindowsFor(
            preferCloud = storedTrack?.source == TrackSource.CLOUD,
            cloud = cloudRallyWindows(cloudClips, analysisId),
            device = (done?.clips?.takeIf { it.isNotEmpty() } ?: stored.clips)
                .map { RallyWindow(it.index, it.startSeconds, it.endSeconds) },
        )
    }
    val notebook = remember(rallyReviews, currentUserId, analysisId, storedTrack?.source) {
        rallyReviews.forVideo(analysisId, storedTrack?.source == TrackSource.CLOUD)
    }
    var edits by remember(notebook, analysisId) { mutableStateOf(notebook?.playEdits().orEmpty()) }
    var changes by remember(notebook, analysisId) { mutableStateOf(notebook?.endChanges().orEmpty()) }

    val analytics by key(analysisId, stored, done, clips, notebook) {
        produceState<CourtAnalysis?>(null, changes, edits) {
            val source = heatmapSource(done, storedTrack) ?: return@produceState
            if (!stored.loaded) return@produceState
            val marks = changes
            val bounds = edits
            value = withContext(Dispatchers.Default) {
                CourtAnalysis(
                    source.tracks.find { it.side == CourtSide.NEAR }?.track,
                    source.tracks.find { it.side == CourtSide.FAR }?.track,
                    source.fps,
                    stored.replay,
                    clips,
                    storedTrack?.source == TrackSource.CLOUD,
                    marks,
                    bounds,
                )
            }
        }
    }
    val study = analytics
    val windows = study?.windows ?: clips
    val hasBoundedClips = windows.any { it.isBounded }
    val entry = remember(analysisId) { localVideos.get(analysisId) }
    val videoUri = entry?.uri

    if (!stored.loaded || (hasTrack && study == null)) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LinearProgressIndicator() }
        return
    }

    val replay = stored.replay
    val panels = availablePanels(hasTrack, hasBoundedClips, hasSkeleton, videoUri != null, replay != null)
    val playerNames = if (isDoubles) null else sideNames
    val focus = if (isDoubles) null else review.playerId
    val startingSide = review.startingSide(playerNames)
    val originalPlayerSide = AnalysisFocus.side(focusedPlayerId, playerNames)
    val panel = review.panel?.takeIf { it in panels }
        ?: AnalysisFocus.openingPanel(panels, originalPlayerSide, trackedSides)
        ?: panels.first()

    val focusWarning: String? = if (review.byEnd) {
        null
    } else {
        val selectedEnd = !isDoubles && review.end != null
        if (focusedPlayerId == null && focus == null && !selectedEnd) {
            null
        } else {
            when {
                isDoubles -> "Tracking in this doubles match is grouped by court end."
                startingSide == null -> "This recording doesn’t identify the player’s starting end."
                AnalysisFocus.missingPosition(startingSide, trackedSides, panel) ->
                    "No court position was recorded for this player. Only the opposite end was tracked."
                else -> null
            }
        }
    }

    Column(modifier.fillMaxSize()) {
        if (panels.size > 1) {
            CourtsideTabs(
                labels = panels.map { it.label },
                selected = panels.indexOf(panel).coerceAtLeast(0),
                title = MatchPageCopy.ANALYSIS_PANELS,
                onSelect = { review.panel = panels[it] },
                modifier = Modifier
                    .courtsideContentWidth()
                    .padding(start = MatchPageGutter, end = MatchPageGutter, bottom = VolleyaSpacing.rowGap),
            )
        }
        if (focusWarning != null) {
            Column(
                modifier = Modifier
                    .courtsideContentWidth()
                    .padding(horizontal = MatchPageGutter, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = focusWarning,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                VolleyaButton(
                    text = "View match by court end",
                    onClick = {
                        review.byEnd = true
                        review.select(trackedSides.firstOrNull() ?: CourtSide.NEAR, null)
                    },
                    variant = VolleyaButtonVariant.Primary,
                    compact = true,
                )
                if (!isDoubles && startingSide == null && onLinkPlayer != null) {
                    VolleyaButton(
                        text = "Edit player assignments",
                        onClick = onLinkPlayer,
                        variant = VolleyaButtonVariant.Secondary,
                        compact = true,
                    )
                }
            }
            return@Column
        }

        if (focusedPlayerId != null && trackedSides.size == 1 && (panel == AnalyticsPanel.Base || panel == AnalyticsPanel.Drills)) {
            val onlyEnd = trackedSides.first()
            Text(
                text = "Position tracking · ${sideToggleLabel(onlyEnd, playerNames)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .courtsideContentWidth()
                    .padding(start = MatchPageGutter, end = MatchPageGutter, bottom = 8.dp),
            )
        }

        if (panel == AnalyticsPanel.Replay && hasCloudPose && installCloudPose != null &&
            storedTrack?.source == TrackSource.CLOUD && replay?.hasClipTiming == false
        ) {
            Column(Modifier.courtsideContentWidth().padding(horizontal = MatchPageGutter, vertical = 4.dp)) {
                val message = downloadError ?: PlayerInviteCopy.NO_REPLAY_TIMING.takeIf { downloadCompleted }
                if (message != null) {
                    Text(message, style = MaterialTheme.typography.bodySmall)
                }
                VolleyaButton(
                    text = PlayerInviteCopy.REFRESH_REPLAY,
                    onClick = {
                        downloadError = null
                        downloadCompleted = false
                        downloadAttempt++
                    },
                    variant = VolleyaButtonVariant.Secondary,
                    compact = true,
                )
            }
        }

        CompositionLocalProvider(
            LocalMatchReview provides review,
            LocalFocusedAnalysisPlayer provides focus,
            LocalReplaySides provides playerNames,
            LocalCourtAnalysis provides study,
            LocalRallyNotebook provides notebook,
        ) {
            when (panel) {
                AnalyticsPanel.Heatmap -> HeatmapPanel(
                    entryId = analysisId,
                    runner = localAnalysis,
                    windows = windows,
                    sideNames = playerNames,
                    usePreloadedTrack = true,
                    preloadedTrackLoaded = stored.loaded,
                    preloadedTrack = storedTrack,
                    study = study,
                    footer = if (study != null && notebook != null) {
                        {
                            PlayReviewButton(
                                study = study,
                                notebook = notebook,
                                replay = replay,
                                isCoach = isCoach,
                                onSaved = { edits = notebook.playEdits() },
                            )
                        }
                    } else {
                        null
                    },
                )
                AnalyticsPanel.Base -> BasePositionPanel(
                    onSwitch = { index ->
                        if (study != null) {
                            changes = study.toggled(index)
                            notebook?.saveChanges(changes)
                        }
                    },
                    onReview = { time ->
                        review.remember(time, analysisId)
                        review.panel = AnalyticsPanel.Replay
                    },
                    entryId = analysisId,
                    runner = localAnalysis,
                    windows = windows,
                    sideNames = playerNames,
                    usePreloadedTrack = true,
                    preloadedTrackLoaded = stored.loaded,
                    preloadedTrack = storedTrack,
                    study = study,
                )
                AnalyticsPanel.Replay -> if (replay != null) {
                    if (hasSkeleton) {
                        SkeletonPanel(
                            entryId = analysisId,
                            videoUri = videoUri,
                            runner = localAnalysis,
                            prefs = playbackPrefs,
                            racketArmPrefs = racketArmPrefs,
                            sideNames = playerNames,
                            replay = replay,
                            replaySource = storedTrack?.source,
                            initialTime = review.seconds,
                        )
                    } else {
                        StandaloneReplay(
                            replay = replay,
                            initialTime = review.seconds,
                            videoId = analysisId,
                        )
                    }
                }
                AnalyticsPanel.Skeleton -> SkeletonPanel(
                    entryId = analysisId,
                    videoUri = videoUri,
                    runner = localAnalysis,
                    prefs = playbackPrefs,
                    racketArmPrefs = racketArmPrefs,
                    sideNames = playerNames,
                    initialTime = review.seconds,
                )
                AnalyticsPanel.Drills -> ExercisesPanel(
                    entryId = analysisId,
                    runner = localAnalysis,
                    windows = windows,
                    sideNames = playerNames,
                    drillProgress = drillProgress,
                    isDoubles = isDoubles,
                    onLinkPlayer = onLinkPlayer,
                    usePreloadedTrack = true,
                    preloadedTrackLoaded = stored.loaded,
                    preloadedTrack = storedTrack,
                    study = study,
                    currentUserId = currentUserId,
                    otherPartyLabel = otherPartyLabel,
                    isCoach = isCoach,
                    onSyncDrills = onSyncDrills,
                )
            }
        }
    }
}

@Composable
private fun PlayReviewButton(
    study: CourtAnalysis,
    notebook: RallyNotebook,
    replay: CourtReplay?,
    isCoach: Boolean,
    onSaved: () -> Unit,
) {
    var version by remember { mutableIntStateOf(0) }
    val review by key(study, notebook, replay, isCoach, version) {
        produceState<PlayReview?>(null) {
            value = withContext(Dispatchers.Default) { PlayReview(study, notebook, replay, isCoach) }
        }
    }
    review?.takeIf { it.choices.isNotEmpty() || it.unmatched.isNotEmpty() }?.let { editor ->
        var open by remember(editor) { mutableStateOf(false) }
        val count = editor.unmatched.size
        val label = if (count > 0) "${editor.title} · $count unmatched" else editor.title
        Row(
            modifier = Modifier
                .courtsideContentWidth()
                .padding(horizontal = MatchPageGutter, vertical = 12.dp)
                .courtsidePanel(inset = 0.dp)
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) { open = true }
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = VolleyaIcons.Sliders,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = VolleyaIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
        }
        if (open) {
            PlayReviewDialog(
                review = editor,
                close = { open = false },
                saved = {
                    open = false
                    version++
                    onSaved()
                },
            )
        }
    }
}

private data class StoredAnalysis(
    val loaded: Boolean = false,
    val track: PlayerTrackStore.Stored? = null,
    val replay: CourtReplay? = null,
    val clips: List<ClipCutter.Clip> = emptyList(),
    val hasSkeleton: Boolean = false,
)
