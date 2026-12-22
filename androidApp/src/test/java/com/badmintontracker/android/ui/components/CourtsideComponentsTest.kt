package com.badmintontracker.android.ui.components

import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.shared.analytics.CourtSideNames
import io.kotest.matchers.ints.shouldBeInRange
import io.kotest.matchers.shouldBe
import kotlin.test.Test

class CourtsideComponentsTest {

    @Test
    fun avatar_swatch_hash_matches_ios_utf8_fold() {
        courtsideAvatarSwatchIndex("") shouldBe 0
        // 'a' = 97 -> 97 % 4 = 1
        courtsideAvatarSwatchIndex("a") shouldBe 1
        // 'a'=97 -> 1; (1*31 + 98) % 4 = 129 % 4 = 1
        courtsideAvatarSwatchIndex("ab") shouldBe 1
        // Non-ASCII UTF-8 bytes remain non-negative and in 0..3.
        courtsideAvatarSwatchIndex("林丹-player-42") shouldBeInRange 0..3
        // Deterministic across repeated calls.
        val uuid = "550e8400-e29b-41d4-a716-446655440000"
        courtsideAvatarSwatchIndex(uuid) shouldBe courtsideAvatarSwatchIndex(uuid)
    }

    @Test
    fun player_switch_disambiguates_identical_names() {
        courtsidePlayerSwitchTitle(CourtSide.NEAR, null) shouldBe "Near"
        courtsidePlayerSwitchTitle(CourtSide.FAR, null) shouldBe "Far"

        val distinct = CourtSideNames(near = "Viktor", far = "Anders", nearArm = null, farArm = null)
        courtsidePlayerSwitchTitle(CourtSide.NEAR, distinct) shouldBe "Viktor"
        courtsidePlayerSwitchTitle(CourtSide.FAR, distinct) shouldBe "Anders"

        val identical = CourtSideNames(near = "Alex", far = "Alex", nearArm = null, farArm = null)
        courtsidePlayerSwitchTitle(CourtSide.NEAR, identical) shouldBe "Alex · Near"
        courtsidePlayerSwitchTitle(CourtSide.FAR, identical) shouldBe "Alex · Far"
    }

    @Test
    fun tabs_layout_falls_back_across_three_tiers() {
        val labelWidths = listOf(60f, 55f, 50f)
        val hasIcons = listOf(true, true, true)
        // Each slot needs 2*10 + 20 + 60 = 100px with icon, 2*10 + 60 = 80px text-only.
        // Track padding 4*2 = 8, gaps 3*2 = 6 -> 14px overhead; 3*100 + 14 = 314px.
        chooseCourtsideTabsLayout(
            availableWidthPx = 320f,
            labelWidthsPx = labelWidths,
            hasIcon = hasIcons,
            trackPaddingPx = 4f,
            gapPx = 3f,
            tabPaddingHPx = 10f,
            iconSlotPx = 20f,
        ) shouldBe CourtsideTabsLayout.EQUAL_WITH_ICONS

        // 270px -> slot = (270 - 14) / 3 = 85.3px -> text-only (80px) fits, icons (100px) do not.
        chooseCourtsideTabsLayout(
            availableWidthPx = 270f,
            labelWidthsPx = labelWidths,
            hasIcon = hasIcons,
            trackPaddingPx = 4f,
            gapPx = 3f,
            tabPaddingHPx = 10f,
            iconSlotPx = 20f,
        ) shouldBe CourtsideTabsLayout.EQUAL_TEXT_ONLY

        // 220px -> slot = (220 - 14) / 3 = 68.7px -> even text-only (80px) overflows -> scrollable.
        chooseCourtsideTabsLayout(
            availableWidthPx = 220f,
            labelWidthsPx = labelWidths,
            hasIcon = hasIcons,
            trackPaddingPx = 4f,
            gapPx = 3f,
            tabPaddingHPx = 10f,
            iconSlotPx = 20f,
        ) shouldBe CourtsideTabsLayout.SCROLLABLE

        // Without icons, skips EQUAL_WITH_ICONS directly to EQUAL_TEXT_ONLY when it fits.
        chooseCourtsideTabsLayout(
            availableWidthPx = 320f,
            labelWidthsPx = labelWidths,
            hasIcon = listOf(false, false, false),
            trackPaddingPx = 4f,
            gapPx = 3f,
            tabPaddingHPx = 10f,
            iconSlotPx = 20f,
        ) shouldBe CourtsideTabsLayout.EQUAL_TEXT_ONLY
    }
}
