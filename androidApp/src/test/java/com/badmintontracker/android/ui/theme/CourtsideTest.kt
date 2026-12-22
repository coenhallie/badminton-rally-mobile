package com.badmintontracker.android.ui.theme

import io.kotest.assertions.withClue
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.doubles.shouldBeGreaterThanOrEqual
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlin.math.pow
import kotlin.test.Test

/**
 * Mirrors iosApp's Courtside assertions in `VolleyaPaletteTests.swift`:
 * WCAG AA contrast across light & dark modes, `CourtShares.of`, and
 * `CourtsideClock.label`.
 */
class CourtsideTest {

    private fun channel(c: Long): Double {
        val v = c / 255.0
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(rgb: Long): Double =
        0.2126 * channel((rgb shr 16) and 0xFF) +
        0.7152 * channel((rgb shr 8) and 0xFF) +
        0.0722 * channel(rgb and 0xFF)

    private fun contrast(a: Long, b: Long): Double {
        val (la, lb) = luminance(a) to luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private val themes = listOf<Pair<String, (VolleyaPalette.Tone) -> Long>>(
        "light" to { it.light },
        "dark" to { it.dark },
    )

    @Test
    fun courtside_reading_and_action_contrast_clears_aa() {
        for ((theme, pick) in themes) {
            val backgrounds = listOf(
                "canvas" to pick(CourtsideInk.canvas),
                "surface" to pick(CourtsideInk.surface),
                "raised" to pick(CourtsideInk.raised),
            )
            val foregrounds = listOf(
                "text" to pick(CourtsideInk.text),
                "muted" to pick(CourtsideInk.muted),
                "lime" to pick(CourtsideInk.lime),
                "violet" to pick(CourtsideInk.violet),
            )
            for ((fgName, fg) in foregrounds) {
                for ((bgName, bg) in backgrounds) {
                    withClue("$theme $fgName on $bgName") {
                        contrast(fg, bg).shouldBeGreaterThanOrEqual(4.5)
                    }
                }
            }
            withClue("$theme canvas on lime (onPrimary on primary)") {
                contrast(pick(CourtsideInk.canvas), pick(CourtsideInk.lime))
                    .shouldBeGreaterThanOrEqual(4.5)
            }
        }
    }

    @Test
    fun destructive_actions_read_on_courtside_cards() {
        for ((theme, pick) in themes) {
            for ((bgName, bg) in listOf(
                "canvas" to pick(CourtsideInk.canvas),
                "surface" to pick(CourtsideInk.surface),
                "raised" to pick(CourtsideInk.raised),
            )) {
                withClue("$theme error on $bgName") {
                    contrast(pick(VolleyaPalette.error), bg).shouldBeGreaterThanOrEqual(4.5)
                }
            }
        }
    }

    @Test
    fun courtside_player_initials_and_snackbar_clear_aa() {
        for ((theme, pick) in themes) {
            withClue("$theme playerInitials on sideHome") {
                contrast(pick(CourtsideInk.playerInitials), pick(CourtsideInk.sideHome))
                    .shouldBeGreaterThanOrEqual(4.5)
            }
            withClue("$theme canvas on text (inverse snackbar)") {
                contrast(pick(CourtsideInk.canvas), pick(CourtsideInk.text))
                    .shouldBeGreaterThanOrEqual(4.5)
            }
        }
    }

    @Test
    fun court_shares_require_valid_pipeline_fractions() {
        val values = CourtShares.of(front = 0.094, middle = 0.854, rear = 0.052).shouldNotBeNull()
        values.front shouldBe (0.094 plusOrMinus 1e-6)
        values.middle shouldBe (0.854 plusOrMinus 1e-6)
        values.rear shouldBe (0.052 plusOrMinus 1e-6)

        val boundary = CourtShares.of(front = 1.0, middle = 0.0, rear = 0.0).shouldNotBeNull()
        boundary.front shouldBe 1.0

        CourtShares.of(front = 0.0, middle = 0.0, rear = 0.0).shouldBeNull()
        CourtShares.of(front = 0.8, middle = 0.0, rear = 0.3).shouldBeNull()
        CourtShares.of(front = -0.7, middle = 0.4, rear = 0.1).shouldBeNull()
        CourtShares.of(front = -0.1, middle = 0.6, rear = 0.5).shouldBeNull()
        CourtShares.of(front = Double.NaN, middle = 0.75, rear = 0.25).shouldBeNull()
        CourtShares.of(front = Double.POSITIVE_INFINITY, middle = 0.0, rear = 0.0).shouldBeNull()
        CourtShares.of(front = Double.NEGATIVE_INFINITY, middle = 1.0, rear = 0.0).shouldBeNull()
    }

    @Test
    fun replay_clock_carries_seconds_and_preserves_zero() {
        CourtsideClock.label(0.0) shouldBe "0:00.00"
        CourtsideClock.label(59.997) shouldBe "1:00.00"
        CourtsideClock.label(125.08) shouldBe "2:05.08"
        CourtsideClock.label(Double.NaN) shouldBe "–"
        CourtsideClock.label(Double.POSITIVE_INFINITY) shouldBe "–"
        CourtsideClock.label(Double.NEGATIVE_INFINITY) shouldBe "–"
        CourtsideClock.label(-0.01) shouldBe "–"
        CourtsideClock.label(Int.MAX_VALUE / 100.0) shouldBe "–"
    }
}
