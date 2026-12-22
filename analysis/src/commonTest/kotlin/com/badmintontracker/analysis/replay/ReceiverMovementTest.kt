package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.PlayerSample
import com.badmintontracker.analysis.player.PlayerTrack
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.*

class ReceiverMovementTest {
    @Test fun aFastIncomingShotNeedsTwoContactsAndSustainedClosureToIndicatePressure() {
        val times = DoubleArray(26) { it * .04 }
        val path = (0..12).map { i ->
            val f = i / 12.0
            TimedPoint(times[i], ReplayPoint(0.0, 2.7 - 1.9 * f, -4.0 + 7 * f))
        }
        val action = RallyAction(0.0, 1.0, cue = EndingCue(EndingKind.NET, times[18]))
        fun result(hit: Boolean = true, moving: Boolean = true, gap: Boolean = false, later: Boolean = false): ReceiverMovement? {
            val contacts = (if (hit) listOf(path.first(), path.last()) else listOf(path.first())).map {
                RacketContact(it.time, it.point, ContactArm.RIGHT, ContactReach.RIGHT)
            }
            val windows = when {
                gap -> listOf(VideoContactWindow(.20, .24, .28, false))
                later -> listOf(VideoContactWindow(times[16], times[17], times[18], false))
                else -> emptyList()
            }
            val rally = ReplayRally(0.0, 1.0, 0.0, action, contacts, windows)
            val flight = Flight(path, 1.0, .15)
            val samples = times.indices.map { i ->
                val x = if (moving) .35 + 3.4 * (.48 - times[i]).coerceAtLeast(0.0) else .35
                PlayerSample(i, Point(3.05 + x, 9.7))
            }
            val replay = CourtReplay.fromTracks(PlayerTrack(samples, samples.size, emptyMap()), null, 25.0,
                Json.encodeToString(ReplayData(0, times, listOf(flight), listOf(rally))))
            return assertNotNull(replay).rallyEnding(0)?.receiver
        }
        assertEquals(ReturnPressure.PRESSURED, result()?.pressure)
        assertEquals(ReturnFactor.SHORT_FLIGHT, result()?.factor)
        assertNull(result(hit = false))
        assertNull(result(gap = true))
        assertNull(result(later = true))
        assertNotEquals(ReturnPressure.PLAYABLE, result(moving = false)?.pressure)
    }

    private fun replay(
        far: Boolean = false,
        tail: Double = .1,
        height: Double = .9,
        startDepth: Double = -3.0,
        wide: Boolean = false,
        action: Boolean = true,
        omit: IntRange = IntRange.EMPTY,
        returnTime: Double? = null,
        contact: Boolean = false,
        laterWindow: Boolean = false,
        recovered: Boolean = false,
        end: FlightEnd = FlightEnd.PLAYER,
        x: (Double) -> Double = { .2 },
    ): CourtReplay {
        // One-based frame IDs, variable frame rate and a nonzero presentation clock.
        val times = DoubleArray(41) { 5.0 + it * .04 + ((it + 1) % 2) * .005 }
        val side = if (far) -1 else 1
        val path = (0..25).map { i ->
            val f = times[i] - 5
            TimedPoint(times[i], ReplayPoint(0.0, height + 4 * f * (1 - f), (startDepth + (3 - startDepth) * f) * side))
        }
        val samples = times.indices.filterNot { it in omit }.map { i ->
            PlayerSample(i + 1, Point(3.05 + x(times[i] - 6), 6.7 + side * 3.0))
        }
        val track = PlayerTrack(samples, samples.size, emptyMap())
        val evidence = if (action) RallyAction(5.0, 6.0 + tail, wide, returnTime = returnTime) else null
        val hits = if (contact) listOf(RacketContact(6.0,path.last().point,ContactArm.RIGHT,ContactReach.RIGHT)) else emptyList()
        val gaps = if (laterWindow) listOf(VideoContactWindow(times[32],times[33],times[34],false)) else emptyList()
        val rally = ReplayRally(5.0, 6.0 + tail, 5.0, evidence,hits,gaps)
        val data = ReplayData(1, times, listOf(Flight(path, 1.0, .25, recovered, end)), listOf(rally))
        return assertNotNull(CourtReplay.fromTracks(if (far) null else track, if (far) track else null,
            30.0, Json.encodeToString(data)))
    }

