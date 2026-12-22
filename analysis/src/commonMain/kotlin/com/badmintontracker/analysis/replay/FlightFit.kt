package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Court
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
private const val MIN_OBSERVATIONS = 8
internal const val MIN_FLIGHT = .22
internal const val MAX_FLIGHT = 3.2
private const val MIN_SIDE_DEPTH = .4
/** The shuttle lies on its feathers and cork, so its middle stays this far above the floor. */
internal const val RESTING = .03
/** The error of the marks and of a single frame, along the court. */
private const val AT_NET = .3
/** The same in height, where the marks place the tape. */
private const val AT_TAPE = .15
/** How fast a shuttle still moves once the net has stopped it, in m/s. */
private const val NET_DROP_SPEED = 2

/** Runge-Kutta integration with quadratic air resistance. Source PTS can be irregular. */
private fun integrate(p: DoubleArray, times: DoubleArray): List<ReplayPoint> {
    var x = p[0]; var y = p[1]; var z = p[2]
    var u = p[3]; var v = p[4]; var w = p[5]
    val drag = p[6]
    var time = times.first()
    return times.map {
        val dt = it-time
        // A smash loses half its speed in 60 ms. Later the flight is smooth.
        val steps = ceil(dt*(12+.5*sqrt(u*u+v*v+w*w))).toInt().coerceAtLeast(1)
        val h = dt/steps
        repeat(steps) {
            val k1 = -drag*sqrt(u*u+v*v+w*w)
            val au = k1*u; val av = k1*v-GRAVITY; val aw = k1*w
            val u2 = u+h/2*au; val v2 = v+h/2*av; val w2 = w+h/2*aw
            val k2 = -drag*sqrt(u2*u2+v2*v2+w2*w2)
            val bu = k2*u2; val bv = k2*v2-GRAVITY; val bw = k2*w2
            val u3 = u+h/2*bu; val v3 = v+h/2*bv; val w3 = w+h/2*bw
            val k3 = -drag*sqrt(u3*u3+v3*v3+w3*w3)
            val cu = k3*u3; val cv = k3*v3-GRAVITY; val cw = k3*w3
            val u4 = u+h*cu; val v4 = v+h*cv; val w4 = w+h*cw
            val k4 = -drag*sqrt(u4*u4+v4*v4+w4*w4)
            x += h/6*(u+2*u2+2*u3+u4); y += h/6*(v+2*v2+2*v3+v4); z += h/6*(w+2*w2+2*w3+w4)
            u += h/6*(au+2*bu+2*cu+k4*u4); v += h/6*(av+2*bv+2*cv+k4*v4-GRAVITY); w += h/6*(aw+2*bw+2*cw+k4*w4)
        }
        time = it
        ReplayPoint(x,y,z)
    }
}

