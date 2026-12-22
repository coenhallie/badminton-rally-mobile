package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.raw.RawInference
import kotlin.math.abs
import kotlin.math.hypot

/**
 * One bounded retry per supported interval. Only the original fits and video
 * observations can authorize a retry. Never feed a recovery back into analysis.
 */
internal fun ReplayCamera.recoverReviewFlights(
    raw: RawInference, players: List<PlayerSelection>, flights: List<Flight>, rallies: List<ReplayRally>,
): List<Flight> {
    if (players.size != 2 || players[0].side == players[1].side) return flights
    val extra = mutableListOf<Flight>()
    for (rally in rallies) {
        val action = rally.action ?: continue
        val previousIndex = flights.lastFlightIndex(action.start)
        val prior = flights.getOrNull(previousIndex)
        val next = flights.getOrNull(previousIndex + 1)
        // A missing opening can precede an otherwise well tracked exchange.
        // Do not overlap an existing path or use a recovery as an anchor.
        val lift = if (action.returnTime != null && (prior == null || prior.path.last().time < action.start) &&
            next != null && !next.recovered && next.path.last().time <= action.end) {
            val until = minOf(next.path.first().time, rally.videoContacts.firstOrNull()?.start ?: action.end)
            if (until - action.start >= .8) recoverOpeningLift(raw, players, action.start, until) else null
        } else null
        if (lift != null) extra.add(lift)
        // There may already be a measured serve before the first supported
        // contact. Only retry in the unoccupied interval immediately before it.
        val hit = rally.contacts.firstOrNull()
        if (action.returnTime != null && hit != null && hit.time <= action.end) {
            val i = flights.lastFlightIndex(hit.time)
            val outgoing = flights.getOrNull(i)
            val left = flights.getOrNull(i-1)?.path?.last()?.time
            val start = maxOf(action.start, left ?: action.start)
            if (outgoing != null && !outgoing.recovered && outgoing.path.first().time == hit.time &&
                hit.time - start >= .5 && rally.videoContacts.none { it.end > start && it.start < hit.time }) {
                val incoming = recoverIncoming(raw, players, start, outgoing.path.first())
                if (incoming != null && (left == null || left < incoming.path.first().time) &&
                    (lift == null || lift.path.last().time < incoming.path.first().time)) extra.add(incoming)
            }
        }
        // Two separate accepted paths may each have a better contact estimate
        // than the unconstrained fit between them. Keep those endpoints fixed.
        for (i in 1 until rally.contacts.size) {
            val a = rally.contacts[i-1]
            val b = rally.contacts[i]
            if (a.near == b.near || b.time - a.time !in .35..2.5 ||
                rally.videoContacts.any { it.end > a.time && it.start < b.time }) continue
            val index = flights.lastFlightIndex(a.time)
            val left = flights.getOrNull(index) ?: continue
            val right = flights.getOrNull(index+1) ?: continue
            if (left.recovered || right.recovered || left.path.last().time != a.time ||
                right.path.first().time != b.time || left.path.last().point.z * right.path.first().point.z >= 0) continue
            val track = raw.measuredRun(a.time, b.time, players, scale, stopAtLoss = false) ?: continue
            val first = left.path.last()
            val last = right.path.first()
            track.first().contact = first.point
            track.last().contact = last.point
            val flight = checkedFit(track, a.near) ?: continue
            if (flight.path.first().point.distance(first.point) > .20 ||
                flight.path.last().point.distance(last.point) > .20) continue
            // Both end frames already exist. Fill only the unoccupied interior.
            val path = flight.path.toMutableList()
            path[0] = first
            path[path.lastIndex] = last
            if (projectedError(path.first(), track.first()) > 18 * scale ||
                projectedError(path.last(), track.last()) > 18 * scale) continue
            extra.add(flight.copy(path = path))
        }

        // With no fitted flight, begin only where the shuttle is visible again
        // after a likely hit. Stop at a sustained loss, before any possible reply.
        val previous = flights.getOrNull(flights.lastFlightIndex(action.end))
        if (previous != null && previous.path.last().time >= action.start) continue
        for ((i, window) in rally.videoContacts.withIndex()) {
            val limit = minOf(action.end, window.end + 2.5, rally.videoContacts.getOrNull(i+1)?.start ?: action.end)
            if (limit - window.end < .45) continue
            val track = raw.measuredRun(window.end, limit, players, scale, stopAtLoss = true) ?: continue
            val top = track.minBy { it.pixel.y }
            if (top.time - window.end < .18 || track.last().time - top.time < .18 ||
                minOf(track.first().pixel.y, track.last().pixel.y) - top.pixel.y < 65 * scale) continue
            val flight = checkedFit(track, window.near) ?: continue
            if (flight.pixelError > 4 * scale ||
                !withinReach(track.first(), flight.path.first().point) ||
                !withinReach(track.last(), flight.path.last().point)) continue
            extra.add(flight)
            // Test the next exchange against the camera and original tracks.
            // Never use a point from the restored lift as a contact constraint.
            extra.addAll(recoverFastPair(raw, players, track, !window.near, limit))
        }
    }
    val display = if (extra.isEmpty()) flights else (flights + extra).sortedBy { it.path.first().time }
    return recoverOccludedReturns(raw, players, display, rallies)
}

