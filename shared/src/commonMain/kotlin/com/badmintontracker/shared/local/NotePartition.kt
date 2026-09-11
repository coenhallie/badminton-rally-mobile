package com.badmintontracker.shared.local

import kotlin.math.abs
import kotlin.math.min

/**
 * Below this, in seconds, a recomputed position counts as unchanged.
 *
 * Not about row churn - this writes one JSON blob on the phone - but about
 * settling. Re-analysis of the same footage produces boundaries that differ in
 * the last decimal place, and rewriting every note by a rounding error on every
 * run is how an operation that should be a no-op becomes a slow drift.
 *
 * The test is `abs(difference) <= epsilon`. Behaviour exactly at the threshold
 * is not a contract: 0.05 in decimal is not 0.05 in binary, so treat it as a
 * band rather than a line.
 */
const val NOTE_PARTITION_EPSILON_SECONDS: Double = 0.05

/**
 * One note, with both of its positions: where it is filed, and where it is in
 * the video.
 *
 * [key] is the store key - the entry id for a note on the whole video, a local
 * clip id for one on a rally. [timestampSeconds] is relative to whichever of
 * those it is, because that is what a player seeks to.
 */
data class AnchoredNote(
    val id: String,
    val key: String,
    val timestampSeconds: Double,
    val videoTimestampSeconds: Double,
)

/** Where one note should be filed instead, and at what offset. */
data class NoteMove(
    val noteId: String,
    val fromKey: String,
    val toKey: String,
    val timestampSeconds: Double,
    val videoTimestampSeconds: Double,
)

/**
 * The clip a moment in the video belongs to, or null when it belongs to none.
 *
 * Bounds are inclusive at both ends: a note made on a rally's last frame is
 * about that rally.
 *
 * Clips can overlap - `padRallyWindows` preserves the overlap that
 * `refineRallies` produces (`ClipWindows.kt:28`) - so this has to choose. The
 * note goes to the clip it sits furthest inside, measured as the distance to
 * the nearer boundary, because a moment in an overlap is usually the action in
 * one clip and the padding of its neighbour. Exact ties go to the lower rally
 * index, so the answer never depends on the order of the list.
 */
fun containingClip(clips: List<LocalClipFile>, videoTimeSeconds: Double): LocalClipFile? =
    clips
        .filter { it.hasBounds && videoTimeSeconds >= it.startSeconds && videoTimeSeconds <= it.endSeconds }
        .minWithOrNull(
            compareByDescending<LocalClipFile> {
                min(videoTimeSeconds - it.startSeconds, it.endSeconds - videoTimeSeconds)
            }.thenBy { it.index },
        )

/**
 * Where every note of one entry should live, given the rallies that exist now.
 *
 * The whole mechanism from the design's §5: a note lives in video time when it
 * belongs to no rally and in clip time when it belongs to one, so re-filing is
 * a pure function of (notes, windows). That makes three separate-looking
 * problems one operation - notes made before the video was ever analysed, notes
 * made on a rally, and notes whose rally moved or vanished under a re-run - and
 * makes running it twice a no-op.
 *
 * Returns only the notes that actually move. An empty result is the settled
 * state, which is what this returns on every app start after the first.
 *
 * [clips] with no bounds are ignored entirely rather than treated as rallies at
 * zero: a run recovered by filename (`PlayerTrackStore.scanClips`) has real
 * files whose place in the video is unknown, and filing a note against a
 * guessed position puts it on footage it was not about.
 */
fun planNotePartition(
    entryId: String,
    notes: List<AnchoredNote>,
    clips: List<LocalClipFile>,
    epsilonSeconds: Double = NOTE_PARTITION_EPSILON_SECONDS,
): List<NoteMove> {
    val usable = clips.filter { it.hasBounds }
    if (usable.isEmpty()) return emptyList()

    return notes.mapNotNull { note ->
        val video = note.videoTimestampSeconds
        val target = containingClip(usable, video)
        val toKey = if (target == null) entryId else localClipId(entryId, target.index)
        val timestamp = if (target == null) video else video - target.startSeconds

        val settled = toKey == note.key && abs(timestamp - note.timestampSeconds) <= epsilonSeconds
        if (settled) null
        else NoteMove(
            noteId = note.id,
            fromKey = note.key,
            toKey = toKey,
            timestampSeconds = timestamp,
            videoTimestampSeconds = video,
        )
    }
}

/**
 * What to tell the coach when a note they just made on the whole video was
 * filed against a rally instead, or null when there is nothing to say.
 *
 * The whole-video player's note list reads the entry key alone, so a note the
 * partition moves onto a rally leaves that list the instant it is written. With
 * both platforms' banners error-only, a successful add that vanishes looked
 * exactly like a failed one, and the obvious response is to write it again. The
 * design's §6.2 keeps that player precisely so notes in no rally stay reachable,
 * so this is the ordinary case rather than a corner.
 *
 * Null for a move back to the whole video: that note is still in the list in
 * front of the coach, so there is nothing to account for. Shared rather than
 * spelled on each platform so the two cannot word it differently.
 */
fun noteMovedNotice(move: NoteMove): String? =
    localRallyIndexOf(move.toKey)?.let { "Added to Rally #$it" }
