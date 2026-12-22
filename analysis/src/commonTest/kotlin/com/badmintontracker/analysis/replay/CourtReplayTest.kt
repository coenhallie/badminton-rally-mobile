package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.camera.*
import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.raw.*
import kotlinx.serialization.json.Json
import kotlin.math.*
import kotlin.test.*

class CourtReplayTest {
    // Independent pinhole camera at (0,5,12), looking at centre court, f=1200 px.
    private fun pixel(x: Double, y: Double, z: Double): Point {
        val d = 13 - (12*z + 5*y) / 13
        return Point(960 + 1200*x/d, 540 + 1200*(5*z - 12*y)/(13*d))
    }
    private val marks = COURT_KEYPOINT_POSITIONS.map { pixel(it.x-3.05, 0.0, it.y-6.7) }.let {
        CourtKeypoints(it[0],it[1],it[2],it[3],it[4],it[5],it[6],it[7],it[8],it[9],it[10],it[11])
    }

    @Test fun recoversHeightFromARealPerspectiveAndRejectsCollapsedMarks() {
        val camera = assertNotNull(ReplayCamera.calibrate(marks, 1920, 1080))
        val p = assertNotNull(camera.atDepth(pixel(1.0, 3.8, -1.0), -1.0))
        assertEquals(3.8, p.y, 0.001)
        assertEquals(1.0, p.x, 0.001)
        assertNull(ReplayCamera.calibrate(marks.copy(topLeft = marks.topRight), 1920, 1080))
    }

    @Test fun isolatedCourtTapCannotShiftBothPlayersAndTheFlight() {
        val air = ReplayPoint(.7, 2.4, -3.8)
        val target = pixel(air.x, air.y, air.z)
        for (bad in marks.pixels().indices) {
            val p = marks.pixels().toMutableList()
            p[bad] = p[bad].copy(x = p[bad].x + 6, y = p[bad].y - 12)
            val tapped = CourtKeypoints(p[0],p[1],p[2],p[3],p[4],p[5],p[6],p[7],p[8],p[9],p[10],p[11])
            val selector = NearPlayerSelector(tapped, 1920.0, 1080.0)
            assertTrue(selector.usable)
            for (z in listOf(-4.5, 4.5)) {
                val ankles = pixel(.3, ANKLE_HEIGHT_M, z)
                val person = PosePerson(.95f, List(17) { ankles }, List(17) { .95f })
                val side = if (z > 0) CourtSide.NEAR else CourtSide.FAR
                val sample = assertNotNull(selector.select(PoseFrame(1, listOf(person)), side).sample)
                assertEquals(6.7 + z, sample.courtPosition.y, 1e-6, "mark $bad")
                assertEquals(3.35, sample.courtPosition.x, 1e-6, "mark $bad")
            }
            val actual = assertNotNull(assertNotNull(ReplayCamera.calibrate(tapped, 1920, 1080)).project(air))
            assertEquals(target.x, actual.x, .001, "mark $bad")
            assertEquals(target.y, actual.y, .001, "mark $bad")
            assertEquals(p, tapped.pixels())
        }
    }

    @Test fun aSecondBadCornerMustNotHideBehindTheFitToTheFirstElevenMarks() {
        val two = marks.copy(
            topLeft = Point(marks.topLeft.x + 6, marks.topLeft.y - 12),
            bottomRight = Point(marks.bottomRight.x + 12, marks.bottomRight.y + 12),
        )
        assertSame(two, two.trackingCourt(1920.0, 1080.0))
        assertSame(marks, marks.trackingCourt(1920.0, 1080.0))
        val swapped = marks.copy(topLeft = marks.topRight, topRight = marks.topLeft)
        assertSame(swapped, swapped.trackingCourt(1920.0, 1080.0))
        assertFalse(NearPlayerSelector(swapped, 1920.0, 1080.0).usable)
    }