/** A unique secondary detection can check a path but never steer the fit. */
internal fun RawInference.shuttleCheck(range: IntRange): Pair<Int, Point>? {
    val i = range.singleOrNull { i ->
        frames[i].boxes.any { it.classId == 2 && it.confidence in .25f..1f }
    } ?: return null
    val box = frames[i].boxes.singleOrNull { it.classId == 2 && it.confidence in .25f..1f } ?: return null
    // Both mobile engines store just the centre in both corners. The
    // desktop capture can also carry the full detection rectangle.
    val centreOnly = box.x1 == box.x2 && box.y1 == box.y2
    if (!centreOnly && (box.x2 <= box.x1 || box.y2 <= box.y1)) return null
    val centre = Point((box.x1+box.x2)*.5, (box.y1+box.y2)*.5)
    if (centre.x !in .0..<header.videoWidth.toDouble() || centre.y !in .0..<header.videoHeight.toDouble()) return null
    return i to (stabilized(centre, frames[i].timestamp) ?: return null)
}

internal fun ReplayCamera.withinReach(sample: Observation, p: ReplayPoint): Boolean =
    sample.wrists.any { (pixel, foot) ->
        val wrist = atDepth(pixel, p.z)
        foot.z * p.z > 0 && hypot(foot.x - p.x, foot.z - p.z) <= 1.65 &&
            wrist != null && wrist.distance(p) <= 1.05
    }

/** Use direct detections only. Ignore impossible jumps to stationary clutter,
 * but require reacquisition within the same 120 ms limit as the primary fit. */
private fun RawInference.measuredRun(
    start: Double, end: Double, players: List<PlayerSelection>, scale: Double, stopAtLoss: Boolean,
): List<Observation>? {
    val first = frames.binarySearch { it.timestamp.compareTo(start) }
    if (first < 0) return null
    val samples = mutableListOf<Observation>()
    var last = first
    for (i in first until frames.size) {
        val frame = frames[i]
        if (frame.timestamp > end) break
        val back = camera?.at(frame.timestamp)?.let(::invert3x3)
        if (camera != null && back == null) return null
        val previous = samples.lastOrNull()
        val dt = frame.timestamp - frames[last].timestamp
        if (dt > MAX_GAP) return null
        if (pixel(i) == null) {
            if (i == first) return null
            // A lone missing source frame can be checked against the rest of
            // the arc. Two consecutive blanks may conceal the next return.
            if (stopAtLoss && pixel(i+1) == null) break
            continue
        }
        val sample = observation(frame, back, players) ?: return null
        if (previous != null && hypot(sample.pixel.x - previous.pixel.x,
                sample.pixel.y - previous.pixel.y) > 3000 * scale * dt) continue
        samples.add(sample)
        last = i
    }
    if (samples.size < 12 || samples.size < .75 * (last - first + 1)) return null
    val finish = samples.last().time
    if (finish - start < .35 || (!stopAtLoss && finish != end)) return null
    return samples
}

internal fun ReplayCamera.checkedFit(samples: List<Observation>, fromNear: Boolean): Flight? {
    val flight = fit(samples) ?: return null
    val a = flight.path.first().point
    val b = flight.path.last().point
    if ((a.z > 0) != fromNear || a.z * b.z >= 0 || minOf(abs(a.z), abs(b.z)) < .4 ||
        a.y !in .3..3.5 || b.y !in .3..3.5 || flight.pixelError > 5 * scale) return null
    // Median error alone can hide a wrong endpoint or a short spurious turn.
    for ((i, point) in flight.path.withIndex()) {
        val sample = samples[i]
        if (sample.weight == 0.0) {
            // A hidden launch has a 3D reach constraint, no measured pixel at this time.
            val anchor = sample.contact ?: return null
            if (i != 0 || point.point.distance(anchor) > .20 || !withinReach(sample, point.point)) return null
        } else if (projectedError(point, sample) > 15 * scale) return null
    }
    return flight.copy(recovered = true)
}

private fun ReplayCamera.projectedError(fitted: TimedPoint, sample: Observation): Double {
    val p = project(fitted.point) ?: return Double.POSITIVE_INFINITY
    return hypot(p.x - sample.pixel.x, p.y - sample.pixel.y)
}
