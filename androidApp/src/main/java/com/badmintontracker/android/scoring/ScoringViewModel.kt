package com.badmintontracker.android.scoring

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.badmintontracker.shared.model.AnnotationLabel
import com.badmintontracker.shared.players.MatchPlayers
import com.badmintontracker.shared.players.Player
import com.badmintontracker.shared.players.PlayersRepository
import com.badmintontracker.shared.players.matchPlayersProblem
import com.badmintontracker.shared.repo.AnnotationLabelsRepository
import com.badmintontracker.shared.scoring.BoardNotice
import com.badmintontracker.shared.scoring.BoardTarget
import com.badmintontracker.shared.scoring.MatchFormat
import com.badmintontracker.shared.scoring.MatchScorer
import com.badmintontracker.shared.scoring.MatchState
import com.badmintontracker.shared.scoring.MomentDraft
import com.badmintontracker.shared.scoring.PointTag
import com.badmintontracker.shared.scoring.ScoreLog
import com.badmintontracker.shared.scoring.ScoreLogsRepository
import com.badmintontracker.shared.scoring.Side
import com.badmintontracker.shared.scoring.actionLabel
import com.badmintontracker.shared.scoring.boardCaption
import com.badmintontracker.shared.scoring.boardTarget
import com.badmintontracker.shared.scoring.noticeMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/**
 * What the courtside surface draws.
 *
 * [pendingTagOrdinal] is the point the tag row is currently pointing at, and it is
 * state rather than a dialog: that is what lets one tap score and a second tap tag
 * without a modal ever appearing between the coach and the next rally.
 */
data class ScoringUiState(
    /** Null when the match is not on this device - deleted elsewhere, or a cold start. */
    val log: ScoreLog? = null,
    val match: MatchState? = null,
    /** The coach's players: a side a profile holds is named from these. See [ScoreLog.sideName]. */
    val players: List<Player> = emptyList(),
    val labels: List<AnnotationLabel> = emptyList(),
    val pendingTagOrdinal: Int? = null,
    val canScore: Boolean = false,
    val canUndo: Boolean = false,
    /** Whether the board offers the score editor. See [MatchScorer.canEditScore]. */
    val canEditScore: Boolean = false,
    /** True until the first point: the window in which the board can hand the opening serve across. */
    val canSwitchFirstServer: Boolean = false,
    /**
     * Whether the account has any labels at all, board-scoped or not. Lets the
     * board tell "you have not made any labels" apart from "none of yours are
     * on the board", which are different problems with different fixes.
     */
    val hasAnyLabels: Boolean = false,
    /** What a chip tap does: tag [pendingTagOrdinal]'s rally, or log a moment. Null with no match. */
    val target: BoardTarget? = null,
    /** The open moment composer. Only ever open while [target] is [BoardTarget.Moments]. */
    val momentDraft: MomentDraft? = null,
    /** The line beside Edit score. See [boardCaption]. */
    val caption: String = "",
    /** Whether the menu offers "Remove last moment". */
    val canRemoveMoment: Boolean = false,
    /**
     * The strip's notice while its action can still do what it says, for example
     * "Moment added: Good shot" with Undo. A new one restarts the timer even when
     * the words match.
     */
    val notice: BoardNotice? = null,
    val noticeMessage: String? = null,
    val noticeAction: String? = null,
)

/**
 * Drives the courtside surface. Every mutation goes through [MatchScorer] rather
 * than touching [ScoreLogsRepository] directly, so this screen and its iOS twin
 * cannot come to disagree about what "undo" or "reset game" means.
 */
