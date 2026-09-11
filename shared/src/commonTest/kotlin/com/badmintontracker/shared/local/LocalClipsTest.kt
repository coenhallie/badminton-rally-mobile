package com.badmintontracker.shared.local

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.Test

class LocalClipsTest {

    @Test
    fun a_clip_id_carries_its_entry_and_its_rally_number() {
        val id = localClipId("e1", 3)
        id shouldBe "local:e1:3"
        isLocalClipId(id) shouldBe true
        localEntryIdOf(id) shouldBe "e1"
    }

    @Test
    fun a_cloud_clip_id_is_not_a_local_one() {
        // Cloud ids are bare UUIDs. Nothing about them may parse as local, or
        // updateTitle would route a server row into the on-disk title store.
        val uuid = "6f1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9"
        isLocalClipId(uuid) shouldBe false
        localEntryIdOf(uuid).shouldBeNull()
    }

    @Test
    fun a_malformed_local_id_yields_no_entry() {
        localEntryIdOf("local:e1").shouldBeNull()
        localEntryIdOf("local:e1:x").shouldBeNull()
        localEntryIdOf("local::2").shouldBeNull()
    }

    @Test
    fun the_key_prefix_matches_every_clip_of_one_entry_and_no_other() {
        val prefix = localClipKeyPrefix("e1")
        localClipId("e1", 1).startsWith(prefix) shouldBe true
        localClipId("e1", 12).startsWith(prefix) shouldBe true
        // "e1" must not match "e12": removeAllFor sweeps on this prefix, and a
        // loose match would delete a different video's notes.
        localClipId("e12", 1).startsWith(prefix) shouldBe false
    }

    @Test
    fun a_clip_recovered_by_filename_reports_no_bounds() {
        // PlayerTrackStore.scanClips returns zero bounds when the sidecar is
        // missing. Callers must be able to ask rather than compare doubles.
        LocalClipFile(1, 0.0, 0.0, 7.5, "file:///x/rally-1.mp4").hasBounds shouldBe false
        LocalClipFile(1, 10.0, 17.5, 7.5, "file:///x/rally-1.mp4").hasBounds shouldBe true
    }
}
