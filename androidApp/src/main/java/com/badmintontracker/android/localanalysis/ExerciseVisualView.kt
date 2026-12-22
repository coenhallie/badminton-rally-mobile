package com.badmintontracker.android.localanalysis

import android.provider.Settings
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.shared.exercises.DrillShape
import com.badmintontracker.shared.exercises.ExercisesCopy
import com.badmintontracker.shared.exercises.VisualPoint
import com.badmintontracker.shared.exercises.drillAthlete
import com.badmintontracker.shared.exercises.drillCourt
import com.badmintontracker.shared.exercises.drillThumbnail
import com.badmintontracker.shared.exercises.sampleCourtState
import com.badmintontracker.shared.exercises.samplePose
import com.badmintontracker.shared.exercises.samplePoseMeta
import com.badmintontracker.shared.exercises.visualFor
import com.badmintontracker.shared.prefs.RacketArm
import kotlin.math.min

/** A closed card has no playback clock. The expanded guide owns playback. */
@Composable
internal fun ExerciseThumbnail(exerciseId: String, racketArm: RacketArm?) {
    val shapes = remember(exerciseId, racketArm) { drillThumbnail(exerciseId, racketArm == RacketArm.LEFT) }
    Canvas(Modifier.size(60.dp).clip(RoundedCornerShape(VolleyaRadius.small))) {
        drawDrill(shapes)
    }
}

