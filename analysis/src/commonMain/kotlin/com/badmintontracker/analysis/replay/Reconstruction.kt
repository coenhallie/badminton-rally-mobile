package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.raw.RawFrame
import com.badmintontracker.analysis.rally.ClipWindow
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
fun reconstructReplay(raw: RawInference, marks: CourtKeypoints, selections: List<PlayerSelection>): String? =
    reconstructReplay(raw, marks, selections, emptyList())

fun reconstructReplay(
    raw: RawInference,
    marks: CourtKeypoints,
    selections: List<PlayerSelection>,
    windows: List<ClipWindow>,
): String? {
    if (selections.none { it.track.samples.isNotEmpty() }) return null
    val first = raw.frames.firstOrNull()?.frame ?: return null
    val times = DoubleArray(raw.frames.size)
    var validClock = true
    val breaks = mutableListOf<Int>()
    val motion = raw.camera
    raw.frames.forEachIndexed { i, f ->
        val valid = f.frame == first+i && f.timestamp.isFinite() && f.timestamp >= 0 &&
            (i == 0 || f.timestamp > times[i-1])
        if (!valid) validClock = false
        if (!valid || (motion != null && motion.at(f.timestamp)?.let(::invert3x3) == null)) {
            breaks.add(f.frame)
        }
        times[i] = f.timestamp
    }
    @OptIn(kotlin.uuid.ExperimentalUuidApi::class)
    val timing = CourtTiming(Uuid.random().toString(), windows.map {
        DetectorBounds(it.rally.startTimestamp, it.rally.endTimestamp, it.clipStart, it.clipEnd)
    }, breaks, raw.frames.size)
    // Duplicate PTS make frame-exact replay unsafe. Still bind detector bounds
    // to this track so a failed clock cannot resurrect an older clip list.
    if (!validClock) {
        return Json.encodeToString(ReplayData(first, doubleArrayOf(), emptyList(), timing = timing))
    }
    val camera = ReplayCamera.calibrate(marks,raw.header.videoWidth,raw.header.videoHeight)
    val flights = if (camera != null) camera.flights(raw,selections) else emptyList()
    val reviews = reviewRallies(times, flights, windows, selections, first, raw, camera)
    // Recover display paths only after freezing the contact, ending and review evidence.
    val display = camera?.recoverReviewFlights(raw, selections, flights, reviews) ?: flights
    val extended = camera?.recoverFinalDescent(raw, selections, display, reviews) ?: display
    val rallies = if (camera == null) reviews else raw.reviewSettledEndings(reviews, selections, camera)
    return Json.encodeToString(ReplayData(first,times,extended,rallies,raw.videoShuttles(rallies, windows),timing))
}

private fun Point.distance(b: Point) = hypot(x-b.x,y-b.y)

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

internal fun RawInference.observation(
    frame: RawFrame, back: Matrix3x3?, selections: List<PlayerSelection>,
): Observation? {
    val width = header.videoWidth
    val height = header.videoHeight
    fun source(x: Double, y: Double): Point? {
        if (x !in 0.0..<width.toDouble() || y !in 0.0..<height.toDouble()) return null
        return if (back == null) Point(x,y) else back.apply(x,y)
    }
    val tn = frame.shuttle?.takeIf { it.visible && it.confidence > 0f }
        ?.let { source(it.x.toDouble(),it.y.toDouble()) }
    // These detectors see the same pixels. Counting agreement twice
    // overweights easy frames. Use a confident YOLO centre only for gaps.
    val point = tn ?: frame.boxes.asSequence()
        .filter { it.classId == 2 && it.confidence in .65f..1f }
        .sortedByDescending { it.confidence }
        .mapNotNull { source((it.x1+it.x2)*.5, (it.y1+it.y2)*.5) }
        .firstOrNull { reachableFromTrack(frame, it) } ?: return null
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
            source(p.x,p.y)?.let { wrists.add(ObservedWrist(it, players.last())) }
        }
    }
    return Observation(frame.timestamp,point,if (tn != null) 1.0 else .75,players,wrists)
}

