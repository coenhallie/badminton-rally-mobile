package com.badmintontracker.shared.exercises

import com.badmintontracker.analysis.player.CENTRE_BAND_M
import com.badmintontracker.shared.exercises.stage.StageCamera
import kotlin.math.roundToInt

/** Every user-facing heading, status line, and caveat rendered by the Drills panel. */
object ExercisesCopy {
    const val SUMMARY_HEADING = "MOVEMENT SUMMARY"
    const val SUGGESTIONS_HEADING = "SUGGESTED EXERCISES"
    const val LIBRARY_HEADING = "DRILL LIBRARY"
    const val TRAINING_LOG_HEADING = "TRAINING PROGRESS"
    const val PEAK_SPEED_LABEL = "Peak speed (0.5 s)"
    const val SETUP_LABEL = "Setup"
    const val CUE_LABEL = "Cue"
    const val START_SESSION = "Start session"
    const val COMPLETE_SET = "Complete set"
    const val SKIP_REST = "Skip rest"
    const val ADD_REST_15 = "+15 s"
    const val FINISH_EARLY = "Finish early"
    const val SAVE_SESSION = "Save session"
    const val DISCARD_SESSION = "Discard"
    const val HOW_DID_IT_FEEL = "How did it feel?"
    const val NOTE_PLACEHOLDER = "Optional note (e.g. felt sharper on forehand)"
    const val SESSION_COMPLETE_TITLE = "Session complete"
    const val GET_READY_LABEL = "GET READY"
    const val WORK_LABEL = "WORK"
    const val REST_LABEL = "REST"
    const val RECENT_SESSIONS_LABEL = "Recent sessions"
    const val NO_SESSIONS_YET = "Tap a drill to watch it in 3D and set up a guided session."
    const val SEARCH_PLACEHOLDER = "Search drills by name or focus"
    const val FILTER_RECENT = "Recent"
    const val NO_SEARCH_MATCHES = "No drills match that search."
    const val CLEAR_SEARCH = "Clear search"
    const val REPEAT_DRILL_LABEL = "Repeat drill"
    const val OPEN_DRILL = "Watch in 3D"
    const val STEPS_HEADING = "How to do it"
    const val PLAN_HEADING = "Session plan"
    const val STAGE_DESCRIPTION = "3D demonstration. Drag to look around, pinch to zoom."
    const val PLAY = "Play"
    const val PAUSE = "Pause"
    const val PREVIOUS_POSITION = "Previous position"
    const val NEXT_POSITION = "Next position"
    const val SCRUBBER_LABEL = "Movement"
    const val CAMERA_LABEL = "Camera"

    fun cameraLabel(camera: StageCamera): String = when (camera) {
        StageCamera.COACH -> "Coach"
        StageCamera.SIDE -> "Side"
        StageCamera.FRONT -> "Front"
        StageCamera.BACK -> "Back"
        StageCamera.COURT -> "Court"
        StageCamera.ABOVE -> "Above"
        StageCamera.AROUND -> "Free"
    }

    fun speedLabel(speed: Float): String = when (speed) {
        1f -> "1x"
        0.5f -> "0.5x"
        else -> "0.25x"
    }

    fun speedDescription(speed: Float): String = "Speed ${speedLabel(speed)}"

    /** A position by name and number, for a screen reader. */
    fun positionLabel(label: String, index: Int, count: Int): String = "$label, position ${index + 1} of $count"

    /** The licences of the clothes ask for the makers' names where the athlete is shown. */
    const val STAGE_CREDITS =
        "3D athlete: shorts from “Male swimming trunks 01” by Mindfront (CC BY 4.0) and shoes from “Tennis shoes” by punkduck (CC BY 3.0), both adapted."

    fun setProgressLabel(currentSet: Int, totalSets: Int): String = "Set $currentSet of $totalSets"

    fun completeSetButton(currentSet: Int, totalSets: Int): String = "Complete set $currentSet / $totalSets"

    fun setsCompletedStat(completed: Int, target: Int): String = "$completed / $target"

    fun browseLibraryLabel(totalCount: Int, expanded: Boolean): String =
        if (expanded) "Hide drill library" else "Browse all $totalCount drills"

    fun librarySubtitle(onCourtCount: Int, offCourtCount: Int): String =
        "$onCourtCount on-court · $offCourtCount off-court, each shown in 3D"

    const val HONESTY_CAPTION =
        "These suggestions assume singles play with one player at each end. Feeding drills may skew the results."

    const val DOUBLES =
        "Doubles tracking can mix both partners’ movements. Review the video or browse the drill library for general practice."
    const val ALL_PLAYERS = "All players"
    const val BACK_TO_MATCH = "Back to match"
    const val LINK_PLAYER = "Link a player profile"
    const val UNLINKED = "Link a profile and assign an end to see this player’s training history."
    const val CACHED_HISTORY = "Saved history may be incomplete until the next sync."

    fun lateralBreakdown(summary: MovementSummary): String =
        "Left ${summary.leftPercent}% · Centre ${summary.centrePercent}% · Right ${summary.rightPercent}%\n" +
            "Centre includes ${(CENTRE_BAND_M * 100).roundToInt()} cm on either side of the line."

    const val NOT_LOADED =
        "This analysis is no longer loaded. Run it again to see suggested exercises."

    const val NO_BOUNDED_WINDOWS =
        "The rally windows for this analysis were not kept, so there is nothing to measure per rally. Run the analysis again."

    const val NO_COUNTED_RALLIES =
        "Not enough tracked rally movement in this video to suggest exercises."

    fun ralliesUnit(countedRallies: Int): String = if (countedRallies == 1) " rally" else " rallies"

    fun ralliesCaption(coveragePercent: Int): String = "$coveragePercent% tracked"

    fun zoneBreakdown(frontPercent: Int, midPercent: Int, rearPercent: Int): String =
        "Front $frontPercent% · Mid $midPercent% · Rear $rearPercent%"

    fun insufficientData(
        rallies: Int,
        coveragePercent: Int,
        minRallies: Int,
        minCoveragePercent: Int,
    ): String {
        val rallyWord = if (rallies == 1) "rally" else "rallies"
        return "Need at least $minRallies tracked rallies with $minCoveragePercent% coverage to suggest exercises. " +
            "This video had $rallies $rallyWord ($coveragePercent% coverage)."
    }

    fun balanced(rallies: Int): String {
        val rallyWord = if (rallies == 1) "rally" else "rallies"
        return "Positioning and movement looked balanced across $rallies $rallyWord. " +
            "Nothing here calls for a corrective drill."
    }
}
