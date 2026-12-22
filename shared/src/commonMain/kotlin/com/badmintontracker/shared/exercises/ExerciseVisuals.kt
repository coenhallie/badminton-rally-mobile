package com.badmintontracker.shared.exercises

import com.badmintontracker.analysis.geometry.Court
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin

/** Ground baseline inside the normalized [0, 1] pose canvas. */
const val POSE_GROUND_Y: Float = 0.88f

/** 2D point in either normalized [0, 1] pose space or player-relative half-court metres. */
data class VisualPoint(val x: Float, val y: Float)

/**
 * 14-joint articulated figure in normalized [0, 1] coordinates (x left-to-right,
 * y top-to-bottom, ground at [POSE_GROUND_Y]) with an optional racket head tip
 * extending from [wristR] (mirrored across x = 0.5 for left-handed players).
 */
data class PoseFigure(
    val head: VisualPoint,
    val neck: VisualPoint,
    val shoulderL: VisualPoint,
    val shoulderR: VisualPoint,
    val elbowL: VisualPoint,
    val elbowR: VisualPoint,
    val wristL: VisualPoint,
    val wristR: VisualPoint,
    val hipL: VisualPoint,
    val hipR: VisualPoint,
    val kneeL: VisualPoint,
    val kneeR: VisualPoint,
    val ankleL: VisualPoint,
    val ankleR: VisualPoint,
    val racketTip: VisualPoint? = null,
) {
    fun allBodyPoints(): List<VisualPoint> = listOf(
        head, neck,
        shoulderL, shoulderR,
        elbowL, elbowR,
        wristL, wristR,
        hipL, hipR,
        kneeL, kneeR,
        ankleL, ankleR,
    )
}

/**
 * One teachable position. Travel time is measured FROM the preceding position,
 * including the last-to-first transition. Holds, footfalls and hits use the same
 * clock. Only actual stops on the court need a waypoint.
 */
data class PoseKeyframe(
    val label: String,
    val figure: PoseFigure,
    val travelMs: Int,
    val holdMs: Int = 160,
    val waypoint: VisualPoint? = null,
    val shot: ShuttleArc = ShuttleArc.NONE,
)

enum class ShuttleArc {
    NONE, OVERHEAD_CLEAR, SMASH, DROP_NET, FLAT_DRIVE, DEFENCE_LIFT, SERVE, FLICK_SERVE,
}

private val ShuttleArc.isServe get() = this == ShuttleArc.SERVE || this == ShuttleArc.FLICK_SERVE

class PoseSequence internal constructor(
    val keyframes: List<PoseKeyframe>,
    internal val equipment: Equipment,
    internal val sideOn: Boolean = false,
) {
    internal val durationMs = keyframes.sumOf { it.travelMs + it.holdMs }
    val cycleSeconds = durationMs / 1000.0
    internal val hits = keyframes.indices.filter { keyframes[it].shot != ShuttleArc.NONE }
    internal val stops = keyframes.indices.filter { keyframes[it].waypoint != null }
    internal val arrivals = IntArray(keyframes.size).apply {
        for (i in 1..lastIndex) {
            this[i] = this[i - 1] + keyframes[i - 1].holdMs + keyframes[i].travelMs
        }
    }

    /** Seek to the full pose, including the exact instant of racket contact. */
    fun phaseAt(index: Int): Float = arrivals[index].toFloat() / durationMs

    internal fun timeMs(phase: Float): Float {
        val ms = wrapPhase(phase) * durationMs
        // Round sub-frame float error so seeking can't land one step before impact.
        val nearest = round(ms)
        return if (abs(ms - nearest) < 0.01f) nearest % durationMs else ms
    }

    internal fun moment(ms: Float): Moment {
        val from = arrivals.indexOfLast { it <= ms }.coerceAtLeast(0)
        val to = (from + 1) % keyframes.size
        val elapsed = ms - arrivals[from]
        val t = ((elapsed - keyframes[from].holdMs) / keyframes[to].travelMs).coerceIn(0f, 1f)
        val active = if (elapsed - keyframes[from].holdMs < min(160f, keyframes[to].travelMs * 0.36f)) from else to
        return Moment(from, to, elapsed, t, active)
    }
}

