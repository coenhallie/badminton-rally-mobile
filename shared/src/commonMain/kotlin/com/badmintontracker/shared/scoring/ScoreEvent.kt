package com.badmintontracker.shared.scoring

import kotlinx.datetime.Instant
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The two competitors. Not court ends: ends change during a match and these do
 * not, so a side identifies the same player or pair for the whole log.
 */
@Serializable
enum class Side {
    @SerialName("home") HOME,
    @SerialName("away") AWAY;

    val other: Side get() = if (this == HOME) AWAY else HOME

    /**
     * What the side is called while nobody has named its players. Here rather than
     * per platform so the two cannot disagree. Surfaces ask [sideName] rather than
     * this, so that a named side is called by its players.
     */
    val label: String get() = if (this == HOME) "Home" else "Away"
}

/**
 * A label as it was when the coach tapped it. Snapshotted rather than referenced,
 * exactly as [com.badmintontracker.shared.model.RallyAnnotation] snapshots
 * label_name and label_color, and for the same reason: renaming or deleting a
 * label months later must not rewrite or orphan courtside history.
 */
@Serializable
data class PointTag(
    @SerialName("label_name")  val labelName: String,
    @SerialName("label_color") val labelColor: String?,
)

/**
 * One entry in a match's log. The log is the whole truth about a match: the score,
 * the history view, the text export and (in L2) the binding onto rally clips are
 * all folds over it, so there is no second copy of the score that can drift.
 *
 * Append-only. A tag names an already played point by ordinal rather than being
 * carried on the point itself, which keeps replay-from-scratch valid for a later
 * live-sync layer. Undo cuts by ordinal (see [undoLastPoint]), so it takes a
 * rally back together with its tags.
 *
 * The SerialName on each entry is the stored wire format of every match a coach
 * has ever scored. Treat it as a schema: rename the Kotlin class freely, never
 * these strings.
 */
@Serializable
sealed interface ScoreEvent {

    /**
     * The Nth PointTo is point N, counting from zero. A score edit uses the same
     * wire type and ordinals, with a common [correctionId] on the points inferred
     * by that edit. Their order only drives the scoring rules. Live points and
     * older logs have no marker.
     */
    @Serializable
    @SerialName("point")
    @OptIn(ExperimentalSerializationApi::class)
    data class PointTo(
        val side: Side,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        @SerialName("correction_id") val correctionId: Int? = null,
    ) : ScoreEvent {
        // Keep the single-argument initializer available to Swift.
        constructor(side: Side) : this(side, null)
    }

    /**
     * Sets the tags and the comment on the point at [pointOrdinal], replacing
     * whatever an earlier TagPoint for the same ordinal set - the fold reads the
     * last entry for an ordinal, so re-tagging is another append rather than an
     * edit. An ordinal naming no point, which a log from elsewhere may carry, is ignored.
     */
    @Serializable
    @SerialName("tag")
    data class TagPoint(
        @SerialName("point_ordinal") val pointOrdinal: Int,
        val tags: List<PointTag>,
        val comment: String?,
    ) : ScoreEvent

    /**
     * [side] retires or is disqualified and the other side takes the match. The
     * only ending the score cannot determine on its own, which is why it is the
     * only non-scoring entry the log has. A match merely abandoned needs no entry:
     * its log stays as it is and its state stays live.
     */
    @Serializable
    @SerialName("retire")
    data class Retire(val side: Side) : ScoreEvent

    /**
     * A label or a note, or both, logged when the row had no rally to put it on:
     * a match nobody is scoring, the start of a game, after the match is finished.
     * Not part of the score, so nothing that edits the score removes one.
     *
     * [afterPoints] is how many rallies had been played, which is its place among
     * them. Explicit rather than read off its position in the list, for the same
     * reason a tag names its rally by ordinal: the score editor rewrites the list.
     *
     * A later Moment with the same [id] replaces this one, and one with no tags and
     * no comment removes it, so changing or removing a moment is an append.
     */
    @Serializable
    @SerialName("moment")
    data class Moment(
        val id: String,
        @SerialName("after_points") val afterPoints: Int,
        @SerialName("logged_at") val loggedAt: Instant,
        val tags: List<PointTag>,
        val comment: String?,
    ) : ScoreEvent
}

