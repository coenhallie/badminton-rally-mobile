package com.badmintontracker.shared.localvideo

import com.badmintontracker.shared.local.AnchoredNote
import com.badmintontracker.shared.local.NoteMove
import com.badmintontracker.shared.local.localClipKeyPrefix
import com.badmintontracker.shared.model.AnnotationLabel
import com.badmintontracker.shared.util.SyncLock
import com.badmintontracker.shared.util.nowEpochMs
import com.badmintontracker.shared.util.randomUuid
import com.badmintontracker.shared.util.withLock
import com.russhwolf.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * On-phone annotations, persisted as JSON in Settings.
 *
 * Keyed by local video id for a note on the whole video, and by local clip id
 * (`local:<entryId>:<index>`) for one on a cut rally. One map rather than two
 * stores because the two are the same note moving between two ways of being
 * filed - see the design's §5.1 - and a note must never exist in both.
 */
class LocalAnnotationsRepository(private val settings: Settings) {

    private val json = Json { ignoreUnknownKeys = true }
    private val serializer =
        MapSerializer(String.serializer(), ListSerializer(LocalAnnotation.serializer()))

    private val state = MutableStateFlow(load())
    val byVideoId: StateFlow<Map<String, List<LocalAnnotation>>> = state.asStateFlow()

    private val counts = MutableStateFlow(state.value.mapValues { it.value.size })

    /**
     * How many notes each key holds.
     *
     * Separate from [byVideoId] because a rally list redraws on it: synthesizing
     * a clip needs a count, not the notes, and mapping the whole store to sizes
     * on every emission of a flow the list already collects is work per row per
     * frame. Kept in step by [persist], which is the only writer.
     */
    val countsByKey: StateFlow<Map<String, Int>> = counts.asStateFlow()

    // Serializes read-modify-write cycles; callers include app-scoped analyze
    // pipelines running concurrently on Dispatchers.Default.
    private val lock = SyncLock()

    fun annotationsFor(videoId: String): List<LocalAnnotation> =
        state.value[videoId].orEmpty()

    fun hasAnnotations(videoId: String): Boolean =
        state.value[videoId]?.isNotEmpty() == true

    fun add(
        videoId: String,
        timestampSeconds: Float,
        body: String,
        label: AnnotationLabel?,
        videoTimestampSeconds: Float? = null,
    ): LocalAnnotation {
        val annotation = LocalAnnotation(
            id = randomUuid(),
            timestampSeconds = timestampSeconds,
            body = body,
            labelName = label?.name,
            labelColor = label?.colorKey,
            createdAtEpochMs = nowEpochMs(),
            videoTimestampSeconds = videoTimestampSeconds,
        )
        mutate(videoId) { it + annotation }
        return annotation
    }

    fun delete(videoId: String, annotationId: String) =
        mutate(videoId) { list -> list.filterNot { it.id == annotationId } }

    /**
     * Every note of one entry, wherever it is filed, with its video-time anchor.
     *
     * A note on a rally with no anchor is omitted rather than guessed at: it was
     * written by a build that did not record one, and the clip start it was
     * relative to may since have moved. Leaving it where it is keeps it on the
     * rally the coach put it on.
     */
    fun anchoredNotesFor(entryId: String): List<AnchoredNote> {
        val prefix = localClipKeyPrefix(entryId)
        return state.value.entries
            .filter { (key, _) -> key == entryId || key.startsWith(prefix) }
            .flatMap { (key, notes) ->
                notes.mapNotNull { note ->
                    val video = note.videoTimestampSeconds
                        ?: note.timestampSeconds.takeIf { key == entryId }
                        ?: return@mapNotNull null
                    AnchoredNote(
                        id = note.id,
                        key = key,
                        timestampSeconds = note.timestampSeconds.toDouble(),
                        videoTimestampSeconds = video.toDouble(),
                    )
                }
            }
    }

    /**
     * Re-files the notes a partition decided to move, in one write.
     *
     * One write rather than a delete and an add per note: this runs on app start
     * for every analysed entry, and a note that exists in neither key because
     * the process died between the two halves is a note the coach has lost.
     */
    fun applyMoves(moves: List<NoteMove>) {
        if (moves.isEmpty()) return
        lock.withLock {
            val byId = moves.associateBy { it.noteId }
            check(byId.size == moves.size) { "a note may be moved at most once per plan" }

            val next = LinkedHashMap<String, MutableList<LocalAnnotation>>()
            state.value.forEach { (key, notes) -> next[key] = notes.toMutableList() }

            for (move in moves) {
                val from = next[move.fromKey] ?: continue
                val index = from.indexOfFirst { it.id == move.noteId }
                if (index < 0) continue
                val note = from.removeAt(index)
                next.getOrPut(move.toKey) { mutableListOf() } += note.copy(
                    timestampSeconds = move.timestampSeconds.toFloat(),
                    videoTimestampSeconds = move.videoTimestampSeconds.toFloat(),
                )
            }

            persist(
                next
                    .filterValues { it.isNotEmpty() }
                    .mapValues { (_, list) -> list.sortedBy { it.timestampSeconds } },
            )
        }
    }

    /**
     * Everything filed for one entry: the notes on the video and the notes on
     * every rally cut from it.
     *
     * The prefix carries a trailing colon (see [localClipKeyPrefix]), so
     * removing "e1" cannot take "e12" with it.
     */
    fun removeAllFor(videoId: String) = lock.withLock {
        val prefix = localClipKeyPrefix(videoId)
        persist(state.value.filterKeys { it != videoId && !it.startsWith(prefix) })
    }

    private fun mutate(videoId: String, transform: (List<LocalAnnotation>) -> List<LocalAnnotation>) =
        lock.withLock {
            val current = state.value[videoId].orEmpty()
            val updated = transform(current).sortedBy { it.timestampSeconds }
            persist(state.value + (videoId to updated))
        }

    private fun persist(next: Map<String, List<LocalAnnotation>>) {
        settings.putString(KEY, json.encodeToString(serializer, next))
        state.value = next
        counts.value = next.mapValues { it.value.size }
    }

    private fun load(): Map<String, List<LocalAnnotation>> =
        settings.getStringOrNull(KEY)
            ?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }
            ?.mapValues { (_, list) -> list.sortedBy { it.timestampSeconds } }
            ?: emptyMap()

    private companion object { const val KEY = "local_annotations" }
}
