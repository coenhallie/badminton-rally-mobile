package com.badmintontracker.shared.local

import com.badmintontracker.analysis.player.PlayerPose
import com.badmintontracker.analysis.player.PlayerTrack
import com.badmintontracker.analysis.player.RejectionReason
import com.badmintontracker.analysis.player.selectPlayers
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.replay.includeFlatExchanges
import com.badmintontracker.analysis.replay.includeFlightRallies
import com.badmintontracker.analysis.replay.includeObservedExchanges
import com.badmintontracker.analysis.replay.solveFlights
import com.badmintontracker.analysis.raw.RawInference
import com.badmintontracker.analysis.rally.ClipWindow
import com.badmintontracker.analysis.rally.DetectorClock
import com.badmintontracker.analysis.result.AnalysisResult
import com.badmintontracker.analysis.result.fromPhase1
import com.badmintontracker.analysis.runPhase1FromTracks
import com.badmintontracker.analysis.shuttle.ShuttleDetection
import com.badmintontracker.analysis.shuttle.ShuttleSample
import com.badmintontracker.analysis.shuttle.buildFilteredTrack
import com.badmintontracker.analysis.shuttle.buildFusionTrack
import com.badmintontracker.analysis.normalizeFps
import com.badmintontracker.shared.model.CourtKeypoints
import com.badmintontracker.shared.model.toAnalysis
import com.badmintontracker.shared.util.runSuspendCatching

data class LocalAnalysisOutcome(
    val selections: List<PlayerSelection>,
    val replayData: String?,
    val result: AnalysisResult,
    val clipWindows: List<ClipWindow>,
    /**
     * The near player's path, or an empty track when pose did not run.
     *
     * Empty rather than null: a Phase 1 run and a Phase 2 run that found
     * nobody are different facts, and [PlayerTrack] already distinguishes them
     * through framesWithPose and its rejection counts. A null would collapse
     * the two into "no data" at exactly the point a coach asks why the heatmap
     * is blank.
     */
    val playerTrack: PlayerTrack,
    /**
     * The same player's joints, one per sample, in source pixels. Always
     * computed: the selection produces them for free. Whether they are KEPT
     * is the runner's decision, from the metrics the coach asked for.
     */
    val poses: List<PlayerPose>,
    /** What [poses] are measured in, so a renderer can fit them to a display box. */
    val videoWidth: Int,
    val videoHeight: Int,
    /**
     * Whether the models ran at all this time, or an earlier run's inference was
     * picked up. Such a run says nothing about how fast this phone is.
     */
    val inferenceReused: Boolean = false,
)

/**
 * Runs a local analysis: raw model output in, results and clip windows out.
 *
 * The local sibling of AnalyzeCoordinator, and deliberately narrower than it.
 * This does no networking and no I/O of its own - it takes a RawInference from
 * the injected engine or the injected checkpoint, calls runPhase1, and returns. Uploading is a separate
 * concern, which is what keeps the entire computation path testable in CI
 * against a fake engine, with no device and no Supabase.
 */
