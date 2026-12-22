package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.Point
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot

/** Reference positions are keyed by zero-based decode offset. */
data class SideReference(val empty: Boolean, val positions: Map<Int, Point>)

/** Keep the original gated statistics alongside unconditional denominators. */
data class SideScore(
    val samples: Int,
    val right: Int,
    val wrong: Int,
    val unknown: Int,
    val falsePositives: Int,
    val medianM: Double?,
    val p95M: Double?,
    /** Samples over pose frames, both without camera-lost frames. */
    val coverage: Double,
    val cameraCoverage: Double?,
    val fullCoverage: Double,
    val playCoverage: Double?,
    val missed: Int,
    val allMedianM: Double?,
    val allP95M: Double?,
)

/** Within this of the reference, a sample is counted as the right person. */
const val RIGHT_PERSON_M = 1.0

/** Camera outages supply no observations. Their frames remain in the recording,
 * in-play and reference denominators. [excluded] contains original pose IDs. */
fun scoreSide(
    samples: List<PlayerSample>,
    framesWithPose: Int,
    reference: SideReference,
    recordingFrames: Int,
    excluded: Set<Int> = emptySet(),
    excludedPoseFrames: Int = 0,
    firstFrame: Int = 1,
    playOffsets: Set<Int>? = null,
): SideScore {
    require(recordingFrames > 0)
    val offsets = 0 until recordingFrames
    val counted = samples.filter { it.frame !in excluded }.associateBy { it.frame - firstFrame }
    require(counted.keys.all { it in offsets } && excluded.all { it - firstFrame in offsets })
    val errors = counted.mapNotNull { (index, sample) ->
        if (reference.empty) return@mapNotNull null
        val truth = reference.positions[index] ?: return@mapNotNull null
        hypot(sample.courtPosition.x - truth.x, sample.courtPosition.y - truth.y)
    }
    val right = errors.filter { it <= RIGHT_PERSON_M }
    val poseFrames = framesWithPose - excludedPoseFrames
    val validFrames = recordingFrames - excluded.size
    val play = playOffsets?.filter { it in offsets }?.takeIf { it.isNotEmpty() }
    fun List<Double>.quantile(p: Double) = takeIf { it.isNotEmpty() }?.let { percentile(it, p) }
    return SideScore(
        samples = counted.size,
        right = right.size,
        wrong = errors.size - right.size,
        unknown = if (reference.empty) 0 else counted.size - errors.size,
        falsePositives = if (reference.empty) counted.size else 0,
        medianM = right.quantile(50.0),
        p95M = right.quantile(95.0),
        coverage = if (poseFrames <= 0) 0.0 else counted.size.toDouble() / poseFrames,
        cameraCoverage = if (validFrames <= 0) null else counted.size.toDouble() / validFrames,
        fullCoverage = counted.size.toDouble() / recordingFrames,
        playCoverage = play?.let { it.count(counted::containsKey).toDouble() / it.size },
        missed = reference.positions.keys.count { it in offsets && it !in counted },
        allMedianM = errors.quantile(50.0),
        allP95M = errors.quantile(95.0),
    )
}

/** Linear-interpolated percentile, numpy's default (`np.percentile`). */
fun percentile(values: List<Double>, p: Double): Double {
    val sorted = values.sorted()
    if (sorted.size == 1) return sorted[0]
    val rank = p / 100.0 * (sorted.size - 1)
    val lower = floor(rank).toInt()
    val upper = ceil(rank).toInt()
    if (lower == upper) return sorted[lower]
    return sorted[lower] + (sorted[upper] - sorted[lower]) * (rank - lower)
}
