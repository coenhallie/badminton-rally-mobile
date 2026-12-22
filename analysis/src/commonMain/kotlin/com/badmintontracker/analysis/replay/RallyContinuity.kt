package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.raw.RawInference
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * A few frames may go missing on either leg of a high clear. Compare both
 * measured tangents to the chord across the hole, in the marking frame.
 * This only continues the review interval. It supplies no shuttle samples.
 */
internal fun RawInference.resumesInFlight(left: Int, right: Int, start: Double, end: Double): Boolean {
    if (left < 2 || right + 2 >= frames.size || right <= left + 1) return false
    fun time(i: Int) = frames[i].timestamp
    val gap = time(right) - time(left)
    if (gap !in MAX_GAP.. .18 || time(left - 2) < start || time(right + 2) > end) return false
    val motion = camera
    if (motion != null && (left + 1 until right).any { motion.at(time(it))?.let(::invert3x3) == null }) return false
    return alignedFlight(left, right) || slowingLift(left, right, start)
}

/** A high lift can decelerate too quickly for the constant-speed check.
 * Require three slowing steps into the gap and two on the same rising line
 * beyond it. This exception never joins adjacent reviews or fills in pixels. */
private fun RawInference.slowingLift(left: Int, right: Int, start: Double): Boolean {
    if (left < 3 || frames[left-3].timestamp < start || header.videoWidth <= 0) return false
    fun at(i: Int) = pixel(i)?.let { stabilized(it, frames[i].timestamp) }
    val a = at(left) ?: return false
    val b = at(right) ?: return false
    val dx = b.x - a.x
    val dy = b.y - a.y
    val distance = hypot(dx, dy)
    val scale = 1920.0 / header.videoWidth
    val across = distance * scale / (frames[right].timestamp - frames[left].timestamp)
    if (across !in 600.0..2400.0 || -dy < .8 * distance) return false

    // Project each measured step onto the chord. Reject a jump sideways,
    // a reversal, or a second hole on either side of the missing frames.
    fun speed(i: Int, p: Point, q: Point): Double {
        val dt = frames[i+1].timestamp - frames[i].timestamp
        if (dt !in .008.. .06) return Double.NaN
        val x = q.x - p.x
        val y = q.y - p.y
        if (abs(x * dy - y * dx) * scale > 6 * distance) return Double.NaN
        return (x * dx + y * dy) * scale / (distance * dt)
    }
    val p = at(left-2) ?: return false
    val q = at(left-1) ?: return false
    val r = at(right+1) ?: return false
    val launch = speed(left-3, at(left-3) ?: return false, p)
    val before = speed(left-2, p, q)
    val incoming = speed(left-1, q, a)
    val outgoing = speed(right, b, r)
    val after = speed(right+1, r, at(right+2) ?: return false)
    // For a short decaying speed profile, the geometric mean of the
    // adjacent speeds gives a consistency check on the measured distance.
    return launch > before * 1.1 && before > incoming * 1.1 && incoming > across &&
        across > outgoing && outgoing > 200 && after in 150.0..outgoing * 1.15 &&
        abs(across - sqrt(incoming * outgoing)) < .2 * across
}

/** Two fits can be far apart while observed movement on their inner edges
 * meets on consecutive source frames. Check the actual motion across that
 * boundary, including the two players in the same camera view. */
internal fun RawInference.crossesReviewBoundary(
    end: Double, start: Double, players: List<PlayerSelection>,
): Boolean {
    if (start - end !in .008.. .06) return false
    val left = frames.binarySearch { it.timestamp.compareTo(end) }
    val right = left + 1
    if (left < 2 || right + 2 >= frames.size || frames[right].timestamp != start) return false
    for (side in CourtSide.entries) {
        val track = players.singleOrNull { it.side == side }?.track?.samples ?: return false
        val i = track.binarySearch { it.frame.compareTo(frames[left].frame) }
        if (i < 0) return false
        val a = track[i].courtPosition
        val b = track.getOrNull(i + 1)?.takeIf { it.frame == frames[right].frame }?.courtPosition ?: return false
        val sign = if (side == CourtSide.NEAR) 1 else -1
        if ((a.y - Court.LENGTH/2) * sign < .1 || (b.y - Court.LENGTH/2) * sign < .1 ||
            hypot(a.x - b.x, a.y - b.y) > .12 + 8 * (start - end)) return false
    }
    return alignedFlight(left, right)
}

