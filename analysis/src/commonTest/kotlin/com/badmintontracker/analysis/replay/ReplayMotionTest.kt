package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.*
import kotlinx.serialization.json.Json
import kotlin.test.*

class ReplayMotionTest {
    // Perspective camera centred over the end line.
    private fun pixel(x: Double, y: Double, z: Double): Point {
        val d = 13 - (12*z + 5*y) / 13
        return Point(960 + 1200*x/d, 540 + 1200*(5*z - 12*y)/(13*d))
    }

    private val marks = COURT_KEYPOINT_POSITIONS.map { pixel(it.x-3.05, 0.0, it.y-6.7) }.let {
        CourtKeypoints(it[0],it[1],it[2],it[3],it[4],it[5],it[6],it[7],it[8],it[9],it[10],it[11])
    }
    private val camera = ReplayCamera.calibrate(marks,1920,1080)!!
    private val base = ReplayPoint(0.0,0.0,3.0)
    private fun pose(i: Int, swapped: Boolean = false, hidden: Boolean = false) = PlayerPose(
        i, i*.04, List(17) { k ->
            val side = if ((k%2==1) xor (k>=13 && swapped)) -1 else 1
            val y = when (k) {
                in 5..6 -> 1.42
                in 7..8 -> 1.15
                in 9..10 -> 1.05
                in 11..12 -> .89
                in 13..14 -> .49
                in 15..16 -> ANKLE_HEIGHT_M
                else -> 1.61
            }
            val w = when(k) { in 5..6->.2; in 7..8->.31; in 9..10->.49; in 11..12->.12; in 13..16->.22; else->.0 }
            pixel(w*side,y,3.0)
        }, List(17){ if(hidden && it==9) .1f else .9f }
    )

    private fun shifted(i: Int, dx: Double) = pose(i).let { p ->
        p.copy(keypoints = p.keypoints.map { Point(it.x + dx, it.y) })
    }

    @Test fun bothPathsMeetAtTheConfirmedContactWithoutMovingEvidence() {
        val times = DoubleArray(21) { it / 25.0 }
        val near = PlayerTrack(times.indices.map { PlayerSample(it, Point(3.05,9.7)) }, 21, emptyMap())
        val hit = RacketContact(.4, ReplayPoint(.0, 1.0, 3.0), ContactArm.RIGHT, ContactReach.RIGHT)
        val left = Flight((0..10).map {
            TimedPoint(times[it], hit.point.copy(x = -.1, z = 3.0 - (10-it)*.6))
        }, 2.0, .4)
        val right = Flight((10..20).map {
            TimedPoint(times[it], hit.point.copy(x = .1, z = 3.0 - (it-10)*.6))
        }, 2.0, .5)
        fun replay(outgoing: Flight = right, hits: List<RacketContact> = listOf(hit), cut: List<Int> = emptyList()): CourtReplay {
            val review = ReplayRally(.0,.8,.2,RallyAction(.0,.8), contacts = hits)
            val data = ReplayData(0,times,listOf(left,outgoing),listOf(review),timing = CourtTiming("test",emptyList(),cut))
            return assertNotNull(CourtReplay.fromTracks(near,null,25.0,Json.encodeToString(data)))
        }
        val result = replay()
        assertEquals(hit.point, result.frameAt(.4).shuttle)
        assertEquals(hit.point, result.frameAt(.45).trail.first())
        assertTrue(assertNotNull(result.frameAt(.398).shuttle).distance(hit.point) < .04)
        assertTrue(assertNotNull(result.frameAt(.402).shuttle).distance(hit.point) < .04)
        assertTrue(assertNotNull(result.frameAt(.36).shuttle).x in -.09..-.001)
        assertTrue(assertNotNull(result.frameAt(.44).shuttle).x in .001.. .09)
        assertEquals(left.path[5].point, result.frameAt(.2).shuttle)
        assertEquals(right.path[5].point, result.frameAt(.6).shuttle)
        assertEquals(listOf(left,right), result.evidenceFlights)
        val savedTrail = result.frameAt(.35).trail
        val snapshot = savedTrail.toList()
        result.frameAt(.7)
        assertEquals(snapshot, savedTrail)
        assertFailsWith<IndexOutOfBoundsException> { savedTrail[savedTrail.size] }
        for (other in listOf(replay(hits = emptyList()), replay(cut = listOf(10)),
            replay(right.copy(recovered = true)), replay(hits = listOf(hit.copy(point = base))))) {
            assertEquals(right.path.first().point, other.frameAt(.4).shuttle)
        }
        assertNull(replay(right.copy(path = right.path.drop(1))).frameAt(.42).shuttle)
    }

