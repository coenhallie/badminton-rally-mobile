package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.raw.RawInference
import kotlin.math.hypot

/** A short fit can end on the ascent of the last clear. Refit only that flight
 * for playback, after the measured rally, contact and ending have been fixed. */
internal fun ReplayCamera.recoverFinalDescent(
    raw: RawInference, players: List<PlayerSelection>, flights: List<Flight>, reviews: List<ReplayRally>,
): List<Flight> {
    if (flights.size < 2 || players.size != 2 || players[0].side == players[1].side) return flights
    val result = flights.toMutableList()
    for (rally in reviews) {
        val action = rally.action ?: continue
        val hit = rally.contacts.lastOrNull() ?: continue
        val end = minOf(action.end, rally.end)
        if (hit.time < maxOf(rally.start, action.start) || end - hit.time !in 1.0..2.5 ||
            rally.videoContacts.any { it.end > hit.time }) continue
        val i = flights.lastFlightIndex(end)
        if (i < 1) continue
        val shot = flights[i]
        val start = shot.path.first()
        val previous = flights[i-1]
        val turn = previous.path.last()
        if (shot.recovered || previous.recovered || result[i].recovered ||
            start.time != hit.time || turn.time != start.time || start.point.distance(turn.point) > .25 ||
            start.point.distance(hit.point) > .20 || start.point.y !in .25..1.8 ||
            start.point.z * shot.path.last().point.z >= 0 || shot.pixelError > 6 * scale) continue
        result[i] = finalClear(raw, players, shot, end) ?: continue
    }
    return result
}

private fun ReplayCamera.finalClear(
    raw: RawInference, players: List<PlayerSelection>, shot: Flight, end: Double,
): Flight? {
    val origin = shot.path.first()
    val split = shot.path.last().time
    if (split - origin.time !in .22.. .65 || end - split < .55) return null
    val frames = raw.frames
    val from = frames.binarySearch { it.timestamp.compareTo(origin.time) }
    val last = frames.binarySearch { it.timestamp.compareTo(end) }
    if (from < 0 || last - from < 23) return null
    val arc = mutableListOf<Observation>()
    var previous = from
    var joined = false
    for (i in from..last) {
        val frame = frames[i]
        val back = raw.camera?.at(frame.timestamp)?.let(::invert3x3)
        if (raw.camera != null && back == null) return null
        if (raw.pixel(i) == null) continue
        val obs = raw.observation(frame, back, players) ?: return null
        val prior = arc.lastOrNull()
        if (prior != null && obs.time - prior.time > MAX_GAP) {
            // Only the original break may span more than the normal tracking gap.
            if (prior.time != split || !raw.resumesInFlight(previous, i, origin.time, end) ||
                prior.pixel.y - obs.pixel.y < 400 * scale * (obs.time - prior.time)) return null
            joined = true
        }
        arc.add(obs)
        previous = i
    }
    if (!joined || arc.size < 24 || arc.size < .75 * (last - from + 1) ||
        arc.first().time != origin.time || arc.last().time != end ||
        !withinReach(arc.first(), origin.point)) return null
    // Without a measured receiver these two depth checks would be identical.
    if (arc.last().players.none { it.z * origin.point.z < 0 }) return null
    val apex = arc.minBy { it.pixel.y }
    if (apex.time - split < .2 || end - apex.time < .25 ||
        arc.last().pixel.y - apex.pixel.y < 90 * scale) return null
    for (i in 1 until arc.size) {
        val a = arc[i-1]
        val b = arc[i]
        val dy = b.pixel.y - a.pixel.y
        if ((if (b.time <= apex.time) dy else -dy) > 8 * scale ||
            hypot(b.pixel.x - a.pixel.x, dy) > 3000 * scale * (b.time - a.time)) return null
    }

    // The last incoming observation and the first outgoing one bracket a hidden
    // launch. Its midpoint is a timing estimate only, never a measured pixel.
    if (arc[1].time - origin.time !in .06..MAX_GAP) return null
    arc[0] = arc.first().copy(time = (origin.time + arc[1].time) / 2, weight = 0.0, contact = origin.point)
    fitDescent(arc, origin)?.let { return it }
    // At floor level the shuttle can merge with its shadow. Retry once
    // before the last 150 ms of this verified descent. Camera, direction and
    // continuity checks above still apply to the entire observed sequence.
    if (arc.last().pixel.y < raw.header.videoHeight * .5) return null
    val short = arc.takeWhile { it.time <= end - .15 }
    if (short.size < 24 || short.last().time - apex.time < .25 ||
        short.last().pixel.y - apex.pixel.y < 90 * scale ||
        short.last().players.none { it.z * origin.point.z < 0 }) return null
    return fitDescent(short, origin)
}

private fun ReplayCamera.fitDescent(arc: List<Observation>, origin: TimedPoint): Flight? {
    val end = arc.last().time
    val fit = fit(arc) ?: return null
    // A descending shuttle can still be metres above the receiver. Its depth
    // must remain stable when we remove the receiver's reach constraint.
    val free = fit(arc.dropLast(1) + arc.last().copy(players = emptyList(), wrists = emptyList())) ?: return null
    if (maxOf(fit.pixelError, free.pixelError) > 7.5 * scale ||
        fit.path.first().point.distance(origin.point) > .20 ||
        fit.path.last().point.z * origin.point.z >= 0 ||
        fit.path.maxOf { it.point.y } < 3.5) return null
    // A fast descent may cover the last few metres in only a handful of
    // frames. Keep the final measured ray when both depth fits agree.
    val lastPoint = fit.path.last()
    val endpoint = atDepth(arc.last().pixel, lastPoint.point.z) ?: return null
    if (endpoint.distance(lastPoint.point) > .25 || endpoint.y < 0 || endpoint.y >= fit.path[fit.path.lastIndex-1].point.y) return null
    val path = fit.playbackPath(mapOf(end to endpoint))
    for (i in arc.indices) {
        val p = fit.path[i].point
        if (p.distance(free.path[i].point) > .25) return null
        val q = project(path[i].point) ?: return null
        if (hypot(q.x - arc[i].pixel.x, q.y - arc[i].pixel.y) > 20 * scale) return null
    }
    return fit.copy(path = listOf(origin) + path.drop(1), recovered = true)
}