class ScoringViewModel(
    scoreLogs: ScoreLogsRepository,
    labels: AnnotationLabelsRepository,
    players: PlayersRepository,
    private val scoreLogId: String,
) : ViewModel() {

    private val scorer = MatchScorer(scoreLogs, scoreLogId)

    // Opens on the last rally, so a board reopened mid-match tags it, as the
    // board would have the moment it was scored.
    private val pending = MutableStateFlow(lastOrdinal())
    private val draft = MutableStateFlow<MomentDraft?>(null)
    private val lastNotice = MutableStateFlow<BoardNotice?>(null)

    /** The rally note being typed, not saved yet. */
    private var note: RallyNote? = null

    private class RallyNote(val ordinal: Int, val text: String)

    /**
     * Eager rather than [SharingStarted.WhileSubscribed], unlike the list screens.
     * A tap has to be recorded whether or not the composition happens to be
     * collecting at that instant, and the store this folds is already in memory, so
     * there is nothing to defer.
     *
     * The initial value is built from the store rather than left blank for the same
     * reason: a blank one would say the match is not on this phone, and the surface
     * would flash that at the coach for a frame on the way in.
     */
    val state = combine(
        combine(scoreLogs.logs.onEach(::forgetVanishedRally), labels.scoreboardLabels, labels.labels, ::Triple),
        players.players, pending, draft, lastNotice,
    ) { (logs, board, all), roster, p, d, n -> build(logs, roster, board, all, p, d, n) }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            build(
                scoreLogs.logs.value, players.players.value, labels.scoreboardLabels.value, labels.labels.value,
                pending.value, draft.value, lastNotice.value,
            ),
        )

    /**
     * A row still pointing at a rally the log no longer has - taken back by a
     * sync, or by an edit on another screen - is cleared as the log arrives, as
     * the iOS model clears it. Masking it in [build] alone would let a later sync
     * that brings rallies back point the row at one that is not the last.
     */
    private fun forgetVanishedRally(logs: List<ScoreLog>) {
        val match = logs.firstOrNull { it.id == scoreLogId }?.state()
        pending.update { ordinal -> ordinal?.takeIf { match != null && boardTarget(match, it) is BoardTarget.Rally } }
    }

    private fun build(
        logs: List<ScoreLog>,
        roster: List<Player>,
        boardLabels: List<AnnotationLabel>,
        allLabels: List<AnnotationLabel>,
        pendingOrdinal: Int?,
        openDraft: MomentDraft?,
        notice: BoardNotice?,
    ): ScoringUiState {
        val log = logs.firstOrNull { it.id == scoreLogId }
        val match = log?.state()
        val target = match?.let { boardTarget(it, pendingOrdinal) }
        val liveDraft = openDraft?.takeIf { target == BoardTarget.Moments }
        // Read against the log rather than cleared by each caller, so a change
        // from anywhere - a rally, a tag, a sync - retires the notice with it.
        val liveNotice = notice?.takeIf { log != null && scorer.isLive(it) }
        return ScoringUiState(
            log = log,
            match = match,
            players = roster,
            labels = boardLabels,
            pendingTagOrdinal = (target as? BoardTarget.Rally)?.ordinal,
            target = target,
            momentDraft = liveDraft,
            caption = if (match != null && target != null) boardCaption(match, target, boardLabels.isNotEmpty(), liveDraft) else "",
            canScore = match?.isOver == false,
            canUndo = (match?.pointCount ?: 0) > 0,
            canEditScore = log != null && scorer.canEditScore(),
            canSwitchFirstServer = log != null && scorer.canSwitchFirstServer(),
            hasAnyLabels = allLabels.isNotEmpty(),
            canRemoveMoment = match?.moments?.isNotEmpty() == true,
            notice = liveNotice,
            noticeMessage = liveNotice?.let { log?.noticeMessage(it, roster) },
            noticeAction = liveNotice?.actionLabel,
        )
    }

    /** One tap. The tag row follows to the rally just played. */
    fun score(side: Side) {
        commitOpenFields()
        scorer.score(side)
        lastNotice.value = null
        pending.value = lastOrdinal()
    }

    /**
     * A chip tap while the row targets moments: a check on the composer's moment
     * while it is open, otherwise a moment of its own.
     */
    fun tapMomentLabel(label: AnnotationLabel) {
        val tag = PointTag(labelName = label.name, labelColor = label.colorKey)
        draft.value?.let { draft.value = it.toggle(tag); return }
        lastNotice.value = BoardNotice.MomentAdded(scorer.logMoment(listOf(tag)) ?: return)
    }

    /** Only while the row targets moments, so a draft never waits behind a rally to resurface later. */
    fun openMomentDraft() {
        val match = scorer.state() ?: return
        if (boardTarget(match, pending.value) != BoardTarget.Moments) return
        if (draft.value == null) draft.value = scorer.openMomentDraft()
    }

    /** Kept here so the draft can be saved by a score tap; the field reads its own copy. */
    fun setMomentDraftText(text: String) {
        draft.value = draft.value?.withText(text)
    }

    fun commitMomentDraft() {
        val open = draft.value ?: return
        draft.value = null
        scorer.commitMomentDraft(open)?.let { lastNotice.value = BoardNotice.MomentAdded(it) }
    }

    fun removeLastMoment() {
        val last = scorer.lastMoment() ?: return
        lastNotice.value = BoardNotice.MomentRemoved(scorer.removeMoment(last.id) ?: return)
    }

    /**
     * Adds [label] to the rally, or takes it off again if it is already there. The
     * row stays open: a rally can be a good shot and a forced error at once, and
     * re-opening the row to say so would cost the coach the next point.
     */
    fun toggleTag(ordinal: Int, label: AnnotationLabel) {
        val point = pointAt(ordinal) ?: return
        val tag = PointTag(labelName = label.name, labelColor = label.colorKey)
        val next =
            if (point.tags.any { it.labelName == tag.labelName }) {
                point.tags.filterNot { it.labelName == tag.labelName }
            } else {
                point.tags + tag
            }
        scorer.tagPoint(ordinal, next, point.comment)
    }

    /** The longer thought, written between rallies or at the interval. */
    fun setComment(ordinal: Int, text: String) {
        val point = pointAt(ordinal) ?: return
        scorer.tagPoint(ordinal, point.tags, text.trim().ifEmpty { null })
    }

    /** Kept here so undo and leaving the app can save it; the field reads its own copy. */
    fun setNoteText(ordinal: Int, text: String) {
        note = RallyNote(ordinal, text)
    }

    /**
     * Saves the note being typed, once, when its field goes away or something is
     * about to change the log under it. Not per keystroke: each save appends to a
     * log that is stored and synced whole. So one that says what the rally already
     * says is not written.
     */
    fun commitNote() {
        val open = note ?: return
        note = null
        if (open.text.trim() != pointAt(open.ordinal)?.comment.orEmpty()) setComment(open.ordinal, open.text)
    }

    /**
     * The app is leaving the screen, and Android may end it there. What is being
     * typed goes into the log now. A composer with nothing in it stays open.
     */
    fun saveDrafts() {
        commitNote()
        if (draft.value?.isEmpty == false) commitMomentDraft()
    }

    private fun commitOpenFields() {
        commitNote()
        commitMomentDraft()
    }

    /**
     * The details editor's save: the name, the format and who played, in the one
     * write to the log. Null once saved, or the sentence for a combination the
     * database would refuse (a profile on a doubles log), with nothing written; the
     * editor says the same sentence live and keeps Save off, so this is the net.
     */
    fun updateDetails(title: String, format: MatchFormat?, players: MatchPlayers): String? {
        state.value.log ?: return null
        matchPlayersProblem(players, format)?.let { return it }
        scorer.updateDetails(title, format, players)
        return null
    }

    fun switchFirstServer() {
        scorer.switchFirstServer()
    }

    /**
     * Takes back the last rally. The tag row goes back to the rally before it, so
     * the board looks exactly as it did the moment that rally was scored.
     */
    fun undo() {
        commitOpenFields()
        lastNotice.value = BoardNotice.RallyUndone(scorer.undo() ?: return)
        pending.value = lastOrdinal()
    }

    /** The strip's action: Redo after an undo, Undo after a moment was added or removed. */
    fun reverseNotice() {
        val notice = lastNotice.value ?: return
        lastNotice.value = null
        scorer.reverse(notice)
        // Redo moves the row onto the rally it put back, so an open field is
        // saved as it would be by a score tap. Saved after the redo, not before:
        // saving changes the log, which would retire the Redo. Undoing a moment
        // leaves the row on moments, and the composer open.
        if (notice is BoardNotice.RallyUndone) {
            commitOpenFields()
            pending.value = lastOrdinal()
        }
    }

    /** The notice timed out. What it reported stands. */
    fun dismissNotice() {
        lastNotice.value = null
    }

    /** A correction has no individual rally to tag. The row can still log moments. */
    fun editScore(home: Int, away: Int, nextServer: Side?) {
        commitOpenFields()
        if (!scorer.editScore(home, away, nextServer)) return
        lastNotice.value = null
        pending.value = lastOrdinal()
    }

    fun resetCurrentGame() {
        commitOpenFields()
        scorer.resetCurrentGame()
        lastNotice.value = null
        pending.value = null
    }

    fun finish() {
        commitOpenFields()
        scorer.finish()
        lastNotice.value = null
        pending.value = null
    }

    /**
     * Read straight through the scorer rather than off [state], because a tap and
     * the tag that follows it can both land before the state flow has emitted once.
     */
    private fun lastOrdinal(): Int? = scorer.state()?.points?.lastOrNull()?.takeIf { it.correctionId == null }?.ordinal

    private fun pointAt(ordinal: Int) =
        scorer.state()?.points?.getOrNull(ordinal)
}