/**
 * Takes back the last rally, together with every tag and note naming it. Undo is
 * defined as re-folding a shorter log rather than as an inverse operation on the
 * score, so it can never drift from the forward path.
 *
 * By rally rather than by entry. Undoing the last entry made a tagged rally take
 * two taps to remove, and the first one changed nothing on the board. A tag is
 * taken off by tapping its chip again, so undo has no need to handle one. Tags on
 * earlier rallies stay wherever they sit in the log, because the cut is by ordinal.
 * Moments are not part of the score, so they all survive an undo.
 *
 * A log with no rally in it comes back unchanged rather than throwing. The control
 * that calls this is disabled then, and if that ever slips, a no-op is a much
 * better answer courtside than a crash.
 */
fun List<ScoreEvent>.undoLastPoint(): List<ScoreEvent> =
    undoPointAt(count { it is ScoreEvent.PointTo } - 1)

/** An inferred run is a single edit. Never expose a guessed intermediate score. */
internal fun List<ScoreEvent>.undoPointAt(ordinal: Int): List<ScoreEvent> {
    if (ordinal < 0) return this
    val points = filterIsInstance<ScoreEvent.PointTo>()
    val correction = points.getOrNull(ordinal)?.correctionId
    var first = ordinal
    if (correction != null) {
        while (first > 0 && points[first - 1].correctionId == correction) first--
    }
    return dropPointsFrom(first)
}

/**
 * Whether anything that decides the score has been recorded: a rally or a
 * retirement. Moments do not count, so a label tapped before the first rally
 * leaves the opening serve open to switching. Asked by both
 * [MatchScorer.canSwitchFirstServer] and [ScoreLogsRepository.setFirstServer], so
 * the board cannot offer a switch the store then refuses.
 */
internal fun List<ScoreEvent>.hasRallyOrRetirement(): Boolean =
    any { it is ScoreEvent.PointTo || it is ScoreEvent.Retire }

/**
 * Appends the tags and comment for [pointOrdinal]. Named rather than left as a
 * bare list append so that callers never have to know that appending, rather than
 * rewriting, is what keeps the log replayable.
 */
fun List<ScoreEvent>.tagPoint(
    pointOrdinal: Int,
    tags: List<PointTag>,
    comment: String?,
): List<ScoreEvent> = this + ScoreEvent.TagPoint(pointOrdinal, tags, comment)

/**
 * Drops the point at [fromOrdinal] and everything after it, tags and retirement
 * included. This is what "reset game" is built from: fold to find the first
 * ordinal of the current game, then cut there.
 *
 * Moments are kept, wherever they sit: they are not part of the score, and the
 * fold clamps one whose rally was cut to the new last rally.
 *
 * Entries below the cut are untouched, so every surviving tag still names the
 * point it named before - no renumbering, and therefore no way for a tag to slide
 * onto a neighbouring rally.
 */
fun List<ScoreEvent>.dropPointsFrom(fromOrdinal: Int): List<ScoreEvent> {
    val kept = ArrayList<ScoreEvent>(size)
    var ordinal = 0
    for (event in this) {
        when (event) {
            is ScoreEvent.PointTo -> {
                if (ordinal < fromOrdinal) kept += event
                ordinal += 1
            }
            is ScoreEvent.TagPoint -> if (event.pointOrdinal < fromOrdinal) kept += event
            is ScoreEvent.Retire -> Unit
            // Not part of the score, so no cut takes it. The fold clamps its anchor.
            is ScoreEvent.Moment -> kept += event
        }
    }
    return kept
}
