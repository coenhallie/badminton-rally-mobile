package com.badmintontracker.android.localanalysis

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.badmintontracker.analysis.geometry.Matrix3x3
import com.badmintontracker.analysis.geometry.homography
import com.badmintontracker.analysis.geometry.maxResidualM
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.player.MetricKind
import com.badmintontracker.analysis.player.NearPlayerSelector
import com.badmintontracker.analysis.player.PlayerPose
import com.badmintontracker.analysis.player.nearestPose
import com.badmintontracker.analysis.player.poseCourtFit
import com.badmintontracker.analysis.player.poseMetrics
import com.badmintontracker.analysis.player.poseToleranceS
import com.badmintontracker.analysis.replay.CourtReplay
import com.badmintontracker.android.clipdetail.PlaybackSettingsSheet
import com.badmintontracker.android.clipdetail.TransportBar
import com.badmintontracker.android.clipdetail.VideoCard
import com.badmintontracker.android.clipdetail.rememberPlaybackPosition
import com.badmintontracker.android.clipdetail.seekFrames
import com.badmintontracker.android.match.AnalysisFocus
import com.badmintontracker.android.match.LocalFocusedAnalysisPlayer
import com.badmintontracker.android.match.LocalMatchReview
import com.badmintontracker.android.match.ReplayDisplay
import com.badmintontracker.android.ui.components.CourtsideMaxCourtWidth
import com.badmintontracker.android.ui.components.CourtsideMenu
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.components.courtsideWindowSize
import com.badmintontracker.android.ui.components.frameExactPlayer
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.android.ui.theme.VolleyaTypeExtras
import com.badmintontracker.shared.analytics.CourtSideNames
import com.badmintontracker.shared.analytics.profileArm
import com.badmintontracker.shared.local.CourtFit
import com.badmintontracker.shared.local.MetricSample
import com.badmintontracker.shared.local.courtWarning
import com.badmintontracker.shared.local.metricLabel
import com.badmintontracker.shared.local.skeletonDetail
import com.badmintontracker.shared.local.skeletonFooter
import com.badmintontracker.shared.local.visibleKinds
import com.badmintontracker.shared.prefs.PlaybackPreferenceRepository
import com.badmintontracker.shared.prefs.RacketArmPreferenceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The page gutter the mock lays every card in. */
private val GUTTER = VolleyaSpacing.page

/** Whether the stored skeleton has been read from disk yet. */
private sealed interface SkeletonLoad {
    data object Loading : SkeletonLoad
    data class Loaded(
        val stored: SkeletonStore.Stored?,
        val source: String?,
        /**
         * The resolved court fit from the file's marks; non-null only when
         * [courtFit] is OK. It fits the marking frame: a pose is measured
         * through [poseCourtFit], which carries it through that pose's camera.
         */
        val homography: Matrix3x3?,
        val courtFit: CourtFit,
        /**
         * One entry per pose, in pose order, for the graph - per side, because
         * a cloud analysis carries both players and the graph belongs to
         * whichever one the toggle is showing.
         */
        val seriesBySide: Map<CourtSide, List<MetricSample>>,
    ) : SkeletonLoad
}

/**
 * The near player's skeleton over the video it was measured on.
 *
 * Two things have to exist: the poses a run kept (only when the skeleton
 * metric was ticked) and the file that run decoded. Either missing is said in
 * one line rather than drawn around, because a skeleton over the wrong frames
 * looks like tracking that is broken, and a coach cannot tell that from
 * tracking that is bad.
 *
 * Under the video sit the transport, the strip and the graph: one tile per
 * measurement of the frame on screen, and the selected tile's kind drawn on
 * the skeleton as an arc and plotted over the two seconds either side of the
 * playhead. Nothing here is stored - every number is computed from the poses
 * in the file at view time, so a metric added later needs no re-run, and the
 * two court-plane tiles appear only when the file carries marks that fit.
 */
