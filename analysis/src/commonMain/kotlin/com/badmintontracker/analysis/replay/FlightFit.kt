package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Point
import kotlin.math.*

internal data class ObservedWrist(val pixel: Point, val foot: ReplayPoint)

internal data class Observation(
    val time: Double,
    val pixel: Point,
    /** Zero for a hidden launch or a held-out check. No contribution to the fit. */
    val weight: Double,
    val players: List<ReplayPoint>,
    val wrists: List<ObservedWrist>,
    /** Shared constraint when the incoming and outgoing fits agree. */
    var contact: ReplayPoint? = null,
)

private const val DRAG = .19
private const val GRAVITY = 9.81
private const val N = 7
private const val MIN_SIDE_DEPTH = .4

/** Midpoint integration with quadratic air resistance. Source PTS can be irregular. */
private fun integrate(p: DoubleArray, samples: List<Observation>): List<ReplayPoint> {
    var x = p[0]; var y = p[1]; var z = p[2]
    var u = p[3]; var v = p[4]; var w = p[5]
    var time = samples.first().time
    return samples.map {
        val dt = it.time-time
        val steps = ceil(dt*120).toInt().coerceAtLeast(1)
        val h = dt/steps
        repeat(steps) {
            val k = 1-.5*h*p[6]*sqrt(u*u+v*v+w*w)
            val a = u*k; val b = v*k-.5*h*GRAVITY; val c = w*k
            val drag = -h*p[6]*sqrt(a*a+b*b+c*c)
            x += h*a; y += h*b; z += h*c
            u += a*drag; v += b*drag-GRAVITY*h; w += c*drag
        }
        time = it.time
        ReplayPoint(x,y,z)
    }
}

internal fun netHeight(x: Double) = 1.524 + .026 * (x / 3.05).pow(2)

private fun clearance(path: List<ReplayPoint>): Double? {
    for (i in 1 until path.size) {
        val a = path[i-1]
        val b = path[i]
        if (a.z*b.z <= 0 && a.z != b.z) {
            val t = a.z/(a.z-b.z)
            val x = a.x + (b.x-a.x)*t
            if (abs(x)>3.05) return null
            return a.y+(b.y-a.y)*t - netHeight(x)
        }
    }
    return null
}

/** Levenberg–Marquardt on seven variables: launch xyz, velocity xyz, drag.
 * Pivot the damped normal equations, rejecting singular or divergent trials. */
private fun refine(seed: DoubleArray, residuals: (DoubleArray) -> DoubleArray): Pair<DoubleArray, Double> {
    var p = seed
    var r = residuals(p)
    var loss = r.sumOf { it*it }
    var lambda = .01
    repeat(22) {
        if (!loss.isFinite()) return p to loss
        val jac = Array(N) { j ->
            val h = max(1.0,abs(p[j]))*1e-5
            val q = residuals(p.copyOf().also { it[j] += h })
            DoubleArray(r.size) { (q[it]-r[it])/h }
        }
        val a = Array(N) { i ->
            DoubleArray(N+1) { j ->
                val column = if (j==N) r else jac[j]
                var dot = 0.0
                for (k in r.indices) dot += jac[i][k]*column[k]
                when(j) {
                    i -> dot + lambda*(1+dot)
                    N -> -dot
                    else -> dot
                }
            }
        }
        for (j in 0 until N) {
            val pivot = (j until N).maxBy { abs(a[it][j]) }
            val temp = a[j]; a[j] = a[pivot]; a[pivot] = temp
            val d = a[j][j]
            if (abs(d)<1e-12 || !d.isFinite()) return p to loss
            for (k in j..N) a[j][k] /= d
            for (i in 0 until N) if (i != j) {
                val coefficient = a[i][j]
                for (k in j..N) a[i][k] -= coefficient*a[j][k]
            }
        }
        val trial = DoubleArray(N) { p[it]+a[it][N] }
        trial[6] = trial[6].coerceIn(.12,.32)
        val next = residuals(trial)
        val cost = next.sumOf { it*it }
        if (cost < loss) {
            val change = loss-cost
            p = trial; r = next; loss = cost
            if (change < .001) return p to loss
            lambda *= .35
        } else lambda *= 6
    }
    return p to loss
}

/** A contact away from the net can be constrained even when the hitter is
 * hidden. Never use the opponent as the sole reach constraint. Keep both
 * direction seeds when the hitter is visible. */
private fun Observation.withoutOpponentFallback(): Observation {
    val hit = contact ?: return this
    if (abs(hit.z) < MIN_SIDE_DEPTH) return this
    if (players.none { it.z * hit.z > 0 }) return copy(players = emptyList(), wrists = emptyList())
    if (wrists.isNotEmpty() && wrists.none { it.foot.z * hit.z > 0 }) return copy(wrists = emptyList())
    return this
}