internal data class Moment(val from: Int, val to: Int, val elapsed: Float, val t: Float, val active: Int)

/** Strokes and discs for equipment, in the same coordinates as the athlete. */
data class PoseStroke(val start: VisualPoint, val end: VisualPoint, val width: Float, val accent: Boolean)

/** Live shuttlecock position and travel orientation inside normalized [0, 1] pose space. */
data class PoseShuttle(
    val position: VisualPoint,
    val velocityAngleRad: Float,
    val alpha: Float,
    /** Non-zero flash intensity (0..1) right at racket contact. */
    val impactFlash: Float,
)

/** Subtle expanding floor ring triggered at split-step or lunge landing moments. */
data class FloorRipple(
    val centerX: Float,
    val progress01: Float,
)

/** Enriched interpolated pose ready for stylized Canvas rendering on Android and iOS. */
data class SampledPose(
    val label: String,
    val figure: PoseFigure,
    val keyframeIndex: Int,
    val keyframeCount: Int,
    /** Recent racket-head positions (oldest to newest) for motion-trail swooshes. */
    val racketTrail: List<VisualPoint>,
    /** Animated incoming/rebounding shuttlecock for shuttle-fed drills, null otherwise. */
    val shuttle: PoseShuttle?,
    /** Expanding ground contact ripple at landing moments, null when steady. */
    val floorRipple: FloorRipple?,
    /** 0 when planted on the floor up to 1 at peak jump height (scales ground shadow). */
    val airborneFactor: Float,
    /** Horizontal facing cue (+1 right, -1 left) used for head profile and shoes. */
    val facingSign: Float,
    val equipment: List<PoseStroke>,
    val heelLift: Float,
    /** Side-on split stances point both feet forward. */
    val sideOn: Boolean,
)

/**
 * Top-down player half-court movement pattern in player-relative metres
 * (`x` in `0..6.1`, `y` = depth from net in `0..6.7`, net at `y = 0`).
 */
class CourtDrillPath internal constructor(
    val baseMarker: VisualPoint,
    internal val sequence: PoseSequence,
    val shuttleStart: VisualPoint?,
) {
    val waypoints = sequence.stops.map { requireNotNull(sequence.keyframes[it].waypoint) }.let { it + it.first() }

    /** Name the current destination as seen on the diagram, including during manual stepping. */
    fun destinationLabel(index: Int, mirrorX: Boolean): String {
        val stop = sequence.stops.firstOrNull { it >= index } ?: sequence.stops.first()
        val target = requireNotNull(sequence.keyframes[stop].waypoint)
        if (target == baseMarker) return "Base"
        if (sequence.keyframes.any { it.shot.isServe && it.waypoint == target }) return "Service box"
        val side = if (maybeMirrorCourt(target, mirrorX).x < Court.WIDTH_DOUBLES / 2) "left" else "right"
        return when {
            target.y < 2f -> "Front $side"
            target.y > 4.7f -> "Rear $side"
            else -> "Midcourt $side"
        }
    }

    val cycleSeconds get() = sequence.cycleSeconds
    val shuttleEnd = sequence.hits.firstOrNull()?.let { sequence.keyframes[it].waypoint }
    internal val geometry by lazy { buildCourtGeometry(waypoints) }
}

private const val CURVE_STEPS = 6

internal class CachedCourtGeometry(
    val controlPoints: Array<VisualPoint>,
    val smoothRouteUnmirrored: List<VisualPoint>,
    val smoothRouteMirrored: List<VisualPoint>,
)

