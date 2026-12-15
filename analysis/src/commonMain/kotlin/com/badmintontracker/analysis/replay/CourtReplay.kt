package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.player.PlayerTrack
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.*

@Serializable
data class ReplayPoint(val x: Double, val y: Double, val z: Double) {
    internal fun distance(p: ReplayPoint) = hypot(hypot(x-p.x,z-p.z),y-p.y)
}

@Serializable
internal data class TimedPoint(val time: Double, val point: ReplayPoint)

@Serializable
internal data class Flight(val path: List<TimedPoint>, val pixelError: Double, val clearance: Double)

@Serializable
internal data class ReplayData(val firstFrame: Int, val times: DoubleArray, val flights: List<Flight>)

data class ReplayFrame(
    val timestamp: Double,
    val near: ReplayPoint?,
    val far: ReplayPoint?,
    val shuttle: ReplayPoint?,
    val trail: List<ReplayPoint>,
    val shot: Int,
    val clearance: Double?,
    val extent: ReplayPoint = ReplayPoint(3.4, 2.4, 7.1),
)

/** The same source clock drives the native players and the video-free court. */
class CourtReplay private constructor(
    private val near: List<TimedPoint>,
    private val far: List<TimedPoint>,
    private val flights: List<Flight>,
    private val tolerance: Double,
    private val times: DoubleArray?,
    private val fps: Double,
) {
    val hasSourceTimes = times != null
    private fun DoubleArray.indexAt(seconds: Double): Int {
        var low = 0
        var high = size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (this[mid] <= seconds + .001) low = mid + 1 else high = mid
        }
        return low - 1
    }

    /** The player reports integer ms. Step on source PTS, including for VFR videos. */
    fun stepTime(seconds: Double, delta: Int): Double {
        val clock = times ?: return max(0.0, seconds + delta / fps)
        return clock[(clock.indexAt(seconds) + delta).coerceIn(0, clock.lastIndex)]
    }

    // Keep the camera fixed during a rally, including high clears. Compute the
    // bounds once when opening a replay, never by rescanning it at video rate.
    private val extent = run {
        var x = 3.4
        var y = 2.4
        var z = 7.1
        for (flight in flights) for ((_, p) in flight.path) {
            x = max(x, abs(p.x))
            y = max(y, p.y)
            z = max(z, abs(p.z))
        }
        ReplayPoint(x, y, z)
    }

    val shotCount = flights.size
    val start = listOfNotNull(near.firstOrNull(), far.firstOrNull(), flights.firstOrNull()?.path?.first()).minOf { it.time }
    val end = listOfNotNull(near.lastOrNull(), far.lastOrNull(), flights.lastOrNull()?.path?.last()).maxOf { it.time }
    val openingTime = flights.firstOrNull()?.path?.first()?.time ?: start
    fun shotTime(index: Int): Double = flights.getOrNull(index)?.path?.first()?.time ?: openingTime
    fun adjacentShot(seconds: Double, forward: Boolean): Double {
        val i = flights.binarySearch { it.path.first().time.compareTo(seconds + .002) }
        val next = if (i < 0) -i-1 else i+1
        return shotTime((if (forward) next else next-2).coerceIn(0, max(0, shotCount-1)))
    }

    fun frameAt(seconds: Double): ReplayFrame {
        val i = flights.binarySearch { it.path.first().time.compareTo(seconds + .001) }
        val index = if (i < 0) -i-2 else i
        val flight = flights.getOrNull(index)?.takeIf { seconds <= it.path.last().time + .001 }
        val path = flight?.path.orEmpty()
        // No extrapolation through an occlusion. Inside a validated shot, all
        // interpolated points are samples of the fitted physical trajectory.
        val j = path.indexOfLast { it.time <= seconds + .001 }
        val trail = path.take(j+1).map { it.point }
        val timestamp = times?.let { it.getOrNull(it.indexAt(seconds)) } ?: seconds
        val current = trail.lastOrNull()
        val next = path.getOrNull(j+1)
        // Interpolate only inside a validated short interval. Never carry the
        // last detection across a cut or a rejected part of the trajectory.
        val point = if (current != null && next != null && timestamp > path[j].time) {
            val fraction = (timestamp-path[j].time)/(next.time-path[j].time)
            ReplayPoint(current.x+(next.point.x-current.x)*fraction,
                current.y+(next.point.y-current.y)*fraction, current.z+(next.point.z-current.z)*fraction)
        } else current
        return ReplayFrame(
            timestamp, near.position(seconds), far.position(seconds), point,
            if (point == null || point === current) trail else trail+point,
            if (flight == null) 0 else index+1, flight?.clearance, extent,
        )
    }

    private fun List<TimedPoint>.position(t: Double): ReplayPoint? {
        val i = binarySearch { it.time.compareTo(t+.001) }
        val at = if (i < 0) -i-2 else i
        return getOrNull(at)?.takeIf { t-it.time <= tolerance }?.point
    }

    companion object {
        /** A v2/v3 track without a replay extension supplies positions only. */
        fun fromTracks(near: PlayerTrack?, far: PlayerTrack?, fps: Double, encoded: String?): CourtReplay? {
            if (!fps.isFinite() || fps <= 0.0) return null
            val data = encoded?.let { runCatching { Json.decodeFromString<ReplayData>(it) }.getOrNull() }
                ?.takeIf { d ->
                    d.times.indices.all { d.times[it].isFinite() && (it==0 || d.times[it] > d.times[it-1]) } &&
                        d.flights.all { f -> f.path.size >= 2 && f.path.all {
                            it.time.isFinite() && it.point.y in 0.0..12.0 && abs(it.point.x)<5 && abs(it.point.z)<9
                        } }
                }
            fun positions(track: PlayerTrack?) = track?.samples.orEmpty().mapNotNull {
                val time = if (data == null) it.frame/fps else data.times.getOrNull(it.frame-data.firstFrame) ?: return@mapNotNull null
                val x = it.courtPosition.x - Court.WIDTH_DOUBLES/2
                val z = it.courtPosition.y - Court.LENGTH/2
                if (abs(x) <= 5 && abs(z) <= 9) TimedPoint(time,ReplayPoint(x,0.0,z)) else null
            }
            val n = positions(near)
            val f = positions(far)
            if (n.isEmpty() && f.isEmpty()) return null
            return CourtReplay(n, f, data?.flights.orEmpty(), min(.10, 1.5/fps)+.001, data?.times, fps)
                .takeIf { it.end > it.start }
        }
    }
}
