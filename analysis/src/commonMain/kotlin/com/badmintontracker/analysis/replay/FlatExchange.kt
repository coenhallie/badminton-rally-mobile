package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.Phase1Output
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.rally.RALLY_GAP_SECONDS
import com.badmintontracker.analysis.rally.Rally
import com.badmintontracker.analysis.rally.padRallyWindows
import com.badmintontracker.analysis.raw.RawInference
import kotlin.math.abs

/** Three consecutive low, alternating traversals. Static clutter, a lone toss
 * or a direction change across an occlusion cannot supply a return. */
internal class FlatExchange(private val scale: Double) {
    private var last: Point? = null
    private var lastFrame = -1
    private var lastTime = 0.0
    private var direction = 0
    private var legs = 0
    private var start = 0
    private var turn = 0
    private var turnTime = 0.0
    private var turnX = 0.0
    private var startedAt = 0.0

    /** First frame offset of a supported exchange ending here, or -1. */
    fun offer(i: Int, t: Double, p: Point): Int {
        if (!scale.isFinite() || scale <= 0.0 || !t.isFinite() || !p.x.isFinite() || !p.y.isFinite()) {
            last = null
            lastFrame = -1
            direction = 0
            return -1
        }
        val previous = last
        val dt = t - lastTime
        last = p
        val contiguous = i == lastFrame + 1 && dt in .001.. .075
        val before = lastTime
        lastFrame = i
        lastTime = t
        if (!contiguous || previous == null) {
            direction = 0
            return -1
        }
        val dx = p.x - previous.x
        if (abs(dx) / dt / scale !in 240.0..2600.0 || !(abs(p.y - previous.y) <= .5 * abs(dx) + 2 * scale)) {
            direction = 0
            return -1
        }
        fun sustained(frame: Int, time: Double, x: Double) = frame - turn >= 4 &&
            time - turnTime in .16..1.0 && abs(x - turnX) >= 110 * scale
        val sign = if (dx > 0) 1 else -1
        if (direction != sign) {
            if (direction != 0 && sustained(i - 1, before, previous.x)) legs++ else {
                legs = 0
                start = i - 1
                startedAt = before
            }
            direction = sign
            turn = i - 1
            turnTime = before
            turnX = previous.x
        }
        return if (legs >= 2 && sustained(i, t, p.x) && t - startedAt >= .70) start else -1
    }
}

/** Extra candidates for a new local analysis only. Never edit an existing clip
 * or borrow its padding as evidence. Preserve the cloud comparison pipeline. */
fun Phase1Output.includeFlatExchanges(raw: RawInference, duration: Double): Phase1Output {
    if (raw.header.videoWidth <= 0 || !duration.isFinite() || duration <= 0) return this
    val run = FlatExchange(raw.header.videoWidth / 1920.0)
    val extra = mutableListOf<Rally>()
    var last = -1
    for ((i, frame) in raw.frames.withIndex()) {
        val t = frame.timestamp
        if (t !in 0.0..duration || filteredTrack[i]?.visible != true) continue
        val p = raw.stabilized(raw.pixel(i) ?: continue, t) ?: continue
        val start = run.offer(i, t, p)
        if (start < 0) continue
        val from = raw.frames[start].timestamp
        val candidate = Rally(0, start, i, from, t, t - from)
        if (last == start) extra[extra.lastIndex] = candidate
        else {
            if (extra.isNotEmpty() && from - extra.last().endTimestamp <= RALLY_GAP_SECONDS) continue
            extra.add(candidate)
            last = start
        }
    }
    return withAdditionalRallies(extra, duration)
}

internal fun Phase1Output.withAdditionalRallies(extra: List<Rally>, duration: Double): Phase1Output {
    if (extra.isEmpty()) return this
    val original = clipWindows.map { it.rally }
    val additions = extra.filter { r ->
        original.none { it.startTimestamp - r.endTimestamp <= RALLY_GAP_SECONDS &&
            r.startTimestamp - it.endTimestamp <= RALLY_GAP_SECONDS }
    }
    if (additions.isEmpty()) return this
    fun numbered(existing: List<Rally>, added: List<Rally>) = (existing + added)
        .sortedBy { it.startTimestamp }.mapIndexed { i, r -> r.copy(id = i + 1) }
    val newStored = additions.filter { r -> storedRallies.none {
        it.startTimestamp <= r.endTimestamp && it.endTimestamp >= r.startTimestamp
    } }
    return copy(clipWindows = padRallyWindows(numbered(original, additions), duration),
        storedRallies = numbered(storedRallies, newStored))
}
