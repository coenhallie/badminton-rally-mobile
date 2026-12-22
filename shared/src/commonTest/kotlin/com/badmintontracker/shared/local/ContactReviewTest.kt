package com.badmintontracker.shared.local

import com.badmintontracker.analysis.replay.*
import com.badmintontracker.shared.prefs.RacketArm
import kotlin.test.*

class ContactReviewTest {
    @Test fun onlyTheReceiversActualContactCanBeLinkedToAnEndingEstimate() {
        val movement = ReceiverMovement(true, 2.0, 1.1, .2, .5, .1, .2, ReturnPressure.PLAYABLE)
        val ending = RallyEnding("end", 0.0, 2.5, true, false, null, null,
            receiver = movement, contacts = listOf(contact))
        fun linked(r: RallyEnding) = ContactTimeline(r, RacketArm.RIGHT, null).receiverContact
        val description = assertNotNull(linked(ending))
        assertTrue(description.contains("forecourt"))
        assertTrue(description.contains("backhand"))
        assertNull(linked(ending.copy(receiver = movement.copy(near = false))))
        assertNull(linked(ending.copy(receiver = movement.copy(arrival = 1.96))))
        assertNull(linked(ending.copy(videoContacts = listOf(VideoContactWindow(2.1, 2.15, 2.2, false)))))
    }

    private val contact = RacketContact(2.0, ReplayPoint(1.4, 1.15, 1.9), ContactArm.RIGHT, ContactReach.LEFT)

    @Test fun requiresACorroboratedRacketHandAndUsesBodyReachRatherThanPosition() {
        assertEquals("Near · forecourt · right", contact.zone)
        assertEquals("Likely backhand", ContactReview(contact, RacketArm.RIGHT).stroke)
        assertNull(ContactReview(contact, RacketArm.LEFT).stroke)
        assertNull(ContactReview(contact, null).stroke)
        val mirrored = contact.copy(arm = ContactArm.LEFT, point = contact.point.copy(z = -1.9))
        assertEquals("Far · forecourt · left", mirrored.zone)
        assertEquals("Likely forehand", ContactReview(mirrored, RacketArm.LEFT).stroke)
        assertEquals("Likely backhand", ContactReview(mirrored.copy(reach = ContactReach.RIGHT), RacketArm.LEFT).stroke)
    }

    @Test fun overheadsHiddenWristsAndUnclearReachesCannotInventAStroke() {
        assertNull(ContactReview(contact.copy(reach = ContactReach.OVERHEAD), RacketArm.RIGHT).stroke)
        assertNull(ContactReview(contact.copy(reach = ContactReach.UNCLEAR), RacketArm.RIGHT).stroke)
        assertNull(ContactReview(contact.copy(arm = null), RacketArm.RIGHT).stroke)
        assertEquals("Near", ContactReview(contact.copy(point = contact.point.copy(z = 2.2)), null).position)
    }

    @Test fun overheadNeedsBothMeasuredOpenArmAndMatchingHand() {
        val raised = contact.copy(reach = ContactReach.OVERHEAD, openOverhead = true)
        assertEquals("Likely forehand", ContactReview(raised, RacketArm.RIGHT).stroke)
        assertEquals("Overhead · Likely forehand", ContactReview(raised, RacketArm.RIGHT).detail)
        assertNull(ContactReview(raised, null).stroke)
        assertNull(ContactReview(raised, RacketArm.LEFT).stroke)
    }

    @Test fun timelineInterleavesVideoWindowsWithoutAskingForAHandOrGuessingAZoneForThem() {
        val gap = VideoContactWindow(1.0,1.04,1.08,false)
        val ending = RallyEnding("x",0.0,3.0,true,false,null,null,contacts = listOf(contact),videoContacts = listOf(gap))
        val list = ContactTimeline(ending, RacketArm.RIGHT, RacketArm.RIGHT)
        assertEquals(listOf(1.04,2.0), list.rows.map { it.time })
        assertTrue(list.needsHand(true))
        assertFalse(list.needsHand(false))
        assertEquals("Far · Video only", list.rows.first().position)
        assertEquals(1.0, list.rows.first().start)
        assertEquals(1.08, list.rows.first().end)
        assertEquals("Likely backhand", list.rows.last().detail)
        assertEquals(list.rows.last().start, list.rows.last().end)
        val onlyVideo = ContactTimeline(ending.copy(contacts = emptyList()), null, null)
        assertFalse(onlyVideo.needsHand(true))
        assertTrue(onlyVideo.instruction.contains("range"))
        val high = contact.copy(reach = ContactReach.OVERHEAD, openOverhead = true)
        assertTrue(ContactTimeline(ending.copy(contacts = listOf(high)), null, null).needsHand(true))
    }
}
