package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Court
import kotlin.math.abs
import kotlin.math.hypot

enum class ReturnPressure { PRESSURED, PLAYABLE, UNCLEAR }

/** Observable constraints on a return. These cannot prove a technical mistake. */
enum class ReturnFactor { STRETCHED_REACH, SHORT_FLIGHT, LOW_CONTACT, LATE_APPROACH, MOVING_AT_CONTACT }

/**
 * Evidence about the receiver of the last supported incoming flight. Arrival
 * means the end of the fit. It does not prove contact, a miss or a fault.
 */
data class ReceiverMovement(
    val near: Boolean,
    val arrival: Double,
    val flightSeconds: Double,
    val displacement: Double,
    val movementSeconds: Double,
    val finalDisplacement: Double,
    val finalSeconds: Double,
    val pressure: ReturnPressure,
    val lateSurge: Boolean = false,
    val factor: ReturnFactor? = null,
)

private const val LOOKBACK = .6
private const val FINAL_INTERVAL = .2

internal fun receiverMovement(
    action: RallyAction,
    flights: List<Flight>,
    near: List<TimedPoint>,
    far: List<TimedPoint>,
    finalContact: RacketContact? = null,
    contacts: List<RacketContact> = emptyList(),
    gaps: List<VideoContactWindow> = emptyList(),
): ReceiverMovement? {
    val index = flights.lastFlightIndex(action.end)
    val last = flights.getOrNull(index)?.path ?: return null
    // A line check describes the outgoing shuttle. Only the previous flight,
    // joined at the same supported contact, can describe the hitter's approach.
    val cue = action.cue
    val path = when {
        cue == null -> {
            val arrival = last.last()
            val tail = action.end - arrival.time
            val returned = finalContact != null && action.returnTime == arrival.time &&
                finalContact.time == arrival.time && finalContact.point.distance(arrival.point) <= .18 &&
                tail in .45..2.5
            if (action.possibleWide || (!returned && tail !in -.001.. .45)) return null
            last
        }
        cue.kind == EndingKind.NET -> {
            if (cue.time - last.last().time !in .12.. .55 || action.end - cue.time !in .14.. .45) return null
            last
        }
        else -> {
            val prev = flights.getOrNull(index - 1)?.path ?: return null
            val hit = last.first()
            val arrival = prev.last()
            if (abs(cue.time - last.last().time) > .001 || last.last().point.y !in 0.0.. .12 ||
                arrival.time != hit.time || arrival.point.distance(hit.point) > .45 ||
                hit.point.z * last.last().point.z >= 0) return null
            prev
        }
    }
    val start = path.first()
    val (arrival, shuttle) = path.last()
    val duration = arrival - start.time
    if (start.time < action.start - .001 || duration !in .40..3.0 || path.size < 8) return null
    // Another possible stroke after arrival breaks attribution to this
    // receiver. A final line or net cue may belong to the other player.
    if (contacts.any { it.time > arrival } || gaps.any { it.time > arrival }) return null
    val measuredHit = contacts.any { it.time == arrival && it.point.distance(shuttle) <= .18 }
    val short = duration < LOOKBACK
    if (short && (!measuredHit || contacts.none { it.time == start.time && it.point.distance(start.point) <= .18 } ||
            gaps.any { it.start < arrival && it.end > start.time } ||
            contacts.any { it.time > start.time && it.time < arrival } ||
            (1..path.lastIndex).any { path[it].time - path[it-1].time !in .001..MAX_GAP })) return null
    if (start.point.z * shuttle.z >= 0 || abs(shuttle.z) !in .4..(Court.LENGTH / 2 + .35) ||
        abs(shuttle.x) > Court.WIDTH_DOUBLES / 2 || shuttle.y !in .35..2.7) return null
    // A high or rising track may have stopped well before a return.
    val before = path.lastOrNull { it.time <= arrival - .08 } ?: return null
    if (before.point.y <= shuttle.y) return null

    val isNear = shuttle.z > 0
    val track = if (isNear) near else far
    val window = minOf(duration, LOOKBACK)
    val from = arrival - window
    val first = track.binarySearch { it.time.compareTo(from - .000001) }
    val samples = mutableListOf<TimedPoint>()
    for (i in (if (first < 0) -first - 1 else first) until track.size) {
        val s = track[i]
        if (s.time > arrival + .000001) break
        if ((s.point.z > 0) != isNear || abs(s.point.z) !in .1..(Court.LENGTH / 2 + 1.0) ||
            abs(s.point.x) > Court.WIDTH_DOUBLES / 2 + 1.0) return null
        val previous = samples.lastOrNull()
        if (previous != null) {
            val dt = s.time - previous.time
            if (dt <= 0 || dt > .15 || s.point.distance(previous.point) > .50 + 7 * dt) return null
        }
        samples.add(s)
    }
    if (samples.size < 9 || samples.first().time - from > .065 || arrival - samples.last().time > .065) return null

    // Median foot locations on the presentation clock damp ankle jitter. Never
    // use later recovery steps or interpolate the display marker across a gap.
    fun feet(t: Double): TimedPoint? {
        val points = samples.filter { abs(it.time - t) <= .07 }
        if (points.isEmpty()) return null
        fun median(axis: (TimedPoint) -> Double): Double {
            val values = points.map(axis).sorted()
            return (values[values.size / 2] + values[(values.size - 1) / 2]) / 2
        }
        return TimedPoint(median { it.time }, ReplayPoint(median { it.point.x }, 0.0, median { it.point.z }))
    }
    val initial = feet(from) ?: return null
    val late = feet(arrival - FINAL_INTERVAL) ?: return null
    val end = feet(arrival) ?: return null
    // Filtering at the edges shortens each interval. Compare velocities over
    // the actual elapsed times, especially on variable-frame-rate recordings.
    val seconds = end.time - initial.time
    val lastSeconds = end.time - late.time
    if (seconds < window * .75 || lastSeconds !in .13.. .26) return null
    fun gap(p: TimedPoint) = hypot(shuttle.x - p.point.x, shuttle.z - p.point.z)
    val reach = gap(end)
    if (reach > 1.9) return null
    val travel = initial.point.distance(end.point)
    val lateDistance = late.point.distance(end.point)
    // Conservative screening rules, not probabilities. A long approach must
    // still be closing on the shuttle. Returning to the starting point alone
    // cannot establish that the player had time to prepare.
    val rushed = travel / seconds >= 2.5 && lateDistance / lastSeconds >= 2.5 &&
        (gap(initial) - reach) / seconds >= 2.1 && (gap(late) - reach) / lastSeconds >= 1.75
    // A late start can create the same average speed as sustained pressure.
    // Check whether the receiver was already closing in the first third.
    val early = feet(from + .2)
    val earlySeconds = early?.let { it.time - initial.time } ?: 0.0
    val closingEarly = early != null && earlySeconds >= .1 &&
        (gap(initial) - gap(early)) / earlySeconds >= 1.0
    val pressure = when {
        rushed && closingEarly && (!short || travel >= 1.0) -> ReturnPressure.PRESSURED
        duration >= .85 && reach <= 1.25 && shuttle.y >= .6 && lateDistance / lastSeconds <= 1.0 &&
            samples.all { it.point.distance(end.point) <= .45 } -> ReturnPressure.PLAYABLE
        else -> ReturnPressure.UNCLEAR
    }
    val lateSurge = rushed && earlySeconds >= .1 && !closingEarly
    val factor = when {
        lateSurge -> ReturnFactor.LATE_APPROACH
        !measuredHit -> null
        reach >= 1.35 -> ReturnFactor.STRETCHED_REACH
        shuttle.y <= .55 -> ReturnFactor.LOW_CONTACT
        short && pressure == ReturnPressure.PRESSURED -> ReturnFactor.SHORT_FLIGHT
        pressure == ReturnPressure.PRESSURED -> ReturnFactor.MOVING_AT_CONTACT
        else -> null
    }
    return ReceiverMovement(isNear, arrival, duration, travel, seconds, lateDistance, lastSeconds, pressure,
        lateSurge, factor)
}
