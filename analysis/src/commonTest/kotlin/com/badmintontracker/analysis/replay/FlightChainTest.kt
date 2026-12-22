package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.camera.*
import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.rally.*
import kotlinx.serialization.json.Json
import kotlin.math.*
import kotlin.test.*

/** Whole exchanges, from serve to the last hit. */
class FlightChainTest {
    // Serve, smash, lift, drop, lift.
    private val exchange = rally(
        ReplayPoint(.5, 1.1, 2.2) to 1.6, ReplayPoint(-1.4, 2.5, -5.4) to .6, ReplayPoint(1.2, .8, 4.0) to 1.6,
        ReplayPoint(-.6, 2.4, -5.6) to 1.2, ReplayPoint(.4, .5, 2.6) to 1.6, ReplayPoint(1.5, 2.3, -5.2) to 0.0,
    )

    /** Every shot is found once, starts and ends at its hits, and follows the simulated path in space. */
    private fun assertMatches(scene: Scene, data: ReplayData, metres: Double, hits: Double = .05) {
        val pts = scene.raw.frames.map { it.timestamp }
        fun shown(t: Double) = pts[scene.content.indexOfFirst { it >= t-1e-6 }]
        assertEquals(scene.shots.size, data.flights.size, "flights ${data.flights.map { it.path.first().time to it.path.last().time }}")
        for ((shot, flight) in scene.shots.zip(data.flights)) {
            val (a, b) = flight.path.first() to flight.path.last()
            assertTrue(abs(a.time-shown(shot.start)) <= hits, "starts ${a.time}, hit at ${shown(shot.start)} in ${data.flights.map { it.path.first().time to it.path.last().time }}")
            assertTrue(abs(b.time-shown(shot.end)) <= hits, "ends ${b.time}, hit at ${shown(shot.end)}")
            assertTrue(a.point.z*shot.from.z > 0, "launched from the wrong side: ${a.point}")
            val misses = flight.path.mapNotNull { (time, p) ->
                val t = scene.content[pts.indexOfFirst { abs(it-time) < 1e-6 }.also { assertTrue(it >= 0, "$time is no frame") }]
                if (t in shot.start..shot.end) p.distance(shot.at(t)) else null
            }.sorted()
            assertTrue(misses[misses.size/2] < metres, "median miss ${misses[misses.size/2]} m from ${shot.from}")
        }
    }

    @Test fun followsAnExchangeWithBothPlayers() {
        val s = scene(exchange)
        assertMatches(s, solve(s), .5)
    }

    @Test fun aMissingFarPlayerDoesNotTurnFlightsAroundOrHideThem() {
        val s = scene(exchange, far = false)
        assertMatches(s, solve(s), .9)
    }

    @Test fun joinsAFlightThatLeavesTheTopOfThePicture() {
        val clear = rally(
            ReplayPoint(.8, 1.0, 5.0) to 2.0, ReplayPoint(-1.0, 2.5, -5.6) to 1.2, ReplayPoint(.6, .6, 2.4) to 0.0,
        )
        val s = scene(clear)
        val hidden = s.raw.frames.filter { it.timestamp in clear[0].start..clear[0].end && it.shuttle == null }
        assertTrue(hidden.last().timestamp-hidden.first().timestamp > .5, "the clear must leave the picture")
        assertMatches(s, solve(s), .6)
        // The worker reports the camera for every recording, a tripod included.
        val still = listOf(listOf(1.0,0.0,0.0),listOf(0.0,1.0,0.0),listOf(0.0,0.0,1.0))
        val tripod = s.raw.copy(camera = CameraMotion.of(0.0, List(30) { CameraSample(it*.2, still) }))
        assertMatches(s, Json.decodeFromString(assertNotNull(reconstructReplay(tripod, simulatedMarks, s.players))), .6)
    }

    @Test fun findsAHitHiddenBehindThePlayer() {
        val hit = exchange[1].end
        val s = scene(exchange, seen = { t, p -> p.y >= 0 && abs(t-hit) > .08 })
        val data = solve(s)
        assertEquals(exchange.size, data.flights.size)
        for ((shot, f) in exchange.zip(data.flights)) assertTrue(f.path.first().point.z*shot.from.z > 0)
    }

    @Test fun aWinnerLandsWithNobodyNear() {
        val winner = rally(ReplayPoint(.8, 1.0, 5.0) to 1.6, ReplayPoint(-1.0, 2.6, -4.6) to .8, ReplayPoint(2.2, .02, 5.6) to 0.0)
        // The near player never gets within reach of the landing.
        val s = scene(winner, nearFoot = ReplayPoint(-.6, 0.0, 4.4))
        val landing = assertNotNull(solve(s).flights.lastOrNull()).path.last().point
        assertTrue(landing.y < .3 && hypot(landing.x-2.2, landing.z-5.6) < .7, "$landing")
    }

