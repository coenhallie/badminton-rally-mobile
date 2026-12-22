package com.badmintontracker.shared.localvideo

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
        settings.getStringOrNull("local_annotations:corrupt") shouldBe "not-json"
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
}