private fun buildCourtGeometry(pts: List<VisualPoint>): CachedCourtGeometry {
    val segCount = pts.size - 1
    val maxX = Court.WIDTH_DOUBLES.toFloat() - 0.15f
    val maxY = (Court.LENGTH / 2.0).toFloat() - 0.15f
    val controlPoints = Array(segCount) { i ->
        val a = pts[i]
        val b = pts[i + 1]
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy)
        if (len < 1e-3f) {
            a
        } else {
            // Subtle lateral bow separates outbound and recovery paths cleanly like a coaching diagram.
            val bow = min(0.32f, len * 0.085f)
            val nx = -dy / len
            val ny = dx / len
            VisualPoint(
                ((a.x + b.x) * 0.5f + nx * bow).coerceIn(0.15f, maxX),
                ((a.y + b.y) * 0.5f + ny * bow).coerceIn(0.15f, maxY),
            )
        }
    }

    val steps = CURVE_STEPS
    val unmirrored = ArrayList<VisualPoint>(segCount * steps + 1)
    for (i in 0 until segCount) {
        val a = pts[i]
        val ctrl = controlPoints[i]
        val b = pts[i + 1]
        for (s in 0 until steps) {
            unmirrored += quadBezier(a, ctrl, b, s.toFloat() / steps.toFloat())
        }
    }
    unmirrored += pts.last()
    val mirrored = unmirrored.map { maybeMirrorCourt(it, mirrorX = true) }

    return CachedCourtGeometry(
        controlPoints = controlPoints,
        smoothRouteUnmirrored = unmirrored,
        smoothRouteMirrored = mirrored,
    )
}

/** Rich frame state for the half-court diagram (curved path, trail, synced shuttle, pulses). */
data class SampledCourtState(
    val playerPosition: VisualPoint,
    val playerTrail: List<VisualPoint>,
    val shuttlePosition: VisualPoint?,
    val basePulse01: Float,
    val cornerPulsePoint: VisualPoint?,
    val cornerPulse01: Float,
    val smoothRoute: List<VisualPoint>,
    val activeRoute: List<VisualPoint>,
)

/** Complete visual definition for one exercise in [ExerciseCatalog]. */
data class ExerciseVisual(
    val exerciseId: String,
    val courtPath: CourtDrillPath?,
    val pose: PoseSequence,
)

fun visualFor(exerciseId: String): ExerciseVisual =
    requireNotNull(visualIndex[exerciseId]) { "Unknown exercise visual id: $exerciseId" }

data class PosePhaseMeta(val keyframeIndex: Int, val keyframeCount: Int, val label: String)

/** Captions can update independently of high-frequency canvas draws. */
fun samplePoseMeta(sequence: PoseSequence, phase01: Float): PosePhaseMeta {
    val index = sequence.moment(sequence.timeMs(phase01)).active
    return PosePhaseMeta(index, sequence.keyframes.size, sequence.keyframes[index].label)
}

fun samplePose(sequence: PoseSequence, phase01: Float, mirrorX: Boolean): SampledPose {
    val ms = sequence.timeMs(phase01)
    val moment = sequence.moment(ms)
    val frames = sequence.keyframes
    val raw = sequence.figureAt(moment)
    val figure = if (mirrorX) mirrorFigure(raw) else raw
    val heelLift = if (sequence.equipment == Equipment.CALF) POSE_GROUND_Y - raw.ankleR.y else 0f
    val groundGap = POSE_GROUND_Y - max(figure.ankleL.y, figure.ankleR.y)
    val supported = max(figure.wristL.y, figure.wristR.y) >= POSE_GROUND_Y || figure.head.y > 0.75f ||
        (sequence.equipment == Equipment.BOX && moment.from == 0 && moment.t == 0f)
    val airborne = if (supported || heelLift > 0f) 0f else groundGap / 0.12f
    return SampledPose(
        label = frames[moment.active].label,
        figure = figure,
        keyframeIndex = moment.active,
        keyframeCount = frames.size,
        racketTrail = sequence.racketTrail(ms, mirrorX),
        shuttle = sequence.flightAt(ms)?.let { sequence.samplePoseShuttle(it, moment, raw, mirrorX) },
        floorRipple = sequence.landing(moment, mirrorX),
        airborneFactor = airborne.coerceIn(0f, 1f),
        facingSign = if (mirrorX) -1f else 1f,
        equipment = equipmentStrokes(sequence.equipment, raw, moment, ms / sequence.durationMs, mirrorX),
        heelLift = heelLift,
        sideOn = sequence.sideOn,
    )
}

private fun PoseSequence.figureAt(moment: Moment): PoseFigure {
    val a = keyframes[moment.from]
    val b = keyframes[moment.to]
    return lerpFigureFk(a.figure, b.figure, moment.t, b.shot != ShuttleArc.NONE)
}

