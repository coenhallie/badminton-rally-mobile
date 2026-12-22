package com.badmintontracker.android.clipdetail

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.android.ui.theme.VolleyaVideoOverlay
import com.badmintontracker.shared.playback.SkipMath
import com.badmintontracker.shared.playback.TransportRowLayout
import com.badmintontracker.shared.playback.TransportRowMetrics
import com.badmintontracker.shared.prefs.PlaybackOptions
import com.badmintontracker.shared.prefs.PlaybackPreferenceRepository

/**
 * Every player's transport, in one centred row when space permits: a
 * skip-back pill, a frame-back circle, the accent play circle, a
 * frame-forward circle, a skip-forward pill. The playback speed is read out in
 * the row's trailing gutter and opens the settings sheet when tapped. At large
 * text sizes the skip pills and speed move together below the frame controls.
 *
 * Shared by the clip player, the local video player and the skeleton view,
 * so playback is driven the same way everywhere. The skip interval and the
 * speed are the app-wide preferences; the speed is applied here, so a speed
 * chosen on another clip takes effect the moment this player exists. Holding
 * a skip pill opens the settings sheet through [onSettings]; holding the
 * frame-back circle steps quickly; holding the frame-forward circle plays
 * until released.
 */
@Composable
fun TransportBar(
    player: ExoPlayer,
    prefs: PlaybackPreferenceRepository,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    /** True in fullscreen, where the row sits on the frame rather than on the page: the readout has no surface of its own, so it has to be lettered for whatever is behind it. */
    overVideo: Boolean = false,
    stepFrame: (Int) -> Unit = { player.seekFrames(it) },
) {
    val skipSeconds by prefs.skipSeconds.collectAsStateWithLifecycle()
    val speed by prefs.speed.collectAsStateWithLifecycle()
    LaunchedEffect(player, speed) { player.setPlaybackSpeed(speed) }

    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    fun skip(direction: Int) {
        player.seekTo(
            SkipMath.targetMs(
                positionMs = player.currentPosition,
                deltaSeconds = direction * skipSeconds,
                durationMs = player.duration,
            ),
        )
    }

    // The speed is drawn in the trailing gutter rather than as a sixth control, and
    // the leading gutter matches it, which is what keeps play in the middle of the
    // screen. How the five controls give way to make that room is the shared
    // TransportRowLayout's decision, from measured text rather than a guess, so a
    // large font scale and a narrow phone are both accounted for.
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val pillStyle = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium)
    val readoutStyle = MaterialTheme.typography.labelMedium
    val (pillLabelWidth, signedPillLabelWidth, readoutWidth) = remember(
        measurer, density, skipSeconds, pillStyle, readoutStyle,
    ) {
        fun widthOf(text: String) = with(density) { measurer.measure(text, pillStyle).size.width.toDp().value }
        val pill = widthOf(TransportRowLayout.pillLabel(skipSeconds, forward = true, showPillIcons = true))
        val signedPill = maxOf(
            widthOf(TransportRowLayout.pillLabel(skipSeconds, forward = true, showPillIcons = false)),
            widthOf(TransportRowLayout.pillLabel(skipSeconds, forward = false, showPillIcons = false)),
        )
        // The widest the readout gets, not what it says now: the row must not re-space
        // itself when the speed changes.
        val readout = with(density) {
            PlaybackOptions.speedOptions.maxOf { measurer.measure(PlaybackOptions.formatSpeed(it), readoutStyle).size.width }
                .toDp().value
        }
        Triple(pill, signedPill, readout)
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        // The tightest step adds 8dp per side to the signed label and to
        // the speed. Include the Android 48dp hit target in both measurements.
        val metrics = TransportRowLayout.fit(
            maxWidth.value, maxOf(readoutWidth, 32f), pillLabelWidth, maxOf(signedPillLabelWidth, 32f),
        )
        val readoutColor = if (overVideo) VolleyaVideoOverlay.text else MaterialTheme.colorScheme.onSurfaceVariant
        val speedText = PlaybackOptions.formatSpeed(speed)
        val readout = Modifier.width(metrics.gutter.dp.coerceAtLeast(48.dp))
        val controlGap = minOf(metrics.gap, 6f).dp
        if (metrics.stacked) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FrameControls(player, playing, overVideo, stepFrame)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SkipControl(false, skipSeconds, metrics, overVideo, ::skip, onSettings)
                    SpeedReadout(speedText, onSettings, readoutColor, overVideo, readout)
                    SkipControl(true, skipSeconds, metrics, overVideo, ::skip, onSettings)
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = metrics.gutter.dp),
                horizontalArrangement = Arrangement.spacedBy(controlGap, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkipControl(false, skipSeconds, metrics, overVideo, ::skip, onSettings)
                FrameControls(player, playing, overVideo, stepFrame)
                SkipControl(true, skipSeconds, metrics, overVideo, ::skip, onSettings)
            }
            SpeedReadout(speedText, onSettings, readoutColor, overVideo, readout.align(Alignment.CenterEnd))
        }
    }
}

