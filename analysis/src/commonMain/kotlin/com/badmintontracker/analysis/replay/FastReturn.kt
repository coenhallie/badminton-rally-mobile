package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.raw.RawInference
import kotlin.math.abs
import kotlin.math.hypot

/**
 * A fast overhead return can travel almost along the camera ray. A low pixel
 * error alone can put it on the wrong side of the net. Require a second turn,
 * the receiver's position on both sides of that turn and a reachable reply.
 * Only the agreed part of the incoming path is safe to draw.
 */
internal fun ReplayCamera.recoverFastPair(
    raw: RawInference, players: List<PlayerSelection>, lift: List<Observation>, fromNear: Boolean, limit: Double,
): List<Flight> {
    val last = lift.last()
    if (limit - last.time < .7) return emptyList()
    val before = lift.lastOrNull { it.time <= last.time - .065 } ?: return emptyList()
    val dt = last.time - before.time
    if (dt > MAX_GAP || last.pixel.y - before.pixel.y < 320 * scale * dt) return emptyList()
    val foot = last.players.singleOrNull { (it.z > 0) == fromNear } ?: return emptyList()
    val launch = atDepth(last.pixel, foot.z) ?: return emptyList()
    if (launch.y !in 1.9..3.4 || abs(launch.z) !in 2.0..7.4 ||
        !withinReach(last, launch)) return emptyList()

    val samples = raw.afterOverhead(last, players, scale, limit) ?: return emptyList()
    val i = samples.replyTurn(scale) ?: return emptyList()
    val turn = samples[i]
    // A gap can shift the apparent strike to an adjacent frame. Require at
    // least two consecutive measurements and 45 ms of support on each side.
    val frame = raw.frames.binarySearch { it.timestamp.compareTo(turn.time) }
    fun supported(step: Int): Boolean {
        var offset = step
        while (true) {
            val sample = samples.getOrNull(i + offset) ?: return false
            if (raw.frames.getOrNull(frame + offset)?.timestamp != sample.time) return false
            val span = (sample.time - turn.time) * step
            if (span !in .001..MAX_GAP) return false
            if (abs(offset) >= 2 && span >= .045) return true
            offset += step
        }
    }
    if (frame < 0 || !supported(-1) || !supported(1)) return emptyList()
    val receiver = players.singleOrNull { (it.side == CourtSide.NEAR) != fromNear } ?: return emptyList()
    val position = raw.receiverAt(receiver, turn.time) ?: return emptyList()
    val measured = atDepth(turn.pixel, position.z) ?: return emptyList()
    fun reachable(p: ReplayPoint) = p.y in .5..2.8 && abs(p.x - position.x) <= 1.25
    if (!reachable(measured) || launch.z * measured.z >= 0) return emptyList()

    // The observed turn pixel already contributes to both fits. When the
    // approach is well measured, use it for the separate contact constraint.
    // Neither the turn time nor the original pixel/error checks change.
    val hit = samples.approachAt(i, scale, raw, frame)
        ?.let { atDepth(it, position.z) }?.takeIf(::reachable) ?: measured

    val joint = turn.copy(contact = hit)
    val reply = checkedFit(listOf(joint) + samples.drop(i+1), !fromNear) ?: return emptyList()
    if (reply.pixelError > 4 * scale || (reply.clearance ?: 0.0) < .03 ||
        !withinReach(samples.last(), reply.path.last().point)) return emptyList()

    // The racket may have struck anywhere from the final visible sample
    // through the last hidden frame. For the late bound the ray only supplies
    // a reach constraint, never an observation or a rendered position.
    val hidden = raw.frames.binarySearch { it.timestamp.compareTo(samples.first().time) } - 1
    if (hidden < 0) return emptyList()
    val early = last.copy(contact = launch)
    val late = early.copy(time = raw.frames[hidden].timestamp, weight = 0.0)
    val middle = late.copy(time = (early.time + late.time) / 2)
    val incoming = samples.take(i) + joint
    val first = checkedFit(listOf(early) + incoming, fromNear) ?: return emptyList()
    val second = checkedFit(listOf(late) + incoming, fromNear) ?: return emptyList()
    val estimate = checkedFit(listOf(middle) + incoming, fromNear) ?: return emptyList()
    val common = reply.path.first()
    if (listOf(first, second, estimate).any { it.pixelError > 4 * scale ||
            it.path.last().point.distance(common.point) > .20 }) return emptyList()

    // Keep only the contiguous suffix where both timings agree on the side
    // and the location. Even a single frame of launch uncertainty can move
    // the estimate by metres near the net.
    var start = first.path.lastIndex
    while (start > 1) {
        val a = first.path[start-1].point
        val b = second.path[start-1].point
        val c = estimate.path[start-1].point
        if (a.z * b.z <= 0 || a.z * c.z <= 0 ||
            maxOf(a.distance(b), a.distance(c), b.distance(c)) > .45) break
        start--
    }
    val visible = estimate.path.subList(start, estimate.path.lastIndex) + common
    if (visible.size < 4 || common.time - visible.first().time < .09) return emptyList()
    return listOf(estimate.copy(path = visible), reply)
}