    @Test fun aSmashAtTheCameraStartsWhereAPlayerCanReachIt() {
        // The shuttle keeps falling in the picture, first from the lift and then from the smash.
        for (seconds in listOf(.45, .55, .7)) for (x in listOf(.2, 1.4)) for (fps in listOf(25.0, 30.0, 60.0)) {
            val smash = rally(
                ReplayPoint(x, .6, 3.2) to 1.6, ReplayPoint(x, 2.8, -4.4) to seconds,
                ReplayPoint(x*.8, .9, 3.8) to 1.6, ReplayPoint(x, 2.3, -5.4) to 0.0,
            )
            val s = scene(smash, fps = fps)
            val data = solve(s)
            val where = "smash of $seconds s at x $x, $fps fps"
            assertEquals(3, data.flights.size, where)
            val hit = data.flights[1].path.first()
            assertTrue(abs(hit.time-smash[1].start) < .07, "$where: hit at ${smash[1].start}, found $hit")
            assertTrue(hit.point.y < 3.3, "$where: $hit")
        }
    }

    @Test fun droppingTheShuttleToServeIsNotAFlight() {
        val serve = rally(ReplayPoint(-.2, .7, -4.6) to 1.8, ReplayPoint(.6, 2.4, 5.2) to 1.1, ReplayPoint(-.5, .8, -3.0) to 0.0)
        // Lets go of the shuttle .42 s before hitting it.
        val s = scene(serve, held = { t ->
            val fall = t-(serve[0].start-.42)
            if (t < serve[0].start && fall >= 0) ReplayPoint(-.2, .7+4.905*(.42*.42-fall*fall), -4.6) else null
        })
        assertMatches(s, solve(s), .6)
        // The same without the serve itself, which can leave the picture for good.
        val alone = s.raw.copy(frames = s.raw.frames.map { if (it.timestamp > serve[0].start+.02) it.copy(shuttle = null) else it })
        assertEquals(emptyList(), solve(Scene(alone, serve, s.players, s.content)).flights)
    }

    @Test fun aFewMidAirFramesNeverShowAShotBackwards() {
        // A low serve seen only between the server's body and the receiver's shirt.
        val serve = rally(ReplayPoint(-.3, 1.0, 2.2) to .8, ReplayPoint(-.8, 1.3, -2.6) to 1.5, ReplayPoint(.4, 2.2, 5.0) to 0.0)
        val s = scene(serve, seen = { t, p -> p.y >= 0 && (t > serve[1].start || t-serve[0].start in .13.. .43) })
        for (flight in solve(s).flights) {
            val shot = serve.last { it.start <= flight.path[flight.path.size/2].time }
            assertTrue(flight.path.first().point.z*shot.from.z > 0, "${flight.path.first()}")
        }
    }

    @Test fun repeatedPicturesDoNotBendTheFlight() {
        // 25 pictures a second in a 30 fps file: every sixth frame repeats the fifth.
        fun content(i: Int): Double { val k = i - i/6; return (if (i%6 == 5) k-1 else k)/25.0 }
        val s = scene(exchange, content = ::content)
        assertTrue(s.content.zipWithNext().count { (a, b) -> a == b } > 20)
        val data = solve(s)
        assertEquals(s.raw.frames.map { it.timestamp }, data.times.toList())
        assertMatches(s, data, .5, hits = .07)
    }

    @Test fun theVideoMarkerStaysWhileAPictureIsRepeated() {
        fun content(i: Int): Double { val k = i - i/6; return (if (i%6 == 5) k-1 else k)/25.0 }
        val s = scene(exchange, content = ::content)
        val last = s.raw.frames.lastIndex
        val clip = ClipWindow(Rally(1, 0, last, 0.0, last/30.0, last/30.0), 0.0, last/30.0)
        val cloud = s.raw.copy(header = s.raw.header.copy(modelVersion = "cloud:pose:1:shuttle-v1"))
        val data = Json.decodeFromString<ReplayData>(assertNotNull(reconstructReplay(cloud, simulatedMarks, s.players, listOf(clip))))
        val marked = data.marks.associateBy { it.index }
        val copies = s.content.indices.filter { it > 0 && s.content[it] == s.content[it-1] && it-1 in marked }
        assertTrue(copies.size > 10, "${copies.size} copies of ${data.marks.size} marks, rallies ${data.rallies}")
        for (i in copies) assertEquals(marked.getValue(i-1).let { it.x to it.y }, marked[i]?.let { it.x to it.y })
    }
}
