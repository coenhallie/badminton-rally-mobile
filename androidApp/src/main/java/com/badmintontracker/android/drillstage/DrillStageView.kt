package com.badmintontracker.android.drillstage

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.AndroidEmbeddedExternalSurface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.android.ui.theme.VolleyaTypeExtras
import com.badmintontracker.android.ui.theme.VolleyaVideoOverlay
import com.badmintontracker.shared.exercises.ExercisesCopy
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The hall behind the athlete, for the moment before there is a picture. Same in both themes, as the 3D is. */
private val Backdrop = Brush.verticalGradient(0f to Color(0xFF352D4C), 0.45f to Color(0xFF3B3159), 1f to Color(0xFF5E45B4))

/** More pixels than this cost battery and add nothing the eye can see on a moving figure. */
private const val MOST_PIXELS = 1_600_000

@Composable
internal fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/** The drill's key moment as a picture, for a card. Purely an image: the card around it says what it is. */
@Composable
internal fun DrillStill(exerciseId: String, leftHanded: Boolean, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.background(Backdrop)) {
        val engine = StageEngine.get(LocalContext.current)
        val key = remember(exerciseId, leftHanded, constraints) {
            val scale = fitting(constraints.maxWidth, constraints.maxHeight, MOST_PIXELS / 2)
            StageEngine.StillKey(exerciseId, leftHanded, (constraints.maxWidth * scale).roundToInt(), (constraints.maxHeight * scale).roundToInt())
        }
        val kept = remember(key) { engine.cachedStill(key) }
        val picture by produceState(kept, key) { value = engine.still(key) }
        val shown by animateFloatAsState(if (picture != null) 1f else 0f, tween(if (kept != null) 0 else 180), label = "still")
        picture?.let {
            Image(
                bitmap = remember(it) { it.asImageBitmap() },
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = shown },
            )
        }
    }
}

@Composable
internal fun rememberLiveStage(exerciseId: String, leftHanded: Boolean): LiveStage {
    val engine = StageEngine.get(LocalContext.current)
    val still = rememberReduceMotion()
    return remember(exerciseId, leftHanded) { LiveStage(engine, exerciseId, leftHanded, playing = !still) }
}

/**
 * The drill, live. Drag to walk around it, pinch to come closer, tap to stop and go. The current cue
 * and the transport lie over the floor; [dim] quiets it between sets.
 */
@Composable
internal fun DrillStageView(
    live: LiveStage,
    modifier: Modifier = Modifier,
    topInset: Dp = 0.dp,
    dim: Boolean = false,
    scrubber: Boolean = true,
) {
    LifecycleStartEffect(live) {
        live.show(true)
        onStopOrDispose { live.show(false) }
    }
    val density = LocalDensity.current
    BoxWithConstraints(modifier.background(Backdrop)) {
        val size = IntSize(constraints.maxWidth, constraints.maxHeight)
        val scale = fitting(size.width, size.height, MOST_PIXELS)
        val below = if (scrubber) 84.dp else 44.dp
        LaunchedEffect(live, size, topInset, below) {
            with(density) { live.cover(topInset.toPx() / size.height, below.toPx() / size.height) }
        }
        val shown by animateFloatAsState(if (live.painted) 1f else 0f, tween(220), label = "stage")
        val shade by animateFloatAsState(if (dim) 0.5f else 0f, tween(300), label = "dim")
        AndroidEmbeddedExternalSurface(
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = shown },
            surfaceSize = IntSize((size.width * scale).roundToInt(), (size.height * scale).roundToInt()),
        ) {
            onSurface { surface, width, height ->
                live.attach(surface, width, height)
                surface.onChanged { w, h -> live.resize(w, h) }
                surface.onDestroyed { live.detach() }
            }
        }
        val cue = live.outline?.cues?.get(live.cueIndex)
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { if (shade > 0f) drawRect(Color.Black, alpha = shade) }
                .pointerInput(live) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (pan != Offset.Zero) live.orbit(pan.x / this.size.width, pan.y / this.size.height)
                        if (zoom != 1f) live.zoom(zoom)
                    }
                }
                .pointerInput(live) { detectTapGestures { live.togglePlaying() } }
                .semantics {
                    contentDescription = ExercisesCopy.STAGE_DESCRIPTION
                    if (cue != null) stateDescription = cue.label
                    onClick(if (live.playing) ExercisesCopy.PAUSE else ExercisesCopy.PLAY) {
                        live.togglePlaying()
                        true
                    }
                },
        )
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = cue?.label.orEmpty(),
                    style = MaterialTheme.typography.headlineLarge.copy(shadow = LabelShadow),
                    color = VolleyaVideoOverlay.progress,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp).clearAndSetSemantics {},
                )
                Transport(VolleyaIcons.StepBack, ExercisesCopy.PREVIOUS_POSITION) { live.stepBy(-1) }
                Transport(
                    if (live.playing) VolleyaIcons.Pause else VolleyaIcons.Play,
                    if (live.playing) ExercisesCopy.PAUSE else ExercisesCopy.PLAY,
                    strong = true,
                    onClick = live::togglePlaying,
                )
                Transport(VolleyaIcons.StepForward, ExercisesCopy.NEXT_POSITION) { live.stepBy(1) }
            }
            if (scrubber) Scrubber(live, Modifier.fillMaxWidth()) else Box(Modifier.height(12.dp))
        }
    }
}

private val LabelShadow = androidx.compose.ui.graphics.Shadow(Color(0x99150C30), Offset(0f, 2f), 14f)

