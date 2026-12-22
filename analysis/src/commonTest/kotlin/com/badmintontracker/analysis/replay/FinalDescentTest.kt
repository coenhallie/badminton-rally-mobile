package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import com.badmintontracker.analysis.geometry.CourtKeypoints
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.raw.*
import kotlin.test.*

class FinalDescentTest {
    private val view = assertNotNull(ReplayCamera.calibrate(CourtKeypoints(
        Point(616.0,581.0), Point(1009.9,579.8), Point(1873.3,897.3), Point(303.2,1041.8),
        Point(563.4,658.5), Point(1191.8,646.7), Point(585.0,626.6), Point(1119.3,620.1),
        Point(531.2,705.9), Point(1294.2,684.4), Point(867.6,623.1), Point(944.7,694.2),
    ), 1920, 1080))

    // Rounded stabilized 30 Hz measurements. The first two missing frames are
    // behind the receiver. The high clear briefly disappears against the lights.
    private val frames = """
        1077,549 - - 1109,482 1126,447 1145,413 1162,379 1178,347 1194,317 1209,290
        1225,264 1239,240 1259,212 - - - 1319,130 1331,119 1344,103 1360,90
        1373,80 1388,68 1400,62 1414,53 1429,49 1442,45 1455,43 1467,44 1481,45 1491,48
        1507,52 - - 1545,84 1557,97 1569,114 1580,135 1592,154 1604,177 1615,203
        1625,230 1631,254 1646,297 1655,327 1665,364 1674,401 1682,438 1690,479 1697,525 1704,566
        1709,609 1716,657 1722,705 1728,756
    """.trim().split(Regex("\\s+")).mapIndexed { i, pair ->
        val shuttle = if (pair == "-") null else {
            val (x,y) = pair.split(',').map { it.toFloat() }
            RawShuttle(x, y, 1f, true)
        }
        RawFrame(i + 441, 1 + i / 30.0, shuttle, emptyList(), emptyList())
    }
    private val raw = RawInference(RawHeader(2, 30.0, frames.size, 1920, 1080, "test"), frames)
    private val players = CourtSide.entries.map { side ->
        val far = side == CourtSide.FAR
        val feet = frames.mapIndexed { i, f ->
            PlayerSample(f.frame, if (far) Point(4.93, 3.01) else Point(4.15, 9.26 + .07 * i))
        }
        val poses = frames.map { f ->
            PlayerPose(f.frame, f.timestamp, List(17) { Point(1025.0,548.0) },
                List(17) { if (it == 9 && far) .9f else 0f })
        }
        PlayerSelection(side, PlayerTrack(feet, feet.size, emptyMap()), poses)
    }
    private val hit = TimedPoint(1.0, ReplayPoint(2.757,.762,-2.693))
    private val contact = RacketContact(hit.time, hit.point, ContactArm.RIGHT, ContactReach.LEFT)
    private val flights = listOf(
        Flight(listOf(TimedPoint(.0, ReplayPoint(2.0,.7,2.9)), hit), 1.6, .5),
        Flight(listOf(hit, TimedPoint(frames[12].timestamp, ReplayPoint(1.34,3.33,4.25))), 4.4, 1.0),
    )
    private fun review(last: Int) = ReplayRally(.0, frames[last].timestamp, .0,
        RallyAction(.0, frames[last].timestamp), listOf(contact))

    @Test fun theClearEndsAtTheLastMeasuredDescentInsideTheReview() {
        for (i in listOf(39, 49)) {
            val result = view.recoverFinalDescent(raw, players, flights, listOf(review(i)))
            assertEquals(2, result.size)
            assertSame(flights.first(), result.first())
            val clear = result.last()
            assertTrue(clear.recovered)
            assertEquals(hit, clear.path.first())
            assertEquals(frames[i].timestamp, clear.path.last().time)
            assertTrue(clear.path.last().point.z > 5)
            assertTrue(clear.path.maxOf { it.point.y } > 4)
            assertEquals(frames.take(i+1).filter { it.shuttle != null }.map { it.timestamp }, clear.path.map { it.time })
        }
    }

    @Test fun ambiguousFloorDepthDoesNotEraseTheSupportedPartOfTheClear() {
        val result = view.recoverFinalDescent(raw, players, flights, listOf(review(53)))
        val last = result.last()
        assertTrue(last.recovered)
        assertTrue(last.path.last().time in frames[47].timestamp..frames[53].timestamp)
        assertTrue(last.path.all { sample -> frames.any { it.timestamp == sample.time && it.shuttle != null } })
    }

    @Test fun noExtensionAcrossCameraLossLongGapsOrAnotherShuttle() {
        val id = listOf(listOf(1.0,.0,.0), listOf(.0,1.0,.0), listOf(.0,.0,1.0))
        val motion = CameraMotion(1.0, frames.mapIndexed { i,f ->
            CameraSample(f.timestamp, if (i == 14) listOf(id[0], id[0], id[2]) else id)
        })
        val lost = raw.copy(frames = frames.mapIndexed { i,f -> if (i in 18..24) f.copy(shuttle = null) else f })
        val wrong = raw.copy(frames = frames.mapIndexed { i,f ->
            if (i == 35) f.copy(shuttle = RawShuttle(1300f, 300f, 1f, true)) else f
        })
        for (r in listOf(raw.copy(camera = motion), lost, wrong)) {
            assertEquals(flights, view.recoverFinalDescent(r, players, flights, listOf(review(39))))
        }
    }

    @Test fun noExtensionWithoutKnownHitterAndACompletedTurn() {
        val rally = review(39)
        for (r in listOf(review(26), rally.copy(contacts = emptyList()),
            rally.copy(videoContacts = listOf(VideoContactWindow(1.5,1.6,1.7,true))))) {
            assertEquals(flights, view.recoverFinalDescent(raw, players, flights, listOf(r)))
        }
        assertEquals(flights, view.recoverFinalDescent(raw, players.take(1), flights, listOf(rally)))
        val sameEnd = players.map { player ->
            if (player.side == CourtSide.FAR) player else player.copy(
                track = player.track.copy(samples = player.track.samples.map {
                    it.copy(courtPosition = Point(4.15, 3.0))
                }),
            )
        }
        assertEquals(flights, view.recoverFinalDescent(raw, sameEnd, flights, listOf(rally)))
        val noReceiver = players.map { player ->
            if (player.side == CourtSide.FAR) player else player.copy(
                track = player.track.copy(samples = emptyList()), poses = emptyList(),
            )
        }
        assertEquals(flights, view.recoverFinalDescent(raw, noReceiver, flights, listOf(rally)))
        val lostPlayers = players.map { player ->
            player.copy(track = player.track.copy(samples = player.track.samples.take(20)), poses = player.poses.take(20))
        }
        assertEquals(flights, view.recoverFinalDescent(raw, lostPlayers, flights, listOf(rally)))
    }
}
