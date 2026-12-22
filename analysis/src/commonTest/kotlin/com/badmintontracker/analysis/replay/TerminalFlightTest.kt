package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.CourtKeypoints
import com.badmintontracker.analysis.geometry.Point
import kotlin.test.*

class TerminalFlightTest {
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

    @Test fun aFloorReversalEndsTheIncomingPathBeforeTheBounce() {
        val flight = camera.recoverTerminal(bounce).single()
        assertEquals(bounce[bounce.lastIndex-1].time, flight.path.last().time)
        assertTrue(flight.path.last().point.y in 0.0.. .25)
        assertTrue(flight.path.first().point.z < 0 && flight.path.last().point.z > 0)
        assertTrue(camera.recoverTerminal(bounce.dropLast(1)).isEmpty())
    }

    @Test fun aSubtleOverheadReturnNeedsTwoCrossingsAndACommonContact() {
        val (incoming, reply) = camera.recoverTerminal(overhead)
        val a = incoming.path.last()
        val b = reply.path.first()
        assertEquals(overhead[32].time, a.time)
        assertEquals(a.time, b.time)
        assertTrue(a.point.distance(b.point) <= .45)
        assertTrue(incoming.path.first().point.z > 0 && a.point.z < 0 && reply.path.last().point.z > 0)
        assertTrue(overhead.all { it.contact == null })
    }

    @Test fun aShorterPlayersRaisedWristMustAlignWithTheOverheadReturn() {
        // Rounded source measurements from frames 915–968. The wrist at frame 954
        // is about 1.38 m high, with the shuttle at 2.01 m at the player's depth.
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
        fun recover(wrist: Point) = view.recoverTerminal(run.mapIndexed { i, sample ->
            when (i) {
                0 -> sample.copy(players = listOf(ReplayPoint(-.75, 0.0, 2.78), far))
                39 -> sample.copy(wrists = listOf(ObservedWrist(wrist, far)))
                else -> sample
            }
        })
        val flights = recover(Point(714.0, 491.0))
        assertEquals(2, flights.size)
        assertEquals(run[39].time, flights.first().path.last().time)
        assertEquals(run[39].time, flights.last().path.first().time)
        assertTrue(flights.first().path.last().point.y in 1.9..3.5)
        assertTrue(recover(Point(726.0, 491.0)).isEmpty())
        assertTrue(recover(Point(714.0, 510.0)).isEmpty())
    }

    @Test fun noReturnFromMissingWristUnrelatedMotionOrLostFrames() {
        assertTrue(camera.recoverTerminal(overhead.map { it.copy(wrists = emptyList()) }).isEmpty())
        assertTrue(camera.recoverTerminal(overhead.map { it.copy(wrists = listOf(ObservedWrist(Point(50.0,50.0),it.players.first()))) }).isEmpty())
        assertTrue(camera.recoverTerminal(overhead.map { o ->
            o.copy(wrists = o.wrists.map { it.copy(foot = o.players.last()) })
        }).isEmpty())
        assertTrue(camera.recoverTerminal(overhead.filterIndexed { i,_ -> i !in 11..18 }).isEmpty())
        assertTrue(camera.recoverTerminal(bounce.takeLast(5)).isEmpty())
    }
}
