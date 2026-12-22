package com.badmintontracker.analysis.replay

import kotlin.math.*
import kotlin.test.*

/** What follows a settled flight, simulated from a known truth. Every rule in LastShot.kt has a case here that fails without it. */
class LastShotRulesTest {
    private val camera = assertNotNull(ReplayCamera.calibrate(simulatedMarks, 1920, 1080))

    private fun seen(scene: Scene): List<Observation> = camera.runs(scene.raw, scene.players).first()
    private fun List<Observation>.during(shot: Shot, cut: Double = 0.0) = filter { it.time in shot.start-1e-9..shot.end-cut+1e-9 }
    private fun shotAfter(settled: Flight, run: List<Observation>): Flight? =
        camera.withLastShots(listOf(run to listOf(settled))).getOrNull(1)
    /** What the last shot after the first flight of [scene] ends in, when that flight is settled up to [cut] s before its end. */
    private fun assertEnds(end: FlightEnd?, cut: Double = 0.0, scene: (Double) -> Scene) {
        for (fps in listOf(30.0, 60.0)) {
            val s = scene(fps)
            val run = seen(s)
            val settled = Flight(run.during(s.shots.first(), cut).map { TimedPoint(it.time, s.shots.first().at(it.time)) }, 1.0, .5)
            val shot = shotAfter(settled, run)
            assertEquals(end, shot?.end, "$fps fps, from ${shot?.path?.first()} to ${shot?.path?.last()}")
        }
    }

    /** Nobody touches it: it lands, hops for [hop] s and slides on at [slide] m/s until it has lost its speed. */
    private fun landing(
        from: ReplayPoint, seconds: Double, land: ReplayPoint, hop: Double, slide: Double, foot: ReplayPoint? = null,
    ) = { fps: Double ->
        val played = rally(from to seconds, land to 0.0)
        scene(played, fps, nearFoot = foot, quiet = 1.5, wrists = true, held = { t ->
            val u = t-played.last().end
            val far = slide*(1-exp(-3*min(u, .8)))/3
            if (u < 0) null else ReplayPoint(land.x, land.y+if (u < hop) 4.905*u*(hop-u) else 0.0, land.z+far*sign(land.z))
        })
    }
    /** The other player gets it back over the net and it is returned again, or lost after [seen] of the way there. */
    private fun returned(
        from: ReplayPoint, seconds: Double, at: ReplayPoint, back: Double, to: ReplayPoint, seen: Double = 9.0, wrists: Boolean = true,
    ) = { fps: Double ->
        val played = rally(from to seconds, at to back, to to 1.0, ReplayPoint(0.0, 1.0, at.z) to 0.0)
        scene(played, fps, wrists = wrists, seen = { t, p -> p.y >= 0 && t <= played[1].start+seen*back })
    }
    /** Nobody plays it after it came to [at]. */
    private fun missed(from: ReplayPoint, seconds: Double, at: ReplayPoint, vararg legs: Pair<ReplayPoint, Double>) = { fps: Double ->
        val played = rally(from to seconds, at to 0.0)
        scene(played, fps, ending = played.then(*legs), quiet = 1.0, wrists = true)
    }

    @Test fun aRealLastShotIsFoundLikeThis() {
        assertEnds(FlightEnd.NET, scene = missed(ReplayPoint(-.6, 2.4, -5.6), 1.2, ReplayPoint(.4, .7, 2.6),
            ReplayPoint(.1, 1.15, 0.0) to .42, ReplayPoint(.1, .02, .2) to .5))
        assertEnds(FlightEnd.FLOOR, scene = missed(ReplayPoint(-.6, 2.4, -5.6), 1.2, ReplayPoint(.4, .7, 2.6),
            ReplayPoint(1.2, .02, 3.6) to .5))
    }

    @Test fun aFlightThatWasSettledTooShortJustLands() {
        assertEnds(null, .2, landing(ReplayPoint(.6, 2.0, 3.8), 1.0, ReplayPoint(-1.4, .02, -5.4), .2, 1.9))
        assertEnds(null, .3, landing(ReplayPoint(-1.7, 1.6, 5.6), 1.0, ReplayPoint(-.1, .02, -4.4), .3, 1.7))
    }

    @Test fun whatStartsOnTheFloorIsABounce() =
        assertEnds(null, .3, landing(ReplayPoint(-2.0, 1.6, -5.1), 1.3, ReplayPoint(.4, .02, 3.2), .4, .7))

    @Test fun aShotStartsWhereTheFlightEnded() {
        assertEnds(null, .2, landing(ReplayPoint(1.8, 2.2, -5.3), .6, ReplayPoint(1.4, .02, 3.5), .2, 2.4, ReplayPoint(.6, 0.0, 4.0)))
        assertEnds(null, .3, landing(ReplayPoint(.4, 2.3, -3.9), .9, ReplayPoint(.3, .02, 4.1), .4, 1.4, ReplayPoint(-.3, 0.0, 4.9)))
    }

