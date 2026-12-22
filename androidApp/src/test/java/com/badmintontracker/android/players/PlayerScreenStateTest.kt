package com.badmintontracker.android.players

import com.badmintontracker.android.cliplist.listedMatches
import com.badmintontracker.shared.exercises.DrillEffort
import com.badmintontracker.shared.exercises.DrillSessionLog
import com.badmintontracker.shared.localvideo.AnalyzeStage
import com.badmintontracker.shared.localvideo.LocalVideoEntry
import com.badmintontracker.shared.matchlist.MatchList
import com.badmintontracker.shared.matchlist.MatchListInput
import com.badmintontracker.shared.matchlist.buildMatchList
import com.badmintontracker.shared.model.MatchMetadata
import com.badmintontracker.shared.model.RallyClip
import com.badmintontracker.shared.players.Player
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Instant

/** What the player page works out outside its composables. */
class PlayerScreenStateTest {

    private val me = "user-me"
    private val at = Instant.parse("2026-10-28T10:00:00Z")
    private val later = Instant.parse("2026-10-29T10:00:00Z")

    private fun entry(id: String, homePlayerId: String?, addedAt: Instant = at) = LocalVideoEntry(
        id = id, uri = "content://x/$id", displayName = "$id.mp4",
        durationMs = 48_000, sizeBytes = 10, addedAtEpochMs = addedAt.toEpochMilliseconds(),
        stage = AnalyzeStage.LOCAL, homePlayerId = homePlayerId,
    )

    private fun player(id: String, name: String) = Player(
        id = id,
        ownerId = me,
        name = name,
        racketArm = null,
        createdAt = at,
        updatedAt = at,
    )

    private fun drillLog(id: String, playerId: String?, atMs: Long) = DrillSessionLog(
        id = id,
        exerciseId = "base-mark-6-corner-shadow",
        playerId = playerId,
        completedAtEpochMs = atMs,
        setsCompleted = 3,
        setsTarget = 3,
        durationSeconds = 180,
        effort = DrillEffort.SOLID,
    )

    /** A match someone else shared with this coach, its video naming Marco's id all the same. */
    private fun sharedClip() = RallyClip(
        id = "shared-1", videoId = "shared", ownerId = "user-other", rallyIndex = 1,
        startTimestamp = 0f, endTimestamp = 1f, durationSeconds = 1f,
        clipStoragePath = "clips/shared/1.mp4", thumbnailStoragePath = null,
        title = null, annotationCount = 0, createdAt = at,
    )

    private fun list(): MatchList = buildMatchList(
        MatchListInput(
            clips = listOf(sharedClip()), currentUserId = me, sharerByVideoId = mapOf("shared" to "Ana"),
            metadataByVideoId = mapOf("shared" to MatchMetadata("shared", homePlayerId = "p-marco")),
            scoreLogs = emptyList(),
            localEntries = listOf(
                entry("marcos-old", "p-marco", addedAt = at),
                entry("marcos-new", "p-marco", addedAt = later),
                entry("someone-elses", "p-li"),
            ),
            cloudProgress = emptyMap(), deviceRuns = emptyMap(),
            storedTrackIds = emptySet(), storedSkeletonIds = emptySet(), deviceClipCounts = emptyMap(),
            localNoteCounts = emptyMap(), players = emptyList(),
        ),
    )

    @Test
    fun all_matches_lists_everything() {
        val full = list()
        full.shared shouldHaveSize 1

        listedMatches(full, playerId = null) shouldBe full
    }

    @Test
    fun a_players_list_is_their_matches_and_nothing_shared() {
        val listed = listedMatches(list(), playerId = "p-marco")

        listed.mine.map { it.entryId } shouldContainExactly listOf("marcos-new", "marcos-old")
        listed.shared.shouldBeEmpty()
    }

    @Test
    fun a_player_on_the_list_is_not_gone() {
        playerPageGone(present = true, wasPresent = true, loaded = true) shouldBe false
    }

    @Test
    fun a_player_who_leaves_the_list_is_gone() {
        // Deleted from this page, or on another device and dropped by a refresh.
        playerPageGone(present = false, wasPresent = true, loaded = false) shouldBe true
    }

    @Test
    fun a_player_not_listed_yet_is_not_gone_until_the_list_has_loaded() {
        // A page restored before the players' first refresh lands.
        playerPageGone(present = false, wasPresent = false, loaded = false) shouldBe false
        playerPageGone(present = false, wasPresent = false, loaded = true) shouldBe true
    }

    @Test
    fun courtside_player_tabs_open_on_matches_first() {
        TAB_MATCHES shouldBe 0
        TAB_PROFILE shouldBe 1
        TAB_DRILLS shouldBe 2
    }

    @Test
    fun filter_players_matches_case_insensitively_and_trims() {
        val roster = listOf(
            player("p-1", "Marco Silva"),
            player("p-2", "Li Wei"),
            player("p-3", "Ana Maria"),
        )

        filterPlayers(roster, "") shouldContainExactly roster
        filterPlayers(roster, "   ") shouldContainExactly roster
        filterPlayers(roster, "  mar ") shouldContainExactly listOf(roster[0], roster[2])
        filterPlayers(roster, "WEI") shouldContainExactly listOf(roster[1])
        filterPlayers(roster, "Viktor").shouldBeEmpty()
    }

    @Test
    fun player_activity_sorts_player_matches_and_drills_most_recent_first() {
        val logs = listOf(
            drillLog("d-old", "p-marco", atMs = 1_000L),
            drillLog("d-other", "p-li", atMs = 9_000L),
            drillLog("d-new", "p-marco", atMs = 5_000L),
            drillLog("d-unassigned", null, atMs = 8_000L),
        )

        val activity = playerActivity("p-marco", list(), logs)

        activity.matches.map { it.entryId } shouldContainExactly listOf("marcos-new", "marcos-old")
        activity.sessions.map { it.id } shouldContainExactly listOf("d-new", "d-old")
    }
}
