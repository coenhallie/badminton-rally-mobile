package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.CourtKeypoints
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.raw.*
import kotlin.test.*

/** Endings recorded on phones that the solver once rejected as a whole. */
class RecordedEndingTest {
    // Rounded, camera-stabilized pixel observations from the two arena endings.
    private val marks = CourtKeypoints(
        Point(727.2,566.0), Point(1353.2,557.1), Point(1658.0,816.2), Point(356.1,829.3),
        Point(606.3,651.8), Point(1451.7,640.9), Point(650.0,620.8), Point(1416.0,610.6),
        Point(552.6,689.9), Point(1495.8,678.3), Point(1030.7,615.7), Point(1020.6,684.1),
    )
    private val camera = assertNotNull(ReplayCamera.calibrate(marks, 1920, 1080))
    private fun trace(pixels: String, missing: Int, players: List<ReplayPoint>) =
        pixels.trim().split(Regex("\\s+")).mapIndexed { i, pair ->
            val (x,y) = pair.split(',').map { it.toDouble() }
            Observation((if (i >= missing) i+1 else i) / 30.0, Point(x,y), 1.0, players, emptyList())
        }

    private val bounce = trace("""
        938,550 964,431 995,399 1020,365 1043,334 1064,309 1086,287 1104,268 1125,250
        1143,234 1159,223 1177,208 1195,199 1210,192 1228,187 1242,184 1258,182 1274,181
        1286,184 1301,188 1315,192 1329,200 1342,210 1355,221 1367,234 1379,249 1390,264
        1402,282 1413,302 1423,324 1433,346 1443,370 1453,395 1460,419 1470,447 1479,476
        1487,506 1495,540 1502,572 1511,607 1517,639 1525,675 1537,751 1541,774 1543,761
    """, 42, listOf(ReplayPoint(-1.3,0.0,-3.9), ReplayPoint(1.5,0.0,4.8)))

    private val overhead = trace("""
        725,573 758,521 809,448 844,401 873,363 898,330 920,304 941,280 960,260
        978,243 996,228 1011,215 1023,207 1037,200 1049,193 1060,189 1072,186 1083,186
        1094,186 1103,187 1112,190 1123,193 1132,197 1149,211 1157,218 1166,228
        1173,237 1182,249 1188,260 1196,272 1202,285 1210,299 1222,317 1237,331
        1248,346 1260,359 1269,372 1277,384 1284,400 1292,415 1299,432 1305,450
        1312,466 1316,484 1323,508 1329,523
    """, 23, listOf(ReplayPoint(1.3,0.0,-7.2), ReplayPoint(-1.0,0.0,1.4))).mapIndexed { i,o ->
        when {
            i == 32 -> o.copy(wrists = listOf(ObservedWrist(Point(1221.0,337.0),o.players.first())))
            i > 32 -> o.copy(players = listOf(ReplayPoint(1.0,0.0,3.8)))
            else -> o
        }
    }

    /** Two flights, cut within two frames of [hit] and sharing a contact on the hitter's side. */
    private fun assertReturned(run: List<Observation>, hit: Int, flights: List<Flight>, hitterSide: Int) {
        assertEquals(2, flights.size)
        val (a, b) = flights[0].path.last() to flights[1].path.first()
        assertTrue(kotlin.math.abs(a.time-run[hit].time) < .08, "cut at ${a.time}, hit at ${run[hit].time}")
        assertTrue(a.point.distance(b.point) <= .45)
        assertTrue(a.point.z*hitterSide > 0 && flights[0].path.first().point.z*hitterSide < 0 &&
            flights[1].path.last().point.z*hitterSide < 0)
    }

    @Test fun aFloorReversalEndsTheIncomingPath() {
        val flight = camera.chain(bounce).single()
        assertTrue(bounce.last().time-flight.path.last().time < .08)
        assertTrue(flight.path.last().point.y in 0.0.. .3, "${flight.path.last()}")
        assertTrue(flight.path.first().point.z < 0 && flight.path.last().point.z > 0)
    }

    @Test fun aSubtleOverheadReturnIsCutAtTheHit() = assertReturned(overhead, 32, camera.chain(overhead), -1)

    @Test fun aShorterPlayersOverheadReturnIsCutAtTheHit() {
        // Rounded source measurements from frames 915–968. The hit is at
        // frame 954, with the shuttle at 2.01 m at the player's depth.
        val court = CourtKeypoints(
            Point(620.0,580.0), Point(1006.0,579.0), Point(1866.0,896.0), Point(311.0,1040.0),
            Point(566.0,658.0), Point(1194.0,646.0), Point(536.0,705.0), Point(1292.0,686.0),
            Point(592.0,626.0), Point(1119.0,620.0), Point(939.0,695.0), Point(854.0,623.0),
        )
        val view = assertNotNull(ReplayCamera.calibrate(court, 1920, 1080))
        val far = ReplayPoint(-1.09, 0.0, -6.36)
        val run = trace("""
            707,641 697,604 697,551 699,507 697,464 693,434 691,408 689,381 686,363
            685,350 685,338 684,329 683,321 683,314 682,309 682,306 682,303 682,302
            682,301 682,301 681,302 681,305 681,308 681,311 682,316 683,321 683,326
            684,332 684,339 684,347 685,355 687,365 688,374 688,383 689,393 691,403
            692,415 692,426 692,437 691,449 688,454 684,461 682,468 677,475 675,484
            670,496 667,505 663,518 659,532 655,548 651,564 646,582 641,602 638,628
        """, Int.MAX_VALUE, listOf(ReplayPoint(-.41, 0.0, 3.96), far))
        val seen = run.mapIndexed { i, sample ->
            if (i == 0) sample.copy(players = listOf(ReplayPoint(-.75, 0.0, 2.78), far)) else sample
        }
        assertReturned(run, 39, view.chain(seen), -1)
    }

