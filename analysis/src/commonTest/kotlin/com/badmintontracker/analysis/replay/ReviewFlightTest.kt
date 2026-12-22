package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.raw.*
import kotlin.test.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ReviewFlightTest {
    // Rounded, stabilized arena observations. Each row spans two different camera-side players.
    private val camera = assertNotNull(ReplayCamera.calibrate(CourtKeypoints(
        Point(727.2,566.0), Point(1353.2,557.1), Point(1658.0,816.2), Point(356.1,829.3),
        Point(606.3,651.8), Point(1451.7,640.9), Point(650.0,620.8), Point(1416.0,610.6),
        Point(552.6,689.9), Point(1495.8,678.3), Point(1030.7,615.7), Point(1020.6,684.1),
    ),1920,1080))
    private fun time(i: Int) = 5.0 + i / 30.0
    private fun track(row: String): RawInference {
        val frames = row.trim().split(Regex("\\s+")).mapIndexed { i, item ->
            val p = if (item == "-") null else {
                val (x,y) = item.split(",").map { it.toFloat() }
                RawShuttle(x,y,1f,true)
            }
            RawFrame(i+1,time(i),p,emptyList(),emptyList())
        }
        return RawInference(RawHeader(2,30.0,frames.size,1920,1080,"test"),frames)
    }
    private val between = track("""
        1148,446 - - 1081,419 1062,409 1043,397 1022,389 1003,388 984,388 966,388 948,389
        931,391 914,395 899,399 883,405 867,412 851,423 837,431 822,446 806,458 795,472
        781,487 1498,307 756,522 743,541 730,559 725,573
    """)
    private val lift = track("""
        1208,446 1501,310 1205,387 1501,310 1499,309 1207,321 1206,302 1206,289 1205,274
        1204,264 1203,255 1202,247 1202,242 1202,238 1202,236 1201,236 1200,237 1199,241
        1196,246 1197,253 1195,262 1195,273 1193,285 1192,300 1190,317 1188,335 1187,355 - - 1167,365
    """)
    private val sides = CourtSide.entries.map { side ->
        val near = side == CourtSide.NEAR
        val foot = if (near) Point(3.15,10.5) else Point(3.95,2.2)
        val wrist = if (near) Point(1221.0,457.0) else Point(1260.0,470.0)
        val samples = lift.frames.map { PlayerSample(it.frame,foot) }
        PlayerSelection(side,PlayerTrack(samples,samples.size,emptyMap()),lift.frames.map {
            PlayerPose(it.frame,it.timestamp,List(17) { wrist },List(17) { .95f })
        })
    }
    private val a = TimedPoint(time(0),ReplayPoint(.975,1.282,-3.046))
    private val b = TimedPoint(time(26),ReplayPoint(-1.849,.891,2.442))
    private val before = Flight(listOf(b.copy(time=time(-20)),a),1.1,.2)
    private val after = Flight(listOf(b,a.copy(time=time(50))),3.9,.3)
    private val fits = listOf(before,after)
    private val rally = ReplayRally(time(-20),time(50),time(0),RallyAction(time(-20),time(50)),
        contacts = listOf(a,b).map { RacketContact(it.time,it.point,null,ContactReach.UNCLEAR) })
    private val window = VideoContactWindow(time(-5),time(-3),time(0),false)
    private val video = rally.copy(contacts=emptyList(),videoContacts=listOf(window))
    private fun recover(raw: RawInference, match: ReplayRally, base: List<Flight> = emptyList(),
                        players: List<PlayerSelection> = sides) =
        camera.recoverReviewFlights(raw,players,base,listOf(match))

    @Test fun twoSupportedContactsCanRestoreTheMissingMiddleWithoutChangingTheNeighbours() {
        val result = recover(between,rally,fits)
        assertEquals(3,result.size)
        assertEquals(before,result.first())
        assertEquals(after,result.last())
        val flight = result[1]
        assertEquals(a,flight.path.first())
        assertEquals(b,flight.path.last())
        assertTrue(assertNotNull(flight.clearance) > 0.0)
        assertFalse(flight.path.any { it.time == time(22) })
        assertEquals(result,recover(between,rally,result))
    }

    @Test fun aKnownContactOnEitherSideIgnoresTheOtherPlayersReach() {
        // The two accepted contacts still bound this flight even if the hitter
        // is hidden on the exact contact frame. Other poses stay visible.
        for ((side, frame) in listOf(CourtSide.FAR to 1, CourtSide.NEAR to 27)) {
            fun hide(both: Boolean) = sides.map { player ->
                if (!both && player.side != side) player else player.copy(
                    track = player.track.copy(samples = player.track.samples.filterNot { it.frame == frame }),
                    poses = player.poses.filterNot { it.frame == frame },
                )
            }
            val missing = recover(between, rally, fits, hide(both = true))
            val opponent = recover(between, rally, fits, hide(both = false))
            assertEquals(3, missing.size)
            assertEquals(3, opponent.size)
            assertEquals(missing[1].path[10].point.z, opponent[1].path[10].point.z, .001)
            assertEquals(missing[1], opponent[1])
        }
    }

    @Test fun aMissingWristCannotBeReplacedByTheOpponentsWrist() {
        // Both feet are tracked. Only the far player's arm is hidden at launch.
        fun flight(showOpponent: Boolean): Flight {
            val players = sides.map { player ->
                player.copy(poses = player.poses.map { pose ->
                    when {
                        pose.frame != 1 -> pose
                        showOpponent && player.side == CourtSide.NEAR ->
                            pose.copy(keypoints = List(17) { Point(760.0, 710.0) })
                        else -> pose.copy(confidence = List(17) { .1f })
                    }
                })
            }
            val result = recover(between, rally, fits, players)
            assertEquals(3, result.size)
            return result[1]
        }
        val hidden = flight(false)
        val visible = flight(true)
        assertEquals(hidden.path[10].point.z, visible.path[10].point.z, .001)
        assertEquals(hidden, visible)
    }

    @Test fun theOpponentAloneAtLaunchDoesNotQualifyASparselyTrackedFlight() {
        // Of 24 usable shuttle observations, six in the middle and the final
        // contact have player support. The eighth must support the far launch.
        fun sparse(hitter: Boolean) = sides.map { player ->
            fun keep(frame: Int) = frame in 4..9 || frame == 27 ||
                (frame == 1 && (hitter || player.side == CourtSide.NEAR))
            player.copy(
                track = player.track.copy(samples = player.track.samples.filter { keep(it.frame) }),
                poses = player.poses.filter { keep(it.frame) },
            )
        }
        assertEquals(3, recover(between, rally, fits, sparse(hitter = true)).size)
        assertEquals(2, recover(between, rally, fits, sparse(hitter = false)).size)
    }

    @Test fun neverUseASingleContactOrCrossAnInterveningSwing() {
        assertEquals(fits,recover(between,rally.copy(contacts=rally.contacts.take(1)),fits))
        val swing = VideoContactWindow(time(10),time(12),time(14),true)
        assertEquals(fits,recover(between,rally.copy(videoContacts=listOf(swing)),fits))
        assertEquals(fits,recover(between,rally,fits,emptyList()))
    }

    @Test fun liftAfterAVideoWindowStartsAtReacquisitionAndStopsBeforeAnotherOcclusion() {
        val flight = recover(lift,video).single()
        assertEquals(time(0),flight.path.first().time)
        assertEquals(time(26),flight.path.last().time)
        assertTrue(flight.path.first().point.z < 0 && flight.path.last().point.z > 0)
        assertEquals(24,flight.path.size)
        assertTrue(flight.pixelError < 4)
    }

    @Test fun aSingleMissingMeasurementInsideTheLiftIsCheckedAgainstTheRemainingFlight() {
        val mask = lift.copy(frames=lift.frames.map { if (it.frame == 15) it.copy(shuttle=null) else it })
        val restored = recover(mask,video).single()
        assertEquals(time(26),restored.path.last().time)
        assertFalse(restored.path.any { it.time == time(14) })
        assertTrue(restored.recovered)
    }

    @Test fun missingWristsWrongSideLongGapsCameraLossAndInconsistentPixelsVetoTheLift() {
        assertTrue(recover(lift,video,players=sides.map { it.copy(poses=emptyList()) }).isEmpty())
        assertTrue(recover(lift,video.copy(videoContacts=listOf(window.copy(near=true)))).isEmpty())
        val lost = lift.copy(frames=lift.frames.map { if (it.frame in 8..12) it.copy(shuttle=null) else it })
        assertTrue(recover(lost,video).isEmpty())
        val bad = lift.copy(frames=lift.frames.map { if (it.frame == 16) it.copy(shuttle=RawShuttle(1160f,258f,1f,true)) else it })
        assertTrue(recover(bad,video).isEmpty())
        val identity = listOf(listOf(1.0,0.0,0.0),listOf(0.0,1.0,0.0),listOf(0.0,0.0,1.0))
        val cut = CameraMotion(0.0,lift.frames.map { CameraSample(it.timestamp,if (it.frame == 2) List(3) { identity[0] } else identity) })
        assertTrue(recover(lift.copy(camera=cut),video).isEmpty())
    }

    // The lift disappears for two frames near an elevated wrist. At the
    // counter-shot the near player occludes the other player for 11 frames.
    private val sequence = lift.let { first ->
        val tail = track("""
            1162,368 1158,368 1155,372 1152,376 1150,383 1147,388 1146,394 1143,401 1142,408
            1142,415 1143,422 1150,425 1104,419 1079,409 1061,401 1040,393 1017,385 994,385
            975,385 956,385 936,385 918,387 899,391 883,395 865,402 848,410 832,419 817,429
            802,442 788,451 775,465 760,482 747,497 733,515 720,533 708,551 695,569 1502,309
            1502,309 1501,309 1501,309
        """)
        val frames = first.frames + tail.frames.mapIndexed { i, f ->
            val j = first.frames.size + i
            f.copy(frame = j+1, timestamp = time(j))
        }
        first.copy(header = first.header.copy(totalFrames = frames.size), frames = frames)
    }

    private val exchange = video.copy(end = time(70), action = RallyAction(time(-20),time(70)))
    private fun playersForReturn(occluded: IntRange = 38..48, wrongSide: Boolean = false,
                                 noReach: Boolean = false) = CourtSide.entries.map { side ->
        val near = side == CourtSide.NEAR
        val visible = sequence.frames.indices.filterNot { !near && it in occluded }
        val samples = visible.map { i ->
            val foot = when {
                near && i < 30 -> Point(3.15,10.5)
                near -> Point(2.40,8.53)
                i < 30 -> Point(3.95,2.2)
                i <= 41 -> Point(3.76,0.99)
                wrongSide -> Point(3.33,9.4)
                else -> Point(3.33,1.66)
            }
            PlayerSample(i+1,foot)
        }
        val poses = visible.map { i ->
            val p = when {
                !near -> Point(1260.0,470.0)
                i < 30 -> Point(1221.0,457.0)
                noReach -> Point(1400.0,625.0)
                else -> Point(814.0,583.0)
            }
            PlayerPose(i+1,time(i),List(17) { p }, List(17) { .95f })
        }
        PlayerSelection(side,PlayerTrack(samples,samples.size,emptyMap()),poses)
    }

    @Test fun fastPairNeedsAgreementOnDirectionDepthAndTheVisiblePartOfTheShot() {
        val result = recover(sequence,exchange,players=playersForReturn())
        assertEquals(3,result.size)
        val (lifted, fast, reply) = result
        assertEquals(time(26),lifted.path.last().time)
        assertTrue(fast.path.first().time > time(29))
        assertTrue(fast.path.size >= 4)
        assertTrue(fast.path.all { it.point.z < 0 })
        assertEquals(time(41),fast.path.last().time)
        assertEquals(fast.path.last(),reply.path.first())
        assertEquals(time(66),reply.path.last().time)
        assertTrue(reply.path.last().point.z > 0)
        assertTrue(result.all { it.recovered && assertNotNull(it.clearance) > 0 })
        assertTrue(result.flatMap { it.path }.all { p -> sequence.frames.any { it.timestamp == p.time } })
    }

    @Test fun noFastPairWithAnUnboundedReceiverOrUnreachableReply() {
        for (people in listOf(playersForReturn(38..70), playersForReturn(30..48),
            playersForReturn(wrongSide=true), playersForReturn(noReach=true))) {
            assertEquals(time(26),recover(sequence,exchange,players=people).single().path.last().time)
        }
    }

    @Test fun anOccludedReturnCannotBePulledTowardsTheOpponentsFeetOrWrist() {
        val people = playersForReturn()
        fun pair(players: List<PlayerSelection>): List<Flight> {
            val flights = recover(sequence, exchange, players = players)
            assertEquals(3, flights.size)
            return flights.takeLast(2)
        }
        val normal = pair(people)
        // The far player is hidden and the near player did not strike this shot.
        // Hide only the opponent at the turn. The shuttle and both flanks are identical.
        val withoutOpponent = people.map { player ->
            if (player.side != CourtSide.NEAR) player else player.copy(
                track = player.track.copy(samples = player.track.samples.filterNot { it.frame == 42 }),
                poses = player.poses.filterNot { it.frame == 42 },
            )
        }
        val hidden = pair(withoutOpponent)
        assertEquals(hidden.last().path.first().point.z, normal.last().path.first().point.z, .001)
        assertEquals(hidden, normal)
        // 4/12 of the way from 0.99 m to 1.66 m from the far baseline.
        assertEquals(-5.487, normal.last().path.first().point.z, .05)
    }

    @Test fun noFastPairAcrossCameraLossOrWithoutTheMeasuredTurn() {
        val identity = listOf(listOf(1.0,0.0,0.0),listOf(0.0,1.0,0.0),listOf(0.0,0.0,1.0))
        val cut = sequence.copy(camera=CameraMotion(0.0,sequence.frames.map {
            CameraSample(it.timestamp,if (it.frame == 29) List(3) { identity[0] } else identity)
        }))
        fun mask(indices: IntRange) = sequence.copy(frames=sequence.frames.mapIndexed { i,f ->
            if (i in indices) f.copy(shuttle=null) else f
        })
        for (bad in listOf(cut,mask(27..30),mask(40..42),mask(52..56))) {
            assertEquals(1,recover(bad,exchange,players=playersForReturn()).size)
        }
    }

    // A simulated overhead and reply, projected at 24 fps from a separate
    // integration with quadratic drag 0.21/m. Contact is at (0.65, 1.45, -5.2)
    // at 0.5 s. Two frames are missing just after the overhead.
    private val overhead24 = track(
        """
            1138.77,346.71 - - 1118.99,347.40 1115.96,351.35 1113.61,356.47 1111.71,362.62
            1110.14,369.70 1108.83,377.65 1107.71,386.43 1106.75,395.99 1105.93,406.31
            1105.21,417.36 1065.42,401.90 1029.82,389.88 997.36,380.83 967.38,374.42
            939.41,370.47 913.11,368.83 888.22,369.40 864.56,372.12 841.98,376.93
            820.36,383.80 799.61,392.69 779.65,403.60 760.44,416.48 741.91,431.32
            724.05,448.10 706.82,466.78 690.19,487.34 674.16,509.74 658.71,533.94 643.82,559.90
        """,
    )

    private fun simulateFastPair(
        turnOffset: Float = 0f,
        input: RawInference = overhead24,
        launch: Point = Point(3.80, 10.30),
        receiver: Point = Point(3.70, 1.50),
        finish: Point = Point(.60, 8.55),
        visibleReceiverError: Double? = null,
        fps: Int = 24,
        adjust: (Int) -> Double = { 0.0 },
    ): List<Flight> {
        val turn = fps / 2
        val raw = input.copy(header = input.header.copy(fps = fps.toDouble()), frames = input.frames.mapIndexed { i, f ->
            val shuttle = if (i == turn) assertNotNull(f.shuttle).let { it.copy(x = it.x + turnOffset) } else f.shuttle
            f.copy(timestamp = 5.0 + i.toDouble() / fps + adjust(i), shuttle = shuttle)
        })
        val players = CourtSide.entries.map { side ->
            val near = side == CourtSide.NEAR
            val visible = raw.frames.indices.filterNot {
                !near && visibleReceiverError == null && it.toDouble() / fps in .36.. .71
            }
            val samples = visible.map { i ->
                val foot = when {
                    !near && i == turn -> receiver.copy(y = receiver.y + assertNotNull(visibleReceiverError))
                    !near -> receiver
                    i <= turn -> launch
                    else -> finish
                }
                PlayerSample(i + 1, foot)
            }
            val poses = visible.map { i ->
                val contact = if (!near) turn else if (i <= turn) 0 else input.frames.lastIndex
                val wrist = assertNotNull(input.frames[contact].shuttle)
                val px = Point(wrist.x.toDouble(), wrist.y.toDouble())
                PlayerPose(i + 1, raw.frames[i].timestamp, List(17) { px }, List(17) { .95f })
            }
            PlayerSelection(side, PlayerTrack(samples, samples.size, emptyMap()), poses)
        }
        val start = assertNotNull(raw.observation(raw.frames.first(), null, players))
        val prior = start.copy(time = 5.0 - 2.0 / 24, pixel = start.pixel.copy(y = start.pixel.y - 30))
        return camera.recoverFastPair(raw, players, listOf(prior, start), true, raw.frames.last().timestamp)
    }

    @Test fun twoMissingFramesAt24FpsCanSupportALaterReturnWithoutDrawingTheGap() {
        val pair = simulateFastPair()
        assertEquals(2, pair.size)
        assertTrue(pair.first().path.first().time >= 5.125)
        val turn = pair.last().path.first()
        assertEquals(5.5, turn.time)
        assertEquals(pair.first().path.last(), turn)
        assertTrue(turn.point.distance(ReplayPoint(.65, 1.45, -5.2)) < .05)
    }

    @Test fun oneEarlyLossAfterReacquisitionStillLeavesASupportedApproachAt24Fps() {
        fun masked(vararg missing: Int) = overhead24.copy(frames = overhead24.frames.mapIndexed { i, f ->
            if (i in missing) f.copy(shuttle = null) else f
        })
        val pair = simulateFastPair(input = masked(6))
        assertEquals(2, pair.size)
        assertEquals(5.5, pair.last().path.first().time)
        assertTrue(pair.first().path.none { it.time == 5.25 })
        assertTrue(simulateFastPair(input = masked(6, 7)).isEmpty())
        assertTrue(simulateFastPair(input = masked(10)).isEmpty())
    }

    // Independent integration, drag 0.2112/m. Five missing frames after launch.
    private val overhead60 = track("""
            1094.16,268.10 - - - - - 1083.44,298.21
            1082.55,301.92 1081.77,305.54 1081.08,309.10 1080.47,312.64 1079.92,316.19 1079.42,319.75 1078.97,323.35
            1078.56,326.99 1078.18,330.68 1077.83,334.43 1077.52,338.24 1077.23,342.13 1076.96,346.09 1076.71,350.13
            1076.47,354.24 1076.26,358.44 1076.06,362.72 1075.88,367.09 1075.70,371.54 1075.54,376.08 1075.40,380.71
            1075.26,385.42 1075.13,390.23 1075.02,395.12 1059.95,389.38 1045.64,384.21 1031.98,379.57 1018.89,375.43
            1006.33,371.75 994.23,368.52 982.55,365.71 971.24,363.31 960.29,361.30 949.65,359.67 939.31,358.41
            929.24,357.51 919.43,356.97 909.85,356.78 900.49,356.93 891.34,357.42 882.39,358.24 873.62,359.39
            865.03,360.87 856.60,362.68 848.33,364.81 840.21,367.26 832.24,370.03 824.40,373.11 816.70,376.51
            809.13,380.22 801.67,384.25 794.34,388.58 787.12,393.23 780.02,398.18 773.02,403.44 766.13,409.01
            759.34,414.88 752.66,421.06 746.07,427.53 739.58,434.31 733.18,441.38 726.88,448.76 720.67,456.42
            714.56,464.38 708.53,472.64 702.59,481.18 696.73,490.00 690.97,499.12 685.29,508.51 679.69,518.18
            674.18,528.13 668.75,538.35 663.41,548.85 658.15,559.61
        """)

    private fun fastAt60(input: RawInference) = simulateFastPair(
        input = input, fps = 60, launch = Point(3.54727, 10.51049),
        receiver = Point(3.42762, 1.10990), finish = Point(.66843, 8.38982),
    )

    @Test fun aHiddenLaunchAt60FpsDoesNotHaveAPixelAtTheEarlierOverhead() {
        val pair = fastAt60(overhead60)
        assertEquals(2, pair.size)
        assertTrue(pair.first().path.first().time >= 5.1)
        val turn = pair.last().path.first()
        assertEquals(5.5, turn.time)
        assertEquals(pair.first().path.last(), turn)
        assertTrue(turn.point.distance(ReplayPoint(.37762, 1.64626, -5.59010)) < .03)
        // A real observation still has to match the trajectory.
        val broken = overhead60.copy(frames = overhead60.frames.mapIndexed { i, f ->
            if (i != 6) f else f.copy(shuttle = assertNotNull(f.shuttle).copy(x = 1119f))
        })
        assertTrue(fastAt60(broken).isEmpty())
    }

    @Test fun aNoisyFirstReplyFrameCannotMoveTheTurnPastTheMeasuredPeak() {
        val noisy = overhead60.copy(frames = overhead60.frames.mapIndexed { i, f ->
            if (i == 31) f.copy(shuttle = assertNotNull(f.shuttle).copy(x = 1069f, y = 394f)) else f
        })
        val pair = fastAt60(noisy)
        assertEquals(2, pair.size)
        assertEquals(5.5, pair.last().path.first().time)
        for (missing in 27..33) {
            val gap = noisy.copy(frames = noisy.frames.mapIndexed { i, f ->
                if (i == missing) f.copy(shuttle = assertNotNull(f.shuttle).copy(visible = false)) else f
            })
            assertTrue(fastAt60(gap).isEmpty(), "Missing frame $missing")
        }
    }

    @Test fun aSmallVerticalWobbleDoesNotEraseAStrongSingleIntervalTurnAt30Fps() {
        val noisy = sequence.copy(frames = sequence.frames.mapIndexed { i, f ->
            if (i !in 40..41) f else {
                val p = assertNotNull(f.shuttle)
                f.copy(shuttle = p.copy(y = p.y + if (i == 40) 2f else -2f))
            }
        })
        val flights = recover(noisy, exchange, players = playersForReturn())
        assertEquals(3, flights.size)
        assertEquals(time(41), flights.last().path.first().time)
    }

    @Test fun aFasterReacquisitionRequiresSustainedMovementAlongTheSameLine() {
        // Independent integration at 24 fps. The first chord travels at 495 px/s.
        val shot = track("""
            904.10,267.34 - - 938.38,318.78 943.98,330.82 948.45,342.32 952.15,353.66
            955.29,365.07 958.02,376.70 960.42,388.64 962.57,400.95 964.52,413.67 966.29,426.83 1001.99,406.71
            1034.00,390.48 1063.25,377.53 1090.35,367.47 1115.73,360.06 1139.69,355.11 1162.47,352.51 1184.22,352.17
            1205.09,354.04 1225.17,358.05 1244.56,364.19 1263.31,372.43 1281.48,382.73 1299.11,395.09 1316.23,409.47
            1332.85,425.87 1349.01,444.24 1364.71,464.56 1379.97,486.79 1394.78,510.89
        """)
        fun pair(input: RawInference) = simulateFastPair(
            input = input, launch = Point(2.40755, 9.61089), receiver = Point(2.40594, .91980),
            finish = Point(5.50931, 8.27222),
        )
        val result = pair(shot)
        assertEquals(2, result.size)
        val turn = result.last().path.first()
        assertEquals(5.5, turn.time)
        assertTrue(turn.point.distance(ReplayPoint(-.64406, 1.36128, -5.78020)) < .03)
        val reversal = shot.copy(frames = shot.frames.mapIndexed { i, f ->
            if (i == 4) f.copy(shuttle = assertNotNull(f.shuttle).copy(y = 318f)) else f
        })
        assertTrue(pair(reversal).isEmpty())
    }

    @Test fun steepReturnCanHaveAModerateSidewaysSpeedAt24Fps() {
        // 35 ms delayed launch and a turn between frames. Horizontal change
        // alone misses this deflection, but the observed shuttle also rises.
        val shot = track("""
            867.62,335.77 - - 928.11,360.49 942.44,366.22 953.42,372.58 962.22,379.60
            969.50,387.30 975.67,395.67 981.01,404.70 985.70,414.40 989.87,424.76 993.61,435.76 1021.50,421.13
            1051.11,404.91 1078.16,392.00 1103.23,381.99 1126.72,374.64 1148.92,369.78 1170.04,367.28 1190.23,367.08
            1209.63,369.11 1228.32,373.34 1246.39,379.73 1263.89,388.26 1280.87,398.92 1297.36,411.68 1313.40,426.54
            1329.01,443.47 1344.19,462.46 1358.97,483.46 1373.36,506.46 1387.35,531.41
        """)
        fun pair(input: RawInference) = simulateFastPair(
            input = input, launch = Point(2.18082, 9.64628), receiver = Point(2.67337, 1.16937),
            finish = Point(5.40156, 8.77286),
        )
        val result = pair(shot)
        assertEquals(2, result.size)
        val turn = result.last().path.first()
        assertEquals(5.5, turn.time)
        assertTrue(turn.point.distance(ReplayPoint(-.37663, 1.26684, -5.53063)) < .04)
        val verticalOnly = shot.copy(frames = shot.frames.mapIndexed { i, f ->
            if (i <= 12) f else f.copy(shuttle = assertNotNull(f.shuttle).copy(x = 993.61f))
        })
        assertTrue(pair(verticalOnly).isEmpty())
    }

    @Test fun anUnevenCameraClockDoesNotAuthorizeALongerReacquisition() {
        // Keep the 125 ms total, but insert a long pause between the missing frames.
        assertTrue(simulateFastPair { if (it == 1) -.02 else if (it == 2) .02 else 0.0 }.isEmpty())
        assertTrue(simulateFastPair { if (it >= 3) .015 else 0.0 }.isEmpty())
    }

    @Test fun fractionalAndRoundedPhoneTimestampsKeepTheMeasuredTurnTime() {
        for (fps in listOf(24_000.0 / 1_001, 25.0)) {
            // Use the timestamps even when the metadata reports 24 fps.
            val pair = simulateFastPair { i -> i / fps - i / 24.0 }
            assertEquals(2, pair.size, "Actual frame rate $fps")
            assertEquals(5.0 + 12 / fps, pair.last().path.first().time, 1e-8)
            assertTrue(pair.first().path.first().time >= 5.0 + 3 / fps)
        }
    }

    @Test fun aDeepLowReplyWithMissingPoseAtContactUsesTheSupportedDepth() {
        // A separate trajectory with drag 0.19/m and the receiver hidden at impact.
        val pair = simulateFastPair(
            input = track("""
                1165.56,334.23 - - 1152.23,349.08 1150.16,355.31 1148.55,362.23 1147.26,369.84
                1146.21,378.14 1145.33,387.11 1144.58,396.76 1143.96,407.07 1143.42,418.03
                1142.96,429.62 1105.86,415.21 1072.01,403.87 1040.69,395.27 1011.43,389.16
                983.86,385.41 957.73,383.89 932.83,384.53 909.01,387.29 886.15,392.11
                864.15,398.98 842.93,407.87 822.44,418.76 802.63,431.64 783.45,446.48
                764.88,463.27 746.90,482.00 729.48,502.62 712.61,525.12 696.29,549.45 680.51,575.59
            """),
            launch = Point(3.95, 10.45), receiver = Point(4.05, 1.20), finish = Point(.80, 8.30),
        )
        assertEquals(2, pair.size)
        val turn = pair.last().path.first()
        assertEquals(5.5, turn.time)
        assertTrue(turn.point.distance(ReplayPoint(1.0, 1.32, -5.5)) < .05)
    }

    @Test fun aNoisyTurnPixelDoesNotAnchorBothFlightsTwice() {
        val contact = ReplayPoint(.65, 1.45, -5.2)
        for (offset in listOf(-4f, 4f)) {
            val pair = simulateFastPair(turnOffset = offset)
            assertEquals(2, pair.size)
            val turn = pair.last().path.first()
            assertEquals(5.5, turn.time)
            assertEquals(pair.first().path.last(), turn)
            assertTrue(turn.point.distance(contact) < .02, "Contact error at $offset px was ${turn.point.distance(contact)} m")
        }
    }

    @Test fun aLargeTurnOutlierCannotBeReplacedByAnExtrapolation() {
        assertTrue(simulateFastPair(turnOffset = 45f).isEmpty())
    }

    @Test fun oneBadAnkleEstimateAtTheTurnCannotMoveTheWholeReturnByThirtyCentimetres() {
        val clean = simulateFastPair(visibleReceiverError = 0.0)
        assertEquals(2, clean.size)
        for (offset in listOf(-.30, .30)) {
            val pair = simulateFastPair(visibleReceiverError = offset)
            assertEquals(2, pair.size)
            val turn = pair.last().path.first()
            assertEquals(pair.first().path.last(), turn)
            assertEquals(clean.last().path.first().point.z, turn.point.z, .16)
        }
        // Check the original measurement before any correction.
        assertTrue(simulateFastPair(visibleReceiverError = .5).isEmpty())
    }

    @Test fun highRateApproachUsesContiguousSourceTimeAndIgnoresTheTurnPixel() {
        // Eight measurements at 60 fps span the same time as four at 30 fps.
        val frames = (0..8).map { i ->
            val x = when (i) {
                7 -> 102f
                8 -> 95f
                else -> 100f
            }
            RawFrame(i, i / 60.0, RawShuttle(x, 100f + 2*i, 1f, true), emptyList(), emptyList())
        }
        val raw = RawInference(RawHeader(2, 60.0, frames.size, 1920, 1080, "test"), frames)
        val samples = frames.map { assertNotNull(raw.observation(it, null, emptyList())) }
        val estimate = assertNotNull(samples.approachAt(8, 1.0, raw, 8))
        assertEquals(100.0, estimate.x, 1.1)
        assertEquals(116.0, estimate.y, .001)
        // A skipped observation still leaves just 33 ms between samples.
        val gap = samples.filterIndexed { i, _ -> i != 5 }
        assertNull(gap.approachAt(7, 1.0, raw, 8))
        val pause = samples.drop(4).toMutableList()
        pause[4] = pause.last().copy(time = pause[3].time + .045)
        val paused = raw.copy(frames = frames.dropLast(1) + frames.last().copy(timestamp = pause.last().time))
        assertNull(pause.approachAt(4, 1.0, paused, 8))
    }

    @Test fun recoveredTurnRequiresDirectDetectionsOnBothSidesOfTheRacket() {
        for (missing in 39..43) {
            val bad = sequence.copy(frames = sequence.frames.mapIndexed { i, f ->
                if (i == missing) f.copy(shuttle = null) else f
            })
            assertEquals(1, recover(bad,exchange,players=playersForReturn()).size, "Missing sample $missing")
        }
        val isolated = sequence.copy(frames = sequence.frames.mapIndexed { i,f ->
            if (i == 52) f.copy(shuttle = null) else f
        })
        assertEquals(3, recover(isolated,exchange,players=playersForReturn()).size)
    }

    private fun spike(vararg indices: Int, offset: Float? = null) = sequence.copy(
        frames = sequence.frames.mapIndexed { i, f ->
            if (i !in indices) f else {
                val p = assertNotNull(f.shuttle)
                f.copy(shuttle = if (offset == null) p.copy(x = 1502f, y = 309f) else p.copy(x = p.x + offset))
            }
        },
    )

    @Test fun aSingleFalseDetectionWithinASmoothRunIsTreatedAsMissing() {
        val people = playersForReturn()
        for (i in listOf(34, 52)) {
            val gap = sequence.copy(frames = sequence.frames.mapIndexed { j, f ->
                if (j == i) f.copy(shuttle = null) else f
            })
            val expected = recover(gap, exchange, players = people)
            assertEquals(3, expected.size)
            for (bad in listOf(spike(i), spike(i, offset = 55f), spike(i, offset = -55f))) {
                val flights = recover(bad, exchange, players = people)
                assertEquals(expected, flights, "Outlier at $i")
                assertTrue(flights.none { flight -> flight.path.any { it.time == time(i) } })
                assertEquals(time(41), flights.last().path.first().time)
            }
        }
    }

    @Test fun cannotDiscardContactEvidenceOrJoinAcrossRepeatedBadDetections() {
        val people = playersForReturn()
        for (i in 39..43) {
            assertEquals(1, recover(spike(i), exchange, players = people).size, "Outlier at $i")
        }
        for (bad in listOf(spike(32, 33), spike(33, 37), spike(29), spike(30))) {
            assertEquals(1, recover(bad, exchange, players = people).size)
        }
    }

    @Test fun aHiddenReceiverHasOnlyAFloorMarkerDuringTheBoundedReturn() {
        val people = playersForReturn()
        val paths = recover(sequence,exchange,players=people)
        val times = sequence.frames.map { it.timestamp }.toDoubleArray()
        val scene = ReplayScene(null,0,0,emptyList(),emptyList(),30.0)
        fun render(frame: ReplayFrame) = scene.draw(frame,60.0,23.0,352.0,216.0).map { it.rgb }
        fun replay(flights: List<Flight>, tracks: List<PlayerSelection> = people) = assertNotNull(CourtReplay.fromTracks(
            tracks.single { it.side == CourtSide.NEAR }.track,
            tracks.single { it.side == CourtSide.FAR }.track, 30.0,
            Json.encodeToString(ReplayData(1,times,flights,listOf(exchange)))))
        val model = replay(paths)
        val turn = model.frameAt(time(41))
        assertNull(turn.far)
        assertTrue(0x8fc3ff in render(turn))
        assertFalse(0x8fc3ff in render(replay(paths.takeLast(1)).frameAt(time(41))))
        assertFalse(0x8fc3ff in render(replay(paths,playersForReturn(38..70)).frameAt(time(41))))
        assertFalse(0x8fc3ff in render(replay(paths,playersForReturn(wrongSide=true)).frameAt(time(41))))
        assertNotNull(model.frameAt(time(49)).far)
        assertNull(model.frameAt(time(28)).shuttle)
        assertNull(model.rallyEnding(0)?.receiver)
    }
}
