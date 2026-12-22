package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.apply
import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.rally.ClipWindow
import com.badmintontracker.analysis.raw.RawInference
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.hypot

/** Original, normalized video pixels. Index is the zero-based offset on the source clock. */
@Serializable
data class VideoShuttle(val index: Int, val x: Double, val y: Double)

internal fun RawInference.pixel(i: Int): Point? {
    val s = frames.getOrNull(i)?.shuttle ?: return null
    if (!s.visible || !(s.confidence > 0) || s.x !in 0f..<header.videoWidth.toFloat() ||
        s.y !in 0f..<header.videoHeight.toFloat()) return null
    return Point(s.x.toDouble(), s.y.toDouble())
}

internal fun RawInference.stabilized(raw: Point, t: Double): Point? {
    val motion = camera ?: return raw
    return motion.at(t)?.let(::invert3x3)?.apply(raw.x, raw.y)
}

/** Join the review interval only. No estimated depth or marker spans the missing frames. */
internal fun RawInference.resumesAtTop(left: Int, right: Int, until: Double): Boolean {
    if (left < 1 || right >= frames.lastIndex || right <= left + 1) return false
    val gap = frames[right].timestamp - frames[left].timestamp
    if (gap !in MAX_GAP.. .18) return false
    // Use elapsed time so adjacent jitter at the apex does not decide the turn.
    var start = left - 1
    while (start > 0 && frames[left].timestamp - frames[start].timestamp < .085) start--
    var finish = right + 1
    while (finish < frames.lastIndex && frames[finish].timestamp - frames[right].timestamp < .085) finish++
    if (frames[finish].timestamp > until) return false
    val a = pixel(start) ?: return false
    val b = pixel(left) ?: return false
    val c = pixel(right) ?: return false
    val d = pixel(finish) ?: return false
    val scale = header.videoWidth / 1920.0
    if (maxOf(b.y,c.y) > header.videoHeight * .02 || a.y - b.y < 2*scale || d.y - c.y < 2*scale) return false
    val before = frames[left].timestamp - frames[start].timestamp
    val after = frames[finish].timestamp - frames[right].timestamp
    if (before !in .08.. .15 || after !in .08.. .15) return false
    val dx = c.x - b.x
    val tolerance = 10 * scale + abs(dx) * .35
    if (abs(dx) > 80*scale || abs((b.x-a.x)*gap/before-dx) > tolerance ||
        abs((d.x-c.x)*gap/after-dx) > tolerance) return false
    val motion = camera ?: return true
    return (start..finish).all { motion.at(frames[it].timestamp)?.let(::invert3x3) != null }
}

private val RawInference.hasSelectedCloudTrack: Boolean
    get() = header.modelVersion.startsWith("cloud:") && header.modelVersion.endsWith(":shuttle-v1")

/** Request saved clip times even when the cloud selected only YOLO centres. */
fun RawInference.hasReplayShuttleObservations(): Boolean =
    if (hasSelectedCloudTrack) frames.indices.any { selectedCloudPoint(it) != null }
    else frames.any { it.shuttle?.visible == true }

/**
 * The cloud selector has already followed these observations through slow turns and
 * rejected other courts. A missing TrackNet point may have one selected YOLO centre.
 * This display path never feeds a second vote into hit detection or the 3D solver.
 */
private fun RawInference.selectedCloudPoint(i: Int): Point? {
    val frame = frames[i]
    // Selected pixels stay valid in the source video even if court calibration drops out.
    if (!frame.timestamp.isFinite()) return null
    if (frame.shuttle != null) return pixel(i)
    val box = frame.boxes.singleOrNull { it.classId == 2 } ?: return null
    if (box.confidence !in .18f..1f || box.x1 != box.x2 || box.y1 != box.y2 ||
        box.x1 !in 0f..<header.videoWidth.toFloat() || box.y1 !in 0f..<header.videoHeight.toFloat()) return null
    return Point(box.x1.toDouble(), box.y1.toDouble())
}

/** Keep short runs of actual TrackNet observations throughout each measured exchange.
 * Test motion in the stabilized image but return coordinates in the unmodified video. */
internal fun RawInference.videoShuttles(
    rallies: List<ReplayRally>, windows: List<ClipWindow> = emptyList(),
): List<VideoShuttle> {
    if (frames.isEmpty() || header.videoWidth <= 0 || header.videoHeight <= 0) return emptyList()
    val scale = header.videoWidth / 1920.0
    val marked = BooleanArray(frames.size)
    val selected = hasSelectedCloudTrack

    fun collect(first: Int, last: Int, requireAgreement: Boolean) {
        if (selected) {
            for (i in first..last) marked[i] = true
            return
        }
        var start = first
        var origin: Point? = null
        var previous: Point? = null
        var travel = 0.0
        var votes = 0
        var firstVote = -1
        var lastVote = -1
        fun finish(end: Int) {
            if (end - start < 2) return
            if (requireAgreement) {
                if (votes < 3 || travel < 60 * scale ||
                    frames[end].timestamp - frames[start].timestamp < .18) return
                // Do not extend a short agreement indefinitely into a different motion.
                for (j in start..end) {
                    if (frames[j].timestamp >= frames[firstVote].timestamp - MAX_GAP &&
                        frames[j].timestamp <= frames[lastVote].timestamp + MAX_GAP) marked[j] = true
                }
            } else {
                for (j in start..end) marked[j] = true
            }
        }
        for (i in first..last) {
            val t = frames[i].timestamp
            val source = pixel(i)
            val p = source?.let { stabilized(it, t) }
            val prev = previous
            val dt = if (i == first) 0.0 else t - frames[i-1].timestamp
            val moving = prev != null && p != null && dt > 0 && dt <= MAX_GAP &&
                hypot(p.x-prev.x, p.y-prev.y) / dt / scale in 60.0..3000.0
            if (!moving) {
                finish(i-1)
                start = i
                origin = p
                travel = 0.0
                votes = 0
            }
            if (requireAgreement && p != null) {
                origin?.let { travel = maxOf(travel, hypot(p.x-it.x, p.y-it.y)) }
                if (confirmed(i, source, scale)) {
                    if (votes == 0) firstVote = i
                    lastVote = i
                    votes++
                }
            }
            previous = p
        }
        finish(last)
    }

    for (rally in rallies) {
        val action = rally.action ?: continue
        // The review cue is only a seek target. A player can scrub to the serve.
        val start = frames.binarySearch { it.timestamp.compareTo(maxOf(action.start, rally.start)) }
        val end = frames.binarySearch { it.timestamp.compareTo(minOf(action.end, rally.end)) }
        collect(if (start < 0) -start-1 else start, if (end < 0) -end-2 else end, false)
    }
    // One clip can contain several exchanges. Outside a measured action require
    // sustained travel and corroboration. This pass cannot create a hit or a rally.
    for (window in windows) {
        collect(maxOf(0, window.rally.startFrame), minOf(frames.lastIndex, window.rally.endFrame), true)
    }
    return buildList {
        for (i in marked.indices) if (marked[i]) {
            val p = (if (selected) selectedCloudPoint(i) else pixel(i)) ?: continue
            add(VideoShuttle(i, p.x / header.videoWidth, p.y / header.videoHeight))
        }
    }
}
