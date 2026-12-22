package com.badmintontracker.analysis.replay

/** Ease each endpoint correction over at most 120 ms. Keep the turn sharp
 * and the source positions intact for stroke, pressure and clearance checks. */
internal fun Flight.playbackPath(joins: Map<Double, ReplayPoint>): List<TimedPoint> {
    val start = path.first()
    val end = path.last()
    val from = joins[start.time]
    val to = joins[end.time]
    if (recovered || (from == null && to == null)) return path
    val span = minOf(MAX_GAP, (end.time - start.time) / 2)
    if (span <= 0) return path
    fun adjust(p: TimedPoint, anchor: ReplayPoint, endpoint: TimedPoint, dt: Double): TimedPoint {
        if (dt == 0.0) return TimedPoint(p.time, anchor)
        if (p.point.z * anchor.z <= 0) return p
        val u = 1.0 - dt / span
        val corrected = p.point + (anchor - endpoint.point) * (u*u*(3-2*u))
        if (corrected.y < 0 || corrected.z * p.point.z <= 0) return p
        return TimedPoint(p.time, corrected)
    }
    return path.map { p ->
        when {
            from != null && p.time < start.time + span -> adjust(p, from, start, p.time - start.time)
            to != null && p.time > end.time - span -> adjust(p, to, end, end.time - p.time)
            else -> p
        }
    }
}

/** An immutable prefix of the cached path with an optional sub-frame tip.
 * Scrubbing never copies the entire flight or mutates an earlier frame. */
internal class ShuttleTrail(
    private val path: List<TimedPoint>, private val count: Int, private val tip: ReplayPoint?,
) : AbstractList<ReplayPoint>() {
    override val size = if (tip == null) count else count + 1
    override fun get(index: Int): ReplayPoint {
        if (index !in 0 until size) throw IndexOutOfBoundsException("Trail index $index, size $size")
        return if (index < count) path[index].point else checkNotNull(tip)
    }
}
