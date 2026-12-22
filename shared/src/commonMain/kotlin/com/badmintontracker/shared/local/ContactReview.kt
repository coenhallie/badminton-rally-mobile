package com.badmintontracker.shared.local

import com.badmintontracker.analysis.replay.ContactArm
import com.badmintontracker.analysis.replay.ContactReach
import com.badmintontracker.analysis.replay.RacketContact
import com.badmintontracker.analysis.replay.RallyEnding
import com.badmintontracker.analysis.replay.ShotType
import com.badmintontracker.shared.prefs.RacketArm

/** Interpret a single measured reach with the playing hand for that end of the court.
 * The app cannot observe the grip. Keep this estimate separate from saved rally calls. */
class ContactReview(contact: RacketContact, hand: RacketArm?) {
    val position = contact.zone ?: if (contact.near) "Near" else "Far"

    private val aligned = when (hand) {
        RacketArm.LEFT -> contact.arm == ContactArm.LEFT
        RacketArm.RIGHT -> contact.arm == ContactArm.RIGHT
        null -> false
    }

    val stroke: String? = when {
        !aligned || contact.reach == ContactReach.UNCLEAR -> null
        contact.reach == ContactReach.OVERHEAD -> if (contact.openOverhead) "Likely forehand" else null
        (hand == RacketArm.RIGHT) == (contact.reach == ContactReach.RIGHT) -> "Likely forehand"
        else -> "Likely backhand"
    }

    val detail = when {
        contact.reach == ContactReach.OVERHEAD && stroke != null -> "Overhead · $stroke"
        contact.reach == ContactReach.OVERHEAD && !contact.openOverhead -> "Overhead · Grip unclear"
        stroke != null -> stroke
        contact.reach == ContactReach.UNCLEAR || contact.arm == null -> "Stroke unclear"
        hand == null -> "Choose the racket hand"
        else -> "Wrist and racket hand disagree"
    }
}

data class ContactRow(
    val time: Double, val start: Double, val end: Double, val position: String, val detail: String,
)

/** Both native screens use the same time ordering, stroke wording and hand controls. */
class ContactTimeline(private val ending: RallyEnding, nearHand: RacketArm?, farHand: RacketArm?) {
    val rows = (ending.contacts.map { hit ->
        val review = ContactReview(hit, if (hit.near) nearHand else farHand)
        val type = ending.shotTypes[hit.time]
        val detail = if (type == null) review.detail else {
            val name = if (type == ShotType.NET) "net shot" else type.name.lowercase()
            "Possible $name · ${review.detail}"
        }
        ContactRow(hit.time, hit.time, hit.time, review.position, detail)
    } + ending.videoContacts.map { w ->
        val side = if (w.near) "Near" else "Far"
        ContactRow(w.time, w.start, w.end, "$side · Video only", "Possible contact")
    }).sortedBy { it.time }

    // Tie the location and stroke to this approach only. A nearby hit by
    // the opponent or a later possible return cannot identify the stroke.
    val receiverContact: String? = ending.receiver?.let { movement ->
        val time = movement.arrival
        if (ending.contacts.any { it.time > time } || ending.videoContacts.any { it.time >= time }) return@let null
        val hit = ending.contacts.singleOrNull { it.time == time && it.near == movement.near } ?: return@let null
        val row = rows.singleOrNull { it.start == hit.time && it.end == hit.time } ?: return@let null
        "Contact · ${row.position} · ${row.detail}"
    }

    val instruction = when {
        ending.contacts.isEmpty() -> "Tracking paused near a possible hit. Tap a range to check the video."
        ending.videoContacts.isNotEmpty() -> "Tap a time to check the hit. Ranges mark gaps in tracking."
        needsHand(true) || needsHand(false) -> "Tap a time to check the hit. Stroke estimates use the racket hand for this rally."
        else -> "Tap a time to check the hit in the video."
    }

    fun needsHand(near: Boolean) = ending.contacts.any {
        it.near == near && it.arm != null && when (it.reach) {
            ContactReach.LEFT, ContactReach.RIGHT -> true
            ContactReach.OVERHEAD -> it.openOverhead
            ContactReach.UNCLEAR -> false
        }
    }
}
