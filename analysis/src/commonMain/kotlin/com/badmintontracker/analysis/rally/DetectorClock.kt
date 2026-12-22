package com.badmintontracker.analysis.rally

import com.badmintontracker.analysis.raw.RawInference
import kotlin.math.ceil
import kotlin.math.floor

/** Frame numbers here are offsets in decode order. Archive pose IDs retain their own origin.
 * Never splice a nominal clock into part of a recording with a broken source clock. */
class DetectorClock private constructor(
    internal val times: DoubleArray?,
    internal val cloud: Boolean,
) {
    val hasSourceTimes: Boolean get() = times != null

    internal fun time(frame: Int, fps: Double): Double = times?.get(frame) ?: frame / fps

    // RawInference has no container end time. Estimate just the last frame's
    // display duration, rather than estimating the entire recording.
    fun duration(totalFrames: Int, fps: Double): Double =
        times?.let { it.last() + 1 / fps } ?: totalFrames / fps

    /** Only synthetic edges (a capped extension or landing buffer) need a lookup.
     * Choose frames inside the cap, with a tolerance for floating-point arithmetic. */
    internal fun boundary(seconds: Double, fps: Double, start: Boolean): Int {
        val adjusted = seconds + if (start) -1e-8 else 1e-8
        val pts = times ?: return if (start) ceil(adjusted * fps).toInt() else floor(adjusted * fps).toInt()
        val index = pts.asList().binarySearch(adjusted)
        if (index >= 0) return index
        return (if (start) -index - 1 else -index - 2).coerceIn(pts.indices)
    }

    companion object {
        /** Preserve the worker's frame thresholds and truncating seconds-to-frames conversion
         * only when comparing with its archived results. */
        val CloudCompatibility = DetectorClock(null, cloud = true)
        val FrameRate = DetectorClock(null, cloud = false)

        fun from(raw: RawInference): DetectorClock {
            val first = raw.frames.firstOrNull()?.frame ?: return FrameRate
            val pts = DoubleArray(raw.frames.size)
            for ((i, frame) in raw.frames.withIndex()) {
                val t = frame.timestamp
                if (frame.frame != first + i || !t.isFinite() || t < 0 || (i > 0 && t <= pts[i-1])) return FrameRate
                pts[i] = t
            }
            return DetectorClock(pts, cloud = false)
        }
    }
}