    @Test fun intraFrameMotionFollowsThePlayheadWhileEvidenceStaysOnTheSourceFrame() {
        val clock = doubleArrayOf(.0, .04, .08, .13, .16)
        val track = PlayerTrack(List(5) { PlayerSample(it, Point(3.05, 9.7)) }, 5, emptyMap())
        val flight = Flight(listOf(TimedPoint(.08, base), TimedPoint(.13, base.copy(x = 1.0))), .0, .0)
        fun replay(flights: List<Flight>) = assertNotNull(CourtReplay.fromTracks(track, null, 25.0,
            Json.encodeToString(ReplayData(0, clock, flights))))
        val court = replay(emptyList())
        val scene = ReplayScene(marks, 1920, 1080, List(5) { shifted(it, it * 8.0) }, emptyList(), 25.0)
        fun draw(t: Double) = scene.draw(court.frameAt(t), 0.0, 20.0, 720.0, 480.0).flatMap { it.points }
        assertEquals(.08, court.frameAt(.105).timestamp)
        assertTrue(draw(.085) != draw(.105))
        val fitted = replay(listOf(flight))
        assertEquals(.5, assertNotNull(fitted.frameAt(.105).shuttle).x, 1e-6)
        assertNull(fitted.frameAt(.14).shuttle)
    }

    @Test fun jointFilteringIsContinuousOnBothSidesOfARecordedPoseAndRepeatableOnSeek() {
        val body = ReplayBody(camera, List(64) { shifted(it, if (it == 3) 15.0 else .0) }, 25.0)
        fun shoulder(t: Double) = assertNotNull(body.sample(t, base)[5])
        val centre = shoulder(.12)
        assertTrue(shoulder(.118).distance(centre) < .005)
        assertTrue(shoulder(.122).distance(centre) < .005)
        for (i in 8..58) shoulder(i * .04)
        assertEquals(centre, shoulder(.12))
    }

    @Test fun dampAlternatingAnchorNoiseOnBothSidesWithoutMovingTheTrack() {
        fun track(y: Double) = PlayerTrack(List(11) {
            val dx = if (it % 2 == 0) .05 else -.05
            PlayerSample(it, Point(3.05 + dx, y + dx))
        }, 11, emptyMap())
        val near = track(9.7)
        val replay = assertNotNull(CourtReplay.fromTracks(near, track(3.7), 25.0, null))
        val a = replay.frameAt(.16)
        val b = replay.frameAt(.20)
        assertTrue(assertNotNull(a.near).distance(assertNotNull(b.near)) < .035)
        assertTrue(assertNotNull(a.far).distance(assertNotNull(b.far)) < .035)
        assertEquals(3.1, near.samples[4].courtPosition.x, 1e-6)
    }

    @Test fun aBriefLeftRightLabelFlipDoesNotCrossThePlayersLegs() {
        val poses = List(10){ pose(it, swapped = it in 3..5) }
        val result = ReplayBody(camera,poses,25.0).sample(.16,base)
        assertTrue(assertNotNull(result[15]).x < -.1)
        assertTrue(assertNotNull(result[14]).x > .1)
        assertTrue(assertNotNull(result[16]).y in .0.. .15)
        assertTrue(poses[4].keypoints[15].x > 960)
    }

    @Test fun sourceTimeVelocityIsPreservedAndTurnsNeverOvershoot() {
        val clock = doubleArrayOf(.0, .035, .069, .11, .142, .18, .22, .254, .29)
        val track = PlayerTrack(clock.mapIndexed { i, t -> PlayerSample(i, Point(3.05 + t * 2, 9.7 - t)) },
            clock.size, emptyMap())
        val court = assertNotNull(CourtReplay.fromTracks(track, null, 30.0,
            Json.encodeToString(ReplayData(0, clock, emptyList()))))
        for (i in 0..24) {
            val t = .11 + .004 * i
            val p = assertNotNull(court.frameAt(t).near)
            assertEquals(2 * t, p.x, 1e-6)
            assertEquals(3 - t, p.z, 1e-6)
        }
        val turn = PlayerTrack(List(9) {
            PlayerSample(it, Point(3.05 + minOf(it, 8 - it) * .14, 9.7))
        }, 9, emptyMap())
        val replay = assertNotNull(CourtReplay.fromTracks(turn, null, 25.0, null))
        val peak = assertNotNull(replay.frameAt(.16).near).x
        for (i in 120..200) assertTrue(assertNotNull(replay.frameAt(i / 1000.0).near).x <= peak)
    }