/** Estimate the contact pixel using only the uninterrupted incoming flight. */
internal fun List<Observation>.approachAt(i: Int, scale: Double, raw: RawInference, frame: Int): Point? {
    val turn = this[i]
    // Four at 30 fps or eight at 60 fps. Allow four at 24 fps too.
    var start = i
    while (start > 0 && i - start < 8) {
        val j = start - 1
        if (i - j > 4 && turn.time - this[j].time > .136) break
        if (this[start].time - this[j].time !in .001.. .05 ||
            raw.frames.getOrNull(frame - (i - j))?.timestamp != this[j].time) break
        start = j
    }
    val count = i - start
    if (count < 4) return null
    // A pause just before impact makes extrapolation unreliable.
    if (turn.time - this[i-1].time > (this[i-1].time - this[start].time) / 2) return null

    // Centre the regression on local time to keep long video timestamps stable.
    var time = 0.0
    var x = 0.0
    var y = 0.0
    for (j in start until i) {
        val p = this[j]
        time += (p.time - turn.time) / count
        x += p.pixel.x / count
        y += p.pixel.y / count
    }
    var variance = 0.0
    var vx = 0.0
    var vy = 0.0
    for (j in start until i) {
        val p = this[j]
        val dt = p.time - turn.time - time
        variance += dt * dt
        vx += dt * (p.pixel.x - x)
        vy += dt * (p.pixel.y - y)
    }
    vx /= variance
    vy /= variance
    for (j in start until i) {
        val p = this[j]
        val dt = p.time - turn.time - time
        if (hypot(x + vx*dt - p.pixel.x, y + vy*dt - p.pixel.y) > 4 * scale) return null
    }
    val point = Point(x - vx*time, y - vy*time)
    return point.takeIf { hypot(it.x - turn.pixel.x, it.y - turn.pixel.y) <= 15 * scale }
}

/** A false lock on a background object can end an otherwise measured exchange.
 * Only discard a single spike surrounded by four consecutive, mutually
 * consistent detections. Use stabilized pixels and the actual camera clock. */
private fun RawInference.isolatedSpike(
    i: Int, samples: List<Observation>, candidate: Observation, scale: Double, end: Double,
): Boolean {
    if (samples.size < 2 || i + 2 >= frames.size || frames[i+2].timestamp > end) return false
    val a = samples[samples.lastIndex-1]
    val b = samples.last()
    if (a.time != frames[i-2].timestamp || b.time != frames[i-1].timestamp ||
        (i-1..i+2).any { frames[it].timestamp - frames[it-1].timestamp !in .001.. .05 }) return false

    // Avoid looking up extra camera transforms for points on the current line.
    fun deviation(p: Point, time: Double, finish: Point, until: Double): Double {
        val f = (time - a.time) / (until - a.time)
        return hypot(p.x - a.pixel.x - f * (finish.x - a.pixel.x),
            p.y - a.pixel.y - f * (finish.y - a.pixel.y)) / scale
    }
    if (deviation(candidate.pixel, candidate.time, b.pixel, b.time) <= 15) return false
    val t = frames[i+1].timestamp
    val u = frames[i+2].timestamp
    val c = stabilized(pixel(i+1) ?: return false, t) ?: return false
    val d = stabilized(pixel(i+2) ?: return false, u) ?: return false
    return deviation(b.pixel, b.time, d, u) <= 6 && deviation(c, t, d, u) <= 6 &&
        deviation(candidate.pixel, candidate.time, d, u) > 30
}

