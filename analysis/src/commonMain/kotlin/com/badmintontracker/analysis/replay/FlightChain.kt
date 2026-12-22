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
/** Two flights can place the contact they share this far apart. */
internal const val SAME_CONTACT = 2.2
/** Nobody returns a shuttle and gets it back in less. */
private const val UNSEEN_FLIGHT = .45
/** A soft net shot changes the shuttle's speed by little more, in px/s at 1920 wide. */
private const val MIN_TURN = 160
/** In flight a shuttle moves on in this many seconds. */
internal const val STILL = .3
/** In detections explained. Keeps a flight whole unless a hit explains them clearly better. */
internal const val HIT_COST = 6
/** A tall player's jump smash. The pixels hardly show a smash at the camera, but nobody hits it higher. */
private const val HIGHEST_HIT = 3.1
/** Where to look for an overhead hit first. Both flights then settle it. */
private const val OVERHEAD = 2.7

/**
 * Find hits and flights together.
 *
 * A turn in the picture is not always a hit, and a hit is not always a turn: a
 * smash straight at the camera hardly changes direction. So turns only propose
 * hits. Every span between two proposals is tried as one flight, and the
 * sequence that explains most detections with the fewest hits wins.
 */
internal fun ReplayCamera.flights(raw: RawInference, selections: List<PlayerSelection>): List<Flight> =
    withLastShots(runs(raw,selections).map { it to chain(it) })

