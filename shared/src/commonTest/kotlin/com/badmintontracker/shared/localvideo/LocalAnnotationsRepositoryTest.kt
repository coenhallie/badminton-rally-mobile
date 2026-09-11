package com.badmintontracker.shared.localvideo

import com.badmintontracker.shared.local.NoteMove
import com.badmintontracker.shared.model.AnnotationLabel
import com.badmintontracker.shared.model.LabelColor
import com.russhwolf.settings.MapSettings
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant
import kotlin.test.Test

class LocalAnnotationsRepositoryTest {

    @Test
    fun add_stores_and_hasAnnotations_reflects_it() {
        val repo = LocalAnnotationsRepository(MapSettings())
        repo.hasAnnotations("v1").shouldBeFalse()
        repo.add("v1", 12f, "nice", null)
        repo.hasAnnotations("v1").shouldBeTrue()
        val a = repo.annotationsFor("v1").single()
        a.timestampSeconds shouldBe 12f
        a.body shouldBe "nice"
    }

    @Test
    fun annotationsFor_is_sorted_by_timestamp() {
        val repo = LocalAnnotationsRepository(MapSettings())
        repo.add("v1", 30f, "late", null)
        repo.add("v1", 5f, "early", null)
        repo.add("v1", 15f, "mid", null)
        repo.annotationsFor("v1").map { it.timestampSeconds } shouldBe listOf(5f, 15f, 30f)
    }

    @Test
    fun concurrent_adds_do_not_lose_writes() {
        val repo = LocalAnnotationsRepository(MapSettings())
        val n = 100

        runTest {
            withContext(Dispatchers.Default) {
                (0 until n).map { i ->
                    launch { repo.add("v$i", i.toFloat(), "note $i", null) }
                }.joinAll()
            }
        }

        (0 until n).count { repo.hasAnnotations("v$it") } shouldBe n
    }

    @Test
    fun keyed_per_video() {
        val repo = LocalAnnotationsRepository(MapSettings())
        repo.add("v1", 1f, "a", null)
        repo.add("v2", 2f, "b", null)
        repo.annotationsFor("v1").single().body shouldBe "a"
        repo.annotationsFor("v2").single().body shouldBe "b"
    }

    @Test
    fun delete_removes_only_that_annotation() {
        val repo = LocalAnnotationsRepository(MapSettings())
        val a = repo.add("v1", 1f, "a", null)
        repo.add("v1", 2f, "b", null)
        repo.delete("v1", a.id)
        repo.annotationsFor("v1").map { it.body } shouldBe listOf("b")
    }

    @Test
    fun removeAllFor_clears_a_video() {
        val repo = LocalAnnotationsRepository(MapSettings())
        repo.add("v1", 1f, "a", null)
        repo.add("v1", 2f, "b", null)
        repo.removeAllFor("v1")
        repo.hasAnnotations("v1").shouldBeFalse()
    }

    @Test
    fun persists_across_instances() {
        val settings = MapSettings()
        LocalAnnotationsRepository(settings).add("v1", 1f, "a", null)
        LocalAnnotationsRepository(settings).annotationsFor("v1").single().body shouldBe "a"
    }

    @Test
    fun corrupt_json_yields_empty() {
        val settings = MapSettings().apply { putString("local_annotations", "not-json") }
        LocalAnnotationsRepository(settings).annotationsFor("v1") shouldBe emptyList()
    }

    @Test
    fun add_stores_the_label_snapshot() {
        val settings = MapSettings()
        val repo = LocalAnnotationsRepository(settings)
        val label = AnnotationLabel(
            id = "l4",
            name = "Net kill",
            colorKey = "teal",
            createdAt = Instant.parse("2026-08-24T12:00:00Z"),
        )

        repo.add("v1", 1.5f, "", label)

        val stored = repo.annotationsFor("v1").single()
        stored.labelName shouldBe "Net kill"
        stored.color shouldBe LabelColor.TEAL

        // The snapshot must survive the persist-to-Settings/read-back round
        // trip, not just live in this instance's in-memory state.
        val reloaded = LocalAnnotationsRepository(settings).annotationsFor("v1").single()
        reloaded.labelName shouldBe "Net kill"
        reloaded.color shouldBe LabelColor.TEAL
    }

