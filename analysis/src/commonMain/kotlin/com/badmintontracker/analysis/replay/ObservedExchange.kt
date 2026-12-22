package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.Phase1Output
import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.CourtKeypoints
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.rally.RALLY_GAP_SECONDS
import com.badmintontracker.analysis.rally.Rally
import com.badmintontracker.analysis.raw.RawInference
import kotlin.math.abs
import kotlin.math.hypot

private const val MIN_RUN = 1.5
private const val MAX_RETURN_GAP = .75
private const val LEG_SECONDS = .24
private enum class ReturnContext { STANDALONE, BETWEEN_FITS, AT_FIT_EDGE }

/** Either player's depth may support a review. This cannot decide who hit the
 * shuttle, assign a stroke or create a 3D contact. */
private fun RawInference.withinReach(
    view: ReplayCamera, players: List<PlayerSelection>, frame: Int, pixel: Point, besideFit: Boolean,
): Boolean = players.any { player ->
    val feet = player.track.samples
    fun reachable(foot: Point): Boolean {
        val z = foot.y - Court.LENGTH / 2
        if (abs(z) < .35 || (z > 0) != (player.side == CourtSide.NEAR)) return false
        val hit = view.atDepth(pixel, z) ?: return false
        return hit.y in .4..3.3 && abs(hit.x) <= 3.65 && abs(hit.x - (foot.x - Court.WIDTH_DOUBLES / 2)) <= 1.75
    }
    val id = frames[frame].frame
    val index = feet.binarySearch { it.frame.compareTo(id) }
    if (index >= 0) return@any reachable(feet[index].courtPosition)
    // At a fitted boundary a single missing pose can be bracketed. Both
    // observed positions must support the turn without inventing a wrist.
    if (!besideFit) return@any false
    val before = feet.getOrNull(-index - 2) ?: return@any false
    val after = feet.getOrNull(-index - 1) ?: return@any false
    before.frame == id - 1 && after.frame == id + 1 &&
        frames[frame+1].timestamp - frames[frame-1].timestamp <= MAX_GAP &&
        reachable(before.courtPosition) && reachable(after.courtPosition)
}

/** A sustained descent and lift with direct observations on both sides.
 * A toss, bounce off the floor or change in direction across a loss is insufficient. */
private fun RawInference.hasReturn(
    burst: Burst, view: ReplayCamera, players: List<PlayerSelection>,
    context: ReturnContext = ReturnContext.STANDALONE,
): Boolean {
    val (start, end) = burst.action
    // The cheap frame-count screen can miss a turn between samples. Between
    // verified fits, test the two measured legs and velocity change directly.
    val needsDrive = context == ReturnContext.STANDALONE && !burst.returnSeen
    val besideFit = context == ReturnContext.AT_FIT_EDGE
    // The fit cuts the search interval short. Keep the same one-second
    // minimum as sustained clip motion, and still verify the full turn.
    val minimum = if (besideFit) 1.0 else MIN_RUN
    if (end - start < minimum) return false
    val first = frames.binarySearch { it.timestamp.compareTo(start) }
    val last = frames.binarySearch { it.timestamp.compareTo(end) }
    if (first < 0 || last - first < 12 || burst.support < .70 * (last - first)) return false
    fun position(i: Int) = pixel(i)?.let { stabilized(it, frames[i].timestamp) }
    fun leg(i: Int, p: Point, step: Int): Boolean {
        var prior = p
        var previousTime = .0
        var j = i + step
        while (j in first..last) {
            val dt = abs(frames[j].timestamp - frames[i].timestamp)
            if (dt <= previousTime || dt - previousTime > MAX_GAP) return false
            val q = position(j) ?: return false
            if (q.y > prior.y + 2 * view.scale) return false
            // At 24 fps the last frame before 240 ms can be at 208 ms.
            // Measure only the fraction of the final step inside the time
            // window. No point is inserted into the track or replay.
            val weight = if (dt <= LEG_SECONDS + .000001) 1.0 else {
                if (context == ReturnContext.STANDALONE ||
                    hypot(q.x-prior.x, q.y-prior.y) > 3000 * view.scale * (dt-previousTime)) return false
                (LEG_SECONDS - previousTime) / (dt - previousTime)
            }
            val rise = (p.y - prior.y - weight * (q.y - prior.y)) / view.scale
            val sideways = (p.x - prior.x - weight * (q.x - prior.x)) / view.scale
            if (dt >= .099999 && (rise >= 40 ||
                    (rise >= 20 && hypot(sideways, rise) >= 50))) return true
            if (dt >= LEG_SECONDS - .000001) return false
            previousTime = dt
            prior = q
            j += step
        }
        return false
    }
    for (i in first+2..last-2) {
        val p = position(i) ?: continue
        if ((position(i - 1)?.y ?: continue) >= p.y || (position(i + 1)?.y ?: continue) > p.y) continue
        if (!leg(i, p, -1) || !leg(i, p, 1)) continue
        val turn = when (shuttleTurn(i, p, view.scale)) {
            true -> !needsDrive
            false -> false
            null -> confirmedDrive(i, p, first, last, view.scale)
        }
        if (turn && withinReach(view, players, i, p, besideFit)) return true
    }
    return false
}

