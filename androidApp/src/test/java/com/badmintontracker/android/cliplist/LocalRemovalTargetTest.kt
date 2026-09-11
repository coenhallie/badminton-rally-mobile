package com.badmintontracker.android.cliplist

import com.badmintontracker.android.localvideo.LocalVideoRow
import com.badmintontracker.shared.local.LOCAL_CLIP_OWNER
import com.badmintontracker.shared.local.localClipId
import com.badmintontracker.shared.localvideo.LocalVideoEntry
import com.badmintontracker.shared.model.RallyClip
import com.badmintontracker.shared.scoring.ScoreMatchCard
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.datetime.Instant
import org.junit.Test

/**
 * A "My matches" row for a video with no server row has nothing for
 * `vm.deleteMatch` to act against - that call always fails with "Couldn't
 * delete the match". `localRemovalTarget` is what routes that row's swipe to
 * the working local-removal path instead. See its own KDoc in
 * ClipListScreen.kt.
 */
class LocalRemovalTargetTest {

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

    private fun localRow(e: LocalVideoEntry) = LocalVideoRow(
        entry = e, primaryText = e.displayName, statusText = null, durationText = "1:00",
        canAnalyze = false, analyzeLabel = "Analyze", canRemove = true, canEditDetails = false, isBusy = false,
    )

    @Test
    fun a_local_video_row_routes_to_its_matching_local_entry() {
        val row = videoRow(localClip("e1"))
        val target = localRemovalTarget(row, localRows = listOf(localRow(entry("e1"))))
        target?.id shouldBe "e1"
    }

    @Test
    fun a_cloud_video_row_has_no_local_removal_target() {
        val row = videoRow(cloudClip("v1"))
        localRemovalTarget(row, localRows = listOf(localRow(entry("v1")))).shouldBeNull()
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
        localRemovalTarget(row, localRows = listOf(localRow(entry("e1")))).shouldBeNull()
    }
}