private fun RawInference.alignedFlight(left: Int, right: Int): Boolean {
    fun time(i: Int) = frames[i].timestamp
    val gap = time(right) - time(left)
    val scale = header.videoWidth / 1920.0
    fun point(i: Int) = pixel(i)?.let { stabilized(it, time(i)) }
    val a = point(left) ?: return false
    val b = point(right) ?: return false
    val dx = (b.x - a.x) / gap
    val dy = (b.y - a.y) / gap
    val speed = hypot(dx, dy)
    if (speed !in 150 * scale..2400 * scale) return false
    for (step in listOf(-1, 1)) {
        val i = if (step < 0) left else right
        val origin = if (step < 0) a else b
        val mid = point(i + step) ?: return false
        val outer = point(i + 2*step) ?: return false
        val duration = time(i + 2*step) - time(i)
        if (duration * step !in .015.. .15) return false
        val vx = (outer.x - origin.x) / duration
        val vy = (outer.y - origin.y) / duration
        if (hypot(vx - dx, vy - dy) > .42 * speed + 35 * scale) return false
        val dt = time(i + step) - time(i)
        if (hypot(mid.x - origin.x - vx*dt, mid.y - origin.y - vy*dt) > 6 * scale) return false
    }
    return true
}

/** A player who is still playing gets this far from their last spot within
 * two seconds, metres. From the lowest camera in the recordings, 1.8 m up,
 * that is 55 cm between ankles read as if they were on the floor, which is
 * the distance the rule was tried out on. */
private const val ACTIVE_STEP_M = .52

/** Require continuous, correctly sided feet and sustained movement from both players. */
internal fun RawInference.activePlayer(
    player: PlayerSelection, first: Int, last: Int, intermittent: Boolean = false,
    betweenRuns: IntRange = IntRange.EMPTY,
): Boolean {
    val maxGap = if (intermittent) 1.000001 else .500001
    val coverage = if (intermittent) .40 else .75
    val samples = player.track.samples
    val start = samples.binarySearch { it.frame.compareTo(frames[first].frame) }
    var previous: Point? = null
    var time = frames[first].timestamp
    var anchor: Point? = null
    var movedAt = time
    var moved = false
    var samplesSeen = 0
    for (k in (if (start < 0) -start - 1 else start) until samples.size) {
        val sample = samples[k]
        val i = sample.frame - frames.first().frame
        if (i > last) break
        val p = sample.courtPosition
        val t = frames[i].timestamp
        val dt = t - time
        val z = p.y - Court.LENGTH / 2
        if (dt > maxGap || abs(z) !in .1..9.5 || (z > 0) != (player.side == CourtSide.NEAR) ||
            p.x !in -1.0..Court.WIDTH_DOUBLES + 1.0) return false
        if (t - movedAt > 2.0) return false
        // The floor projection of airborne ankles can jump during a smash.
        // Ignore that observation. A usable sample must still arrive within
        // the allowed time since the last accepted position, on the correct side.
        if (previous != null && hypot(p.x - previous.x, p.y - previous.y) > .55 + 8 * dt) {
            // Only missing detections can earn the extra time. A contradictory
            // position must not become plausible just by waiting longer.
            if (intermittent) return false
            continue
        }
        if (anchor == null) anchor = p
        else if (hypot(p.x - anchor.x, p.y - anchor.y) >= ACTIVE_STEP_M) {
            moved = true
            anchor = p
            movedAt = t
        }
        // Evaluate coverage on the measured runs. Check the time gap,
        // movement and every observed position across the interruption too.
        if (i !in betweenRuns) samplesSeen++
        previous = p
        time = t
    }
    return moved && frames[last].timestamp - time <= maxGap && frames[last].timestamp - movedAt <= 2.0 &&
        samplesSeen >= coverage * (last - first + 1 - betweenRuns.count())
}

/** Missing 3D fits alone do not mean the rally ended. Check the entire interval
 * between two reviews for moving shuttle observations and a supported return.
 * Two fits without a detector clip need dense shuttle observations throughout. */
