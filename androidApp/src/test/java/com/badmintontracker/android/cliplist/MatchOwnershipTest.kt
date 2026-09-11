package com.badmintontracker.android.cliplist

import com.badmintontracker.shared.local.LOCAL_CLIP_OWNER
import com.badmintontracker.shared.local.localClipId
import com.badmintontracker.shared.model.RallyClip
import io.kotest.matchers.shouldBe
import kotlinx.datetime.Instant
import kotlin.test.Test

/**
 * A clip on this phone belongs to whoever is holding the phone (design §4.3).
 * `toMatches` must apply that rule too, not only `ClipDetailViewModel`'s
 * per-clip check (Task 9) - without it every device-analysed match is
 * classified not-owned and lands under "Shared with me" instead of "My
 * matches", and `mergeMatchRows`' entry-binding fallback (Task 8) never gets a
 * video match to fold in, because `ClipListViewModel.state` only ever hands it
 * `ownedMatches`.
 */
class MatchOwnershipTest {

    private fun localClip(entryId: String = "e1") = RallyClip(
        id = localClipId(entryId, 1), videoId = entryId, ownerId = LOCAL_CLIP_OWNER, rallyIndex = 1,
        startTimestamp = 0f, endTimestamp = 3f, durationSeconds = 3f,
        clipStoragePath = "file:///x/rally-1.mp4", thumbnailStoragePath = "file:///x/rally-1.mp4",
        title = null, annotationCount = 0, createdAt = Instant.fromEpochMilliseconds(0),
    )

    private fun cloudClip(ownerId: String) = RallyClip(
        id = "6f1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9", videoId = "v1", ownerId = ownerId, rallyIndex = 1,
        startTimestamp = 0f, endTimestamp = 3f, durationSeconds = 3f,
        clipStoragePath = "p/c.mp4", thumbnailStoragePath = null,
        title = null, annotationCount = 0, createdAt = Instant.fromEpochMilliseconds(0),
    )

    @Test
    fun a_match_cut_on_this_phone_is_owned() {
        // currentUserId() is null in the window before supabase-kt restores
        // the session (orphanedLocalVideoIds' comment says so). A local match
        // must read as owned even then - this is the case that would regress
        // silently, since it only shows up in a narrow cold-start window.
        listOf(localClip()).toMatches(
            currentUserId = null, sharerByVideoId = emptyMap(), metadataByVideoId = emptyMap(),
        ).single().isOwned shouldBe true

        // And owned once signed in, regardless of which account - a local
        // clip's ownerId is never that account id, so a same-value comparison
        // would never have passed anyway.
        listOf(localClip()).toMatches(
            currentUserId = "real-user-uuid", sharerByVideoId = emptyMap(), metadataByVideoId = emptyMap(),
        ).single().isOwned shouldBe true
    }

    @Test
    fun a_cloud_match_still_compares_owners() {
        listOf(cloudClip(ownerId = "user-self")).toMatches(
            currentUserId = "user-self", sharerByVideoId = emptyMap(), metadataByVideoId = emptyMap(),
        ).single().isOwned shouldBe true

        listOf(cloudClip(ownerId = "someone-else")).toMatches(
            currentUserId = "user-self", sharerByVideoId = emptyMap(), metadataByVideoId = emptyMap(),
        ).single().isOwned shouldBe false
    }
}
