package com.badmintontracker.shared

import com.badmintontracker.shared.auth.SESSION_KEY
import com.badmintontracker.shared.invites.InviteErrorKind
import com.badmintontracker.shared.invites.InviteException
import com.badmintontracker.shared.localvideo.LocalVideoEntry
import com.badmintontracker.shared.repo.AccountRole
import com.badmintontracker.shared.repo.AuthState
import com.badmintontracker.shared.repo.userFacingMessage
import com.badmintontracker.shared.scoring.MatchScorer
import com.badmintontracker.shared.scoring.MatchSetup
import com.badmintontracker.shared.scoring.ScoringRules
import com.badmintontracker.shared.scoring.Side
import com.badmintontracker.shared.testing.TestSupabase
import com.badmintontracker.shared.testing.jsonResponse
import com.russhwolf.settings.MapSettings
import io.github.jan.supabase.annotations.SupabaseInternal
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.RefreshFailureCause
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.ktor.client.engine.mock.MockEngine
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

/**
 * A sports hall often has no signal, and an access token lives an hour. The
 * phone still holds the session then, so its matches are the coach's as before.
 */
@OptIn(SupabaseInternal::class)
class ExpiredSessionTest {

    /** What reached the tables, as method and token. The server answers like RLS does. */
    private val requests = mutableListOf<Pair<HttpMethod, String>>()
    private var signal = false

    private val engine = MockEngine { request ->
        if (!signal) error("offline")
        val token = request.headers[HttpHeaders.Authorization].orEmpty().removePrefix("Bearer ")
        if (!request.url.encodedPath.contains("/score_logs")) return@MockEngine jsonResponse("[]")
        requests += request.method to token
        when {
            token.startsWith("jwt-") || request.method != HttpMethod.Post -> jsonResponse("[]")
            else -> jsonResponse(
                """{"code":"42501","message":"new row violates row-level security policy"}""",
                HttpStatusCode.Unauthorized,
            )
        }
    }

    private fun session(user: String, lifeLeft: Duration, role: String? = null) = UserSession(
        accessToken = "jwt-$user",
        refreshToken = "refresh-$user",
        expiresIn = 3_600,
        tokenType = "bearer",
        user = UserInfo(
            aud = "authenticated", id = user, email = "$user@example.com",
            appMetadata = role?.let { buildJsonObject { put("account_role", it) } },
        ),
        expiresAt = Clock.System.now() + lifeLeft,
    )

    private fun phoneOf(user: String, role: String? = null) = MapSettings().apply { hold(session(user, (-1).hours, role)) }

    private fun MapSettings.hold(session: UserSession) =
        putString(SESSION_KEY, Json { encodeDefaults = true }.encodeToString(session))

    private suspend fun open(phone: MapSettings) = RallyApp(TestSupabase.config, phone, httpEngine = engine)
        .also { it.client.auth.awaitInitialization() }

    private suspend fun RallyApp.signalReturns(user: String = "u1") {
        signal = true
        client.auth.importSession(session(user, 1.hours), autoRefresh = false)
        settle()
    }

    private fun RallyApp.tokenExpires() = client.auth.setSessionStatus(
        SessionStatus.RefreshFailure(RefreshFailureCause.NetworkError(IllegalStateException("offline"))),
    )

    /**
     * What supabase-kt does on Android when the app leaves the screen and when it
     * returns (`addLifecycleCallbacks` in its SetupPlatform.kt). The refresh that
     * the return starts is not waited for.
     */
    private suspend fun RallyApp.leaveTheScreenAndReturn() {
        client.auth.stopAutoRefreshForCurrentSession()
        client.auth.setSessionStatus(SessionStatus.Initializing)
        settle()
        client.auth.loadFromStorage()
        if (client.auth.sessionStatus.value is SessionStatus.Initializing) {
            client.auth.setSessionStatus(SessionStatus.NotAuthenticated())
        }
        settle()
    }

    /** The account follower runs on its own dispatcher, and here it has nothing to show for it. */
    private suspend fun settle() = withContext(Dispatchers.Default) { delay(200.milliseconds) }

