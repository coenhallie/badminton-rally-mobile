package com.badmintontracker.analysis.replay

import kotlin.math.abs

/** A few pixels of ankle noise can move the far player by tens of centimetres.
 * Call only with three consecutive source frames. Keep all lateral movement. */
internal fun farDepth(
    left: TimedPoint, current: TimedPoint, right: TimedPoint,
    earlier: TimedPoint? = null, later: TimedPoint? = null,
): ReplayPoint {
    val p = current.point
    val before = current.time - left.time
    val after = right.time - current.time
    if (before !in .001.. .05 || after !in .001.. .05) return p
    val a = left.point
    val b = right.point
    val dt = before + after
    if (a.z !in -7.6..-.5 || p.z !in -7.6..-.5 || b.z !in -7.6..-.5 ||
        abs(a.x - p.x) > .32 || abs(b.x - p.x) > .32 || a.distance(b) > .10 + 6 * dt) return p
    val depth = a.z + (b.z - a.z) * before / dt
    val delta = depth - p.z
    if (abs(delta) >= 1.0) return p
    // Keep genuine stops and lunges. Require a reversal exceeding the same
    // 8 m/s motion bound on both legs, with four independent neighbours.
    if (abs(delta) in .14.. .40 && earlier != null && later != null &&
        abs(p.z - a.z) > 8 * before && abs(b.z - p.z) > 8 * after &&
        (p.z - a.z) * (b.z - p.z) < 0 &&
        left.time - earlier.time in .001.. .05 && later.time - right.time in .001.. .05 &&
        abs(b.z - a.z) <= 5 * (before + after)) {
        fun follows(s: TimedPoint, adjacent: ReplayPoint): Boolean {
            val expected = a.z + (b.z - a.z) * (s.time - left.time) / (before + after)
            return s.point.z in -7.6..-.5 && abs(s.point.x - adjacent.x) <= .32 &&
                abs(expected - s.point.z) <= .045
        }
        if (follows(earlier, a) && follows(later, b)) return p.copy(z = depth)
    }
    return p.copy(z = p.z + (.5 * delta).coerceIn(-.25, .25))
}

/**
 * Bend a linear near-player estimate halfway towards cubic Hermite interpolation.
 * Source-time velocities on both edges let the player slow down or reverse.
 * Only use this inside an already accepted gap, with a consecutive observation
 * outside each edge. Distant ankle detections are too noisy for this estimate.
 */
internal fun ReplayPoint.withNearMotion(
    a: TimedPoint, b: TimedPoint, time: Double, previous: TimedPoint, next: TimedPoint,
): ReplayPoint {
    val dt = b.time - a.time
    val before = a.time - previous.time
    val after = next.time - b.time
    if (dt !in .10.. .45 || time <= a.time || time >= b.time ||
        before !in .001.. .05 || after !in .001.. .05) return this
    fun valid(p: ReplayPoint) = p.z in .5..7.6 && abs(p.x) <= 3.8
    if (!valid(a.point) || !valid(b.point) || !valid(previous.point) || !valid(next.point) ||
        abs(previous.point.x - a.point.x) > .32 || abs(next.point.x - b.point.x) > .32) return this

    val incoming = (a.point.z - previous.point.z) / before
    val outgoing = (next.point.z - b.point.z) / after
    val average = (b.point.z - a.point.z) / dt
    if (maxOf(abs(incoming), abs(outgoing), abs(average)) > 8.0) return this
    val u = (time - a.time) / dt
    val bend = dt * u * (1 - u) * ((1 - u) * (incoming - average) - u * (outgoing - average))
    val depth = z + (.5 * bend).coerceIn(-.10, .10)
    return if (depth in .5..7.6) copy(z = depth) else this
}