    // Independent reference flight sampled at irregular presentation times.
    private val samples = listOf(
        Triple(1.1000, 1052.7782, 542.5489),
        Triple(1.1400, 1038.8787, 473.3843),
        Triple(1.1800, 1027.6709, 419.5269),
        Triple(1.2200, 1018.3739, 376.7006),
        Triple(1.2600, 1010.4916, 342.1841),
        Triple(1.3000, 1003.6925, 314.1520),
        Triple(1.3400, 997.7453, 291.3270),
        Triple(1.3800, 992.4835, 272.7844),
        Triple(1.4200, 987.7836, 257.8348),
        Triple(1.4600, 983.5522, 245.9516),
        Triple(1.5000, 979.7170, 236.7232),
        Triple(1.5400, 976.2213, 229.8219),
        Triple(1.5800, 973.0197, 224.9819),
        Triple(1.6200, 970.0758, 221.9840),
        Triple(1.6290, 969.4458, 221.5440),
        Triple(1.6600, 967.3596, 220.6445),
        Triple(1.7000, 964.8466, 220.8067),
        Triple(1.7400, 962.5162, 222.3355),
        Triple(1.7800, 960.3512, 225.1123),
        Triple(1.8200, 958.3370, 229.0315),
        Triple(1.8600, 956.4609, 233.9982),
        Triple(1.9000, 954.7123, 239.9260),
        Triple(1.9400, 953.0816, 246.7352),
        Triple(1.9800, 951.5604, 254.3522),
        Triple(2.0200, 950.1415, 262.7083),
        Triple(2.0600, 948.8180, 271.7391),
        Triple(2.1000, 947.5840, 281.3843),
    )
    private val sides = CourtSide.entries.map { side ->
        val foot = if (side == CourtSide.NEAR) Point(3.75, 10.35) else Point(2.8, 3.1)
        PlayerSelection(side, PlayerTrack(samples.indices.map { PlayerSample(it, foot) }, samples.size, emptyMap()), emptyList())
    }
    private val raw = RawInference(RawHeader(2,25.0,samples.size,1920,1080,"test"), samples.mapIndexed { i,(t,x,y) ->
        val px = x.toFloat()
        val py = y.toFloat()
        val shuttle = if (i in 8..12) null else RawShuttle(px, py, 1f, true)
        val box = if (shuttle == null) RawBox(2,.94f,px,py,px,py) else RawBox(2,.52f,30f,75f,30f,75f)
        RawFrame(i,t,shuttle,listOf(box), emptyList())
    })

    @Test fun combinesShuttleDetectionsAtSourceTimesWithoutFollowingDistractors() {
        val data = reconstructReplay(raw, marks, sides)
        val replay = assertNotNull(CourtReplay.fromTracks(sides[0].track,sides[1].track,25.0,data))
        assertEquals(1, replay.shotCount)
        assertEquals(1.1, replay.start, .001)
        val profile = replay.shotHeights(0)
        assertTrue(profile.isNotEmpty())
        assertEquals(replay.shotTime(0), profile.first().x, .001)
        assertTrue(profile.maxOf { it.y } > 3.0)
        assertEquals(profile.maxOf { it.y }, replay.highestShot, .00001)
        assertTrue(profile.zipWithNext().all { (a, b) -> b.x >= a.x })
        assertTrue(replay.shotHeights(1).isEmpty())
        val frame = replay.frameAt(1.629)
        val shuttle = assertNotNull(frame.shuttle)
        assertEquals(3.17135, shuttle.y, .10)
        assertEquals(-1.42387, shuttle.z, .15)
        assertNotNull(frame.near)
        assertNotNull(frame.far)
        assertNull(replay.frameAt(2.4).shuttle)
        assertNull(replay.frameAt(2.4).near)
    }

    @Test fun aTwoFrameJumpToAnotherCourtDoesNotCutTheMeasuredFlight() {
        val disturbed = raw.copy(frames = raw.frames.mapIndexed { i, f ->
            if (i in 21..22) f.copy(shuttle = RawShuttle(1770f + i, 412f, 1f, true)) else f
        })
        val record = Json.decodeFromString<ReplayData>(assertNotNull(reconstructReplay(disturbed, marks, sides)))
        val path = record.flights.single().path
        assertEquals(samples.first().first, path.first().time)
        assertEquals(samples.last().first, path.last().time)
        assertEquals(samples.map { it.first }, path.map { it.time })
        val clean = Json.decodeFromString<ReplayData>(assertNotNull(reconstructReplay(raw, marks, sides))).flights.single().path
        for (i in 21..22) assertTrue(path[i].point.distance(clean[i].point) < .05, "${path[i].point}")
        assertEquals(1791f, disturbed.frames[21].shuttle?.x)
        val replay = assertNotNull(CourtReplay.fromTracks(sides[0].track, sides[1].track, 25.0,
            reconstructReplay(disturbed, marks, sides)))
        val measured = assertNotNull(replay.frameAt(1.98).shuttle)
        assertTrue(measured.z < 0 && measured.y > 1.0)
    }