internal fun RawInference.continuesExchange(
    from: Double, to: Double, players: List<PlayerSelection>, requireDense: Boolean = false,
    sameClipView: ReplayCamera? = null,
): Boolean {
    if (to - from < 1.0 || players.size != 2 || players[0].side == players[1].side) return false
    val first = frames.binarySearch { it.timestamp.compareTo(from) }
    val last = frames.binarySearch { it.timestamp.compareTo(to) }
    if (first < 0 || last <= first) return false
    val near = players.first { it.side == CourtSide.NEAR }
    val far = players.first { it.side == CourtSide.FAR }
    if (!activePlayer(near, first, last)) return false
    val intermittent = !activePlayer(far, first, last)
    if (intermittent && !activePlayer(far, first, last, intermittent = true)) return false
    val dense = requireDense || intermittent

    val scale = header.videoWidth / 1920.0
    var previous: Point? = null
    var time = from
    var lastMotion = first
    var pauses: MutableList<IntRange>? = null
    var lastPair = from
    var support = 0
    var descending = 0
    var bottom = Double.NEGATIVE_INFINITY
    var rising = 0
    var returned = false
    val motion = camera
    for (i in first..last) {
        val t = frames[i].timestamp
        if (i > first && t - frames[i-1].timestamp !in .001..MAX_GAP) return false
        val elapsed = t - frames[lastMotion].timestamp
        if (elapsed > .9 || t - lastPair > 1.2) return false
        if (dense && elapsed > .250001 && sameClipView == null) return false
        val pixel = pixel(i)
        if (pixel == null) {
            if (motion != null && motion.at(t)?.let(::invert3x3) == null) return false
            continue
        }
        val p = stabilized(pixel, t) ?: return false
        val a = previous
        val dt = t - time
        previous = p
        time = t
        val speed = if (a == null || dt <= 0.0) 0.0 else hypot(p.x - a.x, p.y - a.y) / dt
        // Sparse observations can rule out a completely idle stretch. They
        // cannot establish a turn or contribute to the required pair count.
        val pair = a != null && dt <= MAX_GAP && speed in 90 * scale..3000 * scale
        if (pair || (dt in MAX_GAP.. .30 && speed in 150 * scale..2000 * scale)) {
            if (dense && elapsed > .250001) {
                if (pauses == null) pauses = mutableListOf()
                pauses.add(lastMotion..i)
            }
            lastMotion = i
        }
        if (!pair) {
            descending = 0
            rising = 0
            continue
        }
        lastPair = t
        support++
        val vertical = (p.y - a.y) / dt
        if (vertical > 90 * scale) {
            rising = 0
            if (++descending >= 2) bottom = t
        } else {
            descending = 0
            if (vertical < -90 * scale && t - bottom <= .35) {
                if (++rising >= 2) returned = true
            } else rising = 0
        }
    }
    if (!returned || support < 5 * (to - from) || dense && support < .75 * (last - first)) return false
    if (dense && to - frames[lastMotion].timestamp > .250001) return false
    val interruptions = pauses ?: return true
    return sameClipView != null && supportedFitPauses(from, to, interruptions, sameClipView, players)
}

/** Only a measured racket contact can start this check. Require a single rising
 * then falling arc with consistent horizontal direction. No depth is assigned
 * to the outgoing tail. This can retain the approach, never predict an error. */
internal fun RawInference.singleReturnArc(start: Double, end: Double): Boolean {
    if (end - start !in .45..2.5) return false
    val first = frames.binarySearch { it.timestamp.compareTo(start) }
    val last = frames.binarySearch { it.timestamp.compareTo(end) }
    if (first < 0 || last - first < 10) return false
    val scale = header.videoWidth / 1920.0
    val a = pixel(first)?.let { stabilized(it, start) } ?: return false
    val b = pixel(last)?.let { stabilized(it, end) } ?: return false
    if (abs(a.x - b.x) < 60 * scale) return false
    val side = if (b.x > a.x) 1 else -1
    var highest = a.y
    var turning = start
    var previous = a
    var index = first
    var measured = 1
    val motion = camera
    for (i in first + 1..last) {
        val t = frames[i].timestamp
        val source = pixel(i)
        if (source == null) {
            if (motion != null && motion.at(t)?.let(::invert3x3) == null) return false
            continue
        }
        val p = stabilized(source, t) ?: return false
        val dt = t - frames[index].timestamp
        if (dt > MAX_GAP && !resumesInFlight(index, i, start, end)) return false
        val dx = (p.x - previous.x) * side
        val dy = p.y - previous.y
        if (dt <= 0 || dx < -3 * scale || hypot(dx,dy) / dt !in 35 * scale..2600 * scale) return false
        // After sustained descent, another lift could mean an intervening hit.
        if (previous.y - highest > 14 * scale && dy < -4 * scale) return false
        if (p.y < highest) {
            highest = p.y
            turning = t
        }
        index = i
        previous = p
        measured++
    }
    return measured >= .75 * (last - first + 1) && turning - start >= .18 && end - turning >= .18 &&
        a.y - highest >= 65 * scale && b.y - highest >= 65 * scale
}
