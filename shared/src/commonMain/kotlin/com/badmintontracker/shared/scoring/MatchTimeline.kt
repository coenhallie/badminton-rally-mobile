package com.badmintontracker.shared.scoring

/** One row of match history. A correction interrupts any run of recorded winners. */
sealed interface TimelineEntry {
    data class Rally(val point: ScoredPoint) : TimelineEntry
    data class Moment(val moment: LoggedMoment) : TimelineEntry
    data class Correction(val ordinal: Int, val scoreAfter: SideScore) : TimelineEntry {
        val label: String get() = scoreAfter.correctionLabel()
    }
}

internal fun SideScore.correctionLabel(): String = "Score correction · $home-$away"

/**
 * Rallies and moments in the order they happened, oldest first. A moment anchored
 * after k rallies sits just before rally k. One copy for the match page on both
 * platforms and for the export.
 */
fun matchTimeline(state: MatchState): List<TimelineEntry> {
    val out = ArrayList<TimelineEntry>(state.points.size + state.moments.size)
    var next = 0
    for (point in state.points) {
        while (next < state.moments.size && state.moments[next].afterPoints <= point.ordinal) {
            out += TimelineEntry.Moment(state.moments[next++])
        }
        if (point.correctionId == null) {
            out += TimelineEntry.Rally(point)
        } else if (state.points.getOrNull(point.ordinal + 1)?.correctionId != point.correctionId) {
            out += TimelineEntry.Correction(point.ordinal, point.scoreAfter)
        }
    }
    while (next < state.moments.size) out += TimelineEntry.Moment(state.moments[next++])
    return out
}
