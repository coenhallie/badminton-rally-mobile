package com.badmintontracker.shared

import com.badmintontracker.shared.localvideo.LocalVideoEntry
import com.badmintontracker.shared.model.CourtKeypoints
import com.badmintontracker.shared.testing.jsonResponse
import com.russhwolf.settings.MapSettings
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.ktor.client.engine.mock.MockEngine
import io.ktor.http.content.TextContent
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

class RallyAppIsolationTest {

    private fun tokenResponseFor(userId: String) = """
        {
          "access_token":"jwt-$userId","token_type":"bearer","expires_in":3600,
          "refresh_token":"refresh-$userId",
          "user":{"id":"$userId","aud":"authenticated","role":"authenticated",
                  "email":"$userId@example.com","created_at":"2026-11-23T12:00:00Z",
                  "updated_at":"2026-11-23T12:00:00Z"}
        }
    """.trimIndent()

    @Test
    fun sign_out_scrubs_cached_account_data_and_notifies_listeners() = runTest {
        val settings = MapSettings()
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.contains("/token") -> jsonResponse(tokenResponseFor("u1"))
                path.contains("/annotation_labels") -> jsonResponse(
                    """[{"id":"l1","name":"Good shot","color_key":"green","created_at":"2026-08-24T12:00:00Z"}]"""
                )
                path.contains("/players") -> jsonResponse(
                    """[{"id":"p1","owner_id":"u1","name":"Marco","racket_arm":"right","created_at":"2026-10-31T12:00:00Z","updated_at":"2026-10-31T12:00:00Z"}]"""
                )
                path.endsWith("/rpc/list_player_access_states") -> jsonResponse(
                    """[{"player_id":"p1","status":"pending","pending_code":"K7M4QP9R","pending_expires_at":"2026-11-30T10:00:00Z"}]"""
                )
                else -> jsonResponse("[]")
            }
        }
        val app = RallyApp(
            config = SupabaseConfig(url = "https://test.supabase.co", anonKey = "anon"),
            settings = settings,
            httpEngine = engine,
        )
        try {
            var clearedCallbacks = 0
            app.registerOnAccountCleared { clearedCallbacks++ }

            app.auth.signInEmail("u1@example.com", "pw").isSuccess shouldBe true
            app.labels.refresh().isSuccess shouldBe true
            app.players.refresh().isSuccess shouldBe true
            app.playerAccess.refreshAccessStates().isSuccess shouldBe true

            app.labels.labels.value shouldHaveSize 1
            app.players.players.value shouldHaveSize 1
            app.playerAccess.accessByPlayerId.value.size shouldBe 1

            app.auth.signOut().isSuccess shouldBe true
            // Wait for sessionCacheCleaner on Dispatchers.Default to process NotAuthenticated.
            app.labels.labels.first { it.isEmpty() }
            app.players.players.first { it.isEmpty() }
            app.playerAccess.accessByPlayerId.first { it.isEmpty() }

            app.labels.labels.value.shouldBeEmpty()
            app.players.players.value.shouldBeEmpty()
            app.playerAccess.accessByPlayerId.value.shouldBeEmpty()
            settings.getStringOrNull("annotation_labels_cache").shouldBeNull()
            settings.getStringOrNull("players_cache").shouldBeNull()
            settings.getStringOrNull("player_access_cache_v1").shouldBeNull()
            settings.getStringOrNull("linked_player_profiles_cache_v1").shouldBeNull()
            (clearedCallbacks >= 1) shouldBe true
        } finally {
            app.close()
        }
    }

    @Test
    fun account_switch_isolates_caches_and_sign_out_cancels_analyze_coordinator() = runTest {
        val settings = MapSettings()
        val uploadStarted = CompletableDeferred<Unit>()
        val uploadHold = CompletableDeferred<Unit>()
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val body = (request.body as? TextContent)?.text.orEmpty()
            when {
                path.contains("/token") && body.contains("user-b") -> jsonResponse(tokenResponseFor("user-b"))
                path.contains("/token") -> jsonResponse(tokenResponseFor("user-a"))
                path.contains("/annotation_labels") -> jsonResponse(
                    """[{"id":"l1","name":"A Label","color_key":"green","created_at":"2026-08-24T12:00:00Z"}]"""
                )
                path.contains("/players") -> jsonResponse(
                    """[{"id":"p1","owner_id":"user-a","name":"A Player","racket_arm":"right","created_at":"2026-10-31T12:00:00Z","updated_at":"2026-10-31T12:00:00Z"}]"""
                )
                path.contains("/upload/resumable") -> {
                    uploadStarted.complete(Unit)
                    uploadHold.await()
                    jsonResponse("{}")
                }
                else -> jsonResponse("[]")
            }
        }
        val app = RallyApp(
            config = SupabaseConfig(url = "https://test.supabase.co", anonKey = "anon"),
            settings = settings,
            httpEngine = engine,
        )
        val coordScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val coordinator = app.analyzeCoordinator(
                scope = coordScope,
                openChannel = { _, _ -> ByteReadChannel(ByteArray(4)) },
            )
            app.auth.signInEmail("user-a@example.com", "pw").isSuccess shouldBe true
            app.labels.refresh().isSuccess shouldBe true
            app.players.refresh().isSuccess shouldBe true
            app.labels.labels.value shouldHaveSize 1
            app.players.players.value shouldHaveSize 1

            val keypoints = CourtKeypoints(
                listOf(1f, 2f), listOf(3f, 4f), listOf(5f, 6f), listOf(7f, 8f),
                listOf(9f, 10f), listOf(11f, 12f), listOf(13f, 14f), listOf(15f, 16f),
                listOf(17f, 18f), listOf(19f, 20f), listOf(21f, 22f), listOf(23f, 24f),
            )
            app.localVideos.add(
                LocalVideoEntry(
                    id = "v1",
                    uri = "content://x/v1",
                    displayName = "m.mp4",
                    durationMs = 1000,
                    sizeBytes = 4,
                    addedAtEpochMs = 0,
                )
            )
            coordinator.startAnalysis("v1", keypoints)
            uploadStarted.await()
            coordinator.hasActiveUpload.first { it }

            // Switching directly from user-a to user-b cancels active analyze runs
            // and clears user-a's in-memory caches.
            app.auth.signInEmail("user-b@example.com", "pw").isSuccess shouldBe true
            coordinator.hasActiveUpload.first { !it }
            app.labels.labels.first { it.isEmpty() }
            app.players.players.first { it.isEmpty() }
            app.localVideos.entries.value.shouldBeEmpty()
        } finally {
            uploadHold.complete(Unit)
            coordScope.cancel()
            app.close()
        }
    }
}
