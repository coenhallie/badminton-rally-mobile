package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.Point
import kotlin.math.hypot

/** Minimum counted rallies before computing first-third vs last-third trends. */
const val MIN_TREND_RALLIES: Int = 6

/** Depth from the net line separating front court from mid court, in metres. */
const val FRONT_ZONE_MAX_M: Double = 2.2

/** Depth from the net line separating mid court from rear court, in metres. */
const val MID_ZONE_MAX_M: Double = 4.5

/**
 * A neutral band avoids assigning centre-line jitter to either side. In the
 * d71b0798 mobile runs, all 43 observations within 5 cm of centre in the
 * detector reference fell within 20 cm on each phone. This is provisional.
 */
const val CENTRE_BAND_M: Double = 0.20

/** Fixed resampling step for reproducible per-rally path length, in seconds. */
const val PATH_STEP_S: Double = 0.25

/** Length of the sliding speed window on the recording clock. */
const val SPEED_WINDOW_S: Double = 0.5

@Deprecated("Use SPEED_WINDOW_S for the exact measurement interval")
const val SPEED_WINDOW_MIN_S: Double = 0.45

@Deprecated("Use SPEED_WINDOW_S for the exact measurement interval")
const val SPEED_WINDOW_MAX_S: Double = 0.65

/** Physical speed ceiling matching SidePath, rejecting tracking glitches. */
const val MAX_PLAUSIBLE_SPEED_MPS: Double = 8.0

/**
 * Player-relative positioning and movement metrics derived from a stored track
 * and bounded rally windows.
 *
 * Every coordinate is measured from the shown player's own half facing the net:
 * depth grows from the net toward the player's baseline, and lateral offset is
 * negative to the player's left and positive to the player's right.
 */
data class MovementProfile(
    /** Number of reliable rallies supporting the typical position. */
    val countedRallies: Int,
    /** Share of frames inside bounded rally windows that had a valid ankle sample (0..1). */
    val rallyCoverage: Double,
    /** Total credited seconds inside bounded rallies (including supported short gaps). */
    val totalRallySeconds: Double,
    /** Overall median position behind the player's own service line (metres), null if none. */
    val overallBehindServiceLineM: Double?,
    /** Overall median lateral offset from centre line (+ right, - left, metres), null if none. */
    val overallLateralFromCentreM: Double?,
    /** Median Euclidean distance of per-rally bases from the overall base (metres), null if < 2 rallies. */
    val baseSpreadM: Double?,
    /**
     * Last-third median base depth minus first-third median base depth (metres).
     * Positive means the base retreated deeper later in the video.
     * Null when [countedRallies] < [MIN_TREND_RALLIES].
     */
    val baseDepthDriftM: Double?,
    /** Fraction of credited rally time in front court (depth from net < 2.2 m), 0..1. */
    val frontShare: Double,
    /** Fraction of credited rally time in mid court (2.2 m <= depth <= 4.5 m), 0..1. */
    val midShare: Double,
    /** Fraction of credited rally time in rear court (depth from net > 4.5 m), 0..1. */
    val rearShare: Double,
    /** Fraction of credited rally time left of the neutral band, 0..1. */
    val leftShare: Double,
    /** Fraction of credited rally time right of the neutral band, 0..1. */
    val rightShare: Double,
    /** Median per-rally path length resampled at 0.25 s (metres), null if no counted rallies. */
    val medianRallyPathM: Double?,
    /** Median across counted rallies of each rally's peak 0.5 s windowed speed (m/s), null if none. */
    val medianPeakSpeedMps: Double?,
    /** First-third median peak speed (m/s), null if < 6 rallies or insufficient speed windows. */
    val earlyPeakSpeedMps: Double?,
    /** Last-third median peak speed (m/s), paired with [earlyPeakSpeedMps]. */
    val latePeakSpeedMps: Double?,
    /** Fractional speed drop `(early - late) / early`; positive means slower later. */
    val speedDropFraction: Double?,
) {
    /** The share of credited time within [CENTRE_BAND_M] of the centre line. */
    val centreShare: Double
        get() = if (totalRallySeconds > 0.0) (1.0 - leftShare - rightShare).coerceIn(0.0, 1.0) else 0.0

    companion object {
        val EMPTY = MovementProfile(
            countedRallies = 0,
            rallyCoverage = 0.0,
            totalRallySeconds = 0.0,
            overallBehindServiceLineM = null,
            overallLateralFromCentreM = null,
            baseSpreadM = null,
            baseDepthDriftM = null,
            frontShare = 0.0,
            midShare = 0.0,
            rearShare = 0.0,
            leftShare = 0.0,
            rightShare = 0.0,
            medianRallyPathM = null,
            medianPeakSpeedMps = null,
            earlyPeakSpeedMps = null,
            latePeakSpeedMps = null,
            speedDropFraction = null,
        )
    }
}

/**
 * Computes a [MovementProfile] from a stored [track], frame rate [fps], bounded
 * [windows], and which court end [side] the track belongs to.
 */
