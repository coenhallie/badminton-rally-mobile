package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.raw.RawInference
import kotlin.math.*
import kotlin.test.*

/** What becomes of the shuttle when the last shot of a rally does not come back. */
class LastShotTest {
    /** Serve, smash, lift, drop. The near player reaches the drop at [near]. */
    private fun toNear(near: ReplayPoint) = rally(
        ReplayPoint(.5, 1.1, 2.2) to 1.6, ReplayPoint(-1.4, 2.5, -5.4) to .6, ReplayPoint(1.2, .8, 4.0) to 1.6,
        ReplayPoint(-.6, 2.4, -5.6) to 1.2, near to 0.0,
    )
    /** Serve, smash. The far player reaches the smash at [far]. */
    private fun toFar(far: ReplayPoint) = rally(
        ReplayPoint(.5, 1.1, -2.2) to 1.6, ReplayPoint(-1.4, 2.5, 5.4) to .6, far to 0.0,
    )
    private fun List<Shot>.then(vararg stops: Pair<ReplayPoint, Double>): List<Shot> {
        var from = last().to
        var t = last().end
        return stops.map { (to, seconds) -> Shot(from, to, t, seconds).also { from = to; t += seconds } }
    }
    private fun ending(data: ReplayData, played: List<Shot>, where: String): Flight {
        assertEquals(played.size+1, data.flights.size, "$where: ${data.flights.map { it.path.first().time to it.path.last().time }}")
        assertTrue(data.flights.dropLast(1).all { it.end == FlightEnd.PLAYER }, where)
        return data.flights.last()
    }
    /** Follows the simulated shuttle in space from the hit to where it came down. */
    private fun assertFollows(flight: Flight, legs: List<Shot>, metres: Double, where: String) {
        assertTrue(abs(flight.path.first().time-legs.first().start) < .07, "$where: starts ${flight.path.first()}")
        assertTrue(abs(flight.path.last().time-legs.last().end) < .07, "$where: ends ${flight.path.last()}, down at ${legs.last().end}")
        val misses = flight.path.map { (t, p) -> (legs.firstOrNull { t <= it.end } ?: legs.last()).let { p.distance(it.at(min(t, it.end))) } }
        assertTrue(misses.max() < metres, "$where: up to ${misses.max()} m off")
    }

    @Test fun intoTheNetAndDown() {
        for (fps in listOf(25.0, 30.0, 60.0)) for (x in listOf(-1.2, .4)) for (far in listOf(true, false)) {
            val played = toNear(ReplayPoint(x, .7, 2.6))
            val legs = played.then(ReplayPoint(x-.3, 1.15, 0.0) to .42, ReplayPoint(x-.3, .02, .2) to .5)
            val where = "$fps fps, x $x, far player ${if (far) "seen" else "missing"}"
            val shot = ending(solve(scene(played, fps, far, ending = legs, quiet = 1.0)), played, where)
            assertEquals(FlightEnd.NET, shot.end, where)
            assertNull(shot.clearance, where)
            assertFollows(shot, legs, .6, where)
        }
    }

    @Test fun theReplayDrawsTheLastShotToTheFloorWithoutANetClearance() {
        val played = toNear(ReplayPoint(.4, .7, 2.6))
        val legs = played.then(ReplayPoint(.1, 1.15, 0.0) to .42, ReplayPoint(.1, .02, .2) to .5)
        val s = scene(played, ending = legs, quiet = 1.0)
        val replay = assertNotNull(CourtReplay.fromTracks(s.players[0].track, s.players[1].track, 30.0,
            reconstructReplay(s.raw, simulatedMarks, s.players)))
        assertEquals(played.size+1, replay.shotCount)
        for (leg in legs) {
            val frame = replay.frameAt((leg.start+leg.end)/2)
            assertEquals(replay.shotCount, frame.shot)
            assertNotNull(frame.shuttle)
            assertNull(frame.clearance)
        }
        assertEquals(0, replay.frameAt(legs.last().end+.5).shot)
    }

    @Test fun theFarPlayerHitsTheNet() {
        val played = toFar(ReplayPoint(1.5, 1.6, -5.0))
        val legs = played.then(ReplayPoint(.9, 1.25, 0.0) to .4, ReplayPoint(.9, .02, -.2) to .5)
        for (fps in listOf(25.0, 30.0, 60.0)) {
            val shot = ending(solve(scene(played, fps, ending = legs, quiet = 1.0)), played, "$fps fps")
            assertEquals(FlightEnd.NET, shot.end, "$fps fps")
            // The camera is behind the near court, so depth is less certain at the far end.
            assertFollows(shot, legs, .9, "$fps fps")
        }
    }

