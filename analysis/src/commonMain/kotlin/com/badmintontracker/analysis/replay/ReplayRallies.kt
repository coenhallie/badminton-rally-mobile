package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.rally.ClipWindow
import com.badmintontracker.analysis.rally.RALLY_GAP_SECONDS
import com.badmintontracker.analysis.raw.RawInference
import kotlinx.serialization.Serializable
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

@Serializable
internal data class RallyAction(
    val start: Double, val end: Double, val possibleWide: Boolean = false, val cue: EndingCue? = null,
    val returnTime: Double? = null,
)

@Serializable
internal data class ReplayRally(
    val start: Double, val end: Double, val review: Double, val action: RallyAction? = null,
    val contacts: List<RacketContact> = emptyList(),
    val videoContacts: List<VideoContactWindow> = emptyList(),
)

private data class ReviewCore(val start: Double, val endInclusive: Double, val first: Int, val last: Int)
private data class Exchange(
    val rally: ReplayRally, val core: Int, val fitted: Boolean = true,
    /** Its last shot is down. The next exchange is another rally, however soon it starts. */
    val over: Boolean = false,
)
internal data class Burst(val action: RallyAction, val support: Int, val returnSeen: Boolean, val flat: Boolean)

/**
 * An outward, descending shuttle outside the singles width at BOTH depth limits
 * is a reason to inspect the sideline. No floor projection or landing is assumed.
 */
internal fun ReplayCamera.possibleWide(a: Point, b: Point, c: Point): Boolean {
    if (a.y >= b.y || b.y >= c.y || c.y - a.y < 12 * scale) return false
    val near = atDepth(c, Court.LENGTH / 2) ?: return false
    val far = atDepth(c, -Court.LENGTH / 2) ?: return false
    val side = if (near.x > 0) 1 else -1
    val limit = Court.WIDTH_SINGLES / 2 + .16
    return near.y in -.3..1.55 && near.x * side > limit && far.x * side > limit &&
        (b.x - a.x) * side > 0 && (c.x - b.x) * side > 0 && (c.x - a.x) * side > 8 * scale
}

/** Source-clock motion between detections, independent of the fitted 3D path. */
internal fun RawInference.reviewBursts(start: Double, end: Double): List<Burst> {
    if (header.videoWidth <= 0 || start >= end) return emptyList()
    val scale = 1920.0 / header.videoWidth
    val runs = mutableListOf<Burst>()
    var length = 0
    var support = 0
    var beginning = 0.0
    var last: Point? = null
    var lastTime = 0.0
    var lastIndex = -1
    var best: Burst? = null
    var falling = 0
    var rising = 0
    var returnSeen = false
    val flatRun = FlatExchange(1.0 / scale)
    var flat = false
    fun finish() {
        best?.let(runs::add)
        best = null
        falling = 0
        rising = 0
        returnSeen = false
        flat = false
        length = 0
        support = 0
    }
    val at = frames.binarySearch { it.timestamp.compareTo(start) }
    for (i in (if (at >= 0) at else -at - 1) until frames.size) {
        val frame = frames[i]
        val t = frame.timestamp
        if (t > end) break
        val point = pixel(i) ?: continue
        val p = stabilized(point, t)
        if (p == null) {
            last = null
            continue
        }
        val previous = last
        val flatStart = flatRun.offer(i, t, p)
        val dt = t - lastTime
        if (previous != null && dt > MAX_GAP &&
            (resumesAtTop(lastIndex, i, end) || resumesInFlight(lastIndex, i, start, end))) {
            // Preserve the run but add no motion, return or sideline evidence across the gap.
            falling = 0
            rising = 0
        } else if (previous == null || dt <= 0.0 || dt > 0.120001) {
            finish()
        } else {
            val speed = hypot(p.x - previous.x, p.y - previous.y) * scale / dt
            if (speed > 90.0 && speed < 3000.0) {
                // A detector can remain locked to a stationary light between
                // points. Visibility alone cannot bridge a long pause in play.
                val active = best
                if (active != null && lastTime - active.action.end > RALLY_GAP_SECONDS) finish()
                if (support == 0) beginning = lastTime
                support++
                // A single toss after play has an apex, but no sustained
                // downward-to-upward reversal like a lifted return.
                val vertical = (p.y - previous.y) * scale / dt
                when {
                    vertical > 90 -> {
                        if (rising > 0) falling = 0
                        rising = 0
                        falling++
                    }
                    vertical < -90 && falling >= 2 -> {
                        rising++
                        if (rising >= 2) returnSeen = true
                    }
                    else -> { falling = 0; rising = 0 }
                }
                if (length >= 7 && support >= 5) {
                    if (flatStart >= 0) flat = true
                    best = Burst(RallyAction(beginning, t), support, returnSeen, flat)
                }
            } else {
                falling = 0
                rising = 0
            }
        }
        length++
        last = p
        lastTime = t
        lastIndex = i
    }
    finish()
    return runs
}

