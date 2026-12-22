package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.normalizeFps
import com.badmintontracker.analysis.raw.RawFrame
import com.badmintontracker.analysis.raw.RawInference
import kotlin.math.*

/**
 * A distant player's ankles can sit high in a full-frame pose even when the
 * detector is confident. Compare the same person at two scales occasionally
 * during recovery. A probe is evidence about scale, never a new player.
 */
internal class FarAnkleCalibration(private val raw: RawInference, far: PlayerSelection) {
    private companion object {
        const val MIN_PAIRS = 6
        const val MIN_SHIFT = .01
        const val MAX_SHIFT = .04
        const val WINDOW_S = 16.0
        const val EDGE_ALLOWANCE_S = 4.0
    }

    private val width = raw.header.videoWidth
    private val height = raw.header.videoHeight
    private val stride = max(1, (2 * normalizeFps(raw.header.fps).fps).roundToInt())
    private val offsets = mutableMapOf<Int, Double>()
    private val targets = arrayOfNulls<Target>(raw.frames.size)

    private data class Body(val shoulders: Point, val feet: Point) {
        val span get() = feet.y - shoulders.y
    }
    private data class Target(val person: Int, val body: Body)

    private fun body(points: List<Point>, confidence: List<Float>): Body? {
        fun middle(a: Int, b: Int): Point? {
            if (confidence[a] !in .75f..1f || confidence[b] !in .75f..1f) return null
            return Point((points[a].x + points[b].x) / 2, (points[a].y + points[b].y) / 2)
        }
        return Body(middle(Coco.LEFT_SHOULDER, Coco.RIGHT_SHOULDER) ?: return null,
            middle(Coco.LEFT_ANKLE, Coco.RIGHT_ANKLE) ?: return null)
    }

    init {
        var i = 0
        for ((j, pose) in far.poses.withIndex()) {
            while (i < raw.frames.size && raw.frames[i].frame < pose.frame) i++
            val frame = raw.frames.getOrNull(i) ?: break
            if (frame.frame != pose.frame || !frame.timestamp.isFinite()) continue
            // Avoid adjusting a bystander, or nudging a player across the net.
            // MAX_SHIFT moves somebody at the net 30 cm from the lowest camera
            // in the recordings (1.8 m up, 10 m away). Stay 50 cm clear.
            val floor = far.track.samples[j].courtPosition
            if (floor.x !in -.5..6.6 || floor.y !in -1.5..6.2) continue
            val target = body(pose.keypoints, pose.confidence) ?: continue
            if (target.span !in width * .025..width * .14) continue
            val person = frame.persons.indexOfFirst { p ->
                p.keypoints.size == Coco.COUNT && p.keypoints.indices.all { k ->
                    p.keypoints[k].x.toDouble() == pose.keypoints[k].x &&
                        p.keypoints[k].y.toDouble() == pose.keypoints[k].y
                }
            }
            if (person >= 0) targets[i] = Target(person, target)
        }
    }

    private val enoughPairs = targets.indices.step(stride).count { targets[it] != null } >= MIN_PAIRS

    fun crop(index: Int): PoseCrop? {
        if (!enoughPairs || index % stride != 0 || index in offsets) return null
        val b = targets[index]?.body ?: return null
        val size = round((4 * b.span).coerceIn(width / 6.0, width * .5)).toInt()
        if (size < 48 || size > height) return null
        val left = round(b.feet.x - size * .5).toInt().coerceIn(0, width - size)
        val top = round(b.feet.y - b.span * .5 - size * .5).toInt().coerceIn(0, height - size)
        return PoseCrop(left, top, size, size)
    }

    fun observe(index: Int, candidates: List<PosePerson>) {
        val original = targets[index]?.body ?: return
        val span = original.span
        val match = candidates.mapNotNull { body(it.keypoints, it.keypointConfidence) }.singleOrNull {
            hypot(it.shoulders.x - original.shoulders.x, it.shoulders.y - original.shoulders.y) < .10 * span &&
                abs(it.feet.x - original.feet.x) < .10 * span &&
                abs(it.feet.y - original.feet.y) < .10 * span
        } ?: return
        offsets[index] = (match.feet.y - original.feet.y) / span
    }

    private fun supportedOffset(indices: List<Int>, allowNeutral: Boolean = false): Double {
        if (indices.size < MIN_PAIRS) return 0.0
        val local = indices.distinctBy { raw.frames[it].timestamp }.map { offsets.getValue(it) }.sorted()
        val n = local.size
        if (n < MIN_PAIRS) return 0.0
        val median = (local[(n - 1) / 2] + local[n / 2]) / 2
        val support = local.count { it > MIN_SHIFT }
        if (support >= .75 * n) {
            if (local[3*n/4] - local[n/4] > .05) return 0.0
        } else {
            if (!allowNeutral) return 0.0
            // A near-zero change is not a vote in either direction. Include
            // these checks in the median and spread, and require six clear
            // downward shifts plus a median of at least 2% of body span.
            val opposing = local.count { it < -MIN_SHIFT }
            if (support < MIN_PAIRS || support < 3 * opposing || median < 2 * MIN_SHIFT) return 0.0
            // Interpolate the quartiles so a single check entering this
            // small sample does not move a quartile by a whole observation.
            fun quartile(k: Int): Double {
                val x = k * (n - 1) / 4.0
                val i = x.toInt()
                return local[i] + (local[i+1] - local[i]) * (x - i)
            }
            if (quartile(3) - quartile(1) > .05) return 0.0
        }
        return min(MAX_SHIFT, median)
    }