fun movementProfile(
    track: PlayerTrack,
    fps: Double,
    windows: List<RallyWindow>,
    side: CourtSide,
    minSeconds: Double = MIN_RALLY_SECONDS,
): MovementProfile = timedProfile(track, CourtClock(fps), windows, side, minSeconds)

internal fun timedProfile(
    track: PlayerTrack, clock: CourtClock, windows: List<RallyWindow>, side: CourtSide,
    minSeconds: Double = MIN_RALLY_SECONDS, allFrames: Int? = null,
    measuredBases: BasePositions? = null,
): MovementProfile {
    val fps = clock.fps
    if (fps <= 0.0 || !fps.isFinite() || track.samples.isEmpty()) return MovementProfile.EMPTY
    val rallyFrames = RallyFrames.timed(windows, clock)
    if (rallyFrames.isEmpty) return MovementProfile.EMPTY

    val sorted = track.samples.orderedUnique()
    val bases = measuredBases ?: timedBases(
        if (sorted === track.samples) track else track.copy(samples = sorted), clock, windows, minSeconds,
    ).reliableOnly()
    val frameCount = allFrames ?: rallyFrames.frameCount
    val rallyCoverage = if (frameCount <= 0) 0.0 else
        (sorted.count { rallyFrames.endOf(it.frame) != null }.toDouble() / frameCount).coerceAtMost(1.0)

    // Zone dwell shares, time-weighted with the same gap cap as CourtOccupancy.
    var totalSec = 0.0
    var frontSec = 0.0
    var midSec = 0.0
    var rearSec = 0.0
    var leftSec = 0.0
    var rightSec = 0.0
    dwell(sorted, clock, rallyFrames, true) { position, dt, _ ->
        val depth = depthFromNet(position, side)
        val lateral = lateralFromCentre(position, side)
        totalSec += dt
        when {
            depth < FRONT_ZONE_MAX_M -> frontSec += dt
            depth <= MID_ZONE_MAX_M -> midSec += dt
            else -> rearSec += dt
        }
        when {
            lateral < -CENTRE_BAND_M - 1e-9 -> leftSec += dt
            lateral > CENTRE_BAND_M + 1e-9 -> rightSec += dt
        }
    }

    val frontShare = if (totalSec > 0.0) frontSec / totalSec else 0.0
    val midShare = if (totalSec > 0.0) midSec / totalSec else 0.0
    val rearShare = if (totalSec > 0.0) rearSec / totalSec else 0.0
    val leftShare = if (totalSec > 0.0) leftSec / totalSec else 0.0
    val rightShare = if (totalSec > 0.0) rightSec / totalSec else 0.0

    val overall = bases.overall
    val overallBehind = overall?.let { behindServiceLine(it, side) }
    val overallLateral = overall?.let { lateralFromCentre(it, side) }
    val baseSpread = if (overall != null && bases.rallies.size >= 2) {
        median(bases.rallies.map { r -> hypot(r.position.x - overall.x, r.position.y - overall.y) })
    } else {
        null
    }

    val nRallies = bases.rallies.size
    val baseDepthDrift = if (nRallies >= MIN_TREND_RALLIES) {
        val k = nRallies / 3
        val earlyDepths = bases.rallies.take(k).map { behindServiceLine(it.position, side) }
        val lateDepths = bases.rallies.takeLast(k).map { behindServiceLine(it.position, side) }
        median(lateDepths) - median(earlyDepths)
    } else {
        null
    }

    // Per-rally path length (0.25 s) and peak speed (0.5 s) over the exact same qualifying rallies.
    val counted = bases.rallies.mapTo(mutableSetOf()) { it.index }
    val rallyPaths = ArrayList<Double>(nRallies)
    val rallyPeaks = ArrayList<Double?>(nRallies)
    for (w in windows.sortedBy { it.startSeconds }) {
        if (!w.isBounded || w.index !in counted) continue
        val frames = clock.frames(w)
        if (frames.isEmpty()) continue
        val from = lowerBound(sorted, frames.first)
        val to = upperBound(sorted, frames.last)
        if (to <= from) continue
        val unique = sorted.subList(from, to)
        val motion = rallyMotion(unique, clock)
        rallyPaths += motion.path
        rallyPeaks += motion.peak
    }

    val medianPath = if (rallyPaths.isEmpty()) null else median(rallyPaths)
    val validPeaks = rallyPeaks.filterNotNull()
    val medianPeak = if (validPeaks.isEmpty()) null else median(validPeaks)

    var earlyPeak: Double? = null
    var latePeak: Double? = null
    var speedDrop: Double? = null
    if (rallyPeaks.size >= MIN_TREND_RALLIES) {
        val k = rallyPeaks.size / 3
        val earlyList = rallyPeaks.take(k).filterNotNull()
        val lateList = rallyPeaks.takeLast(k).filterNotNull()
        if (earlyList.size >= 2 && lateList.size >= 2) {
            val e = median(earlyList)
            val l = median(lateList)
            earlyPeak = e
            latePeak = l
            if (e > 0.0) speedDrop = (e - l) / e
        }
    }

    return MovementProfile(
        countedRallies = nRallies,
        rallyCoverage = rallyCoverage,
        totalRallySeconds = totalSec,
        overallBehindServiceLineM = overallBehind,
        overallLateralFromCentreM = overallLateral,
        baseSpreadM = baseSpread,
        baseDepthDriftM = baseDepthDrift,
        frontShare = frontShare,
        midShare = midShare,
        rearShare = rearShare,
        leftShare = leftShare,
        rightShare = rightShare,
        medianRallyPathM = medianPath,
        medianPeakSpeedMps = medianPeak,
        earlyPeakSpeedMps = earlyPeak,
        latePeakSpeedMps = latePeak,
        speedDropFraction = speedDrop,
    )
}