private fun PoseSequence.racketTrail(ms: Float, mirrorX: Boolean): List<VisualPoint> {
    if (keyframes.first().figure.racketTip == null) return emptyList()
    // A fixed 125 ms trail stays short even on a long six-corner route.
    val trail = ArrayList<VisualPoint>(6)
    for (i in 5 downTo 0) {
        val sample = figureAt(moment((ms - i * 25 + durationMs) % durationMs))
        val center = sample.strings()
        trail += if (mirrorX) mirrorPoint01(center) else center
    }
    val length = hypot(trail.last().x - trail.first().x, trail.last().y - trail.first().y)
    return if (length < 0.055f) emptyList() else trail
}

private fun PoseFigure.strings() = lerpPoint(wristR, requireNotNull(racketTip), 0.77f)

private fun PoseSequence.landing(moment: Moment, mirrorX: Boolean): FloorRipple? {
    if (moment.elapsed > 260f || equipment == Equipment.CALF) return null
    val cur = keyframes[moment.from].figure
    val prev = keyframes[(moment.from + keyframes.lastIndex) % keyframes.size].figure
    fun plants(p: VisualPoint, q: VisualPoint) =
        q.y == POSE_GROUND_Y && (p.y < POSE_GROUND_Y - 0.03f || abs(p.x - q.x) > 0.07f)
    val left = plants(prev.ankleL, cur.ankleL)
    val right = plants(prev.ankleR, cur.ankleR)
    val x = when {
        left && right -> (cur.ankleL.x + cur.ankleR.x) * 0.5f
        right -> cur.ankleR.x
        left -> cur.ankleL.x
        else -> return null
    }
    return FloorRipple(if (mirrorX) 1f - x else x, moment.elapsed / 260f)
}

/** One feed per authored hit, including the second hit in a follow-up drill. */
private data class Flight(val hit: PoseKeyframe, val incoming: Boolean, val t: Float, val flash: Float)

private fun PoseSequence.flightAt(ms: Float): Flight? {
    for ((i, index) in hits.withIndex()) {
        val hit = keyframes[index]
        val next = hits[(i + 1) % hits.size]
        val gap = arrivals[next] - arrivals[index] + if (next <= index) durationMs else 0
        val after = (ms - arrivals[index] + durationMs) % durationMs
        // Faster exit, more time to track the feed. Never overlap the next feed.
        val exit = min(gap * 0.43f, if (hit.shot == ShuttleArc.SMASH) 440f else 610f)
        if (after <= exit) return Flight(hit, false, after / exit, (1f - after / 155f).coerceAtLeast(0f))
        val before = gap - after
        val approach = min(gap * 0.55f, 950f)
        if (before > 0f && before <= approach) return Flight(keyframes[next], true, 1f - before / approach, 0f)
    }
    return null
}

private fun PoseSequence.samplePoseShuttle(
    flight: Flight, moment: Moment, pose: PoseFigure, mirrorX: Boolean,
): PoseShuttle {
    val (hit, incoming, t, flash) = flight
    val contact = hit.figure.strings()
    val arc = hit.shot
    if (incoming && arc.isServe) {
        // Hold the feathers until the swing starts, then drop the cork onto
        // the strings independently of the retreating non-racket hand.
        val releasing = keyframes[moment.to] === hit
        val hand = if (releasing) keyframes[moment.from].figure.wristL else pose.wristL
        val release = hand.offset(0.018f, 0.040f)
        val drop = if (releasing) moment.t else 0f
        val point = lerpPoint(release, contact, drop * drop)
        return PoseShuttle(if (mirrorX) mirrorPoint01(point) else point, PI.toFloat() / 2, min(1f, t * 6f), 0f)
    }
    val left = contact.x < hit.figure.head.x
    // Work toward the right edge in local space, including backhand contacts.
    val p = if (left) mirrorPoint01(contact) else contact
    val (start, control, end) = if (incoming) {
        val (start, control) = incomingArc(arc, p)
        Triple(start, control, p)
    } else {
        val (control, end) = outgoingArc(arc, p)
        Triple(p, control, end)
    }
    val progress = if (incoming) t else t * (1.75f - 0.75f * t)
    val point = quadBezier(start, control, end, progress)
    val tangent = quadBezierTangent(start, control, end, progress)
    val flip = left != mirrorX
    return PoseShuttle(
        position = if (flip) mirrorPoint01(point) else point,
        velocityAngleRad = atan2(tangent.y, if (flip) -tangent.x else tangent.x),
        alpha = min(1f, if (incoming) t * 6f else (1f - t) * 5f),
        impactFlash = flash,
    )
}

