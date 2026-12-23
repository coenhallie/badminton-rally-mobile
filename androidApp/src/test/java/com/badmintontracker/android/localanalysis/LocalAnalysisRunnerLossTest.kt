package com.badmintontracker.android.localanalysis

import com.badmintontracker.analysis.raw.RawFrame
import com.badmintontracker.analysis.raw.RawHeader
import com.badmintontracker.analysis.raw.RawInference
import com.badmintontracker.analysis.raw.RawInferenceCodec
import com.badmintontracker.analysis.raw.RawShuttle
import com.badmintontracker.analysis.rally.ClipWindow
import com.badmintontracker.shared.local.AnalysisMetric
import com.badmintontracker.shared.local.DeviceRunCopy
import com.badmintontracker.shared.local.DeviceRunLedger
import com.badmintontracker.shared.local.DeviceThroughputRepository
import com.badmintontracker.shared.local.LocalInferenceEngine
import com.badmintontracker.shared.model.CourtKeypoints
import com.russhwolf.settings.MapSettings
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The ways an on-device run used to be lost: to a later step, to Android's limits, to a closed app. */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalAnalysisRunnerLossTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val keypoints = CourtKeypoints(
        topLeft = listOf(100f, 100f), topRight = listOf(500f, 100f),
        bottomRight = listOf(550f, 400f), bottomLeft = listOf(50f, 400f),
        netLeft = listOf(75f, 250f), netRight = listOf(525f, 250f),
        serviceLineNearLeft = listOf(65f, 300f), serviceLineNearRight = listOf(535f, 300f),
        serviceLineFarLeft = listOf(85f, 200f), serviceLineFarRight = listOf(515f, 200f),
        centerNear = listOf(300f, 400f), centerFar = listOf(300f, 100f),
        markedAtSeconds = 0.1,
    )

    /** One rally of 4 s in a video of 8 s, so there is a clip to cut. */
    private val inference = RawInference(
        RawHeader(RawInferenceCodec.VERSION, 30.0, 240, 640, 480, "test"),
        List(240) { i ->
            val shuttle = RawShuttle(200f + (i % 60) * 3f, 150f + (i % 30) * 4f, 1f, true).takeIf { i in 60..180 }
            RawFrame(i, i / 30.0, shuttle, emptyList(), emptyList())
        },
    )

    /** One phone: its storage, its service, and as many starts of the app as a test needs. */
    private inner class Phone(private val test: TestScope) {
        val files: File = temp.newFolder()
        private val cache: File = temp.newFolder()
        private val disk = MapSettings()
        val speed = DeviceThroughputRepository(MapSettings())
        val video = File(cache, "match.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        var inferences = 0
        var serviceOn = false
        var pausedShown = false

        /** What the models do. Waits for [gate] when there is one. */
        var gate: CompletableDeferred<Unit>? = null
        var cut: (List<ClipWindow>) -> List<ClipCutter.Clip> = { emptyList() }

        fun app(scope: CoroutineScope = test) = LocalAnalysisRunner(
            context = null,
            scope = scope,
            throughput = speed,
            ownerId = { "coach" },
            filesDirProvider = { files },
            cacheDirProvider = { cache },
            startService = { serviceOn = true },
            updateServiceText = {},
            stopService = { serviceOn = false },
            engineFactory = { _, _ ->
                object : LocalInferenceEngine {
                    override suspend fun run(
                        videoPath: String,
                        markingTimeS: Double?,
                        onProgress: (Float) -> Unit,
                    ): RawInference {
                        inferences++
                        gate?.await()
                        return inference
                    }
                }
            },
            clipCutter = { _, windows, _, _ -> cut(windows) },
            workDispatcher = StandardTestDispatcher(test.testScheduler),
            ledger = DeviceRunLedger(disk),
            showPaused = { pausedShown = true },
            hidePaused = { pausedShown = false },
        )

        fun LocalAnalysisRunner.analyze(entryId: String = "m") = start(entryId, video.toURI().toString(), keypoints)

        fun kept() = File(files, "checkpoints").listFiles().orEmpty().map { it.name }
    }

    @Test
    fun a_failed_clip_does_not_cost_the_inference() = runTest {
        with(Phone(this)) {
            val app = app()
            cut = { error("No space left on device") }
            app.analyze()
            advanceUntilIdle()
            app.stateFor("m") shouldBe LocalAnalysisState.Failed("No space left on device")
            kept() shouldBe listOf("m.raw")
            val measured = speed.throughput.value

            cut = { emptyList() }
            app.analyze()
            advanceUntilIdle()

            app.stateFor("m").shouldBeInstanceOf<LocalAnalysisState.Done>()
            inferences shouldBe 1
            // Reading a file says nothing about how fast the phone analyses.
            speed.throughput.value shouldBe measured
            // 40 MB and more, and nothing left to pick up.
            kept() shouldBe emptyList()
        }
    }

    @Test
    fun marks_that_were_moved_are_analyzed_again() = runTest {
        with(Phone(this)) {
            val app = app()
            cut = { error("No space left on device") }
            val withPlayers = setOf(AnalysisMetric.RALLY_CLIPS, AnalysisMetric.PLAYER_MOVEMENT)
            app.start("m", video.toURI().toString(), keypoints, withPlayers)
            advanceUntilIdle()
            app.start("m", video.toURI().toString(), keypoints.copy(topLeft = listOf(90f, 100f)), withPlayers)
            advanceUntilIdle()
            inferences shouldBe 2
        }
    }

    @Test
    fun running_out_of_memory_fails_the_run_and_not_the_app() = runTest {
        with(Phone(this)) {
            val app = app()
            cut = { throw OutOfMemoryError("Failed to allocate a 4194320 byte allocation") }
            app.analyze()
            advanceUntilIdle()
            app.stateFor("m") shouldBe LocalAnalysisState.Failed(DeviceRunCopy.OUT_OF_MEMORY)
            serviceOn shouldBe false
        }
    }

    @Test
    fun androids_time_limit_pauses_the_run_until_the_app_is_opened() = runTest {
        with(Phone(this)) {
            val app = app()
            val models = CompletableDeferred<Unit>()
            gate = models
            app.analyze()
            runCurrent()

            app.onServiceTimeout()
            runCurrent()
            serviceOn shouldBe false
            pausedShown shouldBe true
            app.stateFor("m").shouldBeInstanceOf<LocalAnalysisState.Analysing>()

            app.onAppForegrounded()
            serviceOn shouldBe true
            pausedShown shouldBe false

            models.complete(Unit)
            advanceUntilIdle()
            app.stateFor("m").shouldBeInstanceOf<LocalAnalysisState.Done>()
            inferences shouldBe 1
            serviceOn shouldBe false
        }
    }

    @Test
    fun a_run_that_ends_while_paused_leaves_no_notice_and_starts_no_service() = runTest {
        with(Phone(this)) {
            val app = app()
            val models = CompletableDeferred<Unit>()
            gate = models
            app.analyze()
            runCurrent()
            app.onServiceTimeout()
            models.complete(Unit)
            advanceUntilIdle()
            app.stateFor("m").shouldBeInstanceOf<LocalAnalysisState.Done>()
            pausedShown shouldBe false
            app.onAppForegrounded()
            serviceOn shouldBe false
        }
    }

    @Test
    fun opening_the_app_during_an_ordinary_run_changes_nothing() = runTest {
        with(Phone(this)) {
            val app = app()
            val models = CompletableDeferred<Unit>()
            gate = models
            app.analyze()
            runCurrent()
            serviceOn = false
            app.onAppForegrounded()
            serviceOn shouldBe false
            models.complete(Unit)
            advanceUntilIdle()
        }
    }

    @Test
    fun stopping_one_run_leaves_the_other_going() = runTest {
        with(Phone(this)) {
            val app = app()
            val models = CompletableDeferred<Unit>()
            gate = models
            app.analyze("first")
            app.analyze("second")
            runCurrent()

            app.cancel("first")
            runCurrent()
            app.stateFor("first") shouldBe LocalAnalysisState.Idle
            serviceOn shouldBe true

            models.complete(Unit)
            advanceUntilIdle()
            app.stateFor("first") shouldBe LocalAnalysisState.Idle
            app.stateFor("second").shouldBeInstanceOf<LocalAnalysisState.Done>()
            serviceOn shouldBe false
        }
    }

    @Test
    fun stopping_the_only_run_lets_the_phone_sleep() = runTest {
        with(Phone(this)) {
            val app = app()
            gate = CompletableDeferred()
            app.analyze()
            runCurrent()
            app.cancel("m")
            advanceUntilIdle()
            app.stateFor("m") shouldBe LocalAnalysisState.Idle
            serviceOn shouldBe false
        }
    }

    @Test
    fun a_stopped_video_can_be_started_again_at_once() = runTest {
        with(Phone(this)) {
            val app = app()
            gate = CompletableDeferred()
            app.analyze()
            runCurrent()
            app.cancel("m")
            gate = null
            app.analyze()
            serviceOn shouldBe true
            advanceUntilIdle()
            app.stateFor("m").shouldBeInstanceOf<LocalAnalysisState.Done>()
            serviceOn shouldBe false
        }
    }

    @Test
    fun a_run_the_app_was_closed_under_says_so_at_the_next_start() = runTest {
        with(Phone(this)) {
            gate = CompletableDeferred()
            app(backgroundScope).analyze()
            runCurrent()

            val reopened = app()
            reopened.reportInterrupted(setOf("m"))
            reopened.stateFor("m") shouldBe LocalAnalysisState.Failed(DeviceRunCopy.INTERRUPTED)
        }
    }

    @Test
    fun runs_that_ended_are_not_reported() = runTest {
        with(Phone(this)) {
            val app = app()
            app.analyze("done")
            advanceUntilIdle()
            cut = { error("disk") }
            app.analyze("failed")
            advanceUntilIdle()
            gate = CompletableDeferred()
            app.analyze("stopped")
            runCurrent()
            app.cancel("stopped")
            app.analyze("signed-out")
            runCurrent()
            app.cancelAll()
            advanceUntilIdle()

            val reopened = app()
            reopened.reportInterrupted(setOf("done", "failed", "stopped", "signed-out"))
            reopened.state.value shouldBe emptyMap()
        }
    }
}
