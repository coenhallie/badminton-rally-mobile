package com.badmintontracker.shared.local

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import com.badmintontracker.analysis.raw.RawBox
import com.badmintontracker.analysis.raw.RawFrame
import com.badmintontracker.analysis.raw.RawHeader
import com.badmintontracker.analysis.raw.RawInference
import com.badmintontracker.analysis.raw.RawInferenceCodec
import com.badmintontracker.analysis.raw.RawKeypoint
import com.badmintontracker.analysis.raw.RawPerson
import com.badmintontracker.analysis.raw.RawShuttle
import com.badmintontracker.analysis.replay.CourtReplay
import com.badmintontracker.shared.invites.PlayerInviteCopy
import com.badmintontracker.shared.model.CourtKeypoints
import com.badmintontracker.shared.repo.CloudClipTiming
import com.badmintontracker.shared.repo.CloudPoseArtifact
import com.badmintontracker.shared.repo.CloudPoseRepository
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

/**
 * Fetching one video's cloud pose artifact and turning it into a stored
 * analysis.
 *
 * The whole path runs in CI against a fake with no phone and no Supabase,
 * which is the point of the repository being an interface: the sequencing is
 * what goes wrong here, not the HTTP.
 */
class CloudPoseCoordinatorTest {

    private class FakeRepository(
        private val artifact: CloudPoseArtifact? = null,
        private val bytes: ByteArray? = null,
        private val artifactError: Throwable? = null,
        private val downloadError: Throwable? = null,
        val timings: Result<List<CloudClipTiming>> = Result.success(emptyList()),
    ) : CloudPoseRepository {
        var downloads = 0
        override suspend fun clipTimings(videoId: String) = timings

        override suspend fun artifact(videoId: String): Result<CloudPoseArtifact?> =
            artifactError?.let { Result.failure(it) } ?: Result.success(artifact)

        override suspend fun download(
            artifact: CloudPoseArtifact,
            onProgress: (Float) -> Unit,
        ): Result<ByteArray> {
            downloads++
            onProgress(0.5f)
            return downloadError?.let { Result.failure(it) } ?: Result.success(bytes!!)
        }
    }

    // The same wire marks CloudPoseTest uses, so the two files cannot
    // disagree about what a usable court looks like.
    private val marks = CourtKeypoints(
        topLeft = listOf(200f, 200f), topRight = listOf(1700f, 200f),
        bottomRight = listOf(1700f, 900f), bottomLeft = listOf(200f, 900f),
        netLeft = listOf(200f, 550f), netRight = listOf(1700f, 550f),
        serviceLineNearLeft = listOf(200f, 430f), serviceLineNearRight = listOf(1700f, 430f),
        serviceLineFarLeft = listOf(200f, 670f), serviceLineFarRight = listOf(1700f, 670f),
        centerNear = listOf(950f, 430f), centerFar = listOf(950f, 670f),
    )

    private fun streamOf(frames: Int): ByteArray = RawInferenceCodec.encode(
        RawInference(
            header = RawHeader(1, 30.0, frames, 1920, 1080, "cloud:test"),
            frames = emptyList(),
        ),
    )

    @Test
    fun a_video_with_no_artifact_says_so_in_the_log() = runTest {
        // The silence that cost a logcat pull to diagnose. install() returning
        // false is an ORDINARY outcome, so nothing threw and nothing logged -
        // and a coach who waited through Phase 2 got clips, no heatmap, and no
        // line anywhere saying whether the fetch broke, the worker published
        // nothing, or the app never asked. A run that produces nothing has to
        // say which nothing it produced.
        val lines = mutableListOf<String>()

        val result = CloudPoseCoordinator(FakeRepository(artifact = null), log = { lines += it })
            .install("v1") {}

        result.getOrNull() shouldBe false
        lines.any { it.contains("no pose artifact") } shouldBe true
    }

    @Test
    fun a_video_the_cloud_has_no_artifact_for_installs_nothing() = runTest {
        // The ordinary case for every video analysed before this shipped, and
        // for every video whose Phase 2 artifact upload failed - which is
        // non-fatal on the worker, so results_meta carries a null path.
        val repository = FakeRepository(artifact = null)
        var saved = 0

        val result = CloudPoseCoordinator(repository).install("v1") { saved++ }

        result.getOrNull() shouldBe false
        saved shouldBe 0
        repository.downloads shouldBe 0
    }

    @Test
    fun storage_failure_does_not_signal_completion() = runTest {
        val repository = FakeRepository(
            artifact = CloudPoseArtifact("v1", "uid/v1/poses.raw", frameCount = 0, keypoints = marks),
            bytes = streamOf(frames = 0),
        )
        val progress = mutableListOf<Float>()
        val result = CloudPoseCoordinator(repository).installChecked("v1", { progress.add(it) }) { false }
        result.isFailure shouldBe true
        progress.contains(1f) shouldBe false
        (result.exceptionOrNull() is CloudPoseStorageFailure) shouldBe true
        val retry = CloudPoseCoordinator(repository).installChecked("v1", { progress.add(it) }) { true }
        retry.getOrThrow() shouldBe true
        progress.last() shouldBe 1f
    }

