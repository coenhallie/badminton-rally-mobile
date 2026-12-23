package com.badmintontracker.shared.repo

import app.cash.turbine.test
import com.badmintontracker.shared.model.CourtKeypoints
import com.badmintontracker.shared.players.MatchPlayers
import com.badmintontracker.shared.scoring.MatchFormat
import com.badmintontracker.shared.scoring.Side
import com.badmintontracker.shared.testing.TestSupabase
import com.badmintontracker.shared.testing.jsonResponse
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.annotations.SupabaseInternal
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.engine.mock.respond
import io.ktor.http.headersOf
import io.ktor.http.HttpHeaders
import io.ktor.client.engine.mock.respondError
import io.ktor.content.TextContent
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test

private fun testKeypoints() = CourtKeypoints(
    topLeft = listOf(1f, 2f), topRight = listOf(3f, 4f),
    bottomRight = listOf(5f, 6f), bottomLeft = listOf(7f, 8f),
    netLeft = listOf(9f, 10f), netRight = listOf(11f, 12f),
    serviceLineNearLeft = listOf(13f, 14f), serviceLineNearRight = listOf(15f, 16f),
    serviceLineFarLeft = listOf(17f, 18f), serviceLineFarRight = listOf(19f, 20f),
    centerNear = listOf(21f, 22f), centerFar = listOf(23f, 24f),
)

// Signing in for real is the only deterministic way to make a TestSupabase client
// report a user: currentUserOrNull() reads a StateFlow that a fresh client's own
// storage-restore populates asynchronously. Same helper shape as
// AnnotationLabelsRepositoryTest.
private val tokenResponse = """
    {
      "access_token":"jwt-user-1","token_type":"bearer","expires_in":3600,
      "refresh_token":"refresh-user-1",
      "user":{"id":"user-1","aud":"authenticated","role":"authenticated",
              "email":"user-1@example.com","created_at":"2026-08-25T12:00:00Z",
              "updated_at":"2026-08-25T12:00:00Z"}
    }
""".trimIndent()

private suspend fun SupabaseClient.signIn() {
    auth.signInWith(Email) {
        email = "user-1@example.com"
        password = "password"
    }
}

class VideosRepositoryTest {

    @Test
    fun metadata_includes_the_last_page_and_keeps_prior_data_if_that_page_fails() = runTest {
        var broken = false
        val client = TestSupabase.signedInClient { request ->
            val offset = request.url.parameters["offset"]?.toInt() ?: 0
            if (broken && offset > 0) return@signedInClient respondError(HttpStatusCode.InternalServerError)
            val page = (offset until minOf(1001, offset + 1000)).joinToString(",", "[", "]") {
                """{"video_id":"v$it","title":"$broken"}"""
            }
            respond(
                page,
                headers = headersOf(
                    HttpHeaders.ContentType to listOf("application/json"),
                    HttpHeaders.ContentRange to listOf("$offset-${minOf(1000,offset+999)}/1001"),
                ),
            )
        }
        val subject = VideosRepositoryImpl(client)
        subject.listMatchMetadata().getOrThrow().size shouldBe 1001
        broken = true
        subject.listMatchMetadata().isFailure.shouldBeTrue()
        subject.observeMatchMetadata().first().getValue("v1000").title shouldBe "false"
        subject.observeMatchMetadata().first().getValue("v0").title shouldBe "false"
    }

    @Test
    fun createVideo_writes_title_and_description_on_the_insert() = runTest {
        // The DB grants no UPDATE on either column, so this insert is the only
        // chance to set them — a dropped field here is unrecoverable for that match.
        var body = ""
        val client = TestSupabase.client { request ->
            if (request.url.encodedPath.contains("/auth/v1/token")) jsonResponse(tokenResponse)
            else {
                body = (request.body as TextContent).text
                jsonResponse("[]", HttpStatusCode.Created)
            }
        }
        client.signIn()
        val repo = VideosRepositoryImpl(client)

        repo.createVideo("vid-1", "match.mp4", 123L, "Thu League vs Marco", "Indoor court 2.", MatchPlayers.NONE, null)
            .isSuccess.shouldBeTrue()

        body shouldContain "\"title\":\"Thu League vs Marco\""
        body shouldContain "\"description\":\"Indoor court 2.\""
    }

