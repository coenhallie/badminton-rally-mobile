package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.apply
import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.raw.RawInference
import kotlin.math.*

/** A clear or a high serve can stay above the picture this long. */
private const val TOP_GAP = 2.4
/** A racket, a body or signage can hide the shuttle this long. */
private const val SIDE_GAP = .36
/** Flights that end and start this close together share one racket contact. */
private const val JOIN = .13

/**
 * Find hits and flights together.
 *
 * A turn in the picture is not always a hit, and a hit is not always a turn: a
 * smash straight at the camera hardly changes direction. So turns only propose
 * hits. Every span between two proposals is tried as one flight, and the
 * sequence that explains most detections with the fewest hits wins.
 */
internal fun ReplayCamera.flights(raw: RawInference, selections: List<PlayerSelection>): List<Flight> {
    val flights = mutableListOf<Flight>()
    val run = mutableListOf<Pair<Int, Observation>>()
    fun flush() {
        if (run.isNotEmpty()) flights.addAll(chain(raw.withHiddenFrames(withoutOutliers(run), selections)))
        run.clear()
    }
    for ((i, frame) in raw.frames.withIndex()) {
        val back = raw.camera?.at(frame.timestamp)?.let(::invert3x3)
        if (raw.camera != null && back == null) {
            flush()
            continue
        }
        val obs = raw.observation(frame,back,selections) ?: continue
        val prev = run.lastOrNull()?.second
        if (prev != null) {
            val height = raw.header.videoHeight
            val overTop = raw.pictureHeight(prev) < .25*height && raw.pictureHeight(obs) < .16*height
            if (obs.time-prev.time > if (overTop) TOP_GAP else SIDE_GAP) flush()
        }
        run.add(i to obs)
    }
    flush()
    return flights
}

/** Distance from the top of the picture itself, wherever the camera pointed at the time. */
private fun RawInference.pictureHeight(obs: Observation): Double {
    val motion = camera ?: return obs.pixel.y
    return motion.at(obs.time)?.apply(obs.pixel.x,obs.pixel.y)?.y ?: Double.POSITIVE_INFINITY
}

private fun ReplayCamera.withoutOutliers(run: List<Pair<Int, Observation>>): List<Pair<Int, Observation>> {
    val obs = run.map { it.second }
    var skip = -1
    return run.filterIndexed { i, _ ->
        if (i == skip) return@filterIndexed false
        if (obs.detourAt(i, scale)) {
            skip = i+1
            return@filterIndexed false
        }
        if (i == 0 || i == run.lastIndex) return@filterIndexed true
        val p = obs[i]
        val a = obs[i-1]
        val b = obs[i+1]
        // Across a longer gap the shuttle itself can have moved this far.
        if (b.time-a.time > MAX_GAP) return@filterIndexed true
        val jump = min(a.pixel.distance(p.pixel),b.pixel.distance(p.pixel))
        jump < 55*scale || jump < a.pixel.distance(b.pixel)*2
    }
}

/** The flight continues where nothing saw the shuttle, and so must its path. */
private fun RawInference.withHiddenFrames(
    run: List<Pair<Int, Observation>>, selections: List<PlayerSelection>,
): List<Observation> {
    val result = mutableListOf(run.first().second)
    for ((a, b) in run.zipWithNext()) {
        for (i in a.first+1 until b.first) {
            val frame = frames[i]
            val u = (frame.timestamp-a.second.time)/(b.second.time-a.second.time)
            val between = Point(
                a.second.pixel.x+(b.second.pixel.x-a.second.pixel.x)*u, a.second.pixel.y+(b.second.pixel.y-a.second.pixel.y)*u,
            )
            result.add(sample(frame, camera?.at(frame.timestamp)?.let(::invert3x3), selections, between, 0.0))
        }
        result.add(b.second)
    }
    return result
}

/** Frames where the shuttle may have been hit: velocity changes, the edges of gaps and both ends. */
private fun ReplayCamera.possibleHits(obs: List<Observation>): List<Int> {
    val seen = obs.indices.filter { obs[it].weight > 0 }
    val turns = mutableListOf<Pair<Int,Double>>()
    for (n in 1 until seen.lastIndex) {
        val p = obs[seen[n]]
        var l = n-1
        var r = n+1
        while (l > 0 && p.time-obs[seen[l]].time < .055) l--
        while (r < seen.lastIndex && obs[seen[r]].time-p.time < .055) r++
        val a = obs[seen[l]]
        val b = obs[seen[r]]
        val before = p.time-a.time
        val after = b.time-p.time
        val change = if (before > .2 || after > .2) Double.POSITIVE_INFINITY else hypot(
            (b.pixel.x-p.pixel.x)/after-(p.pixel.x-a.pixel.x)/before,
            (b.pixel.y-p.pixel.y)/after-(p.pixel.y-a.pixel.y)/before,
        )/scale
        if (change > 220) turns.add(seen[n] to change)
    }
    val hits = mutableListOf(seen.first(),seen.last())
    for ((i,_) in turns.sortedByDescending { it.second }) {
        if (hits.none { abs(obs[it].time-obs[i].time) < .07 }) hits.add(i)
    }
    return hits.sorted()
}

private class Span(val from: Int, val to: Int, val fit: FlightFit, val gain: Double, val unclear: Boolean)

/**
 * One point for a detection on the path, down to minus two for one that is far
 * off. A hit costs six, so that a flight is only split where that explains the
 * detections clearly better.
 */
