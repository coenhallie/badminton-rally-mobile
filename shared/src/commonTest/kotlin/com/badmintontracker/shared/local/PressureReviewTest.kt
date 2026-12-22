package com.badmintontracker.shared.local

import com.badmintontracker.analysis.replay.RallyEnding
import com.badmintontracker.analysis.replay.ReceiverMovement
import com.badmintontracker.analysis.replay.ReturnPressure
import com.russhwolf.settings.MapSettings
import kotlin.test.*

class PressureReviewTest {
    @Test fun aMeasuredStretchIsExplainedWithoutFillingInTheCoachsCall() {
        val stretch = receiver.copy(factor = com.badmintontracker.analysis.replay.ReturnFactor.STRETCHED_REACH)
        val review = PressureReview(stretch, call)
        assertTrue(review.detail.contains("stretched reach", ignoreCase = true))
        assertFalse(call.summary.contains("Stretched reach"))
        assertTrue(call.summary.contains("Pressure unclear"))
    }

    private val receiver = ReceiverMovement(false, 9.4, 1.1, 1.88, .57, .58, .18, ReturnPressure.PRESSURED)
    private val call = RallyDecision().choose("Outcome", "Net").choose("Player", "Far")
    private val forced = call.choose("Opportunity", "Pressured")
    private val unforced = call.choose("Opportunity", "Playable")

    @Test fun estimatesDoNotFillInTheCoachDecision() {
        val open = PressureReview(receiver, call)
        assertTrue(open.headline.contains("Far"))
        assertTrue(open.detail.contains("1.9 m"))
        assertNull(open.comparison)
        assertTrue(call.summary.contains("Pressure unclear"))
        assertNotNull(PressureReview(receiver, forced).comparison)
        assertNotEquals(PressureReview(receiver, forced).comparison, PressureReview(receiver, unforced).comparison)
        assertNull(PressureReview(receiver, forced.choose("Player", "Near")
            .choose("Opportunity", "Pressured")).comparison)
        assertNull(PressureReview(receiver.copy(pressure = ReturnPressure.UNCLEAR), unforced).comparison)
        assertNull(PressureReview(receiver, call.choose("Outcome", "Winner")).comparison)
    }

    @Test fun matchCheckUsesOnlyCurrentSavedIdentifiedErrorsAndReportsMissingEvidence() {
        var owner = "one"
        val book = assertNotNull(RallyReviews(MapSettings()) { owner }.forVideo("v", false))
        val movements = listOf(receiver, receiver, receiver.copy(near = true), null,
            receiver.copy(pressure = ReturnPressure.UNCLEAR), receiver, receiver.copy(pressure = ReturnPressure.PLAYABLE))
        val endings = movements.mapIndexed { i, movement ->
            RallyEnding("$i", 0.0, 9.5, true, false, null, null, movement)
        }
        listOf(forced, unforced, forced, unforced, forced, call, unforced).forEachIndexed { i, decision ->
            assertTrue(book.save("$i", decision))
        }
        assertTrue(book.save("old-timing", forced))
        fun checkCurrent() = book.reviewReport(endings.asSequence())?.pressure
        assertEquals(PressureReport(6, 3, 2), checkCurrent())
        assertTrue(book.clear("1"))
        assertEquals(PressureReport(5, 2, 2), checkCurrent())
        assertTrue(book.save("0", unforced))
        assertEquals(PressureReport(5, 2, 1), checkCurrent())
        owner = "two"
        assertNull(checkCurrent())
    }

    @Test fun aFinalSurgeIsObservableButCannotSetPressureOrSuggestAnError() {
        val movement = receiver.copy(pressure = ReturnPressure.UNCLEAR, lateSurge = true)
        val review = PressureReview(movement, call)
        assertTrue(review.detail.contains("late"))
        assertNull(review.suggestion)
        assertNull(PressureReview(movement,forced).comparison)
    }
}