    @Test fun aTurnOrPoorSupportIsNotAnIsolatedDetectionOnAnotherCourt() {
        val points = listOf(772 to 519, 767 to 509, 764 to 496, 1857 to 455, 1882 to 458,
            753 to 468, 748 to 463, 743 to 459)
        val track = points.mapIndexed { i, (x,y) ->
            Observation(i / 30.0, Point(x.toDouble(),y.toDouble()), 1.0, emptyList(), emptyList())
        }
        assertTrue(track.detourAt(3, 1.0))
        assertTrue(track.map { it.copy(pixel = Point(it.pixel.x/2,it.pixel.y/2)) }.detourAt(3, .5))
        fun changed(i: Int, sample: Observation) = track.toMutableList().apply { set(i, sample) }.detourAt(3, 1.0)
        assertFalse(changed(1, track[1].copy(weight = .75)))
        assertFalse(changed(5, track[5].copy(time = .20)))
        assertFalse(changed(6, track[6].copy(pixel = Point(760.0,480.0))))
        assertFalse(changed(4, track[4].copy(pixel = Point(600.0,450.0))))
        assertFalse(track.dropLast(1).detourAt(3, 1.0))
    }

    @Test fun oneMeasuredShuttleDoesNotCountTwiceWhenDetectorsAgree() {
        val withNoise = raw.copy(frames = raw.frames.map { f ->
            if (f.frame != 4) f else f.copy(shuttle = f.shuttle?.let { it.copy(x = it.x + 7f) })
        })
        val duplicate = withNoise.copy(frames = withNoise.frames.map { f ->
            if (f.frame != 4) f else {
                val q = assertNotNull(f.shuttle)
                f.copy(boxes = listOf(RawBox(2, .97f, q.x, q.y, q.x, q.y)))
            }
        })
        val base = reconstructReplay(withNoise, marks, sides)
        val extra = reconstructReplay(duplicate, marks, sides)
        val a = assertNotNull(CourtReplay.fromTracks(sides[0].track, sides[1].track, 25.0, base))
        val b = assertNotNull(CourtReplay.fromTracks(sides[0].track, sides[1].track, 25.0, extra))
        assertEquals(assertNotNull(a.frameAt(1.3).shuttle), b.frameAt(1.3).shuttle)
    }

    @Test fun useActualFrameTimesToStepAndEvaluateBriefDropouts() {
        val masked = raw.copy(frames = raw.frames.map { if (it.timestamp == 1.629) it.copy(shuttle = null, boxes = emptyList()) else it })
        val replay = assertNotNull(CourtReplay.fromTracks(sides[0].track, sides[1].track, 25.0,
            reconstructReplay(masked, marks, sides)))
        assertEquals(1.629, replay.stepTime(1.62, 1), 1e-6)
        assertEquals(1.62, replay.stepTime(1.629, -1), 1e-6)
        assertEquals(1.66, replay.stepTime(1.629, 1), 1e-6)
        assertEquals(-1.42387, assertNotNull(replay.frameAt(1.629).shuttle).z, .02)
        assertNull(replay.frameAt(1.099-0.01).shuttle)
    }

    @Test fun motionCompensationIsAppliedAndCameraLossSuppressesTheFlight() {
        val pan = listOf(listOf(1.0,0.0,90.0),listOf(0.0,1.0,-60.0),listOf(0.0,0.0,1.0))
        val shifted = raw.copy(camera = CameraMotion(0.0, samples.map { CameraSample(it.first,pan) }),
            frames = samples.mapIndexed { i,(t,x,y) ->
                RawFrame(i,t,RawShuttle(x.toFloat()+90,y.toFloat()-60,1f,true), emptyList(), emptyList())
            })
        fun replayOf(stream: RawInference) = assertNotNull(CourtReplay.fromTracks(
            sides[0].track, sides[1].track, 25.0, reconstructReplay(stream, marks, sides)))
        assertEquals(3.17135, assertNotNull(replayOf(shifted).frameAt(1.629).shuttle).y, .10)
        assertEquals(0, replayOf(shifted.copy(camera=CameraMotion(0.0,emptyList()))).shotCount)
    }