    @Test fun aSupportedDepthStepAtTheEdgeOfAnOcclusionDoesNotHoldThenTeleport() {
        val depths = listOf(3.5, 3.45, 3.25, 2.68, 2.55, 2.5)
        val far = PlayerTrack(depths.mapIndexed { i, y ->
            PlayerSample(if (i < 5) i else 10, Point(3.05, y))
        }, 11, emptyMap())
        val replay = assertNotNull(CourtReplay.fromTracks(null, far, 25.0, null))
        fun depth(t: Double) = assertNotNull(replay.frameAt(t).far).z
        val start = depth(.08)
        val end = depth(.12)
        assertTrue(depth(.10) in (end + .04)..(start - .04))
        assertTrue(start - end < .44)
    }

    @Test fun aNoisyLastFootfallCanSettleButCannotPullATrackThroughACutOrIdentityJump() {
        fun court(last: Double, breaks: List<Int> = emptyList()): CourtReplay {
            val depths = listOf(2.0, 2.08, 2.17, last)
            val far = PlayerTrack(depths.mapIndexed { i, y -> PlayerSample(i, Point(3.05, y)) },
                depths.size, emptyMap())
            val data = ReplayData(0, DoubleArray(4) { it / 30.0 }, emptyList(),
                timing = CourtTiming("run", emptyList(), breaks))
            return assertNotNull(CourtReplay.fromTracks(null, far, 30.0, Json.encodeToString(data)))
        }
        val supported = court(1.37)
        val a = assertNotNull(supported.frameAt(2.0 / 30).far)
        val mid = assertNotNull(supported.frameAt(2.5 / 30).far)
        val b = assertNotNull(supported.frameAt(.1).far)
        assertTrue(a.z > mid.z && mid.z > b.z)
        assertTrue(b.z <= 1.37 - 6.7 + .250001)
        assertEquals(2.17 - 6.7, assertNotNull(court(4.8).frameAt(2.5 / 30).far).z, 1e-6)
        val cut = court(1.37, listOf(3))
        assertEquals(2.17 - 6.7, assertNotNull(cut.frameAt(2.5 / 30).far).z, 1e-6)
        assertNull(cut.frameAt(.1).far)
    }

    @Test fun fillOnlyShortBracketedGapsAndKeepUnseenJointsHidden() {
        val body = ReplayBody(camera,listOf(pose(0),pose(2,true),pose(10)),25.0)
        assertNotNull(body.sample(.04,base)[6])
        assertNull(body.sample(.20,base)[6])
        val missing = ReplayBody(camera,List(6){ pose(it,hidden=true) },25.0)
        assertNull(missing.sample(.08,base)[9])
    }

    @Test fun feetStandWhereTheAnklesAreOnBothSidesOfTheNet() {
        for (centre in listOf(-3.0, 3.0)) {
            fun legs(left: Double, right: Double, hidden: Boolean = false): List<ReplayPoint?> {
                val pose = pose(0).copy(
                    keypoints = pose(0).keypoints.take(15) +
                        listOf(pixel(-.2, ANKLE_HEIGHT_M, left), pixel(.2, ANKLE_HEIGHT_M, right)),
                    confidence = List(17) { if (hidden && it == 15) .1f else .95f },
                )
                return ReplayBody(camera, listOf(pose), 25.0).sample(.0, base.copy(z = centre))
            }
            val step = legs(centre - .1, centre + .3)
            assertEquals(centre - .1, assertNotNull(step[15]).z, .001)
            assertEquals(centre + .3, assertNotNull(step[16]).z, .001)
            val lunge = legs(centre + 1.0, centre - 1.0)
            assertEquals(centre + .62, assertNotNull(lunge[15]).z, .001)
            assertEquals(centre - .62, assertNotNull(lunge[16]).z, .001)
            val single = legs(centre, centre + .2, hidden = true)
            assertNull(single[15])
            assertEquals(centre + .2, assertNotNull(single[16]).z, .001)
        }
    }

    @Test fun shortGapsInterpolateAtSourceTimesButJumpsNeverDo() {
        val near = PlayerTrack(listOf(PlayerSample(0,Point(3.05,9.7)),PlayerSample(2,Point(3.25,9.7)),
            PlayerSample(4,Point(5.25,9.7))),3,emptyMap())
        val replay = assertNotNull(CourtReplay.fromTracks(near,null,25.0,null))
        assertEquals(.1,assertNotNull(replay.frameAt(.04).near).x,.001)
        assertTrue((replay.frameAt(.12).near?.x ?: 0.0)<.3)
    }

