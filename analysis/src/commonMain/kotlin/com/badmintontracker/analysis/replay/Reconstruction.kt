package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.raw.RawFrame
import com.badmintontracker.analysis.raw.RawInference
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.*

/**
 * Independent of rally segmentation. Preserve above-court measurements, undo
 * motion to the marking frame, and split at missing cameras and long gaps.
 * TrackNet's visibility flag isn't a probability. Only class 2 is a shuttle.
 */
fun reconstructReplay(raw: RawInference, marks: CourtKeypoints, selections: List<PlayerSelection>): String? {
    if (selections.none { it.track.samples.isNotEmpty() }) return null
    val first = raw.frames.firstOrNull()?.frame ?: return null
    val times = DoubleArray(raw.frames.size)
    raw.frames.forEachIndexed { i, f ->
        if (f.frame != first+i || !f.timestamp.isFinite() || f.timestamp < 0 ||
            (i > 0 && f.timestamp <= times[i-1])) return null
        times[i] = f.timestamp
    }
    val camera = ReplayCamera.calibrate(marks,raw.header.videoWidth,raw.header.videoHeight)
    val flights = if (camera != null) camera.flights(raw,selections) else emptyList()
    return Json.encodeToString(ReplayData(first,times,flights))
}

private fun Point.distance(b: Point) = hypot(x-b.x,y-b.y)

private fun ReplayCamera.flights(raw: RawInference, selections: List<PlayerSelection>): List<Flight> {
    val flights = mutableListOf<Flight>()
    val observations = mutableListOf<Observation>()
    val width = raw.header.videoWidth
    val height = raw.header.videoHeight
    fun flush() {
        if (observations.size >= 8) flights.addAll(fitSequence(observations))
        observations.clear()
    }
    fun observe(frame: RawFrame, back: Matrix3x3?): Observation? {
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
            .firstOrNull() ?: return null
        val players = mutableListOf<ReplayPoint>()
        val wrists = mutableListOf<Point>()
        for (selection in selections) {
            val track = selection.track.samples
            val i = track.binarySearch { it.frame.compareTo(frame.frame) }
            if (i<0) continue
            val foot = track[i].courtPosition
            players.add(ReplayPoint(foot.x-Court.WIDTH_DOUBLES/2,0.0,foot.y-Court.LENGTH/2))
            val pose = selection.poses.getOrNull(i) ?: continue
            for (k in 9..10) if (pose.confidence[k] >= .5f) {
                val p = pose.keypoints[k]
                source(p.x,p.y)?.let(wrists::add)
            }
        }
        return Observation(frame.timestamp,point,if (tn != null) 1.0 else .75,players,wrists)
    }
    for (frame in raw.frames) {
        val back = raw.camera?.at(frame.timestamp)?.let(::invert3x3)
        if (raw.camera != null && back == null) {
            flush()
            continue
        }
        val obs = observe(frame,back) ?: continue
        if (observations.isNotEmpty() && obs.time-observations.last().time > MAX_GAP) flush()
        observations.add(obs)
    }
    flush()
    return flights
}

private const val MAX_GAP = .12

private fun ReplayCamera.fitSequence(input: List<Observation>): List<Flight> {
    val obs = input.filterIndexed { i,p ->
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
    return accepted
}