    @Test fun missingMiddleOrUnrelatedDetectionsCannotInventAFlight() {
        val without = raw.copy(frames = raw.frames.map {
            it.copy(shuttle = if (it.frame in 6..21) null else it.shuttle, boxes = it.boxes.map { box -> box.copy(classId=0) })
        })
        val data = reconstructReplay(without, marks, sides)
        val replay = assertNotNull(CourtReplay.fromTracks(sides[0].track,sides[1].track,25.0,data))
        assertEquals(0, replay.shotCount)
        assertNull(replay.frameAt(1.65).shuttle)
        assertTrue(replay.shotHeights(0).isEmpty())
        assertEquals(0.0, replay.highestShot)
    }

    @Test fun angleChangesTheViewWithoutChangingTheMeasurements() {
        val track = sides.first().track
        val replay = assertNotNull(CourtReplay.fromTracks(track,null,25.0,null))
        val frame = replay.frameAt(.2)
        val scene = ReplayScene(null,0,0,emptyList(),emptyList(),25.0)
        val end = scene.draw(frame,0.0,28.0,340.0,320.0)
        val side = scene.draw(frame,90.0,20.0,340.0,320.0)
        assertNotEquals(end.first().points,side.first().points)
        assertTrue(end.flatMap { it.points }.all { it.x in 0.0..340.0 && it.y in 0.0..320.0 })
        assertEquals(frame,replay.frameAt(.2))
    }

    @Test fun aHighClearStaysVisibleAtEveryCameraAngle() {
        val high = ReplayPoint(-2.4, 8.0, -4.1)
        val frame = ReplayFrame(1.0, null, null, high, listOf(high), 1, 1.0)
        val scene = ReplayScene(null,0,0,emptyList(),emptyList(),25.0)
        for (angle in listOf(0.0, 22.0, 90.0, 180.0)) {
            val shapes = scene.draw(frame,angle,28.0,320.0,250.0)
            assertTrue(shapes.flatMap { it.points }.all { it.x in 0.0..320.0 && it.y in 0.0..250.0 })
        }
    }

    @Test fun unusableTimelineFallsBackToBothTracksAtTheirOriginalFrameRate() {
        val near = PlayerTrack(listOf(PlayerSample(10, Point(1.0, 9.0)), PlayerSample(11, Point(2.0, 9.0))), 2, emptyMap())
        val far = PlayerTrack(listOf(PlayerSample(12, Point(1.0, 2.0))), 1, emptyMap())
        for (data in listOf(
            """{"firstFrame":10,"times":[],"flights":[]}""",
            """{"firstFrame":20,"times":[1.0,1.1,1.2],"flights":[]}""",
            """{"firstFrame":10,"times":[1.0,1.1],"flights":[]}""",
        )) {
            val replay = assertNotNull(CourtReplay.fromTracks(near, far, 25.0, data), data)
            assertFalse(replay.hasSourceTimes)
            assertEquals(0.40, replay.start, 0.00001)
            assertEquals(0.48, replay.end, 0.00001)
            assertNotNull(replay.frameAt(0.40).near)
            assertNotNull(replay.frameAt(0.48).far)
            assertEquals(0, replay.shotCount)
        }
    }

    @Test fun oldTrackUsesOnlyMeasuredPositionsAndSkipsLongGaps() {
        val track = PlayerTrack(listOf(PlayerSample(10,Point(3.05,9.7)),PlayerSample(50,Point(4.0,10.0))),2,emptyMap())
        val replay = assertNotNull(CourtReplay.fromTracks(track,null,25.0,null))
        assertEquals(3.0, assertNotNull(replay.frameAt(.4).near).z, .001)
        assertNull(replay.frameAt(.9).near)
        assertEquals(0, replay.shotCount)
        assertNull(CourtReplay.fromTracks(null,null,25.0,null))
    }

    @Test fun wideCheckRejectsAHighShuttleAndAProjectionNearTheLine() {
        val camera = assertNotNull(ReplayCamera.calibrate(marks, 1920, 1080))
        fun candidate(x: Double, h: Double) = camera.possibleWide(
            pixel(x-.4, h+.45, 6.4), pixel(x-.2, h+.25, 6.4), pixel(x, h, 6.4)
        )
        assertTrue(candidate(3.35, .1))
        assertFalse(candidate(2.63, .1))
        assertFalse(candidate(3.35, 3.5))
        val p = pixel(3.3, .1, 6.4)
        assertFalse(camera.possibleWide(p, p, p))
    }
}
