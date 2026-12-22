package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.rally.CLIP_POST_ROLL_S
import com.badmintontracker.analysis.rally.CLIP_PRE_ROLL_S
import kotlin.math.abs
import kotlin.math.hypot

/**
 * A player outside the back line can pass the shuttle to the server before
 * play. A single flight or a long pause alone could equally be a real point.
 * Require the receiver's small pickup in the video and a later exchange.
 */
internal fun likelyOpeningHandoff(
    first: ReplayRally, next: ReplayRally, flights: List<Flight>,
    near: List<TimedPoint>, far: List<TimedPoint>, times: DoubleArray, marks: List<VideoShuttle>,
): Boolean {
    val action = first.action ?: return false
    val play = next.action ?: return false
    if (first.start - times.first() !in .0..1.0 || first.end - first.start > 3.0 ||
        next.start - first.end <= CLIP_PRE_ROLL_S + CLIP_POST_ROLL_S ||
        first.contacts.isNotEmpty() || action.returnTime != null || action.cue != null || action.possibleWide ||
        play.returnTime == null || play.returnTime !in play.start..play.end || flights.size < 3) return false

    val feed = flights.first()
    val from = feed.path.first()
    val to = feed.path.last()
    if (feed.recovered || from.time < action.start || to.time > action.end ||
        to.time - from.time !in .8..2.0 || (feed.clearance ?: 0.0) <= 0) return false
    // Whoever hits the feed plays it, also into the net or to the floor: that is how a point ends.
    if (flights[1].path.first().time < next.start) return false
    val receivingNear = to.point.z > 0
    val sign = if (receivingNear) 1 else -1
    val backLine = Court.LENGTH / 2
    if (-sign * from.point.z < backLine + .2 || from.point.y !in .4..1.5 ||
        abs(to.point.z) !in .5..3.5 || abs(to.point.x) > Court.WIDTH_SINGLES / 2 ||
        to.point.y !in .4..1.5) return false
    if (first.videoContacts.size > 1 || first.videoContacts.any {
            it.near != receivingNear || abs(it.time - to.time) > MAX_GAP
        }) return false

    val sender = if (receivingNear) far else near
    val receiver = if (receivingNear) near else far
    val outside = sender.asSequence().takeWhile { it.time <= from.time + MAX_GAP }
        .filter { it.time >= from.time - MAX_GAP && -sign * it.point.z > backLine }
        .count { it.point.groundDistance(from.point) < 1.6 }
    if (outside < 2) return false
    val feet = receiver.asSequence().takeWhile { it.time <= to.time }.dropWhile { it.time < from.time }.toList()
    if (feet.size < 5 || feet.first().time - from.time > MAX_GAP || to.time - feet.last().time > MAX_GAP ||
        feet.last().point.groundDistance(to.point) > 1.6 ||
        feet.any { it.point.z * sign <= 0 || it.point.groundDistance(feet.first().point) > .5 }) return false
    for (i in 1..feet.lastIndex) {
        if (feet[i].time - feet[i-1].time !in .0..MAX_CONTACT_GAP) return false
    }

    // A video-only touch at receipt may be the pickup itself. Insist on two
    // measured flights in the subsequent play, never a display-only recovery.
    if (flights.asSequence().drop(1).takeWhile { it.path.first().time <= play.end }
            .filter { it.isExchange && it.path.first().time >= play.start && it.path.last().time <= play.end }
            .take(2).count() < 2) return false
    return pickupAt(to.time, action.end, times, marks)
}

private fun ReplayPoint.groundDistance(other: ReplayPoint) = hypot(x - other.x, z - other.z)

/** In normalized source coordinates the descending shuttle changes horizontal
 * direction and makes a short, low arc. Discontinuous or missing marks veto it. */
private fun pickupAt(time: Double, end: Double, times: DoubleArray, marks: List<VideoShuttle>): Boolean {
    val arc = marks.asSequence().takeWhile { (times.getOrNull(it.index) ?: Double.MAX_VALUE) <= minOf(time + .4, end) }
        .filter { times[it.index] >= time - .24 }.toList()
    if (arc.size < 7 || arc.any { it.x !in .0..<1.0 || it.y !in .0..<1.0 }) return false
    for (i in 1..arc.lastIndex) {
        val gap = times[arc[i].index] - times[arc[i-1].index]
        if (gap <= 0 || gap > MAX_GAP) return false
    }
    val touch = arc.minBy { abs(times[it.index] - time) }
    if (abs(times[touch.index] - time) > .04 || time - times[arc.first().index] < .15 ||
        times[arc.last().index] - time < .25 || touch.y - arc.first().y < .05) return false
    val incoming = touch.x - arc.first().x
    val outgoing = arc.last().x - touch.x
    if (abs(incoming) < .005 || abs(outgoing) !in .005.. .08 || incoming * outgoing >= 0) return false
    val apex = arc.asSequence().filter { it.index > touch.index }.minByOrNull { it.y } ?: return false
    return touch.y - apex.y in .01.. .08 && arc.last().y - apex.y >= .001 &&
        times[apex.index] - time in .08.. .32
}
