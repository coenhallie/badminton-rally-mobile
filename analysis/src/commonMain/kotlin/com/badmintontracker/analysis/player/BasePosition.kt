package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.Point
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/** One rally's span in the analysed video, seconds. [index] is the 1-based rally number. */
data class RallyWindow(val index: Int, val startSeconds: Double, val endSeconds: Double) {
    val isBounded: Boolean get() = startSeconds.isFinite() && endSeconds.isFinite() && endSeconds > startSeconds

    /**
     * The frames this window covers, widened to whole frames at both ends. The
     * one conversion the base position and the heatmap share, so the two
     * cannot mean different frames by the same rally.
     */
    fun frames(fps: Double): IntRange =
        if (!fps.isFinite() || fps <= 0.0 || !isBounded) IntRange.EMPTY
        else floor(startSeconds * fps).toInt()..ceil(endSeconds * fps).toInt()
}

/**
 * Where the player stood in one rally.
 *
 * [coverage] is the share of the window's frames that produced a position,
 * the same quality figure the heatmap reports: the number stands on the
 * ankles, and a rally where the player was found in a fifth of its frames is
 * a different kind of fact from one where they were found in all of them.
 */
data class RallyBase(val index: Int, val position: Point, val samples: Int, val coverage: Double, val reliable: Boolean = coverage >= .5)

/**
 * The per-rally bases and, across all of them, the match's.
 *
 * [overall] pools each sample in a reliable rally once. A longer rally has
 * more weight. Uncertain rallies keep their markers for inspection.
 */
data class BasePositions(val rallies: List<RallyBase>, val overall: Point?)

/** Keep the pooled target when restricting the chart's points to the coaching sample. */
internal fun BasePositions.reliableOnly(): BasePositions =
    if (rallies.all { it.reliable }) this else copy(rallies = rallies.filter { it.reliable })

/**
 * Median court position of the near player, per rally.
 *
 * The median, per axis, because the question is where the player plays FROM,
 * and a median is the one summary that a lunge to the net or a scramble to
 * the back corner cannot drag around. Measured on the corpus this is the most
 * stable number the track supports: two different pose models put a rally's
 * median within 1-2 cm of each other, on a track whose standing-still noise
 * is a 1.7 cm standard deviation (docs/plans/2026-09-08-more-pose-metrics-research.md, §4).
 *
 * A rally counts only when it is [RallyWindow.isBounded] and holds at least
 * [minSeconds] of samples. Clips recovered from disk without their index have
 * no bounds, and a rally the player was barely found in would report a
 * median of a handful of frames as if it were a base.
 *
 * Records without timestamps use the nominal frame rate. The app uses
 * the original presentation clock whenever it was recorded.
 */
fun basePositions(
    track: PlayerTrack,
    fps: Double,
    windows: List<RallyWindow>,
    minSeconds: Double = MIN_RALLY_SECONDS,
): BasePositions = timedBases(track, CourtClock(fps), windows, minSeconds)

internal fun timedBases(
    track: PlayerTrack, clock: CourtClock, windows: List<RallyWindow>,
    minSeconds: Double = MIN_RALLY_SECONDS,
    eligible: (RallyWindow) -> Boolean = { true },
): BasePositions {
    val fps = clock.fps
    if (!fps.isFinite() || fps <= 0.0 || !minSeconds.isFinite() || track.samples.isEmpty() || windows.isEmpty()) {
        return BasePositions(emptyList(), null)
    }
    val minSamples = max(1, ceil(minSeconds * fps).toInt())
    val input = track.samples
    val sorted = if (clock.times != null) {
        input.orderedUnique()
    } else if ((1 until input.size).any { input[it].frame < input[it - 1].frame }) {
        input.sortedBy { it.frame }
    } else {
        input
    }
    val xs = DoubleArray(sorted.size)
    val ys = DoubleArray(sorted.size)
    var overallCount = 0
    var countedThrough = -1
    val rallies = ArrayList<RallyBase>()
    for (w in windows.sortedBy { it.startSeconds }) {
        if (!w.isBounded) continue
        val frames = clock.frames(w)
        if (frames.isEmpty()) continue
        val first = frames.first
        val last = frames.last
        val from = lowerBound(sorted, first)
        val to = upperBound(sorted, last)
        val count = to - from
        if (count == 0) continue
        val coverage = count.toDouble() / (last - first + 1)
        val supported = if (clock.times == null) {
            if (count < minSamples) continue
            val third = (last - first) / 3
            sorted[from].frame <= first + third && sorted[to - 1].frame >= last - third
        } else {
            val observed = (from until to).sumOf { clock.duration(sorted[it].frame) }
            if (observed + 1e-6 < minSeconds) continue
            // A high proportion of the available frames can conceal a long
            // missing interval. Require both elapsed time and frame coverage.
            val span = clock.delta(first, last)
            val third = span / 3 + 1e-6
            observed + 1e-6 >= .5 * (span + clock.duration(last)) &&
                clock.delta(first, sorted[from].frame) <= third &&
                clock.delta(sorted[to - 1].frame, last) <= third
        }
        val reliable = coverage >= .5 && supported && eligible(w)
        val rx = DoubleArray(count)
        val ry = DoubleArray(count)
        for (i in from until to) {
            val pos = sorted[i].courtPosition
            rx[i - from] = pos.x
            ry[i - from] = pos.y
            if (reliable && i > countedThrough) {
                xs[overallCount] = pos.x
                ys[overallCount++] = pos.y
            }
        }
        if (reliable) countedThrough = max(countedThrough, to - 1)
        rallies += RallyBase(
            index = w.index,
            position = Point(median(rx), median(ry)),
            samples = count,
            coverage = coverage.coerceAtMost(1.0), reliable = reliable,
        )
    }
    val overall = if (overallCount == 0) null else Point(median(xs, overallCount), median(ys, overallCount))
    return BasePositions(rallies, overall)
}

/** The shortest rally worth a base: a serve and one return. */
const val MIN_RALLY_SECONDS: Double = 1.0

private fun lowerBound(sorted: List<PlayerSample>, targetFrame: Int): Int {
    var lo = 0
    var hi = sorted.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (sorted[mid].frame < targetFrame) lo = mid + 1 else hi = mid
    }
    return lo
}

private fun upperBound(sorted: List<PlayerSample>, targetFrame: Int): Int {
    var lo = 0
    var hi = sorted.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (sorted[mid].frame <= targetFrame) lo = mid + 1 else hi = mid
    }
    return lo
}

private fun median(values: DoubleArray, n: Int = values.size): Double {
    values.sort(0, n)
    return if (n % 2 == 1) values[n / 2] else (values[n / 2 - 1] + values[n / 2]) / 2.0
}
