package com.badmintontracker.android.clipdetail

import android.view.LayoutInflater
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.badmintontracker.android.R
import com.badmintontracker.android.match.MatchPageGutter
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.CourtsideClock
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaTypeExtras
import com.badmintontracker.android.ui.theme.VolleyaVideoOverlay
import com.badmintontracker.shared.playback.playbackClock
import kotlin.math.abs
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** How far a pinch can take the frame. Enough to fill the card with one player at the far baseline. */
private const val MAX_ZOOM = 5f

/** What a double tap zooms to. */
private const val DOUBLE_TAP_ZOOM = 2.5f

/** Where the playhead is and how long the media is, in milliseconds; duration is zero until the player knows it. */
data class PlaybackPosition(val positionMs: Long, val durationMs: Long) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/**
 * The player's position, updated immediately on seeks/state changes via
 * [Player.Listener] and polled via [withFrameNanos] only while [player.isPlaying]
 * so a paused player never wakes the Compose frame clock at 60-120 Hz.
 */
@Composable
fun rememberPlaybackPosition(player: ExoPlayer): State<PlaybackPosition> {
    val state = remember(player) {
        mutableStateOf(
            PlaybackPosition(
                positionMs = player.currentPosition,
                durationMs = player.duration.takeIf { it > 0 } ?: 0L,
            ),
        )
    }
    var isPlaying by remember(player) { mutableStateOf(player.isPlaying) }

    DisposableEffect(player) {
        fun sync() {
            val next = PlaybackPosition(
                positionMs = player.currentPosition,
                durationMs = player.duration.takeIf { it > 0 } ?: 0L,
            )
            if (state.value != next) state.value = next
        }
        sync()
        isPlaying = player.isPlaying
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                sync()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                sync()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                sync()
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                sync()
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(player, isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            val next = PlaybackPosition(
                positionMs = player.currentPosition,
                durationMs = player.duration.takeIf { it > 0 } ?: 0L,
            )
            if (state.value != next) state.value = next
        }
    }
    return state
}

/**
 * The video on the mock's card: rounded, in the page gutter, with the
 * timecode chip top left, the settings chip top right, and the progress bar
 * along the bottom edge, which also scrubs. The settings chip is a gear and opens
 * the playback sheet; it used to be the speed itself ("1×"), which read as a
 * readout rather than as a way in, and the speed now sits in the transport row.
 *
 * Media3's own controller is off. Its play button, time bar and settings
 * gear would sit on top of whatever [overlay] draws, and the transport under
 * the card owns playback anyway; scrubbing moves to the bar, whose touch
 * strip is taller than the three pixels it draws. In [fullscreen] the card
 * loses its gutter and corners and fills whatever the caller gives it; the
 * chips stay, and the corner-bracket chip beside the gear leaves again.
 * The frame pinches to zoom and pans once zoomed, up to [MAX_ZOOM]; a double
 * tap zooms in on the spot, or out again.
 *
 * [aspectRatio] is the video's own when the caller knows it (the skeleton
 * view reads it from the stored file); otherwise it is read from the player
 * once the first frame decodes, with 16:9 until then. Portrait videos get a
 * square card and sit pillarboxed in it rather than a card taller than the
 * screen.
 */
