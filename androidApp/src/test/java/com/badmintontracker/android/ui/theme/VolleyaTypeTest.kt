package com.badmintontracker.android.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badmintontracker.android.cliplist.DrawerList
import io.kotest.assertions.withClue
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe
import kotlin.test.Test

/**
 * The mirror of iosApp's VolleyaTypeTests. Asserts the scale table rather than
 * the built TextStyles, which need a font resource this source set cannot load.
 */
class VolleyaTypeTest {
    private data class Expected(
        val name: String,
        val role: VolleyaScale.Role,
        val sizeSp: Float,
        val weight: FontWeight,
        val trackingEm: Float,
        val lineHeightMultiple: Float,
    )

    // Every number, for every role. This is what makes the two platforms'
    // scale tables checkable against each other role by role - the reason the
    // scale was split out of the built styles in the first place.
    private val expectations = listOf(
        Expected("clock", VolleyaScale.clock, 13f, FontWeight.Medium, 0.050f, 1.30f),
        Expected("sectionTitle", VolleyaScale.sectionTitle, 19f, FontWeight.Bold, -0.010f, 1.20f),
        Expected("sectionDetail", VolleyaScale.sectionDetail, 13f, FontWeight.Normal, 0f, 1.40f),
        Expected("tab", VolleyaScale.tab, 14f, FontWeight.SemiBold, -0.010f, 1.30f),
        Expected("filterLabel", VolleyaScale.filterLabel, 12f, FontWeight.SemiBold, -0.010f, 1.30f),
        Expected("display", VolleyaScale.display, 40f, FontWeight.Medium, -0.035f, 1.08f),
        Expected("headlineLarge", VolleyaScale.headlineLarge, 28f, FontWeight.Medium, -0.030f, 1.15f),
        Expected("headlineMedium", VolleyaScale.headlineMedium, 22f, FontWeight.Medium, -0.020f, 1.20f),
        Expected("statNumber", VolleyaScale.statNumber, 26f, FontWeight.Medium, -0.030f, 1.15f),
        Expected("wordmark", VolleyaScale.wordmark, 24f, FontWeight.Bold, -0.010f, 1.20f),
        Expected("titleLarge", VolleyaScale.titleLarge, 16f, FontWeight.SemiBold, -0.010f, 1.30f),
        Expected("titleMedium", VolleyaScale.titleMedium, 15f, FontWeight.SemiBold, -0.010f, 1.30f),
        Expected("labelMedium", VolleyaScale.labelMedium, 13f, FontWeight.SemiBold, -0.010f, 1.30f),
        Expected("bodyLarge", VolleyaScale.bodyLarge, 16f, FontWeight.Normal, 0f, 1.45f),
        Expected("bodyMedium", VolleyaScale.bodyMedium, 14f, FontWeight.Normal, 0f, 1.45f),
        Expected("bodySmall", VolleyaScale.bodySmall, 12f, FontWeight.Normal, 0f, 1.40f),
        Expected("labelSmall", VolleyaScale.labelSmall, 11f, FontWeight.Medium, 0.050f, 1.30f),
    )

    @Test
    fun player_and_match_lists_share_the_page_grid() {
        DrawerList.sideMargin shouldBe 24.dp
        DrawerList.rowPaddingH shouldBe 16.dp
        DrawerList.rowPaddingV shouldBe 14.dp
        DrawerList.gap shouldBe 12.dp
        DrawerList.rowGap shouldBe 8.dp
    }

    @Test
    fun scale_matches_the_design() {
        for (e in expectations) {
            withClue(e.name) {
                e.role.sizeSp shouldBe e.sizeSp
                e.role.weight shouldBe e.weight
                e.role.trackingEm shouldBe e.trackingEm
            }
        }
    }

    @Test
    fun line_heights_match_ios() {
        // Mirror of iosApp's testLineHeightsMatchAndroid. Stored on both
        // platforms, so it is asserted on both.
        for (e in expectations) {
            withClue(e.name) {
                e.role.lineHeightMultiple shouldBe e.lineHeightMultiple
            }
        }
    }

    @Test
    fun tracking_converts_to_sp() {
        // -0.035em at 40sp is -1.4sp. Same arithmetic as iOS's kerning, and the
        // same thing that gets got wrong when the scale is edited.
        VolleyaScale.display.trackingSp shouldBe (-1.4f plusOrMinus 0.001f)
        VolleyaScale.labelSmall.trackingSp shouldBe (0.55f plusOrMinus 0.001f)
    }

