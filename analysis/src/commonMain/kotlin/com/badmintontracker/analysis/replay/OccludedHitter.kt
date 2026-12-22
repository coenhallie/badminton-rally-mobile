package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.raw.RawInference
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Both shots can fail when the only feet detected on the turn belong to the
 * opponent. Retry for playback inside one observed exchange, retaining the
 * original outer contacts. A missing hitter is never a new player measurement.
 */
internal fun ReplayCamera.recoverOccludedReturns(
    raw: RawInference, players: List<PlayerSelection>, flights: List<Flight>, rallies: List<ReplayRally>,
): List<Flight> {
    val extra = mutableListOf<Flight>()
    for (rally in rallies) {
        val action = rally.action ?: continue
        val first = maxOf(rally.start, action.start)
        val last = minOf(rally.end, action.end)
        val until = flights.lastFlightIndex(last)
        for (i in maxOf(0, flights.lastFlightIndex(first))..until) {
            val right = flights[i]
            val end = right.path.first()
            val left = flights.getOrNull(i-1)
            val prior = left?.path?.last()?.takeIf { it.time >= first }
            val start = prior?.time ?: first
            if (right.recovered || end.time > last || end.time - start !in .7..4.5 ||
                (prior != null && !left.isExchange) ||
                rally.videoContacts.any { it.start < end.time && it.end > start } ||
                extra.lastOrNull()?.path?.last()?.time?.let { it > start } == true) continue
            val recovered = maskedReturn(raw, players, start, prior, end)
            if (recovered != null) extra.addAll(recovered)
        }
    }
    return if (extra.isEmpty()) flights else (flights + extra).sortedBy { it.path.first().time }
}