@Composable
fun VideoCard(
    player: ExoPlayer,
    position: PlaybackPosition,
    onSettingsTap: () -> Unit,
    modifier: Modifier = Modifier,
    aspectRatio: Float? = null,
    maxHeight: Dp? = null,
    fullscreen: Boolean = false,
    onFullscreenToggle: (() -> Unit)? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
    error: (@Composable BoxScope.() -> Unit)? = null,
) = VideoCard(
    player = player,
    positionProvider = { position },
    onSettingsTap = onSettingsTap,
    modifier = modifier,
    aspectRatio = aspectRatio,
    maxHeight = maxHeight,
    fullscreen = fullscreen,
    onFullscreenToggle = onFullscreenToggle,
    overlay = overlay,
    error = error,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoCard(
    player: ExoPlayer,
    positionProvider: () -> PlaybackPosition,
    onSettingsTap: () -> Unit,
    modifier: Modifier = Modifier,
    aspectRatio: Float? = null,
    /**
     * The tallest the card may be outside fullscreen, or null for no limit.
     * With a limit the card fits both ways, narrower than the gutter allows
     * and centred, instead of taking the full width and overflowing the
     * height: the Match section in landscape outside fullscreen.
     */
    maxHeight: Dp? = null,
    fullscreen: Boolean = false,
    onFullscreenToggle: (() -> Unit)? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
    error: (@Composable BoxScope.() -> Unit)? = null,
) {
    var measured by remember(player) { mutableStateOf<Float?>(null) }
    if (aspectRatio == null) {
        DisposableEffect(player) {
            fun sizeOf(size: VideoSize): Float? =
                if (size.width > 0 && size.height > 0) size.width.toFloat() / size.height * size.pixelWidthHeightRatio else null
            measured = sizeOf(player.videoSize)
            val listener = object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    measured = sizeOf(videoSize)
                }
            }
            player.addListener(listener)
            onDispose { player.removeListener(listener) }
        }
    }
    val ratio = (aspectRatio ?: measured ?: (16f / 9f)).coerceAtLeast(1f)

    val shape = RoundedCornerShape(VolleyaRadius.large)
    // The match page's gutter, which the rally page and the skeleton panel
    // share: the card lines up with the page's other rows on all three.
    val cardFrame = when {
        fullscreen -> modifier.fillMaxSize()
        maxHeight == null -> Modifier.padding(horizontal = MatchPageGutter).fillMaxWidth().aspectRatio(ratio).clip(shape)
        // wrapContentWidth lets aspectRatio pick the width the height allows
        // (it tries the full width first, then the height's), centred.
        else -> Modifier.padding(horizontal = MatchPageGutter).fillMaxWidth().wrapContentWidth()
            .heightIn(max = maxHeight).aspectRatio(ratio).clip(shape)
    }

    // Pinch to zoom, drag to pan once zoomed, double-tap to zoom in on a
    // spot or back out smoothly with a spring. The frame and whatever is drawn
    // over it scale together, so a skeleton stays on its joints; the chips and
    // the bar stay put. Offsets are in pixels about the centre, clamped so the
    // frame's edge never comes inside the card's. Reset when entering/leaving
    // fullscreen, since an offset for one size is nonsense at another.
    val scaleAnim = remember(player) { Animatable(1f) }
    val offsetAnim = remember(player) { Animatable(Offset.Zero, Offset.VectorConverter) }
    val scope = rememberCoroutineScope()
    var contentSize by remember { mutableStateOf(IntSize.Zero) }
    fun clamped(candidate: Offset, atScale: Float): Offset {
        val maxX = contentSize.width * (atScale - 1f) / 2f
        val maxY = contentSize.height * (atScale - 1f) / 2f
        return Offset(candidate.x.coerceIn(-maxX, maxX), candidate.y.coerceIn(-maxY, maxY))
    }
    val transform = rememberTransformableState { zoomChange, panChange, _ ->
        val currentScale = scaleAnim.value
        val next = (currentScale * zoomChange).coerceIn(1f, MAX_ZOOM)
        val nextOffset = clamped(offsetAnim.value * (next / currentScale) + panChange, next)
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            scaleAnim.snapTo(next)
            offsetAnim.snapTo(nextOffset)
        }
    }
    LaunchedEffect(fullscreen) {
        scaleAnim.snapTo(1f)
        offsetAnim.snapTo(Offset.Zero)
    }

    val seekByFraction: (Float) -> Unit = { fraction ->
        val duration = player.duration.takeIf { it > 0 }
        if (duration != null) {
            player.seekTo((fraction * duration).toLong().coerceIn(0L, duration))
        }
    }

    val videoSurfaceBox: @Composable () -> Unit = {
        Box(modifier = cardFrame.background(Color.Black)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .onSizeChanged { contentSize = it }
                    // A one-finger drag pans only once zoomed; at 1x it stays a
                    // scroll of the page the card sits in.
                    .transformable(transform, canPan = { scaleAnim.value > 1f }, lockRotationOnZoomPan = true)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = { tap ->
                                val scaleSpec = spring<Float>(stiffness = Spring.StiffnessMediumLow)
                                val offsetSpec = spring<Offset>(stiffness = Spring.StiffnessMediumLow)
                                if (scaleAnim.value > 1f) {
                                    scope.launch { scaleAnim.animateTo(1f, scaleSpec) }
                                    scope.launch { offsetAnim.animateTo(Offset.Zero, offsetSpec) }
                                } else {
                                    // The tapped spot stays under the finger:
                                    // a point t from the centre lands at
                                    // t * s + offset, so offset = t * (1 - s).
                                    val fromCentre = tap - Offset(size.width / 2f, size.height / 2f)
                                    val targetOffset = clamped(fromCentre * (1f - DOUBLE_TAP_ZOOM), DOUBLE_TAP_ZOOM)
                                    scope.launch { scaleAnim.animateTo(DOUBLE_TAP_ZOOM, scaleSpec) }
                                    scope.launch { offsetAnim.animateTo(targetOffset, offsetSpec) }
                                }
                            },
                        )
                    },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val s = scaleAnim.value
                            val o = offsetAnim.value
                            scaleX = s
                            scaleY = s
                            translationX = o.x
                            translationY = o.y
                        },
                ) {
                    AndroidView(
                        factory = { c ->
                            // The layout, not PlayerView(c): it asks for a texture surface, and
                            // only a texture surface lets Compose animate, scroll and scale
                            // the video. A SurfaceView renders in its own window, so it survives
                            // the exit animation for a frame on top of the next screen (715e22b).
                            val view = LayoutInflater.from(c).inflate(R.layout.clip_player_view, null) as PlayerView
                            view.apply {
                                this.player = player
                                useController = false
                            }
                        },
                        onRelease = { it.player = null },
                        modifier = Modifier.fillMaxSize(),
                    )
                    overlay()
                }
            }
            if (fullscreen) {
                TimecodeChip(
                    positionProvider = positionProvider,
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                )
            }
            // Interactive overlay chips expand their touch target to 48dp while keeping
            // the visual pill aligned 12dp from the top and end edges.
            Row(modifier = Modifier.align(Alignment.TopEnd).padding(end = 4.dp)) {
                OverlayChip(
                    icon = VolleyaIcons.Settings,
                    contentDescription = "Playback settings",
                    onClick = onSettingsTap,
                )
                if (onFullscreenToggle != null) {
                    OverlayChip(
                        icon = if (fullscreen) VolleyaIcons.Minimize else VolleyaIcons.Maximize,
                        contentDescription = if (fullscreen) "Exit fullscreen" else "Fullscreen",
                        onClick = onFullscreenToggle,
                    )
                }
            }
            if (fullscreen) {
                ScrubBar(
                    positionProvider = positionProvider,
                    onSeek = seekByFraction,
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }
            error?.invoke(this)
        }
    }

    if (fullscreen) {
        videoSurfaceBox()
    } else {
        Column(
            modifier = modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            videoSurfaceBox()
            CourtsideTimeline(
                positionProvider = positionProvider,
                onSeek = seekByFraction,
                modifier = Modifier.padding(horizontal = MatchPageGutter + 6.dp),
            )
        }
    }
}

