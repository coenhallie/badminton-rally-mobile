package com.badmintontracker.shared.local

import com.badmintontracker.analysis.player.CourtAnalysis
import com.badmintontracker.analysis.player.PlayPreview
import com.badmintontracker.analysis.player.RallyWindow
import com.badmintontracker.analysis.replay.CourtReplay

data class PlayChoice(
    val index: Int, val label: String, val start: String, val end: String, val resetLabel: String?,
)

/** Both clients review a single immutable snapshot and require a preview before saving. */
class PlayReview(
    private val study: CourtAnalysis, private val book: RallyNotebook,
    private val replay: CourtReplay?, canEdit: Boolean,
) {
    private val initial = book.playEdits()
    val unmatched = book.unmatchedCalls(replay)
    private val hasClock = study.lastPlayTime.isFinite() && study.lastPlayTime > 0
    val title = if (canEdit && hasClock) "Review play times and calls" else "Review saved calls"
    val explanation = if (!hasClock) "Timing is unavailable for this recording." else
        "Enter seconds from the original recording, up to ${playSeconds(study.lastPlayTime)} s. " +
        "Changes apply to rally analysis on this device. Clips, replay, notes and the whole-match map stay unchanged."
    val choices = if (!canEdit || !hasClock) emptyList() else buildList {
        add(PlayChoice(0, "Add missed play", "", "", null))
        for (w in study.windows) {
            val start = playSeconds(w.startSeconds)
            val end = playSeconds(w.endSeconds)
            val reset = when {
                study.added(w.index) -> "Remove added play"
                study.edited(w.index) -> "Restore original times"
                else -> null
            }
            val suffix = if (reset != null) " · Edited" else ""
            add(PlayChoice(w.index, "Rally ${w.index} · $start–$end s$suffix", start, end, reset))
        }
    }

    // Keep sub-millisecond source precision when only the other endpoint changed.
    private fun parse(text: String, original: Double?): Double? {
        val value = text.trim().replace(',', '.')
        if (original != null && value == playSeconds(original)) return original
        return value.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    fun preview(index: Int, start: String, end: String, reset: Boolean): PlayPreview? {
        if (choices.none { it.index == index }) return null
        if (reset) return study.resetPlay(index)
        val w: RallyWindow? = study.windows.singleOrNull { it.index == index }
        return study.previewPlay(index, parse(start,w?.startSeconds) ?: return null, parse(end,w?.endSeconds) ?: return null)
    }

    fun applyPreview(preview: PlayPreview): Boolean =
        choices.isNotEmpty() && initial == book.playEdits() && book.savePlayEdits(preview.encoded)

    fun move(from: String, to: String) = replay != null && book.moveCall(from,to,replay)
}
