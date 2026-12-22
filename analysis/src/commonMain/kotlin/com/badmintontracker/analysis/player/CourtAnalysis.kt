package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.rally.CLIP_POST_ROLL_S
import com.badmintontracker.analysis.rally.CLIP_PRE_ROLL_S
import com.badmintontracker.analysis.replay.CourtReplay
import com.badmintontracker.analysis.replay.DetectorBounds
import com.badmintontracker.analysis.replay.RallyAction
import kotlin.math.roundToLong

internal data class Interval(
    val window: RallyWindow, val fallback: Boolean, val previousStart: Double? = null,
)

private fun DetectorBounds.intersects(start: Double, end: Double) = this.start < end && start < this.end

/** Several review windows alone can be fragments of the same rally. Require
 * separated play with a complete measured flight in every part. */
private fun DetectorBounds.supportsSplit(
    parts: List<RallyAction>, bounds: List<DetectorBounds>, replay: CourtReplay,
): Boolean {
    if (parts.size < 2) return false
    var overlap = 0.0
    for ((i, part) in parts.withIndex()) {
        if (part.start < clipStart || part.end > clipEnd) return false
        if (bounds.count { it.intersects(part.start, part.end) } != 1) return false
        if (i > 0 && part.start - parts[i-1].end <= CLIP_PRE_ROLL_S + CLIP_POST_ROLL_S) return false
        overlap += minOf(end, part.end) - maxOf(start, part.start)
    }
    if (overlap < (end - start) * .5) return false

    // Display-only recoveries are not independent evidence. A measured
    // flight in a proposed pause rules out the split.
    val supported = BooleanArray(parts.size)
    for (fit in replay.evidenceFlights) {
        val from = fit.path.first().time
        val to = fit.path.last().time
        if (to <= clipStart || from >= clipEnd) continue
        val owner = parts.indexOfFirst { from >= it.start && to <= it.end }
        if (owner < 0) return false
        supported[owner] = true
    }
    return supported.all { it }
}

/** Keep original clip IDs and append IDs for isolated recoveries and separated exchanges. */
internal fun resolveLocalIntervals(replay: CourtReplay): List<Interval>? {
    val timing = replay.timing ?: return null
    // Resolve the complete recording first. Suppressing a setup pass before
    // splitting a long clip can turn the whole clip back into padded play.
    val actions = replay.recordedRallies.filter { r ->
        val a = r.action
        a != null && a.start >= r.start && a.end <= r.end && a.end - a.start >= 1.0 &&
            r.start >= 0 && r.end <= (replay.times?.lastOrNull() ?: 0.0) + .001
    }
    val resolved = mutableListOf<Interval>()
    timing.bounds.forEachIndexed { i, b ->
        if (b.start >= b.end || b.clipEnd <= b.clipStart) return@forEachIndexed
        val r = actions.singleOrNull { b.intersects(it.start, it.action!!.end) }
        if (r != null) {
            val end = r.action!!.end
            val overlap = minOf(b.end,end) - maxOf(b.start,r.start)
            if (overlap >= (b.end-b.start)*.5 && timing.bounds.count { it.intersects(r.start,end) } == 1) {
                resolved.add(Interval(RallyWindow(i+1,r.start,end),false))
                return@forEachIndexed
            }
        }
        resolved.add(Interval(RallyWindow(i+1,b.clipStart,b.clipEnd),true))
    }
    var next = timing.bounds.size
    for (r in actions) {
        val end = r.action!!.end
        if (timing.bounds.none { it.clipStart < end && r.start < it.clipEnd } &&
            resolved.none { it.window.startSeconds < end && r.start < it.window.endSeconds }) {
            resolved.add(Interval(RallyWindow(++next,r.start,end),false))
        }
    }
    // A detector can group two exchanges into a single long clip. Only
    // separate them when even their usual pre/post-rolls would not touch.
    // Allocate the extra IDs last so existing isolated recoveries keep theirs.
    return resolved.sortedBy { it.window.startSeconds }.flatMap { interval ->
        if (!interval.fallback) return@flatMap listOf(interval)
        val b = timing.bounds[interval.window.index - 1]
        val parts = actions.mapNotNull { it.action }.filter { b.intersects(it.start, it.end) }.sortedBy { it.start }
        if (!b.supportsSplit(parts, timing.bounds, replay)) return@flatMap listOf(interval)
        parts.mapIndexed { j, part ->
            val id = if (j == 0) interval.window.index else ++next
            Interval(RallyWindow(id, part.start, part.end), false, if (j == 0) b.clipStart else null)
        }
    }
}

/** One snapshot per video, source and set of confirmed changes of ends.
 * The replay always retains the camera's original orientation. */
