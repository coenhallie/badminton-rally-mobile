package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.rally.RALLY_GAP_SECONDS
import kotlin.math.hypot

/** Nobody plays a shuttle lower than this. What still moves down there is a bounce, or somebody picking it up. */
private const val LOWEST_HIT = .25
/** The hit can be hidden, or some frames after the flight that arrived was last on its path. */
private const val HIT_WINDOW = .3
/** A racket is .68 m long. The rest is the error of the depth the wrist is read at. */
private const val RACKET_REACH = 1.05
/** A return has risen from where it was hit well within this. */
private const val WATCH = 1.0
/** Off the floor a shuttle hardly bounces, but after a smash it slides on for metres. */
private const val HIGHEST_BOUNCE = .5
private const val LONGEST_SLIDE = 3
/** A hand is .2 m long and holds the cork, so a shuttle this close to a wrist was caught or picked up. */
private const val HAND = .3
/** A shuttle that was returned has gone by then. */
private const val RETURNED = .1

/** Where the last shot can have stopped: on the floor, or in the net with the [drop] from there. */
private class Stop(val at: Int, val end: FlightEnd, val drop: FlightFit? = null)

/**
 * The chain only finds shots that cross the net, and every rally ends with one
 * that does not come back. Look for it where nothing follows a settled flight.
 */
internal fun ReplayCamera.withLastShots(runs: List<Pair<List<Observation>, List<Flight>>>): List<Flight> {
    val starts = runs.flatMap { (_, flights) -> flights.map { it.path.first().time } }
    var next = 0
    return runs.flatMap { (obs, flights) ->
        flights.flatMap { flight ->
            next++
            val arrival = flight.path.last()
            val over = next == starts.size || starts[next]-arrival.time > RALLY_GAP_SECONDS
            listOfNotNull(flight, if (over) lastShot(obs,arrival) else null)
        }
    }
}

/**
 * The shot by the player the shuttle came to at [arrival], when what is seen
 * next is a flight to the floor. Null when it was missed, caught or returned.
 */
private fun ReplayCamera.lastShot(obs: List<Observation>, arrival: TimedPoint): Flight? {
    if (arrival.point.y < LOWEST_HIT) return null
    val side = if (arrival.point.z > 0) 1 else -1
    val seen = obs.indices.filter { obs[it].weight > 0 && obs[it].time-arrival.time in 0.0..MAX_FLIGHT }
    val hits = seen.filter { obs[it].time-arrival.time <= HIT_WINDOW && !staysStill(obs,it) }
    val landings = seen.filter { staysDown(obs,it) }
    val drops = seen.mapNotNull { netDrop(obs,it,landings,side) }
    var best: Flight? = null
    var hit = 0
    var most = 0.0
    for (from in hits) for (stop in landings.map { Stop(it,FlightEnd.FLOOR) } + drops) {
        if (stop.at <= from) continue
        val samples = obs.subList(from,stop.at+1).toMutableList()
        stop.drop?.let { samples[samples.lastIndex] = samples.last().copy(contact = it.flight.path.first().point) }
        val shot = fitToEnd(side,samples,stop.end) ?: continue
        val start = shot.flight.path.first().point
        if (start.y < LOWEST_HIT || start.distance(arrival.point) > SAME_CONTACT) continue
        if ((wristDistance(obs[from],start,side) ?: 0.0) > RACKET_REACH) continue
        val total = explained(shot)+(stop.drop?.let(::explained) ?: 0.0)
        if (total <= most) continue
        most = total
        hit = from
        best = shot.flight.copy(path = shot.flight.path+stop.drop?.flight?.path.orEmpty().drop(1), end = stop.end)
    }
    val end = best?.path?.last()?.time ?: return null
    // Lost beside the other player, it may as well have been returned. The same goes when that player was not seen.
    val lost = obs[seen.last()]
    if (best.end == FlightEnd.FLOOR && lost.time-end < RETURNED &&
        (fromHand(lost,lost.wrists.filter { it.foot.z*side < 0 }) ?: 0.0) < RACKET_REACH) return null
    // A shuttle that was in the net already only falls. Nobody hit it.
    if (drops.any { it.at in hits && explained(it.drop!!) >= most }) return null
    // Followed for longer, the same shot can turn out to reach the other player.
    val returned = seen.filter { obs[it].time > end }.any {
        val across = fitToEnd(side,obs.subList(hit,it+1),FlightEnd.PLAYER)
        across != null && across.flight.path.last().point.y >= LOWEST_HIT && explained(across) > most
    }
    return best.takeUnless { returned }
}

/** No other flight claims these frames, so half of what a hit costs inside a rally is enough. */
private fun ReplayCamera.explained(fit: FlightFit): Double = fit.gain(scale)+HIT_COST/2.0

/** The net at [at]. Only the fall along it tells the net from a shuttle passing in front of it. */
private fun ReplayCamera.netDrop(obs: List<Observation>, at: Int, landings: List<Int>, side: Int): Stop? {
    if (atDepth(obs[at].pixel,0.0)?.isAtNet() != true) return null
    val drop = landings.filter { it > at }.mapNotNull { fitDrop(side,obs.subList(at,it+1)) }.maxByOrNull(::explained)
    return drop?.let { Stop(at,FlightEnd.NET,it) }
}

/** Whether it can have landed at [at]: from there it only bounces and slides, and nobody has it. */
private fun ReplayCamera.staysDown(obs: List<Observation>, at: Int): Boolean {
    val landing = onFloor(obs[at].pixel,RESTING) ?: return false
    val after = obs.subList(at,obs.size).filter { it.weight > 0 && it.time-obs[at].time <= WATCH }
    return after.all { o ->
        val there = atDepth(o.pixel,landing.z) ?: return false
        // Lower than the floor there means that it slid towards the camera.
        val p = if (there.y > 0) there else onFloor(o.pixel,RESTING) ?: return false
        val held = fromHand(o,o.wrists)?.let { it <= HAND } ?: false
        p.y < HIGHEST_BOUNCE && hypot(p.x-landing.x,p.z-landing.z) < LONGEST_SLIDE && !held
    }
}

/** From the nearest of [wrists] to the shuttle, at the depth of its player: the only depth where that player can have it. */
private fun ReplayCamera.fromHand(o: Observation, wrists: List<ObservedWrist>): Double? = wrists.mapNotNull { (wrist, foot) ->
    atDepth(wrist,foot.z)?.let { hand -> atDepth(o.pixel,foot.z)?.distance(hand) }
}.minOrNull()
