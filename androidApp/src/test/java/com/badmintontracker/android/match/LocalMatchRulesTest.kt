package com.badmintontracker.android.match

import com.badmintontracker.shared.local.LOCAL_CLIP_OWNER
import com.badmintontracker.shared.local.isLocalMatch
import com.badmintontracker.shared.local.localClipId
import com.badmintontracker.shared.local.isLocalClipId
import com.badmintontracker.shared.model.RallyClip
import io.kotest.matchers.shouldBe
import kotlinx.datetime.Instant
import org.junit.Test

class LocalMatchRulesTest {

    private fun clip(id: String, owner: String) = RallyClip(
        id = id, videoId = "e1", ownerId = owner, rallyIndex = 1,
        startTimestamp = 0f, endTimestamp = 5f, durationSeconds = 5f,
        clipStoragePath = "x", annotationCount = 0,
        createdAt = Instant.fromEpochMilliseconds(0),
    )

    /** The rule ClipDetailViewModel and ClipDetailModel both apply. */
    private fun isOwner(clip: RallyClip, currentUserId: String?) =
        isLocalClipId(clip.id) || clip.ownerId == currentUserId

    @Test
    fun a_match_whose_rallies_are_local_cannot_be_shared() {
        listOf(clip(localClipId("e1", 1), LOCAL_CLIP_OWNER)).isLocalMatch() shouldBe true
        listOf(clip("6f1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9", "owner")).isLocalMatch() shouldBe false
        // Empty is not local: a match page with no rallies yet is a cloud match
        // still being clipped, and calling it local would hide its share button.
        emptyList<RallyClip>().isLocalMatch() shouldBe false
    }

    @Test
    fun a_local_rally_is_always_the_viewers_own() {
        // currentUserId() is null in the window before supabase-kt restores the
        // session. Comparing against it there renders a coach's own rallies
        // read-only: no Add note, no delete, intermittently, after a cold start.
        isOwner(clip(localClipId("e1", 1), LOCAL_CLIP_OWNER), currentUserId = null) shouldBe true
        isOwner(clip(localClipId("e1", 1), LOCAL_CLIP_OWNER), currentUserId = "someone") shouldBe true
    }

    @Test
    fun a_cloud_rally_still_compares_owners() {
        val cloud = clip("6f1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9", "owner")
        isOwner(cloud, currentUserId = "owner") shouldBe true
        isOwner(cloud, currentUserId = "someone else") shouldBe false
        isOwner(cloud, currentUserId = null) shouldBe false
    }
}