/** Stretches in which the shuttle is never lost for longer than a flight can hide it. */
internal fun ReplayCamera.runs(raw: RawInference, selections: List<PlayerSelection>): List<List<Observation>> {
    val runs = mutableListOf<List<Observation>>()
    val run = mutableListOf<Pair<Int, Observation>>()
    fun flush() {
        if (run.isNotEmpty()) runs.add(raw.withHiddenFrames(withoutOutliers(run), selections))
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
    return runs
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

/** [certain] when no free flight turns like this, so that no flight can continue through it. */
private class Turn(val at: Int, val change: Double, val certain: Boolean = false)

/** Frames where the shuttle may have been hit: velocity changes, the edges of gaps, overhead reach and both ends. */
private fun ReplayCamera.possibleHits(obs: List<Observation>): List<Turn> {
    val seen = obs.indices.filter { obs[it].weight > 0 }
    val turns = mutableListOf<Turn>()
    for (n in 1 until seen.lastIndex) {
        val p = obs[seen[n]]
        var l = n-1
        var r = n+1
        while (l > 0 && p.time-obs[seen[l]].time < .055) l--
        while (r < seen.lastIndex && obs[seen[r]].time-p.time < .055) r++
        val a = obs[seen[l]]
        val b = obs[seen[r]]
        val before = (p.time-a.time)*scale
        val after = (b.time-p.time)*scale
        if (max(p.time-a.time,b.time-p.time) > .2) {
            turns.add(Turn(seen[n],Double.POSITIVE_INFINITY))
            continue
        }
        val vx = (p.pixel.x-a.pixel.x)/before
        val vy = (p.pixel.y-a.pixel.y)/before
        val wx = (b.pixel.x-p.pixel.x)/after
        val wy = (b.pixel.y-p.pixel.y)/after
        val change = hypot(wx-vx,wy-vy)
        val v = hypot(vx,vy)
        val w = hypot(wx,wy)
        // Gravity turns a shuttle around only where it is slow.
        if (change > MIN_TURN) turns.add(Turn(seen[n],change,min(v,w) > 500 && vx*wx+vy*wy < .3*v*w))
    }
    // A smash at the camera falls on in the picture as the lift before it did.
    for ((a, b) in seen.zipWithNext()) if (comesInReach(obs[a],obs[b])) turns.add(Turn(b,0.0))
    val hits = mutableListOf(Turn(seen.first(),0.0),Turn(seen.last(),0.0))
    for (turn in turns.sortedByDescending { it.change }) {
        if (hits.none { abs(obs[it.at].time-obs[turn.at].time) < .07 }) hits.add(turn)
    }
    return hits.sortedBy { it.at }
}

/** A falling shuttle passes the height of an overhead hit, seen at the depth of a player it is near. */
private fun ReplayCamera.comesInReach(a: Observation, b: Observation): Boolean = b.players.any { player ->
    val above = atDepth(a.pixel,player.z) ?: return@any false
    val below = atDepth(b.pixel,player.z) ?: return@any false
    above.y >= OVERHEAD && below.y < OVERHEAD && abs(below.x-player.x) < 1.2
}

/** Overlapping spans are tried, trimmed and settled. Solve each stretch once. */
private class Fits(val camera: ReplayCamera, val obs: List<Observation>) {
    private val known = HashMap<Pair<Int, Int>, List<FlightFit>>()
    fun between(from: Int, to: Int) = known.getOrPut(from to to) { camera.fits(obs.subList(from,to+1)) }
}

private class Span(val from: Int, val to: Int, val fit: FlightFit, val gain: Double, val unclear: Boolean)

/** One point for a detection on the path, down to minus two for one that is far off. */
internal fun FlightFit.gain(scale: Double) = errors.sumOf { 1-min(3.0,(it/(9*scale)).pow(2)) } - HIT_COST - .002*loss

/** Nothing was in flight just before: the shuttle was held, or not in view. */
private fun ReplayCamera.wasStill(obs: List<Observation>, at: Int): Boolean =
    isStill(obs.subList(0,at).takeLastWhile { obs[at].time-it.time <= STILL }, obs[at])

/** Nothing was hit here: the shuttle lies there, or somebody has it. */
internal fun ReplayCamera.staysStill(obs: List<Observation>, at: Int): Boolean =
    isStill(obs.subList(at,obs.size).takeWhile { it.time-obs[at].time <= STILL }, obs[at])

private fun ReplayCamera.isStill(around: List<Observation>, here: Observation): Boolean =
    around.all { it.weight == 0.0 || it.pixel.distance(here.pixel) < 40*scale }

/** A proposed hit can be a frame early or late, where the shuttle still followed the other flight. */
private fun ReplayCamera.trimmed(fits: Fits, span: Span): Span {
    val obs = fits.obs
    var best = span
    repeat(2) {
        val seen = (best.from..best.to).filter { obs[it].weight > 0 }
        val from = if (best.fit.errors.first() > 12*scale) seen[1] else best.from
        val to = if (best.fit.errors.last() > 12*scale) seen[seen.lastIndex-1] else best.to
        if (from == best.from && to == best.to) return best
        val fit = fits.between(from,to).firstOrNull { it.side == best.fit.side } ?: return best
        val gain = fit.gain(scale)
        if (gain <= best.gain) return best
        best = Span(from,to,fit,gain,best.unclear)
    }
    return best
}

private fun ReplayCamera.spans(solved: Fits): List<Span> {
    val obs = solved.obs
    val hits = possibleHits(obs)
    val spans = mutableListOf<Span>()
    for ((n, launch) in hits.withIndex()) for (m in n+1 until hits.size) {
        val from = launch.at
        val to = hits[m].at
        val dt = obs[to].time-obs[from].time
        if (dt > MAX_FLIGHT || (n+1 until m).any { hits[it].certain }) break
        if (dt < MIN_FLIGHT) continue
        if (wasStill(obs,from) && isDropped(obs.subList(from,to+1))) continue
        val fits = solved.between(from,to)
        val best = fits.minOfOrNull { it.loss } ?: continue
        for (fit in fits) {
            if (fit.loss > best*3+20) continue
            val unclear = fits.any { it !== fit && it.isAsLikelyAs(fit) }
            val span = trimmed(solved,Span(from,to,fit,fit.gain(scale),unclear))
            if (span.gain > 0) spans.add(span)
        }
    }
    return spans.sortedBy { it.to }
}

/** What two flights through one contact lose for a contact out of anyone's reach. */
private fun reachCost(before: FlightFit, after: FlightFit): Double {
    val height = max(before.flight.path.last().point.y,after.flight.path.first().point.y)
    return 8*max(0.0,height-HIGHEST_HIT)
}

/**
 * The largest turn in the picture can be some frames from the hit. The two
 * flights place it better: extend or shorten each while that explains more.
 * They share a frame unless the hit fell between two.
 */
private fun ReplayCamera.settleHit(fits: Fits, before: Span, after: Span): Pair<Span, Span> {
    val obs = fits.obs
    if (obs[after.from].time-obs[before.to].time >= JOIN) return before to after
    fun Span.moved(from: Int, to: Int): Span? {
        if (from == this.from && to == this.to) return this
        val moved = fits.between(from,to).firstOrNull { it.side == fit.side } ?: return null
        return Span(from,to,moved,moved.gain(scale),unclear)
    }
    fun value(a: Span, b: Span) = a.gain+b.gain-reachCost(a.fit,b.fit)
    var best = before to after
    repeat(8) {
        val (a, b) = best
        val cuts = (a.to-2..b.from+2).filter { it > before.from && it < after.to && obs[it].weight > 0 }
        val ends = cuts.mapNotNull { a.moved(before.from,it) }
        val starts = cuts.mapNotNull { b.moved(it,after.to) }
        for (end in ends) for (start in starts) {
            if (end.to <= start.from && value(end,start) > value(best.first,best.second)) best = end to start
        }
        if (best.first === a && best.second === b) return best
    }
    return best
}

internal fun ReplayCamera.chain(obs: List<Observation>): List<Flight> {
    if (obs.size < 2) return emptyList()
    val solved = Fits(this,obs)
    val spans = spans(solved)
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
            val hole = obs[span.from].time-obs[before.to].time
            val end = before.fit.flight.path.last().point
            // The shuttle leaves from where it arrived, unless a flight went unseen.
            if (hole < UNSEEN_FLIGHT && end.z*start.z <= 0) continue
            if (hole < MIN_FLIGHT) {
                val miss = end.distance(start)
                if (miss > SAME_CONTACT) continue
                total += 4-2*miss
                if (hole < JOIN) total -= reachCost(before.fit,span.fit)
            }
            if (total > score[i]) { score[i] = total; previous[i] = j }
        }
    }
    val chosen = generateSequence(score.indices.maxByOrNull { score[it] }) { previous[it].takeIf { j -> j >= 0 } }
        .map(spans::get).toList().asReversed().toMutableList()
    for (k in 1 until chosen.size) {
        val (a, b) = settleHit(solved,chosen[k-1],chosen[k])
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
