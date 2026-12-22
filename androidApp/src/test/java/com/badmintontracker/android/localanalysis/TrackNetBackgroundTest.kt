package com.badmintontracker.android.localanalysis

import com.badmintontracker.analysis.shuttle.medianBackground
import io.kotest.matchers.shouldBe
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals

class TrackNetBackgroundTest {

    @Test
    fun reduceFlatBackground_matches_list_medianBackground_across_odd_and_even_frame_counts() {
        val width = 8
        val height = 6
        val frameLength = width * height * 3
        val rng = Random(12345)

        for (frameCount in listOf(1, 2, 3, 4, 7, 10)) {
            val frames = List(frameCount) { ByteArray(frameLength) { rng.nextInt(256).toByte() } }
            val flat = ByteArray(frameCount * frameLength)
            frames.forEachIndexed { idx, frame ->
                frame.copyInto(flat, destinationOffset = idx * frameLength)
            }

            val expectedMedian = medianBackground(frames)
            val expectedTensor = FloatArray(3 * width * height)
            FramePreprocessor.toChwTensor(expectedMedian, width, height, expectedTensor)

            val actualTensor = reduceFlatBackground(flat, frameCount, width, height)
            assertContentEquals(expectedTensor, actualTensor, "mismatch for frameCount=$frameCount")
        }
    }

    @Test
    fun visibleImageSize_prefers_positive_crop_rect_and_falls_back_to_buffer_size() {
        visibleImageSize(1920, 1088, 1920, 1080) shouldBe (1920 to 1080)
        visibleImageSize(1920, 1088, null, null) shouldBe (1920 to 1088)
        visibleImageSize(1920, 1088, 0, -1) shouldBe (1920 to 1088)
    }

    @Test
    fun backgroundSampleTimesUs_spaces_timestamps_across_duration() {
        backgroundSampleTimesUs(durationUs = 10_000_000L, totalFrames = 0, maxSamples = 300) shouldBe emptyList()
        backgroundSampleTimesUs(durationUs = 10_000_000L, totalFrames = 1, maxSamples = 300) shouldBe listOf(0L)
        backgroundSampleTimesUs(durationUs = 0L, totalFrames = 100, maxSamples = 300) shouldBe listOf(0L)
        backgroundSampleTimesUs(durationUs = 10_000_000L, totalFrames = 5, maxSamples = 300) shouldBe
            listOf(0L, 2_500_000L, 5_000_000L, 7_500_000L, 10_000_000L)
        val capped = backgroundSampleTimesUs(durationUs = 60_000_000L, totalFrames = 1800, maxSamples = 300)
        capped.size shouldBe 300
        capped.first() shouldBe 0L
        capped.last() shouldBe 60_000_000L
    }

    @Test
    fun clipCutWatchdog_stalls_only_after_timeout_without_progress() {
        var now = 1_000L
        val watchdog = ClipCutWatchdog(clockMs = { now }, limitMs = 30_000L)

        watchdog.stalled() shouldBe false
        now = 30_999L
        watchdog.stalled() shouldBe false
        watchdog.recordProgress()
        now = 60_998L
        watchdog.stalled() shouldBe false
        now = 60_999L
        watchdog.stalled() shouldBe true
    }
}