private fun ReplayCamera.maskedReturn(
    raw: RawInference, players: List<PlayerSelection>, start: Double, prior: TimedPoint?, end: TimedPoint,
): List<Flight>? {
    val from = raw.frames.binarySearch { it.timestamp.compareTo(start) }
    val to = raw.frames.binarySearch { it.timestamp.compareTo(end.time) }
    if (from < 0 || to-from < 18 || abs(end.point.z) < .6) return null
    val samples = ArrayList<Observation>()
    // Work backwards from a fitted receiving contact. A sustained loss
    // separates this approach from any earlier shot, even inside one clip.
    for (i in to downTo from) {
        val f = raw.frames[i]
        val back = raw.camera?.at(f.timestamp)?.let(::invert3x3)
        if (raw.camera != null && back == null) return null
        if (samples.isNotEmpty() && samples.last().time-f.timestamp > MAX_GAP) break
        if (raw.pixel(i) != null) samples.add(raw.observation(f, back, players) ?: return null)
    }
    samples.reverse()
    val observedFrom = samples.firstOrNull()?.time ?: return null
    val firstIndex = raw.frames.binarySearch { it.timestamp.compareTo(observedFrom) }
    if (samples.size < .80 * (to - firstIndex + 1)) return null
    if (samples.size < 18 || samples.last().time != end.time || !withinReach(samples.last(),end.point)) return null
    fun other(s: Observation) = s.players.firstOrNull { it.z * end.point.z < 0 }
    // A racket turn has a rapid change in velocity, not just a high apex.
    // Use the strongest change, never try multiple cuts until one happens to fit.
    var cut = -1
    var best = 0.0
    for (i in 3 until samples.size-9) {
        val hit = samples[i]
        if (end.time-hit.time !in .35..1.6 || hit.time-samples.first().time < .18) continue
        val index = raw.frames.binarySearch { it.timestamp.compareTo(hit.time) }
        if (raw.shuttleTurn(index,hit.pixel,scale) != true) continue
        val a = samples[i-2]
        val b = samples[i+2]
        val v = hit.time-a.time
        val w = b.time-hit.time
        val speed = hypot((hit.pixel.x-a.pixel.x)/v - (b.pixel.x-hit.pixel.x)/w,
            (hit.pixel.y-a.pixel.y)/v - (b.pixel.y-hit.pixel.y)/w)
        if (speed > best) { best = speed; cut = i }
    }
    if (cut < 0) return null
    val turn = samples[cut]
    if (other(turn) != null || turn.players.none { it.z * end.point.z > 0 }) return null
    val before = (cut-1 downTo 0).firstOrNull { other(samples[it]) != null } ?: return null
    val after = (cut+1 until samples.size).firstOrNull { other(samples[it]) != null } ?: return null
    val a = samples[before]
    val b = samples[after]
    val left = other(a) ?: return null
    val right = other(b) ?: return null
    val opening = prior == null
    // Allow a longer dropout only on a high opening shot with two stable
    // observations of the receiver behind the service line.
    val high = turn.pixel.y < samples.last().pixel.y - 100 * scale &&
        minOf(abs(left.z), abs(right.z)) > 4.5
    val limit = if (high && (prior == null || prior.point.z * end.point.z < 0)) .28 else .11
    if (b.time-a.time > limit || minOf(turn.time-a.time,b.time-turn.time) > .075 ||
        left.distance(right) > .60) return null

    // Removing the opponent at this instant makes the fit independent of the
    // receiver's interpolated depth. Validate against both actual positions.
    val free = turn.copy(players=emptyList(), wrists=emptyList())
    val outgoing = listOf(free) + samples.subList(cut+1,samples.lastIndex) + samples.last().copy(contact=end.point)
    val reply = fit(outgoing) ?: return null
    val replyHit = reply.path.first().point
    if (replyHit.z * end.point.z >= 0 || reply.path.last().point.distance(end.point) > .30) return null

    val anchored = prior != null && prior.time == samples.first().time
    val launch = when {
        anchored -> 0
        opening -> (0 until cut-8).firstOrNull { i ->
            val origin = samples[i]
            val next = samples[i+1]
            val dt = next.time-origin.time
            dt in .008.. .06 && (origin.pixel.y-next.pixel.y)/dt > 1000*scale &&
                (i == 0 || samples[i-1].pixel.y < origin.pixel.y)
        } ?: return null
        else -> -1
    }
    val incoming = if (launch >= 0) {
        val origin = samples[launch]
        if (turn.time-origin.time !in .55..2.6 || cut-launch < 14) return null
        if (opening) {
            val top = samples.subList(launch,cut).minBy { it.pixel.y }
            if (top.time-origin.time < .22 || turn.time-top.time < .22 ||
                turn.pixel.y-top.pixel.y < 120*scale || !high) return null
        }
        listOf(origin.copy(contact=prior?.point)) + samples.subList(launch+1,cut) + free
    } else null
    val approach = if (incoming != null) fit(incoming) ?: return null else null
    val hit = if (approach != null) {
        val p = approach.path.last().point
        if (p.z * replyHit.z <= 0 || p.distance(replyHit) > 1.5 ||
            approach.path.first().point.z * p.z >= 0) return null
        // Give the longer observed leg more weight at a fast return.
        val weight = approach.path.size.toDouble() / (approach.path.size + reply.path.size)
        atDepth(turn.pixel, p.z * weight + replyHit.z * (1 - weight)) ?: return null
    } else {
        // The apex was lost. Only the fully measured return can be restored.
        if (!high || !samples.take(cut).zipWithNext().all { (x,y) -> y.pixel.y >= x.pixel.y - 3*scale } ||
            reply.pixelError > 3 * scale) return null
        replyHit
    }
    if (hit.y !in .6..3.5 || listOf(left,right).any { it.distance(hit.copy(y=.0)) > 1.9 }) return null
    if (listOf(a,b).none { s ->
        abs(s.time-turn.time) <= .075 && s.wrists.any { wrist ->
            wrist.foot.z * hit.z > 0 && (atDepth(wrist.pixel,hit.z)?.distance(hit) ?: Double.MAX_VALUE) <= 1.25
        }
    }) return null
    val shared = TimedPoint(turn.time,hit)
    // As in terminal recovery, both independent fits must agree on the
    // neighbourhood. Refine the less certain depth against the shared ray.
    val adjustedReply = if (incoming == null) reply else
        fit(listOf(free.copy(contact = hit)) + outgoing.drop(1)) ?: return null
    val second = checkedReturn(adjustedReply, outgoing, shared, end) ?: return null
    if (incoming == null || approach == null) return listOf(second)
    val adjustedApproach = if (opening) approach else
        fit(incoming.dropLast(1) + free.copy(contact = hit)) ?: return null
    val origin = adjustedApproach.path.first()
    val launchPoint = prior ?: run {
        // The shuttle can travel over 100 px during a single exposure interval.
        // Preserve the observed service location at the independently fitted depth.
        val p = atDepth(incoming.first().pixel, origin.point.z) ?: return null
        if (p.distance(origin.point) > .25 || p.y !in .3..1.8 || !withinReach(incoming.first(), p)) return null
        TimedPoint(origin.time, p)
    }
    val first = checkedReturn(adjustedApproach,incoming,launchPoint,shared) ?: return null
    return listOf(first,second)
}

private fun ReplayCamera.checkedReturn(
    fit: Flight, samples: List<Observation>, start: TimedPoint, end: TimedPoint,
): Flight? {
    if (fit.path.first().point.distance(start.point) > .45 ||
        fit.path.last().point.distance(end.point) > .45) return null
    val path = fit.playbackPath(mapOf(start.time to start.point,end.time to end.point))
    // Check the whole displayed path. A single median threshold on the
    // unaligned fit can reject two flights on a subpixel change to one frame.
    var outside = 0
    for (i in path.indices) {
        val p = project(path[i].point) ?: return null
        val sample = samples[i].pixel
        val error = hypot(p.x-sample.x,p.y-sample.y)
        if (error > 20 * scale) return null
        if (error > 12 * scale) outside++
    }
    if (outside * 4 > path.size) return null
    return fit.copy(path = path, recovered = true)
}
