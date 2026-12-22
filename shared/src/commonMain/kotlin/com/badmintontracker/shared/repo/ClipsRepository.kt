package com.badmintontracker.shared.repo

import com.badmintontracker.shared.model.RallyClip
import com.badmintontracker.shared.util.runSuspendCatching
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

interface ClipsRepository {
    /**
     * Throws when the request fails. Declared, because Swift can only catch what
     * is: an undeclared exception out of a suspend function terminates the iOS
     * app instead of reaching the `catch` beside the call.
     */
    @Throws(Exception::class)
    suspend fun listClips(): List<RallyClip>
    fun observeClips(): Flow<List<RallyClip>>
    @Throws(Exception::class)
    suspend fun refresh()
    suspend fun updateTitle(clipId: String, title: String?): Result<Unit>
    /** Count this video's rally clips directly on the server, bypassing the cache. */
    suspend fun countClipsForVideo(videoId: String): Result<Int>
    /** Drop a video's clips from the in-memory cache (instant UI update after a server delete). */
    fun pruneVideo(videoId: String)
}

class ClipsRepositoryImpl(private val client: SupabaseClient) : ClipsRepository {

    private val clips = SessionCache<List<RallyClip>>(emptyList())

    override suspend fun listClips(): List<RallyClip> =
        client.postgrest.from("rally_clips").selectAllPages {
            order("created_at", Order.DESCENDING)
            // The tie-break paging needs: one run's clips share a created_at.
            order("id", Order.ASCENDING)
        }

    override fun observeClips(): Flow<List<RallyClip>> = clips.values

    override suspend fun refresh() {
        clips.refresh { listClips() }
    }

    override suspend fun updateTitle(clipId: String, title: String?): Result<Unit> = runSuspendCatching {
        client.postgrest.from("rally_clips")
            .update(mapOf("title" to title)) {
                filter { eq("id", clipId) }
            }
        Unit
    }

    @Serializable
    private data class ClipIdRow(val id: String)

    override suspend fun countClipsForVideo(videoId: String): Result<Int> = runSuspendCatching {
        client.postgrest.from("rally_clips")
            .select(Columns.list("id")) {
                filter { eq("video_id", videoId) }
            }
            .decodeList<ClipIdRow>()
            .size
    }

    override fun pruneVideo(videoId: String) {
        clips.update { rows -> rows.filterNot { it.videoId == videoId } }
    }

    /** Drops all cached clips from memory (e.g. on sign-out or account switch). */
    fun clear() {
        clips.clear()
    }
}
