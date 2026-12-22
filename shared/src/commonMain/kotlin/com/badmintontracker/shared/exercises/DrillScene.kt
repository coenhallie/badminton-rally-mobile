package com.badmintontracker.shared.exercises

import kotlin.math.hypot

/** A still from the guide, without starting a clock for each library row.
 * Shadow drills are distinguished by their route. For strokes show contact,
 * and for conditioning show the first change from the setup position. */
fun drillThumbnail(exerciseId: String, mirrorX: Boolean): List<DrillShape> {
    val visual = visualFor(exerciseId)
    val court = visual.courtPath
    val hit = visual.pose.hits.firstOrNull()
    if (court != null && hit == null) {
        return drillCourt(court, sampleCourtState(court, 0f, mirrorX), mirrorX)
    }
    val action = visual.pose.phaseAt(hit ?: 1)
    return drillAthlete(samplePose(visual.pose, action, mirrorX))
}

/**
 * Shared vector artwork in a centred unit square. The background bleeds past the
 * square for wide tiles. Both platforms only have to paint paths and ellipses.
 */
class DrillGradient internal constructor(
    val start: VisualPoint, val end: VisualPoint, val middleRgb: Int, val endRgb: Int,
)

class DrillShape internal constructor(
    val points: List<VisualPoint>,
    val rgb: Int,
    val alpha: Float,
    val gradient: DrillGradient? = null,
    /** Zero fills the shape, a positive width strokes it. */
    val width: Float = 0f,
    val dashed: Boolean = false,
    /** For ellipses, points contains just the centre. */
    val radiusX: Float = 0f,
    val radiusY: Float = 0f,
)

internal const val MINT = 0x59ffad
internal const val GOLD = 0xffdc66
internal const val WHITE = 0xedfff9
internal const val INK = 0x04141c

internal operator fun VisualPoint.plus(v: VisualPoint) = VisualPoint(x + v.x, y + v.y)
internal operator fun VisualPoint.minus(v: VisualPoint) = VisualPoint(x - v.x, y - v.y)
internal operator fun VisualPoint.times(k: Float) = VisualPoint(x * k, y * k)
internal fun VisualPoint.length() = hypot(x, y)
internal fun VisualPoint.unit(): VisualPoint {
    val length = length()
    return if (length < 0.0001f) VisualPoint(0f, 1f) else this * (1f / length)
}
internal fun VisualPoint.normal() = VisualPoint(-y, x)
internal fun VisualPoint.offset(dx: Float, dy: Float) = VisualPoint(x + dx, y + dy)
internal fun VisualPoint.towards(other: VisualPoint, t: Float) = this + (other - this) * t

internal class DrillDrawing(background: List<DrillShape> = emptyList()) {
    val shapes = ArrayList<DrillShape>(background.size + 88).apply { addAll(background) }

    fun fill(rgb: Int, vararg points: VisualPoint, alpha: Float = 1f, light: DrillGradient? = null) {
        shapes.add(DrillShape(points.asList(), rgb, alpha, light))
    }

    fun stroke(rgb: Int, width: Float, points: List<VisualPoint>, alpha: Float = 1f, dashed: Boolean = false) {
        shapes.add(DrillShape(points, rgb, alpha, width = width, dashed = dashed))
    }

    fun line(a: VisualPoint, b: VisualPoint, width: Float, rgb: Int, alpha: Float = 1f) {
        stroke(rgb, width, listOf(a, b), alpha)
    }

    fun oval(
        center: VisualPoint, rx: Float, ry: Float, rgb: Int, alpha: Float = 1f,
        width: Float = 0f, light: DrillGradient? = null,
    ) {
        shapes.add(DrillShape(listOf(center), rgb, alpha, light, width, radiusX = rx, radiusY = ry))
    }

    fun dot(p: VisualPoint, radius: Float, rgb: Int, alpha: Float = 1f) =
        oval(p, radius, radius, rgb, alpha)

    fun backdrop() {
        fill(0x0a191e, VisualPoint(-6f, -2f), VisualPoint(7f, -2f), VisualPoint(7f, 3f), VisualPoint(-6f, 3f),
            light = DrillGradient(VisualPoint(0.5f, 0f), VisualPoint(0.5f, 1f), 0x193d3e, 0x0c2024))
    }
}
