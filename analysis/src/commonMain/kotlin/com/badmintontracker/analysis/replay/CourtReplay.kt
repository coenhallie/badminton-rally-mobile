package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.CourtClock
import com.badmintontracker.analysis.player.PlayerTrack
import com.badmintontracker.analysis.player.orderedUnique
import com.badmintontracker.analysis.player.resolveLocalIntervals
import com.badmintontracker.analysis.player.unsupportedFarFrames
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.*

@Serializable
data class ReplayPoint(val x: Double, val y: Double, val z: Double) {
    internal fun distance(p: ReplayPoint) = hypot(hypot(x-p.x,z-p.z),y-p.y)
}

@Serializable
internal data class TimedPoint(val time: Double, val point: ReplayPoint)

/** Where a flight stops. */
@Serializable
internal enum class FlightEnd {
    /** Across the net to the other player, who may also have let it land. */
    PLAYER,
    /** The last shot of a rally, straight to the floor. */
    FLOOR,
    /** The last shot of a rally, stopped by the net. Its path goes on down to the floor. */
    NET,
}

@Serializable
internal data class Flight(
    val path: List<TimedPoint>, val pixelError: Double,
    /** Null when the shuttle did not pass over the net. */
    val clearance: Double?,
    val recovered: Boolean = false,
    val end: FlightEnd = FlightEnd.PLAYER,
) {
    /** Measured from one player to the other. Only such a flight says anything about a stroke or about who received it. */
    val isExchange get() = !recovered && end == FlightEnd.PLAYER
}

/** Stored atomically with the source clock and player tracks, even for runs
 * without exported clips. Null timing denotes a pre-analytics recording. */
@Serializable
internal data class CourtTiming(
    val run: String, val bounds: List<DetectorBounds>, val cameraBreaks: List<Int> = emptyList(),
    val frameCount: Int? = null,
)

@Serializable
internal data class DetectorBounds(
    val start: Double, val end: Double, val clipStart: Double, val clipEnd: Double,
)

@Serializable
internal data class ReplayData(
    val firstFrame: Int,
    val times: DoubleArray,
    val flights: List<Flight>,
    val rallies: List<ReplayRally> = emptyList(),
    val marks: List<VideoShuttle> = emptyList(),
    val timing: CourtTiming? = null,
)

private fun ReplayData.covers(track: PlayerTrack?) = track?.samples.orEmpty().all {
    it.frame.toLong() - firstFrame in 0L until times.size.toLong()
}

data class ReplayFrame(
    val timestamp: Double,
    val near: ReplayPoint?,
    val far: ReplayPoint?,
    val shuttle: ReplayPoint?,
    val trail: List<ReplayPoint>,
    val shot: Int,
    val clearance: Double?,
    val extent: ReplayPoint = ReplayPoint(3.4, 2.4, 7.1),
    val recovered: Boolean = false,
    /** A court marker only. It supplies no measured joints or player statistics. */
    val estimatedReceiver: ReplayPoint? = null,
    /** Null when this side has no track. Estimates include brief holds. */
    val nearLabel: String? = if (near != null) "Near" else null,
    val farLabel: String? = if (far != null) "Far" else null,
    /** Continuous display time. The source timestamp still identifies the video frame. */
    val motionTime: Double = timestamp,
)

/** What the phone can show about one exchange. No score or fault is inferred. */
data class RallyEnding(
    val key: String, val start: Double, val finish: Double, val hasMotion: Boolean,
    val possibleWide: Boolean, val nearZone: String?, val farZone: String?,
    val receiver: ReceiverMovement? = null,
    val cue: EndingCue? = null,
    val approachZone: String? = null,
    val contacts: List<RacketContact> = emptyList(),
    val videoContacts: List<VideoContactWindow> = emptyList(),
    val earlierFlight: Double? = null,
    val shotTypes: Map<Double, ShotType> = emptyMap(),
)