    /** From behind the near court a net shot can look like a drive at the near player. That is wrong, but the fall after it is no shot. */
    @Test fun aFallFromTheNetIsNoShot() {
        for (fps in listOf(25.0, 30.0, 60.0)) for (x in listOf(-1.2, .2)) {
            val played = toFar(ReplayPoint(.8, .9, -4.0))
            val legs = played.then(ReplayPoint(x, 1.25, 0.0) to .5, ReplayPoint(x, .02, -.2) to .5)
            val flights = solve(scene(played, fps, ending = legs, quiet = 1.0)).flights
            assertTrue(flights.size <= played.size+1, "$fps fps, x $x: ${flights.map { it.end to it.path.first() }}")
        }
    }

    @Test fun offTheFrameToTheFloorBesideTheCourt() {
        for (fps in listOf(25.0, 30.0, 60.0)) for (x in listOf(-3.6, 3.7)) {
            val played = toNear(ReplayPoint(x*.5, .9, 3.0))
            val legs = played.then(ReplayPoint(x, .02, 4.1) to .45)
            val where = "$fps fps, out at $x"
            val shot = ending(solve(scene(played, fps, ending = legs, quiet = 1.0)), played, where)
            assertEquals(FlightEnd.FLOOR, shot.end, where)
            assertNull(shot.clearance, where)
            assertFollows(shot, legs, .7, where)
        }
    }

    @Test fun shortOfTheNetInCourt() {
        val played = toNear(ReplayPoint(.4, .8, 5.0))
        val legs = played.then(ReplayPoint(-.3, .02, 1.6) to .7)
        val shot = ending(solve(scene(played, ending = legs, quiet = 1.0)), played, "short")
        assertEquals(FlightEnd.FLOOR, shot.end)
        assertFollows(shot, legs, .5, "short")
    }

    @Test fun aReturnIsNeverTakenForTheLastShot() {
        val exchange = rally(
            ReplayPoint(.5, 1.1, 2.2) to 1.6, ReplayPoint(-1.4, 2.5, -5.4) to .6, ReplayPoint(1.2, .8, 4.0) to 1.6,
            ReplayPoint(-.6, 2.4, -5.6) to 1.2, ReplayPoint(.4, .5, 2.6) to 1.6, ReplayPoint(1.5, 2.3, -5.2) to 0.0,
        )
        val s = scene(exchange)
        assertEquals(exchange.size, solve(s).flights.size)
        // Wherever the recording stops, or the shuttle is lost for good. Seven frames apart falls in another part of every flight.
        for (cut in 20 until s.raw.frames.size step 7) {
            val lost = s.raw.copy(frames = s.raw.frames.mapIndexed { i, f -> if (i < cut) f else f.copy(shuttle = null) })
            val short = RawInference(s.raw.header.copy(totalFrames = cut), s.raw.frames.take(cut))
            for (raw in listOf(lost, short)) {
                val flights = solve(Scene(raw, exchange, s.players, s.content)).flights
                assertTrue(flights.all { it.end == FlightEnd.PLAYER }, "cut at ${cut/30.0} s: ${flights.map { it.end to it.path.last() }}")
            }
        }
    }

    /** A winner in the open court, and then whatever [after] does with the shuttle since it landed. */
    private fun winner(after: (Double) -> ReplayPoint?): Pair<List<Shot>, ReplayData> {
        val played = rally(ReplayPoint(.8, 1.0, 5.0) to 1.6, ReplayPoint(-1.0, 2.6, -4.6) to .8, ReplayPoint(2.2, .02, 5.6) to 0.0)
        return played to solve(scene(played, nearFoot = ReplayPoint(-.6, 0.0, 4.4), quiet = 3.0, held = { t -> after(t-played.last().end) }))
    }
    private fun assertNothingAfter(played: List<Shot>, data: ReplayData) {
        assertEquals(played.size, data.flights.size, "${data.flights.map { it.end to it.path.last() }}")
        assertTrue(data.flights.last().path.last().time < played.last().end+.1, "${data.flights.last().path.last()}")
    }
    private fun bounce(t: Double) = when {
        t < 0 -> null
        t < .4 -> ReplayPoint(2.2+.8*t, .02+4.905*t*(.4-t), 5.6+t)
        else -> ReplayPoint(2.52, .02, 6.0)
    }

    @Test fun aBounceAfterLandingIsNoShot() {
        val (played, data) = winner(::bounce)
        assertNothingAfter(played, data)
    }

    @Test fun aShuttlePickedUpAndThrownIsNoShot() {
        val (played, data) = winner { t ->
            val u = t-1.2
            when {
                t < 1.0 -> bounce(t)
                // Scooped up, then tossed to a hand on the same side.
                u < 0 -> ReplayPoint(2.52, .02+4*(u+.2), 6.0)
                u < .9 -> ReplayPoint(2.52-1.8*u, .82+4.905*u*(.9-u), 6.0-1.5*u)
                else -> null
            }
        }
        assertNothingAfter(played, data)
    }
}
