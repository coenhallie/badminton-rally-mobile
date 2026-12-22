package com.badmintontracker.analysis.player

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.roundToLong

/** Positive IDs are stable. A null anchor denotes a span added by the coach. */
@Serializable
private data class Boundary(val id: Int, val anchor: String?, val start: Double, val end: Double) {
    val window get() = RallyWindow(id, start, end)
}

private val playTimesJson = Json { ignoreUnknownKeys = true }

private fun RallyWindow.anchor() = "${(startSeconds * 1000).roundToLong()}-${(endSeconds * 1000).roundToLong()}"

data class PlayPreview(val encoded: String, val nearDelta: Double?, val farDelta: Double?)

/** Local analytics only. Never rewrite source, replay, end-change or clip timestamps. */
internal class PlayTimes(
    private val base: List<Interval>, private val clock: CourtClock,
    private val switches: List<Double>, private val last: Double, encoded: String,
) {
    private val original = base.associateBy { it.window.index }
    private val applied = mutableMapOf<Int, Boundary>()

    private fun accepts(edit: Boundary): Boolean {
        val w = edit.window
        if (edit.id <= 0 || !w.isBounded || w.startSeconds < 0 || w.endSeconds > last ||
            clock.frames(w).isEmpty()) return false
        val source = original[edit.id]?.window
        if (source?.anchor() != edit.anchor) return false
        // An existing rally may be extended or trimmed. A disjoint interval is new play.
        if (source != null && !w.overlaps(source)) return false
        if (switches.any { it > w.startSeconds && it <= w.endSeconds }) return false
        // Keep reset safe, even after more than one neighbouring rally has been edited.
        return base.none { it.window.index != edit.id && w.overlaps(it.window) } &&
            applied.values.none { it.id != edit.id && w.overlaps(it.window) }
    }

    private fun RallyWindow.overlaps(other: RallyWindow) =
        startSeconds <= other.endSeconds && other.startSeconds <= endSeconds

    init {
        if (encoded.isNotBlank()) {
            val saved = runCatching { playTimesJson.decodeFromString<List<Boundary>>(encoded) }.getOrDefault(emptyList())
            for (item in saved) if (accepts(item)) applied[item.id] = item
        }
    }

    val count get() = applied.size
    fun edited(index: Int) = index in applied
    fun added(index: Int) = index !in original && edited(index)
    private fun resolve(edits: Map<Int, Boundary>) = if (edits.isEmpty()) base else
        (base.filterNot { it.window.index in edits } + edits.values.map { Interval(it.window,false) })
            .sortedBy { it.window.startSeconds }

    val intervals = resolve(applied)

    /** ID zero requests a new window. A reset removes only this specific override. */
    fun preview(
        index: Int, start: Double?, end: Double?,
        delta: (RallyFrames, String) -> PlayPreview,
    ): PlayPreview? {
        val edits = applied.toMutableMap()
        if (start == null || end == null) {
            if (edits.remove(index) == null) return null
        } else {
            if (index != 0 && index !in original && index !in edits) return null
            val id = if (index == 0) (intervals.maxOfOrNull { it.window.index } ?: 0) + 1 else index
            val edit = Boundary(id, original[id]?.window?.anchor(), start, end)
            if (!accepts(edit) || edit == edits[id] || edit.window == original[id]?.window) return null
            edits[id] = edit
        }
        val encoded = if (edits.isEmpty()) "" else Json.encodeToString(edits.values.toList())
        return delta(RallyFrames.timed(resolve(edits).map { it.window }, clock), encoded)
    }
}
