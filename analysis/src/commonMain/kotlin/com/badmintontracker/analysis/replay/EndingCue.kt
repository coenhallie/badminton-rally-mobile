package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.raw.RawInference
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.hypot

/** SIDELINE and BASELINE are neutral checks. None of these is a score or a verified fault. */
@Serializable
enum class EndingKind { SIDELINE, BASELINE, WIDE, LONG, NET }

@Serializable
data class EndingCue(val kind: EndingKind, val time: Double)

internal fun List<Flight>.lastFlightIndex(end: Double): Int {
    val index = binarySearch { it.path.first().time.compareTo(end + .001) }
    return if (index < 0) -index - 2 else index
}

private const val SIDELINE = Court.WIDTH_SINGLES / 2
private const val BASELINE = Court.LENGTH / 2
private const val LINE_BAND = .20

/** A descending fit very close to floor height, with no extrapolation beyond its last sample. */
private fun Flight.floorCheck(view: ReplayCamera): EndingCue? {
    val (time, p) = path.last()
    val before = path.lastOrNull { it.time <= time - .08 } ?: return null
    if (p.y !in 0.0.. .12 || before.point.y - p.y < .16 || pixelError > 6 * view.scale) return null
    val lateral = abs(p.x) - SIDELINE
    val deep = abs(p.z) - BASELINE
    val kind = when {
        lateral > LINE_BAND -> EndingKind.WIDE
        deep > LINE_BAND -> EndingKind.LONG
        lateral >= -LINE_BAND && lateral >= deep -> EndingKind.SIDELINE
        deep >= -LINE_BAND -> EndingKind.BASELINE
        else -> return null
    }
    return EndingCue(kind, time)
}

private data class Sample(val time: Double, val pixel: Point)

/** Keep only the contiguous tail. Never fill an occlusion with rendered shuttle positions. */
internal fun RawInference.endingCue(view: ReplayCamera, action: RallyAction, last: Flight?): EndingCue? {
    val flight = last?.takeIf { it.path.first().time >= action.start && it.path.last().time <= action.end }
    val arrival = flight?.path?.last()
    if (arrival != null && action.end - arrival.time <= .08 && arrival.point.y <= .12) {
        // The overall fit can be good even with a bad last detection.
        val i = frames.binarySearch { it.timestamp.compareTo(arrival.time) }
        val measured = pixel(i)?.let { stabilized(it, arrival.time) } ?: return null
        val fitted = view.project(arrival.point) ?: return null
        if (hypot(measured.x - fitted.x, measured.y - fitted.y) > 14 * view.scale) return null
        return flight.floorCheck(view)
    }

    val end = frames.binarySearch { it.timestamp.compareTo(action.end) }
    if (end < 0) return null
    val tail = mutableListOf<Sample>()
    for (i in end downTo 0) {
        val time = frames[i].timestamp
        if (time < action.start || action.end - time > .9) break
        val p = pixel(i)?.let { stabilized(it, time) } ?: break
        val next = tail.lastOrNull()
        if (next != null) {
            val dt = next.time - time
            if (dt <= 0 || dt > .085 || hypot(p.x - next.pixel.x, p.y - next.pixel.y) > 3000 * view.scale * dt) break
        }
        tail.add(Sample(time, p))
    }
    if (tail.size < 4) return null
    tail.reverse()
    view.sideCheck(tail)?.let { return EndingCue(it, action.end) }
    if (arrival == null || action.end - arrival.time !in .25.. .85) return null
    return view.netCheck(tail, arrival)
}

/** The last camera ray must lie outside singles at both baselines. A fast outward
 * trace close to the uncertainty margin earns only a neutral line check. */
private fun ReplayCamera.sideCheck(tail: List<Sample>): EndingKind? {
    val end = tail.last()
    val first = tail.indexOfLast { it.time <= end.time - .095 }
    if (first < 0) return null
    val start = tail[first].pixel
    val p = end.pixel
    if (p.y - start.y < 18 * scale || (first + 1..tail.lastIndex).any {
            tail[it].pixel.y <= tail[it - 1].pixel.y
        }) return null
    val b = tail[tail.lastIndex - 1].pixel
    if (possibleWide(tail[tail.lastIndex - 2].pixel, b, p)) return EndingKind.WIDE
    val near = atDepth(p, BASELINE) ?: return null
    if (near.y !in -.15..1.15) return null
    val side = if (near.x > 0) 1 else -1
    fun margin(q: Point): Double {
        val a = atDepth(q, BASELINE) ?: return Double.NEGATIVE_INFINITY
        val b = atDepth(q, -BASELINE) ?: return Double.NEGATIVE_INFINITY
        return minOf(side * a.x, side * b.x) - SIDELINE
    }
    // Vertical descent can move inward in image pixels on an elevated camera.
    val lateral = side * (near.x - (atDepth(start, BASELINE) ?: return null).x)
    return when {
        lateral >= -.04 && (first..tail.lastIndex).all { margin(tail[it].pixel) > .16 } -> EndingKind.WIDE
        lateral > .06 && margin(b) > 0 && margin(p) > .08 -> EndingKind.SIDELINE
        else -> null
    }
}

/** A net-plane projection alone cannot establish contact. Require a visible
 * return after the incoming fit, abrupt loss of lateral speed below the tape,
 * then a sustained drop in a narrow strip down the mesh. Straight shots abstain. */
private fun ReplayCamera.netCheck(tail: List<Sample>, arrival: TimedPoint): EndingCue? {
    val hit = tail.indexOfFirst { it.time == arrival.time }
    if (hit < 1 || arrival.point.y !in .35..2.7 || abs(arrival.point.z) < .4) return null
    val fitted = project(arrival.point) ?: return null
    val contact = tail[hit].pixel
    if (hypot(contact.x - fitted.x, contact.y - fitted.y) > 12 * scale) return null
    val before = tail.indexOfLast { it.time <= arrival.time - .055 }
    val after = tail.indexOfFirst { it.time >= arrival.time + .055 }
    if (before < 0 || after < 0 || contact.y - tail[before].pixel.y < 5 * scale ||
        contact.y - tail[after].pixel.y < 5 * scale) return null
    val mesh = tail.map { atDepth(it.pixel, 0.0) ?: return null }
    if (mesh.last().y !in -.15.. .4) return null
    for (i in after + 1..tail.lastIndex - 4) {
        val t = tail[i].time
        if (t - arrival.time !in .12.. .55 || tail.last().time - t !in .14.. .45) continue
        val p = mesh[i]
        if (abs(p.x) > Court.WIDTH_DOUBLES / 2 || p.y !in .7..netHeight(p.x) || p.y - mesh.last().y < .55) continue
        val approach = tail.indexOfLast { it.time <= t - .09 }
        if (approach < hit || abs(p.x - mesh[approach].x) < .24 || abs(p.x - mesh[hit].x) < .45) continue
        if ((i + 1..tail.lastIndex).all { j ->
                abs(mesh[j].x - p.x) <= .12 && mesh[j].y <= mesh[j - 1].y + .025
            }) return EndingCue(EndingKind.NET, t)
    }
    return null
}
