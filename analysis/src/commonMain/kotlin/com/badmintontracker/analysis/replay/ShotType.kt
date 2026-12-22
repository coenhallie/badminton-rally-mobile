package com.badmintontracker.analysis.replay

import kotlin.math.abs
import kotlin.math.hypot

/** Flight shape, independent of hand, grip, outcome or the animated body. */
enum class ShotType { CLEAR, LIFT, DROP, SMASH, DRIVE, NET }

/** Direction and destination require a complete flight. A fast, descending
 * overhead across the net can be recognised before the receiver hits it. */
internal fun Flight.shotType(
    hit: RacketContact, next: RacketContact?, end: Double, gaps: List<VideoContactWindow>,
): ShotType? {
    val clearance = clearance ?: return null
    if (!isExchange || path.size < 8 || clearance < .03) return null
    val (start, a) = path.first()
    val (finish, b) = path.last()
    val duration = finish - start
    if (hit.time != start || a.distance(hit.point) > .18 || finish > end ||
        duration !in .22..2.6 || a.z*b.z >= 0 || minOf(abs(a.z), abs(b.z)) < .4 ||
        gaps.any { it.start < finish && it.end > start }) return null
    if (next != null && next.time < finish) return null
    val received = next != null && next.time == finish && b.distance(next.point) <= .18
    val lowEnd = b.y in 0.0.. .12 && path[path.lastIndex-1].point.y > b.y
    var peak = a.y
    for (i in 1..path.lastIndex) {
        val current = path[i]
        val prior = path[i-1]
        if (current.time - prior.time !in .001..MAX_GAP ||
            (current.point.z - prior.point.z) * a.z >= 0) return null
        peak = maxOf(peak, current.point.y)
    }
    val initial = path.firstOrNull { it.time - start >= .08 } ?: return null
    val vertical = (initial.point.y - a.y) / (initial.time - start)
    val speed = hypot(a.x - b.x, a.z - b.z) / duration
    val deep = abs(b.z) >= 4.25
    val short = abs(b.z) <= 2.0
    val highArc = peak >= 3.5 && duration >= 1.0 && vertical >= 2.5
    if (!received && !lowEnd) {
        return if (a.y in 2.1..3.5 && vertical <= -1.5 && speed >= 18 && a.y - b.y >= .9 &&
            clearance <= 1.0 && duration <= .60 && abs(b.z) >= 1.5 &&
            b.y < path[path.lastIndex-1].point.y) ShotType.SMASH else null
    }
    return when {
        highArc && deep && a.y >= 2.0 && abs(a.z) >= 2.5 -> ShotType.CLEAR
        highArc && deep && a.y <= 1.5 && abs(a.z) <= 2.5 -> ShotType.LIFT
        a.y >= 2.1 && vertical <= -1.0 && speed >= 14 && a.y - b.y >= .9 &&
            clearance <= 1.15 && duration <= .75 -> ShotType.SMASH
        short && abs(a.z) >= 3 && a.y >= 2.0 && peak <= a.y + .35 &&
            clearance <= .55 && speed <= 10 && b.y <= 1.4 -> ShotType.DROP
        short && abs(a.z) <= 2 && a.y <= 1.55 && peak <= 2.05 &&
            clearance <= .38 && speed <= 6 && b.y <= 1.5 -> ShotType.NET
        received && speed >= 10 && peak <= 2.25 && clearance <= .6 &&
            a.y in .9..2.0 && abs(a.y - b.y) <= .65 -> ShotType.DRIVE
        else -> null
    }
}