    @Test fun aHighBounceFarFromAnyRacketIsNoShot() {
        assertEnds(null, scene = landing(ReplayPoint(1.0, 2.4, -3.3), .6, ReplayPoint(-.3, .02, 4.0), .55, 1.4, ReplayPoint(2.2, 0.0, 4.8)))
        assertEnds(null, scene = landing(ReplayPoint(1.8, 2.2, -3.1), .7, ReplayPoint(1.1, .02, 5.4), .55, .3, ReplayPoint(-1.8, 0.0, 6.0)))
    }

    @Test fun aShuttleHeldInTheAirAndDroppedWasNotHit() {
        for ((from, at) in listOf(
            ReplayPoint(.6, 2.0, 3.8) to ReplayPoint(1.9, 1.7, -4.0),
            ReplayPoint(-1.5, 1.4, 3.4) to ReplayPoint(1.9, 1.5, -2.2),
        )) {
            assertEnds(null) { fps ->
                val played = rally(from to 1.0, at to 0.0)
                scene(played, fps, quiet = 1.5, wrists = true, held = { t ->
                    val u = t-played.last().end
                    if (u < 0) null else ReplayPoint(at.x, max(.02, at.y-4.5*max(0.0, u-.5).pow(2)), at.z)
                })
            }
        }
    }

    @Test fun aShuttleThatIsPickedUpAndThrownWasNotHit() = assertEnds(null) { fps ->
        val land = ReplayPoint(1.0, .02, 4.0)
        val played = rally(ReplayPoint(-1.0, 2.6, -4.6) to 1.2, land to 0.0)
        val picked = played.last().end+.4
        val thrown = Shot(ReplayPoint(1.0, 1.0, 4.0), ReplayPoint(-.5, .02, 1.5), picked+.2, .8)
        scene(played, fps, nearFoot = ReplayPoint(1.2, 0.0, 4.2), quiet = 2.5, wrists = true, held = { t ->
            when {
                t < played.last().end -> null
                t < picked -> land
                t < thrown.start -> land.copy(y = .02+.98*(t-picked)/.2)
                else -> thrown.at(min(t, thrown.end))
            }
        })
    }

    @Test fun aShotIsOnlyTheLastWhenNoFlightFollowsIt() {
        val played = rally(ReplayPoint(-.6, 2.4, -5.6) to 1.2, ReplayPoint(.4, .7, 2.6) to 0.0)
        val floor = played.then(ReplayPoint(1.2, .02, 3.6) to .5)
        val run = seen(scene(played, ending = floor, quiet = 1.0, wrists = true))
        val settled = Flight(run.during(played.last()).map { TimedPoint(it.time, played.last().at(it.time)) }, 1.0, .5)
        for ((pause, shots) in listOf(2.0 to 2, 4.0 to 3)) {
            val next = settled.copy(path = settled.path.map { it.copy(time = it.time+played.last().seconds+pause) })
            val found = camera.withLastShots(listOf(run to listOf(settled), emptyList<Observation>() to listOf(next)))
            assertEquals(shots, found.size, "$pause s later")
        }
    }

    @Test fun whatRisesAgainAfterTheLandingWasReturned() {
        assertEnds(null, scene = returned(ReplayPoint(-1.4, 2.2, 4.6), 1.2, ReplayPoint(1.7, .5, -1.4), .6, ReplayPoint(.1, 1.2, 1.8),
            wrists = false))
        assertEnds(null, scene = returned(ReplayPoint(-.6, 1.9, 4.6), 1.2, ReplayPoint(-1.2, 1.8, -2.3), 1.1, ReplayPoint(-.9, .5, 3.6),
            wrists = false))
    }

    @Test fun whatGoesOnForMetresAfterTheLandingWasReturned() {
        assertEnds(null, scene = returned(ReplayPoint(-.9, 1.0, -5.5), .9, ReplayPoint(1.1, 1.1, 1.1), 1.2, ReplayPoint(-.3, .5, -4.4),
            wrists = false))
        assertEnds(null, scene = returned(ReplayPoint(-1.7, 1.6, 5.6), 1.0, ReplayPoint(.8, 1.9, -2.1), 1.4, ReplayPoint(1.0, 2.0, 4.8),
            wrists = false))
    }

    /** A hand at the waist hides the same spot in the picture as the floor behind the player. */
    @Test fun aShuttleThatComesDownIntoAHandIsCaught() {
        assertEnds(null, scene = missed(ReplayPoint(.6, 2.0, 3.8), 1.0, ReplayPoint(1.1, 2.2, -4.4), ReplayPoint(1.2, 1.0, -4.7) to .5))
        assertEnds(null, scene = missed(ReplayPoint(-.9, 1.0, -5.5), .9, ReplayPoint(0.0, 2.2, 4.2), ReplayPoint(.1, 1.0, 4.5) to .4))
    }

    @Test fun aReturnThatIsLostAboveTheOtherPlayerIsNoLanding() {
        assertEnds(null, scene = returned(ReplayPoint(1.5, 2.3, 5.8), 1.2, ReplayPoint(1.6, 1.6, -3.1), .6, ReplayPoint(1.4, 2.1, 5.1), 1.0))
        assertEnds(null, scene = returned(ReplayPoint(.7, 2.4, 3.7), 1.2, ReplayPoint(-1.4, .5, -4.6), .9, ReplayPoint(-1.8, .8, 4.8), .9))
    }

