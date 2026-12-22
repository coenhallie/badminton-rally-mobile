package com.badmintontracker.android.localanalysis

import androidx.compose.ui.graphics.Color
import io.kotest.matchers.shouldBe
import org.junit.Test

class CourtsideReplayTest {

    @Test
    fun remaps_3d_court_replay_materials() {
        // Court surfaces & net
        CourtsideMaterials.remapRgb(0x061D1D) shouldBe 0x161329
        CourtsideMaterials.remapRgb(0x064137) shouldBe 0x2D264E
        CourtsideMaterials.remapRgb(0x105646) shouldBe 0x57458A
        CourtsideMaterials.remapRgb(0x098566) shouldBe 0x493A7C
        CourtsideMaterials.remapRgb(0x3AC385) shouldBe 0xBB9AFB
        CourtsideMaterials.remapRgb(0xE6FFF6) shouldBe 0xEBE7FF

        // Near player lime + Far player violet + bright shuttle
        CourtsideMaterials.color(0x57FCA8) shouldBe Color(0xFFC2FC62)
        CourtsideMaterials.color(0x16CC79) shouldBe Color(0xFF9ADE3B)
        CourtsideMaterials.color(0x08765C) shouldBe Color(0xFF49641F)
        CourtsideMaterials.color(0x8FC3FF) shouldBe Color(0xFFBA9BFF)
        CourtsideMaterials.color(0x408BFD) shouldBe Color(0xFF9764EB)
        CourtsideMaterials.color(0x24459C) shouldBe Color(0xFF4B3381)
        CourtsideMaterials.color(0xFFDC66) shouldBe Color(0xFFFFF1B5)
    }

    @Test
    fun remaps_shared_drill_diagram_materials() {
        CourtsideMaterials.color(0x0A191E) shouldBe Color(0xFF111022)
        CourtsideMaterials.color(0x193D3E) shouldBe Color(0xFF352F54)
        CourtsideMaterials.color(0x56C2AC) shouldBe Color(0xFFBCA8F9)
        CourtsideMaterials.color(0x59FFAD) shouldBe Color(0xFFC2FC62)
        CourtsideMaterials.color(0xADFFCD) shouldBe Color(0xFFDAFFA2)
        CourtsideMaterials.color(0x056953) shouldBe Color(0xFF476B20)
    }

    @Test
    fun preserves_unmapped_rgb_values_and_masks_alpha_channel() {
        CourtsideMaterials.remapRgb(0x123456) shouldBe 0x123456
        CourtsideMaterials.color(0x123456) shouldBe Color(0xFF123456)

        // Input with top alpha byte still maps cleanly.
        CourtsideMaterials.color(0xFF57FCA8.toInt()) shouldBe Color(0xFFC2FC62)
        CourtsideMaterials.color(0x808FC3FF.toInt()) shouldBe Color(0xFFBA9BFF)
    }

    @Test
    fun marker_predicates_match_expected_source_rgb_keys() {
        CourtsideMaterials.isNearMarker(0x57FCA8) shouldBe true
        CourtsideMaterials.isNearMarker(0xFF57FCA8.toInt()) shouldBe true
        CourtsideMaterials.isNearMarker(0x8FC3FF) shouldBe false

        CourtsideMaterials.isFarMarker(0x8FC3FF) shouldBe true
        CourtsideMaterials.isFarMarker(0x57FCA8) shouldBe false

        CourtsideMaterials.isShuttleBright(0xFFDC66) shouldBe true
        CourtsideMaterials.isShuttleBright(0xFFBC5A) shouldBe false
    }

    @Test
    fun material_table_contains_all_39_ios_entries_as_opaque_colors() {
        CourtsideMaterials.colors.size shouldBe 39
        CourtsideMaterials.colors.forEach { (source, target) ->
            CourtsideMaterials.color(source) shouldBe Color(0xFF000000L or target.toLong())
            CourtsideMaterials.color(source).alpha shouldBe 1f
        }
    }
}