@Composable
private fun Transport(icon: ImageVector, label: String, strong: Boolean = false, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(48.dp)
            .clickable(touch, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(if (strong) 44.dp else 38.dp)
                .clip(CircleShape)
                .background(if (strong) VolleyaVideoOverlay.progress else VolleyaVideoOverlay.scrim)
                .indication(touch, ripple()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(if (strong) 17.dp else 14.dp), tint = if (strong) Color(0xFF17200A) else VolleyaVideoOverlay.text)
        }
    }
}

/** The whole movement as a line, with a stop at each cue. A press near a stop lands on it. */
@Composable
private fun Scrubber(live: LiveStage, modifier: Modifier = Modifier) {
    val outline = live.outline
    if (outline == null) {
        Box(modifier.height(44.dp))
        return
    }
    Canvas(
        modifier
            .height(44.dp)
            .pointerInput(live, outline) {
                val pad = 7.dp.toPx()
                fun seconds(x: Float) = ((x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f) * outline.seconds * 0.9999f
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val at = seconds(down.position.x)
                    val near = outline.cues.indices.minBy { abs(outline.cues[it].seconds - at) }
                    if (abs(outline.cues[near].seconds - at) / outline.seconds * size.width < 14.dp.toPx()) live.showCue(near) else live.seek(at)
                    horizontalDrag(down.id) {
                        live.seek(seconds(it.position.x))
                        it.consume()
                    }
                }
            }
            .semantics {
                contentDescription = ExercisesCopy.SCRUBBER_LABEL
                val last = outline.cues.lastIndex
                stateDescription = ExercisesCopy.positionLabel(outline.cues[live.cueIndex].label, live.cueIndex, last + 1)
                progressBarRangeInfo = ProgressBarRangeInfo(live.cueIndex.toFloat(), 0f..last.toFloat(), last - 1)
                setProgress { live.showCue(it.roundToInt().coerceIn(0, last)); true }
            },
    ) {
        val pad = 7.dp.toPx()
        val y = size.height / 2f
        val wide = size.width - 2 * pad
        fun x(t: Float) = pad + wide * (t / outline.seconds)
        val thick = 4.dp.toPx()
        val now = x(live.time)
        drawRoundRect(Color.White.copy(alpha = 0.28f), Offset(pad, y - thick / 2), Size(wide, thick), CornerRadius(thick))
        drawRoundRect(VolleyaVideoOverlay.progress, Offset(pad, y - thick / 2), Size(now - pad, thick), CornerRadius(thick))
        for (cue in outline.cues) {
            val passed = cue.seconds <= live.time
            drawCircle(Color(0xFF2A1D55), 5.5.dp.toPx(), Offset(x(cue.seconds), y))
            drawCircle(if (passed) VolleyaVideoOverlay.progress else Color.White.copy(alpha = 0.85f), 3.5.dp.toPx(), Offset(x(cue.seconds), y))
        }
        drawCircle(Color.White, 7.dp.toPx(), Offset(now, y))
    }
}

/** Speed, over the top corner of the stage. */
@Composable
internal fun StageSpeed(live: LiveStage, modifier: Modifier = Modifier) {
    val touch = remember { MutableInteractionSource() }
    Box(
        modifier
            .defaultMinSize(56.dp, 48.dp)
            .clickable(touch, indication = null, role = Role.Button, onClick = live::cycleSpeed)
            .clearAndSetSemantics {
                contentDescription = ExercisesCopy.speedDescription(live.speed)
                onClick { live.cycleSpeed(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(VolleyaRadius.pill))
                .background(if (live.speed == 1f) VolleyaVideoOverlay.scrim else VolleyaVideoOverlay.progress)
                .indication(touch, ripple())
                .defaultMinSize(52.dp, 38.dp)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                ExercisesCopy.speedLabel(live.speed),
                style = VolleyaTypeExtras.clock,
                color = if (live.speed == 1f) VolleyaVideoOverlay.text else Color(0xFF17200A),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** Where to watch from. None is lit while a finger has moved the camera somewhere of its own. */
@Composable
internal fun StageCameras(live: LiveStage, modifier: Modifier = Modifier, gutter: Dp = 16.dp) {
    Row(
        modifier.horizontalScroll(rememberScrollState()).padding(horizontal = gutter).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (camera in live.outline?.cameras.orEmpty()) {
            val chosen = live.camera == camera
            val shape = RoundedCornerShape(VolleyaRadius.pill)
            val touch = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .selectable(chosen, touch, indication = null, role = Role.RadioButton) { live.choose(camera) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    ExercisesCopy.cameraLabel(camera),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (chosen) VolleyaTheme.extended.onAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(shape)
                        .background(if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
                        .indication(touch, ripple())
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/** The written steps, each lighting up as the athlete reaches it. A tap goes to its first position. */
@Composable
internal fun StageSteps(live: LiveStage, steps: List<String>, modifier: Modifier = Modifier) {
    val cues = live.outline?.cues.orEmpty()
    val current = cues.getOrNull(live.cueIndex)?.step
    Column(modifier) {
        steps.forEachIndexed { index, step ->
            val now = current == index + 1
            val first = cues.indexOfFirst { it.step == index + 1 }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(VolleyaRadius.small))
                    .selectable(now, enabled = first >= 0, role = Role.Button) { live.showCue(first) }
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val side = with(LocalDensity.current) { 26.sp.toDp() }
                Box(
                    Modifier
                        .size(side)
                        .background(if (now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                        .border(1.dp, if (now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${index + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (now) VolleyaTheme.extended.onAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    step,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (now) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(top = 3.dp),
                )
            }
        }
    }
}

private fun fitting(width: Int, height: Int, pixels: Int): Float =
    if (width <= 0 || height <= 0) 1f else sqrt(pixels / (width.toFloat() * height)).coerceAtMost(1f)