fun sampleCourtPoint(path: CourtDrillPath, phase01: Float, mirrorX: Boolean): VisualPoint =
    sampleCourtState(path, phase01, mirrorX).playerPosition

fun sampleCourtState(path: CourtDrillPath, phase01: Float, mirrorX: Boolean): SampledCourtState {
    val seq = path.sequence
    val ms = seq.timeMs(phase01)
    val stops = seq.stops
    val pts = path.waypoints
    val geom = path.geometry
    val route = if (mirrorX) geom.smoothRouteMirrored else geom.smoothRouteUnmirrored

    fun segment(time: Float) = stops.indexOfLast { seq.arrivals[it] <= time }
    fun player(time: Float, leg: Int): VisualPoint {
        val i = stops[leg]
        val start = seq.arrivals[i] + seq.keyframes[i].holdMs
        val end = if (leg == stops.lastIndex) seq.durationMs else seq.arrivals[stops[leg + 1]]
        val t = smoothstep((time - start) / (end - start))
        return maybeMirrorCourt(quadBezier(pts[leg], geom.controlPoints[leg], pts[leg + 1], t), mirrorX)
    }

    val leg = segment(ms)
    val atBase = pts[leg] == path.baseMarker
    val stop = stops[leg]
    // Keep the arrow pointing at the stroke until its caption advances, even
    // during early recovery. A ready stance at base previews the next run.
    val onStopCue = seq.moment(ms).active == stop
    val readyAtBase = atBase && seq.keyframes[stop].shot == ShuttleArc.NONE
    val highlight = when {
        pts[leg] == pts[leg + 1] -> leg // Stationary serve setup has no run to preview.
        onStopCue && !readyAtBase -> (leg + stops.lastIndex) % stops.size
        else -> leg
    }
    val trail = List(6) { k ->
        val time = (ms - (6 - k) * 40 + seq.durationMs) % seq.durationMs
        player(time, segment(time))
    }
    val pulse = (1f - (ms - seq.arrivals[stops[leg]]) / 330f).coerceIn(0f, 1f)
    val shuttle = seq.flightAt(ms)?.let { flight ->
        val target = requireNotNull(flight.hit.waypoint)
        val feeder = requireNotNull(path.shuttleStart)
        when {
            !flight.incoming -> lerpPoint(target, feeder, flight.t * (2f - flight.t))
            flight.hit.shot.isServe -> target
            else -> lerpPoint(feeder, target, flight.t)
        }
    }

    return SampledCourtState(
        playerPosition = player(ms, leg),
        playerTrail = trail,
        shuttlePosition = shuttle?.let { maybeMirrorCourt(it, mirrorX) },
        basePulse01 = if (atBase) pulse else 0f,
        cornerPulsePoint = if (atBase) null else maybeMirrorCourt(pts[leg], mirrorX),
        cornerPulse01 = if (atBase) 0f else pulse,
        smoothRoute = route,
        activeRoute = route.subList(highlight * CURVE_STEPS, (highlight + 1) * CURVE_STEPS + 1),
    )
}

/** Mirrors a list of half-court points across the centre line when [mirrorX] is true. */
fun mirroredCourtPoints(points: List<VisualPoint>, mirrorX: Boolean): List<VisualPoint> =
    if (!mirrorX) points else points.map { maybeMirrorCourt(it, mirrorX = true) }

/** Mirrors a single half-court point across the centre line when [mirrorX] is true. */
fun mirroredCourtPoint(point: VisualPoint, mirrorX: Boolean): VisualPoint =
    maybeMirrorCourt(point, mirrorX)

