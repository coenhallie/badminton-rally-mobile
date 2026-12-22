package com.badmintontracker.analysis.court

import com.badmintontracker.analysis.camera.GreyImage
import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.Point
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertFailsWith

class CourtRobustnessTest {

    @Test
    fun rgb_image_rejects_32bit_int_overflow_dimensions() {
        assertFailsWith<IllegalArgumentException> {
            RgbImage(65536, 65536, IntArray(0))
        }
    }

    @Test
    fun court_model_references_court_geometry_constants() {
        CourtModel.W shouldBe Court.WIDTH_DOUBLES
        CourtModel.L shouldBe Court.LENGTH
        CourtModel.S shouldBe Court.SERVICE_LINE
        CourtModel.O shouldBe (Court.WIDTH_DOUBLES - Court.WIDTH_SINGLES) / 2
    }

    @Test
    fun gaussian_blur_rejects_non_finite_sigma_and_caps_huge_finite_sigma() {
        val img = GreyImage(8, 8, FloatArray(64) { 42f })
        assertFailsWith<IllegalArgumentException> { gaussianBlur(img, Double.NaN) }
        assertFailsWith<IllegalArgumentException> { gaussianBlur(img, Double.POSITIVE_INFINITY) }
        assertFailsWith<IllegalArgumentException> { gaussianBlur(img, Double.NEGATIVE_INFINITY) }
        assertFailsWith<IllegalArgumentException> { gaussianBlur(img, 0.0) }
        assertFailsWith<IllegalArgumentException> { gaussianBlur(img, -1.0) }

        val huge = gaussianBlur(img, 1e12)
        huge.width shouldBe 8
        huge.height shouldBe 8
    }

    @Test
    fun refine_court_returns_null_when_h0_last_entry_is_zero_or_non_finite() {
        val img = GreyImage(32, 32, FloatArray(32 * 32) { 100f })
        refineCourt(img, doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0)).shouldBeNull()
        refineCourt(img, doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, Double.NaN)).shouldBeNull()
        refineCourt(img, doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, Double.POSITIVE_INFINITY)).shouldBeNull()
    }

    @Test
    fun court_finder_from_corners_rejects_nan_corners_cleanly() {
        val img = RgbImage(64, 64, IntArray(64 * 64) { 0xFF808080.toInt() })
        val f = CourtFinder.fromCorners(
            img,
            listOf(Point(Double.NaN, 10.0), Point(50.0, 10.0), Point(50.0, 50.0), Point(10.0, 50.0)),
        )
        f.found shouldBe false
    }

    @Test
    fun timed_rethrows_cancellation_and_errors_but_catches_regular_exceptions() {
        assertFailsWith<CancellationException> {
            timed { throw CancellationException("cancelled") }
        }
        assertFailsWith<AssertionError> {
            timed { throw AssertionError("fatal error") }
        }
        val caught = timed { throw IllegalStateException("boom") }
        caught.found shouldBe false
        caught.reason shouldBe "error: boom"
    }
}
