package com.badmintontracker.android.scoring

import androidx.compose.ui.graphics.Color
import com.badmintontracker.shared.scoring.Side
import io.kotest.matchers.shouldBe
import kotlin.test.Test

class ScoringBoardColorsTest {

    @Test
    fun courtside_scoreboard_numeral_colors_match_lime_home_and_violet_away() {
        scoreboardNumeralColor(Side.HOME) shouldBe Color(0xFFC2FC62)
        scoreboardNumeralColor(Side.AWAY) shouldBe Color(0xFFBA9BFF)
    }
}