internal fun ReplayCamera.fit(samples: List<Observation>): Flight? {
    if (samples.size < 8) return null
    val first = samples.first().withoutOpponentFallback()
    val last = samples.last().withoutOpponentFallback()
    val dt = last.time-first.time
    if (dt !in .22..3.2 || hypot(last.pixel.x-first.pixel.x,last.pixel.y-first.pixel.y) < 24*scale) return null
    // Count the same endpoint evidence that the solver can actually use.
    val supported = samples.indices.count { i ->
        val sample = when (i) {
            0 -> first
            samples.lastIndex -> last
            else -> samples[i]
        }
        sample.weight > 0 && sample.players.isNotEmpty()
    }
    if (supported < samples.size/3) return null
    fun seed(side: Int): DoubleArray? {
        fun endpoint(o: Observation, sign: Int): ReplayPoint? {
            // A receiver hidden at contact can still have a depth supported
            // by the surrounding frames. Only seed the matching court side.
            val depth = o.players.firstOrNull { it.z * sign > 0 }?.z
                ?: o.contact?.z?.takeIf { it * sign >= MIN_SIDE_DEPTH }
                ?: sign * 3.5
            return atDepth(o.pixel,depth)
        }
        val a = endpoint(first,side) ?: return null
        val b = endpoint(last,-side) ?: return null
        val d = DRAG*hypot(a.x-b.x,a.z-b.z)
        if (d !in .01..4.0) return null
        val speed = expm1(d)/(dt*d)
        return doubleArrayOf(a.x,a.y,a.z,(b.x-a.x)*speed,(b.y-a.y)*speed+8*dt,(b.z-a.z)*speed,DRAG)
    }
    fun residuals(p: DoubleArray): DoubleArray {
        val path = integrate(p,samples)
        val result = DoubleArray(2*samples.size+20)
        var i = 0
        for ((j,obs) in samples.withIndex()) {
            val q = project(path[j]) ?: return DoubleArray(result.size) { Double.NaN }
            val x = (q.x-obs.pixel.x)/scale
            val y = (q.y-obs.pixel.y)/scale
            // Cauchy loss bounds the influence of an isolated wrong detection.
            val r = (x*x+y*y)/100
            val w = obs.weight * if (r>1e-9) sqrt(ln1p(r)/r) else 1.0
            result[i++] = x*w; result[i++] = y*w
        }
        fun contact(q: ReplayPoint, obs: Observation) {
            result[i++] = 18*max(0.0,abs(q.x)-3.5)
            result[i++] = 15*max(0.0,abs(q.z)-7.2)
            result[i++] = 35*max(0.0,-q.y)
            result[i++] = 12*max(0.0,q.y-3.5)
            val reach = obs.players.minOfOrNull { hypot(q.x-it.x,q.z-it.z) }
            result[i++] = 12*max(0.0,(reach ?: 0.0)-.9)
            // A wrist is a soft reach bound, never the shuttle's actual position.
            val wrist = obs.wrists.mapNotNull { atDepth(it.pixel,q.z) }.minOfOrNull { it.distance(q) }
            result[i++] = 8*max(0.0,(wrist ?: 0.0)-.85)
            obs.contact?.let {
                result[i++] = 75*(q.x-it.x); result[i++] = 75*(q.y-it.y); result[i++] = 75*(q.z-it.z)
            }
        }
        contact(path.first(),first)
        contact(path.last(),last)
        result[i++] = 85*(p[6]-DRAG)
        result[i] = 45*min(0.0,clearance(path) ?: 0.0)
        return result
    }
    val fits = listOf(1,-1).mapNotNull { seed(it)?.let { s -> refine(s,::residuals) } }
        .filter { it.second.isFinite() }.sortedBy { it.second }
    val (best,loss) = fits.firstOrNull() ?: return null
    if (fits.size>1 && fits[1].second < loss*1.2 && abs(best[2]-fits[1].first[2])>1) return null
    if (hypot(hypot(best[3],best[4]),best[5]) > 135) return null
    val path = integrate(best,samples)
    if (path.any { it.y !in 0.0..12.0 || abs(it.x)>4.5 || abs(it.z)>8.5 }) return null
    val gap = clearance(path) ?: return null
    if (gap < 0) return null
    val errors = path.mapIndexedNotNull { j,q ->
        if (samples[j].weight == 0.0) return@mapIndexedNotNull null
        val projected = project(q) ?: return null
        hypot(projected.x-samples[j].pixel.x,projected.y-samples[j].pixel.y)
    }.sorted()
    val median = errors[errors.size/2]
    if (median > 9*scale || errors[errors.size*3/4] > 18*scale) return null
    return Flight(path.mapIndexed { j,q -> TimedPoint(samples[j].time,q) },median,gap)
}