    @Test
    fun an_artifact_is_downloaded_decoded_and_handed_to_the_sink_once() = runTest {
        val repository = FakeRepository(
            artifact = CloudPoseArtifact("v1", "uid/v1/poses.raw", frameCount = 0, keypoints = marks),
            bytes = streamOf(frames = 0),
        )
        var saved: CloudPoseOutcome? = null

        val result = CloudPoseCoordinator(repository).install("v1") { saved = it }

        result.getOrNull() shouldBe true
        repository.downloads shouldBe 1
        saved!!.videoWidth shouldBe 1920
        saved!!.fps shouldBe 30.0
        // Both sides always, even from an empty stream: a panel needs to tell
        // "nobody was found" from "this build predates the far player".
        saved!!.selections.size shouldBe 2
    }

    @Test
    fun cloudReplayUsesOnlyTheSavedClipTimesAndCanStillInstallWithoutThem() = runTest {
        val person = RawPerson(RawBox(0, .9f, 850f, 500f, 1050f, 800f), List(17) { RawKeypoint(950f, 800f, .9f) })
        val raw = RawInference(
            RawHeader(2, 30.0, 90, 1920, 1080, "cloud:test"),
            List(90) { i ->
                val shuttle = if (i in 5..29 || i in 59..83)
                    RawShuttle(500f + 8*i, 300f + 4*i, 1f, true) else null
                RawFrame(i + 1, i / 30.0, shuttle, emptyList(), listOf(person))
            },
        )
        suspend fun replay(timings: Result<List<CloudClipTiming>>, source: RawInference = raw): CourtReplay {
            val repository = FakeRepository(
                CloudPoseArtifact("v1", "uid/v1/poses.raw", 90, marks), RawInferenceCodec.encode(source),
                timings = timings,
            )
            var result: CloudPoseOutcome? = null
            CloudPoseCoordinator(repository).install("v1") { result = it }.getOrThrow() shouldBe true
            val installed = checkNotNull(result)
            return checkNotNull(CourtReplay.fromTracks(
                installed.selections.first().track, installed.selections.last().track,
                installed.fps, installed.replayData,
            ))
        }
        val timings = Result.success(listOf(CloudClipTiming(1.8, 3.0)))
        val replay = replay(timings)
        replay.hasClipTiming shouldBe true
        replay.videoShuttle(70 / 30.0)?.index shouldBe 70
        replay.videoShuttle(15 / 30.0) shouldBe null
        val partial = replay(Result.failure(IllegalStateException("offline")))
        partial.hasSourceTimes shouldBe true
        partial.hasClipTiming shouldBe false

        val boxOnly = raw.copy(
            header = raw.header.copy(modelVersion = "cloud:test:shuttle-v1"),
            frames = raw.frames.map { frame ->
                val s = frame.shuttle ?: return@map frame
                frame.copy(shuttle = null, boxes = listOf(RawBox(2, .4f, s.x, s.y, s.x, s.y)))
            },
        )
        val selected = replay(timings, boxOnly)
        selected.hasClipTiming shouldBe true
        selected.videoShuttle(70 / 30.0)?.index shouldBe 70
        selected.videoShuttle(15 / 30.0) shouldBe null
        replay(timings, boxOnly.copy(header = raw.header)).hasClipTiming shouldBe false
    }

    @Test
    fun clipOffsetsUseTheSourceClockAndIgnoreUnusableOrDuplicateBounds() {
        val raw = RawInference(
            RawHeader(2, 30.0, 6, 1920, 1080, "cloud:test"),
            listOf(.0, .021, .053, .131, .170, .240).mapIndexed { i, seconds ->
                RawFrame(1+i, seconds, null, emptyList(), emptyList())
            },
        )
        val windows = raw.cloudWindows(listOf(
            CloudClipTiming(.15, .26), CloudClipTiming(.09, .08), CloudClipTiming(.018, .07),
            CloudClipTiming(.15, .26), CloudClipTiming(Double.NaN, .12), CloudClipTiming(.30, .40),
        ))
        windows.map { it.rally.startFrame to it.rally.endFrame } shouldBe listOf(1 to 2, 4 to 5)
        windows.map { it.clipStart to it.clipEnd } shouldBe listOf(.018 to .07, .15 to .26)
    }

    @Test
    fun a_followed_camera_and_the_frames_it_lost_are_said_in_the_log() = runTest {
        // The cloud's version 2 file carries the camera. Its one sample is
        // 5 s from the only pose frame, so that frame's camera is unknown and
        // neither side takes a position from it.
        val identity = listOf(listOf(1.0, 0.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0))
        val person = RawPerson(RawBox(0, 0.9f, 0f, 0f, 1f, 1f), List(17) { RawKeypoint(950f, 800f, 0.9f) })
        val bytes = RawInferenceCodec.encode(
            RawInference(
                header = RawHeader(2, 30.0, 1, 1920, 1080, "cloud:test"),
                frames = listOf(RawFrame(1, 5.0, null, emptyList(), listOf(person))),
                camera = CameraMotion.of(0.0, listOf(CameraSample(0.0, identity))),
            ),
        )
        val repository = FakeRepository(artifact = CloudPoseArtifact("v1", "uid/v1/poses.raw", 1, marks), bytes = bytes)
        val lines = mutableListOf<String>()

        CloudPoseCoordinator(repository, log = { lines += it }).install("v1") {}.getOrThrow()

        lines.contains("camera: followed with 1 samples") shouldBe true
        lines.contains("camera: 1 of 1 pose frames not followed; no positions taken for them") shouldBe true
    }