/** The court and figure use the same clock for playback, stepping and slow motion. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseVisualView(
    exerciseId: String,
    racketArm: RacketArm?,
    modifier: Modifier = Modifier,
) {
    val visual = remember(exerciseId) { visualFor(exerciseId) }
    val mirrorX = racketArm == RacketArm.LEFT
    val context = LocalContext.current
    val reduceMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }

    val frameCount = visual.pose.keyframes.size.coerceAtLeast(1)
    var paused by remember(exerciseId) { mutableStateOf(reduceMotion) }
    var slowMo by remember(exerciseId) { mutableStateOf(false) }
    val poseCycle = visual.pose.cycleSeconds.toFloat()
    var elapsedSec by remember(exerciseId) { mutableFloatStateOf(0f) }

    LaunchedEffect(exerciseId, paused, reduceMotion, slowMo) {
        if (paused || reduceMotion) return@LaunchedEffect
        var lastNanos = 0L
        val rate = if (slowMo) 0.5f else 1f
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.1f)
                    elapsedSec = (elapsedSec + dt * rate) % poseCycle
                }
                lastNanos = frameNanos
            }
        }
    }

    val courtPath = visual.courtPath
    // Reading the same clock in each draw pass keeps the marker and athlete
    // together without recomposing the entire card on animation frames.
    val posePhaseProvider: () -> Float = { elapsedSec / poseCycle }

    // Captions and step controls only need to recompose at milestones.
    val poseMeta by remember(exerciseId, frameCount, reduceMotion, visual.pose) {
        derivedStateOf { samplePoseMeta(visual.pose, posePhaseProvider()) }
    }
    val destination = courtPath?.destinationLabel(poseMeta.keyframeIndex, mirrorX)
    val accessibilitySummary = if (destination != null) {
        "$destination, ${ExercisesCopy.poseCaption(poseMeta.label)}"
    } else {
        ExercisesCopy.poseCaption(poseMeta.label)
    }

    fun stepBy(delta: Int) {
        val index = (poseMeta.keyframeIndex + delta + frameCount) % frameCount
        elapsedSec = visual.pose.phaseAt(index) * poseCycle
        paused = true
    }

    val onCanvasTap = {
        if (reduceMotion) {
            stepBy(1)
        } else {
            paused = !paused
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val stageModifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = accessibilitySummary }
            .clickable(role = Role.Button, onClick = onCanvasTap)

        if (courtPath != null) {
            Row(
                modifier = stageModifier,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                VisualTile(
                    caption = destination ?: ExercisesCopy.COURT_VISUAL_CAPTION,
                    captionColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    tileHeight = 152.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Canvas(Modifier.fillMaxWidth().height(152.dp)) {
                        val state = sampleCourtState(courtPath, posePhaseProvider(), mirrorX)
                        drawDrill(drillCourt(courtPath, state, mirrorX))
                    }
                }
                VisualTile(
                    caption = poseMeta.label,
                    captionColor = VolleyaTheme.extended.accentDark,
                    tileHeight = 152.dp,
                    modifier = Modifier.weight(1f),
                ) {
                    Canvas(Modifier.fillMaxWidth().height(152.dp)) {
                        drawDrill(drillAthlete(samplePose(visual.pose, posePhaseProvider(), mirrorX)))
                    }
                }
            }
        } else {
            VisualTile(
                caption = poseMeta.label,
                captionColor = VolleyaTheme.extended.accentDark,
                tileHeight = 164.dp,
                modifier = stageModifier,
            ) {
                Canvas(Modifier.fillMaxWidth().height(164.dp)) {
                    drawDrill(drillAthlete(samplePose(visual.pose, posePhaseProvider(), mirrorX)))
                }
            }
        }

        // Step through the same milestones at either playback speed.
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.align(Alignment.CenterVertically),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ControlPill(label = "Prev", highlighted = false, onClick = { stepBy(-1) })
                Text(
                    text = "${poseMeta.keyframeIndex + 1} / $frameCount",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    softWrap = false,
                )
                ControlPill(label = "Next", highlighted = false, onClick = { stepBy(1) })
            }

            if (!reduceMotion) {
                Row(
                    modifier = Modifier.align(Alignment.CenterVertically),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ControlPill(
                        label = if (slowMo) ExercisesCopy.SPEED_SLOW else ExercisesCopy.SPEED_NORMAL,
                        highlighted = slowMo,
                        onClick = { slowMo = !slowMo },
                    )
                    ControlPill(label = if (paused) "Play" else "Pause", highlighted = false, onClick = onCanvasTap)
                }
            }
        }
    }
}

@Composable
private fun ControlPill(
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(VolleyaRadius.pill)
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(shape)
                .background(
                    if (highlighted) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.background,
                    shape,
                )
                .border(
                    width = 1.dp,
                    color = if (highlighted) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant,
                    shape = shape,
                )
                .indication(interaction, ripple())
                .padding(horizontal = 9.dp, vertical = 6.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlighted) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun VisualTile(
    caption: String,
    captionColor: Color,
    tileHeight: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(VolleyaRadius.small)
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(tileHeight)
                .clip(shape)
                .background(MaterialTheme.colorScheme.background, shape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        ) {
            content()
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = caption,
            style = MaterialTheme.typography.labelSmall,
            color = captionColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun DrawScope.drawDrill(shapes: List<DrillShape>) {
    val side = min(size.width, size.height) * 0.96f
    if (side <= 0f) return
    val origin = center - Offset(side / 2, side / 2)
    fun point(p: VisualPoint) = origin + Offset(p.x * side, p.y * side)
    val path = Path()
    for (shape in shapes) {
        val start = point(shape.points.first())
        val brush = shape.gradient?.let {
            Brush.linearGradient(
                listOf(
                    CourtsideMaterials.color(shape.rgb),
                    CourtsideMaterials.color(it.middleRgb),
                    CourtsideMaterials.color(it.endRgb),
                ),
                point(it.start), point(it.end),
            )
        } ?: SolidColor(CourtsideMaterials.color(shape.rgb))
        val style = if (shape.width == 0f) Fill else Stroke(
            width = shape.width * side,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
            pathEffect = if (shape.dashed) PathEffect.dashPathEffect(floatArrayOf(0.02f * side, 0.026f * side)) else null,
        )
        if (shape.radiusX > 0f) {
            val radii = Offset(shape.radiusX * side, shape.radiusY * side)
            drawOval(brush, start - radii, Size(2 * radii.x, 2 * radii.y), shape.alpha, style)
        } else {
            path.reset()
            path.moveTo(start.x, start.y)
            for (i in 1 until shape.points.size) {
                val p = point(shape.points[i])
                path.lineTo(p.x, p.y)
            }
            drawPath(path, brush, shape.alpha, style)
        }
    }
}