    private fun RallyApp.match(title: String) = scoreLogs.create(title, ScoringRules.BWF_21, MatchSetup(Side.HOME))
    private fun RallyApp.titles() = scoreLogs.logs.value.map { it.title }

    @Test
    fun a_match_scored_after_opening_without_a_signal_is_kept() = runTest {
        val phone = phoneOf("u1")
        val app = open(phone)
        app.authState.first() shouldBe AuthState.AUTHENTICATED
        val match = app.match("In the hall")
        MatchScorer(app.scoreLogs, match.id).score(Side.HOME)
        app.close()

        val restarted = open(phone)
        restarted.scoreLogs.logs.first { it.isNotEmpty() }
        restarted.titles() shouldContainExactly listOf("In the hall")
        restarted.match("The next one")
        restarted.signalReturns()

        restarted.titles() shouldContainExactlyInAnyOrder listOf("In the hall", "The next one")
        restarted.scoreLogs.get(match.id)?.events?.size shouldBe 1
        restarted.close()
    }

    @Test
    fun a_match_stays_on_the_board_when_the_token_expires_during_it() = runTest {
        val app = open(MapSettings())
        app.client.auth.importSession(session("u1", 1.hours), autoRefresh = false)
        var cleared = 0
        app.registerOnAccountCleared { cleared++ }
        val match = app.match("Being scored")
        val scorer = MatchScorer(app.scoreLogs, match.id)
        scorer.score(Side.HOME)

        app.tokenExpires()
        settle()
        scorer.score(Side.AWAY)

        app.scoreLogs.get(match.id)?.events?.size shouldBe 2
        // Jobs that run for the account go on: nobody signed out.
        cleared shouldBe 0
        app.close()
    }

    /**
     * Both ages of the token matter. An expired one ends in a refresh failure, one
     * past most of its hour is refreshed too but reports nothing when that fails.
     */
    @Test
    fun a_phone_that_was_locked_in_the_hall_opens_on_the_same_match() = runTest {
        for (lifeLeft in listOf((-1).hours, 10.minutes)) withClue("life left: $lifeLeft") {
            val phone = MapSettings()
            phone.putString(
                "annotation_labels_cache",
                """{"owner_id":"u1","labels":[{"id":"l1","name":"Good shot","color_key":"green","created_at":"2026-08-24T12:00:00Z"}]}""",
            )
            val app = open(phone)
            app.client.auth.importSession(session("u1", 1.hours), autoRefresh = false)
            app.labels.labels.first { it.isNotEmpty() }
            val shown = mutableListOf<AuthState>()
            val screen = backgroundScope.launch(Dispatchers.Default) { app.authState.collect { shown += it } }
            var cleared = 0
            app.registerOnAccountCleared { cleared++ }
            val match = app.match("Being scored")
            val scorer = MatchScorer(app.scoreLogs, match.id)
            scorer.score(Side.HOME)
            settle()

            phone.hold(session("u1", lifeLeft))
            app.leaveTheScreenAndReturn()
            scorer.score(Side.AWAY)

            app.scoreLogs.get(match.id)?.events?.size shouldBe 2
            app.labels.labels.value.map { it.name } shouldContainExactly listOf("Good shot")
            phone.getStringOrNull("annotation_labels_cache").shouldNotBeNull()
            cleared shouldBe 0
            // Neither the splash nor the sign-in screen: either would close the board.
            shown shouldContainExactly listOf(AuthState.AUTHENTICATED)
            screen.cancel()
            app.close()
        }
    }

    @Test
    fun a_match_deleted_without_a_signal_is_gone_and_stays_gone() = runTest {
        val phone = phoneOf("u1")
        val app = open(phone)
        val match = app.match("Deleted")

        app.scoreLogs.delete(match.id).isFailure shouldBe true
        app.titles().shouldBeEmpty()

        app.signalReturns()
        app.scoreLogs.sync().isSuccess shouldBe true
        app.titles().shouldBeEmpty()
        requests.first() shouldBe (HttpMethod.Delete to "jwt-u1")
        app.close()
    }

