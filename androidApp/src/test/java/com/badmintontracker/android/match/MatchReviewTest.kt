package com.badmintontracker.android.match

import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.shared.analytics.AnalyticsPanel
import com.badmintontracker.shared.analytics.CourtSideNames
import com.badmintontracker.shared.analytics.HeatmapScope
import com.badmintontracker.shared.analytics.availablePanels
import com.badmintontracker.shared.matchlist.MatchAction
import com.badmintontracker.shared.matchlist.MatchAnalysis
import com.badmintontracker.shared.matchlist.MatchDelete
import com.badmintontracker.shared.matchlist.MatchListItem
import com.badmintontracker.shared.matchlist.MatchWhere
import com.badmintontracker.shared.matchpage.MatchPageSection
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.Test

class MatchReviewTest {

    private fun matchItem(
        scoreLogId: String? = "log-1",
        videoId: String? = "vid-1",
        entryId: String? = "entry-1",
        analyses: List<MatchAnalysis> = listOf(MatchAnalysis.RALLIES, MatchAnalysis.HEATMAP),
        homePlayerId: String? = "p-home",
        awayPlayerId: String? = "p-away",
    ) = MatchListItem(
        key = "video-1",
        sortAtEpochMs = 1_000L,
        title = "Club night",
        detail = "",
        playersLine = "Alice vs Bob",
        sharedBy = null,
        where = MatchWhere.BOTH,
        analyses = analyses,
        statusText = null,
        statusIsError = false,
        action = MatchAction.NONE,
        entryId = entryId,
        videoId = videoId,
        scoreLogId = scoreLogId,
        localUri = null,
        coverClip = null,
        scoreText = null,
        isOwned = true,
        canShare = true,
        canEditDetails = true,
        canAnalyzeAgain = false,
        canRemoveFromPhone = true,
        delete = MatchDelete.NONE,
        deviceClipCount = 0,
        clipCount = 2,
        noteCount = 0,
        heatmapId = videoId,
        accessibilityStatus = "",
        homePlayerId = homePlayerId,
        awayPlayerId = awayPlayerId,
        homeNames = listOf("Alice"),
        awayNames = listOf("Bob"),
        nearSide = null,
        playersTarget = null,
        canEditPlayers = true,
    )

    @Test
    fun match_route_for_player_prefers_analysis_when_available() {
        val item = matchItem(analyses = listOf(MatchAnalysis.RALLIES, MatchAnalysis.HEATMAP))

        val route = MatchRoute.forPlayer("p-home", item)

        route.section shouldBe MatchPageSection.ANALYSIS.name
        route.focusedPlayerId shouldBe "p-home"
        route.scoreLogId shouldBe "log-1"
        route.videoId shouldBe "vid-1"
        route.entryId shouldBe "entry-1"
    }

    @Test
    fun match_route_for_player_falls_back_when_no_analysis_exists() {
        val scoredOnly = matchItem(videoId = null, entryId = null, analyses = emptyList())
        MatchRoute.forPlayer("p-away", scoredOnly).let { route ->
            route.section shouldBe MatchPageSection.POINTS.name
            route.focusedPlayerId shouldBe "p-away"
        }

        val ralliesOnly = matchItem(scoreLogId = null, analyses = listOf(MatchAnalysis.RALLIES))
        MatchRoute.forPlayer("p-home", ralliesOnly).section shouldBe MatchPageSection.RALLIES.name
    }

    @Test
    fun match_route_for_player_honors_explicit_section_and_clears_unrelated_player_focus() {
        val item = matchItem(homePlayerId = "p-home", awayPlayerId = "p-away")

        val route = MatchRoute.forPlayer("p-stranger", item, section = MatchPageSection.POINTS)

        route.section shouldBe MatchPageSection.POINTS.name
        route.focusedPlayerId.shouldBeNull()
    }

    @Test
    fun analysis_focus_side_maps_unique_profiles_only() {
        val names = CourtSideNames(
            near = "Alice",
            far = "Bob",
            nearArm = null,
            farArm = null,
            nearPlayerId = "p-1",
            farPlayerId = "p-2",
        )

        AnalysisFocus.side("p-1", names) shouldBe CourtSide.NEAR
        AnalysisFocus.side("p-2", names) shouldBe CourtSide.FAR
        AnalysisFocus.side("p-other", names).shouldBeNull()
        AnalysisFocus.side(null, names).shouldBeNull()
        AnalysisFocus.side("p-1", null).shouldBeNull()

        val duplicated = CourtSideNames(
            near = "Alice",
            far = "Alice",
            nearArm = null,
            farArm = null,
            nearPlayerId = "p-1",
            farPlayerId = "p-1",
        )
        AnalysisFocus.side("p-1", duplicated).shouldBeNull()
    }

    @Test
    fun analysis_opens_on_replay_from_matches_and_player_history() {
        val panels = availablePanels(true, true, true, true, hasReplay = true)
        val tracked = listOf(CourtSide.NEAR)

        AnalysisFocus.openingPanel(panels, null, tracked) shouldBe AnalyticsPanel.Replay
        AnalysisFocus.openingPanel(panels, CourtSide.NEAR, tracked) shouldBe AnalyticsPanel.Replay
        AnalysisFocus.openingPanel(panels, CourtSide.FAR, tracked) shouldBe AnalyticsPanel.Replay
    }

