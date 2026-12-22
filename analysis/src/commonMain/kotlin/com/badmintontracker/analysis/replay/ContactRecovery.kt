package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.raw.RawInference
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/** A review interval in source time. No depth, court zone or stroke is inferred in a tracking gap. */
@Serializable
data class VideoContactWindow(val start: Double, val time: Double, val end: Double, val near: Boolean)

internal const val MAX_CONTACT_GAP = .18
internal const val CONTACT_SEPARATION = .20

private data class GapSample(val time: Double, val point: Point?, val cameraValid: Boolean)
private data class GapVelocity(val x: Double, val y: Double) {
    val speed = hypot(x, y)
    fun advance(p: Point, dt: Double) = Point(p.x + x * dt, p.y + y * dt)
}

private fun Point.distanceTo(p: Point) = hypot(x - p.x, y - p.y)

/** Only bridge missing detections and impossible jumps. A normal turn, even
 * a very sharp one, belongs to the fitted-contact pass. Units are source px/s. */
private fun List<GapSample>.resumption(i: Int, scale: Double): Int? {
    val origin = this[i].point ?: return null
    for (j in i + 1..lastIndex) {
        val dt = this[j].time - this[i].time
        if (!this[j].cameraValid || dt <= 0 || dt > MAX_CONTACT_GAP) break
        val p = this[j].point ?: continue
        if (origin.distanceTo(p) > 3000 * scale * dt) continue
        if (j == i + 1) return null
        // A stationary background detection may eventually enter the speed
        // bound as time passes. Never choose it as a moving endpoint.
        val previous = this[j - 1].point
        if (previous == null || previous.distanceTo(p) > 3000 * scale * (this[j].time - this[j - 1].time)) return j
    }
    return null
}

/** Require at least three observations along each short, approximately straight segment. */
private fun List<GapSample>.velocity(i: Int, step: Int, scale: Double): GapVelocity? {
    val origin = this[i].point ?: return null
    var k = i + step
    var lastTime = this[i].time
    var lastPoint = origin
    while (k in indices) {
        val sample = this[k]
        k += step
        val dt = sample.time - this[i].time
        if (!sample.cameraValid || dt * step <= 0 || abs(dt) > MAX_CONTACT_GAP) break
        val p = sample.point ?: continue
        // Check each new point against the last accepted measurement. A repeated
        // jump can be close enough to the anchor but unreachable from that point.
        if (p.distanceTo(lastPoint) > 3000 * scale * abs(sample.time - lastTime)) continue
        val v = GapVelocity((p.x - origin.x) / dt, (p.y - origin.y) / dt)
        if (v.speed < 180 * scale) return null
        if (lastTime != this[i].time) {
            val predicted = v.advance(origin, lastTime - this[i].time)
            if (predicted.distanceTo(lastPoint) > 12 * scale) return null
            if (abs(dt) >= .055) return v
        }
        lastTime = sample.time
        lastPoint = p
    }
    return null
}

private data class GapTurn(val index: Int, val pixel: Point)

/** Closest simultaneous approach of the two image-plane velocities. Use the
 * intersection only to check reach. Never insert this pixel into the replay. */
private fun List<GapSample>.turn(i: Int, j: Int, scale: Double): GapTurn? {
    val a = velocity(i, -1, scale) ?: return null
    val b = velocity(j, 1, scale) ?: return null
    if (a.x * b.x + a.y * b.y > .4 * a.speed * b.speed) return null
    val dx = a.x - b.x
    val dy = a.y - b.y
    val change = hypot(dx, dy)
    if (change < 500 * scale) return null
    val dt = this[j].time - this[i].time
    val p = this[i].point ?: return null
    val q = b.advance(this[j].point ?: return null, -dt)
    val t = ((q.x - p.x) * dx + (q.y - p.y) * dy) / (change * change)
    if (t !in 0.0..dt) return null
    val left = a.advance(p, t)
    val right = b.advance(q, t)
    if (left.distanceTo(right) > min(48 * scale, 12 * scale + .32 * dt * min(a.speed, b.speed))) return null
    val index = (i + 1 until j).minBy { abs(this[it].time - this[i].time - t) }
    return GapTurn(index, Point((left.x + right.x) / 2, (left.y + right.y) / 2))
}

internal fun RawInference.recoverContacts(
    view: ReplayCamera, players: List<PlayerSelection>, flights: List<Flight>, rally: ReplayRally,
    contacts: List<RacketContact>,
): List<VideoContactWindow> {
    if (players.size != 2 || players[0].side == players[1].side) return emptyList()
    val startTime = rally.action?.start ?: rally.start
    val endTime = rally.action?.end ?: rally.end
    val first = frames.binarySearch { it.timestamp.compareTo(startTime) }.let { if (it < 0) -it - 1 else it }
    val last = frames.binarySearch { it.timestamp.compareTo(endTime) }.let { if (it < 0) -it - 2 else it }
    if (last - first < 6) return emptyList()
    val track = (first..last).map { i ->
        val time = frames[i].timestamp
        val p = pixel(i)
        if (p == null) {
            // A missing camera transform is not a missing shuttle.
            GapSample(time, null, camera == null || camera?.at(time)?.let(::invert3x3) != null)
        } else {
            val stable = stabilized(p, time)
            GapSample(time, stable, stable != null)
        }
    }
    val result = mutableListOf<VideoContactWindow>()
    for (i in 2..track.lastIndex - 4) {
        val j = track.resumption(i, view.scale) ?: continue
        val start = track[i].time
        val end = track[j].time
        val fit = flights.getOrNull(flights.lastFlightIndex(start))
        if (fit != null && fit.path.last().time > end) continue
        val turn = track.turn(i, j, view.scale) ?: continue
        val time = track[turn.index].time
        if (contacts.any { abs(it.time - time) < CONTACT_SEPARATION } ||
            result.lastOrNull()?.let { time - it.time < CONTACT_SEPARATION } == true) continue
        val side = reachingSide(view, players, first + turn.index, turn.pixel) ?: continue
        result.add(VideoContactWindow(start, time, end, side == CourtSide.NEAR))
    }
    return result
}
