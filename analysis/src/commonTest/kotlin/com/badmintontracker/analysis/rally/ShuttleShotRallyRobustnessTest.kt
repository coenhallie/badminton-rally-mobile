package com.badmintontracker.analysis.rally

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.shots.FrameSample
import com.badmintontracker.analysis.shots.detectShuttleShots
import com.badmintontracker.analysis.shuttle.HeatmapCoord
import com.badmintontracker.analysis.shuttle.ShuttleDetection
import com.badmintontracker.analysis.shuttle.ShuttleSample
import com.badmintontracker.analysis.shuttle.buildFilteredTrack
import com.badmintontracker.analysis.shuttle.buildFusionTrack
import com.badmintontracker.analysis.shuttle.heatmapToCoord
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ShuttleShotRallyRobustnessTest {

    @Test
    fun shot_detection_handles_non_finite_fps_and_non_finite_shuttle_coords() {
        val validFrames = (0 until 60).map { i ->
            val x = if (i < 30) 100.0 + i * 40.0 else 1300.0 - (i - 30) * 40.0
            FrameSample(i, i / 30.0, ShuttleSample(x, 300.0, visible = true))
        }
        detectShuttleShots(validFrames, Double.NaN) shouldBe emptyList()
        detectShuttleShots(validFrames, Double.POSITIVE_INFINITY) shouldBe emptyList()
        detectShuttleShots(validFrames, 0.0) shouldBe emptyList()
        detectShuttleShots(validFrames, -30.0) shouldBe emptyList()

        val nanFrames = (0 until 60).map { i ->
            val sx = if (i == 27) Double.NaN else 100.0 + i * 20.0
            FrameSample(i, i / 30.0, ShuttleSample(sx, 300.0, visible = true))
        }
        detectShuttleShots(nanFrames, 30.0) shouldBe emptyList()
    }

    @Test
    fun heatmap_peak_ignores_infinite_and_nan_activations() {
        val hm = FloatArray(16)
        hm[5] = Float.POSITIVE_INFINITY
        hm[6] = Float.NaN
        heatmapToCoord(hm, 4, 4) shouldBe HeatmapCoord.NOT_VISIBLE

        // With a finite blob alongside an infinite pixel, only the finite blob is returned.
        hm[10] = 0.9f
        val got = heatmapToCoord(hm, 4, 4)
        got.visible shouldBe true
        assertTrue(got.x.isFinite() && got.y.isFinite())
        got.x shouldBe 2.0
        got.y shouldBe 2.0
    }

    @Test
    fun fusion_track_and_filtered_track_guard_negative_frames_empty_corners_and_nan() {
        assertFailsWith<IllegalArgumentException> {
            buildFusionTrack(emptyMap(), emptyMap(), 30.0, 1920, 1080, null, totalFrames = -1)
        }

        // Empty court corners must not divide by zero in shuttleRoi/courtRoi.
        val fusionEmptyCorners = buildFusionTrack(
            trackNet = mapOf(0 to ShuttleSample(500.0, 500.0, visible = true)),
            detections = emptyMap(),
            fps = 30.0,
            videoWidth = 1920,
            videoHeight = 1080,
            courtCorners = emptyList(),
            totalFrames = 1,
        )
        fusionEmptyCorners[0]!!.visible shouldBe true

        // NaN coordinate must not poison prev or emit visible NaN sample.
        val fusionNan = buildFusionTrack(
            trackNet = mapOf(
                0 to ShuttleSample(Double.NaN, 500.0, visible = true),
                1 to ShuttleSample(500.0, 500.0, visible = true),
                2 to ShuttleSample(502.0, 500.0, visible = true), // barely moved from frame 1 -> rejected
            ),
            detections = mapOf(0 to listOf(ShuttleDetection(Double.POSITIVE_INFINITY, 10.0, 0.9))),
            fps = 30.0,
            videoWidth = 1920,
            videoHeight = 1080,
            courtCorners = null,
            totalFrames = 3,
        )
        fusionNan[0]!!.visible shouldBe false
        fusionNan[1]!!.visible shouldBe true
        fusionNan[2]!!.visible shouldBe false

        val filteredNan = buildFilteredTrack(
            raw = mapOf(
                0 to ShuttleSample(Double.NaN, 500.0, visible = true),
                1 to ShuttleSample(500.0, 500.0, visible = true),
                2 to ShuttleSample(502.0, 500.0, visible = true),
            ),
            fps = 30.0,
            videoWidth = 1920,
            videoHeight = 1080,
            courtCorners = emptyList(),
        )
        filteredNan[0]!!.visible shouldBe false
        filteredNan[1]!!.visible shouldBe true
        filteredNan[2]!!.visible shouldBe false
    }

    @Test
    fun refine_rallies_never_emits_inverted_bounds_or_negative_duration() {
        val filtered = listOf(
            rally(1, 0.0, 10.0),
            rally(2, 10.0, 10.04),
            rally(3, 10.06, 20.0),
        )
        val refined = refineRallies(filtered, emptyList(), fps = Double.NaN)
        assertTrue(refined.all { it.startTimestamp <= it.endTimestamp && it.durationSeconds >= 0.0 })
        assertTrue(refined.all { it.startFrame <= it.endFrame })
    }

    @Test
    fun shot_gap_detector_handles_duplicate_timestamps_and_unsorted_fallback() {
        val fps = 30.0
        val sortedFrames = ArrayList<FrameSample>()
        var f = 0
        for (s in 0 until 6) {
            val forward = s % 2 == 0
            for (i in 0 until 24) {
                val x = if (forward) 300.0 + i * 45.0 else 1380.0 - i * 45.0
                sortedFrames.add(FrameSample(f, f / fps, ShuttleSample(x, 400.0, visible = true)))
                f++
            }
        }
        val expected = detectRalliesFromShots(sortedFrames, fps)
        expected.size shouldBe 1

        // Adding a single unsorted trailing idle frame triggers fallback cleanly with identical rally result.
        val withUnsortedTail = sortedFrames + listOf(
            FrameSample(200, 10.0, null),
            FrameSample(199, 9.5, null),
        )
        detectRalliesFromShots(withUnsortedTail, fps) shouldBe expected

        // Many rallies over a long video exercise O((N + R) log N) prefix-sum binary search.
        val manyFrames = ArrayList<FrameSample>(40_000)
        var frameIdx = 0
        repeat(80) {
            for (s in 0 until 6) {
                val forward = s % 2 == 0
                for (i in 0 until 24) {
                    val x = if (forward) 300.0 + i * 45.0 else 1380.0 - i * 45.0
                    manyFrames.add(FrameSample(frameIdx, frameIdx / fps, ShuttleSample(x, 400.0, visible = true)))
                    frameIdx++
                }
            }
            repeat(150) {
                manyFrames.add(FrameSample(frameIdx, frameIdx / fps, null))
                frameIdx++
            }
        }
        detectRalliesFromShots(manyFrames, fps).size shouldBe 80
    }
}