    @Test
    fun every_material_slot_is_archivo() {
        // Guards against the exact regression this test was added for: before
        // this task VolleyaTypography set every slot it populated to the system
        // font, so the app was consistently on one typeface. Populating only
        // some of M3's fifteen slots with Archivo and leaving the rest on the
        // default would put two typefaces on the same screen.
        val slots = listOf(
            "displayLarge" to VolleyaTypography.displayLarge,
            "displayMedium" to VolleyaTypography.displayMedium,
            "displaySmall" to VolleyaTypography.displaySmall,
            "headlineLarge" to VolleyaTypography.headlineLarge,
            "headlineMedium" to VolleyaTypography.headlineMedium,
            "headlineSmall" to VolleyaTypography.headlineSmall,
            "titleLarge" to VolleyaTypography.titleLarge,
            "titleMedium" to VolleyaTypography.titleMedium,
            "titleSmall" to VolleyaTypography.titleSmall,
            "bodyLarge" to VolleyaTypography.bodyLarge,
            "bodyMedium" to VolleyaTypography.bodyMedium,
            "bodySmall" to VolleyaTypography.bodySmall,
            "labelLarge" to VolleyaTypography.labelLarge,
            "labelMedium" to VolleyaTypography.labelMedium,
            "labelSmall" to VolleyaTypography.labelSmall,
        )
        for ((name, style) in slots) {
            withClue(name) {
                style.fontFamily shouldBe Archivo
            }
        }
    }

    private data class DesignSlot(
        val name: String,
        val built: TextStyle,
        val scale: VolleyaScale.Role,
    )

    // Pairs each M3 slot the design scale owns with the VolleyaScale row it is
    // supposed to be wired to. One line per slot, so a new design slot is one
    // line to add.
    private val designSlots = listOf(
        DesignSlot("clock", VolleyaTypeExtras.clock, VolleyaScale.clock),
        DesignSlot("sectionTitle", VolleyaTypeExtras.sectionTitle, VolleyaScale.sectionTitle),
        DesignSlot("sectionDetail", VolleyaTypeExtras.sectionDetail, VolleyaScale.sectionDetail),
        DesignSlot("tab", VolleyaTypeExtras.tab, VolleyaScale.tab),
        DesignSlot("filterLabel", VolleyaTypeExtras.filterLabel, VolleyaScale.filterLabel),
        DesignSlot("headlineLarge", VolleyaTypography.headlineLarge, VolleyaScale.headlineLarge),
        DesignSlot("headlineMedium", VolleyaTypography.headlineMedium, VolleyaScale.headlineMedium),
        DesignSlot("titleLarge", VolleyaTypography.titleLarge, VolleyaScale.titleLarge),
        DesignSlot("titleMedium", VolleyaTypography.titleMedium, VolleyaScale.titleMedium),
        DesignSlot("labelMedium", VolleyaTypography.labelMedium, VolleyaScale.labelMedium),
        DesignSlot("bodyLarge", VolleyaTypography.bodyLarge, VolleyaScale.bodyLarge),
        DesignSlot("bodyMedium", VolleyaTypography.bodyMedium, VolleyaScale.bodyMedium),
        DesignSlot("bodySmall", VolleyaTypography.bodySmall, VolleyaScale.bodySmall),
        DesignSlot("labelSmall", VolleyaTypography.labelSmall, VolleyaScale.labelSmall),
    )

    @Test
    fun design_slots_carry_their_scale_rows_metrics() {
        // every_material_slot_is_archivo only checks fontFamily, so it would
        // not catch a design slot wired to the wrong VolleyaScale row, or one
        // quietly reverted to Default.<slot>.archivo() (which is also
        // Archivo, just at M3's own size). This checks the wiring itself: the
        // built TextStyle for each design-owned slot must carry the size,
        // weight, line height and tracking its own VolleyaScale row specifies.
        //
        // Deliberately excludes the six undesigned slots (displayLarge/
        // Medium/Small, headlineSmall, titleSmall, labelLarge): those keep
        // M3's own metrics on purpose, and pinning their numbers here would
        // freeze values this task does not own and did not choose.
        for (slot in designSlots) {
            withClue(slot.name) {
                slot.built.fontSize shouldBe slot.scale.sizeSp.sp
                slot.built.fontWeight shouldBe slot.scale.weight
                slot.built.lineHeight shouldBe (slot.scale.sizeSp * slot.scale.lineHeightMultiple).sp
                slot.built.letterSpacing shouldBe slot.scale.trackingSp.sp
            }
        }
    }
}