/** A fast first displacement across the loss needs three more source
 * intervals moving in the same direction. A static false lock, a second
 * loss, or a turn immediately after the gap cannot establish continuity. */
private fun RawInference.continuesLaunch(
    last: Observation, first: Int, samples: List<Observation>,
): Boolean {
    val start = samples.first()
    val dx = start.pixel.x - last.pixel.x
    val dy = start.pixel.y - last.pixel.y
    val length = hypot(dx, dy)
    val elapsed = samples[3].time - start.time
    if (elapsed !in .045.. .13) return false
    var progress = 0.0
    for (i in 1..3) {
        val obs = samples[i]
        if (frames[first+i].timestamp != obs.time || obs.time - samples[i-1].time !in .001.. .05) return false
        val x = obs.pixel.x - start.pixel.x
        val y = obs.pixel.y - start.pixel.y
        // Stay within 30 degrees and keep advancing along the original chord.
        val along = (dx*x + dy*y) / length
        if (along <= progress || along < .866 * hypot(x, y)) return false
        progress = along
    }
    val speed = hypot(samples[3].pixel.x - start.pixel.x, samples[3].pixel.y - start.pixel.y) / elapsed
    return speed / (length / (start.time - last.time)) in .25..1.25
}

/** Start again only after a short actual loss, with no camera interruption.
 * End on an unexplained jump. Do not follow a static background object. */
private fun RawInference.afterOverhead(
    last: Observation, players: List<PlayerSelection>, scale: Double, limit: Double,
): List<Observation>? {
    val index = frames.binarySearch { it.timestamp.compareTo(last.time) }
    if (index < 0) return null
    val result = mutableListOf<Observation>()
    var previous = last
    val end = minOf(limit, last.time + 2.0)
    var discardedSpike = false
    var fastStart = -1
    for (i in index + 1 until frames.size) {
        val frame = frames[i]
        if (frame.timestamp > end) break
        val back = camera?.at(frame.timestamp)?.let(::invert3x3)
        if (camera != null && back == null) return null
        val dt = frame.timestamp - previous.time
        if (dt > MAX_GAP) {
            // At 23.976–25 fps the two required blanks put reacquisition
            // 120–126 ms after the overhead. Only allow three regular source
            // intervals here. This gap is never part of a displayed path.
            if (result.isNotEmpty() || i != index + 3 || dt > .126 ||
                (index + 1..i).any { frames[it].timestamp - frames[it-1].timestamp !in .039.. .043 }) break
        }
        if (pixel(i) == null) continue
        if (result.isEmpty() && i - index < 3) return null
        val obs = observation(frame, back, players) ?: return null
        if (!discardedSpike && isolatedSpike(i, result, obs, scale, end)) {
            discardedSpike = true
            continue
        }
        val speed = hypot(obs.pixel.x-previous.pixel.x, obs.pixel.y-previous.pixel.y) / (dt * scale)
        if (speed > 3000) break
        if (result.isEmpty() && speed > 450) fastStart = i
        result.add(obs)
        if (fastStart >= 0 && result.size == 4 && !continuesLaunch(last, fastStart, result)) return null
        previous = obs
    }
    return result.takeIf { it.size >= 22 }
}

/** Look for a single abrupt sideways deflection after a descending shot.
 * Support the new direction with the next two observations. */
