package com.badmintontracker.shared.local

import com.badmintontracker.analysis.player.PlayerTrack
import com.badmintontracker.analysis.player.RejectionReason
import com.badmintontracker.analysis.raw.NewerRawInferenceException
import com.badmintontracker.analysis.raw.RawInference
import com.badmintontracker.analysis.raw.RawInferenceCodec
import com.badmintontracker.analysis.replay.hasReplayShuttleObservations
import com.badmintontracker.shared.repo.CloudPoseRepository
import com.badmintontracker.shared.invites.PlayerInviteCopy
import com.badmintontracker.shared.util.runSuspendCatching
import kotlinx.coroutines.CancellationException

/**
 * Fetches one video's cloud pose artifact and turns it into a stored analysis.
 *
 * The cloud sibling of [LocalAnalysisCoordinator], and the same shape: the
 * platform supplies the capabilities (the network, and the stores behind
 * `save`) and this owns the sequencing, so the whole path runs in CI against a
 * fake with no phone and no Supabase.
 *
 * What it does NOT do is detect a rally. [poseOnlyAnalysis] has nowhere to put
 * one and [CloudPoseOutcome] has no field for one; rally_clips is the rally
 * truth for a cloud video.
 */
class CloudPoseCoordinator(
    private val repository: CloudPoseRepository,
    private val log: (String) -> Unit = {},
) {

    /**
     * @param save called once, with the finished analysis, before this
     *   returns. A lambda rather than a store because the stores are platform
     *   types; the platform decides where an artifact lands, this decides when
     *   there is one to land.
     * @return `false` when the cloud has no artifact for this video, which is
     *   an ordinary outcome and not a failure: every video analysed before
     *   this shipped is in that state, and so is one whose artifact upload
     *   failed on the worker.
     */
    suspend fun install(
        videoId: String,
        onProgress: (Float) -> Unit = {},
        save: (CloudPoseOutcome) -> Unit,
    ): Result<Boolean> = runSuspendCatching {
        // The marks ride on the artifact, from the same videos row. Not taken
        // as a parameter: a match uploaded from another of this coach's
        // phones has no LocalVideoEntry here and so no local copy of them,
        // and that match, a track with no file on this phone, is exactly the
        // one whose Analysis must work without the video.
        val artifact = repository.artifact(videoId).getOrThrow()
            ?: run {
                // Said out loud, because this is the one outcome that is
                // neither a success nor a failure and so is reported nowhere
                // else. A coach who waited through Phase 2 and got clips but no
                // heatmap is looking at exactly this line, and without it the
                // only way to tell "the worker published nothing" from "the app
                // never asked" is a logcat pull and a reading of this file.
                log("video $videoId: no pose artifact in results_meta, nothing to install")
                return@runSuspendCatching false
            }
        log("cloud pose: ${artifact.frameCount} frames at ${artifact.storagePath}")

        // Clamped below 1.0 by the repository: completion is this
        // coordinator's to report, after the selection that follows the
        // transfer, not the transfer's when the bytes land.
        val bytes = repository.download(artifact) { onProgress(it.coerceAtMost(0.999f)) }.getOrThrow()

        // Throws on a bad magic or a truncated stream, deliberately, and the
        // throw becomes a failed Result here rather than a video that quietly
        // has no heatmap. See RawInferenceCodec's Reader.take.
        val raw = try {
            RawInferenceCodec.decode(bytes)
        } catch (e: IllegalArgumentException) {
            log("cloud pose: ${bytes.size} bytes arrived and cannot be read: ${e.message}")
            throw if (e is NewerRawInferenceException) CloudPoseNeedsUpdate(e) else CloudPoseUnreadable(e)
        }
        // A missing clip list must never cost a player their tracks or heatmap.
        val clips = if (raw.hasReplayShuttleObservations()) {
            repository.clipTimings(videoId).getOrElse {
                log("cloud pose: clip timing unavailable, using unsegmented replay")
                emptyList()
            }
        } else emptyList()
        val outcome = poseOnlyAnalysis(raw, artifact.keypoints, clips)
        outcome.selections.forEach { selection ->
            log(
                "cloud pose ${selection.side}: ${selection.track.samples.size} samples over " +
                    "${selection.track.framesWithPose} pose frames",
            )
        }
        logCamera(raw, outcome.selections.map { it.track }, log)

        save(outcome)
        onProgress(1f)
        true
    }
    /** A native store must positively acknowledge the write before progress reaches 100%. */
    suspend fun installChecked(
        videoId: String, onProgress: (Float) -> Unit, save: (CloudPoseOutcome) -> Boolean,
    ): Result<Boolean> = install(videoId, onProgress) { outcome ->
        if (!save(outcome)) throw CloudPoseStorageFailure()
    }
}

class CloudPoseStorageFailure : IllegalStateException(PlayerInviteCopy.ANALYSIS_STORAGE_FAILED)
class CloudPoseUnavailable : IllegalStateException(PlayerInviteCopy.ANALYSIS_UNAVAILABLE)
class CloudPoseNeedsUpdate(cause: Throwable) : IllegalStateException(PlayerInviteCopy.ANALYSIS_NEEDS_UPDATE, cause)
class CloudPoseUnreadable(cause: Throwable) : IllegalStateException(PlayerInviteCopy.ANALYSIS_UNREADABLE, cause)

fun cloudPoseError(error: Throwable): String = when (error) {
    is CancellationException -> throw error
    is CloudPoseStorageFailure -> PlayerInviteCopy.ANALYSIS_STORAGE_FAILED
    is CloudPoseUnavailable -> PlayerInviteCopy.ANALYSIS_UNAVAILABLE
    is CloudPoseNeedsUpdate -> PlayerInviteCopy.ANALYSIS_NEEDS_UPDATE
    is CloudPoseUnreadable -> PlayerInviteCopy.ANALYSIS_UNREADABLE
    else -> PlayerInviteCopy.ANALYSIS_DOWNLOAD_FAILED
}

/**
 * What following the camera did to a run, for both coordinators.
 *
 * A frame whose camera was not known takes no position on either side, so a
 * track thinned by a lost camera looks like a track thinned by a bad model
 * unless the log says which. The count is the same on every side, because the
 * frame is rejected before any person is examined, so the first side that has
 * one speaks for all of them.
 */
internal fun logCamera(raw: RawInference, tracks: List<PlayerTrack>, log: (String) -> Unit) {
    val camera = raw.camera ?: return
    log("camera: followed with ${camera.samples.size} samples")
    val lost = tracks.firstOrNull { (it.rejections[RejectionReason.CAMERA_LOST] ?: 0) > 0 } ?: return
    log(
        "camera: ${lost.rejections.getValue(RejectionReason.CAMERA_LOST)} of ${lost.framesWithPose} " +
            "pose frames not followed; no positions taken for them",
    )
}
