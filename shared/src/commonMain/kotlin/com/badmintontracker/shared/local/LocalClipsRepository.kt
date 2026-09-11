package com.badmintontracker.shared.local

import com.badmintontracker.shared.localvideo.LocalAnnotationsRepository
import com.badmintontracker.shared.localvideo.LocalVideoEntry
import com.badmintontracker.shared.localvideo.LocalVideoRepository
import com.badmintontracker.shared.model.RallyClip
import com.badmintontracker.shared.util.SyncLock
import com.badmintontracker.shared.util.withLock
import com.russhwolf.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Per-clip titles for rallies that only exist on the phone.
 *
 * The cloud rally page offers a rename, which writes `rally_clips.title`. A
 * local clip has no row, so the same affordance needs somewhere to put the
 * string, and the alternative is gating the rename off for local matches - a
 * visible parity gap for twenty lines of code.
 */
class LocalClipTitles(private val settings: Settings) {

    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = MapSerializer(String.serializer(), String.serializer())

    private val state = MutableStateFlow(load())
    val byClipId: StateFlow<Map<String, String>> = state.asStateFlow()

    private val lock = SyncLock()

    /** A null or blank title clears the rename, restoring the match name. */
    fun put(clipId: String, title: String?) = lock.withLock {
        val trimmed = title?.trim()?.takeIf { it.isNotEmpty() }
        val next = if (trimmed == null) state.value - clipId else state.value + (clipId to trimmed)
        settings.putString(KEY, json.encodeToString(serializer, next))
        state.value = next
    }

    fun removeAllFor(entryId: String) = lock.withLock {
        val prefix = localClipKeyPrefix(entryId)
        val next = state.value.filterKeys { !it.startsWith(prefix) }
        settings.putString(KEY, json.encodeToString(serializer, next))
        state.value = next
    }

    private fun load(): Map<String, String> =
        settings.getStringOrNull(KEY)
            ?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }
            ?: emptyMap()

    private companion object { const val KEY = "local_clip_titles" }
}

/** What a composite needs from the local half: the current clips, as a flow. */
interface LocalClipsSource {
    val clips: StateFlow<List<RallyClip>>
}

/**
 * The rallies an on-device run cut, as the same [RallyClip] the cloud produces.
 *
 * This is the whole of the design's §2: the screens do not depend on Supabase,
 * they depend on this type, so producing it here is what makes a device run look
 * like a match rather than like a second kind of thing.
 *
 * [source] is the one platform seam - the clip sidecar is read with `File` on
 * Android and `URL` on iOS, neither of which exists here. It is called off the
 * main thread by its implementations and its result is cached per entry; the set
 * only changes when a run finishes, which is what [invalidate] is for.
 */
class LocalClipsRepository(
    private val source: (entryId: String) -> List<LocalClipFile>,
    private val localVideos: LocalVideoRepository,
    private val localAnnotations: LocalAnnotationsRepository,
    private val titles: LocalClipTitles,
    scope: CoroutineScope,
) : LocalClipsSource {
    private val files = MutableStateFlow<Map<String, List<LocalClipFile>>>(emptyMap())
    private val loaded = mutableSetOf<String>()
    private val lock = SyncLock()

    private val derived = MutableStateFlow<List<RallyClip>>(emptyList())

    /**
     * Every local clip on this phone, newest entry first.
     *
     * Recomputed from four sources rather than stored: the files on disk, the
     * entry (its name and date), the note counts and the renames. The last two
     * change while a coach is working, and a value captured once would leave a
     * rally row showing "0 notes" under a note they just wrote.
     */
    override val clips: StateFlow<List<RallyClip>> = derived.asStateFlow()

    /** Entries that have at least one cut rally - what the drawer's filter asks. */
    val entryIdsWithClips: Set<String>
        get() = files.value.filterValues { it.isNotEmpty() }.keys

    init {
        // Four reasons for a rally row to redraw, and none of them is this
        // class's own write. `files` is in the list because `invalidate` moves it.
        scope.launch {
            combine(
                localVideos.entries,
                localAnnotations.countsByKey,
                titles.byClipId,
                files,
            ) { entries, counts, renames, byEntry -> recompute(entries, counts, renames, byEntry) }
                .collect { derived.value = it }
        }
        // Not inside the collector: loading reads a directory per entry and
        // writes back through applyMoves, and a load driven by the flow it
        // feeds would provoke the emission that provokes the load.
        localVideos.entries.value.forEach { load(it.id) }
    }

    /**
     * Re-read one entry's clips from disk.
     *
     * Called when a run finishes cutting, and when an entry this process has not
     * seen appears. Not a flow: nothing on the phone can tell this class that a
     * directory changed, and stat-ing one per redraw is what the cache avoids.
     */
    fun invalidate(entryId: String) {
        lock.withLock { loaded -= entryId }
        load(entryId)
    }

    private fun load(entryId: String) {
        val alreadyLoaded = lock.withLock { !loaded.add(entryId) }
        if (alreadyLoaded) return
        val clips = source(entryId)
        lock.withLock { files.value = files.value + (entryId to clips) }
        partition(entryId, clips)
    }

    /**
     * Re-file this entry's notes against the rallies already known, without
     * re-reading the directory.
     *
     * For the full-video player: a note added there on an analysed entry belongs
     * to whichever rally contains it, and without this it sits in that player's
     * list and nowhere else until the next cold start.
     */
    fun repartition(entryId: String) = partition(entryId, files.value[entryId].orEmpty())

    /**
     * Re-file this entry's notes against the rallies that exist now.
     *
     * One of the design's two triggers (§5.3), the other being a finished run.
     * Idempotent by construction, which is what makes it safe to run on every
     * cold start for the life of the entry.
     */
    private fun partition(entryId: String, clips: List<LocalClipFile>) {
        localAnnotations.applyMoves(
            planNotePartition(
                entryId = entryId,
                notes = localAnnotations.anchoredNotesFor(entryId),
                clips = clips,
            ),
        )
    }

    private fun recompute(
        entries: List<LocalVideoEntry>,
        counts: Map<String, Int>,
        renames: Map<String, String>,
        byEntry: Map<String, List<LocalClipFile>>,
    ): List<RallyClip> {
        val byId = entries.associateBy { it.id }
        return byEntry
            .flatMap { (entryId, clips) ->
                val entry = byId[entryId] ?: return@flatMap emptyList()
                clips.map { it.toRallyClip(entry, counts, renames) }
            }
            .sortedWith(compareByDescending<RallyClip> { it.createdAt }.thenBy { it.rallyIndex })
    }

    private fun LocalClipFile.toRallyClip(
        entry: LocalVideoEntry,
        counts: Map<String, Int>,
        renames: Map<String, String>,
    ): RallyClip {
        val id = localClipId(entry.id, index)
        return RallyClip(
            id = id,
            // The entry id IS the future videos.id (LocalVideoEntry.kt:140), so a
            // device match and the cloud match of the same video share an
            // identity rather than colliding under two.
            videoId = entry.id,
            ownerId = LOCAL_CLIP_OWNER,
            rallyIndex = index,
            startTimestamp = startSeconds.toFloat(),
            endTimestamp = endSeconds.toFloat(),
            durationSeconds = durationSeconds.toFloat(),
            clipStoragePath = url,
            // Both platforms decode a frame from the clip itself rather than
            // storing a JPEG beside it. See the design, §3.8.
            thumbnailStoragePath = url,
            title = renames[id] ?: entry.title,
            annotationCount = counts[id] ?: 0,
            createdAt = Instant.fromEpochMilliseconds(entry.addedAtEpochMs),
        )
    }
}
