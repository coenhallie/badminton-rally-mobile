package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.Point
import kotlin.math.abs
import kotlin.math.hypot

/** Frame IDs in pose archives can start at one. Never rebase them by rounding a timestamp. */
internal class CourtClock(
    val fps: Double,
    val first: Int = 0,
    val times: DoubleArray? = null,
    val breaks: Set<Int> = emptySet(),
    val frameCount: Int? = times?.size,
) {
    private val validFps = fps.isFinite() && fps > 0.0
    fun time(frame: Int) = times?.getOrNull(frame - first) ?: if (validFps) (frame - first) / fps else 0.0
    fun frames(w: RallyWindow): IntRange {
        if (!w.isBounded) return IntRange.EMPTY
        val pts = times ?: run {
            if (!validFps) return IntRange.EMPTY
            return w.frames(fps).let { range ->
                // Padded detector clips can extend beyond either end of a
                // timing-only recording. Count only frames the camera recorded.
                val count = frameCount
                if (count == null) (first + range.first)..(first + range.last)
                else if (count <= 0 || range.last < 0 || range.first >= count) IntRange.EMPTY
                else (first + maxOf(0, range.first))..(first + minOf(count - 1, range.last))
            }
        }
        val a = pts.asList().binarySearch(w.startSeconds - 1e-7)
        val b = pts.asList().binarySearch(w.endSeconds + 1e-7)
        return first + (if (a < 0) -a-1 else a)..first + (if (b < 0) -b-2 else b)
    }

    fun delta(start: Int, end: Int) = time(end) - time(start)
    fun duration(frame: Int): Double {
        if (!validFps) return 0.0
        val nominal = 1.0 / fps
        val next = times?.getOrNull(frame + 1 - first) ?: return nominal
        return (next - time(frame)).coerceAtMost(1.5 * nominal)
    }

    fun continuous(start: Int, end: Int): Boolean {
        if (end < start || delta(start,end) > .240001) return false
        if (breaks.isEmpty() && times == null) return true
        return (start+1..end).all { it !in breaks && delta(it-1,it) <= .12 }
    }
}

internal fun Point.inGrid(m: Double = NearPlayerSelector.OUT_OF_COURT_MARGIN_M) =
    x in -m..Court.WIDTH_DOUBLES+m && y in -m..Court.LENGTH+m

internal fun Point.distance(other: Point) = hypot(x - other.x, y - other.y)

/** A single position per frame, retaining the first observation on ties.
 * Already ordered phone tracks need neither a sort nor a hash set. */
internal fun List<PlayerSample>.orderedUnique(): List<PlayerSample> {
    for (i in 1 until size) {
        if (this[i].frame <= this[i - 1].frame) {
            val ordered = sortedBy { it.frame }
            return ordered.filterIndexed { j, s -> j == 0 || s.frame != ordered[j - 1].frame }
        }
    }
    return this
}

/** The heatmap and the drill profile use this same stream. Only gaps between
 * compatible observations receive estimates. No synthetic samples enter the track. */
internal fun dwell(
    samples: List<PlayerSample>, clock: CourtClock, within: RallyFrames?,
    estimates: Boolean, accept: (Point, Double, Boolean) -> Unit,
) {
    var prior: PlayerSample? = null
    for (s in samples) {
        val p = s.courtPosition
        val f = s.frame
        if (!p.inGrid() || (within != null && within.endOf(f) == null)) {
            prior = null
            continue
        }
        val last = prior
        if (last != null && f <= last.frame) continue
        prior = s
        accept(p,clock.duration(f),false)
        if (!estimates || last == null || f == last.frame + 1) continue
        val a = last.courtPosition
        val dt = clock.delta(last.frame,f)
        val net = Court.LENGTH / 2
        if (dt <= 0 || !clock.continuous(last.frame,f) ||
            (within != null && !within.sameRally(last.frame,f)) ||
            abs(a.y-net) < .1 || abs(p.y-net) < .1 || (a.y-net)*(p.y-net) <= 0 ||
            a.distance(p) > MAX_PLAUSIBLE_SPEED_MPS * dt ||
            a.x !in -1.0..Court.WIDTH_DOUBLES + 1 || p.x !in -1.0..Court.WIDTH_DOUBLES + 1) continue
        for (i in last.frame+1 until f) {
            val part = clock.delta(last.frame,i) / dt
            accept(Point(a.x + (p.x-a.x)*part, a.y + (p.y-a.y)*part), clock.duration(i),true)
        }
    }
}