@Composable
fun SkeletonPanel(
    entryId: String,
    videoUri: String?,
    runner: LocalAnalysisRunner,
    prefs: PlaybackPreferenceRepository,
    racketArmPrefs: RacketArmPreferenceRepository,
    /** Who stands at each end, for the Near | Far toggle and a profile's playing hand; null while the match does not say. */
    sideNames: CourtSideNames?,
    modifier: Modifier = Modifier,
    replay: CourtReplay? = null,
    replaySource: TrackSource? = null,
    initialTime: Double? = null,
) {
    // SkeletonStore.load parses the whole file, and its own KDoc prices a
    // 30-minute match at 11MB of poses - reading and decoding that on the
    // composition thread would jank the screen open. Loaded off the main
    // thread instead, with a one-line placeholder while it runs.
    // The metrics for every pose are computed here too, off the main thread
    // and once per file: the graph needs the whole series, and a court fit
    // whose marks miss by more than the selector's own gate is dropped rather
    // than turned into a stance in metres that is metres wrong.
    val load by produceState<SkeletonLoad>(
        initialValue = SkeletonLoad.Loading,
        key1 = entryId,
        key2 = replaySource,
        key3 = videoUri,
    ) {
        value = withContext(Dispatchers.IO) {
            val source = videoUri?.let { runner.analysedSource(entryId, it) }
            val stored = runner.storedSkeleton(entryId, replaySource)
            val marks = stored?.marks
            val homography = marks?.let { m ->
                m.homography()?.takeIf { h ->
                    val residual = m.maxResidualM(h)
                    residual != null && residual <= NearPlayerSelector.MAX_COURT_RESIDUAL_M
                }
            }
            val courtFit = when {
                marks == null -> CourtFit.NONE
                homography == null -> CourtFit.BAD
                else -> CourtFit.OK
            }
            // Per side, and here rather than on selection: the metrics for a
            // 30-minute match are the expensive part of this read, and moving
            // them to the toggle would put them on the thread drawing the frame.
            // Each pose through its own frame's fit: the gate above judged the
            // marks on the frame they were placed on, and a pose from a frame
            // the camera had moved in reaches the court through its camera.
            val seriesBySide = stored?.tracks.orEmpty().associate { track ->
                track.side to track.poses.map {
                    MetricSample(
                        it.timestamp,
                        poseMetrics(
                            it.keypoints, it.confidence, poseCourtFit(homography, it), side = track.side,
                        ),
                    )
                }
            }
            SkeletonLoad.Loaded(stored, source, homography, courtFit, seriesBySide)
        }
    }

    val loaded = load as? SkeletonLoad.Loaded
    if (replay != null && loaded != null && (loaded.source == null || loaded.stored == null)) {
        StandaloneReplay(replay, loaded.stored, initialTime, videoId = entryId)
        return
    }
    Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        when (val l = load) {
            SkeletonLoad.Loading -> PanelMessage(if (replay == null) "Loading skeleton" else "Loading replay")
            is SkeletonLoad.Loaded -> when {
                l.stored == null -> PanelMessage(
                    "No skeleton was kept for this video. Run the analysis again with " +
                        "\"Skeleton playback\" ticked.",
                )
                l.source == null -> PanelMessage(
                    "The video this skeleton was measured on is no longer on this phone.",
                )
                l.stored.tracks.none { it.poses.isNotEmpty() } -> PanelMessage(
                    "No skeleton was kept for this video. Run the analysis again with " +
                        "\"Skeleton playback\" ticked.",
                )
                else -> {
                    val drawable = l.stored.tracks.filter { it.poses.isNotEmpty() }
                    val posesBySide = remember(drawable) { drawable.associate { it.side to it.poses } }
                    val sides = remember(drawable) { drawable.map { it.side } }
                    SkeletonPlayer(
                        initialTime = initialTime,
                        replay = replay,
                        source = l.source,
                        stored = l.stored,
                        posesBySide = posesBySide,
                        sides = sides,
                        homography = l.homography,
                        courtFit = l.courtFit,
                        seriesBySide = l.seriesBySide,
                        prefs = prefs,
                        racketArmPrefs = racketArmPrefs,
                        sideNames = sideNames,
                        entryId = entryId,
                    )
                }
            }
        }
    }
}