    @Test
    fun a_file_written_before_labels_existed_still_decodes() {
        val settings = MapSettings()
        settings.putString(
            "local_annotations",
            """{"v1":[{"id":"a1","timestampSeconds":1.5,"body":"good length",
                 "kind":"good_shot","createdAtEpochMs":1000}]}""",
        )

        val stored = LocalAnnotationsRepository(settings).annotationsFor("v1").single()

        stored.body shouldBe "good length"
        stored.labelName.shouldBeNull()
    }

    @Test
    fun removing_a_video_takes_its_rally_notes_with_it() {
        val repo = LocalAnnotationsRepository(MapSettings())
        repo.add("e1", 5f, "on the video", null)
        repo.add("local:e1:2", 3f, "on a rally", null, videoTimestampSeconds = 33f)
        repo.add("local:e12:1", 3f, "another video entirely", null)

        repo.removeAllFor("e1")

        repo.annotationsFor("e1") shouldBe emptyList()
        repo.annotationsFor("local:e1:2") shouldBe emptyList()
        // The prefix sweep must not be a plain startsWith("local:e1"): "e12"
        // starts with "e1" and its notes are a different video's.
        repo.annotationsFor("local:e12:1").size shouldBe 1
    }

    @Test
    fun anchored_notes_gather_both_kinds_and_fill_in_a_missing_anchor() {
        val repo = LocalAnnotationsRepository(MapSettings())
        // No anchor: written by a build before the field existed, and filed
        // under the video, where the timestamp already is video time.
        repo.add("e1", 5f, "legacy", null)
        repo.add("local:e1:2", 3f, "on a rally", null, videoTimestampSeconds = 33f)

        val anchored = repo.anchoredNotesFor("e1").sortedBy { it.videoTimestampSeconds }
        anchored.map { it.key } shouldBe listOf("e1", "local:e1:2")
        anchored.map { it.videoTimestampSeconds } shouldBe listOf(5.0, 33.0)
        anchored.map { it.timestampSeconds } shouldBe listOf(5.0, 3.0)
    }

    @Test
    fun a_clip_keyed_note_with_no_anchor_is_not_gathered() {
        // There is no way to say where it is in the video, and inventing one
        // would file it against a rally it may not be in. It stays where it is.
        val repo = LocalAnnotationsRepository(MapSettings())
        repo.add("local:e1:2", 3f, "no anchor", null)
        repo.anchoredNotesFor("e1") shouldBe emptyList()
        repo.annotationsFor("local:e1:2").size shouldBe 1
    }

    @Test
    fun applying_moves_refiles_notes_and_keeps_their_bodies() {
        val repo = LocalAnnotationsRepository(MapSettings())
        val note = repo.add("e1", 14f, "net kill", null)

        repo.applyMoves(
            listOf(
                NoteMove(
                    noteId = note.id, fromKey = "e1", toKey = "local:e1:1",
                    timestampSeconds = 4.0, videoTimestampSeconds = 14.0,
                ),
            ),
        )

        repo.annotationsFor("e1") shouldBe emptyList()
        repo.annotationsFor("local:e1:1").single().let {
            it.id shouldBe note.id
            it.body shouldBe "net kill"
            it.timestampSeconds shouldBe 4f
            it.videoTimestampSeconds shouldBe 14f
        }
    }

    @Test
    fun counts_by_key_tracks_writes() {
        // This is what a rally row's "N notes" reads, so it has to be a flow
        // rather than a value read once: a note added on the rally page must
        // change the count on the list behind it.
        val repo = LocalAnnotationsRepository(MapSettings())
        repo.countsByKey.value["local:e1:1"] shouldBe null
        repo.add("local:e1:1", 3f, "one", null, videoTimestampSeconds = 13f)
        repo.countsByKey.value["local:e1:1"] shouldBe 1
        repo.add("local:e1:1", 5f, "two", null, videoTimestampSeconds = 15f)
        repo.countsByKey.value["local:e1:1"] shouldBe 2
    }
}
