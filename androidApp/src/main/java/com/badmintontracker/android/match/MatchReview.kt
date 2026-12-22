package com.badmintontracker.android.match

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.android.nav.Route
import com.badmintontracker.shared.analytics.AnalyticsPanel
import com.badmintontracker.shared.analytics.CourtSideNames
import com.badmintontracker.shared.analytics.HeatmapScope
import com.badmintontracker.shared.analytics.profilePlayerId
import com.badmintontracker.shared.matchlist.MatchListItem
import com.badmintontracker.shared.matchpage.MatchPageSection
import com.badmintontracker.shared.matchpage.matchPageSections
import com.badmintontracker.shared.matchpage.shownSection

/**
 * Helpers for constructing [Route.Match] destinations from player-focused
 * surfaces, mirroring iOS `MatchRoute.forPlayer(_:item:section:)`.
 */
object MatchRoute {
    /**
     * Prefer analysis from a player history, with the normal match opening
     * order for a recording or score that has no tracking yet.
     */
    fun forPlayer(
        playerId: String,
        item: MatchListItem,
        section: MatchPageSection? = null,
    ): Route.Match {
        val available = matchPageSections(item)
        val target = shownSection(section ?: MatchPageSection.ANALYSIS, available)
        return Route.Match(
            scoreLogId = item.scoreLogId,
            videoId = item.videoId,
            entryId = item.entryId,
            section = target?.name,
            focusedPlayerId = if (playerId == item.homePlayerId || playerId == item.awayPlayerId) {
                playerId
            } else {
                null
            },
        )
    }
}

/**
 * A profile can be mapped only to a unique known end. Names may be duplicated
 * and a home player can start at either end. Mirrors iOS `AnalysisFocus`.
 */
object AnalysisFocus {
    private val POSITION_PANELS = setOf(
        AnalyticsPanel.Heatmap,
        AnalyticsPanel.Base,
        AnalyticsPanel.Drills,
    )

    fun side(playerId: String?, names: CourtSideNames?): CourtSide? {
        if (playerId == null || names == null || names.nearPlayerId == names.farPlayerId) return null
        return when (playerId) {
            names.nearPlayerId -> CourtSide.NEAR
            names.farPlayerId -> CourtSide.FAR
            else -> null
        }
    }

    fun openingPanel(
        panels: List<AnalyticsPanel>,
        playerSide: CourtSide?,
        tracked: List<CourtSide>,
    ): AnalyticsPanel? {
        if (AnalyticsPanel.Replay in panels) return AnalyticsPanel.Replay
        if (playerSide != null) {
            if (playerSide in tracked && AnalyticsPanel.Heatmap in panels) return AnalyticsPanel.Heatmap
            if (AnalyticsPanel.Skeleton in panels) return AnalyticsPanel.Skeleton
        }
        return panels.firstOrNull()
    }

    /**
     * A skeleton has its own measurements. A missing position track must never
     * suppress that panel or the whole-match replay.
     */
    fun missingPosition(
        side: CourtSide?,
        tracked: List<CourtSide>,
        panel: AnalyticsPanel,
    ): Boolean = tracked.isNotEmpty() &&
        side != null &&
        side !in tracked &&
        panel in POSITION_PANELS
}

/** Display modes for the synchronized 3D court / video / skeleton replay view. */
enum class ReplayDisplay(val title: String) {
    COURT("3D court"),
    SKELETON("Skeleton"),
    COMBINED("Court + video"),
    VIDEO("Video"),
}

/**
 * Shared analysis session coordinator owned by a match page, never a single
 * report or global preference. Player IDs survive an assignment correction;
 * an unlinked end has no ID. Mirrors iOS `MatchReview`.
 */
@Stable
class MatchReview {
    var videoId: String? = null
        private set
    var origin: String? = null
        private set

    var playerId: String? by mutableStateOf(null)
        private set
    var end: CourtSide? by mutableStateOf(null)
        private set
    var panel: AnalyticsPanel? by mutableStateOf(null)
    var scope: HeatmapScope by mutableStateOf(HeatmapScope.Rallies)
    var mode: ReplayDisplay by mutableStateOf(ReplayDisplay.COURT)
    var byEnd: Boolean by mutableStateOf(false)

    // Non-state so timestamp writes in onDispose never trigger recompositions.
    var seconds: Double? = null
        private set

    fun begin(video: String, player: String?) {
        if (videoId == video && origin == player) return
        videoId = video
        origin = player
        playerId = player
        end = null
        panel = null
        scope = HeatmapScope.Rallies
        mode = ReplayDisplay.COURT
        byEnd = false
        seconds = null
    }

    fun select(side: CourtSide, names: CourtSideNames?) {
        val id = profilePlayerId(side, names)
        playerId = if (AnalysisFocus.side(id, names) == side) id else null
        end = if (playerId == null) side else null
    }

    fun startingSide(names: CourtSideNames?): CourtSide? =
        end ?: AnalysisFocus.side(playerId, names)

    fun remember(seconds: Double, video: String) {
        if (video != videoId || !seconds.isFinite() || seconds < 0.0) return
        this.seconds = seconds
    }
}

val LocalMatchReview = staticCompositionLocalOf<MatchReview?> { null }
val LocalFocusedAnalysisPlayer = staticCompositionLocalOf<String?> { null }