    @Test
    fun createVideo_omits_both_fields_rather_than_sending_empty_strings_when_unset() = runTest {
        // An unset field is left out of the insert entirely, so the column takes its
        // NULL default. What must never appear is "", which videos_title_length_check
        // rejects — surfacing as an opaque CREATE_ROW failure on a video the user
        // never chose to name. LocalVideoDetails.normalize is what maps blank to null.
        var body = ""
        val client = TestSupabase.client { request ->
            if (request.url.encodedPath.contains("/auth/v1/token")) jsonResponse(tokenResponse)
            else {
                body = (request.body as TextContent).text
                jsonResponse("[]", HttpStatusCode.Created)
            }
        }
        client.signIn()
        val repo = VideosRepositoryImpl(client)

        repo.createVideo("vid-1", "match.mp4", 123L, null, null, MatchPlayers.NONE, null).isSuccess.shouldBeTrue()

        body shouldNotContain "\"title\""
        body shouldNotContain "\"description\""
    }

    @Test
    fun createVideo_writes_the_assignment_on_the_insert() = runTest {
        var body = ""
        val client = TestSupabase.client { request ->
            if (request.url.encodedPath.contains("/auth/v1/token")) jsonResponse(tokenResponse)
            else {
                body = (request.body as TextContent).text
                jsonResponse("[]", HttpStatusCode.Created)
            }
        }
        client.signIn()
        val repo = VideosRepositoryImpl(client)

        repo.createVideo(
            "vid-1", "match.mp4", 123L, null, null,
            MatchPlayers("player-marco", null, emptyList(), listOf("Jo")), Side.HOME,
        ).isSuccess.shouldBeTrue()

        body shouldContain "\"home_player_id\":\"player-marco\""
        body shouldContain "\"away_players\":[\"Jo\"]"
        body shouldContain "\"near_side\":\"home\""
    }

    @Test
    fun updateMatchPlayers_sends_every_column_even_when_cleared() = runTest {
        var body = ""
        var method = HttpMethod.Get
        var query = ""
        val client = TestSupabase.signedInClient { request ->
            method = request.method
            query = request.url.encodedQuery
            body = (request.body as TextContent).text
            jsonResponse("[]")
        }
        val repo = VideosRepositoryImpl(client)

        repo.updateMatchPlayers("vid-1", MatchPlayers.NONE, nearSide = null).isSuccess.shouldBeTrue()

        method shouldBe HttpMethod.Patch
        query shouldContain "id=eq.vid-1"
        // A key left out would keep the old value on the row.
        body shouldContain "\"home_player_id\":null"
        body shouldContain "\"away_player_id\":null"
        body shouldContain "\"home_players\":[]"
        body shouldContain "\"away_players\":[]"
        body shouldContain "\"near_side\":null"
        body shouldNotContain "\"title\""
    }

    @Test
    fun updateMatchPlayers_keeps_the_rest_of_the_cached_row() = runTest {
        val client = TestSupabase.signedInClient {
            jsonResponse("""[{"video_id":"vid-1","title":"Thu League","description":"Court 2",
                              "home_players":["Coen"],"away_players":[],"format":"singles"}]""")
        }
        val repo = VideosRepositoryImpl(client)
        repo.listMatchMetadata().getOrThrow()

        repo.updateMatchPlayers(
            "vid-1", MatchPlayers(null, "player-marco", listOf("Coen"), emptyList()), Side.AWAY,
        ).isSuccess.shouldBeTrue()

        val cached = repo.observeMatchMetadata().first().getValue("vid-1")
        cached.title shouldBe "Thu League"
        cached.description shouldBe "Court 2"
        cached.format shouldBe MatchFormat.SINGLES
        cached.awayPlayerId shouldBe "player-marco"
        cached.nearSide shouldBe Side.AWAY
        cached.homeNames shouldBe listOf("Coen")
    }

    @Test
    fun a_refused_updateMatchPlayers_leaves_the_cache_alone() = runTest {
        val client = TestSupabase.signedInClient { respondError(HttpStatusCode.Forbidden, "no grant") }
        val repo = VideosRepositoryImpl(client)

        repo.updateMatchPlayers("vid-1", MatchPlayers.NONE, null).isFailure.shouldBeTrue()

        repo.observeMatchMetadata().first() shouldBe emptyMap()
    }

