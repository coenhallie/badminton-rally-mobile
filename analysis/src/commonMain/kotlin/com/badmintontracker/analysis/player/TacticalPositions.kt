package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.replay.CourtReplay
import kotlin.math.abs

data class ReceivingPosition(val index: Int, val time: Double, val position: Point)
data class Recovery(val index: Int, val time: Double, val seconds: Double)

/** A receiver needs five measured positions around the opponent's impact.
 * Recovery measures a sustained return to the player's own typical position
 * after a displaced hit. A new stroke or a lost track censors the attempt. */
internal fun tacticalPositions(
    track: PlayerTrack, side: CourtSide, clock: CourtClock, replay: CourtReplay?,
    windows: List<RallyWindow>, profile: MovementProfile, swapped: (Int) -> Boolean,
): Pair<List<ReceivingPosition>,List<Recovery>> {
    val receiving = mutableListOf<ReceivingPosition>()
    val recoveries = mutableListOf<Recovery>()
    val pts = clock.times ?: return receiving to recoveries
    val depth = profile.overallBehindServiceLineM ?: return receiving to recoveries
    val near = side == CourtSide.NEAR
    val sign = if (near) 1 else -1
    val typical = Point(Court.WIDTH_DOUBLES/2 + sign * (profile.overallLateralFromCentreM ?: 0.0),
        Court.LENGTH/2 + sign * (Court.SERVICE_LINE + depth))
    val samples = track.samples
    fun valid(p: Point) = (p.y-Court.LENGTH/2)*sign in .1..8.7 && p.x in -1.0..Court.WIDTH_DOUBLES + 1
    for (rally in replay?.rallies.orEmpty()) {
        val hits = rally.contacts.sortedBy { it.time }
        for ((i,hit) in hits.withIndex()) {
            val window = windows.singleOrNull { hit.time in it.startSeconds..it.endSeconds } ?: continue
            val offset = pts.asList().binarySearch(hit.time)
            if (offset < 0) continue
            val f = offset + clock.first
            val j = samples.binarySearch { it.frame.compareTo(f) }
            if (j < 0) continue
            val at = samples[j].courtPosition
            if (!valid(at)) continue
            if ((hit.near != swapped(f)) != near) {
                if (j < 2 || j+2 >= samples.size || !clock.continuous(f-2,f+2) ||
                    clock.time(f-2) < maxOf(rally.start,window.startSeconds) ||
                    clock.time(f+2) > minOf(rally.end,window.endSeconds)) continue
                if ((-2..2).all { d ->
                        val sample = samples[j+d]
                        sample.frame == f+d && valid(sample.courtPosition) && sample.courtPosition.distance(at) < .70
                    }) receiving += ReceivingPosition(window.index,hit.time,at)
                continue
            }
            if (at.distance(typical) <= .75) continue
            val stop = minOf(rally.end,window.endSeconds,hit.time+3.0,
                hits.getOrNull(i+1)?.time ?: Double.POSITIVE_INFINITY)
            var arrival: Double? = null
            for (k in j+1 until samples.size) {
                val sample = samples[k]
                val time = clock.time(sample.frame)
                val prev = samples[k-1]
                val p = sample.courtPosition
                if (time > stop || sample.frame != prev.frame+1 || !valid(p) ||
                    !clock.continuous(prev.frame,sample.frame) ||
                    p.distance(prev.courtPosition) > .15 + 8*clock.delta(prev.frame,sample.frame)) break
                if (p.distance(typical) > .75) arrival = null
                else if (arrival == null) arrival = time
                else if (time-arrival >= .12-1e-6) {
                    recoveries += Recovery(window.index,hit.time,arrival-hit.time)
                    break
                }
            }
        }
    }
    return receiving to recoveries
}