/**
 * Inline Courtside timeline directly beneath non-fullscreen video cards: a 3dp
 * track with a lime fill and 14dp lime thumb dot, plus monospaced m:ss.cc
 * elapsed/duration readouts underneath. Mirrors iOS `CourtsideTimeline`.
 */
@Composable
internal fun CourtsideTimeline(
    positionProvider: () -> PlaybackPosition,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxWidth()) {
        InlineScrubBar(
            positionProvider = positionProvider,
            onSeek = onSeek,
            modifier = Modifier.fillMaxWidth(),
        )
        CourtsideTimes(
            positionProvider = positionProvider,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 42.dp),
        )
    }
}

/** Leaf elapsed / duration row so per-frame ticks recompose only these two labels. */
@Composable
internal fun CourtsideTimes(
    positionProvider: () -> PlaybackPosition,
    modifier: Modifier = Modifier,
) {
    val pos = positionProvider()
    val timeStyle = VolleyaTypeExtras.clock
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = CourtsideClock.label(pos.positionMs / 1000.0),
            style = timeStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = if (pos.durationMs > 0L) CourtsideClock.label(pos.durationMs / 1000.0) else "–",
            style = timeStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun InlineScrubBar(
    positionProvider: () -> PlaybackPosition,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val seek by rememberUpdatedState(onSeek)
    val readPosition by rememberUpdatedState(positionProvider)
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.20f)
    val accentColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .semantics {
                val pos = readPosition()
                val fraction = if (dragging) dragFraction else pos.fraction
                contentDescription = "Playback position"
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                setProgress { target ->
                    if (readPosition().durationMs <= 0L) {
                        false
                    } else {
                        seek(target.coerceIn(0f, 1f))
                        true
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { tap ->
                    if (size.width > 0) seek((tap.x / size.width).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { start ->
                        if (size.width <= 0) return@detectHorizontalDragGestures
                        val target = (start.x / size.width).coerceIn(0f, 1f)
                        dragging = true
                        dragFraction = target
                        seek(target)
                    },
                    onDragEnd = {
                        dragging = false
                        seek(dragFraction)
                    },
                    onDragCancel = { dragging = false },
                    onHorizontalDrag = { change, _ ->
                        if (size.width <= 0) return@detectHorizontalDragGestures
                        val target = (change.position.x / size.width).coerceIn(0f, 1f)
                        val shouldSeek = abs(target - dragFraction) >= 0.001f
                        dragFraction = target
                        if (shouldSeek) seek(target)
                    },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.fillMaxWidth().height(48.dp)) {
            val fraction = (if (dragging) dragFraction else readPosition().fraction).coerceIn(0f, 1f)
            val trackH = 3.dp.toPx()
            val topY = (size.height - trackH) / 2f
            val centerY = size.height / 2f
            val progressW = size.width * fraction
            drawRect(
                color = trackColor,
                topLeft = Offset(0f, topY),
                size = Size(size.width, trackH),
            )
            if (progressW > 0f) {
                drawRect(
                    color = accentColor,
                    topLeft = Offset(0f, topY),
                    size = Size(progressW, trackH),
                )
            }
            drawCircle(
                color = accentColor,
                radius = 7.dp.toPx(),
                center = Offset(progressW, centerY),
            )
        }
    }
}

/** Leaf timecode readout so per-frame position ticks recompose only this pill. */
@Composable
private fun TimecodeChip(
    positionProvider: () -> PlaybackPosition,
    modifier: Modifier = Modifier,
) {
    val pos = positionProvider()
    OverlayChip(
        text = playbackClock(pos.positionMs, pos.durationMs),
        color = VolleyaVideoOverlay.text,
        modifier = modifier,
    )
}

/**
 * The three-pixel progress bar, with a 48 dp touch strip so it can be scrubbed
 * comfortably. While a finger is down the bar follows the finger and the seek
 * lands on release; a tap seeks straight away. Reading [positionProvider] inside
 * the Canvas draw block avoids recomposing the bar every display frame.
 */
@Composable
private fun ScrubBar(
    positionProvider: () -> PlaybackPosition,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val seek by rememberUpdatedState(onSeek)
    val readPosition by rememberUpdatedState(positionProvider)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .semantics {
                val pos = readPosition()
                val fraction = if (dragging) dragFraction else pos.fraction
                contentDescription = "Playback position"
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                setProgress { target ->
                    if (readPosition().durationMs <= 0L) {
                        false
                    } else {
                        seek(target.coerceIn(0f, 1f))
                        true
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { tap -> seek((tap.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { start ->
                        dragging = true
                        dragFraction = (start.x / size.width).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        dragging = false
                        seek(dragFraction)
                    },
                    onDragCancel = { dragging = false },
                    onHorizontalDrag = { change, _ ->
                        dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                    },
                )
            },
        contentAlignment = Alignment.BottomStart,
    ) {
        Canvas(Modifier.fillMaxWidth().height(3.dp)) {
            val fraction = (if (dragging) dragFraction else readPosition().fraction).coerceIn(0f, 1f)
            drawRect(color = VolleyaVideoOverlay.track)
            if (fraction > 0f) {
                drawRect(
                    color = VolleyaVideoOverlay.progress,
                    size = Size(size.width * fraction, size.height),
                )
            }
        }
    }
}

/** A small pill over the video: the mock's `rgba(11,12,13,.7)` scrim with an 11 sp label, or one glyph. */
@Composable
private fun OverlayChip(
    modifier: Modifier = Modifier,
    text: String? = null,
    icon: ImageVector? = null,
    contentDescription: String? = null,
    color: Color = VolleyaVideoOverlay.text,
    onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(VolleyaRadius.pill)
    if (onClick != null) {
        val interactionSource = remember { MutableInteractionSource() }
        Box(
            modifier = modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .clip(shape)
                    .background(VolleyaVideoOverlay.scrim, shape)
                    .indication(interactionSource, LocalIndication.current)
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (text != null) {
                    Text(text, style = MaterialTheme.typography.labelSmall, color = color)
                }
                if (icon != null) {
                    // Sized to the label's cap height, so the two chips sit at one height.
                    Icon(icon, contentDescription = contentDescription, tint = color, modifier = Modifier.size(14.dp))
                }
            }
        }
    } else {
        Box(
            modifier = modifier
                .clip(shape)
                .background(VolleyaVideoOverlay.scrim, shape)
                .padding(horizontal = 9.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (text != null) {
                Text(text, style = MaterialTheme.typography.labelSmall, color = color)
            }
            if (icon != null) {
                // Sized to the label's cap height, so the two chips sit at one height.
                Icon(icon, contentDescription = contentDescription, tint = color, modifier = Modifier.size(14.dp))
            }
        }
    }
}
