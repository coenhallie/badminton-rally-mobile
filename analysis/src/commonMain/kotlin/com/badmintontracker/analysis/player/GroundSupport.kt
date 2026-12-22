package com.badmintontracker.analysis.player

import kotlin.math.abs

/**
 * How far back and forth together the far ankles read when they are off the
 * floor, metres. The smallest such dip in the recordings, from a phone 2.3 m
 * up, is 1.64 m between shoes; it was 1.71 m between ankles read as on the
 * floor.
 */
private const val RAISED_DIP_M = 1.6

/**
 * A raised pair of ankles can project well past the far baseline and back in
 * a few frames. Flag only a rapid depth reversal with continuous observations
 * on both sides and a plausible path between its edges. This is a floor
 * projection check, not a jump or stroke classification.
 */
internal fun unsupportedFarFrames(track: PlayerTrack?, clock: CourtClock): Set<Int> {
    val samples = track?.samples ?: return emptySet()
    if (clock.times == null) return emptySet()
    val lost = mutableSetOf<Int>()
    for (i in 1 until samples.lastIndex) {
        val low = samples[i]
        val y = low.courtPosition.y
        if (y >= 0 || y >= samples[i-1].courtPosition.y || y > samples[i+1].courtPosition.y) continue
        var left = i
        var right = i
        while (left > 0 && clock.delta(samples[left-1].frame, low.frame) <= .120001) left--
        while (right < samples.lastIndex && clock.delta(low.frame, samples[right+1].frame) <= .120001) right++
        val a = samples[left]
        val b = samples[right]
        val dt = clock.delta(a.frame, b.frame)
        if (dt !in .159999.. .240001 || minOf(i-left, right-i) < 2 ||
            b.frame - a.frame != right - left || !clock.continuous(a.frame, b.frame) ||
            a.frame in lost || a.courtPosition.distance(b.courtPosition) > 6 * dt) continue

        val before = a.courtPosition.y - y
        val after = b.courtPosition.y - y
        if (minOf(before, after) < .45 || before + after < RAISED_DIP_M) continue
        var rapid = false
        var consistent = true
        for (j in left+1..right) {
            val s = samples[j]
            val last = samples[j-1]
            val step = clock.delta(last.frame, s.frame)
            val dy = s.courtPosition.y - last.courtPosition.y
            if (abs(dy) > 11 * step) rapid = true
            val part = clock.delta(a.frame, s.frame) / dt
            val x = a.courtPosition.x + (b.courtPosition.x - a.courtPosition.x) * part
            if (abs(s.courtPosition.x - x) > .32 || s.courtPosition.y < y ||
                (if (j <= i) dy else -dy) > .16) consistent = false
        }
        if (rapid && consistent) for (j in left+1 until right) lost.add(samples[j].frame)
    }
    return lost
}

/**
 * A cutaway can leave full-body detections on the wrong camera geometry at the
 * beginning of a review. Require a sustained physically implausible traversal,
 * both players disappearing together and a large displacement at re-entry.
 * The recording and the review stay intact.
 */
internal fun supportedOpening(
    window: RallyWindow, near: PlayerTrack, far: PlayerTrack, clock: CourtClock,
): RallyWindow {
    val end = minOf(window.startSeconds + 2.0, window.endSeconds - 1.0)
    if (end <= window.startSeconds || clock.times == null) return window
    val range = clock.frames(window.copy(endSeconds = end))
    fun List<PlayerSample>.from(frame: Int): Int {
        val i = binarySearch { it.frame.compareTo(frame) }
        return if (i < 0) -i-1 else i
    }
    val front = near.samples
    val back = far.samples
    var i = back.from(range.first)
    while (i < back.lastIndex && back[i+1].frame <= range.last) {
        val last = back[i]
        val next = back[++i]
        if (clock.delta(last.frame, next.frame) !in .14.. .6 ||
            next.courtPosition.distance(last.courtPosition) < 3.0) continue
        val n = front.from(last.frame + 1)
        val prior = front.getOrNull(n-1) ?: continue
        val current = front.getOrNull(n) ?: continue
        if (prior.frame < range.first || clock.delta(prior.frame, last.frame) !in 0.0.. .35 ||
            abs(clock.delta(next.frame, current.frame)) > .06 ||
            clock.delta(last.frame, current.frame) < .12 ||
            current.courtPosition.distance(prior.courtPosition) < 2.5) continue
        var j = i-1
        while (j > 0 && back[j-1].frame >= range.first && clock.delta(back[j-1].frame, last.frame) <= .24) j--
        val start = back[j]
        val duration = clock.delta(start.frame, last.frame)
        if (duration < .12 || last.frame - start.frame != i-1-j || i-1-j < 3 ||
            !clock.continuous(start.frame, last.frame)) continue
        val distance = start.courtPosition.distance(last.courtPosition)
        if (distance < maxOf(3.0, duration * 14)) continue
        // One isolated jump between identities cannot establish a camera pan.
        if ((j+1 until i).any { back[it-1].courtPosition.distance(back[it].courtPosition) > .45 * distance }) continue
        return window.copy(startSeconds = clock.time(next.frame))
    }
    return window
}
