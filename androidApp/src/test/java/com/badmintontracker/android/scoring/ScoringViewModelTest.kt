package com.badmintontracker.android.scoring

import com.badmintontracker.android.testing.FakeAnnotationLabelsRepository
import com.badmintontracker.android.testing.FakePlayersRepository
import com.badmintontracker.shared.model.AnnotationLabel
import com.badmintontracker.shared.model.LabelUsage
import com.badmintontracker.shared.players.MatchPlayers
import com.badmintontracker.shared.players.Player
import com.badmintontracker.shared.players.PlayersCopy
import com.badmintontracker.shared.scoring.BoardTarget
import com.badmintontracker.shared.scoring.MatchFormat
import com.badmintontracker.shared.scoring.MatchSetup
import com.badmintontracker.shared.scoring.ScoreEvent
import com.badmintontracker.shared.scoring.ScoreLogStatus
import com.badmintontracker.shared.scoring.ScoreLogsRepository
import com.badmintontracker.shared.scoring.ScoringRules
import com.badmintontracker.shared.scoring.Side
import com.badmintontracker.shared.scoring.SideScore
import com.russhwolf.settings.MapSettings
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.Instant
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/**
 * The courtside surface's behaviour, minus the pixels.
 *
 * iOS mirrors this list name for name in `ScoringModelTests`. If the two lists
 * diverge, the two surfaces have diverged.
 */
class ScoringViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest fun setMain() = Dispatchers.setMain(dispatcher)
    @AfterTest  fun resetMain() = Dispatchers.resetMain()

    private val t0 = Instant.parse("2026-08-27T18:00:00Z")

    private val goodShot = AnnotationLabel(
        id = "l1", name = "Good shot", colorKey = "green", createdAt = t0,
    )
    private val forcedError = AnnotationLabel(
        id = "l2", name = "Forced error", colorKey = "amber", createdAt = t0,
    )
    private val footwork = AnnotationLabel(
        id = "l3", name = "Footwork", colorKey = "teal", createdAt = t0,
        usage = LabelUsage.CLIPS.key,
    )
    private val serve = AnnotationLabel(
        id = "l4", name = "Serve", colorKey = "blue", createdAt = t0,
        usage = LabelUsage.SCOREBOARD.key,
    )

    private fun repo() = ScoreLogsRepository(MapSettings(), now = { t0 }, ownerId = { "owner-1" })

    /** The view model plus the store and the match id behind it. */
    private fun fixture(
        repo: ScoreLogsRepository = repo(),
        labels: List<AnnotationLabel> = listOf(goodShot, forcedError),
        players: FakePlayersRepository = FakePlayersRepository(),
    ): Triple<ScoreLogsRepository, String, ScoringViewModel> {
        val log = repo.create(
            title = "Thu League",
            rules = ScoringRules.BWF_21,
            setup = MatchSetup(firstServer = Side.HOME),
        )
        return Triple(repo, log.id, ScoringViewModel(repo, FakeAnnotationLabelsRepository(labels), players, log.id))
    }

    @Test
    fun the_opening_serve_can_be_switched_until_the_first_point() = runTest(dispatcher) {
        // The form no longer asks who won the toss, so this is the only place the
        // coach can say it was the other side.
        val (_, _, vm) = fixture()
        advanceUntilIdle()
        vm.state.value.canSwitchFirstServer shouldBe true

        vm.switchFirstServer()
        advanceUntilIdle()
        vm.state.value.match?.server shouldBe Side.AWAY

        vm.score(Side.HOME)
        advanceUntilIdle()
        vm.state.value.canSwitchFirstServer shouldBe false
    }

    @Test
    fun scoring_a_point_opens_the_tag_row_for_that_point() = runTest(dispatcher) {
        // The whole interaction. The row is already on screen when the coach looks
        // down, so the second tap costs him nothing.
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        advanceUntilIdle()
        vm.state.value.pendingTagOrdinal shouldBe 0
        vm.state.value.match?.currentGame shouldBe SideScore(home = 1, away = 0)
    }

    @Test
    fun scoring_the_next_point_moves_the_tag_row_to_it() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.toggleTag(0, goodShot)
        vm.score(Side.AWAY)
        advanceUntilIdle()
        vm.state.value.pendingTagOrdinal shouldBe 1
        // And the rally that was already tagged keeps its tag.
        vm.state.value.match!!.points[0].tags.map { it.labelName } shouldBe listOf("Good shot")
    }

    @Test
    fun tagging_does_not_close_the_row() = runTest(dispatcher) {
        // A rally can be two things at once, and re-opening the row to say so would
        // cost the coach the next point.
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.toggleTag(0, forcedError)
        advanceUntilIdle()
        vm.state.value.pendingTagOrdinal shouldBe 0
        vm.toggleTag(0, goodShot)
        advanceUntilIdle()
        vm.state.value.match!!.points[0].tags.map { it.labelName } shouldBe
            listOf("Forced error", "Good shot")
    }

    @Test
    fun toggling_the_same_label_twice_removes_it() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.toggleTag(0, goodShot)
        vm.toggleTag(0, goodShot)
        advanceUntilIdle()
        vm.state.value.match!!.points[0].tags.shouldBeEmpty()
        // Undoing a mis-tap must not touch the score.
        vm.state.value.match!!.currentGame shouldBe SideScore(home = 1, away = 0)
    }

    @Test
    fun a_tag_snapshots_the_labels_name_and_colour() = runTest(dispatcher) {
        // Not the label id. Renaming "Forced error" next month must not rewrite
        // what the coach recorded tonight.
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.toggleTag(0, forcedError)
        advanceUntilIdle()
        val tag = vm.state.value.match!!.points[0].tags.single()
        tag.labelName shouldBe "Forced error"
        tag.labelColor shouldBe "amber"
    }

    @Test
    fun the_board_offers_only_labels_scoped_to_it() = runTest(dispatcher) {
        // The whole point of the scope: a label made for reviewing clips does
        // not take up room on a board being tapped every rally, and a label
        // scoped to the board specifically (not just `both`) still shows up.
        val (_, _, vm) = fixture(labels = listOf(goodShot, forcedError, footwork, serve))
        advanceUntilIdle()

        vm.state.value.labels.map { it.id } shouldBe listOf("l1", "l2", "l4")
    }

    @Test
    fun hasAnyLabels_is_true_even_when_none_of_them_are_scoped_to_the_board() = runTest(dispatcher) {
        // The account is not empty - it has one clips-only label. The board must
        // say "none of yours are on the board", not "you have not made any
        // labels", and those are different messages for different problems.
        val (_, _, vm) = fixture(labels = listOf(footwork))
        advanceUntilIdle()

        vm.state.value.labels.shouldBeEmpty()
        vm.state.value.hasAnyLabels shouldBe true
    }

    @Test
    fun the_palette_is_whatever_was_cached_offline() = runTest(dispatcher) {
        // A sports hall has no signal, and AnnotationLabelsRepository already caches
        // per owner. The surface reads that cache and never refreshes on entry.
        val labels = FakeAnnotationLabelsRepository(listOf(goodShot, forcedError))
        val repo = repo()
        val log = repo.create(
            "Thu League",
            ScoringRules.BWF_21, MatchSetup(firstServer = Side.HOME),
        )
        val vm = ScoringViewModel(repo, labels, FakePlayersRepository(), log.id)
        advanceUntilIdle()
        vm.state.value.labels.map { it.name } shouldBe listOf("Good shot", "Forced error")
        labels.refreshCount shouldBe 0
    }

    @Test
    fun undo_clears_a_tag_row_pointing_at_a_point_that_no_longer_exists() = runTest(dispatcher) {
        // Otherwise the next label lands on a rally that was taken back.
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.undo()
        advanceUntilIdle()
        vm.state.value.pendingTagOrdinal.shouldBeNull()
        vm.state.value.match!!.points.shouldBeEmpty()
        vm.state.value.canUndo shouldBe false
    }

    @Test
    fun undo_takes_back_a_tagged_rally_in_one_tap() = runTest(dispatcher) {
        // The complaint this answers: with the rally tagged twice, the old undo
        // needed three taps, and the first two left the score exactly as it was.
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.score(Side.AWAY)
        vm.toggleTag(1, goodShot)
        vm.toggleTag(1, forcedError)
        vm.undo()
        advanceUntilIdle()
        vm.state.value.match!!.currentGame shouldBe SideScore(home = 1, away = 0)
    }

    @Test
    fun undo_puts_the_tag_row_back_on_the_rally_before() = runTest(dispatcher) {
        // The board goes back to exactly how it looked after that rally, so the
        // next undo, and the chips, are about the rally the caption names.
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.toggleTag(0, goodShot)
        vm.score(Side.AWAY)
        vm.undo()
        advanceUntilIdle()
        vm.state.value.pendingTagOrdinal shouldBe 0
        vm.state.value.match!!.points[0].tags.map { it.labelName } shouldBe listOf("Good shot")
    }

    @Test
    fun a_profile_side_is_named_by_the_player_and_follows_a_rename() = runTest(dispatcher) {
        // The board, its strip and the score editor name a side through the
        // state's players, so the side a profile holds never reads "Home".
        val marco = Player("p-marco", "owner-1", "Marco", null, t0, t0)
        val players = FakePlayersRepository(listOf(marco))
        val (repo, id, vm) = fixture(players = players)
        repo.updateDetails(id, "Thu League", null, MatchPlayers("p-marco", null, emptyList(), listOf("Li")))
        vm.score(Side.HOME)
        vm.undo()
        advanceUntilIdle()
        vm.state.value.players shouldBe listOf(marco)
        vm.state.value.noticeMessage shouldBe "Point to Marco undone"

        players.rename("p-marco", "Marco Rossi")
        advanceUntilIdle()
        vm.state.value.noticeMessage shouldBe "Point to Marco Rossi undone"
    }

    @Test
    fun the_details_editor_saves_who_played_onto_the_log() = runTest(dispatcher) {
        val (repo, id, vm) = fixture()
        advanceUntilIdle()

        vm.updateDetails("Club final", MatchFormat.SINGLES, MatchPlayers("p-marco", null, emptyList(), listOf("Li"))) shouldBe null

        repo.get(id)!!.title shouldBe "Club final"
        repo.get(id)!!.homePlayerId shouldBe "p-marco"
        repo.get(id)!!.awayPlayers shouldBe listOf("Li")
    }

    @Test
    fun a_profile_on_a_doubles_match_is_refused_and_nothing_is_written() = runTest(dispatcher) {
        val (repo, id, vm) = fixture()
        advanceUntilIdle()

        vm.updateDetails("Club final", MatchFormat.DOUBLES, MatchPlayers("p-marco", null, emptyList(), emptyList())) shouldBe
            PlayersCopy.DOUBLES_NOTE

        repo.get(id)!!.title shouldBe "Thu League"
        repo.get(id)!!.format.shouldBeNull()
        repo.get(id)!!.homePlayerId.shouldBeNull()
    }

    @Test
    fun undo_announces_what_it_took_back_and_offers_redo() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.score(Side.AWAY)
        vm.toggleTag(0, forcedError)
        vm.undo()
        advanceUntilIdle()
        vm.state.value.noticeMessage shouldBe "Point to Away undone"
        vm.reverseNotice()
        advanceUntilIdle()
        vm.state.value.noticeMessage.shouldBeNull()
        vm.state.value.pendingTagOrdinal shouldBe 0
        val point = vm.state.value.match!!.points.single()
        point.wonBy shouldBe Side.AWAY
        point.tags.map { it.labelName } shouldBe listOf("Forced error")
    }

    @Test
    fun the_next_rally_retires_the_redo() = runTest(dispatcher) {
        // Redo after another rally would put the old log back over that rally.
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.undo()
        vm.score(Side.AWAY)
        advanceUntilIdle()
        vm.state.value.noticeMessage.shouldBeNull()
        vm.reverseNotice()
        advanceUntilIdle()
        vm.state.value.match!!.points.map { it.wonBy } shouldBe listOf(Side.AWAY)
    }

    @Test
    fun a_change_made_elsewhere_retires_the_redo_too() = runTest(dispatcher) {
        // A sync, or the match page, can change the log under the board.
        val (repo, id, vm) = fixture()
        vm.score(Side.HOME)
        vm.score(Side.HOME)
        vm.undo()
        advanceUntilIdle()
        vm.state.value.noticeMessage shouldBe "Point to Home undone"
        repo.replaceEvents(id, emptyList())
        advanceUntilIdle()
        vm.state.value.noticeMessage.shouldBeNull()
    }

    @Test
    fun the_undo_notice_can_be_dismissed() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.undo()
        vm.dismissNotice()
        advanceUntilIdle()
        vm.state.value.noticeMessage.shouldBeNull()
    }

    @Test
    fun editing_the_score_saves_it_and_leaves_tags_on_moments() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.editScore(home = 3, away = 2, nextServer = Side.AWAY)
        advanceUntilIdle()
        vm.state.value.match!!.currentGame shouldBe SideScore(home = 3, away = 2)
        vm.state.value.match!!.server shouldBe Side.AWAY
        vm.state.value.pendingTagOrdinal.shouldBeNull()
        vm.state.value.target shouldBe BoardTarget.Moments
    }

    @Test
    fun an_edit_retires_a_pending_redo() = runTest(dispatcher) {
        // Putting the old log back after an edit would erase the edit.
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.score(Side.HOME)
        vm.undo()
        vm.editScore(home = 4, away = 0, nextServer = null)
        advanceUntilIdle()
        vm.state.value.noticeMessage.shouldBeNull()
    }

    @Test
    fun a_score_that_cannot_be_reached_is_not_saved() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.editScore(home = 30, away = 2, nextServer = null)
        advanceUntilIdle()
        vm.state.value.match!!.currentGame shouldBe SideScore(home = 1, away = 0)
        vm.state.value.pendingTagOrdinal shouldBe 0
    }

    @Test
    fun finishing_ends_the_match_and_closes_the_row() = runTest(dispatcher) {
        val (repo, id, vm) = fixture()
        vm.score(Side.HOME)
        vm.finish()
        advanceUntilIdle()
        repo.get(id)!!.status shouldBe ScoreLogStatus.UNBOUND
        vm.state.value.pendingTagOrdinal.shouldBeNull()
    }

    @Test
    fun a_deleted_match_leaves_the_screen_inert_rather_than_crashing() = runTest(dispatcher) {
        // Reachable: the match was swiped away in the list on another screen while
        // this one was still open.
        val (repo, id, vm) = fixture()
        repo.removeLocally(id)
        advanceUntilIdle()
        vm.state.value.match.shouldBeNull()
        vm.state.value.canScore shouldBe false
        vm.score(Side.HOME)
        vm.toggleTag(0, goodShot)
        vm.finish()
        advanceUntilIdle()
        vm.state.value.match.shouldBeNull()
    }

    @Test
    fun resetting_the_current_game_leaves_finished_games_alone() = runTest(dispatcher) {
        // The coach mis-scored the third game, not the first two.
        val repo = repo()
        val log = repo.create(
            "Thu League",
            ScoringRules(pointsToWin = 2, winBy = 1, cap = null, gamesToWin = 2,
                intervalAt = null, changeEndsAt = null),
            MatchSetup(firstServer = Side.HOME),
        )
        val vm = ScoringViewModel(repo, FakeAnnotationLabelsRepository(listOf(goodShot)), FakePlayersRepository(), log.id)
        vm.score(Side.HOME)
        vm.score(Side.HOME)          // home takes game 1
        vm.score(Side.AWAY)          // one point into game 2
        vm.toggleTag(2, goodShot)
        advanceUntilIdle()
        vm.resetCurrentGame()
        advanceUntilIdle()
        val state = vm.state.value.match!!
        state.gamesWon shouldBe SideScore(home = 1, away = 0)
        state.currentGame shouldBe SideScore.ZERO
        state.points.map { it.ordinal } shouldBe listOf(0, 1)
        vm.state.value.pendingTagOrdinal.shouldBeNull()
    }

    @Test
    fun undo_takes_back_the_last_rally_and_leaves_the_note_on_the_one_before() = runTest(dispatcher) {
        // Undo cuts by rally, so a note on an earlier rally is not what it takes.
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.setComment(0, "net cord")
        vm.score(Side.AWAY)
        advanceUntilIdle()
        vm.undo()
        advanceUntilIdle()
        val points = vm.state.value.match!!.points
        points.map { it.ordinal } shouldBe listOf(0)
        points[0].comment shouldBe "net cord"
    }

    @Test
    fun a_finished_match_stops_taking_taps_but_can_still_be_undone() = runTest(dispatcher) {
        // A match can end on a mis-tap, and that is exactly when undo matters most.
        val repo = repo()
        val log = repo.create(
            "Thu League",
            ScoringRules(pointsToWin = 1, winBy = 1, cap = null, gamesToWin = 1,
                intervalAt = null, changeEndsAt = null),
            MatchSetup(firstServer = Side.HOME),
        )
        val vm = ScoringViewModel(repo, FakeAnnotationLabelsRepository(listOf(goodShot)), FakePlayersRepository(), log.id)
        vm.score(Side.HOME)
        advanceUntilIdle()
        vm.state.value.canScore shouldBe false
        vm.state.value.canUndo shouldBe true
        vm.score(Side.AWAY)
        advanceUntilIdle()
        vm.state.value.match!!.points.map { it.wonBy } shouldBe listOf(Side.HOME)
        vm.undo()
        advanceUntilIdle()
        vm.state.value.canScore shouldBe true
        vm.state.value.match!!.points.shouldBeEmpty()
    }

    @Test
    fun the_board_opens_on_the_last_rally_of_a_match_already_scored() = runTest(dispatcher) {
        val (repo, id, first) = fixture()
        first.score(Side.HOME); first.score(Side.AWAY)
        advanceUntilIdle()
        val reopened = ScoringViewModel(repo, FakeAnnotationLabelsRepository(listOf(goodShot)), FakePlayersRepository(), id)
        advanceUntilIdle()
        reopened.state.value.pendingTagOrdinal shouldBe 1
        reopened.state.value.target shouldBe BoardTarget.Rally(1)
    }

    @Test
    fun at_nil_all_a_label_logs_a_moment_of_its_own_per_tap() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        advanceUntilIdle()
        vm.state.value.target shouldBe BoardTarget.Moments
        vm.state.value.caption shouldBe "Tap a side to score, or a label to log a moment"
        vm.tapMomentLabel(goodShot)
        vm.tapMomentLabel(goodShot)
        advanceUntilIdle()
        vm.state.value.match!!.moments.size shouldBe 2
        vm.state.value.match!!.points.shouldBeEmpty()
        vm.state.value.noticeMessage shouldBe "Moment added: Good shot"
        vm.state.value.noticeAction shouldBe "Undo"
        vm.state.value.caption shouldBe "2 moments logged"
        vm.state.value.canSwitchFirstServer shouldBe true
    }

    @Test
    fun undo_in_the_strip_takes_the_moment_back() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.tapMomentLabel(goodShot)
        advanceUntilIdle()
        vm.reverseNotice()
        advanceUntilIdle()
        vm.state.value.match!!.moments.shouldBeEmpty()
        vm.state.value.noticeMessage.shouldBeNull()
    }

    @Test
    fun the_composer_collects_labels_and_text_into_one_moment() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.openMomentDraft()
        vm.tapMomentLabel(goodShot)
        vm.tapMomentLabel(forcedError)
        vm.tapMomentLabel(goodShot)
        vm.setMomentDraftText("late on the lift")
        advanceUntilIdle()
        vm.state.value.caption shouldBe "New moment: Forced error"
        vm.state.value.match!!.moments.shouldBeEmpty()
        vm.commitMomentDraft()
        advanceUntilIdle()
        val m = vm.state.value.match!!.moments.single()
        m.tags.map { it.labelName } shouldBe listOf("Forced error")
        m.comment shouldBe "late on the lift"
        vm.state.value.momentDraft.shouldBeNull()
        vm.state.value.noticeMessage shouldBe "Moment added: Forced error"
    }

    @Test
    fun scoring_with_the_composer_open_saves_it_first_and_closes_it() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.openMomentDraft()
        vm.setMomentDraftText("tight")
        vm.score(Side.HOME)
        advanceUntilIdle()
        vm.state.value.momentDraft.shouldBeNull()
        vm.state.value.match!!.moments.single().afterPoints shouldBe 0
        vm.state.value.target shouldBe BoardTarget.Rally(0)
    }

    @Test
    fun undoing_the_only_rally_points_the_row_back_at_moments() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.tapMomentLabel(goodShot)
        vm.score(Side.HOME)
        advanceUntilIdle()
        vm.state.value.canSwitchFirstServer shouldBe false
        vm.undo()
        advanceUntilIdle()
        vm.state.value.target shouldBe BoardTarget.Moments
        vm.state.value.canSwitchFirstServer shouldBe true
        vm.state.value.match!!.moments.size shouldBe 1
    }

    @Test
    fun remove_last_moment_offers_it_back() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        advanceUntilIdle()
        vm.state.value.canRemoveMoment shouldBe false
        vm.tapMomentLabel(goodShot)
        advanceUntilIdle()
        vm.state.value.canRemoveMoment shouldBe true
        vm.removeLastMoment()
        advanceUntilIdle()
        vm.state.value.match!!.moments.shouldBeEmpty()
        vm.state.value.noticeMessage shouldBe "Moment removed: Good shot"
        vm.reverseNotice()
        advanceUntilIdle()
        vm.state.value.match!!.moments.size shouldBe 1
    }

    @Test
    fun after_finish_a_label_logs_a_moment() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.finish()
        advanceUntilIdle()
        vm.state.value.target shouldBe BoardTarget.Moments
        vm.tapMomentLabel(goodShot)
        advanceUntilIdle()
        vm.state.value.match!!.moments.single().afterPoints shouldBe 1
    }

    @Test
    fun redo_still_works_with_the_composer_open() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.undo()
        advanceUntilIdle()
        vm.state.value.target shouldBe BoardTarget.Moments
        vm.openMomentDraft()
        vm.tapMomentLabel(goodShot)
        vm.reverseNotice()
        advanceUntilIdle()
        vm.state.value.match!!.pointCount shouldBe 1
        vm.state.value.match!!.moments.single().afterPoints shouldBe 0
    }

    @Test
    fun removing_the_last_moment_leaves_the_composer_open() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.tapMomentLabel(goodShot)
        vm.openMomentDraft()
        vm.removeLastMoment()
        advanceUntilIdle()
        vm.state.value.match!!.moments.shouldBeEmpty()
        vm.state.value.momentDraft.shouldNotBeNull()
    }

    @Test
    fun the_composer_does_not_open_on_a_rally() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.openMomentDraft()
        advanceUntilIdle()
        vm.state.value.momentDraft.shouldBeNull()
    }

    @Test
    fun the_serve_switch_takes_effect_after_a_moment() = runTest(dispatcher) {
        // A label tapped before the first rally says nothing about who serves, so
        // SERVE must still hand it across, not just still be offered.
        val (repo, id, vm) = fixture()
        vm.tapMomentLabel(goodShot)
        vm.switchFirstServer()
        advanceUntilIdle()
        repo.get(id)!!.setup.firstServer shouldBe Side.AWAY
        vm.state.value.match?.server shouldBe Side.AWAY
    }

    @Test
    fun undoing_a_moment_in_the_strip_leaves_the_composer_open() = runTest(dispatcher) {
        // Only Redo moves the row onto a rally. Taking a moment back leaves it on
        // moments, so the note being written stays where it is.
        val (_, _, vm) = fixture()
        vm.tapMomentLabel(goodShot)
        vm.openMomentDraft()
        vm.setMomentDraftText("half written")
        vm.reverseNotice()
        advanceUntilIdle()
        vm.state.value.match!!.moments.shouldBeEmpty()
        vm.state.value.momentDraft?.text shouldBe "half written"
    }

    @Test
    fun a_row_on_a_rally_a_sync_took_away_does_not_come_back_on_it() = runTest(dispatcher) {
        // A sync takes both rallies away, then another brings four back. The row
        // must not wake up on rally 2 of 4: it targets moments until a tap moves it.
        val (repo, id, vm) = fixture()
        vm.score(Side.HOME); vm.score(Side.AWAY)
        advanceUntilIdle()
        vm.state.value.target shouldBe BoardTarget.Rally(1)
        repo.replaceEvents(id, emptyList())
        advanceUntilIdle()
        vm.state.value.target shouldBe BoardTarget.Moments
        repo.replaceEvents(id, List(4) { ScoreEvent.PointTo(Side.HOME) })
        advanceUntilIdle()
        vm.state.value.target shouldBe BoardTarget.Moments
        vm.state.value.pendingTagOrdinal.shouldBeNull()
    }

    @Test
    fun undo_with_the_composer_open_saves_it_first() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.openMomentDraft()
        vm.setMomentDraftText("tight")
        vm.undo()
        advanceUntilIdle()
        vm.state.value.momentDraft.shouldBeNull()
        vm.state.value.match!!.moments.single().comment shouldBe "tight"
    }

    @Test
    fun editing_the_score_with_the_composer_open_saves_it_first() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.openMomentDraft()
        vm.setMomentDraftText("tight")
        vm.editScore(2, 0, null)
        advanceUntilIdle()
        vm.state.value.momentDraft.shouldBeNull()
        vm.state.value.match!!.moments.single().afterPoints shouldBe 0
        vm.state.value.match!!.pointCount shouldBe 2
    }

    @Test
    fun resetting_the_game_with_the_composer_open_saves_it_first() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.openMomentDraft()
        vm.setMomentDraftText("tight")
        vm.resetCurrentGame()
        advanceUntilIdle()
        vm.state.value.momentDraft.shouldBeNull()
        vm.state.value.match!!.moments.single().comment shouldBe "tight"
    }

    @Test
    fun finishing_with_the_composer_open_saves_it_first() = runTest(dispatcher) {
        val (repo, id, vm) = fixture()
        vm.openMomentDraft()
        vm.setMomentDraftText("tight")
        vm.finish()
        advanceUntilIdle()
        vm.state.value.momentDraft.shouldBeNull()
        vm.state.value.match!!.moments.single().comment shouldBe "tight"
        repo.get(id)!!.status shouldBe ScoreLogStatus.UNBOUND
    }

    @Test
    fun leaving_the_app_saves_the_note_being_typed() = runTest(dispatcher) {
        // Android can end the process in the background, and does it without a word.
        val (repo, id, vm) = fixture()
        vm.score(Side.HOME)
        vm.setNoteText(0, "net cord ")
        vm.saveDrafts()
        repo.get(id)!!.state().points[0].comment shouldBe "net cord"
    }

    @Test
    fun a_note_continued_after_coming_back_is_saved_again() = runTest(dispatcher) {
        val (repo, id, vm) = fixture()
        vm.score(Side.HOME)
        vm.setNoteText(0, "net cord")
        vm.saveDrafts()
        vm.setNoteText(0, "net cord, lucky")
        vm.commitNote()
        repo.get(id)!!.state().points[0].comment shouldBe "net cord, lucky"
    }

    @Test
    fun a_note_that_ends_as_it_was_adds_nothing_to_the_log() = runTest(dispatcher) {
        val (repo, id, vm) = fixture()
        vm.score(Side.HOME)
        vm.setNoteText(0, "net cord")
        vm.commitNote()
        val events = repo.get(id)!!.events
        vm.setNoteText(0, "net cord")
        vm.saveDrafts()
        repo.get(id)!!.events shouldBe events
        repo.get(id)!!.state().points[0].comment shouldBe "net cord"
    }

    @Test
    fun leaving_the_app_saves_the_moment_being_written() = runTest(dispatcher) {
        val (repo, id, vm) = fixture()
        vm.openMomentDraft()
        vm.setMomentDraftText("tight")
        vm.saveDrafts()
        repo.get(id)!!.state().moments.single().comment shouldBe "tight"
    }

    @Test
    fun leaving_the_app_leaves_an_empty_composer_open() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.openMomentDraft()
        vm.saveDrafts()
        advanceUntilIdle()
        vm.state.value.momentDraft.shouldNotBeNull()
        vm.state.value.match!!.moments.shouldBeEmpty()
    }

    @Test
    fun a_rally_undone_with_its_note_open_comes_back_with_the_note() = runTest(dispatcher) {
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        advanceUntilIdle()
        vm.setNoteText(0, "net cord")
        vm.undo()
        vm.commitNote()   // the field going away with its rally
        vm.reverseNotice()
        advanceUntilIdle()
        vm.state.value.match!!.points.single().comment shouldBe "net cord"
    }

    @Test
    fun redo_still_works_with_a_note_open_on_the_rally_before() = runTest(dispatcher) {
        // Saving the note changes the log, which would retire the Redo.
        val (_, _, vm) = fixture()
        vm.score(Side.HOME)
        vm.score(Side.AWAY)
        vm.undo()
        vm.setNoteText(0, "net cord")
        vm.reverseNotice()
        advanceUntilIdle()
        val points = vm.state.value.match!!.points
        points.size shouldBe 2
        points[0].comment shouldBe "net cord"
    }
}
