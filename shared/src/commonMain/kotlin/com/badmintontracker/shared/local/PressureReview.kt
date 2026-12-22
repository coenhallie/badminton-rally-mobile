package com.badmintontracker.shared.local

import com.badmintontracker.analysis.replay.ReceiverMovement
import com.badmintontracker.analysis.replay.ReturnFactor
import com.badmintontracker.analysis.replay.ReturnPressure
import kotlin.math.roundToInt

/** Both native sheets use the same wording. An estimate never changes a saved call. */
class PressureReview(movement: ReceiverMovement, saved: RallyDecision?) {
    private fun tenths(n: Double): String = ((n * 10).roundToInt() / 10.0).toString()

    val headline = (if (movement.near) "Near" else "Far") + " · " + when (movement.pressure) {
        ReturnPressure.PRESSURED -> "Possible pressure"
        ReturnPressure.PLAYABLE -> "Time to prepare"
        ReturnPressure.UNCLEAR -> "Pressure unclear"
    }
    val detail = when (movement.pressure) {
        ReturnPressure.PRESSURED -> "The receiver was still moving toward the shuttle."
        ReturnPressure.PLAYABLE -> "The receiver’s feet moved very little as the shuttle approached."
        ReturnPressure.UNCLEAR -> if (movement.lateSurge) {
            "The receiver closed the gap late. Check the start of the approach before judging pressure."
        } else "The movement alone is inconclusive."
    } + " Estimated shift of " + (if (movement.displacement < .05) "under 0.1" else tenths(movement.displacement)) +
        " m in the last " + tenths(movement.movementSeconds) + " s of a " + tenths(movement.flightSeconds) + " s flight." +
        when (movement.factor) {
            ReturnFactor.STRETCHED_REACH -> " Check for a stretched reach. The contact was far from the player's feet."
            ReturnFactor.LOW_CONTACT -> " Check the low contact. The shuttle was estimated within 55 cm of the floor."
            ReturnFactor.SHORT_FLIGHT -> " The short flight left little time to reach the shuttle."
            ReturnFactor.MOVING_AT_CONTACT -> " Check the player's balance while moving into contact."
            ReturnFactor.LATE_APPROACH, null -> ""
        }

    val suggestion = if (saved?.errorBy(movement) == true && saved.pressureCall == null) {
        movement.errorSuggestion()
    } else null

    val comparison: String? = when (saved?.agreesWith(movement)) {
        true -> "Matches your saved pressure call."
        false -> "Differs from your saved pressure call."
        null -> null
    }
}

data class PressureReport(val labels: Int, val compared: Int, val agreed: Int) {
    val summary: String get() = when {
        labels == 0 -> "Save a Net or Out call with the player and opportunity to compare pressure."
        compared == 0 -> "No receiver estimates to compare with your saved pressure calls."
        else -> "Matched $agreed of $compared comparable calls." +
            if (labels == compared) "" else " No estimate for the selected player on ${labels - compared} of $labels calls."
    }
}