/** A visible shuttle can slow below the motion threshold at the top of a
 * clear. Require a rise and fall with consistent horizontal travel. */
private fun RawInference.measuredApex(range: IntRange, scale: Double): Boolean {
    if (frames[range.last].timestamp - frames[range.first].timestamp > .4) return false
    fun position(i: Int) = pixel(i)?.let { stabilized(it, frames[i].timestamp) }
    val a = position(range.first) ?: return false
    val b = position(range.last) ?: return false
    if (abs(b.x - a.x) < 8 * scale) return false
    val sign = if (b.x > a.x) 1 else -1
    var highest = a.y
    var previous = a
    for (i in range.first + 1..range.last) {
        val p = position(i) ?: return false
        if ((p.x - previous.x) * sign < -scale) return false
        if (previous.y - highest > 2 * scale && p.y < previous.y - scale) return false
        highest = minOf(highest, p.y)
        previous = p
    }
    return a.y - highest >= 3 * scale && b.y - highest >= 3 * scale
}

/** Check every interruption between fits in the same clip. A measured slow
 * apex or a loss flanked by two independent returns can preserve the review.
 * Missing frames supply no motion, position or contact evidence. */
internal fun RawInference.supportedFitPauses(
    from: Double, to: Double, pauses: List<IntRange>, view: ReplayCamera, players: List<PlayerSelection>,
): Boolean {
    val gaps = pauses.filterNot { measuredApex(it, view.scale) }
    if (gaps.isEmpty()) return true
    val runs = reviewBursts(from, to)
    var index = 0
    for (pause in gaps) {
        val t = frames[pause.first].timestamp
        while (index < runs.size && runs[index].action.end < t) index++
        val a = runs.getOrNull(index) ?: return false
        val b = runs.getOrNull(index + 1) ?: return false
        if (a.action.end != t || b.action.start > frames[pause.last].timestamp ||
            b.action.start - t > MAX_RETURN_GAP) return false
        val left = hasReturn(a, view, players, ReturnContext.BETWEEN_FITS)
        val right = hasReturn(b, view, players, ReturnContext.BETWEEN_FITS)
        if (!left && !right) return false
        if (!left && (a.action.start - from > MAX_GAP || !hasReturn(a, view, players, ReturnContext.AT_FIT_EDGE))) return false
        if (!right && (to - b.action.end > MAX_GAP || !hasReturn(b, view, players, ReturnContext.AT_FIT_EDGE))) return false
    }
    return true
}

private fun RawInference.playContinues(
    range: IntRange, players: List<PlayerSelection>, betweenRuns: IntRange = IntRange.EMPTY,
): Boolean {
    val near = players.singleOrNull { it.side == CourtSide.NEAR } ?: return false
    val far = players.singleOrNull { it.side == CourtSide.FAR } ?: return false
    if (!activePlayer(near, range.first, range.last) ||
        !(activePlayer(far, range.first, range.last) ||
            activePlayer(far, range.first, range.last, intermittent = true, betweenRuns = betweenRuns))) return false
    val motion = camera
    for (i in range) {
        val t = frames[i].timestamp
        if (i > range.first && t - frames[i-1].timestamp !in .001..MAX_GAP) return false
        if (motion != null && motion.at(t)?.let(::invert3x3) == null) return false
    }
    return true
}

private fun RawInference.activeAcross(a: Burst, b: Burst, players: List<PlayerSelection>): Boolean {
    val first = frames.binarySearch { it.timestamp.compareTo(a.action.start) }
    val last = frames.binarySearch { it.timestamp.compareTo(b.action.end) }
    val gapStart = frames.binarySearch { it.timestamp.compareTo(a.action.end) } + 1
    val gapEnd = frames.binarySearch { it.timestamp.compareTo(b.action.start) }
    return playContinues(first..last, players, gapStart until gapEnd)
}

/** A fitted flight outside the detector windows can be the other half of a
 * clip with a measured return. Require actual motion right up to both edges.
 * The fitted half already has 3D evidence and needs no second reversal. */
internal fun RawInference.flightAndReturn(
    left: ReplayRally, right: ReplayRally, view: ReplayCamera, players: List<PlayerSelection>,
): Boolean {
    if (right.start - left.end !in .0..MAX_RETURN_GAP) return false
    val observedFirst = left.action != null
    val observedLast = right.action != null
    if (observedFirst == observedLast) return false
    val a = reviewBursts(left.start, left.end).lastOrNull() ?: return false
    val b = reviewBursts(right.start, right.end).firstOrNull() ?: return false
    if (a.action.end != left.end || b.action.start != right.start) return false
    val observed = if (observedFirst) a else b
    return hasReturn(observed, view, players) && activeAcross(a, b, players)
}

