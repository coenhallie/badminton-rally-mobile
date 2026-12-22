package com.badmintontracker.shared.local

import com.badmintontracker.analysis.replay.*
import com.russhwolf.settings.MapSettings
import kotlin.test.*

class EndingReviewTest {
    private val movement = ReceiverMovement(true, 3.2, 1.1, .05, .55, .02, .18, ReturnPressure.PLAYABLE)
    private val net = EndingCue(EndingKind.NET, 3.6)
    private val call = RallyDecision().choose("Outcome", "Net").choose("Player", "Near")

    @Test fun pressureIsOnlyLinkedToAnErrorWithEvidenceForThatPlayer() {
        assertEquals("Near · Possible unforced error", EndingReview(net, movement, null).suggestion)
        val pressed = movement.copy(near = false, pressure = ReturnPressure.PRESSURED)
        assertEquals("Far · Possible forced error", EndingReview(net.copy(kind = EndingKind.LONG), pressed, null).suggestion)
        assertNull(EndingReview(net, null, null).suggestion)
        assertNull(EndingReview(net, movement.copy(pressure = ReturnPressure.UNCLEAR), null).suggestion)
        assertNull(EndingReview(net.copy(kind = EndingKind.SIDELINE), movement, null).suggestion)
        assertNull(EndingReview(net, movement, call.choose("Outcome", "Winner")).suggestion)
        assertNull(EndingReview(net, movement, call).suggestion)
        assertNotNull(PressureReview(movement, call).suggestion)
        assertNull(PressureReview(pressed, call).suggestion)
        assertNull(PressureReview(movement, call.choose("Opportunity", "Pressured")).suggestion)
        assertTrue(call.summary.contains("Pressure unclear"))
    }

    @Test fun separateCoverageFromAgreementAndCountDisagreementsWithNonErrors() {
        var owner = "user"
        val book = assertNotNull(RallyReviews(MapSettings()) { owner }.forVideo("match", false))
        val kinds = listOf(EndingKind.WIDE, EndingKind.NET, EndingKind.LONG, EndingKind.NET,
            EndingKind.BASELINE, EndingKind.SIDELINE, null, EndingKind.WIDE)
        val calls = listOf("Out", "Net", "Winner", "Missed return", "Out", "Winner", "Net", "Unclear")
        val endings = kinds.mapIndexed { i, kind ->
            assertTrue(book.save("$i", RallyDecision().choose("Outcome", calls[i])))
            RallyEnding("$i", 2.0, 4.0, true, kind == EndingKind.WIDE, null, null, cue = kind?.let { EndingCue(it, 3.6) })
        }
        fun report() = book.reviewReport((endings + endings).asSequence())?.outcomes
        assertEquals(OutcomeReport(7, 4, 2), report())
        assertTrue(book.clear("1"))
        assertTrue(book.save("3", call))
        assertEquals(OutcomeReport(6, 3, 2), report())
        owner = "another"
        assertNull(report())
    }
}