private fun depthFromNet(p: Point, side: CourtSide): Double = when (side) {
    CourtSide.NEAR -> p.y - Court.LENGTH / 2.0
    CourtSide.FAR -> Court.LENGTH / 2.0 - p.y
}

/** Signed depth from the player's own short service line, positive toward that baseline. */
fun behindServiceLine(p: Point, side: CourtSide): Double =
    depthFromNet(p, side) - Court.SERVICE_LINE

private fun lateralFromCentre(p: Point, side: CourtSide): Double = when (side) {
    CourtSide.NEAR -> p.x - Court.WIDTH_DOUBLES / 2.0
    CourtSide.FAR -> Court.WIDTH_DOUBLES / 2.0 - p.x
}

private fun CourtClock.connected(a: PlayerSample, b: PlayerSample): Boolean =
    continuous(a.frame, b.frame) &&
        a.courtPosition.distance(b.courtPosition) <= .45 + MAX_PLAUSIBLE_SPEED_MPS * delta(a.frame, b.frame)

private data class RallyMotion(val path: Double, val peak: Double?)

private fun CourtClock.between(a: PlayerSample, b: PlayerSample, seconds: Double): Point {
    val start = time(a.frame)
    val end = time(b.frame)
    if (seconds <= start + 1e-7) return a.courtPosition
    if (seconds >= end - 1e-7) return b.courtPosition
    val t = (seconds - start) / (end - start)
    val p = a.courtPosition
    val q = b.courtPosition
    return Point(p.x + (q.x - p.x) * t, p.y + (q.y - p.y) * t)
}

/** One scan per rally. Both measures restart after the same tracking gaps. */
private fun rallyMotion(samples: List<PlayerSample>, clock: CourtClock): RallyMotion {
    var prev = samples.first()
    var anchor = prev.courtPosition
    var nextTime = clock.time(prev.frame) + PATH_STEP_S
    var fullStep = false
    var total = 0.0
    var best: Double? = null
    var runStart = 0
    var left = 0

    fun consider(from: Point, to: Point) {
        val speed = from.distance(to) / SPEED_WINDOW_S
        if (speed <= MAX_PLAUSIBLE_SPEED_MPS + 1e-7 && speed > (best ?: -1.0)) {
            best = speed.coerceAtMost(MAX_PLAUSIBLE_SPEED_MPS)
        }
    }

    for (i in 1 until samples.size) {
        val cur = samples[i]
        val now = clock.time(cur.frame)
        if (!clock.connected(prev, cur)) {
            if (fullStep) total += anchor.distance(prev.courtPosition)
            anchor = cur.courtPosition
            nextTime = now + PATH_STEP_S
            fullStep = false
            runStart = i
            left = i
            prev = cur
            continue
        }
        if (now + 1e-7 >= nextTime) {
            // A connected pair spans at most 240 ms. Stepping by exactly
            // 250 ms avoids accumulating a frame of drift at each sample.
            val point = clock.between(prev, cur, nextTime)
            total += anchor.distance(point)
            anchor = point
            nextTime += PATH_STEP_S
            fullStep = true
        }

        // Between changes of segment the displacement vector varies linearly,
        // so its length peaks at an endpoint. Check both windows starting on
        // a measured sample and windows ending on one, even on a VFR source.
        val start = now - SPEED_WINDOW_S
        while (left < i && clock.time(samples[left].frame) <= start + 1e-7) {
            val sample = samples[left++]
            consider(sample.courtPosition, clock.between(prev, cur, clock.time(sample.frame) + SPEED_WINDOW_S))
        }
        if (left > runStart && start - clock.time(samples[left - 1].frame) > 1e-7) {
            consider(clock.between(samples[left - 1], samples[left], start), cur.courtPosition)
        }
        prev = cur
    }
    // Retain the measured finish without counting isolated fragments as runs.
    if (fullStep) total += anchor.distance(prev.courtPosition)
    return RallyMotion(total, best)
}

private fun lowerBound(sorted: List<PlayerSample>, targetFrame: Int): Int {
    var lo = 0
    var hi = sorted.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (sorted[mid].frame < targetFrame) lo = mid + 1 else hi = mid
    }
    return lo
}

private fun upperBound(sorted: List<PlayerSample>, targetFrame: Int): Int {
    var lo = 0
    var hi = sorted.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (sorted[mid].frame <= targetFrame) lo = mid + 1 else hi = mid
    }
    return lo
}

private fun median(values: List<Double>): Double {
    val s = values.sorted()
    val n = s.size
    return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2.0
}