/** Where the shuttle would be at [times] after the end of [path] when nothing touches it. */
internal fun fliesOn(path: List<TimedPoint>, vararg times: Double): List<ReplayPoint> {
    val (a, b) = path.takeLast(2)
    val dt = b.time-a.time
    val state = doubleArrayOf(b.point.x,b.point.y,b.point.z,(b.point.x-a.point.x)/dt,(b.point.y-a.point.y)/dt,(b.point.z-a.point.z)/dt,DRAG)
    return integrate(state,doubleArrayOf(b.time,*times)).drop(1)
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
private fun refine(seed: DoubleArray, hopeless: Double, residuals: (DoubleArray) -> DoubleArray): Pair<DoubleArray, Double> {
    var p = seed
    var r = residuals(p)
    var loss = r.sumOf { it*it }
    var lambda = .01
    repeat(22) { step ->
        if (!loss.isFinite() || (step == 7 && loss > hopeless)) return p to loss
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

/** One physical explanation of some observations, with its pixel error at each weighted one. */
internal class FlightFit(val flight: Flight, val loss: Double, val side: Int, val errors: List<Double>)

/** Never reports a flight that a launch from the other side of the net explains as well. */
internal fun ReplayCamera.fit(samples: List<Observation>): Flight? {
    val fits = fits(samples)
    val best = fits.minByOrNull { it.loss } ?: return null
    if (fits.any { it !== best && it.isAsLikelyAs(best) }) return null
    return best.flight
}

/**
 * A few frames in mid-air often fit both ways round. The better one is only
 * right when it is better by more than errors in the marks and feet explain.
 */
internal fun FlightFit.isAsLikelyAs(other: FlightFit): Boolean =
    max(loss, other.loss) < 1.2 * min(loss, other.loss) || abs(loss-other.loss) < 150

/** The best flight launched from each side of the net, where one fits at all. */
internal fun ReplayCamera.fits(samples: List<Observation>): List<FlightFit> =
    if (canBeFlight(samples)) listOf(1,-1).mapNotNull { fitFrom(it, samples) } else emptyList()

/** Seen often enough, for long enough, and moving. */
private fun ReplayCamera.canBeFlight(samples: List<Observation>): Boolean =
    samples.count { it.weight > 0 } >= MIN_OBSERVATIONS &&
        samples.last().time-samples.first().time in MIN_FLIGHT..MAX_FLIGHT &&
        samples.first().pixel.distance(samples.last().pixel) >= 24*scale

/** How far [p] is from the nearest wrist on that [side] of the net, read at the depth of [p]. Null when none is seen. */
internal fun ReplayCamera.wristDistance(obs: Observation, p: ReplayPoint, side: Int): Double? =
    obs.wrists.filter { it.foot.z*side > 0 }.mapNotNull { atDepth(it.pixel,p.z) }.minOfOrNull { it.distance(p) }

/**
 * A server lets go of the shuttle and hits it. Along the court that fall looks
 * like a fast drive to the other side. It is a drop when free fall from rest
 * beside a player explains it.
 */
internal fun ReplayCamera.isDropped(samples: List<Observation>): Boolean {
    if (samples.last().time-samples.first().time > .6) return false
    val seen = samples.filter { it.weight > 0 }
    return seen[seen.size/2].players.any { player ->
        val points = seen.map { atDepth(it.pixel,player.z) ?: return@any false }
        val t = seen.map { it.time-seen.first().time }
        fun line(values: List<Double>): Pair<Double, Double> {
            val mt = t.average()
            val mv = values.average()
            val slope = t.indices.sumOf { (t[it]-mt)*(values[it]-mv) } / t.sumOf { (it-mt)*(it-mt) }
            return mv-slope*mt to slope
        }
        val (x, vx) = line(points.map { it.x })
        val (y, vy) = line(points.indices.map { points[it].y+GRAVITY/2*t[it]*t[it] })
        if (abs(vx) > 1.5 || abs(vy) > 2 || abs(x-player.x) > 1.5 || y !in .3..2.5) return@any false
        val errors = t.indices.map { i ->
            val p = project(ReplayPoint(x+vx*t[i],y+vy*t[i]-GRAVITY/2*t[i]*t[i],player.z)) ?: return@any false
            hypot(p.x-seen[i].pixel.x,p.y-seen[i].pixel.y)
        }.sorted()
        errors[errors.size/2] < 5*scale && errors[errors.size*3/4] < 9*scale
    }
}

/**
 * One flight launched from [side], by the player there or, once the net has
 * stopped it, [offNet]. It goes [to] the player across the net, to the floor
 * on either side, or into the net. Null when nothing can fly and be seen like this.
 */
private fun ReplayCamera.fitFrom(
    side: Int, samples: List<Observation>, to: FlightEnd = FlightEnd.PLAYER, offNet: Boolean = false,
): FlightFit? {
    val first = samples.first()
    val last = samples.last()
    val dt = last.time-first.time
    val times = DoubleArray(samples.size) { samples[it].time }
    // At either end only the player there says anything about the contact.
    val supported = samples.indices.count { i ->
        val sign = when {
            i == 0 && !offNet -> side
            i == samples.lastIndex && to == FlightEnd.PLAYER -> -side
            else -> 0
        }
        samples[i].weight > 0 && samples[i].players.any { it.z*sign >= 0 }
    }
    if (supported < samples.count { it.weight > 0 }/3) return null
    val stopped = offNet || to == FlightEnd.NET
    fun seed(lift: Double): DoubleArray? {
        fun contact(o: Observation, sign: Int): ReplayPoint? {
            // A receiver hidden at contact can still have a depth supported
            // by the surrounding frames. Only seed the matching court side.
            val depth = o.players.firstOrNull { it.z * sign > 0 }?.z
                ?: o.contact?.z?.takeIf { it * sign >= MIN_SIDE_DEPTH }
                ?: (sign * 3.5)
            return atDepth(o.pixel,depth)
        }
        val a = (if (offNet) atDepth(first.pixel,0.0) else contact(first,side)) ?: return null
        val b = when (to) {
            FlightEnd.PLAYER -> contact(last,-side)
            FlightEnd.FLOOR -> onFloor(last.pixel,RESTING)
            FlightEnd.NET -> atDepth(last.pixel,0.0)
        } ?: return null
        // Straight down along the net it hardly moves across the court.
        val d = max(1e-6,DRAG*hypot(a.x-b.x,a.z-b.z))
        if (d > 4) return null
        val speed = expm1(d)/(dt*d)
        return doubleArrayOf(a.x,a.y,a.z,(b.x-a.x)*speed,(b.y-a.y)*speed+lift*dt,(b.z-a.z)*speed,DRAG)
    }
    fun residuals(p: DoubleArray): DoubleArray {
        val path = integrate(p,times)
        val result = DoubleArray(2*samples.size+20)
        var i = 0
        for ((j,obs) in samples.withIndex()) {
            if (obs.weight == 0.0) { i += 2; continue }
            val q = project(path[j]) ?: return DoubleArray(result.size) { Double.NaN }
            val x = (q.x-obs.pixel.x)/scale
            val y = (q.y-obs.pixel.y)/scale
            // Cauchy loss bounds the influence of an isolated wrong detection.
            val r = (x*x+y*y)/100
            val w = obs.weight * if (r>1e-9) sqrt(ln1p(r)/r) else 1.0
            result[i++] = x*w; result[i++] = y*w
        }
        fun contact(q: ReplayPoint, obs: Observation, sign: Int) {
            result[i++] = 18*max(0.0,abs(q.x)-3.5)
            result[i++] = 15*max(0.0,abs(q.z)-7.2)
            result[i++] = 35*max(0.0,-q.y)
            result[i++] = 12*max(0.0,q.y-3.5)
            // Only the player on this side of the net can be the one hitting.
            // Reaching for the opponent instead turned flights around whenever
            // the hitter was not tracked. Nobody needs to be near a landing.
            val racket = (q.y/.6).coerceIn(0.0,1.0)
            val reach = obs.players.filter { it.z*sign > 0 }.minOfOrNull { hypot(q.x-it.x,q.z-it.z) }
            result[i++] = racket*12*max(0.0,(reach ?: 0.0)-.9)
            // A wrist is a soft reach bound, never the shuttle's actual position.
            result[i++] = racket*8*max(0.0,(wristDistance(obs,q,sign) ?: 0.0)-.85)
        }
        fun atNet(q: ReplayPoint) {
            result[i++] = 60*max(0.0,abs(q.z)-.1)
            result[i++] = 40*max(0.0,q.y-netHeight(q.x))
            result[i++] = 35*max(0.0,-q.y)
            result[i++] = 18*max(0.0,abs(q.x)-Court.WIDTH_DOUBLES/2)
        }
        fun onFloor(q: ReplayPoint) {
            result[i++] = 60*max(0.0,abs(q.y-RESTING)-.05)
            result[i++] = 18*max(0.0,abs(q.x)-4.2)
            result[i++] = 15*max(0.0,abs(q.z)-8.0)
        }
        fun shared(q: ReplayPoint, contact: ReplayPoint?) {
            contact?.let {
                result[i] = 75*(q.x-it.x); result[i+1] = 75*(q.y-it.y); result[i+2] = 75*(q.z-it.z)
            }
            i += 3
        }
        val start = path.first()
        val end = path.last()
        if (offNet) atNet(start) else contact(start,first,side)
        shared(start,first.contact)
        when (to) {
            FlightEnd.PLAYER -> contact(end,last,-side)
            FlightEnd.FLOOR -> onFloor(end)
            FlightEnd.NET -> atNet(end)
        }
        shared(end,last.contact)
        // The net takes nearly all of the shuttle's speed.
        if (offNet) result[i++] = 30*max(0.0,hypot(hypot(p[3],p[4]),p[5])-NET_DROP_SPEED)
        result[i++] = 85*(p[6]-DRAG)
        if (!stopped) result[i] = 45*min(0.0,clearance(path) ?: 0.0)
        return result
    }
    // Far above what the error limits below let through.
    val hopeless = 2000.0+400*samples.count { it.weight > 0 }
    // A long flight can be a flat drive or a high clear with much the same
    // ends. The refinement only finds the one it starts near.
    val lifts = if (dt < .8) listOf(8.0) else listOf(6.0,10.0,16.0)
    val (best,loss) = lifts.mapNotNull { lift -> seed(lift)?.let { refine(it,hopeless,::residuals) } }
        .filter { it.second.isFinite() }.minByOrNull { it.second } ?: return null
    if (hypot(hypot(best[3],best[4]),best[5]) > 135) return null
    val path = integrate(best,times).mapIndexed { j,q ->
        // Hit just above the floor, or followed for a frame or two after landing.
        if ((j <= 1 || j >= samples.size-2) && q.y in -.25..0.0) q.copy(y = 0.0) else q
    }
    if (path.any { it.y !in 0.0..12.0 || abs(it.x)>4.5 || abs(it.z)>8.5 }) return null
    // Stopped by the net, it stays on the side it came from.
    val launched = if (offNet) path.first().isAtNet() && path.none { it.z*side < -AT_NET } else path.first().z*side > 0
    // Shaving the tape is within the error of the marks. Passing below it is not.
    val gap = if (stopped) null else clearance(path)
    if (!launched || (gap ?: 0.0) < -.08) return null
    val arrived = when (to) {
        FlightEnd.PLAYER -> gap != null
        FlightEnd.FLOOR -> path.last().y <= .15
        FlightEnd.NET -> path.last().isAtNet()
    }
    if (!arrived) return null
    val errors = path.mapIndexedNotNull { j,q ->
        if (samples[j].weight == 0.0) return@mapIndexedNotNull null
        val projected = project(q) ?: return null
        hypot(projected.x-samples[j].pixel.x,projected.y-samples[j].pixel.y)
    }
    val sorted = errors.sorted()
    val median = sorted[sorted.size/2]
    if (median > 9*scale || sorted[sorted.size*3/4] > 18*scale) return null
    return FlightFit(Flight(path.mapIndexed { j,q -> TimedPoint(samples[j].time,q) },median,gap?.let { max(0.0,it) }),loss,side,errors)
}

/**
 * In the net, clearly below the tape. At the tape a shuttle that the net
 * stopped and one that tumbled over it are the same within the error of the marks.
 */
internal fun ReplayPoint.isAtNet() = abs(z) < AT_NET && y in -AT_TAPE..netHeight(x)-AT_TAPE

/** From the player on [side] to where it ends. */
internal fun ReplayCamera.fitToEnd(side: Int, samples: List<Observation>, to: FlightEnd): FlightFit? =
    if (canBeFlight(samples)) fitFrom(side,samples,to) else null

/** From the net down to the floor on the side it was hit from. */
internal fun ReplayCamera.fitDrop(side: Int, samples: List<Observation>): FlightFit? =
    if (canBeFlight(samples)) fitFrom(side,samples,FlightEnd.FLOOR,offNet = true) else null
