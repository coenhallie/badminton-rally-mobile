package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.raw.RawFrame
import com.badmintontracker.analysis.rally.ClipWindow
import com.badmintontracker.analysis.rally.DetectorClock
import com.badmintontracker.analysis.raw.RawInference
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.*
import kotlin.uuid.Uuid

/**
 * Independent of rally segmentation. Preserve above-court measurements, undo
 * motion to the marking frame, and split at missing cameras and long gaps.
 * TrackNet's visibility flag isn't a probability. Only class 2 is a shuttle.
 */
fun solveFlights(raw: RawInference, marks: CourtKeypoints, selections: List<PlayerSelection>): SolvedFlights {
    val clock = DetectorClock.from(raw)
    // Without players or a usable clock there is no replay to solve them for.
    if (selections.none { it.track.samples.isNotEmpty() } || !clock.hasSourceTimes) {
        return SolvedFlights(raw, selections, clock, null, null, emptyList())
    }
    val pictures = raw.distinctPictures(selections)
    val camera = ReplayCamera.calibrate(marks,raw.header.videoWidth,raw.header.videoHeight)
    val solved = camera?.flights(pictures?.raw ?: raw, pictures?.selections ?: selections).orEmpty()
    return SolvedFlights(raw, selections, clock, pictures, camera, solved)
}

/**
 * The flights of one recording. Solving them takes no clips, so they can first show
 * the rallies that have none ([includeFlightRallies]) and then go into the [replay].
 */
class SolvedFlights internal constructor(
    internal val raw: RawInference,
    private val selections: List<PlayerSelection>,
    private val clock: DetectorClock,
    private val pictures: DistinctPictures?,
    private val camera: ReplayCamera?,
    /** On the clock the solver worked on. */
    private val solved: List<Flight>,
) {
    /** On the clock of the recording, like the clips. */
    internal val flights: List<Flight> get() = pictures?.onSourceClock(solved) ?: solved

    /** The replay as the phone stores it, reviewed clip by clip. Null when nobody was tracked. */
    fun replay(windows: List<ClipWindow>): String? {
        if (selections.none { it.track.samples.isNotEmpty() }) return null
        val first = raw.frames.firstOrNull()?.frame ?: return null
        val breaks = mutableListOf<Int>()
        val motion = raw.camera
        raw.frames.forEachIndexed { i, f ->
            val valid = f.frame == first+i && f.timestamp.isFinite() && f.timestamp >= 0 &&
                (i == 0 || f.timestamp > raw.frames[i-1].timestamp)
            if (!valid || (motion != null && motion.at(f.timestamp)?.let(::invert3x3) == null)) {
                breaks.add(f.frame)
            }
        }
        @OptIn(kotlin.uuid.ExperimentalUuidApi::class)
        val timing = CourtTiming(Uuid.random().toString(), windows.map {
            DetectorBounds(it.rally.startTimestamp, it.rally.endTimestamp, it.clipStart, it.clipEnd)
        }, breaks, raw.frames.size)
        // Duplicate PTS make frame-exact replay unsafe. Still bind detector bounds
        // to this track so a failed clock cannot resurrect an older clip list.
        val times = clock.times
            ?: return Json.encodeToString(ReplayData(first, doubleArrayOf(), emptyList(), timing = timing))
        val replay = if (pictures == null) review(raw, selections, camera, solved, windows)
            else pictures.onSourceClock(
                review(pictures.raw, pictures.selections, camera, solved, pictures.onContentClock(windows)))
        return Json.encodeToString(replay.copy(firstFrame = first, times = times, timing = timing))
    }
}

/** Everything it takes is on the clock the flights were solved on. */
private fun review(
    raw: RawInference, selections: List<PlayerSelection>, camera: ReplayCamera?, flights: List<Flight>,
    windows: List<ClipWindow>,
): ReplayData {
    val first = raw.frames.first().frame
    val times = DoubleArray(raw.frames.size) { raw.frames[it].timestamp }
    val reviews = reviewRallies(times, flights, windows, selections, first, raw, camera)
    // Recover display paths only after freezing the contact, ending and review evidence.
    val display = camera?.recoverReviewFlights(raw, selections, flights, reviews) ?: flights
    val rallies = if (camera == null) reviews else raw.reviewSettledEndings(reviews, selections, camera)
    return ReplayData(first,times,display,rallies,raw.videoShuttles(rallies, windows))
}

fun reconstructReplay(raw: RawInference, marks: CourtKeypoints, selections: List<PlayerSelection>): String? =
    reconstructReplay(raw, marks, selections, emptyList())

/** For clips that were cut elsewhere, or for none. */
fun reconstructReplay(
    raw: RawInference, marks: CourtKeypoints, selections: List<PlayerSelection>, windows: List<ClipWindow>,
): String? = solveFlights(raw, marks, selections).replay(windows)

internal fun Point.distance(b: Point) = hypot(x-b.x,y-b.y)