    private data class Correction(val range: IntRange, val shift: Double)

    /** Prefer whole-window agreement, then uninterrupted unanimous runs.
     * A missed or late check ends a run. The neutral fallback comes last. */
    private fun corrections(window: List<Int>): List<Correction> {
        if (window.size < MIN_PAIRS) return emptyList()
        val broad = supportedOffset(window)
        if (broad > 0.0) return listOf(Correction(raw.frames.indices, broad))
        val runs = mutableListOf<Correction>()
        var start = 0
        for ((j, index) in window.withIndex()) {
            if (offsets.getValue(index) <= MIN_SHIFT) {
                start = j + 1
                continue
            }
            val next = window.getOrNull(j + 1)
            if (next == index + stride && offsets.getValue(next) > MIN_SHIFT &&
                raw.frames[next].timestamp - raw.frames[index].timestamp in .001..2.5) continue
            if (j + 1 - start >= MIN_PAIRS) {
                val shift = supportedOffset(window.subList(start, j + 1))
                if (shift > 0.0) runs.add(Correction(window[start]..index, shift))
            }
            start = j + 1
        }
        val fallback = supportedOffset(window, allowNeutral = true)
        if (fallback > 0.0) runs.add(Correction(raw.frames.indices, fallback))
        return runs
    }

    /** Require six different timestamps and a consistent local direction.
     * Stay within one uninterrupted view and limit displacement to 4% of
     * shoulder-to-ankle height. Preserve original observations on uncertainty. */
    fun apply(frames: List<RawFrame>): List<RawFrame> {
        if (offsets.size < MIN_PAIRS) return frames
        val samples = offsets.keys.sorted()
        var first = 0
        var last = 0
        var segment = 0
        val segments = IntArray(frames.size)
        for (i in frames.indices) {
            val t = frames[i].timestamp
            if (!t.isFinite() || (i > 0 && t - frames[i-1].timestamp !in 0.0..0.5) ||
                (raw.camera != null && raw.camera.at(t)?.let(::invert3x3) == null)) segment++
            segments[i] = segment
        }
        var active = emptyList<Correction>()
        var usedFirst = -1
        var usedLast = -1
        // At the recording boundary one side of the time window is truncated.
        // Borrow at most one check from the longer side, with no contrary vote.
        fun canExtend(start: Int, end: Int, i: Int): Boolean {
            val time = frames[i].timestamp
            if (start < 0 || end > samples.size) return false
            val a = samples[start]
            val b = samples[end-1]
            if (segments[a] != segments[i] || segments[b] != segments[i]) return false
            val left = abs(time - frames[a].timestamp)
            val right = abs(time - frames[b].timestamp)
            return min(left, right) <= EDGE_ALLOWANCE_S && max(left, right) <= WINDOW_S + EDGE_ALLOWANCE_S &&
                (start until end).none { offsets.getValue(samples[it]) < -MIN_SHIFT }
        }
        val shifts = DoubleArray(frames.size)
        for ((i, frame) in frames.withIndex()) {
            val time = frame.timestamp
            if (!time.isFinite()) continue
            while (first < samples.size && (segments[samples[first]] < segments[i] ||
                    (segments[samples[first]] == segments[i] && frames[samples[first]].timestamp < time - WINDOW_S))) first++
            last = max(last, first)
            while (last < samples.size && segments[samples[last]] == segments[i] &&
                frames[samples[last]].timestamp <= time + WINDOW_S) last++
            var start = first
            var end = last
            if (last - first == MIN_PAIRS - 1) {
                if (time - frames.first().timestamp < WINDOW_S && canExtend(first, last+1, i)) end++
                else if (frames.last().timestamp - time < WINDOW_S && canExtend(first-1, last, i)) start--
            }
            if (start != usedFirst || end != usedLast) {
                active = corrections(samples.subList(start, end))
                usedFirst = start
                usedLast = end
            }
            shifts[i] = active.firstOrNull { i in it.range }?.shift ?: 0.0
        }
        // Limit changes to a full correction in half a second. Only ever
        // reduce supported shifts, never spread them into an unsupported gap.
        fun limit(i: Int, neighbour: Int) {
            if (segments[i] != segments[neighbour]) return
            val dt = abs(frames[i].timestamp - frames[neighbour].timestamp)
            shifts[i] = min(shifts[i], shifts[neighbour] + MAX_SHIFT * dt / .5)
        }
        for (i in 1..frames.lastIndex) limit(i, i - 1)
        for (i in frames.lastIndex-1 downTo 0) limit(i, i + 1)
        return frames.mapIndexed { i, frame ->
            val target = targets[i] ?: return@mapIndexed frame
            if (shifts[i] == 0.0) return@mapIndexed frame
            val dy = shifts[i] * target.body.span
            val person = frame.persons[target.person]
            val joints = person.keypoints.mapIndexed { k, p ->
                if (k == Coco.LEFT_ANKLE || k == Coco.RIGHT_ANKLE) p.copy(y = (p.y + dy).toFloat()) else p
            }
            if (joints.takeLast(2).any { it.y !in 0f..<height.toFloat() }) return@mapIndexed frame
            val people = frame.persons.toMutableList()
            people[target.person] = person.copy(keypoints = joints)
            frame.copy(persons = people)
        }
    }
}