    @Test fun recoveredFlightsRemainVisibleWithoutSuggestingPressureOrAnOrigin() {
        val base = replay()
        val review = replay(recovered = true)
        assertNotNull(base.rallyEnding(0)?.receiver)
        assertNull(review.rallyEnding(0)?.receiver)
        assertEquals(base.frameAt(5.5).shuttle, assertNotNull(review.frameAt(5.5).shuttle))
        assertTrue(review.frameAt(5.5).recovered)
        assertFalse(review.frameAt(6.2).recovered)
        assertNull(review.originZone(1))
        assertEquals(base.rallyEnding(0)?.key, review.rallyEnding(0)?.key)
    }

    @Test fun nobodyReceivesAShuttleThatLandsOrFallsFromTheNet() {
        for (end in listOf(FlightEnd.FLOOR, FlightEnd.NET)) {
            val r = replay(end = end)
            assertNull(r.rallyEnding(0)?.receiver, "$end")
            assertEquals(1, r.frameAt(5.5).shot)
            assertNotNull(r.originZone(1), "the player who hit it is known")
        }
    }

    @Test fun measuresTheReceiverBeforeArrivalAndIgnoresRecoveryAfterIt() {
        val r = replay(far = true, tail = .4) { t ->
            if (t > 0) 3.0 else .3 - 3.5 * t.coerceAtLeast(-.6)
        }
        val entry = assertNotNull(r.rallyEnding(0))
        val movement = assertNotNull(entry.receiver)
        assertFalse(movement.near)
        assertEquals(ReturnPressure.PRESSURED, movement.pressure)
        assertEquals(6.0, movement.arrival, .001)
        assertEquals(6.4, entry.finish, .001)
        assertTrue(movement.displacement in 1.75..2.2)
        assertTrue(movement.finalDisplacement in .5.. .85)
    }

    @Test fun aContinuousApproachIsJudgedOnActualTimeBetweenSmoothedPositions() {
        val r = replay { t -> .25 - 2.8 * t.coerceIn(-.6, 0.0) }
        assertEquals(ReturnPressure.PRESSURED, r.rallyEnding(0)?.receiver?.pressure)
    }

    @Test fun steadyReceiverWithTimeToSettleCanGetAPlayableHint() {
        val movement = assertNotNull(replay().rallyEnding(0)?.receiver)
        assertTrue(movement.near)
        assertEquals(ReturnPressure.PLAYABLE, movement.pressure)
        assertEquals(0.0, movement.displacement, .001)
    }

    @Test fun arrivalWithTimeToStopIsDifferentFromALateLunge() {
        val r = replay { t -> .25 + 5.0 * (-t - .25).coerceIn(0.0, .35) }
        assertEquals(ReturnPressure.UNCLEAR, r.rallyEnding(0)?.receiver?.pressure)
    }

    @Test fun rejectsMissingOrConflictingShuttleEvidence() {
        for (r in listOf(replay(action = false), replay(wide = true), replay(tail = .8),
            replay(height = 4.2), replay(height = .05), replay(startDepth = 2.0))) {
            assertNull(r.rallyEnding(0)?.receiver)
        }
    }

    @Test fun ignoresOcclusionsWrongDistancesAndTrackJumps() {
        assertNull(replay(omit = 14..20).rallyEnding(0)?.receiver)
        assertNull(replay(omit = 22..25).rallyEnding(0)?.receiver)
        assertNull(replay { 2.8 }.rallyEnding(0)?.receiver)
        assertNull(replay { t -> if (t < -.2) 2.0 else 0.0 }.rallyEnding(0)?.receiver)
    }

    @Test fun lateSprintAfterWaitingIsNotEnoughToBlameOpponentPressure() {
        for (far in listOf(false, true)) {
            val late = replay(far = far) { t -> .15 - 6.0 * t.coerceIn(-.3,0.0) }
            val movement = assertNotNull(late.rallyEnding(0)?.receiver)
            assertTrue(movement.displacement / movement.movementSeconds > 2.5)
            assertEquals(ReturnPressure.UNCLEAR, movement.pressure)
            assertTrue(movement.lateSurge)
        }
    }

    @Test fun onlyASupportedFinalReturnCanExtendThePressureReview() {
        fun movement(at: Double? = 6.0, hit: Boolean = true, later: Boolean = false) =
            replay(tail = .6, returnTime = at, contact = hit, laterWindow = later).rallyEnding(0)?.receiver
        assertEquals(6.0, movement()?.arrival)
        assertNull(movement(at = null))
        assertNull(movement(at = 5.9))
        assertNull(movement(hit = false))
        assertNull(movement(later = true))
    }
}