    private val club = CourtKeypoints(
        Point(616.0,581.0), Point(1009.9,579.8), Point(1873.3,897.3), Point(303.2,1041.8),
        Point(563.4,658.5), Point(1191.8,646.7), Point(585.0,626.6), Point(1119.3,620.1),
        Point(531.2,705.9), Point(1294.2,684.4), Point(867.6,623.1), Point(944.7,694.2),
    )
    /** The last clear of a rally in the club. The lights hide it for a moment. */
    private val clear = """
        1077,549 - - 1109,482 1126,447 1145,413 1162,379 1178,347 1194,317 1209,290
        1225,264 1239,240 1259,212 - - - 1319,130 1331,119 1344,103 1360,90
        1373,80 1388,68 1400,62 1414,53 1429,49 1442,45 1455,43 1467,44 1481,45 1491,48
        1507,52 - - 1545,84 1557,97 1569,114 1580,135 1592,154 1604,177 1615,203
        1625,230 1631,254 1646,297 1655,327 1665,364 1674,401 1682,438 1690,479 1697,525 1704,566
        1709,609 1716,657 1722,705 1728,756
    """.trim().split(Regex("\\s+")).map { pair -> pair.takeIf { it != "-" }?.split(',')?.let { (x,y) -> Point(x.toDouble(),y.toDouble()) } }

    /** The flights of the last clear, followed by [more]. The hands of the players are seen at [wrists] m. */
    private fun clearFlights(more: List<Point> = emptyList(), wrists: Double? = null): List<Flight> {
        val view = assertNotNull(ReplayCamera.calibrate(club, 1920, 1080))
        val frames = (clear+more).mapIndexed { i, at ->
            RawFrame(i+1, i/30.0, at?.let { RawShuttle(it.x.toFloat(), it.y.toFloat(), 1f, true) }, emptyList(), emptyList())
        }
        val players = CourtSide.entries.map { side ->
            val feet = frames.mapIndexed { i, f ->
                PlayerSample(f.frame, if (side == CourtSide.FAR) Point(4.93, 3.01) else Point(4.15, 9.26+.07*minOf(i,clear.size-1)))
            }
            val poses = if (wrists == null) emptyList() else feet.mapIndexed { i, foot ->
                val joints = List(17) { joint ->
                    val x = foot.courtPosition.x-3.05+when (joint) { 9 -> -.35; 10 -> .35; else -> 0.0 }
                    assertNotNull(view.project(ReplayPoint(x, wrists, foot.courtPosition.y-6.7)))
                }
                PlayerPose(foot.frame, frames[i].timestamp, joints, List(17) { if (it == 9 || it == 10) .9f else 0f })
            }
            PlayerSelection(side, PlayerTrack(feet, feet.size, emptyMap()), poses)
        }
        return view.flights(RawInference(RawHeader(2, 30.0, frames.size, 1920, 1080, "test"), frames), players)
    }

    @Test fun aLastClearIsFollowedPastItsTopWhenTheLightsHideItForAMoment() {
        val path = clearFlights().single().path
        assertTrue(path.first().time < .15 && path.first().point.z < 0, "${path.first()}")
        assertTrue(path.last().point.z > 5, "${path.last()}")
        val top = path.maxBy { it.point.y }
        assertTrue(top.point.y > 4 && path.last().time-top.time > .4, "$top to ${path.last()}")
    }

    /** The settled flight ends 12 frames before the last of [clear]. What is left of it is no shot, wherever the hands are. */
    @Test fun aLastClearThatComesDownWasNotHitAgain() {
        val last = assertNotNull(clear.last())
        for ((frames, wrists) in listOf(0 to null, 3 to null, 3 to 1.6, 3 to 2.2)) {
            val fall = List(frames) { Point(last.x+6*(it+1), last.y+50*(it+1)) }
            val flights = clearFlights(fall+List(40) { Point(last.x+6*frames+it%3-1, last.y+50*frames+it%2) }, wrists)
            assertEquals(1, flights.size, "down $frames frames later, wrists at $wrists: ${flights.map { it.end to it.path.first() }}")
        }
    }

    @Test fun aFewFramesBeforeALandingAreNotAFlight() {
        assertTrue(camera.chain(bounce.takeLast(5)).isEmpty())
    }
}