private fun ReplayCamera.flights(raw: RawInference, selections: List<PlayerSelection>): List<Flight> {
    val flights = mutableListOf<Flight>()
    val observations = mutableListOf<Observation>()
    fun flush() {
        if (observations.size >= 8) flights.addAll(fitSequence(observations))
        observations.clear()
    }
    for (frame in raw.frames) {
        val back = raw.camera?.at(frame.timestamp)?.let(::invert3x3)
        if (raw.camera != null && back == null) {
            flush()
            continue
        }
        val obs = raw.observation(frame,back,selections) ?: continue
        if (observations.isNotEmpty() && obs.time-observations.last().time > MAX_GAP) flush()
        observations.add(obs)
    }
    flush()
    return flights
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

private fun ReplayCamera.fitSequence(input: List<Observation>): List<Flight> {
    var skip = -1
    val obs = input.filterIndexed { i,p ->
        if (i == skip) return@filterIndexed false
        if (input.detourAt(i, scale)) {
            skip = i+1
            return@filterIndexed false
        }
        if (i==0 || i==input.lastIndex) return@filterIndexed true
        val a = input[i-1].pixel
        val b = input[i+1].pixel
        val jump = min(a.distance(p.pixel),b.distance(p.pixel))
        jump < 55*scale || jump < a.distance(b)*2
    }
    // Velocity discontinuities, using elapsed time rather than a fixed frame
    // stride. Suppress adjacent candidates for the same hit.
    val peaks = mutableListOf<Pair<Int,Double>>()
    for (i in 3 until obs.size-3) {
        val p = obs[i]
        var l = i-1
        var r = i+1
        while (l>0 && p.time-obs[l].time<.055) l--
        while (r<obs.lastIndex && obs[r].time-p.time<.055) r++
        fun velocity(a: Observation,b: Observation) = Point(
            (b.pixel.x-a.pixel.x)/(b.time-a.time), (b.pixel.y-a.pixel.y)/(b.time-a.time),
        )
        val v = velocity(obs[l],p)
        val w = velocity(p,obs[r])
        val jump = v.distance(w)/scale
        val speed = hypot(v.x,v.y)*hypot(w.x,w.y)
        if (speed == 0.0) continue
        val turn = (v.x*w.x+v.y*w.y)/speed
        if (jump>360 && (turn<.45 || (jump>850 && turn<.88))) peaks.add(i to jump*(1.5-turn))
    }
    val cuts = mutableListOf<Int>()
    for ((i,_) in peaks.sortedByDescending { it.second }) {
        if (cuts.none { abs(obs[i].time-obs[it].time)<.19 }) cuts.add(i)
    }
    val parts = (listOf(0)+cuts.sorted()+obs.lastIndex).zipWithNext { a,b -> obs.subList(a,b+1) }
    val fits = parts.map { part ->
        if ((1 until part.size).any { part[it].time-part[it-1].time > MAX_GAP }) null else fit(part)
    }
    for (i in 1 until fits.size) {
        val a = fits[i-1] ?: continue
        val b = fits[i] ?: continue
        val end = a.path.last().point
        val start = b.path.first().point
        if (end.distance(start)>1.5) continue
        val wa = a.path.size/(scale+a.pixelError)
        val wb = b.path.size/(scale+b.pixelError)
        val hit = parts[i].first()
        hit.contact = atDepth(hit.pixel,(end.z*wa+start.z*wb)/(wa+wb))
    }
    val accepted = mutableListOf<Flight>()
    for ((i,part) in parts.withIndex()) {
        val initial = fits[i] ?: continue
        val result = if (part.first().contact != null || part.last().contact != null) fit(part) ?: continue else initial
        val last = accepted.lastOrNull()?.path?.last()
        if (last?.time == part.first().time && last.point.distance(result.path.first().point) > .45) {
            // An impossible teleport at a shared hit: keep the better supported fit.
            if (accepted.last().pixelError <= result.pixelError) continue
            accepted.removeAt(accepted.lastIndex)
        }
        accepted.add(result)
    }
    // Only fill a rejected tail, leaving all accepted paths and their clocks intact.
    for (i in parts.indices.reversed()) {
        val part = parts[i]
        if (obs.last().time - part.last().time > .45) break
        if (fits[i] != null) continue
        val extra = recoverTerminal(part)
        if (extra.isEmpty()) continue
        val first = extra.first().path.first()
        val last = extra.last().path.last()
        if (accepted.any { flight ->
                val start = flight.path.first()
                val end = flight.path.last()
                (end.time == first.time && end.point.distance(first.point) > .45) ||
                    (start.time == last.time && start.point.distance(last.point) > .45)
            }) continue
        accepted.addAll(extra)
        accepted.sortBy { it.path.first().time }
        break
    }
    return accepted
}
