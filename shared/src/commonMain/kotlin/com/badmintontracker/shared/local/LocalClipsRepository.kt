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
 * Android and `URL` on iOS, neither of which exists here.
 *
 * It is real disk work, not a lookup: a sidecar read plus a stat per rally for
 * every analysed entry, and for a run cut before the sidecar existed - which has
 * no bounds to reuse - one duration probe per clip, so a forty-rally match is
 * forty file opens. Where that runs therefore matters, and the two paths differ
 * on purpose:
 *
 *  - The first sweep runs on [scope], never on the thread that constructed this.
 *    Both apps build their graph on the main thread before the first frame, and
 *    doing those probes inline put Android in ANR range and iOS in launch
 *    watchdog range on exactly the phones this ships to.
 *  - [invalidate] calls it inline, on the caller's thread. That caller is a
 *    finished analysis run, already off the main thread, and its read has to
 *    have landed before the run reports itself done.
 *
 * The result is cached per entry; the set only changes when a run finishes,
 * which is what [invalidate] is for.
 */
class LocalClipsRepository(
    private val source: (entryId: String) -> List<LocalClipFile>,
    private val localVideos: LocalVideoRepository,
    private val localAnnotations: LocalAnnotationsRepository,
    private val titles: LocalClipTitles,
    scope: CoroutineScope,
) : LocalClipsSource {
    private val files = MutableStateFlow<Map<String, List<LocalClipFile>>>(emptyMap())

    /**
     * The read in force for each entry, as a counter rather than a "has been
     * read" flag.
     *
     * The first sweep runs on [scope] now, so it can overlap an [invalidate] of
     * the same entry, and the two reads can finish in either order. Each read
     * takes the next token before it starts and checks it again before it
     * publishes: a read whose token is no longer current lost the race and drops
     * its result, so what stands is the newest read rather than whichever read
     * happened to return last. Without it a slow sweep could overwrite the fresh
     * clips of a run that had already finished with the empty list it found
     * before the cut.
     *
     * Every access is under [lock].
     */
    private val reads = mutableMapOf<String, Int>()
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
        // On [scope], not on the thread that constructs this: see the class KDoc.
        // Both apps build their graph on the main thread before the first frame,
        // and this is a directory read and a duration probe per clip.
        //
        // Not inside the collector either: loading reads a directory per entry
        // and writes back through applyMoves, and a load driven by the flow it
        // feeds would provoke the emission that provokes the load.
        scope.launch { localVideos.entries.value.forEach { read(it.id, force = false) } }
    }

    /**
     * Re-read one entry's clips from disk.
     *
     * Called when a run finishes cutting. Not a flow: nothing on the phone can
     * tell this class that a directory changed, and stat-ing one per redraw is
     * what the cache avoids.
     *
     * Synchronous on the caller's thread, and that is load-bearing rather than
     * an oversight: a screen watching a run for Done reads the clip list the
     * moment it sees it, so this has to have landed before the runner moves that
     * state. Its callers are already off the main thread.
     */
    fun invalidate(entryId: String) = read(entryId, force = true)

    /**
     * Read one entry's clips and publish them, unless a newer read overtakes us.
     *
     * @param force re-read even when this entry has been read before. The first
     *   sweep passes false, so an entry a finished run already refreshed is not
     *   read a second time and cannot be reverted to what the sweep found;
     *   [invalidate] passes true, because a re-read is the whole point of it.
     */
    private fun read(entryId: String, force: Boolean) {
        var token = 0
        val skip = lock.withLock {
            val current = reads[entryId]
            if (current != null && !force) {
                true
            } else {
                token = (current ?: 0) + 1
                reads[entryId] = token
                false
            }
        }
        if (skip) return
        val clips = source(entryId)
        val superseded = lock.withLock {
            if (reads[entryId] != token) {
                true
            } else {
                files.value = files.value + (entryId to clips)
                false
            }
        }
        // Outside the lock: partition writes back through localAnnotations,
        // which takes a lock of its own. Skipped when superseded - the read that
        // overtook this one partitions against what it found instead.
        if (!superseded) partition(entryId, clips)
    }

    /**
     * Re-file this entry's notes against the rallies already known, without
     * re-reading the directory.
     *
     * For the full-video player: a note added there on an analysed entry belongs
     * to whichever rally contains it, and without this it sits in that player's
     * list and nowhere else until the next cold start.
     *
     * Returns what it moved, which that player needs: its note list reads the
     * entry key alone, so a note this pulls onto a rally disappears from the
     * list the coach is looking at the moment they write it. See
     * [noteMovedNotice].
     */
    fun repartition(entryId: String): List<NoteMove> =
        partition(entryId, files.value[entryId].orEmpty())

    /**
     * Re-file this entry's notes against the rallies that exist now, and report
     * what moved.
     *
     * One of the design's two triggers (§5.3), the other being a finished run.
     * Idempotent by construction, which is what makes it safe to run on every
     * cold start for the life of the entry - and why an empty result is the
     * settled state rather than a failure.
     */
    private fun partition(entryId: String, clips: List<LocalClipFile>): List<NoteMove> {
        val moves = planNotePartition(
            entryId = entryId,
            notes = localAnnotations.anchoredNotesFor(entryId),
            clips = clips,
        )
        localAnnotations.applyMoves(moves)
        return moves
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
