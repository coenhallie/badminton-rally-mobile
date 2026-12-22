package com.badmintontracker.shared.local

import com.badmintontracker.analysis.replay.EndingCue
import com.badmintontracker.analysis.replay.EndingKind
import com.badmintontracker.analysis.replay.ReceiverMovement
import com.badmintontracker.analysis.replay.ReturnPressure

/** Neutral checks must never count as Out predictions. */
internal val EndingCue.prediction: String? get() = when (kind) {
    EndingKind.WIDE, EndingKind.LONG -> "Out"
    EndingKind.NET -> "Net"
    EndingKind.SIDELINE, EndingKind.BASELINE -> null
}

internal fun ReceiverMovement.errorSuggestion(): String? {
    val side = if (near) "Near" else "Far"
    return when (pressure) {
        ReturnPressure.PLAYABLE -> "$side · Possible unforced error"
        ReturnPressure.PRESSURED -> "$side · Possible forced error"
        ReturnPressure.UNCLEAR -> null
    }
}

/** A saved judgment always takes precedence. Suggestions cannot become a RallyDecision. */
class EndingReview(cue: EndingCue, movement: ReceiverMovement?, saved: RallyDecision?) {
    val headline = when (cue.kind) {
        EndingKind.SIDELINE -> "Check the singles sideline"
        EndingKind.BASELINE -> "Check the back line"
        EndingKind.WIDE -> "Possibly wide in singles"
        EndingKind.LONG -> "Possibly long"
        EndingKind.NET -> "Possible net fault"
    }
    val detail = when (cue.kind) {
        EndingKind.SIDELINE -> "The shuttle was descending near the singles sideline. Check where it first touched down."
        EndingKind.BASELINE -> "The flight estimate ends close to the back line. Check where the shuttle first touched down."
        EndingKind.WIDE -> "The shuttle appears outside the singles sideline as it falls. Check the landing in the video."
        EndingKind.LONG -> "The flight estimate ends low beyond the back line. Check the landing in the video."
        EndingKind.NET -> "The return appears to stop and drop below the tape. Check whether it crossed the net."
    }
    val suggestion = if (saved == null && cue.prediction != null) movement?.errorSuggestion() else null
}

data class OutcomeReport(val labels: Int, val compared: Int, val agreed: Int) {
    val summary: String get() = when {
        labels == 0 -> "Save a rally outcome to compare it with net and out estimates."
        compared == 0 -> "No net or out estimate for any of your $labels saved outcomes."
        else -> "Net or out estimates matched $agreed of $compared comparable calls." +
            if (compared == labels) "" else " No prediction for ${labels - compared} of $labels saved outcomes."
    }
}

data class ReviewReport(val outcomes: OutcomeReport, val pressure: PressureReport)
