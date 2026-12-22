package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.raw.*
import kotlin.math.*

/** Pixel rectangle relative to the visible source, with exclusive right and bottom. */
data class PoseCrop(val left: Int, val top: Int, val width: Int, val height: Int)

class FarCourtRecovery(private val source: RawInference, marks: CourtKeypoints) {
    private val w = source.header.videoWidth
    private val h = source.header.videoHeight
    private val selector = NearPlayerSelector(marks, w.toDouble(), h.toDouble())
    private val trackingMarks = selector.trackingMarks
    private val covered = BooleanArray(source.frames.size)
    private val updated = source.frames.toMutableList()

    private val calibration: FarAnkleCalibration?

    init {
        if (selector.usable) {
            val far = selectPlayers(source, marks).first { it.side == CourtSide.FAR }
            val known = far.track.samples.mapTo(HashSet()) { it.frame }
            source.frames.forEachIndexed { i, f -> covered[i] = f.frame in known }
            // Calibration never triggers another decode on a complete track.
            calibration = if (covered.any { !it }) FarAnkleCalibration(source, far) else null
        } else calibration = null
    }

    val needed = selector.usable && covered.any { !it }

    /** Both decoders use presentation order. Refuse a shifted second decode. */
    fun cropFor(index: Int, seconds: Double): PoseCrop? {
        val f = source.frames.getOrNull(index) ?: return null
        if (!needed || !seconds.isFinite() || abs(f.timestamp - seconds) > .001) return null
        val transform = source.camera?.at(seconds)
        if (source.camera != null && (transform == null || invert3x3(transform) == null)) return null
        if (covered[index]) return calibration?.crop(index)
        fun project(p: Point) = if (transform == null) p else transform.apply(p.x,p.y)
        val a = project(trackingMarks.netLeft) ?: return null
        val b = project(trackingMarks.netRight) ?: return null
        val l = project(trackingMarks.topLeft) ?: return null
        val r = project(trackingMarks.topRight) ?: return null
        val span = b.x - a.x
        if (span !in 40.0..w*1.5 || !listOf(a,b,l,r).all { it.x.isFinite() && it.y.isFinite() }) return null
        // Leave room for a lunge at the sidelines and raised arms behind the baseline.
        val left = (min(a.x,l.x) - .10 * span).roundToInt().coerceIn(0,w)
        val right = (max(b.x,r.x) + .10 * span).roundToInt().coerceIn(0,w)
        val top = (min(l.y,r.y) - .55 * span).roundToInt().coerceIn(0,h)
        val bottom = (max(a.y,b.y) + .07 * span).roundToInt().coerceIn(0,h)
        if (right-left < 48 || bottom-top < 48 || max(right-left,bottom-top) >= max(w,h)*.95) return null
        return PoseCrop(left, top, right-left, bottom-top)
    }

    /** Input has already been unletterboxed into crop pixels. Keep original
     * source pixels in RAWI. Only apply the inverse motion to test the gates. */
    fun accept(index: Int, seconds: Double, people: List<PosePerson>) {
        if (people.isEmpty()) return
        val crop = cropFor(index, seconds) ?: return
        val f = source.frames[index]
        val inverse = source.camera?.at(f.timestamp)?.let { invert3x3(it) }
        if (source.camera != null && inverse == null) return
        val candidates = people.filter {
            it.keypoints.size == Coco.COUNT && it.keypointConfidence.size == Coco.COUNT &&
                it.keypoints.all { p -> p.x.isFinite() && p.y.isFinite() }
        }.map { p ->
            p.copy(keypoints = p.keypoints.map { Point(it.x + crop.left,it.y + crop.top) })
        }
        if (covered[index]) {
            calibration?.observe(index, candidates)
            return
        }
        val mapped = if (inverse == null) candidates else candidates.map { person ->
            person.copy(keypoints = person.keypoints.map {
                inverse.apply(it.x,it.y) ?: Point(Double.NaN, Double.NaN)
            })
        }
        val passed = selector.candidates(PoseFrame(f.frame, mapped), CourtSide.FAR).passed
        if (passed.isEmpty()) return
        val extras = passed.map { candidate ->
            val p = candidates[candidate.personIndex]
            RawPerson(RawBox(0,p.boxConfidence,0f,0f,0f,0f), p.keypoints.mapIndexed { k, point ->
                RawKeypoint(point.x.toFloat(), point.y.toFloat(), p.keypointConfidence[k])
            })
        }
        updated[index] = f.copy(persons = f.persons + extras)
        covered[index] = true
    }

    fun result(): RawInference = source.copy(frames = calibration?.apply(updated) ?: updated)
}