    @Test
    fun listMatchMetadata_calls_the_rpc_and_decodes_its_rows() = runTest {
        var path = ""
        val client = TestSupabase.signedInClient { request ->
            path = request.url.encodedPath
            jsonResponse("""[{"video_id":"vid-1","title":"Thu League","description":null}]""")
        }
        val repo = VideosRepositoryImpl(client)

        val rows = repo.listMatchMetadata().getOrThrow()

        path shouldContain "/rest/v1/rpc/list_match_metadata"
        rows.single().videoId shouldBe "vid-1"
        rows.single().title shouldBe "Thu League"
    }

    @Test
    fun clearing_the_account_discards_an_in_flight_metadata_response() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val client = TestSupabase.signedInClient {
            started.complete(Unit)
            release.await()
            jsonResponse("""[{"video_id":"before-sign-out"}]""")
        }
        val repo = VideosRepositoryImpl(client)
        val refresh = async { repo.listMatchMetadata().getOrThrow() }
        started.await()
        repo.clear()
        release.complete(Unit)
        refresh.await() shouldBe emptyList()
        repo.observeMatchMetadata().first() shouldBe emptyMap()
    }

    @Test
    fun older_refresh_cannot_overwrite_newer_metadata() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val client = TestSupabase.signedInClient {
            if (started.complete(Unit)) {
                release.await()
                jsonResponse("""[{"video_id":"v","title":"Old"}]""")
            } else jsonResponse("""[{"video_id":"v","title":"New"}]""")
        }
        val repo = VideosRepositoryImpl(client)
        val old = async { repo.listMatchMetadata().getOrThrow() }
        started.await()
        repo.listMatchMetadata().getOrThrow()
        release.complete(Unit)
        old.await()
        repo.observeMatchMetadata().first().getValue("v").title shouldBe "New"
    }

    @Test
    fun a_player_edit_finishing_after_clear_does_not_recreate_the_row() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val client = TestSupabase.signedInClient {
            started.complete(Unit)
            release.await()
            jsonResponse("[]")
        }
        val repo = VideosRepositoryImpl(client)
        val save = async { repo.updateMatchPlayers("old", MatchPlayers.NONE, null).getOrThrow() }
        started.await()
        repo.clear()
        release.complete(Unit)
        save.await()
        repo.observeMatchMetadata().first() shouldBe emptyMap()
    }

    @Test
    fun listMatchMetadata_fills_the_cache_every_screen_reads() = runTest {
        val client = TestSupabase.signedInClient {
            jsonResponse("""[{"video_id":"vid-1","title":"Thu League","description":null,
                              "home_players":["Coen"],"away_players":[],"format":"singles"}]""")
        }
        val repo = VideosRepositoryImpl(client)

        repo.observeMatchMetadata().first() shouldBe emptyMap()
        repo.listMatchMetadata().getOrThrow()

        val cached = repo.observeMatchMetadata().first().getValue("vid-1")
        cached.title shouldBe "Thu League"
        cached.homePlayers shouldBe listOf("Coen")
        cached.format shouldBe MatchFormat.SINGLES
    }

    @Test
    fun updateMatchDetails_patches_the_five_granted_columns_and_the_cache() = runTest {
        var body = ""
        var method = HttpMethod.Get
        var query = ""
        val client = TestSupabase.signedInClient { request ->
            method = request.method
            query = request.url.encodedQuery
            body = (request.body as TextContent).text
            jsonResponse("[]")
        }
        val repo = VideosRepositoryImpl(client)

        repo.updateMatchDetails(
            "vid-1", title = "Club final", description = null, format = MatchFormat.MIXED_DOUBLES,
            players = MatchPlayers(null, null, listOf("Coen", "Ana"), listOf("Marco", "Li")),
            nearSide = null,
        ).isSuccess.shouldBeTrue()

        method shouldBe HttpMethod.Patch
        query shouldContain "id=eq.vid-1"
        body shouldContain "\"title\":\"Club final\""
        // Sent as an explicit null: leaving the key out would keep the old description.
        body shouldContain "\"description\":null"
        body shouldContain "\"format\":\"mixed_doubles\""
        body shouldContain "\"home_players\":[\"Coen\",\"Ana\"]"
        body shouldContain "\"away_players\":[\"Marco\",\"Li\"]"
        // The assignment columns ride in the same PATCH, null when unset.
        body shouldContain "\"home_player_id\":null"
        body shouldContain "\"away_player_id\":null"
        body shouldContain "\"near_side\":null"
        val cached = repo.observeMatchMetadata().first().getValue("vid-1")
        cached.title shouldBe "Club final"
        cached.format shouldBe MatchFormat.MIXED_DOUBLES
    }

    @Test
    fun a_refused_updateMatchDetails_leaves_the_cache_alone() = runTest {
        val client = TestSupabase.signedInClient { respondError(HttpStatusCode.Forbidden, "no grant") }
        val repo = VideosRepositoryImpl(client)

        repo.updateMatchDetails("vid-1", "Club final", null, null, MatchPlayers.NONE, null)
            .isFailure.shouldBeTrue()

        repo.observeMatchMetadata().first() shouldBe emptyMap()
    }

    @Test
    fun listMatchMetadata_reports_failure_rather_than_an_empty_list() = runTest {
        // The caller's contract is "on failure leave the previous titles alone".
        // A success-with-empty-list here would wipe every title on a blip.
        val client = TestSupabase.signedInClient { respondError(HttpStatusCode.ServiceUnavailable, "down") }
        val repo = VideosRepositoryImpl(client)

        repo.listMatchMetadata().isFailure.shouldBeTrue()
    }

    @Test
    fun createVideo_fails_cleanly_when_signed_out() = runTest {
        // No session in the test client: owner_id comes from auth.accountOrNull().
        val client = TestSupabase.client { jsonResponse("[]", HttpStatusCode.Created) }
        val repo = VideosRepositoryImpl(client)
        repo.createVideo("vid-1", "match.mp4", 123L, null, null, MatchPlayers.NONE, null).isFailure.shouldBeTrue()
    }

    @Test
    fun setCourtKeypoints_patches_manual_court_keypoints_json() = runTest {
        var body = ""
        var method = HttpMethod.Get
        var query = ""
        val client = TestSupabase.signedInClient { request ->
            method = request.method
            query = request.url.encodedQuery
            body = (request.body as TextContent).text
            jsonResponse("[]")
        }
        val repo = VideosRepositoryImpl(client)
        repo.setCourtKeypoints("vid-1", testKeypoints()).isSuccess.shouldBeTrue()
        method shouldBe HttpMethod.Patch
        query shouldContain "id=eq.vid-1"
        body shouldContain "\"manual_court_keypoints\":{\"top_left\":[1.0,2.0]"
        body shouldContain "\"center_far\":[23.0,24.0]"
    }

    @Test
    fun startProcessing_posts_to_edge_function_with_video_id() = runTest {
        var path = ""
        var body = ""
        val client = TestSupabase.signedInClient { request ->
            path = request.url.encodedPath
            body = (request.body as TextContent).text
            jsonResponse("""{"ok":true}""")
        }
        val repo = VideosRepositoryImpl(client)
        repo.startProcessing("vid-1").isSuccess.shouldBeTrue()
        path shouldContain "/functions/v1/process-video"
        body shouldContain "\"video_id\":\"vid-1\""
    }

    @Test
    fun startProcessing_resets_row_status_via_rpc_before_invoking_edge_function() = runTest {
        // Direct UPDATE on videos(status, error, progress) was revoked; re-trigger
        // must call the guarded reset_video_for_reanalysis RPC first — otherwise
        // the client's poll loop instantly re-reads the stale failure.
        val requests = mutableListOf<Pair<HttpMethod, String>>()
        var rpcBody = ""
        val client = TestSupabase.signedInClient { request ->
            requests += request.method to request.url.encodedPath
            if (request.url.encodedPath.endsWith("/rpc/reset_video_for_reanalysis")) {
                rpcBody = (request.body as TextContent).text
            }
            jsonResponse("""{"ok":true}""")
        }
        val repo = VideosRepositoryImpl(client)
        repo.startProcessing("vid-1").isSuccess.shouldBeTrue()
        val rpcIndex = requests.indexOfFirst {
            it.first == HttpMethod.Post && it.second.endsWith("/rpc/reset_video_for_reanalysis")
        }
        val invokeIndex = requests.indexOfFirst { it.second.contains("/functions/v1/process-video") }
        (rpcIndex >= 0).shouldBeTrue()
        (rpcIndex < invokeIndex).shouldBeTrue()
        rpcBody shouldContain "\"p_video_id\":\"vid-1\""
    }

    @Test
    fun startProcessing_sanitizes_raw_edge_function_error_body() = runTest {
        val client = TestSupabase.signedInClient { request ->
            if (request.url.encodedPath.endsWith("/rpc/reset_video_for_reanalysis")) {
                jsonResponse("null")
            } else {
                respondError(HttpStatusCode.InternalServerError, "<html>SQL error on relation \"videos\"</html>")
            }
        }
        val repo = VideosRepositoryImpl(client)
        val err = repo.startProcessing("vid-1").exceptionOrNull()
        (err?.message ?: "") shouldContain "HTTP 500"
        (err?.message ?: "") shouldNotContain "SQL error"
        (err?.message ?: "") shouldNotContain "<html>"
    }

    @Test
    fun storagePath_rejects_traversal_and_invalid_ids() {
        VideosRepositoryImpl.storagePath("user-1", "vid_123") shouldBe "user-1/vid_123.mp4"
        for (bad in listOf("", " ", "../evil", "a/b", "a\\b", "vid\u0000id", "a".repeat(129))) {
            kotlin.test.assertFailsWith<IllegalArgumentException> {
                VideosRepositoryImpl.storagePath("user-1", bad)
            }
        }
    }

    @Test
    fun paged_select_stops_at_max_pages_instead_of_looping_forever() = runTest {
        var calls = 0
        val client = TestSupabase.signedInClient {
            calls++
            // Server lies about a huge count and returns 1 row per page forever.
            respond(
                """[{"video_id":"v$calls"}]""",
                headers = headersOf(
                    HttpHeaders.ContentType to listOf("application/json"),
                    HttpHeaders.ContentRange to listOf("0-0/999999"),
                ),
            )
        }
        val repo = VideosRepositoryImpl(client)
        repo.listMatchMetadata().isFailure.shouldBeTrue()
        calls shouldBe 100
    }

    @Test
    fun startProcessing_maps_non_2xx_to_failure() = runTest {
        val client = TestSupabase.signedInClient {
            respondError(HttpStatusCode.Conflict, "already processing")
        }
        val repo = VideosRepositoryImpl(client)
        repo.startProcessing("vid-1").isFailure.shouldBeTrue()
    }

    @Test
    fun html_error_body_surfaces_http_status_instead_of_unknown_error() = runTest {
        // Edge/CDN hiccups return HTML, which postgrest can't parse into an error.
        val client = TestSupabase.signedInClient {
            respondError(
                HttpStatusCode.BadRequest,
                "<!DOCTYPE html><html><body>Attention Required</body></html>",
            )
        }
        val repo = VideosRepositoryImpl(client)
        val error = repo.setCourtKeypoints("vid-1", testKeypoints()).exceptionOrNull()
        (error?.message ?: "") shouldContain "HTTP 400"
        // RestException.message is a multi-line Code/Hint/URL/Headers dump —
        // these strings reach dialogs, so they must stay a single short line.
        (error?.message ?: "\n") shouldNotContain "\n"
    }

    @Test
    fun observeProcessing_emits_until_terminal_status() = runTest {
        var call = 0
        val client = TestSupabase.signedInClient {
            call++
            when {
                // DB stores progress as a 0..100 percentage.
                call <= 1 -> jsonResponse("""[{"status":"processing_phase1","progress":40.0,"error":null}]""")
                else      -> jsonResponse("""[{"status":"phase1_complete","progress":100.0,"error":null}]""")
            }
        }
        val repo = VideosRepositoryImpl(client)
        repo.observeProcessing("vid-1", pollIntervalMs = 1).test {
            // …surfaced to the UI normalized to 0..1.
            awaitItem() shouldBe ProcessingUpdate("processing_phase1", 0.4f, null)
            val last = awaitItem()
            last shouldBe ProcessingUpdate("phase1_complete", 1.0f, null)
            last.isSuccess.shouldBeTrue()
            awaitComplete()
        }
    }

    @Test
    fun observeProcessing_survives_transient_poll_errors() = runTest {
        var call = 0
        val client = TestSupabase.signedInClient {
            call++
            when {
                call <= 1 -> respondError(HttpStatusCode.ServiceUnavailable, "blip")
                else      -> jsonResponse("""[{"status":"phase1_complete","progress":100.0,"error":null}]""")
            }
        }
        val repo = VideosRepositoryImpl(client)
        repo.observeProcessing("vid-1", pollIntervalMs = 1).test {
            val last = awaitItem()
            last shouldBe ProcessingUpdate("phase1_complete", 1.0f, null)
            awaitComplete()
        }
    }

    @Test
    fun observeProcessing_survives_a_minutes_long_network_gap() = runTest {
        // Processing spans minutes and phones drop the network for a while
        // (WiFi<->cellular handoff, screen-off). A dozen consecutive failed
        // polls must not kill the analysis UI while the server keeps working.
        var call = 0
        val client = TestSupabase.signedInClient {
            call++
            when {
                call <= 12 -> respondError(HttpStatusCode.ServiceUnavailable, "blip")
                else       -> jsonResponse("""[{"status":"phase1_complete","progress":100.0,"error":null}]""")
            }
        }
        val repo = VideosRepositoryImpl(client)
        repo.observeProcessing("vid-1", pollIntervalMs = 1).test {
            val last = awaitItem()
            last shouldBe ProcessingUpdate("phase1_complete", 1.0f, null)
            awaitComplete()
        }
    }

    /** Off the screen Android has no token, and a coach locks the phone while the cloud works. */
    @OptIn(SupabaseInternal::class)
    @Test
    fun observeProcessing_waits_for_a_token_however_long_that_takes() = runTest {
        var polls = 0
        val client = TestSupabase.signedInClient {
            polls++
            jsonResponse("""[{"status":"phase1_complete","progress":100,"error":null}]""")
        }
        val signedIn = client.auth.sessionStatus.value
        client.auth.setSessionStatus(SessionStatus.Initializing)
        val updates = async { VideosRepositoryImpl(client).observeProcessing("vid-1", pollIntervalMs = 5_000).toList() }
        delay(1.hours)
        polls shouldBe 0

        client.auth.setSessionStatus(signedIn)
        updates.await().map { it.status } shouldBe listOf("phase1_complete")
    }

    @Test
    fun observeProcessing_network_errors_surface_friendly_text_not_raw_exception() = runTest {
        // Transport-level failures carry messages like "HTTP request to
        // https://... (GET) failed with message: null" — useless in a dialog.
        val client = TestSupabase.signedInClient { throw IOException() }
        val repo = VideosRepositoryImpl(client)
        repo.observeProcessing("vid-1", pollIntervalMs = 1).test {
            val last = awaitItem()
            last.status shouldBe "failed_connection"
            last.error shouldBe "Lost connection while checking progress"
            awaitComplete()
        }
    }

    @Test
    fun observeProcessing_reports_failure_after_persistent_poll_errors() = runTest {
        val client = TestSupabase.signedInClient {
            respondError(HttpStatusCode.ServiceUnavailable, "down")
        }
        val repo = VideosRepositoryImpl(client)
        repo.observeProcessing("vid-1", pollIntervalMs = 1).test {
            val last = awaitItem()
            last.isFailure.shouldBeTrue()
            last.status shouldBe "failed_connection"
            (last.error ?: "") shouldContain "HTTP 503"
            (last.error ?: "\n") shouldNotContain "\n"
            awaitComplete()
        }
    }

    @Test
    fun processing_update_classifies_statuses() {
        ProcessingUpdate("failed_phase1", null, "boom").isFailure.shouldBeTrue()
        ProcessingUpdate("failed_phase2", null, null).isFailure.shouldBeTrue()
        ProcessingUpdate("failed", null, null).isFailure.shouldBeTrue()
        ProcessingUpdate("completed", null, null).isSuccess.shouldBeTrue()
        ProcessingUpdate("phase1_complete", 1f, null).isSuccess.shouldBeTrue()
        ProcessingUpdate("processing_phase2", 0.2f, null).isTerminal shouldBe false
    }
}
