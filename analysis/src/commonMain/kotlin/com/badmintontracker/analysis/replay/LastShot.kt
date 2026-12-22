package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.rally.RALLY_GAP_SECONDS
import kotlin.math.hypot

/** Nobody plays a shuttle lower than this. What starts down there is a bounce, or somebody picking it up. */
private const val LOWEST_HIT = .25
/** The hit can be hidden, or some frames after the flight that arrived was last on its path. */
private const val HIT_WINDOW = .3
/** A racket is .68 m long. The rest is the error of the depth the wrist is read at. */
private const val RACKET_REACH = 1.05
/** A single detection can be 10 px off. Over this time that looks like a turn of about 1 m/s. */
private const val TURN_TIME = .1
/** In m/s. In the reference clips flights that simply went on read up to 1.3, and all but 9 of 340 returns more than this. */
private const val LEAST_TURN = 1.5
/** A return has risen from where it was hit well within this. */
private const val WATCH = 1.0
/** Off the floor a shuttle hardly bounces, but after a smash it slides on for metres. */
private const val HIGHEST_BOUNCE = .5
private const val LONGEST_SLIDE = 3
/** A hand is .2 m long and holds the cork, so a shuttle this close to a wrist was caught or picked up. */
private const val HAND = .3
/** In the air a shuttle falls about [HIGHEST_BOUNCE] in this time. Seen for less, a landing cannot be told from a flight that goes on. */
private const val SEEN_DOWN = .1
/** Detections of a shuttle that lies still spread over 2 to 7 px at 1920 wide. */
private const val LYING = 12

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
            val over = next == starts.size || starts[next]-flight.path.last().time > RALLY_GAP_SECONDS
            listOfNotNull(flight, if (over) lastShot(obs,flight.path) else null)
        }
    }
}

/**
 * The shot by the player the shuttle came to on its path [before], when what is
 * seen next is a flight to the floor. Null when nobody played it, when it was
 * caught or returned, and when the picture leaves that open.
 */
private fun ReplayCamera.lastShot(obs: List<Observation>, before: List<TimedPoint>): Flight? {
    val arrival = before.last()
    val side = if (arrival.point.z > 0) 1 else -1
    val after = moving(obs,arrival.time)
    val hits = after.filter { obs[it].time-arrival.time <= HIT_WINDOW && !staysStill(obs,it) && turn(obs,it,before) >= LEAST_TURN }
    val landings = after.filter { staysDown(obs,it) }
    val drops = after.mapNotNull { netDrop(obs,it,landings,side) }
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
        // Without a wrist in view only the turn says that somebody hit it.
        if ((wristDistance(obs[from],start,side) ?: 0.0) > RACKET_REACH) continue
        val total = explained(shot)+(stop.drop?.let(::explained) ?: 0.0)
        if (total <= most) continue
        most = total
        hit = from
        best = shot.flight.copy(path = shot.flight.path+stop.drop?.flight?.path.orEmpty().drop(1), end = stop.end)
    }
    val end = best?.path?.last()?.time ?: return null
    // A shuttle that was in the net already only falls. Nobody hit it.
    if (drops.any { it.at in hits && explained(it.drop!!) >= most }) return null
    // The same shot can have crossed to the other player. When it was not seen
    // to stay down, it has to be the clearly better explanation that it landed.
    val unseen = obs.last { it.weight > 0 }.time-end < SEEN_DOWN
    val crossed = after.filter { obs[it].time >= end }.any {
        val across = fitToEnd(side,obs.subList(hit,it+1),FlightEnd.PLAYER) ?: return@any false
        if (unseen) explained(across) > most-HIT_COST
        else explained(across) > most && across.flight.path.last().point.y >= LOWEST_HIT
    }
    return best.takeUnless { crossed }
}

/**
 * How much the shuttle turned at [at]: its velocity across the view, in m/s,
 * against the one it had flying on as [before]. A racket turns it. A flight
 * that was only cut short goes on as it was.
 */
private fun ReplayCamera.turn(obs: List<Observation>, at: Int, before: List<TimedPoint>): Double {
    val a = obs[at]
    val b = obs.drop(at).firstOrNull { it.weight > 0 && it.time-a.time > TURN_TIME } ?: return 0.0
    val (from, to) = fliesOn(before,a.time,b.time)
    val p = project(from) ?: return 0.0
    val q = project(to) ?: return 0.0
    val on = atDepth(Point(a.pixel.x+q.x-p.x,a.pixel.y+q.y-p.y),to.z) ?: return 0.0
    return on.distance(atDepth(b.pixel,to.z) ?: return 0.0)/(b.time-a.time)
}

/** No other flight claims these frames, so half of what a hit costs inside a rally is enough. */
private fun ReplayCamera.explained(fit: FlightFit): Double = fit.gain(scale)+HIT_COST/2.0

/** The net at [at]. Only the fall along it tells the net from a shuttle passing in front of it. */
private fun ReplayCamera.netDrop(obs: List<Observation>, at: Int, landings: List<Int>, side: Int): Stop? {
    if (atDepth(obs[at].pixel,0.0)?.isAtNet() != true) return null
    val drop = landings.filter { it > at }.mapNotNull { fitDrop(side,obs.subList(at,it+1)) }.maxByOrNull(::explained)
    return drop?.let { Stop(at,FlightEnd.NET,it) }
}

/** The frames after [time] in which it may be in the air. Where it lies still it came down earlier, however long it stays in view. */
internal fun ReplayCamera.moving(obs: List<Observation>, time: Double): List<Int> =
    obs.indices.filter { obs[it].weight > 0 && obs[it].time-time in 0.0..MAX_FLIGHT && !wasLying(obs,it) }

/** Whether it had not moved for a while before [at]. */
private fun ReplayCamera.wasLying(obs: List<Observation>, at: Int): Boolean {
    val earlier = obs.subList(0,at).filter { it.weight > 0 && obs[at].time-it.time <= STILL }
    return earlier.isNotEmpty() && obs[at].time-earlier.first().time > .8*STILL &&
        earlier.all { it.pixel.distance(obs[at].pixel) < LYING*scale }
}

/** Whether it can have landed at [at]: from there it only bounces and slides, and nobody has it. */
private fun ReplayCamera.staysDown(obs: List<Observation>, at: Int): Boolean {
    val landing = onFloor(obs[at].pixel,RESTING) ?: return false
    val after = obs.subList(at,obs.size).filter { it.weight > 0 && it.time-obs[at].time <= WATCH }
    return after.all { o ->
        val there = atDepth(o.pixel,landing.z) ?: return false
        // Lower than the floor there means that it slid towards the camera.
        val p = if (there.y > 0) there else onFloor(o.pixel,RESTING) ?: return false
        val held = fromHand(o)?.let { it <= HAND } ?: false
        p.y < HIGHEST_BOUNCE && hypot(p.x-landing.x,p.z-landing.z) < LONGEST_SLIDE && !held
    }
}

/** From the nearest wrist to the shuttle, at the depth of its player: the only depth where that player can have it. */
private fun ReplayCamera.fromHand(o: Observation): Double? = o.wrists.mapNotNull { (wrist, foot) ->
    atDepth(wrist,foot.z)?.let { hand -> atDepth(o.pixel,foot.z)?.distance(hand) }
}.minOrNull()
