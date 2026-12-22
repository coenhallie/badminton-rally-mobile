package com.badmintontracker.android.cliplist

import com.badmintontracker.shared.matchpage.MatchPageSection
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import kotlin.test.Test

class PlayerHistoryPillsTest {

    @Test
    fun orders_all_sections_analysis_rallies_points_video() {
        val all = listOf(
            MatchPageSection.POINTS,
            MatchPageSection.MATCH,
            MatchPageSection.RALLIES,
            MatchPageSection.ANALYSIS,
        )

        playerHistorySectionPills(all) shouldContainExactly listOf(
            MatchPageSection.ANALYSIS,
            MatchPageSection.RALLIES,
            MatchPageSection.POINTS,
            MatchPageSection.MATCH,
        )
    }

    @Test
    fun omits_sections_not_available_on_the_match() {
        playerHistorySectionPills(listOf(MatchPageSection.MATCH, MatchPageSection.POINTS)) shouldContainExactly listOf(
            MatchPageSection.POINTS,
            MatchPageSection.MATCH,
        )
        playerHistorySectionPills(listOf(MatchPageSection.RALLIES, MatchPageSection.ANALYSIS)) shouldContainExactly listOf(
            MatchPageSection.ANALYSIS,
            MatchPageSection.RALLIES,
        )
        playerHistorySectionPills(emptyList()).shouldBeEmpty()
    }
}
