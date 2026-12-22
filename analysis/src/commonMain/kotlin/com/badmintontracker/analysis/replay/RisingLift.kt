package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.raw.RawInference
import kotlin.math.hypot

/**
 * Retry one high opening lift when the direct track has a short gap on
 * ascent. A shuttle box inside the gap must agree with the independent fit.
 * Stop at the first loss and never infer a receiver contact from the arc.
 */
internal fun ReplayCamera.recoverOpeningLift(
    raw: RawInference, players: List<PlayerSelection>, start: Double, until: Double,
): Flight? {
    val frames = raw.frames
    fun time(i: Int) = frames[i].timestamp
    fun point(i: Int) = raw.pixel(i)?.let { raw.stabilized(it, time(i)) }
    val at = frames.binarySearch { it.timestamp.compareTo(start) }
    val first = if (at < 0) -at-1 else at
    var last = -1
    for (right in first until frames.size) {
        if (time(right) >= until || time(right) > start + 1.5) break
        if (raw.pixel(right) == null) continue
        val left = last
        last = right
        if (left < first + 3 || time(right)-time(left) <= MAX_GAP ||
            !raw.resumesInFlight(left, right, start, until)) continue
        val a = point(left) ?: continue
        val b = point(right) ?: continue
        if (a.y - b.y < 600 * scale * (time(right)-time(left))) continue

        // Trace the steep ascent back to the actual turn, never to an
        // arbitrary first frame after a loss of visibility.
        var launch = left
        while (launch > first && time(left) - time(launch) < .25) {
            val here = point(launch) ?: return null
            val before = point(launch-1) ?: return null
            if (before.y < here.y) break
            launch--
        }
        if (launch <= first || left - launch < 3 || time(left)-time(launch) > .25) continue
        val origin = point(launch) ?: continue
        if (origin.y - a.y < 1000 * scale * (time(left)-time(launch))) continue

        val (check, held) = raw.shuttleCheck(left+1 until right) ?: continue
        if (time(check)-time(left) > MAX_GAP || time(right)-time(check) > MAX_GAP) continue
        if (held.y !in b.y..a.y) continue

        val arc = mutableListOf<Observation>()
        for (i in launch until frames.size) {
            val t = time(i)
            if (t >= until || t-time(launch) > 2.5) break
            val back = raw.camera?.at(t)?.let(::invert3x3)
            if (raw.camera != null && back == null) break
            if (i == check) {
                arc.add(Observation(t, held, .0, emptyList(), emptyList()))
                continue
            }
            if (raw.pixel(i) == null) continue
            val sample = raw.observation(frames[i], back, players) ?: break
            val p = arc.lastOrNull()
            if (p != null && (t - p.time > MAX_GAP || (i > right &&
                    hypot(sample.pixel.x - p.pixel.x, sample.pixel.y - p.pixel.y) > 3000 * scale * (t-p.time)))) break
            arc.add(sample)
        }
        if (arc.size < 16 || arc.last().time - time(launch) < .8) return null
        val top = arc.minBy { it.pixel.y }
        if (top.time <= time(right) || arc.last().time - top.time < .18 ||
            arc.last().pixel.y - top.pixel.y < 40 * scale) return null
        val fit = fit(arc) ?: return null
        val from = fit.path.first().point
        val to = fit.path.last().point
        if (!withinReach(arc.first(), from) || from.y !in .3..2.0 || from.z * to.z >= 0 ||
            to.y < 3.5 || fit.pixelError > 4 * scale) return null
        for ((i, sample) in arc.withIndex()) {
            val q = project(fit.path[i].point) ?: return null
            if (hypot(q.x - sample.pixel.x, q.y - sample.pixel.y) > 15 * scale) return null
        }
        return fit.copy(recovered = true)
    }
    return null
}
