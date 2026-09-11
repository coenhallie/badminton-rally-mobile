package com.badmintontracker.android.cliplist

import com.badmintontracker.android.localvideo.LocalVideoRow
import com.badmintontracker.shared.local.LOCAL_CLIP_OWNER
import com.badmintontracker.shared.local.localClipId
import com.badmintontracker.shared.localvideo.LocalVideoEntry
import com.badmintontracker.shared.model.RallyClip
import com.badmintontracker.shared.scoring.ScoreMatchCard
import io.kotest.matchers.shouldBe
import kotlinx.datetime.Instant
import org.junit.Test

/**
 * A "My matches" row for a video with no server row has nothing for
 * `vm.deleteMatch` to act against - that call always fails with "Couldn't
 * delete the match". `matchRowSwipe` is what routes that row's swipe to the
 * working local-removal path instead, and what withdraws the gesture entirely
 * while that path is unsafe. See its own KDoc in ClipListScreen.kt.
 */
class MatchRowSwipeTest {

    private fun localClip(entryId: String) = RallyClip(
        id = localClipId(entryId, 1), videoId = entryId, ownerId = LOCAL_CLIP_OWNER, rallyIndex = 1,
        startTimestamp = 0f, endTimestamp = 3f, durationSeconds = 3f,
        clipStoragePath = "file:///x/rally-1.mp4", thumbnailStoragePath = "file:///x/rally-1.mp4",
        title = null, annotationCount = 0, createdAt = Instant.fromEpochMilliseconds(0),
    )

    private fun cloudClip(videoId: String) = RallyClip(
        id = "6f1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9", videoId = videoId, ownerId = "user-self", rallyIndex = 1,
        startTimestamp = 0f, endTimestamp = 3f, durationSeconds = 3f,
        clipStoragePath = "p/c.mp4", thumbnailStoragePath = null,
        title = null, annotationCount = 0, createdAt = Instant.fromEpochMilliseconds(0),
    )

    private fun videoRow(clip: RallyClip) = MatchRow.Video(
        listOf(clip).toMatches(
            currentUserId = "real-user-uuid", sharerByVideoId = emptyMap(), metadataByVideoId = emptyMap(),
        ).single()
    )

    private fun entry(id: String) = LocalVideoEntry(
        id = id, uri = "content://$id", displayName = "$id.mp4",
        durationMs = 60_000, sizeBytes = 1_000_000, addedAtEpochMs = 0,
    )

    private fun localRow(e: LocalVideoEntry, canRemove: Boolean = true) = LocalVideoRow(
        entry = e, primaryText = e.displayName, statusText = null, durationText = "1:00",
        canAnalyze = false, analyzeLabel = "Analyze", canRemove = canRemove, canEditDetails = false, isBusy = false,
    )

    @Test
    fun a_local_video_row_routes_to_its_matching_local_entry() {
        val row = videoRow(localClip("e1"))
        val swipe = matchRowSwipe(row, localRows = listOf(localRow(entry("e1"))))
        (swipe as MatchRowSwipe.RemoveLocal).entry.id shouldBe "e1"
    }

    @Test
    fun a_cloud_video_row_has_no_local_removal_target() {
        val row = videoRow(cloudClip("v1"))
        matchRowSwipe(row, localRows = listOf(localRow(entry("v1")))) shouldBe MatchRowSwipe.Delete
    }

    @Test
    fun a_score_row_is_never_routed_here_even_when_its_video_is_local() {
        // deleteScoreLog/deleteBoundMatch already remove the bound local entry
        // on their own path - routing the swipe around them here would be
        // redundant at best and would skip the score log's own deletion.
        val card = ScoreMatchCard(
            scoreLogId = "log-1", videoId = "e1", title = "Thu League",
            createdAtEpochMs = 0, playersLine = "Coen vs Marco", scoreLine = "11-9",
            statusLine = "Scoring", isLive = true, hasVideo = true,
        )
        val row = MatchRow.Score(card = card, video = null)
        matchRowSwipe(row, localRows = listOf(localRow(entry("e1")))) shouldBe MatchRowSwipe.Delete
    }

    @Test
    fun a_promoted_row_whose_video_is_busy_offers_no_swipe_at_all() {
        // The row's own canRemove is `canRemoveLocalVideo(stage) && !deviceRunning`.
        // Falling through to the server delete here would fail with "Couldn't
        // delete the match"; removing anyway would delete the clips directory
        // out from under a live encoder. Neither: no gesture.
        val row = videoRow(localClip("e1"))
        matchRowSwipe(
            row,
            localRows = listOf(localRow(entry("e1"), canRemove = false)),
        ) shouldBe MatchRowSwipe.None
    }

    @Test
    fun a_promoted_row_is_suppressed_when_only_the_device_run_flag_is_flipped() {
        // The one this branch reopened: the match page's Analyze starts a device
        // run, and a device run never moves entry.stage. The entry is LOCAL and
        // canRemoveLocalVideo(LOCAL) is true, so the stage alone says "removable"
        // for the whole re-run. Only the run flag differs between these two rows.
        val e = entry("e1")
        val row = videoRow(localClip("e1"))

        val idle = matchRowSwipe(row, localRows = listOf(localRow(e, canRemove = true)))
        val running = matchRowSwipe(row, localRows = listOf(localRow(e, canRemove = false)))

        (idle as MatchRowSwipe.RemoveLocal).entry.id shouldBe "e1"
        running shouldBe MatchRowSwipe.None
    }

    @Test
    fun a_local_video_row_with_no_entry_left_is_suppressed_rather_than_deleted_server_side() {
        // Defensive: a local clip implies an entry, so this should not arise.
        // If it ever does, the server delete has nothing to act on.
        val row = videoRow(localClip("e1"))
        matchRowSwipe(row, localRows = emptyList()) shouldBe MatchRowSwipe.None
    }
}