/** Split a clip-only exchange only for sustained activity on both sides of a long gap. */
private fun List<Burst>.separateActions(): List<RallyAction> {
    val strongest = maxByOrNull { it.support } ?: return emptyList()
    val sustained = filter {
        it.flat || (it.returnSeen && it.support >= 10 && it.action.end - it.action.start >= 1.0)
    }
    if (sustained.size < 2) return listOf(strongest.action)
    val groups = mutableListOf<Burst>()
    var lastEnd = Double.NEGATIVE_INFINITY
    for (burst in sustained) {
        if (burst.action.start - lastEnd > RALLY_GAP_SECONDS) groups.add(burst)
        else if (burst.support > groups.last().support) groups[groups.lastIndex] = burst
        lastEnd = burst.action.end
    }
    return if (groups.size < 2) listOf(strongest.action) else groups.map { it.action }
}

private fun motionReview(
    start: Double, end: Double, times: DoubleArray, firstFrame: Int, players: List<PlayerSelection>,
): Double {
    // Use a movement peak only for seeking when no shuttle evidence survives.
    var best = 3.0
    var peak = end
    fun time(frame: Int) = times.getOrNull(frame - firstFrame) ?: Double.POSITIVE_INFINITY
    for (player in players) {
        val samples = player.track.samples
        val index = samples.binarySearch { time(it.frame).compareTo(start) }
        var i = if (index >= 0) index else -index - 1
        var j = i
        while (i < samples.size && time(samples[i].frame) < end) {
            val a = samples[i++]
            val t = time(a.frame)
            while (j < samples.size && time(samples[j].frame) < t + .36) j++
            val b = samples.getOrNull(j) ?: break
            val u = time(b.frame)
            if (u > end) break
            if (u - t > .46 || b.frame - a.frame > j - i + 3) continue
            val v = hypot(b.courtPosition.x - a.courtPosition.x, b.courtPosition.y - a.courtPosition.y) / (u - t)
            if (v in best..9.0) {
                peak = (t + u) * .5
                best = v
            }
        }
    }
    return max(start, if (end - peak > 2.0) peak - 1.0 else end - 2.5)
}

