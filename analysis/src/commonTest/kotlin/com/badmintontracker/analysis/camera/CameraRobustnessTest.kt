package com.badmintontracker.analysis.camera

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CameraRobustnessTest {

    @Test
    fun normalise_rejects_nan_infinity_zero_and_malformed_shapes() {
        val nanH = listOf(listOf(1.0, 0.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, Double.NaN))
        val infH = listOf(listOf(1.0, 0.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, Double.POSITIVE_INFINITY))
        val nanEntry = listOf(listOf(Double.NaN, 0.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0))
        val badShape = listOf(listOf(1.0, 0.0))

        normalise(nanH).shouldBeNull()
        normalise(infH).shouldBeNull()
        normalise(nanEntry).shouldBeNull()
        normalise(badShape).shouldBeNull()
    }

    @Test
    fun camera_motion_tracker_rejects_non_finite_timestamps() {
        val tracker = CameraMotionTracker(0.1, 480, 270)
        val img = Synthetic.texture(480, 270, 7)

        tracker.wants(Double.NaN) shouldBe false
        tracker.wants(Double.POSITIVE_INFINITY) shouldBe false
        tracker.wants(Double.NEGATIVE_INFINITY) shouldBe false

        tracker.offer(Double.NaN, img)
        tracker.offer(Double.POSITIVE_INFINITY, img)
        tracker.finish().shouldBeNull()

        // Valid marking frame still works cleanly afterwards.
        tracker.wants(0.1) shouldBe true
        tracker.offer(0.1, img)
        tracker.offer(Double.NaN, img)
        val motion = tracker.finish()!!
        motion.samples.size shouldBe 1
        motion.samples[0].timestamp shouldBe 0.1
    }

    @Test
    fun camera_motion_blend_handles_zero_and_nan_h22_and_non_finite_query() {
        val a = listOf(listOf(1.0, 0.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0))
        val b = listOf(listOf(1.0, 0.0, 10.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, -1.0))
        val motion = CameraMotion.of(0.0, listOf(CameraSample(0.0, a), CameraSample(0.2, b)))

        // Midpoint w = 0.5 makes m[2][2] = 0.0 -> must return null instead of Infinity/NaN.
        motion.at(0.1).shouldBeNull()
        motion.at(Double.NaN).shouldBeNull()
        motion.at(Double.POSITIVE_INFINITY).shouldBeNull()
    }

    @Test
    fun grey_image_rejects_int_overflow_and_handles_non_finite_sample() {
        // 65536 * 65536 overflows 32-bit Int to 0!
        assertFailsWith<IllegalArgumentException> {
            GreyImage(65536, 65536, FloatArray(0))
        }
        val img = GreyImage(4, 4, FloatArray(16) { it.toFloat() })
        assertTrue(img.sample(Double.NaN, 1.0).isNaN())
        assertTrue(img.sample(1.0, Double.NaN).isNaN())
        assertTrue(img.sample(Double.POSITIVE_INFINITY, 1.0).isNaN())
    }

    @Test
    fun lucas_kanade_handles_nan_guess_and_nan_pixels_without_crashing() {
        val ref = Synthetic.texture(64, 64, 3)
        val refPyr = pyramid(ref, PYRAMID_LEVELS)
        val corners = listOf(32.0 to 32.0, Double.NaN to 32.0)
        val templates = AnchoredTemplates(refPyr, corners)

        val guesses = doubleArrayOf(Double.NaN, Double.POSITIVE_INFINITY, 32.0, 32.0)
        val (_, ok) = templates.track(refPyr, guesses)
        ok[0] shouldBe false
        ok[1] shouldBe false
    }

    @Test
    fun luma_validates_dimensions_offset_stride_and_buffer_bounds() {
        val plane = ByteArray(16)
        assertFailsWith<IllegalArgumentException> { Luma.downsample(plane, 0, 0, 4, 4, 2, 2) }
        assertFailsWith<IllegalArgumentException> { Luma.downsample(plane, 0, 4, 0, 4, 2, 2) }
        assertFailsWith<IllegalArgumentException> { Luma.downsample(plane, 0, 4, 4, 4, 0, 2) }
        assertFailsWith<IllegalArgumentException> { Luma.downsample(plane, 0, 4, 4, 4, 2, 0) }
        assertFailsWith<IllegalArgumentException> { Luma.downsample(plane, -1, 4, 4, 4, 2, 2) }
        assertFailsWith<IllegalArgumentException> { Luma.downsample(plane, 0, 4, 4, 3, 2, 2) }
        assertFailsWith<IllegalArgumentException> { Luma.downsample(plane, 1, 4, 4, 4, 2, 2) }
        assertFailsWith<IllegalArgumentException> { Luma.downsampleWith(0, 4, 2, 2) { _, _ -> 0 } }
        assertFailsWith<IllegalArgumentException> { Luma.downsampleWith(4, 4, 0, 2) { _, _ -> 0 } }
    }
}