/**
 * The current speed, in the row's trailing gutter. Tappable, to the same sheet the
 * gear on the video opens: it is the number a coach looks at before changing it.
 * The touch target is the whole gutter and the row's height, not the few pixels
 * the text covers.
 */
@Composable
private fun SpeedReadout(
    text: String,
    onClick: () -> Unit,
    color: Color,
    overVideo: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(VolleyaRadius.pill)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .then(if (overVideo) Modifier.background(VolleyaVideoOverlay.scrim, shape) else Modifier)
            .clickable(role = Role.Button, onClickLabel = "Playback settings", onClick = onClick)
            .semantics { contentDescription = "Speed $text" }
            .padding(horizontal = 4.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun SkipControl(
    forward: Boolean,
    skipSeconds: Int,
    metrics: TransportRowMetrics,
    overVideo: Boolean,
    skip: (Int) -> Unit,
    onSettings: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    SkipPill(
        icon = if (forward) VolleyaIcons.ChevronsRight else VolleyaIcons.ChevronsLeft,
        label = TransportRowLayout.pillLabel(skipSeconds, forward, metrics.showPillIcons),
        metrics = metrics,
        iconFirst = !forward,
        overVideo = overVideo,
        contentDescription = if (forward) "Skip forward $skipSeconds seconds" else "Skip back $skipSeconds seconds",
        onTap = { skip(if (forward) 1 else -1) },
        onHoldActivate = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onSettings()
        },
    )
}

@Composable
private fun FrameControls(
    player: ExoPlayer,
    playing: Boolean,
    overVideo: Boolean,
    stepFrame: (Int) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    RoundButton(
        icon = VolleyaIcons.StepBack,
        contentDescription = "Previous frame",
        overVideo = overVideo,
        onTap = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            if (player.isPlaying) player.pause()
            stepFrame(-1)
        },
        onHoldActivate = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
        onHoldTick = { stepFrame(-3) },
        holdTickPeriodMs = 100L,
    )
    RoundButton(
        icon = if (playing) VolleyaIcons.Pause else VolleyaIcons.Play,
        contentDescription = if (playing) "Pause" else "Play",
        accent = true,
        size = 60.dp,
        overVideo = overVideo,
        onTap = {
            when {
                player.isPlaying -> player.pause()
                // At the end, play means from the start; otherwise play()
                // sits on the last frame and does nothing.
                player.playbackState == Player.STATE_ENDED -> {
                    player.seekTo(0L)
                    player.play()
                }
                else -> player.play()
            }
        },
    )
    RoundButton(
        icon = VolleyaIcons.StepForward,
        contentDescription = "Next frame",
        overVideo = overVideo,
        onTap = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            if (player.isPlaying) player.pause()
            stepFrame(1)
        },
        onHoldActivate = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            player.play()
        },
        onRelease = { if (player.isPlaying) player.pause() },
    )
}

/**
 * A 48 dp pill with a double chevron and the skip interval, lettered in the secondary
 * text colour. On a narrow screen [metrics] takes the chevron away and the direction
 * is carried by the sign: "-10s" and "+10s".
 */