    @Test fun dampFarDepthNoiseOnPlaybackOnlyAndInterpolateTheSameEndpoints() {
        val far = PlayerTrack(listOf(PlayerSample(0, Point(3.05, 2.0)), PlayerSample(1, Point(3.15, 2.4)),
            PlayerSample(2, Point(3.05, 2.0))), 3, emptyMap())
        val near = PlayerTrack(far.samples.map { PlayerSample(it.frame, Point(3.05, it.courtPosition.y + 7)) },
            3, emptyMap())
        val replay = assertNotNull(CourtReplay.fromTracks(near, far, 25.0, null))
        val frame = replay.frameAt(.04)
        assertEquals(-4.5, assertNotNull(frame.far).z, 1e-6)
        assertEquals(.1, assertNotNull(frame.far).x, 1e-6)
        assertEquals(2.7, assertNotNull(frame.near).z, 1e-6)
        assertEquals(-4.6, assertNotNull(replay.frameAt(.02).far).z, 1e-6)
        assertEquals(-4.6, assertNotNull(replay.frameAt(.06).far).z, 1e-6)
        assertEquals(frame, replay.frameAt(.04))
        assertEquals(2.4, far.samples[1].courtPosition.y)
    }

    @Test fun farDepthRespectsTheSourceClockGapsAndRealMovement() {
        fun depth(times: DoubleArray, y: Double, end: Double = 2.0, x: Double = 3.05): Double {
            val track = PlayerTrack(listOf(PlayerSample(10, Point(3.05, 2.0)),
                PlayerSample(11, Point(x, y)), PlayerSample(10 + times.lastIndex, Point(3.05, end))),
                times.size, emptyMap())
            val encoded = Json.encodeToString(ReplayData(10, times, emptyList()))
            val replay = assertNotNull(CourtReplay.fromTracks(null, track, 60.0, encoded))
            return assertNotNull(replay.frameAt(times[1]).far).z + 6.7
        }
        val clock = doubleArrayOf(.0, .02, .06)
        assertEquals(2.1, depth(clock, 2.1, 2.3), 1e-6) // constant speed
        assertEquals(2.2, depth(clock, 2.3, 2.3), 1e-6)
        assertEquals(2.55, depth(clock, 2.8), 1e-6) // capped at 25 cm
        assertEquals(3.5, depth(clock, 3.5), 1e-6) // implausible depth jump
        assertEquals(2.3, depth(clock, 2.3, x = 4.5), 1e-6)
        assertEquals(2.3, depth(clock, 2.3, end = 4.0), 1e-6)
        assertEquals(2.3, depth(doubleArrayOf(.0, .02, .03, .06), 2.3), 1e-6)
        assertEquals(2.3, depth(doubleArrayOf(.0, .02, .12), 2.3), 1e-6)
    }

    @Test fun aShortOcclusionShowsOnlyAnEstimatedBaseBetweenPlausibleEndpoints() {
        val track = PlayerTrack(listOf(PlayerSample(0,Point(3.05,9.7)),PlayerSample(6,Point(3.65,9.7)),
            PlayerSample(13,Point(5.95,9.7)),PlayerSample(22,Point(5.95,9.7))),4,emptyMap())
        val replay = assertNotNull(CourtReplay.fromTracks(track,null,25.0,null))
        assertEquals(.30, assertNotNull(replay.frameAt(.12).near).x,.001)
        assertNull(replay.frameAt(.4).near)
        assertNull(replay.frameAt(.68).near)
    }

    @Test fun aSideViewHasDepthAndACompletePlayerHasShoesAndJersey() {
        val scene = ReplayScene(marks,1920,1080,List(5){pose(it)},emptyList(),25.0)
        val frame = ReplayFrame(.08,base,null,null,emptyList(),0,null)
        val view = scene.draw(frame,90.0,18.0,800.0,520.0)
        val empty = scene.draw(frame.copy(near=null),90.0,18.0,800.0,520.0)
        val body = view.filterNot { shape -> empty.any { it.points == shape.points } }
        assertTrue(body.count { it.points.size>=3 && it.width == 0.0 }>=4)
        assertTrue(body.flatMap { it.points }.all { it.x.isFinite() && it.y.isFinite() })
    }
}
