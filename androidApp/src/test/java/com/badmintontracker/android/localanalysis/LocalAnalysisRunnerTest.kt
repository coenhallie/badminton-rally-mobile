package com.badmintontracker.android.localanalysis

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.player.PlayerSample
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.player.PlayerTrack
import com.badmintontracker.analysis.raw.RawFrame
import com.badmintontracker.analysis.raw.RawHeader
import com.badmintontracker.analysis.raw.RawInference
import com.badmintontracker.analysis.raw.RawInferenceCodec
import com.badmintontracker.analysis.raw.RawShuttle
import com.badmintontracker.shared.local.AnalysisMetric
import com.badmintontracker.shared.local.CloudPoseOutcome
import com.badmintontracker.shared.local.DeviceThroughputRepository
import com.badmintontracker.shared.local.LocalInferenceEngine
import com.badmintontracker.shared.model.CourtKeypoints
import com.badmintontracker.shared.model.toAnalysis
import com.russhwolf.settings.MapSettings
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class LocalAnalysisRunnerTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val keypoints = CourtKeypoints(
        topLeft = listOf(100f, 100f),
        topRight = listOf(500f, 100f),
        bottomRight = listOf(550f, 400f),
        bottomLeft = listOf(50f, 400f),
        netLeft = listOf(75f, 250f),
        netRight = listOf(525f, 250f),
        serviceLineNearLeft = listOf(65f, 300f),
        serviceLineNearRight = listOf(535f, 300f),
        serviceLineFarLeft = listOf(85f, 200f),
        serviceLineFarRight = listOf(515f, 200f),
        centerNear = listOf(300f, 400f),
        centerFar = listOf(300f, 100f),
        markedAtSeconds = 0.1,
    )

    private fun fakeInference(): RawInference = RawInference(
        header = RawHeader(
            version = RawInferenceCodec.VERSION,
            fps = 30.0,
            totalFrames = 2,
            videoWidth = 640,
            videoHeight = 480,
            modelVersion = "test",
        ),
        frames = listOf(
            RawFrame(0, 0.0, RawShuttle(300f, 200f, 1f, true), emptyList(), emptyList()),
            RawFrame(1, 1.0 / 30.0, RawShuttle(305f, 205f, 1f, true), emptyList(), emptyList()),
        ),
        camera = null,
    )

    @Test
    fun signed_out_owner_fails_cleanly_without_falling_back_to_filesDir() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val filesDir = temp.newFolder("files")
        val cacheDir = temp.newFolder("cache")
        var serviceStarted = 0

        val runner = LocalAnalysisRunner(
            context = null,
            scope = this,
            throughput = DeviceThroughputRepository(MapSettings()),
            ownerId = { null },
            filesDirProvider = { filesDir },
            cacheDirProvider = { cacheDir },
            startService = { serviceStarted++ },
            updateServiceText = {},
            stopService = {},
            workDispatcher = dispatcher,
        )

        runner.start("entry-1", "content://media/video/1", keypoints)
        advanceUntilIdle()

        serviceStarted shouldBe 0
        runner.stateFor("entry-1").shouldBeInstanceOf<LocalAnalysisState.Failed>()
        File(filesDir, "local-sources").exists() shouldBe false
        File(filesDir, ".analysis-legacy-owner").exists() shouldBe false
    }

    @Test
    fun fgs_start_failure_transitions_to_failed_and_does_not_wedge_entry() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val filesDir = temp.newFolder("files")
        val cacheDir = temp.newFolder("cache")
        val staged = File(cacheDir, "match.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        var attempts = 0

        val runner = LocalAnalysisRunner(
            context = null,
            scope = this,
            throughput = DeviceThroughputRepository(MapSettings()),
            ownerId = { "coach-1" },
            filesDirProvider = { filesDir },
            cacheDirProvider = { cacheDir },
            startService = {
                attempts++
                if (attempts == 1) throw IllegalStateException("ForegroundServiceStartNotAllowedException")
            },
            updateServiceText = {},
            stopService = {},
            engineFactory = { _, _ ->
                object : LocalInferenceEngine {
                    override suspend fun run(
                        videoPath: String,
                        markingTimeS: Double?,
                        onProgress: (Float) -> Unit,
                    ): RawInference = fakeInference()
                }
            },
            clipCutter = { _, _, _, _ -> emptyList() },
            workDispatcher = dispatcher,
        )

        // First attempt throws during startForegroundService: must fail and release running lock.
        runner.start("entry-1", staged.toURI().toString(), keypoints, setOf(AnalysisMetric.RALLY_CLIPS))
        runner.stateFor("entry-1").shouldBeInstanceOf<LocalAnalysisState.Failed>()

        // Second attempt for the same entryId must proceed and finish cleanly.
        runner.start("entry-1", staged.toURI().toString(), keypoints, setOf(AnalysisMetric.RALLY_CLIPS))
        advanceUntilIdle()

        attempts shouldBe 2
        runner.stateFor("entry-1").shouldBeInstanceOf<LocalAnalysisState.Done>()
    }

    @Test
    fun cancelAll_cancels_active_job_clears_states_and_stops_service() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val filesDir = temp.newFolder("files")
        val cacheDir = temp.newFolder("cache")
        val staged = File(cacheDir, "match.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        var stopCount = 0

        val runner = LocalAnalysisRunner(
            context = null,
            scope = this,
            throughput = DeviceThroughputRepository(MapSettings()),
            ownerId = { "coach-1" },
            filesDirProvider = { filesDir },
            cacheDirProvider = { cacheDir },
            startService = {},
            updateServiceText = {},
            stopService = { stopCount++ },
            engineFactory = { _, _ ->
                object : LocalInferenceEngine {
                    override suspend fun run(
                        videoPath: String,
                        markingTimeS: Double?,
                        onProgress: (Float) -> Unit,
                    ): RawInference {
                        entered.complete(Unit)
                        gate.await()
                        return fakeInference()
                    }
                }
            },
            clipCutter = { _, _, _, _ -> emptyList() },
            workDispatcher = dispatcher,
        )

        runner.start("entry-1", staged.toURI().toString(), keypoints)
        runCurrent()
        entered.isCompleted shouldBe true

        runner.cancelAll()
        advanceUntilIdle()

        runner.state.value shouldBe emptyMap()
        (stopCount >= 1) shouldBe true
    }

    @Test
    fun owner_switch_mid_run_prevents_persisting_results_or_setting_done() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val filesDir = temp.newFolder("files")
        val cacheDir = temp.newFolder("cache")
        val staged = File(cacheDir, "match.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        var currentOwner: String? = "coach-1"
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        var clipCutterCalled = false

        val runner = LocalAnalysisRunner(
            context = null,
            scope = this,
            throughput = DeviceThroughputRepository(MapSettings()),
            ownerId = { currentOwner },
            filesDirProvider = { filesDir },
            cacheDirProvider = { cacheDir },
            startService = {},
            updateServiceText = {},
            stopService = {},
            engineFactory = { _, _ ->
                object : LocalInferenceEngine {
                    override suspend fun run(
                        videoPath: String,
                        markingTimeS: Double?,
                        onProgress: (Float) -> Unit,
                    ): RawInference {
                        entered.complete(Unit)
                        resume.await()
                        return fakeInference()
                    }
                }
            },
            clipCutter = { _, _, _, _ ->
                clipCutterCalled = true
                emptyList()
            },
            workDispatcher = dispatcher,
        )

        runner.start("entry-1", staged.toURI().toString(), keypoints)
        runCurrent()
        entered.isCompleted shouldBe true

        // Account switches while inference is running.
        currentOwner = "coach-2"
        resume.complete(Unit)
        advanceUntilIdle()

        clipCutterCalled shouldBe false
        (runner.stateFor("entry-1") is LocalAnalysisState.Done) shouldBe false
        PlayerTrackStore(filesDir).has("entry-1") shouldBe false
    }

    @Test
    fun materialise_rejects_file_paths_outside_root_and_cache_unless_test_seam_enabled() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val filesDir = temp.newFolder("files")
        val cacheDir = temp.newFolder("cache")
        val outside = temp.newFile("outside.mp4").apply { writeBytes(byteArrayOf(9, 8, 7)) }
        val inCache = File(cacheDir, "inside-cache.mp4").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val inRoot = File(filesDir, "inside-root.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        val prodRunner = LocalAnalysisRunner(
            context = null,
            scope = this,
            throughput = DeviceThroughputRepository(MapSettings()),
            ownerId = null,
            allowDirectFilePaths = false,
            filesDirProvider = { filesDir },
            cacheDirProvider = { cacheDir },
            startService = {},
            updateServiceText = {},
            stopService = {},
            openContentStream = { ByteArrayInputStream(byteArrayOf(7, 7, 7)) },
            workDispatcher = dispatcher,
        )

        shouldThrow<SecurityException> {
            prodRunner.materialise(outside.toURI().toString(), "e1", filesDir)
        }
        shouldThrow<SecurityException> {
            prodRunner.materialise("file://${outside.absolutePath}", "e1", filesDir)
        }
        shouldThrow<SecurityException> {
            prodRunner.materialise("http://example.com/video.mp4", "e1", filesDir)
        }
        prodRunner.materialise(inCache.toURI().toString(), "e1", filesDir) shouldBe inCache.canonicalFile
        prodRunner.materialise("file://${inCache.absolutePath}", "e1", filesDir) shouldBe inCache.canonicalFile
        prodRunner.materialise(inRoot.toURI().toString(), "e1", filesDir) shouldBe inRoot.canonicalFile

        val copied = prodRunner.materialise("content://media/external/video/42", "e2", filesDir)
        copied.canonicalFile shouldBe File(filesDir, "local-sources/e2.mp4").canonicalFile
        copied.readBytes().toList() shouldBe listOf<Byte>(7, 7, 7)

        val testSeamRunner = LocalAnalysisRunner(
            context = null,
            scope = this,
            throughput = DeviceThroughputRepository(MapSettings()),
            ownerId = null,
            allowDirectFilePaths = true,
            filesDirProvider = { filesDir },
            cacheDirProvider = { cacheDir },
            startService = {},
            updateServiceText = {},
            stopService = {},
            workDispatcher = dispatcher,
        )
        testSeamRunner.materialise(outside.toURI().toString(), "e1", filesDir) shouldBe outside.canonicalFile
    }

    @Test
    fun cancelAll_during_startService_stops_service_and_clears_queued_state() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val filesDir = temp.newFolder("files")
        val cacheDir = temp.newFolder("cache")
        val staged = File(cacheDir, "match.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        var serviceRunning = false
        var engineCalled = false
        val events = mutableListOf<String>()
        lateinit var runner: LocalAnalysisRunner

        runner = LocalAnalysisRunner(
            context = null,
            scope = this,
            throughput = DeviceThroughputRepository(MapSettings()),
            ownerId = { "coach-1" },
            filesDirProvider = { filesDir },
            cacheDirProvider = { cacheDir },
            startService = { text ->
                events += "start-enter:$text"
                // Simulate cancelAll() firing concurrently while startService is in flight,
                // then startService finishes after cancelAll's stopService().
                runner.cancelAll()
                serviceRunning = true
                events += "start-exit:$text"
            },
            updateServiceText = { events += "update:$it" },
            stopService = {
                serviceRunning = false
                events += "stop"
            },
            engineFactory = { _, _ ->
                object : LocalInferenceEngine {
                    override suspend fun run(
                        videoPath: String,
                        markingTimeS: Double?,
                        onProgress: (Float) -> Unit,
                    ): RawInference {
                        engineCalled = true
                        return fakeInference()
                    }
                }
            },
            clipCutter = { _, _, _, _ -> emptyList() },
            workDispatcher = dispatcher,
        )

        runner.start("entry-1", staged.toURI().toString(), keypoints)
        advanceUntilIdle()

        serviceRunning shouldBe false
        events.last() shouldBe "stop"
        runner.state.value shouldBe emptyMap()
        engineCalled shouldBe false
    }

    @Test
    fun cancelAll_during_throwing_startService_does_not_overwrite_state_with_failed() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val filesDir = temp.newFolder("files")
        val cacheDir = temp.newFolder("cache")
        val staged = File(cacheDir, "match.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        var stopCount = 0
        lateinit var runner: LocalAnalysisRunner

        runner = LocalAnalysisRunner(
            context = null,
            scope = this,
            throughput = DeviceThroughputRepository(MapSettings()),
            ownerId = { "coach-1" },
            filesDirProvider = { filesDir },
            cacheDirProvider = { cacheDir },
            startService = {
                runner.cancelAll()
                throw IllegalStateException("ForegroundServiceStartNotAllowedException")
            },
            updateServiceText = {},
            stopService = { stopCount++ },
            workDispatcher = dispatcher,
        )

        runner.start("entry-1", staged.toURI().toString(), keypoints)
        advanceUntilIdle()

        runner.state.value shouldBe emptyMap()
        (stopCount >= 1) shouldBe true
    }

    @Test
    fun queuing_second_video_while_first_is_running_does_not_reset_service_text_to_preparing() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val filesDir = temp.newFolder("files")
        val cacheDir = temp.newFolder("cache")
        val staged1 = File(cacheDir, "match1.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val staged2 = File(cacheDir, "match2.mp4").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        var startCount = 0
        var stopCount = 0
        val serviceEvents = mutableListOf<String>()

        val runner = LocalAnalysisRunner(
            context = null,
            scope = this,
            throughput = DeviceThroughputRepository(MapSettings()),
            ownerId = { "coach-1" },
            filesDirProvider = { filesDir },
            cacheDirProvider = { cacheDir },
            startService = { text ->
                startCount++
                serviceEvents += "start:$text"
            },
            updateServiceText = { text ->
                serviceEvents += "update:$text"
            },
            stopService = {
                stopCount++
                serviceEvents += "stop"
            },
            engineFactory = { _, _ ->
                object : LocalInferenceEngine {
                    override suspend fun run(
                        videoPath: String,
                        markingTimeS: Double?,
                        onProgress: (Float) -> Unit,
                    ): RawInference {
                        if (videoPath.endsWith("match1.mp4")) {
                            firstEntered.complete(Unit)
                            releaseFirst.await()
                        }
                        return fakeInference()
                    }
                }
            },
            clipCutter = { _, _, _, _ -> emptyList() },
            workDispatcher = dispatcher,
        )

        runner.start("entry-1", staged1.toURI().toString(), keypoints)
        runCurrent()
        firstEntered.isCompleted shouldBe true
        startCount shouldBe 1
        val eventsBeforeSecondStart = serviceEvents.toList()
        eventsBeforeSecondStart.last() shouldBe "update:Analyzing"

        // Queuing a second video while entry-1 is analyzing must NOT call startService("Preparing")
        // or reset the notification text back to "Preparing".
        runner.start("entry-2", staged2.toURI().toString(), keypoints)
        runCurrent()

        startCount shouldBe 1
        serviceEvents shouldBe eventsBeforeSecondStart
        runner.stateFor("entry-2") shouldBe LocalAnalysisState.Preparing("Queued")

        releaseFirst.complete(Unit)
        advanceUntilIdle()

        runner.stateFor("entry-1").shouldBeInstanceOf<LocalAnalysisState.Done>()
        runner.stateFor("entry-2").shouldBeInstanceOf<LocalAnalysisState.Done>()
        startCount shouldBe 1
        stopCount shouldBe 1
    }

    @Test
    fun analysedSource_rejects_file_paths_outside_root_and_cache() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val filesDir = temp.newFolder("files")
        val cacheDir = temp.newFolder("cache")
        val outside = temp.newFile("outside.mp4").apply { writeBytes(byteArrayOf(9, 8, 7)) }
        val inCache = File(cacheDir, "inside-cache.mp4").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val ownerRoot = AnalysisFiles.accountRoot(filesDir, "coach-1")!!.apply { mkdirs() }
        val inOwnerRoot = File(ownerRoot, "inside-owner.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val inOtherRoot = AnalysisFiles.accountRoot(filesDir, "coach-2")!!.apply { mkdirs() }
        val otherAccountFile = File(inOtherRoot, "other.mp4").apply { writeBytes(byteArrayOf(2, 2, 2)) }

        val prodRunner = LocalAnalysisRunner(
            context = null,
            scope = this,
            throughput = DeviceThroughputRepository(MapSettings()),
            ownerId = { "coach-1" },
            allowDirectFilePaths = false,
            filesDirProvider = { filesDir },
            cacheDirProvider = { cacheDir },
            startService = {},
            updateServiceText = {},
            stopService = {},
            workDispatcher = dispatcher,
        )

        prodRunner.analysedSource("e1", outside.toURI().toString()) shouldBe null
        prodRunner.analysedSource("e1", "file://${outside.absolutePath}") shouldBe null
        prodRunner.analysedSource("e1", outside.absolutePath) shouldBe null
        prodRunner.analysedSource("e1", "file://${ownerRoot.absolutePath}/../outside.mp4") shouldBe null
        prodRunner.analysedSource("e1", otherAccountFile.toURI().toString()) shouldBe null
        prodRunner.analysedSource("e1", "http://example.com/video.mp4") shouldBe null

        prodRunner.analysedSource("e1", inCache.toURI().toString()) shouldBe inCache.canonicalFile.toURI().toString()
        prodRunner.analysedSource("e1", "file://${inCache.absolutePath}") shouldBe inCache.canonicalFile.toURI().toString()
        prodRunner.analysedSource("e1", inOwnerRoot.toURI().toString()) shouldBe inOwnerRoot.canonicalFile.toURI().toString()
    }

    @Test
    fun service_notification_state_preserves_early_updateText_and_drops_after_stop() {
        val state = ServiceNotificationState()

        // Before start(), updateText() is ignored.
        state.onUpdateText("Stale") shouldBe false

        // Early updateText("Analyzing") before onStartCommand() is cached and surfaced on start.
        state.onStartRequested("Preparing")
        state.onUpdateText("Analyzing") shouldBe false
        val shown = state.onStartCommandBegin("Preparing")
        shown shouldBe "Analyzing"

        // An update arriving mid-startForeground() is returned once active.
        state.onUpdateText("Cutting 2 clips") shouldBe false
        state.onStartCommandActive(shown) shouldBe "Cutting 2 clips"

        // Subsequent updates while active notify immediately.
        state.onUpdateText("Cutting 3 clips") shouldBe true

        // After stop/timeout/destroy, updates are dropped and do not resurrect pending text.
        state.onStopped()
        state.onUpdateText("Orphan") shouldBe false
        state.onStartCommandBegin("Fresh") shouldBe "Fresh"
    }

    @Test
    fun saveCloudAnalysis_with_ownerId_refuses_stale_owner_and_writes_current_owner() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val filesDir = temp.newFolder("files")
        val cacheDir = temp.newFolder("cache")
        var currentOwner: String? = "coach-1"

        val runner = LocalAnalysisRunner(
            context = null,
            scope = this,
            throughput = DeviceThroughputRepository(MapSettings()),
            ownerId = { currentOwner },
            filesDirProvider = { filesDir },
            cacheDirProvider = { cacheDir },
            startService = {},
            updateServiceText = {},
            stopService = {},
            workDispatcher = dispatcher,
        )

        val outcome = CloudPoseOutcome(
            replayData = null,
            selections = listOf(
                PlayerSelection(
                    side = CourtSide.NEAR,
                    track = PlayerTrack(
                        samples = listOf(PlayerSample(0, Point(1.0, 2.0))),
                        framesWithPose = 1,
                        rejections = emptyMap(),
                    ),
                    poses = emptyList(),
                ),
            ),
            fps = 30.0,
            videoWidth = 640,
            videoHeight = 480,
            marks = keypoints.toAnalysis(),
        )

        // Account switches before callback executes: coach-1's save must be refused
        // and neither coach-1 nor coach-2 gets written.
        currentOwner = "coach-2"
        runner.saveCloudAnalysis("coach-1", "entry-1", outcome) shouldBe false
        val root1 = AnalysisFiles.accountRoot(filesDir, "coach-1")!!
        val root2 = AnalysisFiles.accountRoot(filesDir, "coach-2")!!
        PlayerTrackStore(root1).has("entry-1") shouldBe false
        PlayerTrackStore(root2).has("entry-1") shouldBe false

        // When coach-2 is current, saving under coach-2 succeeds in coach-2's root only.
        runner.saveCloudAnalysis("coach-2", "entry-1", outcome) shouldBe true
        PlayerTrackStore(root1).has("entry-1") shouldBe false
        PlayerTrackStore(root2).has("entry-1", TrackSource.CLOUD) shouldBe true
    }
}