/** One line in the gutter, for a panel that has nothing to draw and says why. */
@Composable
internal fun PanelMessage(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .courtsideContentWidth()
            .padding(horizontal = GUTTER, vertical = 16.dp),
    )
}

/**
 * The player, the overlay, and the loop that keeps them on the same frame.
 *
 * The card takes the video's own stored aspect ratio, so the player fills it
 * edge to edge and the overlay's letterbox arithmetic reduces to the
 * identity. The position comes from [rememberPlaybackPosition], read once per
 * display frame so the joints move with the frame.
 */
@Composable
private fun SkeletonPlayer(
    initialTime: Double?,
    replay: CourtReplay?,
    source: String,
    stored: SkeletonStore.Stored,
    posesBySide: Map<CourtSide, List<PlayerPose>>,
    sides: List<CourtSide>,
    homography: Matrix3x3?,
    courtFit: CourtFit,
    seriesBySide: Map<CourtSide, List<MetricSample>>,
    prefs: PlaybackPreferenceRepository,
    racketArmPrefs: RacketArmPreferenceRepository,
    sideNames: CourtSideNames?,
    entryId: String,
) {
    if (stored.videoWidth <= 0 || stored.videoHeight <= 0) {
        // Guards aspectRatio() below, which throws on a non-positive ratio.
        // A stored size this broken is another "this skeleton cannot be
        // shown" case, not a crash.
        PanelMessage("This skeleton's stored video size is invalid. Run the analysis again to rebuild it.")
        return
    }

    val review = LocalMatchReview.current
    val focusedPlayerId = LocalFocusedAnalysisPlayer.current
    val study = LocalCourtAnalysis.current

    val context = LocalContext.current
    val player = remember(entryId) { frameExactPlayer(context) }
    var playbackError by remember(entryId) { mutableStateOf<String?>(null) }
    val latestReview by rememberUpdatedState(review)
    val latestPlaybackError by rememberUpdatedState(playbackError)
    DisposableEffect(player) {
        // Mirrors MatchVideoSection: the analysed file can be moved or
        // deleted behind us, and without a listener the player just
        // freezes silently instead of saying so.
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                playbackError = "Couldn't play the analyzed video. Run the analysis again to rebuild it."
            }
        }
        player.addListener(listener)
        onDispose {
            if (latestPlaybackError == null) {
                val seconds = player.currentPosition.coerceAtLeast(0L) / 1000.0
                latestReview?.remember(seconds, entryId)
            }
            player.removeListener(listener)
            player.release()
        }
    }
    LifecycleStartEffect(player) {
        onStopOrDispose { player.pause() }
    }
    LaunchedEffect(player, source) {
        player.setMediaItem(MediaItem.fromUri(source))
        val startTime = initialTime ?: replay?.openingTime
        if (startTime != null && startTime.isFinite() && startTime >= 0.0) {
            player.seekTo(kotlin.math.ceil(startTime * 1000.0).toLong())
        }
        player.prepare()
        player.playWhenReady = false
    }

    val positionState = rememberPlaybackPosition(player)
    val tolerance = remember(stored.fps) { poseToleranceS(stored.fps) }
    val currentNames by remember(positionState, study, sideNames) {
        derivedStateOf { sideNames?.atTime(study, positionState.value.positionMs / 1000.0) }
    }

    // Held by side rather than by index so a reload cannot silently swap sides.
    var localSide by rememberSaveable(entryId) { mutableStateOf(CourtSide.NEAR) }
    val following = focusedPlayerId != null || review?.end != null
    val resolvedSideState = remember(focusedPlayerId, review?.end, localSide, sides, study, positionState, currentNames) {
        derivedStateOf {
            when {
                focusedPlayerId != null -> AnalysisFocus.side(focusedPlayerId, currentNames)
                review?.end != null -> {
                    val end = review.end!!
                    if (study?.reversedAt(positionState.value.positionMs / 1000.0) == true) {
                        if (end == CourtSide.NEAR) CourtSide.FAR else CourtSide.NEAR
                    } else {
                        end
                    }
                }
                localSide in sides -> localSide
                else -> sides.firstOrNull() ?: CourtSide.NEAR
            }
        }
    }
    val resolvedSide = resolvedSideState.value
    val missingPlayerPose = following && (resolvedSide == null || resolvedSide !in sides)
    val shownSide = resolvedSide ?: sides.firstOrNull() ?: CourtSide.NEAR
    val poses = if (missingPlayerPose) emptyList() else posesBySide[shownSide].orEmpty()
    val series = if (missingPlayerPose) emptyList() else seriesBySide[shownSide].orEmpty()

    val poseState = remember(poses, tolerance, positionState) {
        derivedStateOf {
            nearestPose(poses, positionState.value.positionMs / 1000.0, tolerance)
        }
    }

    val hasCourt = homography != null
    // The shown player's profile hand wins over the per-video choice: it is the
    // one answer for that person on every video, and the pills that would
    // contradict it are not drawn. The per-video choice is kept untouched, so a
    // side with no profile hand (or a match with no profile) still reads it.
    val profileArm = profileArm(shownSide, currentNames)
    var videoRacketArm by remember(entryId) { mutableStateOf(racketArmPrefs.racketArm(entryId)) }
    val racketArm = profileArm ?: videoRacketArm
    var chosen by rememberSaveable(entryId) {
        mutableStateOf(if (hasCourt) MetricKind.STANCE else MetricKind.ELBOW_RIGHT)
    }
    val visible = visibleKinds(hasCourt, racketArm, shownSide)
    // The coach's choice held to the tiles on screen: the racket-arm control can
    // hide the chosen kind, and the graph and the arc must never show a kind with
    // no tile. Derived, not written back, so composition stays a read; the choice
    // itself is kept, so putting the arm back brings the tile back selected.
    val selected = if (chosen in visible) chosen else visible.first()
    val metricsState = remember(poseState, homography, shownSide) {
        derivedStateOf {
            poseState.value?.let { poseMetrics(it.keypoints, it.confidence, poseCourtFit(homography, it), side = shownSide) }
        }
    }
    val expanded by prefs.metricsExpanded.collectAsStateWithLifecycle()
    val speed by prefs.speed.collectAsStateWithLifecycle()
    val skipSeconds by prefs.skipSeconds.collectAsStateWithLifecycle()
    var showSettings by remember { mutableStateOf(false) }

    var localMode by remember(entryId, replay) {
        mutableStateOf(if (replay != null) ReplayDisplay.COURT else ReplayDisplay.SKELETON)
    }
    val mode = if (replay != null && review != null) review.mode else localMode
    val scene = replayScene(stored)
    val positionSeconds = remember(positionState) { { positionState.value.positionMs / 1000.0 } }
    val windowHeight = courtsideWindowSize().height
    val maxMediaHeight = (windowHeight * 0.52f).coerceAtLeast(200.dp)
    val combinedCourtMaxHeight = minOf(260.dp, (windowHeight * 0.36f).coerceAtLeast(150.dp))
    val videoRatio = (stored.videoWidth.toFloat() / stored.videoHeight.toFloat()).coerceAtLeast(1f)
    val topCardMaxWidth = when {
        replay != null && mode == ReplayDisplay.COMBINED ->
            minOf(CourtsideMaxCourtWidth, combinedCourtMaxHeight * 1.25f)
        replay != null && mode == ReplayDisplay.COURT ->
            minOf(CourtsideMaxCourtWidth, maxMediaHeight)
        else ->
            minOf(CourtsideMaxCourtWidth, maxMediaHeight * videoRatio)
    }

    Box(Modifier.courtsideContentWidth(maxWidth = CourtsideMaxCourtWidth + GUTTER * 2)) {
        Column(Modifier.fillMaxWidth()) {
            if (replay != null && mode == ReplayDisplay.COMBINED) {
                ReplayCourt(
                    scene = scene,
                    replay = replay,
                    positionSeconds = positionSeconds,
                    modifier = Modifier
                        .padding(horizontal = GUTTER)
                        .padding(bottom = 8.dp)
                        .fillMaxWidth()
                        .wrapContentWidth()
                        .widthIn(max = CourtsideMaxCourtWidth)
                        .heightIn(min = 150.dp, max = combinedCourtMaxHeight)
                        .aspectRatio(1.25f)
                        .clip(RoundedCornerShape(16.dp)),
                )
            }
            val error = playbackError
            if (error != null) {
                // In place of the video card: the overlay is inside it and so never
                // draws when this branch runs instead. The transport stays -
                // seeking or pausing an errored ExoPlayer is a no-op, not a crash -
                // but everything under it is skipped explicitly, since it is all
                // about a frame that is not on screen.
                PanelMessage(error)
            } else {
                VideoCard(
                    player = player,
                    positionProvider = positionState::value,
                    onSettingsTap = { showSettings = true },
                    maxHeight = maxMediaHeight,
                    aspectRatio = if (mode == ReplayDisplay.COURT && replay != null) {
                        1f
                    } else {
                        stored.videoWidth.toFloat() / stored.videoHeight.toFloat()
                    },
                    overlay = {
                        when {
                            mode == ReplayDisplay.COURT && replay != null ->
                                ReplayCourt(scene, replay, positionSeconds, Modifier.fillMaxSize())
                            mode == ReplayDisplay.COMBINED && replay != null ->
                                // Overlay the source image, never the projected 3D path.
                                Canvas(Modifier.fillMaxSize()) {
                                    val mark = replay.videoShuttle(positionSeconds()) ?: return@Canvas
                                    val centre = Offset(size.width * mark.x.toFloat(), size.height * mark.y.toFloat())
                                    drawCircle(
                                        Color.Black.copy(alpha = .65f),
                                        9.dp.toPx(),
                                        centre,
                                        style = Stroke(3.5.dp.toPx()),
                                    )
                                    drawCircle(Color(0xffffdc66), 9.dp.toPx(), centre, style = Stroke(2.dp.toPx()))
                                }
                            mode == ReplayDisplay.SKELETON ->
                                SkeletonOverlay(
                                    poseProvider = poseState::value,
                                    videoWidth = stored.videoWidth,
                                    videoHeight = stored.videoHeight,
                                    modifier = Modifier.fillMaxSize(),
                                    highlight = selected.highlight(),
                                )
                            // ReplayDisplay.VIDEO renders the clean video without overlays.
                        }
                    },
                )
            }
        }
        if (replay != null) {
            // Inset symmetrically by 56dp inside the card width so the mode capsule
            // can never collide with ReplayCourt's top-left rotate button or VideoCard's
            // top-right settings button at any screen width or font scale.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = GUTTER)
                    .widthIn(max = topCardMaxWidth)
                    .fillMaxWidth()
                    .padding(start = 56.dp, end = 56.dp, top = 4.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                CourtsideMenu(
                    options = ReplayDisplay.entries,
                    selected = mode,
                    name = "Replay view",
                    title = { it.title },
                    onSelect = { next ->
                        if (review != null) review.mode = next else localMode = next
                    },
                ) {
                    Box(
                        modifier = Modifier.heightIn(min = 44.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF171721).copy(alpha = 0.94f), CircleShape)
                                .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = mode.title,
                                style = VolleyaTypeExtras.tab,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(
                                imageVector = VolleyaIcons.ChevronDown,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    TransportBar(
        player = player,
        prefs = prefs,
        onSettings = { showSettings = true },
        modifier = Modifier.courtsideContentWidth().padding(top = 16.dp),
        stepFrame = { delta ->
            if (replay?.hasSourceTimes == true) {
                val time = replay.stepTime(player.currentPosition / 1000.0, delta)
                player.seekTo(kotlin.math.ceil(time * 1000).toLong())
            } else player.seekFrames(delta)
        },
    )
    if (showSettings) {
        PlaybackSettingsSheet(
            skipSeconds = skipSeconds,
            speed = speed,
            onSkipSeconds = prefs::setSkipSeconds,
            onSpeed = prefs::setSpeed,
            onDismiss = { showSettings = false },
        )
    }
    if (replay != null && mode != ReplayDisplay.SKELETON) {
        ReplayStatus(replay, positionSeconds) {
            player.pause()
            player.seekTo(kotlin.math.ceil(it * 1000).toLong())
        }
    } else if (playbackError == null && mode == ReplayDisplay.SKELETON) {
        if (missingPlayerPose) {
            PanelMessage("No pose measurements for this player at this end.")
        } else {
            // The frame is the one fact read per frame. The speed used to sit opposite
            // it; it is read out in the transport row now, on every player, and saying
            // it twice a few lines apart would be noise.
            SkeletonFooterText(
                poseProvider = poseState::value,
                modifier = Modifier.courtsideContentWidth().padding(start = GUTTER, end = GUTTER, top = 22.dp),
            )
            // With the strip rather than above it, so one row of controls does not
            // become two. Absent entirely on a device run, which only ever has the
            // near player.
            if (sides.size > 1) {
                SideToggle(
                    sides = sides,
                    selected = shownSide,
                    onSelect = { next ->
                        if (review != null) {
                            val reversed = study?.reversedAt(positionState.value.positionMs / 1000.0) == true
                            val starting = if (reversed) {
                                if (next == CourtSide.NEAR) CourtSide.FAR else CourtSide.NEAR
                            } else {
                                next
                            }
                            review.select(starting, sideNames)
                        } else {
                            localSide = next
                        }
                    },
                    names = currentNames,
                    modifier = Modifier.courtsideContentWidth().padding(horizontal = GUTTER, vertical = 8.dp),
                )
            }
            MetricsStrip(
                metricsProvider = metricsState::value,
                side = shownSide,
                hasCourt = hasCourt,
                racketArm = racketArm,
                onRacketArm = { arm ->
                    videoRacketArm = arm
                    racketArmPrefs.setRacketArm(entryId, arm)
                },
                racketArmFromProfile = profileArm != null,
                selected = selected,
                onSelect = { chosen = it },
                expanded = expanded,
                onExpanded = prefs::setMetricsExpanded,
                detail = skeletonDetail(poses.size, courtFit),
                modifier = Modifier.padding(top = 10.dp),
            )
            MetricGraph(
                series = series,
                kind = selected,
                label = metricLabel(selected, racketArm),
                positionSeconds = { positionState.value.positionMs / 1000.0 },
                fps = stored.fps,
                durationSeconds = {
                    val durationMs = positionState.value.durationMs
                    if (durationMs > 0) durationMs / 1000.0 else Double.POSITIVE_INFINITY
                },
                onSeek = { seconds ->
                    if (player.isPlaying) player.pause()
                    player.seekTo(
                        (seconds * 1000).toLong()
                            .coerceIn(0L, player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE),
                    )
                },
                modifier = Modifier.padding(top = 8.dp),
            )
            // A court warning is shown here, not only in the expanded detail: a
            // coach looking for the Stance tile should not have to open the grid
            // to learn why it is not there.
            courtWarning(courtFit)?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = VolleyaTheme.extended.textTertiary,
                    modifier = Modifier.courtsideContentWidth().padding(horizontal = GUTTER, vertical = 12.dp),
                )
            }
            Spacer(Modifier.height(GUTTER))
        }
    }
}

/** Leaf frame readout so only this line recomposes when the nearest pose changes. */
@Composable
private fun SkeletonFooterText(
    poseProvider: () -> PlayerPose?,
    modifier: Modifier = Modifier,
) {
    Text(
        skeletonFooter(poseProvider()?.frame),
        style = MaterialTheme.typography.bodySmall,
        color = VolleyaTheme.extended.textTertiary,
        modifier = modifier,
    )
}