/** Extend only through adjacent, individually supported exchanges in the same
 * clip. Do not interpolate the shuttle across the missing section. */
internal fun RawInference.extendThroughReturns(
    action: RallyAction, runs: List<Burst>, view: ReplayCamera, players: List<PlayerSelection>,
): RallyAction {
    if (runs.size < 2 || players.size != 2) return action
    fun linked(a: Burst, b: Burst) = b.action.start - a.action.end in .0..MAX_RETURN_GAP &&
        hasReturn(a, view, players) && hasReturn(b, view, players) && activeAcross(a, b, players)
    var left = runs.indexOfFirst { it.action.end >= action.start }
    var right = runs.indexOfLast { it.action.start <= action.end }
    if (left < 0 || right < left) return action
    val initialLeft = left
    val initialRight = right
    while (left > 0 && linked(runs[left-1], runs[left])) left--
    while (right < runs.lastIndex && linked(runs[right], runs[right+1])) right++
    return action.copy(
        start = if (left < initialLeft) runs[left].action.start else action.start,
        end = if (right > initialRight) runs[right].action.end else action.end,
    )
}

/** A detection can jitter after a descent and look fast frame to frame.
 * Trim the settled tail only when it stays in one small area for a sustained
 * interval. Keep slow apexes, short holds and all independently fitted play. */
internal fun RawInference.endOfMotion(start: Double, end: Double): Double {
    if (end - start < 1.0) return end
    val last = frames.binarySearch { it.timestamp.compareTo(end) }
    if (last < 1) return end
    val scale = header.videoWidth / 1920.0
    val anchor = pixel(last)?.let { stabilized(it, end) } ?: return end
    if (anchor.y < .35 * header.videoHeight) return end
    var settled = end
    var slow = end
    var next = anchor
    for (i in last - 1 downTo 0) {
        val t = frames[i].timestamp
        if (t < start || frames[i+1].timestamp - t > MAX_GAP) break
        val p = pixel(i)?.let { stabilized(it, t) } ?: return end
        if (abs(p.x - anchor.x) > 40 * scale || p.y - anchor.y > 30 * scale) break
        if (anchor.y - p.y > 30 * scale) {
            if (end - settled < .65 || settled - t > .25) break
            if (anchor.y - p.y >= 65 * scale) return slow
        } else {
            // Keep the last fast approach to the stationary cluster.
            settled = t
            if (next.y - p.y <= 90 * scale * (frames[i+1].timestamp - t)) slow = t
        }
        next = p
    }
    return end
}

/** Inspect gaps between the unpadded local detector windows. Frame offsets
 * index the source clock, even when stored pose IDs start at one. */
fun Phase1Output.includeObservedExchanges(
    raw: RawInference, marks: CourtKeypoints, players: List<PlayerSelection>, duration: Double,
): Phase1Output {
    if (players.size != 2 || players.any { it.track.samples.isEmpty() } || !duration.isFinite() ||
        duration < MIN_RUN || raw.frames.isEmpty()) return this
    val view = ReplayCamera.calibrate(marks, raw.header.videoWidth, raw.header.videoHeight) ?: return this
    val extra = mutableListOf<Rally>()
    val frames = raw.frames
    var from = 0
    fun gap(until: Int) {
        if (until <= from || until !in frames.indices) return
        val start = frames[from].timestamp
        val end = frames[until].timestamp
        if (end - start < MIN_RUN) return
        var previousRun: IntRange? = null
        for (burst in raw.reviewBursts(start, end)) {
            val (a, b) = burst.action
            if (a < 0 || b > duration || !raw.hasReturn(burst, view, players)) continue
            val first = frames.binarySearch { it.timestamp.compareTo(a) }
            val last = frames.binarySearch { it.timestamp.compareTo(b) }
            if (!raw.playContinues(first..last, players)) continue
            val finish = raw.endOfMotion(a, b)
            if (finish - a < MIN_RUN) continue
            val finalFrame = if (finish == b) last else frames.binarySearch { it.timestamp.compareTo(finish) }
            val previous = previousRun
            if (previous != null && a - extra.last().endTimestamp <= RALLY_GAP_SECONDS) {
                // Compare neighbouring runs, not the first one in a long rally.
                // A new clip boundary between them could split existing fitted play.
                if (!raw.playContinues(previous.first..last, players, previous.last+1 until first)) continue
                val group = extra.last()
                extra[extra.lastIndex] = group.copy(endFrame = finalFrame, endTimestamp = finish,
                    durationSeconds = finish - group.startTimestamp)
            } else {
                extra.add(Rally(0, first, finalFrame, a, finish, finish - a))
            }
            previousRun = first..finalFrame
        }
    }
    for (window in clipWindows) {
        gap(window.rally.startFrame - 1)
        from = maxOf(from, window.rally.endFrame + 1)
    }
    gap(frames.lastIndex)
    return withAdditionalRallies(extra, duration)
}
