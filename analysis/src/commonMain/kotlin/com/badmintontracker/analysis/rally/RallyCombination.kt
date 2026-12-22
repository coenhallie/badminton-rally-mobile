package com.badmintontracker.analysis.rally

import kotlin.math.max
import kotlin.math.min

/**
 * Merge the filtered track's rally list with the raw track's bounds.
 *
 * The filtered track's splits are trustworthy but its noise rejection trims
 * rally tails; the raw track has accurate bounds but fabricates rallies in
 * idle windows. So: keep the filtered list, widen each edge toward any
 * overlapping raw bound by at most `maxExtensionSec`, and clamp to neighbours.
 * Raw rallies overlapping nothing are dropped entirely.
 *
 * The neighbour clamp reads the ORIGINAL filtered bounds, not the refined
 * ones, so the output windows can overlap each other: one raw rally spanning
 * two filtered rallies widens the first one forwards and the second one
 * backwards past it. That is the source's behaviour and callers must expect
 * it - `padRallyWindows` is written to tolerate overlapping input for exactly
 * this reason.
 */
fun refineRallies(
    filtered: List<Rally>,
    raw: List<Rally>,
    fps: Double,
    maxExtensionSec: Double = RALLY_GAP_SECONDS,
    clock: DetectorClock = DetectorClock.FrameRate,
): List<Rally> {
    val safeFps = if (fps.isFinite() && fps > 0.0) fps else 30.0
    val out = ArrayList<Rally>(filtered.size)
    for ((i, f) in filtered.withIndex()) {
        var start = f.startTimestamp
        var end = f.endTimestamp
        val overlapping = raw.filter {
            min(end, it.endTimestamp) > max(start, it.startTimestamp)
        }
        val first = overlapping.minByOrNull { it.startTimestamp }
        val last = overlapping.maxByOrNull { it.endTimestamp }
        if (first != null && last != null) {
            val rawStart = first.startTimestamp
            val rawEnd = last.endTimestamp
            start = max(start - maxExtensionSec, min(rawStart, start))
            end = min(end + maxExtensionSec, max(rawEnd, end))
        }
        if (i > 0) start = max(start, filtered[i - 1].endTimestamp + 0.05)
        if (i + 1 < filtered.size) end = min(end, filtered[i + 1].startTimestamp - 0.05)
        if (!start.isFinite() || !end.isFinite() || start > end) continue
        // Keep the chosen detector's exact frame. Only a guard landing
        // between detections needs to be snapped onto the source clock.
        val startFrame = when {
            clock.cloud -> (start * safeFps).toInt()
            start == f.startTimestamp -> f.startFrame
            first != null && start == first.startTimestamp -> first.startFrame
            else -> clock.boundary(start, safeFps, start = true)
        }
        val rawEndFrame = when {
            clock.cloud -> (end * safeFps).toInt()
            end == f.endTimestamp -> f.endFrame
            last != null && end == last.endTimestamp -> last.endFrame
            else -> clock.boundary(end, safeFps, start = false)
        }
        val endFrame = max(startFrame, rawEndFrame)
        if (clock.hasSourceTimes) {
            start = clock.time(startFrame, safeFps)
            end = clock.time(endFrame, safeFps)
        }
        if (end < start) end = start
        out.add(Rally(out.size + 1, startFrame, endFrame, start, end, end - start))
    }
    return out
}

/**
 * Fraction of the shorter rally that must overlap for two to be "the same".
 *
 * Named because the A/B comparator has to use the same number: if the union
 * merges a pair at 0.5 and the comparator matched at some other value, the
 * two disagree about how many rallies exist and nothing reports it.
 */
const val RALLY_OVERLAP_THRESHOLD: Double = 0.5

/**
 * Combine two rally lists, deduplicating by temporal overlap.
 *
 * Two rallies are the same when their overlap exceeds `overlapThreshold` of
 * the SHORTER one's duration. Overlapping pairs collapse to the union of
 * their bounds.
 */
fun unionRallies(
    a: List<Rally>,
    b: List<Rally>,
    fps: Double,
    overlapThreshold: Double = RALLY_OVERLAP_THRESHOLD,
    clock: DetectorClock = DetectorClock.FrameRate,
): List<Rally> {
    val safeFps = if (fps.isFinite() && fps > 0.0) fps else 30.0
    val combined = ArrayList<Rally>()
    for (r in (a + b).sortedBy { it.startTimestamp }) {
        val i = combined.indexOfFirst { c ->
            overlapsByFraction(r.startTimestamp, r.endTimestamp, c.startTimestamp, c.endTimestamp, overlapThreshold)
        }
        if (i < 0) {
            combined.add(r)
        } else {
            // Sorted by start, so the existing rally always supplies the opening frame.
            val c = combined[i]
            if (r.endTimestamp > c.endTimestamp) {
                combined[i] = c.copy(endFrame = r.endFrame, endTimestamp = r.endTimestamp)
            }
        }
    }
    return combined.mapIndexed { i, c ->
        c.copy(
            id = i + 1,
            startFrame = if (clock.cloud) (c.startTimestamp * safeFps).toInt() else c.startFrame,
            endFrame = if (clock.cloud) (c.endTimestamp * safeFps).toInt() else c.endFrame,
            durationSeconds = max(0.0, c.endTimestamp - c.startTimestamp),
        )
    }
}

/**
 * Are these two time ranges "the same rally"?
 *
 * True when they overlap by more than [threshold] of the SHORTER one's
 * duration. Shared by [unionRallies] and by the A/B comparator on purpose:
 * two definitions of rally identity would let the union merge a pair the
 * comparator reports as unmatched, and that disagreement is invisible in
 * both places.
 */
internal fun overlapsByFraction(
    aStart: Double,
    aEnd: Double,
    bStart: Double,
    bEnd: Double,
    threshold: Double,
): Boolean {
    val start = max(aStart, bStart)
    val end = min(aEnd, bEnd)
    if (end <= start) return false
    val shorter = min(aEnd - aStart, bEnd - bStart)
    return shorter > 0 && (end - start) / shorter >= threshold
}
