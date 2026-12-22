package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.PlayerSample
import com.badmintontracker.analysis.player.PlayerTrack
import kotlinx.serialization.json.Json
import kotlin.test.*

class ReplayVisibilityTest {
    private val times = doubleArrayOf(1.0, 1.031, 1.067, 1.104, 1.14, 1.18)
    private fun replay(breaks: List<Int>, recovered: Boolean = false): CourtReplay {
        fun player(depth: Double) = PlayerTrack(listOf(
            PlayerSample(17, Point(3.0, depth)), PlayerSample(20, Point(3.15, depth)),
        ), times.size, emptyMap())
        val turn = TimedPoint(times[2], ReplayPoint(.0, 1.3, 2.0))
        val flights = if (recovered) listOf(
            Flight(listOf(turn.copy(time = times[0]), turn), 1.0, .1, true),
            Flight(listOf(turn, turn.copy(time = times[3])), 1.0, .1, true),
        ) else emptyList()
        val data = ReplayData(17, times, flights, timing = CourtTiming("run", emptyList(), breaks))
        return assertNotNull(CourtReplay.fromTracks(player(8.7), player(3.0), 30.0, Json.encodeToString(data)))
    }

    @Test fun aLostCameraBlocksBothPlayersEvenInsideTheOneFrameHold() {
        val r = replay(listOf(18))
        assertNotNull(r.frameAt(times[0]).near)
        for (t in listOf(1.031, 1.052, 1.067)) {
            assertNull(r.frameAt(t).near)
            assertNull(r.frameAt(t).far)
        }
        assertNotNull(r.frameAt(times[3]).far)
        assertNull(replay(listOf(21)).frameAt(times[4]).near)
    }

    @Test fun recoveryCannotRestoreAMarkerThroughCameraLoss() {
        val frame = replay(listOf(18), recovered = true).frameAt(times[2])
        assertTrue(frame.recovered)
        assertNull(frame.near)
        assertNull(frame.estimatedReceiver)
    }

    @Test fun shortPoseLossOnAContinuousCameraStillInterpolates() {
        val r = replay(emptyList())
        assertNotNull(r.frameAt(times[1]).near)
        assertNotNull(r.frameAt(times[2]).far)
    }

    @Test fun labelsSeparateMeasuredEstimatedLostAndUnrecordedPositions() {
        val r = replay(emptyList())
        assertEquals("Near", r.frameAt(1.0).nearLabel)
        assertEquals("Far", r.frameAt(1.010).farLabel)
        assertEquals("Far est.", r.frameAt(times[1]).farLabel)
        assertEquals("Near est.", r.frameAt(times[4]).nearLabel)
        assertEquals("Near lost", r.frameAt(times[5]).nearLabel)
        assertEquals("Far lost", replay(listOf(18)).frameAt(times[1]).farLabel)
        val near = PlayerTrack(listOf(
            PlayerSample(0, Point(3.0, 9.0)), PlayerSample(1, Point(2.9, 9.0)),
        ), 2, emptyMap())
        val legacy = assertNotNull(CourtReplay.fromTracks(near, null, 25.0, null))
        assertNull(legacy.frameAt(.04).farLabel)
        assertEquals("Near", legacy.frameAt(.04).nearLabel)
    }
}