private fun incomingArc(arc: ShuttleArc, contact: VisualPoint): Pair<VisualPoint, VisualPoint> = when (arc) {
    ShuttleArc.OVERHEAD_CLEAR, ShuttleArc.SMASH -> Pair(
        VisualPoint(0.96f, 0.14f),
        VisualPoint((contact.x + 0.96f) * 0.5f, min(contact.y, 0.06f)),
    )
    ShuttleArc.DROP_NET -> Pair(
        VisualPoint(0.96f, 0.26f),
        VisualPoint((contact.x + 0.96f) * 0.5f, (contact.y + 0.16f) * 0.5f),
    )
    ShuttleArc.FLAT_DRIVE -> Pair(
        VisualPoint(0.97f, (contact.y + 0.04f).coerceIn(0.10f, 0.80f)),
        VisualPoint((contact.x + 0.97f) * 0.5f, contact.y),
    )
    ShuttleArc.DEFENCE_LIFT -> Pair(
        VisualPoint(0.95f, 0.08f),
        VisualPoint((contact.x + 0.95f) * 0.5f, (contact.y + 0.12f) * 0.5f),
    )
    ShuttleArc.SERVE, ShuttleArc.FLICK_SERVE, ShuttleArc.NONE -> error("No incoming feed for $arc")
}

private fun outgoingArc(arc: ShuttleArc, contact: VisualPoint): Pair<VisualPoint, VisualPoint> = when (arc) {
    ShuttleArc.OVERHEAD_CLEAR, ShuttleArc.DEFENCE_LIFT -> Pair(
        VisualPoint((contact.x + 0.96f) * 0.5f, 0.05f),
        VisualPoint(0.97f, 0.12f),
    )
    ShuttleArc.SMASH -> Pair(
        VisualPoint((contact.x + 0.96f) * 0.5f, (contact.y + 0.62f) * 0.45f),
        VisualPoint(0.97f, 0.72f),
    )
    ShuttleArc.DROP_NET -> Pair(
        VisualPoint((contact.x + 0.96f) * 0.52f, (contact.y - 0.05f).coerceAtLeast(0.08f)),
        VisualPoint(0.97f, (contact.y + 0.22f).coerceAtMost(0.80f)),
    )
    ShuttleArc.FLAT_DRIVE -> Pair(
        VisualPoint((contact.x + 0.97f) * 0.5f, (contact.y - 0.02f).coerceAtLeast(0.08f)),
        VisualPoint(0.98f, contact.y),
    )
    ShuttleArc.SERVE -> Pair(
        VisualPoint((contact.x + 0.96f) * 0.5f, 0.31f),
        VisualPoint(0.97f, 0.39f),
    )
    ShuttleArc.FLICK_SERVE -> Pair(
        VisualPoint((contact.x + 0.96f) * 0.5f, 0.16f),
        VisualPoint(0.97f, 0.24f),
    )
    ShuttleArc.NONE -> Pair(contact, contact)
}

private fun wrapPhase(phase: Float): Float {
    if (!phase.isFinite()) return 0f
    val mod = phase % 1f
    return if (mod < 0f) mod + 1f else mod
}

private fun smoothstep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

private fun lerpPoint(a: VisualPoint, b: VisualPoint, t: Float): VisualPoint =
    VisualPoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

