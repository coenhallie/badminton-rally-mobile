package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.Court

data class PositionMap(
    val grid: List<List<Double>>, val peak: Double, val coverage: Double,
    val observedSeconds: Double, val estimatedSeconds: Double, val unknownSeconds: Double?,
    val frontShare: Double, val midShare: Double, val rearShare: Double,
    val poseCoverageOnly: Boolean,
)

internal fun positionMap(
    track: PlayerTrack?, clock: CourtClock, scope: RallyFrames?, side: CourtSide, estimates: Boolean,
): PositionMap {
    val occupancy = CourtOccupancy()
    var observed = 0.0
    var estimated = 0.0
    var front = 0.0
    var mid = 0.0
    var rear = 0.0
    val pts = clock.times
    val whole = scope == null
    var seen = 0
    val samples = track?.samples.orEmpty()
    if (clock.fps > 0 && clock.fps.isFinite()) {
        dwell(samples, clock, scope, estimates) { p, dt, inferred ->
            occupancy.add(p,dt)
            if (inferred) estimated += dt else {
                observed += dt
                seen++
            }
            val depth = if (side == CourtSide.NEAR) p.y-Court.LENGTH/2 else Court.LENGTH/2-p.y
            when {
                depth < FRONT_ZONE_MAX_M -> front += dt
                depth <= MID_ZONE_MAX_M -> mid += dt
                else -> rear += dt
            }
        }
    }
    val total = occupancy.totalSeconds
    fun share(seconds: Double) = if (total > 0) seconds / total else 0.0
    val count = scope?.frameCount ?: clock.frameCount ?: track?.framesWithPose ?: 0
    val coverage = if (count > 0) (seen.toDouble()/count).coerceAtMost(1.0) else 0.0
    val duration = when {
        clock.fps <= 0 || !clock.fps.isFinite() -> null
        pts == null -> (scope?.frameCount ?: clock.frameCount)?.let { it / clock.fps }
        else -> (scope?.selectedRanges() ?: listOf(clock.first..clock.first+pts.lastIndex)).sumOf {
            clock.delta(it.first,it.last) + clock.duration(it.last)
        }
    }
    val grid = occupancy.smoothed()
    return PositionMap(grid,grid.maxOf { it.max() },coverage,observed,estimated,
        duration?.let { (it-total).coerceAtLeast(0.0) },share(front),share(mid),share(rear),whole && clock.frameCount == null)
}
