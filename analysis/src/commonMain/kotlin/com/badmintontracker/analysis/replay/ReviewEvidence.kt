package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.rally.RALLY_GAP_SECONDS
import com.badmintontracker.analysis.raw.RawInference
import kotlin.math.abs
import kotlin.math.hypot

private const val HOLD_SECONDS = .48
private const val MAX_CLEAR_SECONDS = 2.5

/** Keep the measured video tail after flight fitting, contact recovery and
 * outcome checks. Settling is a review cue only. It cannot establish a fault. */
internal fun RawInference.reviewSettledEndings(
    rallies: List<ReplayRally>, players: List<PlayerSelection>, view: ReplayCamera,
): List<ReplayRally> {
    val near = players.singleOrNull { it.side == CourtSide.NEAR } ?: return rallies
    val far = players.singleOrNull { it.side == CourtSide.FAR } ?: return rallies
    return rallies.mapIndexed { index, rally ->
        val action = rally.action
        if (action?.cue != null || action?.returnTime != null || action?.possibleWide == true) return@mapIndexed rally
        val first = frames.binarySearch { it.timestamp.compareTo(rally.end) }
        if (first < 0 || pixel(first) == null) return@mapIndexed rally
        val limit = rallies.getOrNull(index + 1)?.start ?: Double.POSITIVE_INFINITY
        val last = settledFrame(first, limit, view) ?: return@mapIndexed rally
        val start = frames.binarySearch { it.timestamp.compareTo(maxOf(rally.start, rally.end - .6)) }
        val from = if (start < 0) -start-1 else start
        val tracked = activePlayer(near, from, last)
        if (!tracked && (action != null || !reachesNet(near, from, last))) return@mapIndexed rally
        // The distant player can disappear behind the receiver. Require
        // actual observations on that side before trusting the review.
        val track = far.track.samples
        val at = track.binarySearch { it.frame.compareTo(frames[from].frame) }
        var seen = 0
        for (i in (if (at < 0) -at-1 else at) until track.size) {
            if (track[i].frame > frames[last].frame) break
            val p = track[i].courtPosition
            if (p.x in -1.0..Court.WIDTH_DOUBLES + 1 && Court.LENGTH / 2 - p.y in .1..9.5) seen++
            if (seen == 3) break
        }
        if (seen < 3) return@mapIndexed rally
        val end = frames[last].timestamp
        rally.copy(end = end, review = maxOf(rally.start, end-1.75),
            action = if (tracked) RallyAction(action?.start ?: rally.start, end) else null)
    }
}

/** A foot projected onto the net is ambiguous. Preserve only the video
 * interval when a verified approach reaches the net just before rest. */
private fun RawInference.reachesNet(near: PlayerSelection, from: Int, last: Int): Boolean {
    val samples = near.track.samples
    val at = samples.binarySearch { it.frame.compareTo(frames[last].frame) }
    val end = if (at < 0) -at-2 else at
    for (i in end downTo 0) {
        val sample = samples[i]
        val index = sample.frame - frames.first().frame
        if (index !in from..last || frames[last].timestamp - frames[index].timestamp > .6) return false
        val z = sample.courtPosition.y - Court.LENGTH/2
        if (z !in .0.. .5) return false
        if (z >= .1) return i < end && activePlayer(near,from,index)
    }
    return false
}

private data class TailPoint(
    val index: Int, val time: Double, val pixel: Point, val confirmed: Boolean, val atTop: Boolean,
)

private fun Point.distanceTo(other: Point) = hypot(x - other.x, y - other.y)

/** Search a bounded interval on the source clock. A hold must be visible,
 * with no camera break, before the next review. Keep the first still frame. */
