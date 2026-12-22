package com.badmintontracker.shared.local

import com.badmintontracker.analysis.replay.*
import com.badmintontracker.analysis.raw.*
import com.badmintontracker.shared.prefs.RacketArm
import kotlin.test.*

class RallyPredictionsTest {
    @Test fun rejectPoseOnlyCapturesBeforeTheyLookLikeMissedRallies() {
        val raw = RawInference(RawHeader(2, 25.0, 1, 640, 480, "pose"),
            listOf(RawFrame(0, 0.0, null, emptyList(), emptyList())))
        assertFailsWith<IllegalArgumentException> { RallyPredictions.validate(raw) }
        val emptyDetection = raw.frames.first().copy(shuttle = RawShuttle(0f, 0f, 0f, false))
        RallyPredictions.validate(raw.copy(frames = listOf(emptyDetection)))
        assertFailsWith<IllegalArgumentException> {
            RallyPredictions.validate(raw.copy(header = raw.header.copy(totalFrames = 2), frames = listOf(emptyDetection)))
        }
    }

    private val hit = RacketContact(3.0, ReplayPoint(1.5, 1.1, 5.0), ContactArm.RIGHT, ContactReach.LEFT)
    private val movement = ReceiverMovement(true, 3.0, 1.1, .3, .6, .1, .2, ReturnPressure.PLAYABLE)
    private val ending = RallyEnding("x", 1.0, 4.0, true, false, null, null, movement,
        EndingCue(EndingKind.NET, 3.9), "Near · midcourt · centre", listOf(hit))
    private val setup = MatchSetup(listOf(CourtEnds(0.0, "p1"), CourtEnds(2.0, "p2")), p2Hand = RacketArm.RIGHT)

    @Test fun exportUsesStablePlayerAtArrivalAndSeparatesFeetFromShuttle() {
        val row = RallyPredictions.estimate(ending, setup)
        assertEquals("p2", row["actor"])
        assertEquals("unforced", row["pressure"])
        assertEquals("net", row["outcome"])
        assertEquals("3.0", row["last_contact_s"])
        assertEquals("midcourt", row["base_depth"])
        assertEquals("centre", row["base_side"])
        assertEquals("rear", row["contact_depth"])
        assertEquals("right", row["contact_side"])
        assertEquals("backhand", row["stroke"])
    }

    @Test fun aNeutralLineCheckOrApproachIsNotAnErrorOrLastStroke() {
        for (cue in listOf(null, EndingCue(EndingKind.SIDELINE, 3.9))) {
            val row = RallyPredictions.estimate(ending.copy(cue = cue), setup)
            for (key in listOf("pressure", "actor", "outcome", "stroke", "last_contact_s")) assertNull(row[key])
        }
    }

    @Test fun neitherAHitOnTheOtherSideNorAnEarlierOneIsTheTerminalContact() {
        for (other in listOf(hit.copy(time = 2.5), hit.copy(point = hit.point.copy(z = -5.0)))) {
            val row = RallyPredictions.estimate(ending.copy(contacts = listOf(other)), setup)
            assertEquals("net", row["outcome"])
            for (key in listOf("last_contact_s", "contact_depth", "stroke", "base_depth")) assertNull(row[key])
        }
    }

    @Test fun noSideMappingLeavesIdentityUnresolvedWithoutHidingACall() {
        val row = RallyPredictions.estimate(ending, MatchSetup())
        assertNull(row["actor"])
        assertNull(row["stroke"])
        assertEquals("unforced", row["pressure"])
        assertFailsWith<IllegalArgumentException> { MatchSetup(listOf(CourtEnds(0.0, "p3"))) }
        assertFailsWith<IllegalArgumentException> { MatchSetup(listOf(CourtEnds(1.0, "p1"), CourtEnds(1.0, "p2"))) }
    }
}