    @Test
    fun without_replay_analysis_keeps_player_specific_fallbacks() {
        val panels = availablePanels(true, true, true, true, hasReplay = false)
        val tracked = listOf(CourtSide.NEAR)

        AnalysisFocus.openingPanel(panels, null, tracked) shouldBe AnalyticsPanel.Heatmap
        AnalysisFocus.openingPanel(panels, CourtSide.NEAR, tracked) shouldBe AnalyticsPanel.Heatmap
        AnalysisFocus.openingPanel(panels, CourtSide.FAR, tracked) shouldBe AnalyticsPanel.Skeleton
        AnalysisFocus.openingPanel(emptyList(), CourtSide.NEAR, tracked).shouldBeNull()
    }

    @Test
    fun analysis_focus_missing_position_only_flags_position_panels() {
        val trackedNear = listOf(CourtSide.NEAR)

        AnalysisFocus.missingPosition(CourtSide.FAR, trackedNear, AnalyticsPanel.Heatmap) shouldBe true
        AnalysisFocus.missingPosition(CourtSide.FAR, trackedNear, AnalyticsPanel.Base) shouldBe true
        AnalysisFocus.missingPosition(CourtSide.FAR, trackedNear, AnalyticsPanel.Drills) shouldBe true
        AnalysisFocus.missingPosition(CourtSide.FAR, trackedNear, AnalyticsPanel.Replay) shouldBe false
        AnalysisFocus.missingPosition(CourtSide.FAR, trackedNear, AnalyticsPanel.Skeleton) shouldBe false

        AnalysisFocus.missingPosition(CourtSide.NEAR, trackedNear, AnalyticsPanel.Heatmap) shouldBe false
        AnalysisFocus.missingPosition(null, trackedNear, AnalyticsPanel.Heatmap) shouldBe false
        AnalysisFocus.missingPosition(CourtSide.FAR, emptyList(), AnalyticsPanel.Heatmap) shouldBe false
    }

    @Test
    fun match_review_follows_player_id_across_assignment_edits() {
        val review = MatchReview()
        review.begin(video = "v1", player = "p-alice")

        val nearAlice = CourtSideNames("Alice", "Bob", null, null, nearPlayerId = "p-alice", farPlayerId = "p-bob")
        val farAlice = CourtSideNames("Bob", "Alice", null, null, nearPlayerId = "p-bob", farPlayerId = "p-alice")

        review.startingSide(nearAlice) shouldBe CourtSide.NEAR
        review.startingSide(farAlice) shouldBe CourtSide.FAR

        review.select(CourtSide.FAR, nearAlice)
        review.playerId shouldBe "p-bob"
        review.end.shouldBeNull()
        review.startingSide(nearAlice) shouldBe CourtSide.FAR
        review.startingSide(farAlice) shouldBe CourtSide.NEAR
    }

    @Test
    fun match_review_tracks_unlinked_end_when_side_has_no_unique_profile() {
        val review = MatchReview()
        review.begin(video = "v1", player = null)

        val unlinked = CourtSideNames("Guest", "Opponent", null, null, nearPlayerId = null, farPlayerId = null)
        review.select(CourtSide.FAR, unlinked)

        review.playerId.shouldBeNull()
        review.end shouldBe CourtSide.FAR
        review.startingSide(unlinked) shouldBe CourtSide.FAR

        val duplicated = CourtSideNames("Alice", "Alice", null, null, nearPlayerId = "p-1", farPlayerId = "p-1")
        review.select(CourtSide.NEAR, duplicated)
        review.playerId.shouldBeNull()
        review.end shouldBe CourtSide.NEAR
    }

    @Test
    fun match_review_resets_per_video_and_preserves_state_on_repeated_begin() {
        val review = MatchReview()
        review.begin(video = "v1", player = "p-1")
        review.panel = AnalyticsPanel.Drills
        review.scope = HeatmapScope.Match
        review.mode = ReplayDisplay.COMBINED
        review.byEnd = true
        review.remember(12.5, "v1")

        // Same video & origin is a no-op.
        review.begin(video = "v1", player = "p-1")
        review.panel shouldBe AnalyticsPanel.Drills
        review.scope shouldBe HeatmapScope.Match
        review.mode shouldBe ReplayDisplay.COMBINED
        review.byEnd shouldBe true
        review.seconds shouldBe 12.5

        // Switching videos resets every field.
        review.begin(video = "v2", player = "p-2")
        review.playerId shouldBe "p-2"
        review.end.shouldBeNull()
        review.panel.shouldBeNull()
        review.scope shouldBe HeatmapScope.Rallies
        review.mode shouldBe ReplayDisplay.COURT
        review.byEnd shouldBe false
        review.seconds.shouldBeNull()
    }

    @Test
    fun match_review_remember_validates_video_and_timestamp() {
        val review = MatchReview()
        review.begin(video = "v1", player = null)

        review.remember(4.25, "v1")
        review.seconds shouldBe 4.25

        review.remember(9.0, "other-video")
        review.seconds shouldBe 4.25

        review.remember(-1.0, "v1")
        review.remember(Double.NaN, "v1")
        review.remember(Double.POSITIVE_INFINITY, "v1")
        review.seconds shouldBe 4.25

        review.remember(0.0, "v1")
        review.seconds shouldBe 0.0
    }

    @Test
    fun courtside_section_labels_match_ios_parity() {
        courtsideSectionLabel(MatchPageSection.MATCH) shouldBe "Full match"
        courtsideSectionLabel(MatchPageSection.RALLIES) shouldBe "Rally clips"
        courtsideSectionLabel(MatchPageSection.POINTS) shouldBe "Points"
        courtsideSectionLabel(MatchPageSection.ANALYSIS) shouldBe "Analysis"
    }
}