private fun RawInference.settledFrame(first: Int, limit: Double, view: ReplayCamera): Int? {
    val start = frames[first].timestamp
    val scale = view.scale
    val points = mutableListOf<TailPoint>()
    val motion = camera
    val top = header.videoHeight * .05
    var at = 0
    var reentry = -1
    var deadline = start + RALLY_GAP_SECONDS
    for (i in first until frames.size) {
        val t = frames[i].timestamp
        if (t >= limit) break
        if (i > first && t-frames[i-1].timestamp !in .001..MAX_GAP) break
        val previous = points.lastOrNull()
        val possibleClear = reentry < 0 && previous != null && previous.time <= deadline && previous.atTop
        if (t > deadline + HOLD_SECONDS + MAX_GAP && !possibleClear) break
        if (previous != null && t-previous.time > (if (possibleClear) MAX_CLEAR_SECONDS else .75)) break
        val raw = pixel(i)
        if (raw == null) {
            if (motion != null && motion.at(t)?.let(::invert3x3) == null) break
            continue
        }
        val p = stabilized(raw,t) ?: break
        if (previous != null) {
            val dt = t-previous.time
            if (dt > .75) {
                if (!possibleClear || raw.y > top || abs(p.x-previous.pixel.x) > 250*scale) break
                reentry = points.size
                deadline = t + RALLY_GAP_SECONDS
            } else if (p.distanceTo(previous.pixel) > 5000*scale*dt) break
        }
        points.add(TailPoint(i, t, p, confirmed(i,raw,scale), raw.y <= top))
        while (t - points[at].time >= HOLD_SECONDS - .000001) {
            val candidate = points[at]
            val held = at++
            if (points.size - held < .75 * (i - candidate.index + 1)) continue
            if ((held+1..points.lastIndex).any {
                    points[it].time - points[it-1].time > MAX_GAP ||
                        points[it].pixel.distanceTo(candidate.pixel) > 18*scale ||
                        (t - points[it].time <= .20 && points[it].pixel.distanceTo(p) > 10*scale)
                }) continue
            // Stop at the first sustained hold, even if it is too early or
            // weak to use. A later pickup cannot rescue an idle interval.
            if (candidate.time-start < .5 || candidate.time > deadline) return null
            val floor = view.onFloor(candidate.pixel,0.0) ?: return null
            if (abs(floor.x) !in 0.0..4.5 || abs(floor.z) !in 0.0..8.0) return null
            val arrival = points.beforeSlide(held,scale)
            if (points[arrival].time-start < .5 || !points.approach(arrival, scale, reentry)) return null
            return points[arrival].index
        }
    }
    return null
}

/** Once rest is confirmed, walk back through a short drift on the same
 * strip. Keep the last incoming descent and never step across a loss. */
private fun List<TailPoint>.beforeSlide(held: Int, scale: Double): Int {
    val anchor = this[held]
    var first = held
    while (first > 0) {
        val p = this[first-1]
        if (anchor.time-p.time > .75 || this[first].time-p.time > MAX_GAP ||
            abs(anchor.pixel.y-p.pixel.y) > 12*scale || anchor.pixel.distanceTo(p.pixel) > 48*scale) break
        first--
    }
    if (anchor.time - this[first].time < .20) return held
    for (i in first-1 downTo 0) {
        if (this[first].time - this[i].time > .4 || this[i+1].time - this[i].time > MAX_GAP) break
        if (this[first].pixel.y - this[i].pixel.y >= 30*scale) return first
    }
    return held
}

/** Follow the measured vertical run away from an edge or fast step. A
 * single detached point cannot explain either a loss or a speed spike. */
private fun List<TailPoint>.verticalRun(
    from: Int, step: Int, last: Int, scale: Double, rising: Boolean,
): Int? {
    val origin = this[from]
    var supported = origin.confirmed
    var j = from
    while (j + step in 0..last) {
        val a = this[j]
        j += step
        val b = this[j]
        if (abs(b.time-a.time) > MAX_GAP || abs(b.time-origin.time) > .25) break
        val dy = (b.pixel.y-a.pixel.y) * step * (if (rising) -1 else 1)
        if (dy <= 0 || abs(b.pixel.x-a.pixel.x) > dy + 3*scale) break
        supported = supported || b.confirmed
    }
    val dy = abs(this[j].pixel.y-origin.pixel.y)
    return j.takeIf { supported && abs(j-from) >= 2 && dy >= (if (rising) 65 else 20)*scale }
}

