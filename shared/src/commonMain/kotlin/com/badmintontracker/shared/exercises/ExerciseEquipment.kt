package com.badmintontracker.shared.exercises

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal enum class Equipment {
    NONE, CALF, SHOULDER_BAND, LEVER, TOWEL, WEIGHT, KNEE_BAND, BENCH,
    ROPE, MEDICINE_BALL, BOX, ROW_BAND, PALLOF_BAND, TENNIS_BALL, CONES,
}

/** Equipment is attached to the live joints. The two native canvases only
 * need round-ended strokes and discs, even for the rotating rope. */
internal fun equipmentStrokes(
    equipment: Equipment,
    pose: PoseFigure,
    moment: Moment,
    phase: Float,
    mirror: Boolean,
): List<PoseStroke> {
    if (equipment == Equipment.NONE || equipment == Equipment.CALF) return emptyList()
    val strokes = mutableListOf<PoseStroke>()
    fun point(p: VisualPoint) = if (mirror) VisualPoint(1f - p.x, p.y) else p
    fun line(a: VisualPoint, b: VisualPoint, width: Float = 0.016f, accent: Boolean = true) {
        strokes += PoseStroke(point(a), point(b), width, accent)
    }
    fun disc(p: VisualPoint, width: Float) = line(p, p, width)
    fun platform(left: Float, right: Float, height: Float) {
        line(VisualPoint(left, height), VisualPoint(right, height), 0.03f, false)
        for (x in listOf(left + 0.02f, right - 0.02f)) {
            line(VisualPoint(x, height), VisualPoint(x, POSE_GROUND_Y), 0.022f, false)
        }
    }
    val l = pose.wristL
    val r = pose.wristR
    val hands = VisualPoint((l.x + r.x) / 2f, (l.y + r.y) / 2f)
    val turn = moment.t * moment.t * (3f - 2f * moment.t)
    val amount = if (moment.from == 0) turn else 1f - turn
    when (equipment) {
        Equipment.SHOULDER_BAND -> line(l, r, 0.012f)
        Equipment.LEVER -> {
            val angle = (amount - 0.5f) * 2.25f
            val end = VisualPoint(r.x + sin(angle) * 0.18f, r.y - cos(angle) * 0.18f)
            line(r, end)
            disc(end, 0.054f)
        }
        Equipment.TOWEL -> {
            line(l, r, 0.043f)
            line(l, r, 0.012f, false)
        }
        Equipment.WEIGHT -> {
            line(r.copy(x = r.x - 0.044f), r.copy(x = r.x + 0.044f), 0.016f, false)
            disc(r.copy(x = r.x - 0.043f), 0.052f)
            disc(r.copy(x = r.x + 0.043f), 0.052f)
        }
        Equipment.KNEE_BAND -> line(VisualPoint(0.94f, 0.66f), pose.kneeL, 0.028f)
        Equipment.BENCH -> platform(0.10f, 0.31f, 0.70f)
        Equipment.BOX -> platform(0.13f, 0.35f, 0.77f)
        Equipment.ROPE -> {
            // The rope clears the shoes at the apex and passes over the head on landing.
            var prev = l
            val depth = cos(2f * PI.toFloat() * phase)
            val radius = if (depth > 0f) 0.43f else 0.52f
            for (i in 1..20) {
                val angle = i * PI.toFloat() / 20f
                val next = VisualPoint(hands.x - (r.x - l.x) * 0.5f * cos(angle), hands.y - radius * depth * sin(angle))
                line(prev, next, 0.012f)
                prev = next
            }
        }
        Equipment.MEDICINE_BALL -> disc(hands, 0.105f)
        Equipment.ROW_BAND -> line(r, VisualPoint(0.97f, 0.35f))
        Equipment.PALLOF_BAND -> line(VisualPoint(0.06f, 0.40f), hands)
        Equipment.TENNIS_BALL -> {
            val start = if (moment.from == 0) 0.79f else 0.21f
            val t = moment.t
            disc(VisualPoint(start + (1f - 2f * start) * t, 0.31f - 0.95f * t * (1f - t)), 0.052f)
        }
        Equipment.CONES -> for (x in listOf(0.12f, 0.88f)) {
            val top = VisualPoint(x, 0.81f)
            line(top, VisualPoint(x - 0.026f, POSE_GROUND_Y), 0.023f)
            line(top, VisualPoint(x + 0.026f, POSE_GROUND_Y), 0.023f)
        }
        Equipment.NONE, Equipment.CALF -> Unit
    }
    return strokes
}
