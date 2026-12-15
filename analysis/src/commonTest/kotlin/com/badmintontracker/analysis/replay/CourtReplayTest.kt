package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.camera.*
import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.raw.*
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
        val frame = replay.frameAt(1.629)
        val shuttle = assertNotNull(frame.shuttle)
        assertEquals(3.17135, shuttle.y, .10)
        assertEquals(-1.42387, shuttle.z, .15)
        assertNotNull(frame.near)
        assertNotNull(frame.far)
        assertNull(replay.frameAt(2.4).shuttle)
        assertNull(replay.frameAt(2.4).near)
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

    @Test fun oldTrackUsesOnlyMeasuredPositionsAndSkipsLongGaps() {
        val track = PlayerTrack(listOf(PlayerSample(10,Point(3.05,9.7)),PlayerSample(50,Point(4.0,10.0))),2,emptyMap())
        val replay = assertNotNull(CourtReplay.fromTracks(track,null,25.0,null))
        assertEquals(3.0, assertNotNull(replay.frameAt(.4).near).z, .001)
        assertNull(replay.frameAt(.9).near)
        assertEquals(0, replay.shotCount)
        assertNull(CourtReplay.fromTracks(null,null,25.0,null))
    }
}