private fun List<TailPoint>.approach(last: Int, scale: Double, reentry: Int): Boolean {
    val end = this[last]
    // Only one loss above the image is eligible. Check both edges before
    // excluding the unseen interval from motion coverage. Never fill it in.
    if (reentry > last) return false
    val rise = if (reentry < 0) -1 else {
        val exit = reentry-1
        val a = verticalRun(exit, -1, exit, scale, rising = true) ?: return false
        val b = verticalRun(reentry, 1, last, scale, rising = false) ?: return false
        if (this[b].pixel.y - this[reentry].pixel.y < 65*scale) return false
        val drift = this[reentry].pixel.x-this[exit].pixel.x
        if (abs(drift) > 16*scale) {
            val sign = if (drift > 0) 1 else -1
            if ((this[exit].pixel.x-this[a].pixel.x)*sign < -5*scale ||
                (this[b].pixel.x-this[reentry].pixel.x)*sign < -5*scale) return false
        }
        a
    }
    var moving = 0
    var confirmed = 0
    var distance = 0.0
    var segment = first().index
    var fastDescent = false
    for (i in 1..last) {
        val a = this[i-1]
        val b = this[i]
        if (i == reentry) {
            if (moving < .5 * (a.index-segment)) return false
            moving = 0
            segment = b.index
            continue
        }
        val dt = b.time - a.time
        val speed = a.pixel.distanceTo(b.pixel) / (scale * dt)
        if (speed > 3000 && i !in (rise+1) until reentry) {
            if (fastDescent || dt > MAX_GAP || speed > 4500 ||
                b.pixel.y - a.pixel.y < abs(b.pixel.x - a.pixel.x) ||
                verticalRun(i-1, -1, last, scale, rising = false) == null ||
                verticalRun(i, 1, last, scale, rising = false) == null) return false
            fastDescent = true
        }
        if (dt <= MAX_GAP && speed >= 90) {
            moving++
            if (b.confirmed) confirmed++
        }
        if (end.time - a.time <= .8) distance = maxOf(distance,end.pixel.distanceTo(a.pixel)/scale)
    }
    return distance >= 80 && confirmed >= 3 && moving >= .5 * (end.index-segment)
}

/** The two detectors share source pixels. Test agreement before stabilizing.
 * A box can support a measured point, never replace a missing one. */
internal fun RawInference.confirmed(i: Int, p: Point, scale: Double): Boolean =
    frames[i].boxes.any { box ->
        box.classId == 2 && box.confidence in .5f..1f &&
            hypot((box.x1 + box.x2) * .5 - p.x, (box.y1 + box.y2) * .5 - p.y) <= 16 * scale
    }

/** A fast drive can exceed the contact speed gate for a single step. Only
 * recover a review when the descent and the outgoing trajectory both have
 * detector support. This is insufficient for a contact or a flight fit. */
internal fun RawInference.confirmedDrive(
    i: Int, p: Point, first: Int, last: Int, scale: Double,
): Boolean {
    val at = frames[i].timestamp
    fun leg(step: Int): Point? {
        var previous = p
        var elapsed = 0.0
        var confirmations = 0
        var direction = 0
        var fast = false
        var j = i + step
        while (j in first..last) {
            val t = frames[j].timestamp
            val dt = abs(t - at) - elapsed
            if (dt !in .001.. .085) return null
            val raw = pixel(j) ?: return null
            val q = stabilized(raw, t) ?: return null
            val dx = (q.x - previous.x) / scale
            val dy = (q.y - previous.y) / scale
            val speed = hypot(dx, dy) / dt
            elapsed = abs(t - at)
            if (speed > 3000) {
                if (step < 0 || fast || elapsed > .085 || speed > 4500) return null
                fast = true
            }
            if (step > 0) {
                if (direction == 0) direction = if (dx > 0) 1 else -1
                if (dx * direction < -2 || elapsed <= .16 && dy > 2) return null
            } else if (dy > 2) return null
            if (confirmed(j, raw, scale)) confirmations++
            if (elapsed >= .30) {
                if (confirmations < 2 || step > 0 && !fast) return null
                return q
            }
            previous = q
            j += step
        }
        return null
    }
    val outgoing = leg(1) ?: return false
    if (abs(outgoing.x - p.x) < 200 * scale || p.y - outgoing.y < 40 * scale) return false
    val incoming = leg(-1) ?: return false
    return p.y - incoming.y >= 70 * scale && abs(incoming.x - p.x) < p.y - incoming.y
}