@Composable
private fun SkipPill(
    icon: ImageVector,
    label: String,
    metrics: TransportRowMetrics,
    iconFirst: Boolean,
    overVideo: Boolean,
    contentDescription: String,
    onTap: () -> Unit,
    onHoldActivate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pressed by remember { mutableStateOf(false) }
    val tint = if (overVideo) VolleyaVideoOverlay.text else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .transportSurface(RoundedCornerShape(VolleyaRadius.pill), pressed, accent = false, overVideo = overVideo)
            .then(pressAndHold(onPressedChange = { pressed = it }, onTap = onTap, onHoldActivate = onHoldActivate))
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
                onClick(label = null) { onTap(); true }
                onLongClick(label = "Playback settings") { onHoldActivate(); true }
            }
            .padding(horizontal = metrics.pillPadding.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconFirst && metrics.showPillIcons) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
            softWrap = false,
        )
        if (!iconFirst && metrics.showPillIcons) {
            Spacer(Modifier.width(6.dp))
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        }
    }
}

/** A circle holding one glyph: a 48 dp transparent one for a frame step, the 60 dp accent one for play. */
@Composable
private fun RoundButton(
    icon: ImageVector,
    contentDescription: String,
    onTap: () -> Unit,
    accent: Boolean = false,
    size: Dp = 48.dp,
    overVideo: Boolean = false,
    onHoldActivate: () -> Unit = {},
    onHoldTick: (() -> Unit)? = null,
    holdTickPeriodMs: Long = 100L,
    onRelease: () -> Unit = {},
) {
    var pressed by remember { mutableStateOf(false) }
    val tint = when {
        accent -> VolleyaTheme.extended.onAccent
        overVideo -> VolleyaVideoOverlay.text
        else -> MaterialTheme.colorScheme.onSurface
    }
    Box(
        modifier = Modifier
            .size(size)
            .transportSurface(CircleShape, pressed, accent, overVideo)
            .then(
                pressAndHold(
                    onPressedChange = { pressed = it },
                    onTap = onTap,
                    onHoldActivate = onHoldActivate,
                    onHoldTick = onHoldTick,
                    holdTickPeriodMs = holdTickPeriodMs,
                    onRelease = onRelease,
                ),
            )
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
                onClick(label = null) { onTap(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(if (accent) 18.dp else 14.dp))
    }
}

/**
 * The fill of one transport control. In Courtside, non-accent controls stay
 * transparent at rest on the page and show a subtle wash when pressed; over
 * fullscreen video they carry the video overlay scrim for legibility.
 */
@Composable
private fun Modifier.transportSurface(
    shape: Shape,
    pressed: Boolean,
    accent: Boolean,
    overVideo: Boolean,
): Modifier {
    val fill: Color = when {
        accent && pressed -> VolleyaTheme.extended.accentDark
        accent -> MaterialTheme.colorScheme.primary
        overVideo && pressed -> VolleyaVideoOverlay.text.copy(alpha = 0.24f)
        overVideo -> VolleyaVideoOverlay.scrim
        pressed -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
        else -> Color.Transparent
    }
    return clip(shape).background(fill, shape)
}

/**
 * Step the playhead by whole frames.
 *
 * Step by frame index, with two pieces of slack to survive ExoPlayer's
 * sub-millisecond position truncation:
 *   1. currentPosition is reported in integer ms but frame PTSes are
 *      microsecond-precise. Once a frame renders, position becomes the
 *      frame's PTS rounded DOWN - e.g. 33ms for frame 1 at 30fps (real
 *      33.333ms). Naive floor(pos/frameDurMs) then maps this back to
 *      frame 0, so the next "+1" seeks to frame 1 again - stuck. Adding
 *      half a frame before dividing makes the index robust to that
 *      truncation.
 *   2. Targeting an integer ms just past the frame's PTS guarantees
 *      EXACT seek lands inside that frame's display interval, not on
 *      the boundary with the previous frame.
 */
// videoFormat is an unstable media3 API; it is the only source of the real
// frame rate the player has.
@OptIn(UnstableApi::class)
internal fun ExoPlayer.seekFrames(delta: Int) {
    val fps = videoFormat?.frameRate?.takeIf { it > 0f } ?: 30f
    val frameDurMs = 1000.0 / fps
    val currentFrame = ((currentPosition + frameDurMs / 2.0) / frameDurMs).toLong()
    val next = (currentFrame + delta).coerceAtLeast(0L)
    val targetMs = (next * frameDurMs + 1.0).toLong()
    val maxPos = duration.takeIf { it > 0L } ?: Long.MAX_VALUE
    seekTo(targetMs.coerceIn(0L, maxPos))
}