/** A second detector can lock onto a light or another court during a dropout.
 * Check both sides in stabilized pixels, using the same motion limit as the
 * video marker plus a small allowance for disagreement between detectors.
 * Leave YOLO-only sequences alone when there is no nearby TrackNet sample. */
private fun RawInference.reachableFromTrack(frame: RawFrame, point: Point): Boolean {
    val index = frame.frame - frames.first().frame
    val scale = header.videoWidth / 1920.0
    fun reachable(step: Int): Boolean {
        var j = index + step
        while (j in frames.indices) {
            val time = frames[j].timestamp
            val dt = (time - frame.timestamp) * step
            if (dt <= 0 || dt > MAX_GAP) break
            val raw = pixel(j)
            if (raw != null) {
                val anchor = stabilized(raw, time) ?: break
                return anchor.distance(point) <= (16 + 3000 * dt) * scale
            }
            j += step
        }
        return true
    }
    return reachable(-1) && reachable(1)
}

/** Undo camera motion. Null outside the picture, where no detector can see. */
private fun RawInference.source(x: Double, y: Double, back: Matrix3x3?): Point? {
    if (x !in 0.0..<header.videoWidth.toDouble() || y !in 0.0..<header.videoHeight.toDouble()) return null
    return if (back == null) Point(x,y) else back.apply(x,y)
}

internal fun RawInference.observation(
    frame: RawFrame, back: Matrix3x3?, selections: List<PlayerSelection>,
): Observation? {
    val tn = frame.shuttle?.takeIf { it.visible && it.confidence > 0f }
        ?.let { source(it.x.toDouble(),it.y.toDouble(),back) }
    // These detectors see the same pixels. Counting agreement twice
    // overweights easy frames. Use a confident YOLO centre only for gaps.
    val point = tn ?: frame.boxes.asSequence()
        .filter { it.classId == 2 && it.confidence in .65f..1f }
        .sortedByDescending { it.confidence }
        .mapNotNull { source((it.x1+it.x2)*.5, (it.y1+it.y2)*.5, back) }
        .firstOrNull { reachableFromTrack(frame, it) } ?: return null
    return sample(frame, back, selections, point, if (tn != null) 1.0 else .75)
}

/** The players around a shuttle position. Zero [weight] for a frame in which nothing saw the shuttle. */
internal fun RawInference.sample(
    frame: RawFrame, back: Matrix3x3?, selections: List<PlayerSelection>, point: Point, weight: Double,
): Observation {
    val players = mutableListOf<ReplayPoint>()
    val wrists = mutableListOf<ObservedWrist>()
    for (selection in selections) {
        val track = selection.track.samples
        val i = track.binarySearch { it.frame.compareTo(frame.frame) }
        if (i<0) continue
        val foot = track[i].courtPosition
        players.add(ReplayPoint(foot.x-Court.WIDTH_DOUBLES/2,0.0,foot.y-Court.LENGTH/2))
        val pose = selection.poses.getOrNull(i)?.takeIf { it.frame == frame.frame } ?: continue
        for (k in 9..10) if ((pose.confidence.getOrNull(k) ?: 0f) in .5f..1f) {
            val p = pose.keypoints.getOrNull(k) ?: continue
            source(p.x,p.y,back)?.let { wrists.add(ObservedWrist(it, players.last())) }
        }
    }
    return Observation(frame.timestamp,point,weight,players,wrists)
}

internal const val MAX_GAP = .12

/** Two adjacent detections on another court can mask one another in the
 * single-point filter. Both jumps must be implausible and three measured
 * points on each side must follow the same line, in the same direction. */
internal fun List<Observation>.detourAt(i: Int, scale: Double): Boolean {
    if (i < 3 || i + 4 >= size) return false
    val a = this[i-1]
    val b = this[i+2]
    val dt = b.time - a.time
    if (dt <= 0 || dt > MAX_GAP) return false
    val out = a.pixel.distance(this[i].pixel)
    if (out < 200 * scale) return false
    val back = b.pixel.distance(this[i+1].pixel)
    val chord = a.pixel.distance(b.pixel)
    if (back < 200 * scale || min(out, back) < 3 * chord ||
        this[i].pixel.distance(this[i+1].pixel) > min(out, back) / 3 ||
        chord / dt !in 100 * scale..3000 * scale) return false
    val dx = b.pixel.x - a.pixel.x
    val dy = b.pixel.y - a.pixel.y
    for (j in i-3..i+4) {
        val p = this[j]
        if (p.weight != 1.0) return false
        if (j == i-3) continue
        val prev = this[j-1]
        val step = p.time - prev.time
        if (step !in .004.. .060) return false
        if (j in i..i+2) continue
        val x = p.pixel.x - prev.pixel.x
        val y = p.pixel.y - prev.pixel.y
        val forward = (x * dx + y * dy) / chord
        if (abs(x * dy - y * dx) > 6 * scale * chord ||
            forward / step !in .25 * chord / dt..3 * chord / dt) return false
    }
    return true
}