/** The same source clock drives the native players and the video-free court. */
class CourtReplay private constructor(
    private val near: List<TimedPoint>,
    private val far: List<TimedPoint>,
    private val flights: List<Flight>,
    private val tolerance: Double,
    internal val times: DoubleArray?,
    private val fps: Double,
    internal val recordedRallies: List<ReplayRally>,
    private val marks: List<VideoShuttle>,
    internal val firstFrame: Int,
    internal val timing: CourtTiming?,
    internal val unsupportedFar: Set<Int>,
) {
    val hasSourceTimes = times != null
    /** Earlier cloud downloads either lacked a usable clock or omitted every clip. */
    val hasClipTiming = hasSourceTimes && !timing?.bounds.isNullOrEmpty()
    private fun DoubleArray.indexAt(seconds: Double): Int {
        var low = 0
        var high = size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (this[mid] <= seconds + .001) low = mid + 1 else high = mid
        }
        return low - 1
    }

    // A missing pose may be interpolated. A missing transform makes the court
    // coordinates on either side unsafe to join. Use the same frame IDs as
    // analytics, including a non-zero archive origin and variable frame rate.
    private val cameraLoss = timing?.cameraBreaks.orEmpty().mapNotNull { frame ->
        val offset = frame - firstFrame
        if (times == null) offset / fps else times.getOrNull(offset)
    }.sorted().toDoubleArray()

    private fun lostBetween(start: Double, end: Double): Boolean {
        if (cameraLoss.isEmpty()) return false
        val last = cameraLoss.indexAt(end)
        return last >= 0 && cameraLoss[last] >= start
    }

    /** Match only the currently displayed source frame, including for variable-rate video. */
    fun videoShuttle(seconds: Double): VideoShuttle? {
        val pts = times ?: return null
        if (marks.isEmpty() || !seconds.isFinite() || seconds > pts.last() + .001) return null
        val i = pts.indexAt(seconds)
        if (i < 0 || seconds - pts[i] > MAX_GAP) return null
        return marks.getOrNull(marks.binarySearch { it.index.compareTo(i) })
            ?.takeIf { it.x in 0.0..<1.0 && it.y in 0.0..<1.0 }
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

    // A display-only fit must never become independent evidence of pressure.
    internal val evidenceFlights = flights.filter { it.isExchange }
    val shotCount = flights.size
    val start = listOfNotNull(near.firstOrNull(), far.firstOrNull(), flights.firstOrNull()?.path?.first()).minOf { it.time }
    val end = listOfNotNull(near.lastOrNull(), far.lastOrNull(), flights.lastOrNull()?.path?.last()).maxOf { it.time }
    // Use the same decision for replay navigation and rally-only analytics.
    // Resolve at most once per recording, even when a player changes ends.
    internal val localIntervals by lazy { resolveLocalIntervals(this) }
    internal val openingHandoff = timing != null && times != null && recordedRallies.size >= 2 &&
        !lostBetween(times.first(), recordedRallies[1].start) &&
        likelyOpeningHandoff(recordedRallies[0], recordedRallies[1], flights, near, far, times, marks) &&
        (0..1).all { i ->
            val interval = localIntervals?.getOrNull(i)
            val review = recordedRallies[i]
            interval != null && !interval.fallback && interval.window.startSeconds == review.start &&
                interval.window.endSeconds == review.action?.end
        }
    internal val rallies = if (openingHandoff) recordedRallies.drop(1) else recordedRallies
    private val playbackPaths by lazy {
        val hits = rallies.asSequence().flatMap { it.contacts.asSequence() }.associateBy { it.time }
        val joins = mutableMapOf<Double, ReplayPoint>()
        for (i in 1 until flights.size) {
            val incoming = flights[i-1]
            val outgoing = flights[i]
            val a = incoming.path.last()
            val b = outgoing.path.first()
            val hit = hits[a.time] ?: continue
            if (incoming.recovered || outgoing.recovered || a.time != b.time ||
                lostBetween(a.time - MAX_GAP, a.time + MAX_GAP)) continue
            // Only align when both fits contributed to this same measured hit.
            if (a.point.z * b.point.z > 0 && a.point.distance(b.point) <= .45 &&
                a.point.mix(b.point, .5).distance(hit.point) < .001) joins[a.time] = hit.point
        }
        flights.map { it.playbackPath(joins) }
    }
    val openingTime = if (openingHandoff) rallies.first().start else flights.firstOrNull()?.path?.first()?.time ?: start
    val rallyCount = rallies.size
    /** Resolving saved calls never needs to recalculate the replay's tactical cues. */
    val rallyKeys by lazy {
        rallies.map { rally ->
            listOf(rally.start, rally.end, rally.review).joinToString("-") { (it * 1000).roundToLong().toString() }
        }
    }
    fun rallyIndex(seconds: Double): Int {
        val i = rallies.binarySearch { it.start.compareTo(seconds+.001) }
        return (if (i<0) -i-2 else i).coerceAtLeast(0)
    }

    fun rallyTime(index: Int, review: Boolean): Double {
        val rally = rallies.getOrNull(index) ?: return openingTime
        return (if (review) rally.review else rally.start).coerceIn(start,end)
    }

    /** Estimate foot zones only at a supported action time, never during lost tracking. */
    fun rallyEnding(index: Int): RallyEnding? {
        val rally = rallies.getOrNull(index) ?: return null
        val action = rally.action?.takeIf { it.start >= rally.start && it.end <= rally.end && it.start < it.end }
        val finish = action?.end ?: rally.end
        val key = rallyKeys[index]
        fun zone(track: List<TimedPoint>, isNear: Boolean, at: Double = finish): String? {
            if (action == null) return null
            val i = track.binarySearch { it.time.compareTo(at) }
            val next = if (i < 0) -i-1 else i
            val sample = listOfNotNull(track.getOrNull(next-1), track.getOrNull(next))
                .minByOrNull { abs(it.time - at) } ?: return null
            if (abs(sample.time - at) > .085 || (sample.point.z > 0) != isNear) return null
            return zoneOf(sample.point)
        }
        val cue = if (action?.cue != null) {
            action.cue.takeIf { it.time in action.start..finish && times?.getOrNull(times.indexAt(it.time)) == it.time }
        } else if (action?.possibleWide == true) EndingCue(EndingKind.WIDE, finish) else null
        val contacts = rally.contacts.filter {
            it.time in rally.start..finish && times?.getOrNull(times.indexAt(it.time)) == it.time
        }
        fun onClock(t: Double) = times?.getOrNull(times.indexAt(t)) == t
        val windows = rally.videoContacts.filter { w ->
            action != null && w.start >= action.start && w.end <= finish && w.start < w.time && w.time < w.end &&
                w.end - w.start <= MAX_CONTACT_GAP && onClock(w.start) && onClock(w.time) && onClock(w.end) &&
                contacts.none { abs(it.time - w.time) < CONTACT_SEPARATION }
        }
        val finalContact = contacts.lastOrNull()?.takeIf { hit ->
            hit.time == action?.returnTime && windows.none { it.time > hit.time }
        }
        val receiver = action?.takeIf { it.cue == null || cue != null }
            ?.let { receiverMovement(it, evidenceFlights, near, far, finalContact, contacts, windows) }
        val shotTypes = buildMap {
            if (action != null) for ((i, hit) in contacts.withIndex()) {
                if (hit.time < action.start) continue
                val flight = evidenceFlights.getOrNull(evidenceFlights.lastFlightIndex(hit.time)) ?: continue
                val type = flight.shotType(hit, contacts.getOrNull(i+1), finish, windows) ?: continue
                put(hit.time, type)
            }
        }
        val approach = receiver?.let { zone(if (it.near) near else far, it.near, it.arrival) }
        // A review can now continue beyond the fitted path. Keep the last
        // measured flight accessible without seeking into another exchange.
        val earlierFlight = flights.getOrNull(flights.lastFlightIndex(finish))?.path?.takeIf {
            it.first().time >= rally.start && it.first().time < rally.review - .25 &&
                it.last().time <= min(finish, rally.review + .25)
        }?.first()?.time
        return RallyEnding(key, rally.start, finish, action != null, cue?.kind == EndingKind.WIDE,
            zone(near, true), zone(far, false), receiver, cue, approach, contacts, windows, earlierFlight, shotTypes)
    }

    /** Player-relative side of the estimated flight origin, never a stroke label. */
    fun originZone(shot: Int): String? {
        val p = flights.getOrNull(shot-1)?.takeUnless { it.recovered }?.path?.first()?.point ?: return null
        return zoneOf(p)
    }

    /** Common vertical scale for the flight strip. Never includes untracked intervals. */
    val highestShot: Double by lazy {
        playbackPaths.maxOfOrNull { path -> path.maxOfOrNull { it.point.y } ?: 0.0 } ?: 0.0
    }

    /** Source time in seconds and height in metres, from the exact path drawn in replay. */
    fun shotHeights(index: Int): List<Point> =
        playbackPaths.getOrNull(index)?.map { Point(it.time, it.point.y) }.orEmpty()

    fun shotTime(index: Int): Double = flights.getOrNull(index)?.path?.first()?.time ?: openingTime
    fun adjacentShot(seconds: Double, forward: Boolean): Double {
        val i = flights.binarySearch { it.path.first().time.compareTo(seconds + .002) }
        val next = if (i < 0) -i-1 else i+1
        return shotTime((if (forward) next else next-2).coerceIn(0, max(0, shotCount-1)))
    }

    fun frameAt(seconds: Double): ReplayFrame {
        if (!seconds.isFinite()) {
            return ReplayFrame(
                start, null, null, null, emptyList(), 0, null, extent, false, null,
                if (near.isEmpty()) null else "Near lost",
                if (far.isEmpty()) null else "Far lost",
                start,
            )
        }
        val i = flights.binarySearch { it.path.first().time.compareTo(seconds + .001) }
        val index = if (i < 0) -i-2 else i
        val flight = flights.getOrNull(index)?.takeIf { seconds <= it.path.last().time + .001 }
        val path = if (flight != null) playbackPaths[index] else emptyList()
        // No extrapolation through an occlusion. Inside a validated shot, all
        // interpolated points are samples of the fitted physical trajectory.
        val j = path.indexOfLast { it.time <= seconds + .001 }
        val timestamp = times?.let { it.getOrNull(it.indexAt(seconds)) } ?: seconds
        val current = path.getOrNull(j)?.point
        val next = path.getOrNull(j+1)
        // Interpolate only inside a validated short interval. Never carry the
        // last detection across a cut or a rejected part of the trajectory.
        val point = if (current != null && next != null && seconds > path[j].time && next.time > path[j].time) {
            current.mix(next.point, (seconds - path[j].time) / (next.time - path[j].time))
        } else current
        val nearIndex = near.lastAt(seconds)
        val farIndex = far.lastAt(seconds)
        val nearAt = position(seconds, nearIndex, isNear = true)
        val farAt = position(seconds, farIndex, isNear = false)
        val marker = if (flight?.recovered == true && (nearAt == null || farAt == null)) {
            receiverMarker(index, timestamp, nearAt == null, farAt == null)
        } else null
        // A video clock can be anywhere within one displayed frame. Label
        // against that frame's timestamp, not the UI refresh time.
        val shown = if (times != null) timestamp else floor((seconds + .001) * fps) / fps
        val nearLabel = when {
            near.isEmpty() -> null
            marker != null && marker.z > 0 -> "Near est."
            nearAt == null -> "Near lost"
            near[nearIndex].time != shown -> "Near est."
            else -> "Near"
        }
        val farLabel = when {
            far.isEmpty() -> null
            marker != null && marker.z < 0 -> "Far est."
            farAt == null -> "Far lost"
            far[farIndex].time != shown -> "Far est."
            else -> "Far"
        }
        return ReplayFrame(
            timestamp, nearAt, farAt, point,
            if (point == null) emptyList() else ShuttleTrail(path, j+1, point.takeUnless { it === current }),
            if (flight == null) 0 else index+1, flight?.clearance, extent, flight?.recovered == true, marker,
            nearLabel, farLabel, seconds,
        )
    }

    // Only a shared turn between two recovered paths supports a longer
    // occlusion. Keep the original player and pose confidence windows intact.
    private fun receiverMarker(index: Int, t: Double, missingNear: Boolean, missingFar: Boolean): ReplayPoint? {
        val path = flights[index].path
        val turn = when {
            flights.getOrNull(index-1)?.takeIf { it.recovered }?.path?.last() == path.first() -> path.first()
            flights.getOrNull(index+1)?.takeIf { it.recovered }?.path?.first() == path.last() -> path.last()
            else -> return null
        }
        val isNear = turn.point.z > 0
        if (!(if (isNear) missingNear else missingFar)) return null
        val track = if (isNear) near else far
        val at = track.binarySearch { it.time.compareTo(turn.time) }
        if (at >= 0) return null
        val a = track.getOrNull(-at-2) ?: return null
        val b = track.getOrNull(-at-1) ?: return null
        if (lostBetween(a.time, b.time)) return null
        val centre = bracketedBase(a, b, turn.time, t, isNear) ?: return null
        return if (isNear) nearGap(-at-2, t, centre) else centre
    }

    private fun nearGap(i: Int, t: Double, centre: ReplayPoint): ReplayPoint {
        val clock = times ?: return centre
        val a = near[i]
        val b = near[i+1]
        if (b.time - a.time < .10) return centre
        val previous = near.getOrNull(i-1) ?: return centre
        val next = near.getOrNull(i+2) ?: return centre
        if (clock.getOrNull(clock.indexAt(a.time)-1) != previous.time ||
            clock.getOrNull(clock.indexAt(b.time)+1) != next.time) return centre
        return centre.withNearMotion(a, b, t, previous, next)
    }

    private fun List<TimedPoint>.smoothedDepth(i: Int): ReplayPoint {
        val current = this[i]
        val p = current.point
        val left = getOrNull(i - 1) ?: return p
        val right = getOrNull(i + 1) ?: return p
        if (lostBetween(left.time, right.time)) return p
        if (times == null) {
            if ((current.time - left.time) * fps > 1.5 || (right.time - current.time) * fps > 1.5) return p
        } else {
            val frame = times.indexAt(current.time)
            if (times.getOrNull(frame - 1) != left.time || times.getOrNull(frame + 1) != right.time) return p
        }
        val frame = times?.indexAt(current.time) ?: return farDepth(left, current, right)
        return farDepth(left, current, right,
            getOrNull(i - 2)?.takeIf { times.getOrNull(frame - 2) == it.time && !lostBetween(it.time, left.time) },
            getOrNull(i + 2)?.takeIf { times.getOrNull(frame + 2) == it.time && !lostBetween(right.time, it.time) })
    }

    private fun List<TimedPoint>.lastAt(t: Double): Int {
        val i = binarySearch { it.time.compareTo(t + .001) }
        return if (i < 0) -i-2 else i
    }

    private fun consecutive(a: TimedPoint, b: TimedPoint): Boolean {
        val dt = b.time - a.time
        if (dt !in .001.. .055 || lostBetween(a.time, b.time)) return false
        return if (times == null) dt * fps < 1.5 else times.getOrNull(times.indexAt(a.time) + 1) == b.time
    }

    // The ankle midpoint wobbles when support changes from one foot to the
    // other. A centred five-frame filter has no playback lag. Weight each
    // pair in source time, so even variable-rate constant motion is unchanged.
    private fun List<TimedPoint>.anchor(i: Int, isNear: Boolean): ReplayPoint {
        val centre = this[i]
        val p = if (isNear) centre.point else smoothedDepth(i)
        fun excess(j: Int): Double {
            val a = this[j]
            val b = this[j + 1]
            return a.point.distance(b.point) - (.12 + 8 * (b.time - a.time))
        }
        fun supported(j: Int): Boolean {
            if (j < 0 || j >= lastIndex) return false
            val a = this[j]
            val b = this[j + 1]
            // A shift larger than both endpoints' correction budgets cannot
            // be reconciled. Keep it out of every neighbouring filter.
            return consecutive(a, b) && a.point.z * b.point.z > 0 && abs(a.point.x - b.point.x) <= .32 &&
                excess(j) <= .50
        }
        val left = supported(i - 1)
        val right = supported(i)
        if (!left || !right) {
            // Far ankle depth is particularly noisy at takeoff and landing.
            // At the end of a run require two more continuous observations
            // on the tracked side, with both steps inside the motion bound.
            if (isNear || left == right) return p
            val step = if (left) -1 else 1
            val edge = if (left) i - 1 else i
            if (excess(edge) <= 0) return p
            for (k in 1..2) {
                val j = edge + k * step
                if (!supported(j) || excess(j) > 0) return p
            }
            val neighbour = this[i + step].point
            return p.copy(z = p.z + ((neighbour.z - p.z) * .5).coerceIn(-.25, .25))
        }
        fun pair(radius: Int): ReplayPoint {
            val a = this[i - radius]
            val b = this[i + radius]
            return a.point.mix(b.point, (centre.time - a.time) / (b.time - a.time))
        }
        // Far depth already has a separate spike correction. Only use the
        // wider window there when a single step exceeds the normal motion bound.
        val bigStep = excess(i - 1) > 0 || excess(i) > 0
        val target = when {
            supported(i - 2) && supported(i + 1) -> centre.point * .375 + pair(1) * .5 + pair(2) * .125
            // A three-frame window at an occlusion can still damp a large
            // step, provided another observed step supports the same run.
            bigStep && (supported(i - 2) || supported(i + 1)) -> centre.point.mix(pair(1), .625)
            else -> return p
        }
        val candidate = if (isNear || bigStep) target else target.copy(z = p.z)
        val origin = if (bigStep) centre.point else p
        val limit = if (bigStep) .25 else .09
        return origin.mix(candidate, min(1.0, limit / max(.001, origin.distance(candidate))))
    }

    private fun position(t: Double, at: Int, isNear: Boolean): ReplayPoint? {
        val track = if (isNear) near else far
        val a = track.getOrNull(at) ?: return null
        if (lostBetween(a.time, t)) return null
        val b = track.getOrNull(at+1)
        val start = track.anchor(at, isNear)
        // A brief occlusion can carry a floor marker between plausible positions.
        // The skeleton has a separate, much shorter confidence window.
        if (b != null && t > a.time && b.time-a.time in .001.. .28 && !lostBetween(a.time, b.time)) {
            val dt = b.time-a.time
            val end = track.anchor(at + 1, isNear)
            val u = (t - a.time) / dt
            val bound = .12 + (if (dt <= .105) 8.0 else 6.0) * dt
            if (consecutive(a, b) && start.distance(end) <= bound) {
                val left = track.getOrNull(at - 1)?.takeIf { consecutive(it, a) }
                val right = track.getOrNull(at + 2)?.takeIf { consecutive(b, it) }
                val previous = left?.let { track.anchor(at - 1, isNear) }
                    ?.takeIf { it.distance(start) <= .12 + 8 * (a.time - left.time) }
                val next = right?.let { track.anchor(at + 2, isNear) }
                    ?.takeIf { it.distance(end) <= .12 + 8 * (right.time - b.time) }
                // Keep short tracks and the edges of gaps linear.
                if (previous == null || next == null) return start.mix(end, u)
                val before = a.time - left.time
                val after = right.time - b.time
                return ReplayPoint(
                    motionCoordinate(start.x, end.x, u, dt, previous.x, before, next.x, after),
                    .0,
                    motionCoordinate(start.z, end.z, u, dt, previous.z, before, next.z, after),
                )
            }
            if (a.point.distance(b.point) <= bound) {
                val centre = start.mix(end, u)
                return if (isNear) nearGap(at, t, centre) else centre
            }
        }
        return if (t-a.time <= tolerance) start else null
    }

    companion object {
        /** A v2/v3 track without a replay extension supplies positions only. */
        fun fromTracks(near: PlayerTrack?, far: PlayerTrack?, fps: Double, encoded: String?): CourtReplay? {
            if (!fps.isFinite() || fps <= 0.0) return null
            val decoded = encoded?.let { runCatching { Json.decodeFromString<ReplayData>(it) }.getOrNull() }
            val data = decoded?.takeIf { d ->
                // Use a single clock for both players. A truncated extension
                // must not silently drop a player or shorten the replay.
                d.times.isNotEmpty() && d.covers(near) && d.covers(far) &&
                    d.times.indices.all { d.times[it].isFinite() && (it==0 || d.times[it] > d.times[it-1]) } &&
                    d.flights.all { f ->
                        f.pixelError.isFinite() && f.clearance?.isFinite() != false &&
                            f.path.size >= 2 && f.path.all {
                                it.time.isFinite() &&
                                    it.point.x.isFinite() && it.point.y.isFinite() && it.point.z.isFinite() &&
                                    it.point.y in 0.0..12.0 && abs(it.point.x) < 5 && abs(it.point.z) < 9
                            } &&
                            (1 until f.path.size).all { f.path[it].time > f.path[it - 1].time }
                    } &&
                    d.rallies.all { r ->
                        r.start.isFinite() && r.end.isFinite() && r.review.isFinite()
                    } &&
                    d.marks.all { m -> m.x.isFinite() && m.y.isFinite() }
            }
            // Only a deliberate timing-only record has bounds and an empty clock.
            val timingOnly = decoded?.takeIf {
                it.times.isEmpty() && it.timing != null && it.flights.isEmpty() && it.rallies.isEmpty()
            }
            val first = data?.firstFrame ?: timingOnly?.firstFrame ?: 0
            val unsupported = unsupportedFarFrames(far, CourtClock(fps, first, data?.times,
                data?.timing?.cameraBreaks.orEmpty().toSet()))
            fun positions(track: PlayerTrack?, omit: Set<Int> = emptySet()) =
                track?.samples.orEmpty().orderedUnique().mapNotNull {
                    if (it.frame in omit) return@mapNotNull null
                    val time = if (data == null) (it.frame - first)/fps else data.times[it.frame-first]
                    val x = it.courtPosition.x - Court.WIDTH_DOUBLES/2
                    val z = it.courtPosition.y - Court.LENGTH/2
                    if (time.isFinite() && x.isFinite() && z.isFinite() && abs(x) <= 5 && abs(z) <= 9) {
                        TimedPoint(time, ReplayPoint(x, 0.0, z))
                    } else null
                }
            val n = positions(near)
            val f = positions(far, unsupported)
            if (n.isEmpty() && f.isEmpty()) return null
            val flights = data?.flights.orEmpty().let { list ->
                if ((1 until list.size).any { list[it].path.first().time < list[it - 1].path.first().time })
                    list.sortedBy { it.path.first().time } else list
            }
            val rallies = data?.rallies.orEmpty()
                .filter { it.review in it.start..it.end && it.start < it.end }
                .let { list ->
                    if ((1 until list.size).any { list[it].start < list[it - 1].start })
                        list.sortedBy { it.start } else list
                }
                .ifEmpty { reviewRallies(data?.times ?: doubleArrayOf(), flights, emptyList(), emptyList()) }
            val marks = data?.marks.orEmpty().let { list ->
                if ((1 until list.size).any { list[it].index <= list[it - 1].index })
                    list.sortedBy { it.index }.distinctBy { it.index } else list
            }
            return CourtReplay(n, f, flights, min(.10, 1.5/fps)+.001, data?.times, fps,
                rallies, marks, first, data?.timing ?: timingOnly?.timing, unsupported)
                .takeIf { it.end > it.start }
        }
    }
}

internal fun zoneOf(p: ReplayPoint): String? {
    val depth = abs(p.z)
    if (depth < .1 || depth > Court.LENGTH/2+.7) return null
    val distance = when {
        abs(depth-Court.LENGTH/6) < .15 || abs(depth-Court.LENGTH/3) < .15 -> return null
        depth < Court.LENGTH/6 -> "forecourt"
        depth < Court.LENGTH/3 -> "midcourt"
        else -> "rear court"
    }
    val side = if (p.z > 0) "Near" else "Far"
    val x = if (p.z>0) p.x else -p.x
    val lane = when {
        x > 1.15 -> "right"
        x < -1.15 -> "left"
        abs(x) < .85 -> "centre"
        else -> return "$side · $distance"
    }
    return "$side · $distance · $lane"
}