private fun List<Observation>.replyTurn(scale: Double): Int? {
    var turn: Int? = null
    for (i in 8..size-12) {
        val p = this[i]
        val a = this[i-2]
        val b = this[i+1]
        val c = this[i+2]
        val dt = p.time - a.time
        if (p.time - first().time !in .25.. .65 || dt > MAX_GAP || c.time - p.time > MAX_GAP) continue
        // A single lost sample on the approach at 24–25 fps can still
        // leave nine source intervals. Keep the full contact support check.
        if (i == 8) {
            var gaps = 0
            for (j in 1..i) {
                val interval = this[j].time - this[j-1].time
                if (interval in .078.. .086) gaps++
                else if (interval !in .039.. .043) gaps += 2
            }
            if (gaps != 1) continue
        }
        if (p.pixel.y - a.pixel.y < 90 * scale * dt || b.pixel.y >= p.pixel.y || c.pixel.y >= b.pixel.y) continue
        val vx = (b.pixel.x - p.pixel.x) / (b.time - p.time)
        val next = (c.pixel.x - b.pixel.x) / (c.time - b.time)
        if (vx * next <= 0 || abs(next) < 380 * scale) continue
        val incoming = (p.pixel.x - a.pixel.x) / dt
        fun deflects(speed: Double) = abs(speed) >= 750 * scale && abs(speed - incoming) >= 750 * scale
        // At 50–60 fps the first displacement can be smaller than the fit
        // tolerance. Anchor to the local peak before using two intervals.
        val span = c.time - p.time
        if (span <= .042) {
            if (this[i-1].pixel.y > p.pixel.y) continue
            if (!deflects(vx) && !deflects((c.pixel.x - p.pixel.x) / span)) continue
        } else if (!deflects(vx)) {
            // A steep lift changes vertical speed more than lateral speed.
            // Require sustained lateral travel as well as a sharp reversal.
            val lateral = (c.pixel.x - p.pixel.x) / span
            val up = (p.pixel.y - c.pixel.y) / span
            val down = (p.pixel.y - a.pixel.y) / dt
            if (abs(vx) < 450 * scale || abs(lateral) < 480 * scale ||
                up < 240 * scale || down < 160 * scale || this[i-1].pixel.y >= p.pixel.y ||
                hypot(lateral - incoming, up + down) < 850 * scale) continue
        }
        if (turn != null) return null
        turn = i
    }
    return turn
}

/** A constrained position is never added to a player's recorded track. */
internal fun RawInference.receiverAt(player: PlayerSelection, time: Double): ReplayPoint? {
    val samples = player.track.samples
    val index = frames.binarySearch { it.timestamp.compareTo(time) }
    if (index < 0) return null
    val at = samples.binarySearch { it.frame.compareTo(frames[index].frame) }
    val right = if (at < 0) -at-1 else at+1
    val left = if (at < 0) right-1 else at-1
    fun sample(i: Int): TimedPoint? {
        val s = samples.getOrNull(i) ?: return null
        val t = frames.getOrNull(s.frame - frames.first().frame)?.timestamp ?: return null
        val p = ReplayPoint(s.courtPosition.x - Court.WIDTH_DOUBLES/2, 0.0, s.courtPosition.y - Court.LENGTH/2)
        if ((p.z > 0) != (player.side == CourtSide.NEAR) || abs(p.z) !in .5..7.6 || p.x !in -3.8..3.8) return null
        return TimedPoint(t, p)
    }
    val a = sample(left) ?: return null
    val b = sample(right) ?: return null
    val near = player.side == CourtSide.NEAR
    val centre = bracketedBase(a, b, time, time, near) ?: return null
    if (at >= 0) {
        // Reject an inconsistent observation before applying any smoothing.
        val current = sample(at)?.takeIf { it.point.distance(centre) < .45 } ?: return null
        if (near || samples[left].frame + 1 != samples[at].frame ||
            samples[right].frame - 1 != samples[at].frame) return current.point
        return farDepth(a, current, b,
            sample(left-1)?.takeIf { samples[left-1].frame == samples[left].frame - 1 },
            sample(right+1)?.takeIf { samples[right+1].frame == samples[right].frame + 1 })
    }
    if (!near || samples.getOrNull(left-1)?.frame != samples[left].frame - 1 ||
        samples.getOrNull(right+1)?.frame != samples[right].frame + 1) return centre
    val previous = sample(left-1) ?: return centre
    val next = sample(right+1) ?: return centre
    return centre.withNearMotion(a, b, time, previous, next)
}

/** Both the solver and the temporary court marker use the same bounded gap. */
internal fun bracketedBase(
    a: TimedPoint, b: TimedPoint, turn: Double, time: Double, near: Boolean,
): ReplayPoint? {
    if (a.time >= turn || b.time <= turn || time !in a.time..b.time ||
        turn - a.time > .30 || b.time - turn > .30 || b.time - a.time > .45 ||
        a.point.distance(b.point) > 1.0) return null
    fun valid(p: ReplayPoint) = (p.z > 0) == near && abs(p.z) in .5..7.6 && abs(p.x) <= 3.8
    if (!valid(a.point) || !valid(b.point)) return null
    return a.point.mix(b.point, (time - a.time) / (b.time - a.time))
}