private fun FlightFit.gain(scale: Double) = errors.sumOf { 1-min(3.0,(it/(9*scale)).pow(2)) } - 6 - .004*loss

/** Nothing was in flight just before: the shuttle was held, or not in view. */
private fun ReplayCamera.wasStill(obs: List<Observation>, at: Int): Boolean {
    val before = obs.subList(0,at).takeLastWhile { obs[at].time-it.time <= .3 }.filter { it.weight > 0 }
    return before.all { it.pixel.distance(obs[at].pixel) < 40*scale }
}

private fun ReplayCamera.spans(obs: List<Observation>): List<Span> {
    val hits = possibleHits(obs)
    val spans = mutableListOf<Span>()
    for ((n, from) in hits.withIndex()) for (to in hits.drop(n+1)) {
        val dt = obs[to].time-obs[from].time
        if (dt > MAX_FLIGHT) break
        if (dt < MIN_FLIGHT) continue
        val part = obs.subList(from,to+1)
        if (wasStill(obs,from) && isDropped(part)) continue
        val fits = fits(part)
        val best = fits.minOfOrNull { it.loss } ?: continue
        for (fit in fits) {
            if (fit.loss > best*3+20) continue
            val gain = fit.gain(scale)
            if (gain > 0) spans.add(Span(from,to,fit,gain,fits.any { it !== fit && it.isAsLikelyAs(fit) }))
        }
    }
    return spans.sortedBy { it.to }
}

/**
 * The largest turn in the picture can be a frame or two from the hit. The two
 * flights place it better: extend or shorten each while it explains more. They
 * share a frame unless the hit fell between two.
 */
private fun ReplayCamera.settleHit(obs: List<Observation>, before: Span, after: Span): Pair<Span, Span> {
    if (obs[after.from].time-obs[before.to].time >= JOIN) return before to after
    val cuts = (before.to-2..after.from+2).filter { it > before.from && it < after.to && obs[it].weight > 0 }
    fun Span.moved(from: Int, to: Int): Span? {
        if (from == this.from && to == this.to) return this
        val moved = fits(obs.subList(from,to+1)).firstOrNull { it.side == fit.side } ?: return null
        return Span(from,to,moved,moved.gain(scale),unclear)
    }
    val ends = cuts.mapNotNull { before.moved(before.from,it) }
    val starts = cuts.mapNotNull { after.moved(it,after.to) }
    var best = before to after
    for (a in ends) for (b in starts) {
        if (a.to <= b.from && a.gain+b.gain > best.first.gain+best.second.gain) best = a to b
    }
    return best
}

private fun ReplayCamera.chain(obs: List<Observation>): List<Flight> {
    if (obs.size < 2) return emptyList()
    val spans = spans(obs)
    fun joined(a: Span, b: Span) = obs[b.from].time-obs[a.to].time < JOIN
    val score = DoubleArray(spans.size)
    val previous = IntArray(spans.size) { -1 }
    for ((i, span) in spans.withIndex()) {
        score[i] = span.gain
        val start = span.fit.flight.path.first().point
        for (j in 0 until i) {
            val before = spans[j]
            if (before.to > span.from) continue
            var total = score[j]+span.gain
            // No shuttle crosses the net unseen in less than the shortest flight.
            if (obs[span.from].time-obs[before.to].time < MIN_FLIGHT) {
                // One racket: the same side of the net, and nearly the same point.
                val end = before.fit.flight.path.last().point
                val miss = end.distance(start)
                if (end.z*start.z <= 0 || miss > 2.2) continue
                total += 4-2*miss
            }
            if (total > score[i]) { score[i] = total; previous[i] = j }
        }
    }
    val chosen = generateSequence(score.indices.maxByOrNull { score[it] }) { previous[it].takeIf { j -> j >= 0 } }
        .map(spans::get).toList().asReversed().toMutableList()
    for (k in 1 until chosen.size) {
        val (a, b) = settleHit(obs,chosen[k-1],chosen[k])
        chosen[k-1] = a
        chosen[k] = b
    }

    // One camera can see a flight the wrong way round. Keep an unclear one
    // only when a clear neighbour settles which player hit it.
    val clear = BooleanArray(chosen.size) { !chosen[it].unclear }
    for (k in 1 until chosen.size) if (clear[k-1] && joined(chosen[k-1],chosen[k])) clear[k] = true
    for (k in chosen.size-2 downTo 0) if (clear[k+1] && joined(chosen[k],chosen[k+1])) clear[k] = true

    // Two independent depths for one contact. Agree on one and fit both again.
    val contacts = HashMap<Int, ReplayPoint>()
    for ((a, b) in chosen.zipWithNext()) if (a.to == b.from) {
        val wa = 1/(scale+a.fit.flight.pixelError)
        val wb = 1/(scale+b.fit.flight.pixelError)
        val z = (a.fit.flight.path.last().point.z*wa+b.fit.flight.path.first().point.z*wb)/(wa+wb)
        atDepth(obs[a.to].pixel,z)?.let { contacts[a.to] = it }
    }
    return chosen.filterIndexed { k, _ -> clear[k] }.map { span ->
        val part = obs.subList(span.from,span.to+1).toMutableList()
        part[0] = part[0].copy(contact = contacts[span.from])
        part[part.lastIndex] = part.last().copy(contact = contacts[span.to])
        val fit = if (part.first().contact == null && part.last().contact == null) span.fit
            else fits(part).firstOrNull { it.side == span.fit.side } ?: span.fit
        fit.flight
    }
}
