package com.badmintontracker.shared.scoring

import com.badmintontracker.shared.players.MatchPlayers
import com.badmintontracker.shared.players.matchPlayers
import com.badmintontracker.shared.testing.TestSupabase
import com.badmintontracker.shared.testing.jsonResponse
import com.russhwolf.settings.MapSettings
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ScoreLogsRepositoryTest {

    private val t0 = Instant.parse("2026-08-27T18:00:00Z")

    /**
     * The internal test-seam constructor, the same shape AnnotationLabelsRepositoryImpl
     * uses. Two things need controlling: the clock, and who the cache thinks it
     * belongs to. The owner matters even in a local-only test - the cache refuses
     * to hand back a payload it cannot match to the signed-in user, so a repository
     * that reports no owner reads back nothing.
     */
    private fun repo(
        settings: MapSettings = MapSettings(),
        owner: String? = "owner-1",
        now: () -> Instant = { t0 },
    ) = ScoreLogsRepository(client = null, settings = settings, now = now, ownerId = { owner })

    private fun ScoreLogsRepository.newMatch() = create(
        title = "Thu League",
        rules = ScoringRules.BWF_21,
        setup = MatchSetup(firstServer = Side.HOME),
    )

    @Test
    fun queued_score_sync_cannot_start_under_the_next_owner() = runTest {
        var owner = "A"
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var requests = 0
        val client = TestSupabase.signedInClient {
            requests++
            started.complete(Unit)
            release.await()
            jsonResponse("[]")
        }
        val subject = ScoreLogsRepository(client, MapSettings(), { t0 }, ownerId = { owner })
        val first = async { subject.sync() }
        started.await()
        val queued = async(start = CoroutineStart.UNDISPATCHED) { subject.sync() }
        owner = "B"
        subject.reloadForCurrentOwner()
        release.complete(Unit)
        first.await()
        queued.await()
        requests shouldBe 1
    }

    @Test
    fun offline_edits_and_pending_deletions_survive_another_accounts_writes() = runTest {
        val settings = MapSettings()
        val first = repo(settings)
        val stay = first.newMatch()
        val remove = first.newMatch()
        first.delete(remove.id)
        val other = repo(settings, owner = "owner-2").newMatch()
        val server = FakeScoreLogsServer()
        val reopened = syncingRepo(server, settings)
        reopened.logs.value shouldBe listOf(stay)
        reopened.sync().getOrThrow()
        server.deletedUrls.single().shouldContain(remove.id)
        repo(settings, owner = "owner-2").logs.value shouldBe listOf(other)
    }

    @Test
    fun old_cache_is_preserved_for_its_owner_even_if_someone_else_writes_first() {
        val settings = MapSettings()
        val log = repo().newMatch()
        val row = Json.encodeToString(ScoreLog.serializer(), log)
        settings.putString("score_logs_cache", """{"owner_id":"owner-1","logs":[{"log":$row,"dirty":true}]}""")
        repo(settings, owner = "owner-2").newMatch()
        repo(settings).logs.value shouldBe listOf(log)
        settings.remove("score_logs_cache")
        repo(settings).logs.value shouldBe listOf(log)
    }

    @Test
    fun pull_cannot_publish_reconcile_or_cache_across_an_owner_change() = runTest {
        val settings = MapSettings()
        var owner = "owner-1"
        var reconciled = false
        val other = repo(settings, owner = "owner-2").newMatch()
        lateinit var repo: ScoreLogsRepository
        val a = repo().newMatch()
        val client = TestSupabase.signedInClient {
            owner = "owner-2"
            repo.reloadForCurrentOwner()
            jsonResponse(Json.encodeToString(ListSerializer(ScoreLog.serializer()), listOf(a)))
        }
        repo = ScoreLogsRepository(client, settings, { t0 }, { owner }, { reconciled = true })
        repo.sync()
        repo.logs.value shouldBe listOf(other)
        repo(settings, owner = owner).logs.value shouldBe listOf(other)
        reconciled shouldBe false
    }

    @Test
    fun a_sign_out_and_return_invalidates_an_earlier_sync_for_the_same_user() = runTest {
        var owner: String? = "owner-1"
        lateinit var subject: ScoreLogsRepository
        val client = TestSupabase.signedInClient {
            owner = null
            subject.reloadForCurrentOwner()
            owner = "owner-1"
            subject.reloadForCurrentOwner()
            jsonResponse(Json.encodeToString(ListSerializer(ScoreLog.serializer()), listOf(repo().newMatch())))
        }
        subject = ScoreLogsRepository(client, MapSettings(), { t0 }, ownerId = { owner })
        subject.sync()
        subject.logs.value.shouldBeEmpty()
    }

    @Test
    fun linked_history_reads_past_a_server_page_with_equal_timestamps() = runTest {
        val log = repo().newMatch()
        val client = TestSupabase.signedInClient { request ->
            val offset = request.url.parameters["offset"]?.toInt() ?: 0
            val data = listOf(log.copy(id = "id-$offset"))
            respond(
                ByteReadChannel(Json.encodeToString(ListSerializer(ScoreLog.serializer()), data)),
                headers = headersOf(
                    HttpHeaders.ContentType to listOf("application/json"),
                    HttpHeaders.ContentRange to listOf("$offset-$offset/2"),
                ),
            )
        }
        val subject = ScoreLogsRepository(client, MapSettings(), { t0 }, ownerId = { "player" })
        subject.refreshLinkedLogs().getOrThrow()
        subject.linkedLogs.value.map { it.id } shouldBe listOf("id-0", "id-1")
    }

    @Test
    fun a_new_match_is_live_with_no_video_and_no_points() {
        val created = repo().newMatch()
        created.status shouldBe ScoreLogStatus.LIVE
        created.videoId.shouldBeNull()
        created.events.shouldBeEmpty()
        created.createdAt shouldBe t0
    }

    @Test
    fun a_new_match_is_readable_immediately_rather_than_after_a_round_trip() {
        // The coach is standing on a court. Nothing here may wait on a network.
        val repo = repo()
        val created = repo.newMatch()
        repo.logs.value.map { it.id } shouldBe listOf(created.id)
        repo.get(created.id) shouldBe created
    }

    @Test
    fun scoring_replaces_the_event_list_wholesale() {
        // Undo and reset both produce a shorter list rather than an inverse
        // operation, so the store takes the list the fold is about to be given.
        val repo = repo()
        val created = repo.newMatch()
        repo.replaceEvents(created.id, listOf(ScoreEvent.PointTo(Side.HOME)))
        repo.get(created.id)?.state()?.currentGame shouldBe SideScore(home = 1, away = 0)
        repo.replaceEvents(created.id, emptyList())
        repo.get(created.id)?.state()?.currentGame shouldBe SideScore.ZERO
    }

    @Test
    fun finishing_a_match_leaves_it_unbound_rather_than_incomplete() {
        // §7.1: a match with no video is a terminal state, not a half-done one.
        val repo = repo()
        val created = repo.newMatch()
        repo.finish(created.id)
        repo.get(created.id)?.status shouldBe ScoreLogStatus.UNBOUND
    }

    @Test
    fun the_first_server_can_be_flipped_until_a_point_is_scored() {
        val repo = repo()
        val created = repo.newMatch()
        repo.setFirstServer(created.id, Side.AWAY)
        repo.get(created.id)?.setup?.firstServer shouldBe Side.AWAY
        repo.get(created.id)?.state()?.server shouldBe Side.AWAY
    }

    @Test
    fun the_first_server_is_fixed_once_a_point_has_been_scored() {
        // The serve is folded from this seed, so flipping it under a scored log
        // would re-attribute every serve already played.
        val repo = repo()
        val created = repo.newMatch()
        repo.replaceEvents(created.id, listOf(ScoreEvent.PointTo(Side.HOME)))
        repo.setFirstServer(created.id, Side.AWAY)
        repo.get(created.id)?.setup?.firstServer shouldBe Side.HOME
    }

    @Test
    fun a_moment_alone_leaves_the_first_server_open() {
        // A label tapped before the first rally says nothing about who serves.
        val repo = repo()
        val created = repo.newMatch()
        repo.replaceEvents(
            created.id,
            listOf(ScoreEvent.Moment("m1", 0, t0, listOf(PointTag("Good shot", "green")), null)),
        )
        repo.setFirstServer(created.id, Side.AWAY)
        repo.get(created.id)?.setup?.firstServer shouldBe Side.AWAY
    }

    @Test
    fun setting_the_first_server_to_what_it_already_is_changes_nothing() {
        var clock = t0
        val repo = repo(now = { clock })
        val created = repo.newMatch()
        clock = t0.plus(kotlin.time.Duration.parse("1m"))
        repo.setFirstServer(created.id, Side.HOME)
        repo.get(created.id)?.updatedAt shouldBe t0
    }

    @Test
    fun a_new_match_names_nobody_and_has_no_format() {
        // The form does not ask. These arrive later, from the details editor.
        val created = repo().newMatch()
        created.homePlayers.shouldBeEmpty()
        created.awayPlayers.shouldBeEmpty()
        created.format.shouldBeNull()
    }

    @Test
    fun updating_details_trims_and_keeps_everything_else() {
        val repo = repo()
        val created = repo.newMatch()
        repo.replaceEvents(created.id, listOf(ScoreEvent.PointTo(Side.HOME)))
        repo.updateDetails(
            created.id, title = "  Club night  ", format = MatchFormat.SINGLES,
            players = MatchPlayers(null, null, listOf("  Coen "), listOf("Marco")),
        )
        val updated = repo.get(created.id)
        updated?.title shouldBe "Club night"
        updated?.format shouldBe MatchFormat.SINGLES
        updated?.homePlayers shouldBe listOf("Coen")
        updated?.awayPlayers shouldBe listOf("Marco")
        updated?.rules shouldBe ScoringRules.BWF_21
        updated?.events shouldBe listOf(ScoreEvent.PointTo(Side.HOME))
    }

    @Test
    fun a_partner_typed_into_a_singles_match_is_not_stored() {
        // The editor keeps the partner on screen while the format is switched back
        // and forth, so what it hands over can hold more names than the format has.
        val repo = repo()
        val created = repo.newMatch()
        repo.updateDetails(
            created.id, title = "Thu", format = MatchFormat.SINGLES,
            players = MatchPlayers(null, null, listOf("Coen", "Ana"), listOf("", "Li")),
        )
        repo.get(created.id)?.homePlayers shouldBe listOf("Coen")
        repo.get(created.id)?.awayPlayers shouldBe emptyList()
    }

    @Test
    fun a_doubles_match_keeps_both_names_on_a_side() {
        val repo = repo()
        val created = repo.newMatch()
        repo.updateDetails(
            created.id, title = "Thu", format = MatchFormat.MIXED_DOUBLES,
            players = MatchPlayers(null, null, listOf("Coen", "Ana"), listOf("Marco", " ")),
        )
        repo.get(created.id)?.homePlayers shouldBe listOf("Coen", "Ana")
        repo.get(created.id)?.awayPlayers shouldBe listOf("Marco")
    }

    @Test
    fun details_can_be_cleared_again() {
        val repo = repo()
        val created = repo.newMatch()
        repo.updateDetails(created.id, "Thu", MatchFormat.DOUBLES, MatchPlayers(null, null, listOf("A", "B"), listOf("C", "D")))
        repo.updateDetails(created.id, "Thu", null, MatchPlayers(null, null, listOf("", ""), listOf("", "")))
        repo.get(created.id)?.format.shouldBeNull()
        repo.get(created.id)?.homePlayers.shouldBeEmpty()
    }

    @Test
    fun updated_details_survive_a_restart() {
        val settings = MapSettings()
        val created = repo(settings).newMatch()
        repo(settings).updateDetails(created.id, "Thu", MatchFormat.DOUBLES, MatchPlayers(null, null, listOf("A", "B"), listOf("C", "D")))
        val reread = repo(settings).get(created.id)
        reread?.format shouldBe MatchFormat.DOUBLES
        reread?.homePlayers shouldBe listOf("A", "B")
    }

    @Test
    fun mutating_a_match_that_is_gone_is_a_no_op() {
        val repo = repo()
        repo.updateDetails("nope", "x", null, MatchPlayers.NONE)
        repo.replaceEvents("nope", listOf(ScoreEvent.PointTo(Side.HOME)))
        repo.finish("nope")
        repo.logs.value.shouldBeEmpty()
    }

    @Test
    fun matches_are_newest_first() {
        val settings = MapSettings()
        val first = repo(settings).newMatch()
        val second = repo(settings, now = { t0 + 1.hours }).newMatch()
        repo(settings).logs.value.map { it.id } shouldBe listOf(second.id, first.id)
    }

    @Test
    fun a_match_survives_the_app_being_killed_mid_game() {
        // The whole reason this store is local-first: the phone is in a bag between
        // games and the process does not survive it.
        val settings = MapSettings()
        val created = repo(settings).newMatch()
        repo(settings).replaceEvents(
            created.id, listOf(ScoreEvent.PointTo(Side.HOME), ScoreEvent.PointTo(Side.AWAY))
        )
        repo(settings).get(created.id)?.state()?.currentGame shouldBe SideScore(home = 1, away = 1)
    }

    @Test
    fun another_accounts_matches_are_never_handed_back() {
        // Settings has no per-user namespacing and nothing guarantees a sign-out
        // hook runs before the next launch - a session can simply expire. So the
        // owner travels inside the payload, and a mismatch shows nothing.
        val settings = MapSettings()
        repo(settings, owner = "owner-1").newMatch()
        repo(settings, owner = "owner-2").logs.value.shouldBeEmpty()
    }

    @Test
    fun a_cache_with_no_owner_is_treated_as_a_mismatch() {
        // Signed out, or a payload written by a build before this scoping existed.
        // Same answer either way: an empty list beats leaking match names.
        val settings = MapSettings()
        repo(settings, owner = "owner-1").newMatch()
        repo(settings, owner = null).logs.value.shouldBeEmpty()
    }

    @Test
    fun the_cache_is_read_again_once_the_session_arrives() {
        // The bug this closes, reproduced on a real phone: supabase-kt restores the
        // session asynchronously, so a cold start builds this store before there is
        // anyone to read the cache for. Loading once at construction left every
        // match on the device invisible until the next write.
        val settings = MapSettings()
        repo(settings, owner = "owner-1").newMatch()

        var owner: String? = null
        val cold = ScoreLogsRepository(client = null, settings = settings, now = { t0 }, ownerId = { owner })
        cold.logs.value.shouldBeEmpty()

        owner = "owner-1"
        cold.reloadForCurrentOwner()
        cold.logs.value.map { it.title } shouldBe listOf("Thu League")
    }

    @Test
    fun signing_out_clears_what_is_on_screen() {
        // The other half of the same re-read: an owner that goes away is a mismatch
        // like any other, so the list empties rather than keeping one coach's match
        // names up while the next one signs in.
        val settings = MapSettings()
        var owner: String? = "owner-1"
        val repo = ScoreLogsRepository(client = null, settings = settings, now = { t0 }, ownerId = { owner })
        repo.newMatch()
        repo.logs.value.shouldHaveSize(1)

        owner = null
        repo.reloadForCurrentOwner()
        repo.logs.value.shouldBeEmpty()
    }

    @Test
    fun a_write_while_the_session_is_still_restoring_does_not_orphan_the_cache() {
        // persist stamps the owner onto the payload. Stamping an unknown one would
        // make every match on the phone permanently unreadable, which is worse than
        // anything the write itself was trying to record.
        val settings = MapSettings()
        var owner: String? = "owner-1"
        val first = ScoreLogsRepository(client = null, settings = settings, now = { t0 }, ownerId = { owner })
        val log = first.newMatch()

        owner = null
        first.replaceEvents(log.id, listOf(ScoreEvent.PointTo(Side.HOME)))

        owner = "owner-1"
        val reopened = ScoreLogsRepository(client = null, settings = settings, now = { t0 }, ownerId = { owner })
        reopened.logs.value.map { it.title } shouldBe listOf("Thu League")
    }

    @Test
    fun a_write_before_the_session_has_restored_does_not_wipe_the_cache() {
        // A cold start builds this store with nobody signed in, so it holds an
        // empty list while the real one sits on disk. The analyze pipeline
        // re-attaches at launch and calls attachVideo before the session is back;
        // persisting what was in memory replaced every match on the phone with [].
        val settings = MapSettings()
        val before = repo(settings, owner = "owner-1").newMatch()

        var owner: String? = null
        val cold = ScoreLogsRepository(client = null, settings = settings, now = { t0 }, ownerId = { owner })
        cold.attachVideo(before.id, "video-1")
        cold.replaceEvents("not-here", listOf(ScoreEvent.PointTo(Side.HOME)))

        owner = "owner-1"
        val reopened = ScoreLogsRepository(client = null, settings = settings, now = { t0 }, ownerId = { owner })
        reopened.logs.value.map { it.id } shouldBe listOf(before.id)
    }

    @Test
    fun a_write_after_the_session_has_restored_lands_on_the_restored_matches() {
        // The other ordering of the same race: the session arrives, nothing has
        // called sync yet, and a write comes in. It has to be applied to what is
        // on disk for this owner, not to the empty list read at construction.
        val settings = MapSettings()
        val first = repo(settings, owner = "owner-1").newMatch()
        val second = repo(settings, owner = "owner-1", now = { t0 + 1.hours }).newMatch()

        var owner: String? = null
        val cold = ScoreLogsRepository(client = null, settings = settings, now = { t0 }, ownerId = { owner })
        owner = "owner-1"
        cold.attachVideo(first.id, "video-1")

        cold.get(first.id)?.videoId shouldBe "video-1"
        val reopened = repo(settings, owner = "owner-1")
        reopened.logs.value.map { it.id } shouldBe listOf(second.id, first.id)
        reopened.get(first.id)?.status shouldBe ScoreLogStatus.BOUND
    }

    @Test
    fun an_unreadable_cache_yields_an_empty_list_rather_than_a_crash() {
        // Same contract as LocalVideoRepository.load: a payload this build cannot
        // decode must not take the whole match list down with it.
        val settings = MapSettings().apply { putString("score_logs_cache", "{ not json") }
        repo(settings).logs.value.shouldBeEmpty()
    }

    @Test
    fun removing_a_match_locally_takes_it_out_of_the_list() {
        val repo = repo()
        val created = repo.newMatch()
        repo.removeLocally(created.id)
        repo.logs.value.shouldBeEmpty()
        repo.get(created.id).shouldBeNull()
    }

    @Test
    fun attaching_a_video_binds_the_match_and_survives_a_relaunch() {
        val settings = MapSettings()
        val created = repo(settings).newMatch()
        repo(settings).attachVideo(created.id, "vid-1")

        val reopened = repo(settings).get(created.id)
        reopened?.videoId shouldBe "vid-1"
        reopened?.status shouldBe ScoreLogStatus.BOUND
    }

    @Test
    fun detaching_leaves_the_match_unbound_and_keeps_every_point() {
        // The whole reason score_logs owns the foreign key: delete_match cascades
        // rally_annotations away, so this row is where the coach's courtside work
        // still exists once the video is gone.
        val repo = repo()
        val created = repo.newMatch()
        repo.replaceEvents(created.id, listOf(ScoreEvent.PointTo(Side.HOME)))
        repo.attachVideo(created.id, "vid-1")

        repo.detachVideo(created.id)

        val after = repo.get(created.id)
        after?.videoId.shouldBeNull()
        after?.status shouldBe ScoreLogStatus.UNBOUND
        after?.state()?.currentGame shouldBe SideScore(home = 1, away = 0)
    }

    @Test
    fun attaching_or_detaching_a_match_that_is_gone_is_a_no_op() {
        val repo = repo()
        repo.attachVideo("nope", "vid-1")
        repo.detachVideo("nope")
        repo.logs.value.shouldBeEmpty()
    }

    /**
     * A fake server that keeps whatever was last upserted and hands it back on the
     * next read. Echoing rather than returning a canned list is what makes the
     * push-then-pull round trip in [sync] testable at all: a mock that always
     * replies with an empty array would report every pushed row as unacknowledged.
     */
    private class FakeScoreLogsServer {
        var rows: String = "[]"
        var failWith: HttpStatusCode? = null
        /** False to accept a write and still not return the row, which is what an
         *  unacknowledged match looks like from the client's side. */
        var echoPosts: Boolean = true
        val requests = mutableListOf<Pair<String, String>>()
        val deletedUrls = mutableListOf<String>()

        suspend fun client() = TestSupabase.signedInClient { request ->
            val body = (request.body as? TextContent)?.text ?: ""
            requests += request.method.value to body
            if (request.method == HttpMethod.Delete) deletedUrls += request.url.toString()
            val failure = failWith
            when {
                failure != null -> jsonResponse("""{"message":"nope"}""", status = failure)
                request.method == HttpMethod.Get -> jsonResponse(rows)
                request.method == HttpMethod.Post -> {
                    if (echoPosts) rows = body
                    jsonResponse("[]")
                }
                request.method == HttpMethod.Delete -> {
                    // Honest about what a delete does, or a confirmed delete would
                    // come straight back in the pull that follows it.
                    val url = request.url.toString()
                    val kept = Json.parseToJsonElement(rows).jsonArray.filterNot {
                        url.contains(it.jsonObject.getValue("id").jsonPrimitive.content)
                    }
                    rows = JsonArray(kept).toString()
                    jsonResponse("[]")
                }
                else -> jsonResponse("[]")
            }
        }

        fun posts() = requests.filter { it.first == "POST" }
    }

    private suspend fun syncingRepo(server: FakeScoreLogsServer, settings: MapSettings = MapSettings()) =
        ScoreLogsRepository(server.client(), settings, now = { t0 }, ownerId = { "owner-1" })

    private suspend fun syncingRepo(
        server: FakeScoreLogsServer,
        onSynced: (Set<String>) -> Unit,
    ) = ScoreLogsRepository(
        server.client(), MapSettings(), now = { t0 }, ownerId = { "owner-1" }, onSynced = onSynced,
    )

    @Test
    fun the_synced_set_names_every_match_this_account_has() = runTest {
        val server = FakeScoreLogsServer()
        var seen: Set<String>? = null
        val repo = syncingRepo(server) { seen = it }
        val created = repo.newMatch()

        repo.sync().isSuccess shouldBe true

        seen shouldBe setOf(created.id)
    }

    @Test
    fun a_match_the_server_has_not_acknowledged_is_not_reported_as_gone() = runTest {
        // The dangerous case, and the reason the set is read AFTER persist rather
        // than from the server response. A consumer treats absence as deletion:
        // RallyApp detaches any local video whose match is not in this set. If a
        // match created courtside and not yet acknowledged were missing from it, a
        // coach would come back from a bad signal to find his video unbound from
        // the match he filmed it for.
        val server = FakeScoreLogsServer()
        var seen: Set<String>? = null
        val repo = syncingRepo(server) { seen = it }
        val created = repo.newMatch()
        server.echoPosts = false

        repo.sync().isSuccess shouldBe true

        seen shouldBe setOf(created.id)
    }


    @Test
    fun syncing_pushes_local_matches_and_then_stops_pushing_them() = runTest {
        val server = FakeScoreLogsServer()
        val repo = syncingRepo(server)
        val created = repo.newMatch()

        repo.sync().isSuccess shouldBe true

        server.posts().shouldHaveSize(1)
        server.posts().first().second.shouldContain(created.id)
        server.posts().first().second.shouldContain(""""title":"Thu League"""")

        // Nothing is dirty any more, so a second sync sends no rows at all. Without
        // this the app re-uploads every match it has ever scored on every refresh.
        repo.sync().isSuccess shouldBe true
        server.posts().shouldHaveSize(1)
    }

    @Test
    fun a_binding_is_pushed_to_the_server_like_any_other_change() = runTest {
        // It is only ever written after CREATE_ROW, so by the time this pushes, the
        // videos row the foreign key points at exists.
        val server = FakeScoreLogsServer()
        val repo = syncingRepo(server)
        val created = repo.newMatch()
        repo.sync().isSuccess shouldBe true

        repo.attachVideo(created.id, "vid-1")
        repo.sync().isSuccess shouldBe true

        server.posts().shouldHaveSize(2)
        server.posts().last().second.shouldContain(""""video_id":"vid-1"""")
        server.posts().last().second.shouldContain(""""status":"bound"""")
    }

    @Test
    fun syncing_pulls_matches_this_device_has_never_seen() = runTest {
        // A match scored before a reinstall, or on the coach's other phone.
        val server = FakeScoreLogsServer()
        server.rows = """
            [{"id":"remote-1","video_id":null,"title":"Club night",
              "rules":{"points_to_win":21,"win_by":2,"cap":30,"interval_at":11,"games_to_win":2,"change_ends_at":11},
              "setup":{"first_server":"home"},
              "events":[{"type":"point","side":"home"}],
              "status":"unbound",
              "created_at":"2026-08-26T18:00:00Z","updated_at":"2026-08-26T18:00:00Z"}]
        """.trimIndent()
        val repo = syncingRepo(server)

        repo.sync().isSuccess shouldBe true

        repo.logs.value.map { it.id } shouldBe listOf("remote-1")
        repo.get("remote-1")?.state()?.currentGame shouldBe SideScore(home = 1, away = 0)
    }

    @Test
    fun a_point_scored_while_the_sync_was_in_flight_is_not_lost() = runTest {
        // The sharpest edge in this class. The push goes out, and between it and the
        // pull landing the coach scores. The pulled row is the pre-point version we
        // ourselves just sent, and taking it would silently un-score a rally.
        // One repository, not two: the race is inside a single instance, and a
        // second one over the same Settings would simply be reading a stale copy.
        // lateinit because the handler has to reach the repository that owns it.
        var rows = "[]"
        var scoredMidFlight = false
        lateinit var repo: ScoreLogsRepository
        lateinit var createdId: String

        val client = TestSupabase.signedInClient { request ->
            val body = (request.body as? TextContent)?.text ?: ""
            when (request.method) {
                HttpMethod.Get -> {
                    if (!scoredMidFlight) {
                        scoredMidFlight = true
                        repo.replaceEvents(createdId, listOf(ScoreEvent.PointTo(Side.HOME)))
                    }
                    jsonResponse(rows)
                }
                else -> { rows = body; jsonResponse("[]") }
            }
        }
        repo = ScoreLogsRepository(client, MapSettings(), now = { t0 }, ownerId = { "owner-1" })
        createdId = repo.newMatch().id

        repo.sync().isSuccess shouldBe true

        repo.get(createdId)?.state()?.currentGame shouldBe SideScore(home = 1, away = 0)
    }

    @Test
    fun a_failed_sync_drops_nothing_and_retries_next_time() = runTest {
        // No signal is the normal case in a sports hall, not the exception.
        val server = FakeScoreLogsServer()
        val repo = syncingRepo(server)
        val created = repo.newMatch()
        server.failWith = HttpStatusCode.InternalServerError

        repo.sync().isFailure shouldBe true
        repo.logs.value.map { it.id } shouldBe listOf(created.id)

        server.failWith = null
        server.requests.clear()
        repo.sync().isSuccess shouldBe true
        // Still dirty after the failure, so the retry actually carries the match.
        server.posts().first().second.shouldContain(created.id)
    }

    @Test
    fun deleting_removes_a_match_locally_even_when_the_server_call_fails() = runTest {
        // Deliberate. The row is the user's own and the gesture is explicit, so a
        // match that reappears after a failed delete is a worse outcome than a
        // server row the next sync will not resurrect: removeLocally drops it from
        // the cache, and the pull only ever adds rows the server still returns.
        val server = FakeScoreLogsServer()
        val repo = syncingRepo(server)
        val created = repo.newMatch()
        server.failWith = HttpStatusCode.InternalServerError

        repo.delete(created.id).isFailure shouldBe true
        repo.logs.value.shouldBeEmpty()
        repo.get(created.id).shouldBeNull()
    }

    @Test
    fun a_match_deleted_without_signal_stays_deleted_after_the_next_sync() = runTest {
        // The delete gesture removes the match from the phone whether or not the
        // server heard about it. The pull then re-added it, because to the merge a
        // server row with no local copy is simply a match this device has not seen.
        val server = FakeScoreLogsServer()
        val settings = MapSettings()
        val repo = syncingRepo(server, settings)
        val created = repo.newMatch()
        repo.sync().isSuccess shouldBe true

        server.failWith = HttpStatusCode.InternalServerError
        repo.delete(created.id).isFailure shouldBe true

        server.failWith = null
        repo.sync().isSuccess shouldBe true

        repo.logs.value.shouldBeEmpty()
        // And it survives a relaunch, which is the form the coach actually meets.
        syncingRepo(server, settings).logs.value.shouldBeEmpty()
    }

    @Test
    fun a_delete_the_server_never_heard_is_sent_again_on_the_next_sync() = runTest {
        val server = FakeScoreLogsServer()
        val repo = syncingRepo(server)
        val created = repo.newMatch()
        repo.sync().isSuccess shouldBe true

        server.failWith = HttpStatusCode.InternalServerError
        repo.delete(created.id)
        server.deletedUrls.clear()

        server.failWith = null
        repo.sync().isSuccess shouldBe true
        server.deletedUrls.single().shouldContain(created.id)

        // Once acknowledged it is not sent a third time.
        server.deletedUrls.clear()
        repo.sync().isSuccess shouldBe true
        server.deletedUrls.shouldBeEmpty()
    }

    @Test
    fun a_pending_delete_is_retried_by_a_relaunched_app() = runTest {
        val server = FakeScoreLogsServer()
        val settings = MapSettings()
        val repo = syncingRepo(server, settings)
        val created = repo.newMatch()
        repo.sync().isSuccess shouldBe true
        server.failWith = HttpStatusCode.InternalServerError
        repo.delete(created.id)
        server.deletedUrls.clear()

        server.failWith = null
        syncingRepo(server, settings).sync().isSuccess shouldBe true
        server.deletedUrls.single().shouldContain(created.id)
    }

    @Test
    fun a_pull_longer_than_one_response_does_not_drop_the_matches_past_it() = runTest {
        // Truncation is worse here than in a read-only list: sync treats a clean
        // local match the server did not return as deleted elsewhere, removes it,
        // and reports the shortened set to onSynced, which detaches videos.
        val total = 1_200
        val all = (0 until total).map { i ->
            ScoreLog(
                id = "log-$i", videoId = null, title = "Match $i",
                rules = ScoringRules.BWF_21,
                setup = MatchSetup(firstServer = Side.HOME),
                events = emptyList(), status = ScoreLogStatus.UNBOUND,
                createdAt = t0, updatedAt = t0,
            )
        }
        val client = TestSupabase.signedInClient { request ->
            val offset = request.url.parameters["offset"]?.toInt() ?: 0
            val limit = minOf(request.url.parameters["limit"]?.toInt() ?: 1_000, 1_000)
            val page = all.drop(offset).take(limit)
            respond(
                content = ByteReadChannel(Json.encodeToString(ListSerializer(ScoreLog.serializer()), page)),
                status = HttpStatusCode.OK,
                headers = headersOf(
                    HttpHeaders.ContentType to listOf("application/json"),
                    HttpHeaders.ContentRange to listOf("$offset-${offset + page.size - 1}/$total"),
                ),
            )
        }
        var synced: Set<String>? = null
        val repo = ScoreLogsRepository(
            client, MapSettings(), now = { t0 }, ownerId = { "owner-1" }, onSynced = { synced = it },
        )

        repo.sync().isSuccess shouldBe true

        repo.logs.value shouldHaveSize total
        synced?.size shouldBe total
    }

    private val marco = MatchPlayers("player-marco", null, emptyList(), emptyList())

    @Test
    fun assigning_players_marks_the_match_dirty_and_keeps_everything_else() {
        val repo = repo()
        val created = repo.newMatch()
        repo.replaceEvents(created.id, listOf(ScoreEvent.PointTo(Side.HOME)))

        repo.assignPlayers(created.id, MatchPlayers("player-marco", null, emptyList(), listOf(" Jo ")))

        val updated = repo.get(created.id)
        updated?.homePlayerId shouldBe "player-marco"
        updated?.awayPlayerId.shouldBeNull()
        updated?.awayPlayers shouldBe listOf("Jo")
        updated?.title shouldBe "Thu League"
        updated?.events shouldBe listOf(ScoreEvent.PointTo(Side.HOME))
        updated?.matchPlayers shouldBe MatchPlayers("player-marco", null, emptyList(), listOf("Jo"))
    }

    @Test
    fun updating_details_writes_the_names_and_the_ids_in_one_edit() {
        // One edit, one dirty row, one upsert: the database checks the ids and the
        // names together, so they must never be written apart.
        var clock = t0
        val repo = repo(now = { clock })
        val created = repo.newMatch()
        clock = t0 + 1.hours

        repo.updateDetails(created.id, "Club night", MatchFormat.SINGLES, marco)

        val updated = repo.get(created.id)
        updated?.homePlayerId shouldBe "player-marco"
        updated?.title shouldBe "Club night"
        updated?.format shouldBe MatchFormat.SINGLES
        updated?.updatedAt shouldBe clock
    }

    @Test
    fun an_assignment_survives_a_restart() {
        val settings = MapSettings()
        val created = repo(settings).newMatch()
        repo(settings).assignPlayers(created.id, marco)
        repo(settings).get(created.id)?.homePlayerId shouldBe "player-marco"
    }

    @Test
    fun the_upsert_sends_cleared_assignment_columns_explicitly() = runTest {
        // supabase-kt's own Json sets only ignoreUnknownKeys, so a property still at
        // its default is left out of the request body, and an upsert that leaves a
        // column out keeps the old value on the server: a profile the coach removed
        // would come back at the next pull. This goes through a real client for that
        // reason; a repository with no client never encodes through that Json.
        val server = FakeScoreLogsServer()
        val repo = syncingRepo(server)
        val created = repo.newMatch()
        repo.assignPlayers(created.id, marco)
        repo.sync().isSuccess shouldBe true
        server.posts().last().second.shouldContain(""""home_player_id":"player-marco"""")

        repo.assignPlayers(created.id, MatchPlayers(null, null, listOf("Jo"), emptyList()))
        repo.sync().isSuccess shouldBe true

        val body = server.posts().last().second
        body.shouldContain(""""home_player_id":null""")
        body.shouldContain(""""away_player_id":null""")
        body.shouldContain(""""home_players":["Jo"]""")
        body.shouldContain(""""away_players":[]""")
        body.shouldContain(""""format":null""")
    }

    @Test
    fun forget_player_rewrites_and_dirties_every_cached_log() = runTest {
        val server = FakeScoreLogsServer()
        val repo = syncingRepo(server)
        val home = repo.newMatch()
        val away = repo.newMatch()
        val unrelated = repo.newMatch()
        repo.assignPlayers(home.id, marco)
        repo.assignPlayers(away.id, MatchPlayers(null, "player-marco", listOf("Coen"), emptyList()))
        repo.assignPlayers(unrelated.id, MatchPlayers("player-ana", null, emptyList(), emptyList()))
        repo.sync().isSuccess shouldBe true
        server.requests.clear()

        repo.forgetPlayer("player-marco", "Marco")

        repo.get(home.id)?.matchPlayers shouldBe MatchPlayers(null, null, listOf("Marco"), emptyList())
        repo.get(away.id)?.matchPlayers shouldBe MatchPlayers(null, null, listOf("Coen"), listOf("Marco"))
        repo.get(unrelated.id)?.homePlayerId shouldBe "player-ana"
        repo.sync().isSuccess shouldBe true
        // Only the two rewritten matches go out again; the third is not restamped.
        val pushed = server.posts().single().second
        pushed.shouldContain(home.id)
        pushed.shouldContain(away.id)
        pushed.shouldNotContain(unrelated.id)
    }

    @Test
    fun pending_deletes_are_chunked_at_100_ids_per_request() = runTest {
        val server = FakeScoreLogsServer()
        val settings = MapSettings()
        val repo = syncingRepo(server, settings)
        val ids = List(205) { repo.newMatch().id }
        repo.sync().isSuccess shouldBe true

        server.failWith = HttpStatusCode.InternalServerError
        ids.forEach { repo.delete(it) }
        server.deletedUrls.clear()

        server.failWith = null
        repo.sync().isSuccess shouldBe true

        // 205 deletes -> 3 chunks (100 + 100 + 5).
        server.deletedUrls.shouldHaveSize(3)
        // Second sync issues no more deletes.
        server.deletedUrls.clear()
        repo.sync().isSuccess shouldBe true
        server.deletedUrls.shouldBeEmpty()
    }

    @Test
    fun permanent_upsert_rejection_quarantines_bad_row_without_bricking_valid_rows() = runTest {
        val accepted = linkedMapOf<String, JsonObject>()
        var postCalls = 0
        val badTitle = "POISON-ROW"
        val client = TestSupabase.signedInClient { request ->
            when (request.method) {
                HttpMethod.Get -> jsonResponse(JsonArray(accepted.values.toList()).toString())
                HttpMethod.Post -> {
                    postCalls++
                    val body = (request.body as TextContent).text
                    if (body.contains(badTitle)) {
                        jsonResponse(
                            """{"code":"42501","message":"new row violates row-level security policy"}""",
                            HttpStatusCode.Forbidden,
                        )
                    } else {
                        val rows = Json.parseToJsonElement(body).jsonArray.map { it.jsonObject }
                        rows.forEach { accepted[it.getValue("id").jsonPrimitive.content] = it }
                        jsonResponse("[]")
                    }
                }
                else -> jsonResponse("[]")
            }
        }
        val repo = ScoreLogsRepository(client, MapSettings(), now = { t0 }, ownerId = { "owner-1" })
        val bad = repo.create(badTitle, ScoringRules.BWF_21, MatchSetup(firstServer = Side.HOME))
        val good = repo.create("Good match", ScoringRules.BWF_21, MatchSetup(firstServer = Side.HOME))

        repo.sync().isSuccess shouldBe true
        // Valid row synced despite bad row being rejected in the batch.
        accepted.keys shouldBe setOf(good.id)
        // Local bad row kept in memory so coach doesn't lose courtside edits.
        repo.get(bad.id)?.title shouldBe badTitle

        // Next sync does NOT keep re-pushing the quarantined bad row.
        val postsBefore = postCalls
        repo.sync().isSuccess shouldBe true
        postCalls shouldBe postsBefore

        // Editing the bad row clears quarantine so it pushes cleanly once fixed.
        repo.updateDetails(bad.id, "Fixed match", null, MatchPlayers.NONE)
        repo.sync().isSuccess shouldBe true
        accepted.keys shouldBe setOf(good.id, bad.id)
    }

    @Test
    fun p0001_belongs_to_another_coach_rejection_quarantines_only_offending_score_log() = runTest {
        val accepted = linkedMapOf<String, JsonObject>()
        var postCalls = 0
        val foreignVideoId = "11111111-0000-0000-0000-000000000001"
        val client = TestSupabase.signedInClient { request ->
            when (request.method) {
                HttpMethod.Get -> jsonResponse(JsonArray(accepted.values.toList()).toString())
                HttpMethod.Post -> {
                    postCalls++
                    val body = (request.body as TextContent).text
                    if (body.contains(foreignVideoId)) {
                        jsonResponse(
                            """{"code":"P0001","message":"video $foreignVideoId belongs to another coach"}""",
                            HttpStatusCode.BadRequest,
                        )
                    } else {
                        val rows = Json.parseToJsonElement(body).jsonArray.map { it.jsonObject }
                        rows.forEach { accepted[it.getValue("id").jsonPrimitive.content] = it }
                        jsonResponse("[]")
                    }
                }
                else -> jsonResponse("[]")
            }
        }
        val repo = ScoreLogsRepository(client, MapSettings(), now = { t0 }, ownerId = { "owner-1" })
        val offending = repo.create("Cross-tenant bound", ScoringRules.BWF_21, MatchSetup(firstServer = Side.HOME))
        repo.attachVideo(offending.id, foreignVideoId)
        val good1 = repo.create("Good match 1", ScoringRules.BWF_21, MatchSetup(firstServer = Side.HOME))
        val good2 = repo.create("Good match 2", ScoringRules.BWF_21, MatchSetup(firstServer = Side.HOME))

        repo.sync().isSuccess shouldBe true
        accepted.keys shouldBe setOf(good1.id, good2.id)
        repo.get(offending.id)?.videoId shouldBe foreignVideoId

        val postsBefore = postCalls
        repo.sync().isSuccess shouldBe true
        postCalls shouldBe postsBefore

        // Detaching the foreign video clears quarantine and lets it sync cleanly.
        repo.detachVideo(offending.id)
        repo.sync().isSuccess shouldBe true
        accepted.keys shouldBe setOf(good1.id, good2.id, offending.id)
    }

    @Test
    fun corrupt_score_logs_cache_is_backed_up_before_falling_back_to_empty() {
        val settings = MapSettings().apply { putString("score_logs_cache:owner-1", "{ corrupt json") }
        repo(settings).logs.value.shouldBeEmpty()
        settings.getStringOrNull("score_logs_cache:owner-1:corrupt") shouldBe "{ corrupt json"
    }

    @Test
    fun sync_propagates_cancellation_exception() = runTest {
        val gate = CompletableDeferred<Unit>()
        val client = TestSupabase.signedInClient {
            gate.await()
            jsonResponse("[]")
        }
        val repo = ScoreLogsRepository(client, MapSettings(), now = { t0 }, ownerId = { "owner-1" })
        val job = async { repo.sync() }
        testScheduler.runCurrent()
        job.cancel(CancellationException("stop"))
        assertFailsWith<CancellationException> { job.await() }
    }

    @Test
    fun onSynced_runs_outside_lock_so_callbacks_cannot_deadlock_when_reentering() = runTest {
        val server = FakeScoreLogsServer()
        lateinit var repo: ScoreLogsRepository
        var reentered = false
        repo = ScoreLogsRepository(
            server.client(),
            MapSettings(),
            now = { t0 },
            ownerId = { "owner-1" },
            onSynced = {
                // Re-acquiring lock (via create) would deadlock on a non-reentrant lock
                // like iOS NSLock / SyncLock if onSynced ran while holding lock.
                repo.create("Follow-up", ScoringRules.BWF_21, MatchSetup(firstServer = Side.HOME))
                reentered = true
            },
        )
        repo.newMatch()
        repo.sync().isSuccess shouldBe true
        reentered shouldBe true
    }
}