    @Test
    fun progress_from_the_download_reaches_the_caller() = runTest {
        val repository = FakeRepository(
            artifact = CloudPoseArtifact("v1", "uid/v1/poses.raw", 0, marks),
            bytes = streamOf(0),
        )
        val seen = mutableListOf<Float>()

        CloudPoseCoordinator(repository).install("v1", onProgress = { seen.add(it) }) {}

        seen.contains(0.5f) shouldBe true
        // Completion is the coordinator's to report, after the decode and the
        // selection rather than when the bytes land. Same rule
        // LocalAnalysisCoordinator applies to its engine.
        seen.last() shouldBe 1f
    }

    @Test
    fun an_artifact_the_row_has_no_marks_for_installs_nothing() = runTest {
        // The repository returns null in that case rather than an artifact
        // with no court, so this is the same path as "no artifact". Pinned
        // separately because the two have different causes and a future edit
        // might reasonably want to tell them apart.
        val repository = FakeRepository(artifact = null)

        CloudPoseCoordinator(repository).install("v1") {}.getOrNull() shouldBe false
    }

    @Test
    fun a_failed_lookup_is_a_failure_the_caller_can_render_not_a_crash() = runTest {
        val repository = FakeRepository(artifactError = IllegalStateException("HTTP 503"))
        var saved = 0

        val result = CloudPoseCoordinator(repository).install("v1") { saved++ }

        result.isFailure shouldBe true
        saved shouldBe 0
    }

    @Test
    fun a_failed_download_saves_nothing() = runTest {
        // Half a stream must never reach a store. The stores write
        // atomically, so a partial file cannot become visible, but a partial
        // DECODE would throw mid-selection and the sink must not have been
        // called with whatever had accumulated.
        val repository = FakeRepository(
            artifact = CloudPoseArtifact("v1", "uid/v1/poses.raw", 0, marks),
            downloadError = IllegalStateException("connection lost"),
        )
        var saved = 0

        val result = CloudPoseCoordinator(repository).install("v1") { saved++ }

        result.isFailure shouldBe true
        saved shouldBe 0
    }

    @Test
    fun a_corrupt_stream_is_a_failure_rather_than_an_empty_analysis() = runTest {
        // RawInferenceCodec throws on a bad magic or a truncated stream, on
        // purpose: "decoding a half-written file into a plausible shorter
        // video would move every rally boundary with nothing reporting why".
        // That exception must surface as a failed install, not as a video
        // that quietly has no heatmap.
        val repository = FakeRepository(
            artifact = CloudPoseArtifact("v1", "uid/v1/poses.raw", 0, marks),
            bytes = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8),
        )
        var saved = 0

        val result = CloudPoseCoordinator(repository).install("v1") { saved++ }

        result.isFailure shouldBe true
        saved shouldBe 0
    }

    private suspend fun messageFor(bytes: ByteArray? = null, downloadError: Throwable? = null): String {
        val repository = FakeRepository(
            artifact = CloudPoseArtifact("v1", "uid/v1/poses.raw", 0, marks),
            bytes = bytes,
            downloadError = downloadError,
        )
        return cloudPoseError(CloudPoseCoordinator(repository).install("v1") {}.exceptionOrNull()!!)
    }

    @Test
    fun a_file_from_a_newer_worker_asks_for_an_update_and_does_not_blame_the_connection() = runTest {
        // 2026-12-23: the worker wrote version 3, the build on the phone read
        // up to 2, and the coach was sent to check a connection that was fine.
        val newer = streamOf(0).also { it[RawInferenceCodec.VERSION_OFFSET] = (RawInferenceCodec.VERSION + 1).toByte() }

        messageFor(bytes = newer) shouldBe PlayerInviteCopy.ANALYSIS_NEEDS_UPDATE
    }

    @Test
    fun a_file_that_cannot_be_read_does_not_blame_the_connection() = runTest {
        messageFor(bytes = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)) shouldBe PlayerInviteCopy.ANALYSIS_UNREADABLE
        messageFor(bytes = streamOf(0).copyOf(12)) shouldBe PlayerInviteCopy.ANALYSIS_UNREADABLE
    }

    @Test
    fun a_transfer_that_breaks_off_still_points_at_the_connection() = runTest {
        messageFor(downloadError = IllegalStateException("connection lost")) shouldBe
            PlayerInviteCopy.ANALYSIS_DOWNLOAD_FAILED
    }
}