class CourtAnalysis(
    near: PlayerTrack?, far: PlayerTrack?, fps: Double, replay: CourtReplay?,
    storedWindows: List<RallyWindow>, cloud: Boolean, changes: String, edits: String,
) {
    constructor(
        near: PlayerTrack?, far: PlayerTrack?, fps: Double, replay: CourtReplay?,
        storedWindows: List<RallyWindow>, cloud: Boolean, changes: String,
    ) : this(near, far, fps, replay, storedWindows, cloud, changes, "")

    private val source = CourtClock(fps, replay?.firstFrame ?: 0, replay?.times,
        replay?.timing?.cameraBreaks.orEmpty().toSet(), replay?.times?.size ?: replay?.timing?.frameCount)
    private val timeline = (if (cloud) null else replay?.localIntervals)
        ?: storedWindows.filter { it.isBounded }.sortedBy { it.startSeconds }.map { Interval(it,false) }
    private val original = if (!cloud && replay?.openingHandoff == true) timeline.drop(1) else timeline
    private val corrected = original.map { interval ->
        if (cloud || replay?.timing == null || interval.fallback || near == null || far == null) interval
        else interval.copy(window = supportedOpening(interval.window, near, far, source))
    }
    val hasSourceTimes = replay?.hasSourceTimes == true
    val canSwitch = near?.samples?.isNotEmpty() == true && far?.samples?.isNotEmpty() == true
    // A camera correction must not orphan an existing end-change mark.
    private val byIndex = original.associateBy { it.window.index }
    private fun RallyWindow.key() = (startSeconds * 1000).roundToLong()
    // Ignore marks not on this timeline. Never apply an old rally number to a different point.
    private val eligible = if (canSwitch) timeline.drop(1).mapTo(mutableSetOf()) { it.window.key() } else emptySet()
    // An end change saved on the old padded clip belongs to its first exchange.
    private val selected = run {
        val saved = changes.split(',').mapNotNull { it.toLongOrNull() }.toSet()
        val migrated = original.mapNotNull {
            val previous = it.previousStart ?: return@mapNotNull null
            it.window.key().takeIf { (previous * 1000).roundToLong() in saved }
        }
        (saved + migrated).intersect(eligible)
    }
    fun switchedBefore(index: Int) = byIndex[index]?.window?.key() in selected
    private val marked = original.map { it.window }.filter { switchedBefore(it.index) }.distinctBy { it.key() }
    private val switches = marked.map { source.frames(it).first }.sorted()

    /** For camera-oriented playback, resolve profiles at the time of the frame or hit. */
    fun reversedAt(seconds: Double) = marked.count { seconds >= it.startSeconds } % 2 == 1

    val lastPlayTime = source.times?.lastOrNull()?.takeIf { it.isFinite() }
        ?: source.frameCount?.takeIf { it > 0 && fps.isFinite() && fps > 0.0 }?.let { (it - 1) / fps }
        ?: listOfNotNull(near?.samples?.lastOrNull(), far?.samples?.lastOrNull())
            .maxOfOrNull { source.time(it.frame) }?.takeIf { it.isFinite() } ?: 0.0
    private val play = PlayTimes(corrected, source, marked.map { it.startSeconds }, lastPlayTime, edits)
    private val effective = play.intervals.associateBy { it.window.index }
    val windows = play.intervals.map { it.window }
    val fallbackCount = play.intervals.count { it.fallback }
    val editedCount = play.count
    fun uncertain(index: Int) = effective[index]?.fallback == true
    fun edited(index: Int) = play.edited(index)
    fun added(index: Int) = play.added(index)

    // After excluding a handoff, an existing switch can land on the first
    // visible rally. Keep its undo action without offering a new switch there.
    val switchWindows = if (canSwitch) windows.filterNot { added(it.index) }.filterIndexed { i, window ->
        i > 0 || switchedBefore(window.index)
    } else emptyList()

    fun toggled(index: Int): String {
        val key = byIndex[index]?.window?.key()
        val updated = when {
            key == null || key !in eligible -> selected
            key in selected -> selected - key
            index == original.firstOrNull()?.window?.index -> selected
            else -> selected + key
        }
        return updated.sorted().joinToString(",")
    }

    // The invalid camera view also has no defensible location on a whole-match map.
    private val cutaways = buildSet {
        for (i in corrected.indices) {
            val start = original[i].window
            val adjusted = corrected[i].window
            if (start.startSeconds < adjusted.startSeconds) {
                addAll(source.frames(start).first until source.frames(adjusted).first)
            }
        }
    }
    private val clock = CourtClock(fps, source.first, source.times,
        source.breaks + switches + cutaways, source.frameCount)
    private val scope = RallyFrames.timed(windows,clock)
    private fun swapped(frame: Int): Boolean {
        val i = switches.binarySearch(frame)
        return (if (i < 0) -i-1 else i+1) % 2 == 1
    }

    private fun follow(primary: PlayerTrack, other: PlayerTrack?): PlayerTrack {
        val samples = buildList {
            primary.samples.filterTo(this) { it.frame !in cutaways && !swapped(it.frame) && it.courtPosition.inGrid() }
            if (switches.isNotEmpty()) for (s in other?.samples.orEmpty()) {
                val p = s.courtPosition
                if (s.frame !in cutaways && swapped(s.frame) && p.inGrid()) {
                    add(PlayerSample(s.frame, Point(Court.WIDTH_DOUBLES-p.x,Court.LENGTH-p.y)))
                }
            }
        }.orderedUnique()
        return primary.copy(samples = samples)
    }

    private fun assess(side: CourtSide, primary: PlayerTrack?, other: PlayerTrack?, replay: CourtReplay?): CourtPlayer? {
        if (primary == null || primary.samples.isEmpty()) return null
        val followed = follow(primary,other)
        // Preserve the saved track for inspection. A failed camera mapping
        // has no defensible court coordinates, even if a sample was saved.
        // An end change only interrupts interpolation and retains the frame.
        val track = if (source.breaks.isEmpty()) followed else
            followed.copy(samples = followed.samples.filterNot { it.frame in source.breaks })
        val bases = timedBases(track, clock, windows) { window ->
            val w = effective.getValue(window.index)
            val crossed = switches.isNotEmpty() && clock.frames(w.window).let { range ->
                switches.any { it > range.first && it <= range.last }
            }
            !w.fallback && !crossed
        }
        val reliable = bases.reliableOnly()
        val usable = reliable.rallies.mapTo(mutableSetOf()) { it.index }
        val trusted = windows.filter { it.index in usable }
        // Missing or unusable rallies must still count against the advice threshold.
        val profile = timedProfile(track, clock, trusted, side, allFrames = scope.frameCount,
            measuredBases = reliable)
        val tactics = tacticalPositions(track,side,clock,replay,trusted,profile,::swapped)
        return CourtPlayer(followed,bases,profile,tactics.first,tactics.second,track)
    }

    // Reject a physical far-side projection before following any end changes.
    private val measuredFar = if (far == null || replay == null || replay.unsupportedFar.isEmpty()) far
        else far.copy(samples = far.samples.filterNot { it.frame in replay.unsupportedFar })
    private val nearPlayer = assess(CourtSide.NEAR, near, measuredFar, replay)
    private val farPlayer = assess(CourtSide.FAR, measuredFar, near, replay)
    fun player(side: CourtSide) = if (side == CourtSide.NEAR) nearPlayer else farPlayer

    fun cameraGapFrames(ralliesOnly: Boolean): Int =
        (source.breaks + cutaways).count { !ralliesOnly || scope.endOf(it) != null }

    /** Reuse the heatmap's actual measured stream and durations, excluding interpolated samples. */
    private fun previewDelta(next: RallyFrames, encoded: String): PlayPreview {
        fun delta(player: CourtPlayer?): Double? {
            if (player == null) return null
            var change = 0.0
            for (sample in player.measured.samples) {
                val frame = sample.frame
                val before = scope.endOf(frame) != null
                val after = next.endOf(frame) != null
                if (before != after) change += if (after) clock.duration(frame) else -clock.duration(frame)
            }
            return change
        }
        return PlayPreview(encoded, delta(nearPlayer), delta(farPlayer))
    }

    fun previewPlay(index: Int, start: Double, end: Double) = play.preview(index,start,end,::previewDelta)
    fun resetPlay(index: Int) = play.preview(index,null,null,::previewDelta)

    // Both sides need the same colour scale. Reuse their grids on a switch
    // and compute only the modes requested for this immutable match snapshot.
    private fun heatPair(within: RallyFrames?, estimates: Boolean) = lazy {
        val near = positionMap(nearPlayer?.measured, clock, within, CourtSide.NEAR, estimates)
        val far = positionMap(farPlayer?.measured, clock, within, CourtSide.FAR, estimates)
        val peak = maxOf(near.peak, far.peak)
        near.copy(peak = peak) to far.copy(peak = peak)
    }
    private val rallyMaps by heatPair(scope, false)
    private val rallyEstimates by heatPair(scope, true)
    private val matchMaps by heatPair(null, false)
    private val matchEstimates by heatPair(null, true)

    /** Render on a worker. Both sides share the same maximum within a scope. */
    fun heat(side: CourtSide, ralliesOnly: Boolean, estimates: Boolean): PositionMap {
        val pair = when {
            ralliesOnly -> if (estimates) rallyEstimates else rallyMaps
            estimates -> matchEstimates
            else -> matchMaps
        }
        return if (side == CourtSide.NEAR) pair.first else pair.second
    }
}

class CourtPlayer internal constructor(
    val track: PlayerTrack, val bases: BasePositions, val profile: MovementProfile,
    val receiving: List<ReceivingPosition>, val recoveries: List<Recovery>,
    internal val measured: PlayerTrack,
)
