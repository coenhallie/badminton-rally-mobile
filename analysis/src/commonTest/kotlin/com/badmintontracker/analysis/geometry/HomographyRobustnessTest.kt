package com.badmintontracker.analysis.geometry

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.test.assertFailsWith

class HomographyRobustnessTest {

    private val validMap = listOf(
        "top_left", "top_right", "bottom_right", "bottom_left",
        "net_left", "net_right",
        "service_line_near_left", "service_line_near_right",
        "service_line_far_left", "service_line_far_right",
        "center_near", "center_far",
    ).mapIndexed { i, k -> k to listOf(100.0 + i * 20.0, 200.0 + i * 15.0) }.toMap()

    @Test
    fun malformed_matrices_do_not_throw_index_out_of_bounds() {
        val shortRows: Matrix3x3 = listOf(listOf(1.0, 0.0, 0.0), listOf(0.0, 1.0, 0.0))
        val shortCols: Matrix3x3 = listOf(listOf(1.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0))
        val identity: Matrix3x3 = listOf(listOf(1.0, 0.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0))

        shortRows.apply(1.0, 2.0).shouldBeNull()
        shortCols.apply(1.0, 2.0).shouldBeNull()
        invert3x3(shortRows).shouldBeNull()
        invert3x3(shortCols).shouldBeNull()
        invert3x3Into(DoubleArray(4), DoubleArray(9)) shouldBe false
        invert3x3Into(DoubleArray(9), DoubleArray(4)) shouldBe false
        assertFailsWith<IllegalArgumentException> { multiply3x3(shortRows, identity) }
        assertFailsWith<IllegalArgumentException> { multiply3x3(identity, shortCols) }
    }

    @Test
    fun nan_and_infinity_inputs_are_rejected_across_homography_ops() {
        val nanMat: Matrix3x3 = listOf(
            listOf(Double.NaN, 0.0, 0.0),
            listOf(0.0, 1.0, 0.0),
            listOf(0.0, 0.0, 1.0),
        )
        val nanWMat: Matrix3x3 = listOf(
            listOf(1.0, 0.0, 0.0),
            listOf(0.0, 1.0, 0.0),
            listOf(0.0, 0.0, Double.NaN),
        )
        val infMat: Matrix3x3 = listOf(
            listOf(Double.POSITIVE_INFINITY, 0.0, 0.0),
            listOf(0.0, 1.0, 0.0),
            listOf(0.0, 0.0, 1.0),
        )
        val identity: Matrix3x3 = listOf(listOf(1.0, 0.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0))

        nanMat.apply(1.0, 2.0).shouldBeNull()
        nanWMat.apply(1.0, 2.0).shouldBeNull()
        infMat.apply(1.0, 2.0).shouldBeNull()
        identity.apply(Double.NaN, 1.0).shouldBeNull()
        identity.apply(1.0, Double.POSITIVE_INFINITY).shouldBeNull()

        invert3x3(nanMat).shouldBeNull()
        invert3x3(nanWMat).shouldBeNull()
        invert3x3(infMat).shouldBeNull()

        val dst = listOf(Point(0.0, 0.0), Point(6.1, 0.0), Point(6.1, 13.4), Point(0.0, 13.4))
        val nanSrc = listOf(Point(Double.NaN, 0.0), Point(10.0, 0.0), Point(10.0, 10.0), Point(0.0, 10.0))
        val infSrc = listOf(Point(Double.POSITIVE_INFINITY, 0.0), Point(10.0, 0.0), Point(10.0, 10.0), Point(0.0, 10.0))
        calculateHomography(nanSrc, dst).shouldBeNull()
        calculateHomography(infSrc, dst).shouldBeNull()
    }

    @Test
    fun metres_per_pixel_rejects_non_positive_or_non_finite_step() {
        val identity: Matrix3x3 = listOf(listOf(1.0, 0.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0))
        identity.metresPerPixelAt(Point(10.0, 10.0), 0.0).shouldBeNull()
        identity.metresPerPixelAt(Point(10.0, 10.0), -2.0).shouldBeNull()
        identity.metresPerPixelAt(Point(10.0, 10.0), Double.NaN).shouldBeNull()
        identity.metresPerPixelAt(Point(10.0, 10.0), Double.POSITIVE_INFINITY).shouldBeNull()
    }

    @Test
    fun max_residual_returns_null_when_any_distance_is_non_finite() {
        val kp = CourtKeypoints.fromMap(validMap)!!
        val withNaN = kp.copy(topLeft = Point(Double.NaN, 10.0))
        val identity: Matrix3x3 = listOf(listOf(1.0, 0.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0))
        withNaN.maxResidualM(identity).shouldBeNull()
    }

    @Test
    fun court_keypoints_from_map_rejects_non_finite_coordinates() {
        CourtKeypoints.fromMap(validMap + ("top_left" to listOf(Double.NaN, 10.0))).shouldBeNull()
        CourtKeypoints.fromMap(validMap + ("net_right" to listOf(10.0, Double.POSITIVE_INFINITY))).shouldBeNull()
        CourtKeypoints.fromMap(validMap + ("center_far" to listOf(Double.NEGATIVE_INFINITY, 5.0))).shouldBeNull()
    }
}
