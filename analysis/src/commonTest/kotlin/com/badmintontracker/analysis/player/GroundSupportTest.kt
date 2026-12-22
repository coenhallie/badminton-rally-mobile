package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.replay.*
import kotlinx.serialization.json.Json
import kotlin.test.*

class GroundSupportTest {
    private val times = DoubleArray(151) { it / 25.0 }
    private val window = RallyWindow(1, 0.0, 6.0)

    private fun track(point: (Int) -> Point?) = PlayerTrack(
        times.indices.mapNotNull { f -> point(f)?.let { PlayerSample(f, it) } }, times.size, emptyMap()
    )

    private fun analyze(near: PlayerTrack?, far: PlayerTrack, breaks: List<Int> = emptyList(), cloud: Boolean = false):
        Pair<CourtReplay, CourtAnalysis> {
        val data = ReplayData(0, times, emptyList(), listOf(ReplayRally(0.0, 6.0, 0.0, RallyAction(0.0, 6.0))),
            timing = CourtTiming("test", listOf(DetectorBounds(0.0, 6.0, 0.0, 6.0)), breaks))
        val replay = assertNotNull(CourtReplay.fromTracks(near, far, 25.0, Json.encodeToString(data)))
        return replay to CourtAnalysis(near, far, 25.0, replay, listOf(window), cloud, "")
    }

    @Test fun shortImplausibleRearReversalIsOnlyAnEstimate() {
        val far = track { i -> Point(2.0, when (i) {
            48, 52 -> .1
            49, 51 -> -.65
            50 -> -1.2
            else -> .55
        }) }
        val (replay, study) = analyze(null, far)
        assertEquals(.55 - 6.7, assertNotNull(replay.frameAt(2.0).far).z, .001)
        val observed = study.heat(CourtSide.FAR, true, false)
        val estimated = study.heat(CourtSide.FAR, true, true)
        assertEquals(.2, estimated.estimatedSeconds, 1e-6)
        assertEquals(.2, assertNotNull(observed.unknownSeconds), 1e-6)
        assertEquals(146, study.player(CourtSide.FAR)!!.bases.rallies.single().samples)
        assertEquals(151, far.samples.size)
    }

    /** The far player's depths in seven frames of a jump, from a phone 2.3 m up. */
    @Test fun aJumpSeenFromALowCameraIsOnlyAnEstimate() {
        fun estimated(vararg depths: Double): Double {
            val far = track { i -> Point(2.0, depths.toList().getOrElse(i - 47) { .5 }) }
            return analyze(null, far).second.heat(CourtSide.FAR, true, true).estimatedSeconds
        }
        assertEquals(.2, estimated(.38, .09, .19, -.31, .35, .38, .64), 1e-6)
        assertEquals(0.0, estimated(.38, .09, .19, -.2, .35, .38, .64), 1e-6)
    }

    @Test fun aLungeARealRetreatAndACameraGapAreNotReplacedByAnArc() {
        val lunge = track { i -> Point(2.0, if (i == 50) 5.8 else 4.8) }
        val retreat = track { i -> Point(2.0, -.7 + minOf(12, kotlin.math.abs(i - 50)) * .18) }
        val broken = track { i -> Point(2.0, if (i == 50) -1.2 else .55) }
        for ((far, cuts) in listOf(lunge to emptyList(), retreat to emptyList(), broken to listOf(50))) {
            val (_, study) = analyze(null, far, cuts)
            assertEquals(far.samples, study.player(CourtSide.FAR)!!.track.samples)
        }
    }

    @Test fun onlyRemoveAFalseOpeningWhenBothTracksDisappearAndReappearElsewhere() {
        val near = track { i -> when {
            i < 20 -> Point(4.9, 14.2)
            i < 33 -> null
            else -> Point(3.0, 9.9)
        } }
        val far = track { i -> when {
            i <= 25 -> Point(1.0, 4.5 - .8 * (i - 18).coerceAtLeast(0))
            i < 33 -> null
            else -> Point(4.0, 3.0)
        } }
        val study = analyze(near, far).second
        assertEquals(listOf(window.copy(startSeconds = times[33])), study.windows)
        assertEquals(118, study.player(CourtSide.NEAR)!!.bases.rallies.single().samples)
        assertEquals(118, study.player(CourtSide.FAR)!!.bases.rallies.single().samples)
        for (side in CourtSide.entries) {
            val whole = study.heat(side, false, true)
            assertEquals(118 * .04, whole.observedSeconds, 1e-6)
            assertEquals(33 * .04, assertNotNull(whole.unknownSeconds), 1e-6)
        }
        assertEquals(listOf(window), analyze(null, far).second.windows)
        assertEquals(listOf(window), analyze(near, far, cloud = true).second.windows)
        val steady = track { Point(3.0, 9.9) }
        assertEquals(listOf(window), analyze(steady, far).second.windows)
    }

    @Test fun suddenIdentityChangeAddsNeitherDistanceNorSpeed() {
        val near = track { i -> Point(if (i < 50) 1.0 else 4.0, 10.0) }
        val p = movementProfile(near, 25.0, listOf(window), CourtSide.NEAR)
        assertEquals(0.0, p.medianRallyPathM)
        assertEquals(0.0, p.medianPeakSpeedMps)
    }
}