    @Test fun aReturnThatIsLostHalfwayIsNoLanding() =
        assertEnds(null, scene = returned(ReplayPoint(0.0, 2.3, 4.9), 1.3, ReplayPoint(.7, 1.7, -4.2), .7, ReplayPoint(-1.9, 1.2, 5.8), .5))

    @Test fun aNetShotThatTumblesOverTheTapeWasNotStopped() {
        assertEnds(FlightEnd.FLOOR, scene = missed(ReplayPoint(.6, 2.0, 3.8), 1.0, ReplayPoint(0.0, .9, -1.2),
            ReplayPoint(.1, 1.7, 0.0) to .5, ReplayPoint(.1, .02, .9) to .6))
        assertEnds(FlightEnd.FLOOR, scene = missed(ReplayPoint(-.6, 1.9, 4.6), 1.2, ReplayPoint(.1, .7, -1.5),
            ReplayPoint(-.2, 1.65, 0.0) to .5, ReplayPoint(-.2, .02, .1) to .6))
    }

    @Test fun whatFallsFromTheNetFallsOnTheSideOfTheHitter() {
        assertEnds(FlightEnd.FLOOR, scene = missed(ReplayPoint(1.8, 1.9, 3.2), 1.3, ReplayPoint(-.5, .8, -1.2),
            ReplayPoint(-.7, 1.75, 0.0) to .5, ReplayPoint(-.7, .02, .5) to .6))
        assertEnds(FlightEnd.FLOOR, scene = missed(ReplayPoint(-1.7, 2.5, -4.5), .7, ReplayPoint(.1, .9, 2.2),
            ReplayPoint(0.0, 1.6, 0.0) to .5, ReplayPoint(0.0, .02, -.8) to .6))
    }

    /** Seen from behind the near court, a shot into the net can be settled as one that reached the near player. */
    @Test fun whatOnlyFallsFromTheNetWasNotHitAgain() {
        val one = rally(ReplayPoint(.2, 2.0, 3.4) to 1.1, ReplayPoint(.7, 1.4, -4.3) to 0.0)
        val other = rally(ReplayPoint(-.9, 2.1, 3.0) to 1.1, ReplayPoint(1.5, 1.7, -2.8) to 0.0)
        for ((played, stop) in listOf(
            one to one.then(ReplayPoint(.9, 1.25, 0.0) to .4, ReplayPoint(.9, .02, -.1) to .5),
            other to other.then(ReplayPoint(-.3, 1.15, 0.0) to .6, ReplayPoint(-.3, .02, -.2) to .5),
        )) for (fps in listOf(30.0, 60.0)) {
            val run = seen(scene(played, fps, ending = stop, quiet = 1.0, wrists = true))
            val settled = camera.fits(run.during(stop.first())).first { it.side == -1 }.flight
            assertTrue(settled.path.last().point.z > 0, "$fps fps")
            assertNull(shotAfter(settled, run), "$fps fps")
        }
    }

    @Test fun onlyAPointInTheMeshIsWhereTheNetStoppedIt() {
        for (y in listOf(0.0, .5, 1.3)) assertTrue(ReplayPoint(.5, y, .1).isAtNet(), "$y m")
        // At the tape, over it, and on the floor in front of the net.
        for (y in listOf(1.5, 1.8, -.5)) assertFalse(ReplayPoint(.5, y, 0.0).isAtNet(), "$y m")
        assertFalse(ReplayPoint(.5, 1.0, .5).isAtNet())
    }

    /** Every frame in which it may still come down is tried as the landing. A shuttle left lying in view must not add any. */
    @Test fun aShuttleThatWasLeftLyingIsNotTriedForSeconds() {
        val played = rally(ReplayPoint(-1.0, 2.6, -4.6) to 1.2, ReplayPoint(2.2, .02, 4.6) to 0.0)
        val landed = played.last().end
        for (fps in listOf(30.0, 60.0)) {
            val run = seen(scene(played, fps, quiet = 3.5, held = { t -> played.last().to.takeIf { t > landed } }))
            assertTrue(run.last().time > landed+3)
            val tried = camera.moving(run, landed-.4)
            assertEquals(run.count { it.time in landed-.4..landed }, tried.count { run[it].time <= landed }, "$fps fps")
            assertTrue(run[tried.last()].time < landed+.35, "$fps fps: ${run[tried.last()].time-landed} s after it came down")
        }
    }

    @Test fun whatFliesOnAtSpeedWasNotStoppedByTheNet() {
        assertEnds(FlightEnd.FLOOR, scene = missed(ReplayPoint(-1.7, 1.1, -4.6), 1.0, ReplayPoint(.8, .7, 1.7), ReplayPoint(1.4, .02, 2.8) to .3))
        assertEnds(FlightEnd.FLOOR, scene = missed(ReplayPoint(-1.2, 2.4, 4.4), 1.1, ReplayPoint(1.4, 1.7, -4.2), ReplayPoint(-3.1, .02, -3.5) to .5))
    }
}
