package com.badmintontracker.shared.repo

import com.badmintontracker.shared.model.CourtKeypoints
import com.badmintontracker.shared.util.runSuspendCatching
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.storage.storage
import io.ktor.client.plugins.onDownload
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Where one video's cloud pose artifact lives, and how big it is.
 *
 * [frameCount] is read from results_meta so a caller can say what it is about
 * to fetch before fetching it. It is the worker's count of emitted frames, not
 * a byte size.
 *
 * [keypoints] rides along because the stream is meaningless without the court
 * it was projected against, and they come off the same row. A phone with no
 * local entry for this video - a match analyzed in the cloud from another
 * phone, whose Analysis works from the track alone - has no other copy of them.
 */
data class CloudPoseArtifact(
    val videoId: String,
    val storagePath: String,
    val frameCount: Int,
    val keypoints: CourtKeypoints,
)

/** Source seconds of an existing clip. Replay must never move an annotation. */
@Serializable
data class CloudClipTiming(
    @SerialName("start_timestamp") val start: Double,
    @SerialName("end_timestamp") val end: Double,
)

/**
 * The cloud's per-frame pose output for one video.
 *
 * Split the lookup from installation because they cost very different things: the
 * lookup is a single row read a list screen can afford, and the download is
 * tens of megabytes a list screen must never start.
 */
interface CloudPoseRepository {
    /** Null when Phase 2 has not run, or ran and could not upload its artifact. */
    suspend fun artifact(videoId: String): Result<CloudPoseArtifact?>

    suspend fun clipTimings(videoId: String): Result<List<CloudClipTiming>>

    /** @param onProgress fraction in [0, 1) of the transfer. Completion is the caller's to report. */
    suspend fun download(artifact: CloudPoseArtifact, onProgress: (Float) -> Unit): Result<ByteArray>
}

class CloudPoseRepositoryImpl(private val client: SupabaseClient) : CloudPoseRepository {

    @Serializable
    private data class ArtifactArgs(@SerialName("p_video_id") val videoId: String)

    @Serializable
    private data class ArtifactRow(
        @SerialName("poses_artifact_path") val storagePath: String? = null,
        @SerialName("poses_frame_count") val frameCount: Int = 0,
        @SerialName("manual_court_keypoints") val keypoints: CourtKeypoints? = null,
    )

    override suspend fun artifact(videoId: String): Result<CloudPoseArtifact?> = runSuspendCatching {
        // Narrow SECURITY DEFINER RPC keeps raw public.videos SELECT owner-only
        // while granting linked players pose metadata without exposing opponent IDs.
        val row = client.postgrest
            .rpc("get_cloud_pose_artifact", ArtifactArgs(videoId))
            .decodeList<ArtifactRow>()
            .firstOrNull()
            ?: return@runSuspendCatching null
        val path = row.storagePath?.takeIf(::isSafeStoragePath) ?: return@runSuspendCatching null
        val keypoints = row.keypoints ?: return@runSuspendCatching null
        CloudPoseArtifact(
            videoId = videoId,
            storagePath = path,
            frameCount = row.frameCount,
            keypoints = keypoints,
        )
    }.annotateHttpStatus()

    override suspend fun clipTimings(videoId: String): Result<List<CloudClipTiming>> = runSuspendCatching {
        client.postgrest.from("rally_clips")
            .selectAllPages<CloudClipTiming>(Columns.list("start_timestamp", "end_timestamp")) {
                filter { eq("video_id", videoId) }
                order("start_timestamp", Order.ASCENDING)
                order("id", Order.ASCENDING)
            }
    }.annotateHttpStatus()

    override suspend fun download(
        artifact: CloudPoseArtifact,
        onProgress: (Float) -> Unit,
    ): Result<ByteArray> = runSuspendCatching {
        require(isSafeStoragePath(artifact.storagePath)) { "Invalid pose artifact path" }
        val bytes = client.storage.from("results")
            .downloadAuthenticated(artifact.storagePath) {
                // supabase-kt 3.5.0's DownloadOptionBuilder has no progress
                // hook of its own - only `transform` and `httpOverride`, which
                // is a ktor HttpRequestBuilder.() -> Unit. So the progress
                // comes off ktor directly.
                httpOverride {
                    onDownload { transferred, total ->
                        if (transferred > MAX_POSE_ARTIFACT_BYTES ||
                            (total != null && total > MAX_POSE_ARTIFACT_BYTES)
                        ) {
                            throw IllegalStateException("Pose artifact exceeds size limit")
                        }
                        // Clamped below 1: completion belongs to the
                        // coordinator, after the decode and the selection that
                        // follow the transfer, not to the moment bytes land.
                        // A null total is a response with no Content-Length,
                        // where a fraction cannot be computed at all.
                        if (total != null && total > 0) {
                            onProgress((transferred.toFloat() / total).coerceIn(0f, 0.999f))
                        }
                    }
                }
            }
        check(bytes.size.toLong() <= MAX_POSE_ARTIFACT_BYTES) { "Pose artifact exceeds size limit" }
        bytes
    }.annotateHttpStatus()

    companion object {
        const val MAX_POSE_ARTIFACT_BYTES: Long = 100L * 1024 * 1024

        internal fun isSafeStoragePath(path: String): Boolean {
            if (path.isBlank()) return false
            if (path.startsWith("/") || '\\' in path || '\u0000' in path) return false
            return path.split('/').none { it.isEmpty() || it == "." || it == ".." }
        }
    }
}
