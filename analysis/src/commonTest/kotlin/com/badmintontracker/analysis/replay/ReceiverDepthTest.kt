package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.raw.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.*

class ReceiverDepthTest {
    @Test fun aSingleBadDepthBetweenFourConsistentSamplesIsRemovedInBothViews() {
        val clock = doubleArrayOf(3.0, 3.029, 3.066, 3.098, 3.132)
        val frames = clock.mapIndexed { i, t -> RawFrame(i + 17, t, null, emptyList(), emptyList()) }
        val raw = RawInference(RawHeader(2, 30.0, 5, 1920, 1080, "test"), frames)
        fun checkDepth(firstOffset: Double, expected: Double, deviation: Double = .30) {
            val samples = frames.mapIndexed { i, f ->
                val offset = if (i == 2) deviation else if (i == 0) firstOffset else 0.0
                PlayerSample(f.frame, Point(3.05, 1.7 + (f.timestamp - clock[2]) + offset))
            }
            val far = PlayerSelection(CourtSide.FAR, PlayerTrack(samples, 5, emptyMap()), emptyList())
            val replay = assertNotNull(CourtReplay.fromTracks(null, far.track, 30.0,
                Json.encodeToString(ReplayData(17, clock, emptyList()))))
            assertEquals(expected, assertNotNull(raw.receiverAt(far, clock[2])).z, .001)
            assertEquals(expected, assertNotNull(replay.frameAt(clock[2]).far).z, .001)
        }
        checkDepth(0.0, -5.0)
        checkDepth(.25, -4.85)
        // At this frame rate both of these steps are within the normal
        // motion bound. Retain the ordinary three-frame smoothing.
        checkDepth(0.0, -4.91, deviation = .18)
    }

    // The player moves 2 m/s towards the baseline then reverses while hidden.
    // The first and last intervals have different lengths. Track IDs start at 17.
    private fun gap(
        duration: Double,
        before: Double = 1.92,
        after: Double = 1.93,
        skipped: Boolean = false,
    ): Pair<ReplayPoint?, ReplayFrame> {
        val a = .04
        val b = a + duration
        val turn = a + duration / 2
        val times = if (skipped) doubleArrayOf(0.0, .02, a, turn, b, b+.035)
            else doubleArrayOf(0.0, a, turn, b, b+.035)
        val frames = times.mapIndexed { i, t -> RawFrame(17+i, t, null, emptyList(), emptyList()) }
        val raw = RawInference(RawHeader(2, 30.0, frames.size, 1920, 1080, "test"), frames)
        val samples = listOf(0.0 to before, a to 2.0, b to 2.0, b+.035 to after).map { (t, z) ->
            PlayerSample(frames.first { it.timestamp == t }.frame, Point(3.05, z+6.7))
        }
        val track = PlayerTrack(samples, samples.size, emptyMap())
        val player = PlayerSelection(CourtSide.NEAR, track, emptyList())
        val hit = TimedPoint(turn, ReplayPoint(.1, 1.3, 2.0))
        val flights = listOf(
            Flight(listOf(hit.copy(time = a), hit), 1.0, .1, recovered = true),
            Flight(listOf(hit, hit.copy(time = b)), 1.0, .1, recovered = true),
        )
        val replay = assertNotNull(CourtReplay.fromTracks(track, null, 30.0,
            Json.encodeToString(ReplayData(17, times, flights))))
        assertEquals(2.0, assertNotNull(replay.frameAt(a).near).z, 1e-8)
        assertEquals(2.0, assertNotNull(replay.frameAt(b).near).z, 1e-8)
        return raw.receiverAt(player, turn) to replay.frameAt(turn)
    }

    @Test fun nearTurnUsesSourceTimeAndMatchesPlayback() {
        val (contact, frame) = gap(.2)
        assertEquals(2.05, assertNotNull(contact).z, 1e-8)
        assertEquals(contact, frame.near)
        assertNull(frame.estimatedReceiver)
    }

    @Test fun longerGapKeepsTheCorrectionBoundedAndShowsOnlyTheMarker() {
        val (contact, frame) = gap(.4, 1.8, 1.825)
        assertEquals(2.1, assertNotNull(contact).z, 1e-8)
        assertNull(frame.near)
        assertEquals(contact, frame.estimatedReceiver)
    }

    @Test fun missingOrImplausibleVelocityFallsBackAndExcessiveLossIsRejected() {
        for ((contact, frame) in listOf(gap(.2, skipped = true), gap(.2, before = .8))) {
            assertEquals(2.0, assertNotNull(contact).z, 1e-8)
            assertEquals(contact, frame.near)
        }
        val (contact, frame) = gap(.5)
        assertNull(contact)
        assertNull(frame.estimatedReceiver)
    }

    @Test fun constantSpeedAndLateralMotionArePreservedOnAVariableClock() {
        fun sample(t: Double) = TimedPoint(t, ReplayPoint(t, 0.0, 3.0 - 2 * t))
        val at = sample(.19).point
        val moved = at.withNearMotion(sample(.08), sample(.37), .19, sample(.04), sample(.4))
        assertEquals(at.x, moved.x)
        assertEquals(at.z, moved.z, 1e-8)
    }

    @Test fun farCorrectionRequiresTheImmediateNeighboursAndKeepsSustainedMotion() {
        fun measured(indices: List<Int>, depths: List<Double>): Double {
            val frames = (0..4).map { i -> RawFrame(i, i / 60.0, null, emptyList(), emptyList()) }
            val raw = RawInference(RawHeader(2, 60.0, frames.size, 1920, 1080, "test"), frames)
            val samples = indices.zip(depths) { i, z -> PlayerSample(i, Point(3.20, 6.7 + z)) }
            val far = PlayerSelection(CourtSide.FAR, PlayerTrack(samples, samples.size, emptyMap()), emptyList())
            return assertNotNull(raw.receiverAt(far, frames[2].timestamp)).z
        }
        val spike = listOf(-5.0, -4.7, -5.0)
        assertEquals(-4.85, measured(listOf(1, 2, 3), spike), 1e-8)
        assertEquals(-4.7, measured(listOf(0, 2, 3), spike), 1e-8)
        assertEquals(-4.7, measured(listOf(1, 2, 4), spike), 1e-8)
        assertEquals(-4.7, measured(listOf(1, 2, 3), listOf(-4.75, -4.7, -4.65)), 1e-8)
    }

    @Test fun invalidMeasuredReceiverCannotBecomeAnEstimatedContact() {
        val frames = (0..2).map { i -> RawFrame(i, i / 30.0, null, emptyList(), emptyList()) }
        val raw = RawInference(RawHeader(2, 30.0, frames.size, 1920, 1080, "test"), frames)
        val samples = frames.map { f ->
            PlayerSample(f.frame, Point(if (f.frame == 1) Double.NaN else 3.0, 1.2))
        }
        val far = PlayerSelection(CourtSide.FAR, PlayerTrack(samples, samples.size, emptyMap()), emptyList())
        assertNull(raw.receiverAt(far, frames[1].timestamp))
    }
}