    /**
     * The signal is back some seconds before the token is. A request sent then
     * would go out as nobody: reads come back empty, which reads as everything
     * deleted elsewhere, and writes are refused for good.
     */
    @Test
    fun nothing_is_asked_of_the_server_until_the_token_is_back() = runTest {
        val app = open(phoneOf("u1"))
        val deleted = app.match("Deleted")
        app.scoreLogs.delete(deleted.id)
        app.match("In the hall")
        signal = true

        app.scoreLogs.sync().isFailure shouldBe true
        app.titles() shouldContainExactly listOf("In the hall")
        requests.shouldBeEmpty()

        app.signalReturns()
        app.scoreLogs.sync().isSuccess shouldBe true
        requests.map { it.first } shouldContainExactly listOf(HttpMethod.Delete, HttpMethod.Post, HttpMethod.Get)
        requests.map { it.second }.distinct() shouldContainExactly listOf("jwt-u1")
        app.close()
    }

    @Test
    fun a_recording_and_the_labels_are_kept_too() = runTest {
        val phone = phoneOf("u1")
        phone.putString(
            "annotation_labels_cache",
            """{"owner_id":"u1","labels":[{"id":"l1","name":"Good shot","color_key":"green","created_at":"2026-08-24T12:00:00Z"}]}""",
        )
        val app = open(phone)
        app.labels.labels.first { it.isNotEmpty() }
        app.localVideos.add(
            LocalVideoEntry(
                id = "v1", uri = "content://x/v1", displayName = "m.mp4", durationMs = 1000, sizeBytes = 4, addedAtEpochMs = 0,
            ),
        )
        signal = true
        app.labels.refresh().isFailure shouldBe true
        app.labels.labels.value.map { it.name } shouldContainExactly listOf("Good shot")
        app.close()

        val restarted = open(phone)
        restarted.localVideos.entries.first { it.isNotEmpty() }.map { it.id } shouldContainExactly listOf("v1")
        restarted.labels.labels.first { it.isNotEmpty() }.map { it.name } shouldContainExactly listOf("Good shot")
        restarted.close()
    }

    @Test
    fun a_request_that_was_not_sent_reads_as_no_connection() = runTest {
        val app = open(phoneOf("u1"))

        val refused = app.players.refresh().exceptionOrNull()!!
        refused.userFacingMessage("Couldn't load your players.") shouldBe "Couldn't load your players."
        val invite = app.playerAccess.createInvite("p1").exceptionOrNull() as InviteException
        invite.kind shouldBe InviteErrorKind.NETWORK

        // The phone just woke up: the token ran out while nothing was looking.
        app.client.auth.importSession(session("u1", (-1).hours), autoRefresh = false)
        val late = app.players.refresh().exceptionOrNull()!!
        late.userFacingMessage("Couldn't load your players.") shouldBe "Couldn't load your players."
        val lateInvite = app.playerAccess.createInvite("p1").exceptionOrNull() as InviteException
        lateInvite.kind shouldBe InviteErrorKind.NETWORK
        app.close()
    }

    @Test
    fun the_account_is_who_it_was_while_the_token_is_expired() = runTest {
        val app = open(phoneOf("u1", role = "player"))

        app.auth.currentUserId() shouldBe "u1"
        app.auth.currentUserEmail() shouldBe "u1@example.com"
        app.auth.accountRole() shouldBe AccountRole.PLAYER
        app.close()
    }

    @Test
    fun signing_out_without_a_signal_leaves_nothing_of_the_account_on_screen() = runTest {
        val phone = phoneOf("u1")
        val app = open(phone)
        app.match("In the hall")

        app.auth.signOut().isSuccess shouldBe true
        app.scoreLogs.logs.first { it.isEmpty() }
        app.auth.currentUserId() shouldBe null

        // And somebody else on this phone does not get to see it.
        app.signalReturns("u2")
        app.titles().shouldBeEmpty()
        app.close()
    }
}