private fun midpoint(a: VisualPoint, b: VisualPoint): VisualPoint =
    VisualPoint((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)

private fun quadBezier(p0: VisualPoint, p1: VisualPoint, p2: VisualPoint, t: Float): VisualPoint {
    val inv = 1f - t
    return VisualPoint(
        x = inv * inv * p0.x + 2f * inv * t * p1.x + t * t * p2.x,
        y = inv * inv * p0.y + 2f * inv * t * p1.y + t * t * p2.y,
    )
}

private fun quadBezierTangent(p0: VisualPoint, p1: VisualPoint, p2: VisualPoint, t: Float): VisualPoint =
    VisualPoint(
        x = 2f * (1f - t) * (p1.x - p0.x) + 2f * t * (p2.x - p1.x),
        y = 2f * (1f - t) * (p1.y - p0.y) + 2f * t * (p2.y - p1.y),
    )

private fun wrapAnglePi(radians: Float): Float {
    var a = radians
    val twoPi = (2.0 * PI).toFloat()
    while (a > PI.toFloat()) a -= twoPi
    while (a <= -PI.toFloat()) a += twoPi
    return a
}

/**
 * Interpolates a single limb/bone segment in polar coordinates (angle + length)
 * anchored at [origin] so swings and strides sweep in true circular arcs without
 * collapsing bone lengths mid-motion.
 */
private fun lerpBone(
    origin: VisualPoint,
    fromA: VisualPoint,
    toA: VisualPoint,
    fromB: VisualPoint,
    toB: VisualPoint,
    t: Float,
): VisualPoint {
    val dxA = toA.x - fromA.x
    val dyA = toA.y - fromA.y
    val dxB = toB.x - fromB.x
    val dyB = toB.y - fromB.y
    val lenA = hypot(dxA, dyA)
    val lenB = hypot(dxB, dyB)
    if (lenA < 1e-4f || lenB < 1e-4f) {
        return VisualPoint(
            origin.x + dxA + (dxB - dxA) * t,
            origin.y + dyA + (dyB - dyA) * t,
        )
    }
    val angA = atan2(dyA, dxA)
    val angB = atan2(dyB, dxB)
    val ang = angA + wrapAnglePi(angB - angA) * t
    val len = lenA + (lenB - lenA) * t
    return VisualPoint(
        x = origin.x + cos(ang) * len,
        y = origin.y + sin(ang) * len,
    )
}

/** Interpolate the pose from the pelvis outwards. Feet are targets, not the
 * ends of unconstrained rotating chains. This keeps a planted foot still even
 * as the hip moves over it. A moving foot clears the floor during a stride. */
private fun lerpFigureFk(a: PoseFigure, b: PoseFigure, progress: Float, hit: Boolean): PoseFigure {
    if (progress <= 0f) return a
    if (progress >= 1f) return b
    val lift = max(a.ankleL.y, a.ankleR.y) - max(b.ankleL.y, b.ankleR.y)
    val t = when {
        lift > 0.07f -> progress * (2f - progress)
        lift < -0.07f -> progress * progress
        else -> smoothstep(progress)
    }
    // Uncoil from hips to shoulder, then lead with the elbow and accelerate
    // the racket last. The strings reach the authored contact exactly at t=1.
    val swing = if (hit) smoothstep(progress) else t
    val hand = if (hit) smoothstep((progress - 0.12f) / 0.88f) else t
    val snap = if (hit) smoothstep((progress - 0.32f) / 0.68f) else t
    val midHipA = midpoint(a.hipL, a.hipR)
    val midHipB = midpoint(b.hipL, b.hipR)
    val midHip = lerpPoint(midHipA, midHipB, t)
    val hipL = lerpPoint(a.hipL, b.hipL, t)
    val hipR = lerpPoint(a.hipR, b.hipR, t)
    val neck = lerpBone(midHip, midHipA, a.neck, midHipB, b.neck, t)
    val head = lerpBone(neck, a.neck, a.head, b.neck, b.head, t)
    val shoulderL = lerpBone(neck, a.neck, a.shoulderL, b.neck, b.shoulderL, t)
    val shoulderR = lerpBone(neck, a.neck, a.shoulderR, b.neck, b.shoulderR, t)
    val elbowL = lerpBone(shoulderL, a.shoulderL, a.elbowL, b.shoulderL, b.elbowL, t)

    fun wrist(elbow: VisualPoint, e0: VisualPoint, w0: VisualPoint, e1: VisualPoint, w1: VisualPoint, u: Float): VisualPoint {
        if (w0 == w1) return w0
        val w = lerpBone(elbow, e0, w0, e1, w1, u)
        return VisualPoint(w.x.coerceIn(0.02f, 0.98f), w.y.coerceIn(0.025f, POSE_GROUND_Y))
    }
    val wristL = wrist(elbowL, a.elbowL, a.wristL, b.elbowL, b.wristL, t)
    // A forehand/backhand change passes in front of the chest. In projection
    // the grip travels across the body while the racket pivots above it.
    val changesSide = a.racketTip != null && b.racketTip != null &&
        (a.racketTip.x - a.head.x) * (b.racketTip.x - b.head.x) < 0f &&
        min(a.wristR.y, b.wristR.y) > 0.3f
    val elbowR = if (changesSide) {
        val elbow = lerpPoint(a.elbowR, b.elbowR, swing)
        elbow.copy(y = elbow.y + 0.22f * swing * (1f - swing))
    } else {
        lerpBone(shoulderR, a.shoulderR, a.elbowR, b.shoulderR, b.elbowR, swing)
    }
    val wristR = if (changesSide) {
        val grip = lerpPoint(a.wristR, b.wristR, hand)
        val drop = (0.56f - grip.y).coerceAtLeast(0f) * 4f * hand * (1f - hand)
        grip.copy(y = grip.y + drop)
    } else {
        wrist(elbowR, a.elbowR, a.wristR, b.elbowR, b.wristR, hand)
    }
    val racketTip = if (a.racketTip != null && b.racketTip != null) {
        // Leave headroom for the racket as it passes through vertical. Project
        // the hand and tip together so the shaft never changes length to fit.
        lerpBone(wristR, a.wristR, a.racketTip, b.wristR, b.racketTip, snap)
    } else null

    val overhead = max(0f, 0.02f - (racketTip?.y ?: 1f))
    val grip = wristR.copy(y = wristR.y + overhead)
    val tip = racketTip?.copy(y = racketTip.y + overhead)

    // During a shuffle, move the leading foot before drawing the other one in.
    // Keep hops and single-foot strides on their own authored timing.
    val shuffle = a.ankleL.y == POSE_GROUND_Y && a.ankleR.y == POSE_GROUND_Y &&
        b.ankleL.y == POSE_GROUND_Y && b.ankleR.y == POSE_GROUND_Y &&
        a.ankleL != b.ankleL && a.ankleR != b.ankleR
    val leadLeft = b.ankleL.x < a.ankleL.x

    fun step(start: VisualPoint, end: VisualPoint, freeFoot: VisualPoint, leading: Boolean): VisualPoint {
        if (start == end) return start
        if (start.y != POSE_GROUND_Y || end.y != POSE_GROUND_Y) {
            // The free leg in a hinge or dead bug follows a circular arc.
            if (min(start.y, end.y) < 0.7f) return freeFoot
            return lerpPoint(start, end, t)
        }
        val distance = abs(end.x - start.x)
        val stride = if (shuffle) smoothstep(progress * 2f - if (leading) 0f else 1f) else t
        val foot = lerpPoint(start, end, stride)
        return foot.copy(y = foot.y - 4f * stride * (1f - stride) * min(0.065f, distance * 0.32f))
    }
    val kneeL = lerpBone(hipL, a.hipL, a.kneeL, b.hipL, b.kneeL, t)
    val kneeR = lerpBone(hipR, a.hipR, a.kneeR, b.hipR, b.kneeR, t)
    val ankleL = step(a.ankleL, b.ankleL, lerpBone(kneeL, a.kneeL, a.ankleL, b.kneeL, b.ankleL, t), leadLeft)
    val ankleR = step(a.ankleR, b.ankleR, lerpBone(kneeR, a.kneeR, a.ankleR, b.kneeR, b.ankleR, t), !leadLeft)
    return PoseFigure(head, neck, shoulderL, shoulderR, elbowL, elbowR, wristL, grip,
        hipL, hipR, kneeL, kneeR, ankleL, ankleR, tip)
}

private fun mirrorPoint01(p: VisualPoint): VisualPoint = VisualPoint(1f - p.x, p.y)

internal fun mirrorFigure(f: PoseFigure): PoseFigure = PoseFigure(
    head = mirrorPoint01(f.head),
    neck = mirrorPoint01(f.neck),
    shoulderL = mirrorPoint01(f.shoulderL),
    shoulderR = mirrorPoint01(f.shoulderR),
    elbowL = mirrorPoint01(f.elbowL),
    elbowR = mirrorPoint01(f.elbowR),
    wristL = mirrorPoint01(f.wristL),
    wristR = mirrorPoint01(f.wristR),
    hipL = mirrorPoint01(f.hipL),
    hipR = mirrorPoint01(f.hipR),
    kneeL = mirrorPoint01(f.kneeL),
    kneeR = mirrorPoint01(f.kneeR),
    ankleL = mirrorPoint01(f.ankleL),
    ankleR = mirrorPoint01(f.ankleR),
    racketTip = f.racketTip?.let(::mirrorPoint01),
)

private fun maybeMirrorCourt(p: VisualPoint, mirrorX: Boolean): VisualPoint =
    if (!mirrorX) p else VisualPoint(Court.WIDTH_DOUBLES.toFloat() - p.x, p.y)
