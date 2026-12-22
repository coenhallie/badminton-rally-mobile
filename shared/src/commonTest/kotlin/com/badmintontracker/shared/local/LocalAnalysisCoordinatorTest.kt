package com.badmintontracker.shared.local

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import com.badmintontracker.analysis.geometry.COURT_KEYPOINT_POSITIONS
import com.badmintontracker.analysis.raw.RawBox
import com.badmintontracker.analysis.raw.RawFrame
import com.badmintontracker.analysis.raw.RawHeader
import com.badmintontracker.analysis.raw.RawInference
import com.badmintontracker.analysis.raw.RawKeypoint
import com.badmintontracker.analysis.raw.RawPerson
import com.badmintontracker.analysis.raw.RawShuttle
import com.badmintontracker.shared.model.CourtKeypoints
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LocalAnalysisCoordinatorTest {

    private val keypoints = CourtKeypoints(
        topLeft = listOf(200f, 200f), topRight = listOf(1700f, 200f),
        bottomRight = listOf(1700f, 900f), bottomLeft = listOf(200f, 900f),
        netLeft = listOf(200f, 550f), netRight = listOf(1700f, 550f),
        serviceLineNearLeft = listOf(200f, 430f), serviceLineNearRight = listOf(1700f, 430f),
        serviceLineFarLeft = listOf(200f, 670f), serviceLineFarRight = listOf(1700f, 670f),
        centerNear = listOf(950f, 430f), centerFar = listOf(950f, 670f),
    )

    /** Two oscillating exchanges: the same shape Phase1PipelineTest uses. */
    private fun twoExchanges(fps: Double = 30.0): RawInference {
        val visible = HashMap<Int, Pair<Double, Double>>()
        fun exchange(start: Int, swings: Int) {
            var f = start
            for (s in 0 until swings) {
                val forward = s % 2 == 0
                for (i in 0 until 24) {
                    visible[f] = (if (forward) 300.0 + i * 45.0 else 1380.0 - i * 45.0) to 400.0
                    f++
                }
            }
        }
        exchange(0, 6)
        exchange(300, 6)
        return RawInference(
            header = RawHeader(1, fps, 600, 1920, 1080, "test@1"),
            frames = (0 until 600).map { f ->
                val p = visible[f]
                RawFrame(
                    frame = f,
                    timestamp = f / fps,
                    shuttle = p?.let { RawShuttle(it.first.toFloat(), it.second.toFloat(), 0.9f, true) },
                    boxes = emptyList(),
                    persons = emptyList(),
                )
            },
        )
    }

    private class FakeEngine(
        private val inference: RawInference? = null,
        private val failure: Throwable? = null,
        private val progress: List<Float> = listOf(0.25f, 0.5f, 0.75f),
    ) : LocalInferenceEngine {
        var ran = 0
        var markingTimeS: Double? = null
        override suspend fun run(
            videoPath: String,
            markingTimeS: Double?,
            onProgress: (Float) -> Unit,
        ): RawInference {
            ran++
            this.markingTimeS = markingTimeS
            progress.forEach(onProgress)
            failure?.let { throw it }
            return inference!!
        }
    }

    private fun coordinator(engine: LocalInferenceEngine) = LocalAnalysisCoordinator(engine)

    @Test
    fun sourceClockSplitsAPauseEvenWhenTheDecodedFramesAreAdjacent() = runTest {
        // Two groups of three swings, separated by a five-second camera pause.
        // PTS start at 0.2 s, while the archive numbers poses from 17.
        val input = withPerson(twoExchanges(), 7)
        val frames = input.frames.take(144).mapIndexed { i, f ->
            // Keep every other shuttle so the sparse detector sees the exact turns.
            f.copy(frame = i + 17, timestamp = f.timestamp + if (i < 72) .2 else 5.2,
                shuttle = f.shuttle.takeIf { i % 2 == 0 })
        }
        val video = input.copy(header = input.header.copy(totalFrames = frames.size), frames = frames)
        val outcome = coordinator(FakeEngine(video)).analyze("vfr.mp4", keypoints).getOrThrow()
        assertEquals(listOf(24), outcome.playerTrack.samples.map { it.frame })
        assertEquals(10.0, outcome.result.videoMetadata.durationSeconds, 1e-6)
        assertEquals(2, outcome.result.rallies.size)
        assertEquals(2, outcome.clipWindows.size)
        // The replay consumes zero-based offsets, independently of the pose ID.
        for (r in outcome.result.rallies) {
            assertTrue(r.endFrame < 72 || r.startFrame >= 72)
            assertEquals(frames[r.startFrame].timestamp, r.startTimestamp)
            assertEquals(frames[r.endFrame].timestamp, r.endTimestamp)
        }
        val (left, right) = outcome.clipWindows
        assertEquals(24, left.rally.startFrame)
        assertEquals(48, left.rally.endFrame)
        assertEquals(96, right.rally.startFrame)
        assertEquals(120, right.rally.endFrame)
        assertEquals(3.3, left.clipEnd, 1e-6)
        assertEquals(6.4, right.clipStart, 1e-6)
        assertEquals(10.0, right.clipEnd, 1e-6)
    }

    @Test
    fun duplicateTimestampFallsBackForTheEntireRecording() = runTest {
        val input = twoExchanges()
        val frames = input.frames.map { f ->
            f.copy(frame = f.frame + 1, timestamp = if (f.frame == 1) .5 else .5 + f.timestamp)
        }
        val outcome = coordinator(FakeEngine(input.copy(frames = frames))).analyze("bad.mp4", keypoints).getOrThrow()
        assertEquals(20.0, outcome.result.videoMetadata.durationSeconds)
        assertEquals(24, outcome.clipWindows.first().rally.startFrame)
        assertEquals(.8, outcome.clipWindows.first().rally.startTimestamp)
    }

    @Test fun shortFlatExchangesGetSeparateClipsButOneReversalDoesNot() = runTest {
        val input = twoExchanges()
        val flat = input.copy(frames = input.frames.map { f ->
            val i = f.frame % 180 - 30
            val length = if (f.frame < 360) 24 else 16
            val x = when {
                i <= 8 -> 700 + 24 * i
                i <= 16 -> 892 - 29 * (i - 8)
                else -> 660 + 25 * (i - 16)
            }
            f.copy(shuttle = if (i in 0..length) RawShuttle(x.toFloat(), 380f, 1f, true) else null)
        })
        val result = coordinator(FakeEngine(flat)).analyze("/tmp/flat.mp4", keypoints) {}.getOrThrow()
        assertEquals(listOf(30, 210), result.clipWindows.map { it.rally.startFrame })
        assertEquals(listOf(54, 234), result.clipWindows.map { it.rally.endFrame })
        assertTrue(result.clipWindows.first().clipEnd <= result.clipWindows.last().clipStart)
    }

    /**
     * A lift and its return, seen from 5 m up and 12 m behind the net. Both players stand still.
     * The one turn between them is too little for the detectors.
     */
    @Test fun aRallyOnlyTheFlightsShowGetsAClipAndAReview() = runTest {
        fun pixel(x: Double, y: Double, z: Double): Pair<Float, Float> {
            val depth = 13 - (12*z + 5*y) / 13
            return (960 + 1200*x/depth).toFloat() to (540 + 1200*(5*z - 12*y)/(13*depth)).toFloat()
        }
        val fps = 30.0
        val lift = 2.0
        val hit = lift + 1.3
        val down = hit + 1.2
        // Position and velocity, slowed by the air.
        val shuttle = doubleArrayOf(.5, 1.0, 5.0, -4.044, 16.56, -26.96)
        val frames = List(240) { i ->
            val t = i / fps
            val (x, y) = pixel(shuttle[0], shuttle[1], shuttle[2])
            if (t in lift..<down) repeat(100) {
                val h = 1 / fps / 100
                val k = .19 * sqrt(shuttle[3]*shuttle[3] + shuttle[4]*shuttle[4] + shuttle[5]*shuttle[5])
                for (axis in 3..5) shuttle[axis] -= h * (k*shuttle[axis] + if (axis == 4) 9.81 else 0.0)
                for (axis in 0..2) shuttle[axis] += h * shuttle[axis+3]
            }
            if (abs(t + 1/fps - hit) < .001) doubleArrayOf(4.287, 6.937, 21.434).copyInto(shuttle, 3)
            val persons = listOf(.9 to 5.3, -.6 to -5.3).map { (foot, z) ->
                val joints = listOf(1.6, 1.65, 1.65, 1.6, 1.6, 1.4, 1.4, 1.1, 1.1, .9, .9, .9, .9, .5, .5, .09, .09)
                RawPerson(RawBox(0, .9f, 0f, 0f, 1f, 1f), joints.mapIndexed { j, height ->
                    pixel(foot + if (j % 2 == 0) .12 else -.12, height, z).let { RawKeypoint(it.first, it.second, .9f) }
                })
            }
            RawFrame(i, t, RawShuttle(x, y, 1f, true).takeIf { t >= lift && t <= down && y >= 0 }, emptyList(), persons)
        }
        val marks = COURT_KEYPOINT_POSITIONS.map { p -> pixel(p.x - 3.05, 0.0, p.y - 6.7).toList() }.let {
            CourtKeypoints(it[0], it[1], it[2], it[3], it[4], it[5], it[6], it[7], it[8], it[9], it[10], it[11])
        }
        val raw = RawInference(RawHeader(1, fps, frames.size, 1920, 1080, "fake"), frames)

        val outcome = coordinator(FakeEngine(raw)).analyze("/tmp/m.mp4", marks).getOrThrow()

        val clip = outcome.clipWindows.single()
        assertEquals(lift, clip.rally.startTimestamp, .1)
        assertEquals(down, clip.rally.endTimestamp, .1)
        assertEquals(listOf(clip.rally.startTimestamp), outcome.result.rallies.map { it.startTimestamp })
        val replay = Json.parseToJsonElement(assertNotNull(outcome.replayData)).jsonObject
        assertEquals(2, replay.getValue("flights").jsonArray.size)
        val bounds = replay.getValue("timing").jsonObject.getValue("bounds").jsonArray.single().jsonObject
        assertEquals(clip.clipStart, bounds.getValue("clipStart").jsonPrimitive.double)
        assertEquals(clip.clipEnd, bounds.getValue("clipEnd").jsonPrimitive.double)
    }

    private fun withPerson(raw: RawInference, frame: Int): RawInference {
        val kps = MutableList(17) { RawKeypoint(950f, 700f, 0.9f) }
        kps[15] = RawKeypoint(940f, 800f, 0.9f)
        kps[16] = RawKeypoint(960f, 800f, 0.9f)
        val person = RawPerson(RawBox(0, 0.9f, 0f, 0f, 1f, 1f), kps)
        return raw.copy(frames = raw.frames.map { if (it.frame == frame) it.copy(persons = listOf(person)) else it })
    }

    @Test
    fun poses_and_the_video_size_come_through_the_outcome() = runTest {
        val outcome = coordinator(FakeEngine(withPerson(twoExchanges(), frame = 7)))
            .analyze("/tmp/m.mp4", keypoints) {}
            .getOrThrow()
        assertEquals(listOf(7), outcome.poses.map { it.frame })
        assertEquals(7 / 30.0, outcome.poses.single().timestamp)
        assertEquals(listOf(7), outcome.playerTrack.samples.map { it.frame })
        assertEquals(1920, outcome.videoWidth)
        assertEquals(1080, outcome.videoHeight)
    }

    @Test
    fun a_followed_camera_and_the_frames_it_lost_are_said_in_the_log() = runTest {
        // One sample at 0 s. Frame 2 (0.067 s) is held from it; frame 7
        // (0.233 s) is past the 0.15 s hold, so its camera is unknown and it
        // yields no position. The log is where a thin track explains itself.
        val identity = listOf(listOf(1.0, 0.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0))
        val raw = withPerson(withPerson(twoExchanges(), frame = 2), frame = 7)
            .copy(camera = CameraMotion.of(0.0, listOf(CameraSample(0.0, identity))))
        val lines = mutableListOf<String>()

        val outcome = LocalAnalysisCoordinator(FakeEngine(raw), log = { lines += it })
            .analyze("/tmp/m.mp4", keypoints) {}
            .getOrThrow()

        outcome.playerTrack.samples.map { it.frame } shouldBe listOf(2)
        lines.contains("camera: followed with 1 samples") shouldBe true
        lines.contains("camera: 1 of 2 pose frames not followed; no positions taken for them") shouldBe true
    }

    @Test
    fun a_run_that_did_not_follow_the_camera_says_nothing_about_it() = runTest {
        val lines = mutableListOf<String>()

        LocalAnalysisCoordinator(FakeEngine(withPerson(twoExchanges(), frame = 7)), log = { lines += it })
            .analyze("/tmp/m.mp4", keypoints) {}
            .getOrThrow()

        lines.none { it.startsWith("camera:") } shouldBe true
    }

    @Test
    fun a_pose_less_run_has_no_poses() = runTest {
        val outcome = coordinator(FakeEngine(twoExchanges())).analyze("/tmp/m.mp4", keypoints) {}.getOrThrow()
        assertTrue(outcome.poses.isEmpty())
    }

    @Test
    fun a_scripted_track_produces_the_rallies_analysis_produces_for_it() = runTest {
        val outcome = coordinator(FakeEngine(twoExchanges()))
            .analyze("/tmp/match.mp4", keypoints).getOrThrow()
        // Exact bounds, not a count, and taken from runPhase1 on this same
        // track rather than assumed: the coordinator's only job is to not
        // distort what the pipeline returns, so the pipeline is the oracle.
        //
        // Note the first rally starts at 24, not at 27 where the gradient
        // detector alone puts it. results.json carries the UNION of the
        // gradient and raw shot-gap detections, and the shot-gap side reaches
        // further back. A coordinator that fed only the filtered track, or
        // rescaled the input, would move these.
        outcome.result.rallies.map { Triple(it.id, it.startFrame, it.endFrame) } shouldBe
            listOf(Triple(1, 24, 132), Triple(2, 300, 432))
        outcome.clipWindows.size shouldBe outcome.result.rallies.size
    }

    @Test
    fun shuttle_coordinates_reach_the_pipeline_in_source_pixels() = runTest {
        // RawInference carries source-video pixels already scaled back from
        // model space. A rescale slipping in here would be invisible until it
        // moved every rally boundary.
        val outcome = coordinator(FakeEngine(twoExchanges()))
            .analyze("/tmp/match.mp4", keypoints).getOrThrow()
        outcome.result.shuttlePositions["0"]!!.x shouldBe 300.0
        outcome.result.shuttlePositions["0"]!!.y shouldBe 400.0
    }

    @Test
    fun the_filename_comes_from_the_path_not_the_whole_path() = runTest {
        val outcome = coordinator(FakeEngine(twoExchanges()))
            .analyze("/var/mobile/Containers/Data/match one.mp4", keypoints).getOrThrow()
        outcome.result.videoMetadata.filename shouldBe "match one.mp4"
    }

    @Test
    fun progress_is_monotonic_and_completes_exactly_once() = runTest {
        val seen = ArrayList<Float>()
        coordinator(FakeEngine(twoExchanges())).analyze("/tmp/m.mp4", keypoints) { seen.add(it) }
        seen shouldBe seen.sorted()
        seen.count { it >= 1f } shouldBe 1
        seen.last() shouldBe 1f
    }

    @Test
    fun an_engine_failure_is_an_outcome_not_a_crash() = runTest {
        val result = coordinator(FakeEngine(failure = IllegalStateException("model missing")))
            .analyze("/tmp/m.mp4", keypoints)
        result.isFailure shouldBe true
        result.exceptionOrNull()!!.message shouldBe "model missing"
    }

    @Test
    fun an_unreadable_frame_rate_still_produces_rallies() = runTest {
        // fps = 0 reaches every detector's `fps <= 0` guard and would yield no
        // rallies at all. normalizeFps on this path is what stops a bad probe
        // silently costing the user their whole rally list, which is the guard
        // the cloud lacked.
        val outcome = coordinator(FakeEngine(twoExchanges(fps = 0.0)))
            .analyze("/tmp/m.mp4", keypoints).getOrThrow()
        (outcome.result.rallies.isNotEmpty()) shouldBe true
    }

    @Test
    fun the_engine_runs_once_per_analysis() = runTest {
        val engine = FakeEngine(twoExchanges())
        coordinator(engine).analyze("/tmp/m.mp4", keypoints)
        engine.ran shouldBe 1
    }

    @Test
    fun the_engine_follows_the_camera_from_the_time_the_marks_carry() = runTest {
        val engine = FakeEngine(twoExchanges())
        val asked = mutableListOf<String>()

        LocalAnalysisCoordinator(engine, legacyMarkingTime = { asked += it; 0.7 })
            .analyze("/tmp/m.mp4", keypoints.copy(markedAtSeconds = 1.0))
            .getOrThrow()

        engine.markingTimeS shouldBe 1.0
        // Only marks without a time need the platform's answer, which on iOS
        // costs a frame decode.
        asked shouldBe emptyList()
    }

    @Test
    fun marks_without_a_time_ask_the_platform_when_they_were_drawn() = runTest {
        val engine = FakeEngine(twoExchanges())
        val asked = mutableListOf<String>()

        LocalAnalysisCoordinator(engine, legacyMarkingTime = { asked += it; 0.7 })
            .analyze("/tmp/m.mp4", keypoints)
            .getOrThrow()

        engine.markingTimeS shouldBe 0.7
        asked shouldBe listOf("/tmp/m.mp4")
    }

    @Test
    fun marks_without_a_time_default_to_the_frame_every_marking_screen_seeks_to() = runTest {
        val engine = FakeEngine(twoExchanges())

        coordinator(engine).analyze("/tmp/m.mp4", keypoints).getOrThrow()

        engine.markingTimeS shouldBe 0.1
    }
}