class LocalAnalysisCoordinator(
    private val engine: LocalInferenceEngine,
    private val log: (String) -> Unit = {},
    /**
     * When in the video at [analyze]'s path marks that carry no time were
     * drawn, asked only for such marks.
     *
     * 0.1 s by default: the frame Android's marking screen and the web app
     * both seek to. iOS answers otherwise, because its marking screen lets
     * AVFoundation hand back a later sync frame (1.0 s on a real recording,
     * camera-motion design §3); it asks the same generator the screen used,
     * with the same tolerances, which frame that was.
     */
    private val legacyMarkingTime: suspend (videoPath: String) -> Double = { DEFAULT_MARKING_TIME_S },
    /** Where the inference waits until the run's results are stored. Null: a failed run starts over. */
    private val checkpoint: RawCheckpoint? = null,
) {

    /**
     * @param keypoints the WIRE type, as the court-marking screen produces it
     *   and as videos.manual_court_keypoints stores it. Converted to the
     *   compute type here so exactly one conversion site exists.
     * @return failure rather than a thrown exception when the engine fails, so
     *   a missing model or an unreadable video is an outcome the caller can
     *   render rather than a crash.
     */
    suspend fun analyze(
        videoPath: String,
        keypoints: CourtKeypoints,
        onProgress: (Float) -> Unit = {},
    ): Result<LocalAnalysisOutcome> = runSuspendCatching {
        // Clamped below 1.0: completion is this coordinator's to report, after
        // the analysis that follows inference, not the engine's when decoding
        // stops.
        // The marks' own time when they carry one: the camera is followed
        // from the frame the coach drew on, whatever the video did after it.
        val kept = checkpoint?.load()
        val raw = kept ?: run {
            val markingTimeS = keypoints.markedAtSeconds ?: legacyMarkingTime(videoPath)
            // Before anything is made of it: the steps that follow are the ones
            // that run out of memory or space.
            engine.run(videoPath, markingTimeS) { onProgress(it.coerceAtMost(0.999f)) }.also { checkpoint?.save(it) }
        }
        log("inference ${if (kept == null) "produced" else "picked up with"} ${raw.frames.size} frames")

        val outcome = analyse(raw, keypoints, videoPath).copy(inferenceReused = kept != null)
        onProgress(1f)
        outcome
    }

    private fun analyse(
        raw: RawInference,
        keypoints: CourtKeypoints,
        videoPath: String,
    ): LocalAnalysisOutcome {
        val header = raw.header
        val fps = normalizeFps(header.fps).fps
        val marks = keypoints.toAnalysis()
        val corners = marks.corners

        // RawInference carries the UNFILTERED TrackNet peak, because the cloud
        // derives two different tracks from it and they disagree about which
        // frames carry a shuttle.
        // The two detectors and replay windows share zero-based decode offsets.
        // The original frame IDs stay on the poses and camera breaks.
        val trackNet = raw.frames.indices.associateWith { i ->
            val frame = raw.frames[i]
            frame.shuttle
                ?.let { ShuttleSample(it.x.toDouble(), it.y.toDouble(), it.visible) }
                ?: ShuttleSample.INVISIBLE
        }
        val detections = raw.frames.indices
            .filter { raw.frames[it].boxes.isNotEmpty() }
            .associateWith { i ->
                raw.frames[i].boxes.map {
                    ShuttleDetection(
                        x = ((it.x1 + it.x2) / 2).toDouble(),
                        y = ((it.y1 + it.y2) / 2).toDouble(),
                        confidence = it.confidence.toDouble(),
                    )
                }
            }

        // The gradient detector reads the filtered track, built from raw
        // TrackNet; the shot-gap detector reads the TrackNet/YOLO fusion.
        // Feeding either one to both is the mistake this split exists to
        // avoid - on a real capture the two differ by 4,355 frames against
        // 3,015.
        val filtered = buildFilteredTrack(
            raw = trackNet,
            fps = fps,
            videoWidth = header.videoWidth,
            videoHeight = header.videoHeight,
            courtCorners = corners,
        )
        val fusion = buildFusionTrack(
            trackNet = trackNet,
            detections = detections,
            fps = fps,
            videoWidth = header.videoWidth,
            videoHeight = header.videoHeight,
            courtCorners = corners,
            totalFrames = raw.frames.size,
        )

        val clock = DetectorClock.from(raw)
        val duration = clock.duration(raw.frames.size, fps)
        if (!clock.hasSourceTimes) log("timing: invalid source timestamps, using frame rate")
        val phase = runPhase1FromTracks(
            fusionTrack = fusion,
            filteredTrack = filtered,
            fps = fps,
            totalFrames = raw.frames.size,
            videoDuration = duration,
            clock = clock,
        )

        // Empty unless the engine was given a pose model, since Phase 1 frames
        // carry no persons at all.
        val selections = selectPlayers(raw, marks)
        // Solved before the clips are final: the flights show rallies that the
        // detectors miss. The replay below is made of the same flights.
        val solved = solveFlights(raw, marks, selections)
        val output = if (clock.hasSourceTimes) phase.includeFlatExchanges(raw, duration)
            .includeObservedExchanges(raw, marks, selections, duration)
            .includeFlightRallies(solved, duration) else phase
        val selection = selections.first { it.side == CourtSide.NEAR }
        val playerTrack = selection.track
        if (playerTrack.rejections.containsKey(RejectionReason.BAD_COURT)) {
            log("near player: the court marks do not fit a court; no positions taken")
        } else if (playerTrack.framesWithPose > 0) {
            log(
                "near player: ${playerTrack.samples.size} samples over " +
                    "${playerTrack.framesWithPose} pose frames",
            )
        }
        logCamera(raw, listOf(playerTrack), log)

        return LocalAnalysisOutcome(
            selections = selections,
            replayData = solved.replay(output.clipWindows),
            playerTrack = playerTrack,
            poses = selection.poses,
            videoWidth = header.videoWidth,
            videoHeight = header.videoHeight,
            result = AnalysisResult.fromPhase1(
                output = output,
                fps = fps,
                totalFrames = raw.frames.size,
                durationSeconds = duration,
                filename = videoPath.substringAfterLast('/'),
            ),
            clipWindows = output.clipWindows,
        )
    }

    companion object {
        /** Where Android's marking screen and the web app's `CourtSetup.vue` seek. */
        const val DEFAULT_MARKING_TIME_S = 0.1
    }
}
