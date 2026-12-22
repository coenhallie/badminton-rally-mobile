package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.raw.RawInference
import kotlin.math.abs
import kotlin.math.hypot

/**
 * A tracker can switch to the neighbouring court while both shuttles are
 * visible. Retry only the approach to the first confirmed hit. Require a
 * measured turn at launch and a separate detector inside the interruption.
 * No new contacts, video pixels or evidence for scoring come from this path.
 */
internal fun ReplayCamera.recoverIncoming(
    raw: RawInference, players: List<PlayerSelection>, start: Double, target: TimedPoint,
): Flight? {
    val frames = raw.frames
    val end = frames.binarySearch { it.timestamp.compareTo(target.time) }
    if (end < 16 || target.time - start < .5) return null
    val first = (end-1 downTo 0).firstOrNull { i ->
        val t = frames[i].timestamp
        if (t < start || target.time-t > 1.5) return null
        // The turn detector samples on both sides. Do not rediscover the
        // known receiving swing one frame earlier as a second launch.
        if (target.time-t < MAX_GAP) return@firstOrNull false
        val p = raw.pixel(i)?.let { raw.stabilized(it,t) } ?: return null
        raw.shuttleTurn(i,p,scale) == true
    } ?: return null
    if (target.time - frames[first].timestamp < .5) return null

    val samples = (first..end).mapTo(mutableListOf()) { i ->
        val f = frames[i]
        if (i > first && f.timestamp - frames[i-1].timestamp !in .004.. .060) return null
        val back = raw.camera?.at(f.timestamp)?.let(::invert3x3)
        if (raw.camera != null && back == null) return null
        raw.observation(f,back,players)?.takeIf { it.weight == 1.0 } ?: return null
    }
    if (!withinReach(samples.last(),target.point)) return null
    val a = samples.first().pixel.x
    val b = samples.last().pixel.x
    val corridor = (minOf(a,b)-400*scale)..(maxOf(a,b)+400*scale)
    val outside = samples.indices.filter { samples[it].pixel.x !in corridor }
    if (outside.size < 2 || outside.size > .30 * samples.size) return null
    // Treat one isolated return to the right court as a check too. It must
    // agree with the final fit, even though it has no weight in the solver.
    var interruption: IntRange? = null
    var i = 0
    while (i < outside.size) {
        val left = outside[i]
        while (i < outside.lastIndex && outside[i+1]-outside[i] <= 2) i++
        val right = outside[i++]
        if (left == right) continue
        if (interruption != null || right-left < 2 || left < 3 || right > samples.lastIndex-3) return null
        interruption = left..right
    }
    val gap = interruption ?: return null
    val before = samples[gap.first-1].time
    val after = samples[gap.last+1].time
    if (after-before > .21) return null
    val (check, box) = raw.shuttleCheck(first+gap.first..first+gap.last) ?: return null
    val t = frames[check].timestamp
    if (maxOf(t-before,after-t) > .14) return null
    val omit = outside.toMutableSet().apply { addAll(gap) }
    if (samples.size-omit.size < maxOf(16.0,.70*samples.size)) return null
    for (j in omit) samples[j] = samples[j].copy(weight = .0)
    samples.last().contact = target.point
    val fit = fit(samples) ?: return null
    val from = fit.path.first().point
    if (from.z * target.point.z >= 0 || abs(from.z) < .4 || from.y !in .3..3.4 ||
        !withinReach(samples.first(),from) || fit.pixelError > 4*scale ||
        fit.path.last().point.distance(target.point) > .20) return null
    val path = fit.playbackPath(mapOf(target.time to target.point))
    fun error(j: Int, observed: Point): Double {
        val p = project(path[j].point) ?: return Double.POSITIVE_INFINITY
        return hypot(p.x-observed.x,p.y-observed.y)
    }
    if (error(check-first,box) > 15*scale) return null
    for (j in path.indices) {
        if (samples[j].pixel.x in corridor && error(j,samples[j].pixel) > 15*scale) return null
    }
    return fit.copy(path = path, recovered = true)
}