internal fun reviewRallies(
    times: DoubleArray,
    flights: List<Flight>,
    windows: List<ClipWindow>,
    players: List<PlayerSelection>,
    firstFrame: Int = 0,
    raw: RawInference? = null,
    view: ReplayCamera? = null,
): List<ReplayRally> {
    if (times.isEmpty()) return emptyList()
    // Clip windows use zero-based offsets, even when stored pose IDs start at one.
    val cores = windows.mapNotNull {
        val start = times.getOrNull(it.rally.startFrame)
        val end = times.getOrNull(it.rally.endFrame)
        if (start == null || end == null || end <= start) null else ReviewCore(start, end, it.rally.startFrame, it.rally.endFrame)
    }.sortedBy { it.start }

    val groups = mutableListOf<Exchange>()
    val covered = BooleanArray(cores.size)
    for (flight in flights) {
        val start = flight.path.first().time
        val end = flight.path.last().time
        // A flight ending exactly at the first reversal belongs to that window.
        var owner = -1
        var overlap = -1.0
        for ((i, core) in cores.withIndex()) {
            if (core.start > end) break
            val common = min(core.endInclusive, end) - max(core.start, start)
            if (common >= 0 && common > overlap) {
                owner = i
                overlap = common
            }
        }
        if (owner >= 0) covered[owner] = true
        val previous = groups.lastOrNull()
        // Check the full gap before extending each fit with nearby movement.
        // The extensions could otherwise hide almost all the intervening play.
        val uninterrupted = previous != null && previous.core == owner &&
            start - previous.rally.end > RALLY_GAP_SECONDS && raw != null &&
            (owner >= 0 || cores.none { it.start < start && it.endInclusive > previous.rally.end }) &&
            raw.continuesExchange(previous.rally.end, start, players, requireDense = true,
                sameClipView = if (owner >= 0) view else null)
        val over = flight.end != FlightEnd.PLAYER
        if (previous != null && !previous.over && (start - previous.rally.end <= RALLY_GAP_SECONDS || uninterrupted) &&
            (owner < 0 || previous.core < 0 || owner == previous.core)) {
            val first = previous.rally.start
            groups[groups.lastIndex] = Exchange(ReplayRally(first, end, max(first, start - 1.0)),
                if (owner >= 0) owner else previous.core, over = over)
        } else {
            groups.add(Exchange(ReplayRally(start, end, start), owner, over = over))
        }
    }
    for ((i, core) in cores.withIndex()) {
        if (covered[i] || groups.any { it.rally.start < core.endInclusive && it.rally.end > core.start }) continue
        val seek = motionReview(core.start, core.endInclusive, times, firstFrame, players)
        groups.add(Exchange(ReplayRally(core.start, core.endInclusive, seek), i, fitted = false))
    }
    groups.sortBy { it.rally.start }
    val pieces = groups.flatMapIndexed { i, group ->
        val original = group.rally
        val core = cores.getOrNull(group.core) ?: return@flatMapIndexed listOf(group)
        // A wide detector window can cover separate exchanges. Keep their evidence
        // on their own side of the intervening gap. Leave clip and annotation times alone.
        val previous = groups.getOrNull(i - 1)?.rally
        val next = groups.getOrNull(i + 1)?.rally
        val left = previous?.let { (it.end + original.start) / 2 } ?: times.first()
        val right = next?.let { (original.end + it.start) / 2 } ?: times.last()
        if (raw == null) return@flatMapIndexed listOf(group)
        val bursts = raw.reviewBursts(max(left, core.start - .3), min(right, core.endInclusive + .3))
        if (bursts.isEmpty()) return@flatMapIndexed listOf(group)
        val actions = if (group.fitted) {
            // Keep both outer runs when the strongest motion is in the middle.
            // Prefer overlapping motion over a toss touching one boundary.
            val anchored = bursts.filter { it.action.start < original.end && it.action.end > original.start }
            if (anchored.isNotEmpty()) {
                listOf(RallyAction(min(original.start, anchored.first().action.start),
                    max(original.end, anchored.last().action.end)))
            } else {
                // A flight may end exactly at the first clip frame.
                fun anchor(margin: Double) = bursts.filter {
                    it.action.start <= original.end + margin && it.action.end >= original.start - margin
                }.maxByOrNull { it.support }?.action
                val nearby = anchor(0.0) ?: anchor(.45) ?: return@flatMapIndexed listOf(group)
                listOf(RallyAction(min(original.start, nearby.start), max(original.end, nearby.end)))
            }
        } else bursts.separateActions()
        actions.map { action ->
            var start = action.start
            var end = action.end
            // Only consider the outer evidence once. Never extend across
            // a split with another action already assigned to it.
            if (actions.size == 1) {
                val beginning = bursts.first().action.start
                // Avoid chasing the brief bounce or pickup after a descent.
                val finish = bursts.lastOrNull { it.support >= 10 }?.action?.end ?: end
                if (raw.continuesExchange(beginning, start, players)) start = beginning
                if (raw.continuesExchange(end, finish, players)) end = finish
            }
            val observed = RallyAction(start, end)
            val review = if (actions.size == 1 && view != null) {
                raw.extendThroughReturns(observed, bursts, view, players)
            } else observed
            val earliest = if (group.fitted) max(original.end, review.start) else review.start
            val finish = raw.endOfMotion(earliest, review.end)
            group.copy(rally = ReplayRally(review.start, finish, max(review.start, finish - 1.75),
                review.copy(end = finish)))
        }
    }
    // Each piece retains the detector core that produced it. Never use
    // overlapping clip padding as evidence of continuous play.
    val rallies = mutableListOf<ReplayRally>()
    for ((i, piece) in pieces.withIndex()) {
        val earlier = rallies.lastOrNull()
        val current = piece.rally
        val previous = pieces.getOrNull(i - 1)
        val previousCore = previous?.let { cores.getOrNull(it.core) }
        val core = cores.getOrNull(piece.core)
        val continuous = raw != null && earlier?.action != null && current.action != null &&
            previousCore != null && core != null &&
            previousCore.last >= core.first - 1 &&
            (raw.continuesExchange(earlier.end, current.start, players) ||
                (previous.core == piece.core && previous.fitted && piece.fitted &&
                    raw.crossesReviewBoundary(earlier.end, current.start, players)))
        // A flight without a clip has no action of its own. Only pair it
        // with a measured clip lacking a fit, never two detector windows.
        val complementary = raw != null && view != null && earlier != null && previous != null &&
            ((previousCore == null && earlier.action == null && !piece.fitted) ||
                (core == null && !previous.fitted && earlier.action != null)) &&
            raw.flightAndReturn(earlier, current, view, players)
        if (earlier != null && previous?.over == false && (continuous || complementary)) {
            rallies[rallies.lastIndex] = ReplayRally(earlier.start, current.end, max(earlier.start, current.end - 1.75),
                RallyAction(earlier.start, current.end))
        } else {
            rallies.add(current)
        }
    }
    // Work only on the final evidence per exchange, after later flights have extended it.
    if (raw == null || view == null) return rallies
    // The last shot of a rally lands or falls from the net. Nobody hits it there.
    val exchanges = flights.filter { it.isExchange }
    return rallies.map { rally ->
        val contacts = raw.racketContacts(view, players, exchanges, rally)
        val windows = if (rally.action == null) emptyList() else raw.recoverContacts(view, players, flights, rally, contacts)
        val action = rally.action?.let {
            val last = exchanges.getOrNull(exchanges.lastFlightIndex(it.end))
            val cue = raw.endingCue(view, it, last)
            val returnedAt = contacts.lastOrNull()?.time?.takeIf { t ->
                cue == null && last?.path?.last()?.time == t && windows.none { w -> w.time > t } &&
                    raw.singleReturnArc(t, it.end)
            }
            it.copy(possibleWide = cue?.kind == EndingKind.WIDE, cue = cue, returnTime = returnedAt)
        }
        rally.copy(action = action, contacts = contacts, videoContacts = windows)
    }
}
