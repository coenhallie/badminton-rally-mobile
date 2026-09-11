package com.badmintontracker.shared.localvideo

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlin.test.Test

class LocalAnnotationSerializationTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun a_note_written_before_the_anchor_existed_still_decodes() {
        // LocalAnnotationsRepository.load() swallows a decode failure and returns
        // an empty map, so a non-defaulted field here would silently wipe every
        // note on the phone the first time this build runs.
        val legacy = """
            {"id":"a1","timestampSeconds":12.0,"body":"nice","createdAtEpochMs":0}
        """.trimIndent()
        val note = json.decodeFromString(LocalAnnotation.serializer(), legacy)
        note.videoTimestampSeconds.shouldBeNull()
    }

    @Test
    fun a_note_on_a_rally_remembers_where_it_is_in_the_whole_video() {
        val note = LocalAnnotation(
            id = "a1", timestampSeconds = 2.0f, body = "net kill",
            createdAtEpochMs = 0, videoTimestampSeconds = 132.5f,
        )
        val round = json.decodeFromString(
            LocalAnnotation.serializer(),
            json.encodeToString(LocalAnnotation.serializer(), note),
        )
        round.videoTimestampSeconds shouldBe 132.5f
        round.timestampSeconds shouldBe 2.0f
    }
}
