package com.badmintontracker.shared.repo

import com.badmintontracker.shared.testing.TestSupabase
import com.badmintontracker.shared.testing.jsonResponse
import io.kotest.matchers.shouldBe
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test

class VideosRepositoryDeleteMatchTest {
    @Test
    fun owner_deletion_uses_only_the_transaction_that_queues_media_and_prunes_the_right_row() = runTest {
        val calls = mutableListOf<String>()
        var body = ""
        val client = TestSupabase.signedInClient { request ->
            val path = request.url.encodedPath
            if (path.endsWith("/list_match_metadata")) {
                jsonResponse("""[{"video_id":"v1"},{"video_id":"v2"}]""")
            } else {
                calls += "${request.method.value} $path"
                body = (request.body as? TextContent)?.text.orEmpty()
                jsonResponse("null")
            }
        }
        val repo = VideosRepositoryImpl(client)
        repo.listMatchMetadata().getOrThrow()
        repo.deleteMatch("v1").getOrThrow()
        repo.observeMatchMetadata().first().keys shouldBe setOf("v2")
        calls shouldBe listOf("POST /rest/v1/rpc/delete_match")
        val args = Json.parseToJsonElement(body).jsonObject
        args.getValue("p_video_id").jsonPrimitive.content shouldBe "v1"
        args.getValue("p_queue_media").jsonPrimitive.content shouldBe "true"
    }

    @Test
    fun rejected_deletion_keeps_metadata_and_never_touches_storage() = runTest {
        val storageCalls = mutableListOf<String>()
        val client = TestSupabase.signedInClient { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/list_match_metadata") -> jsonResponse("""[{"video_id":"v1"}]""")
                path.endsWith("/delete_match") ->
                    jsonResponse("""{"message":"write failed"}""", HttpStatusCode.InternalServerError)
                path.endsWith("/rally_clips") ->
                    jsonResponse("""[{"clip_storage_path":"u1/v1/clip.mp4","thumbnail_storage_path":"u1/v1/t.jpg"}]""")
                path.endsWith("/videos") && path.startsWith("/rest/") ->
                    jsonResponse("""[{"storage_path":"u1/v1.mp4"}]""")
                else -> {
                    storageCalls += path
                    jsonResponse("[]")
                }
            }
        }
        val repo = VideosRepositoryImpl(client)
        repo.listMatchMetadata().getOrThrow()
        repo.deleteMatch("v1").isFailure shouldBe true
        repo.observeMatchMetadata().first().keys shouldBe setOf("v1")
        storageCalls shouldBe emptyList()
    }
}
