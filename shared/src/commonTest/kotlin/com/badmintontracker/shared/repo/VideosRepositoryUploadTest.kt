@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.badmintontracker.shared.repo

import app.cash.turbine.test
import com.badmintontracker.shared.auth.HeldSessionManager
import com.badmintontracker.shared.testing.TestSupabase
import com.russhwolf.settings.MapSettings
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.annotations.SupabaseInternal
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.SettingsSessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.RefreshFailureCause
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.storage.Storage
import io.github.jan.supabase.storage.resumable.Fingerprint
import io.github.jan.supabase.storage.resumable.MemoryResumableCache
import io.github.jan.supabase.storage.resumable.ResumableCacheEntry
import io.kotest.assertions.withClue
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.Headers
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val UID = "user-1"
private const val VIDEO_ID = "vid-1"
private val BYTES = ByteArray(4) { it.toByte() }
private const val TUS_SESSION_URL = "https://test.supabase.co/storage/v1/upload/resumable/session-1"

private suspend fun SupabaseClient.signInAs(uid: String) {
    // Auth restores its stored session on a coroutine of its own, and finding
    // none it sets NotAuthenticated. Importing before that has finished is a
    // race the import can lose: the upload then fails with "Not signed in",
    // about one run in several hundred.
    auth.awaitInitialization()
    auth.importSession(
        UserSession(
            accessToken = "test-token",
            refreshToken = "test-refresh",
            expiresIn = 3_600,
            tokenType = "Bearer",
            user = UserInfo(aud = "authenticated", id = uid),
        ),
        autoRefresh = false,
    )
}

/**
 * Mocks the two TUS calls a happy-path upload makes: POST creates the session
 * (201 + Location), PATCH uploads the single chunk (204 + Upload-Offset).
 */
private fun tusHandler(onCreate: (HttpRequestData) -> Unit = {}): suspend io.ktor.client.engine.mock.MockRequestHandleScope.(HttpRequestData) -> io.ktor.client.request.HttpResponseData = { request ->
    when {
        request.method == HttpMethod.Post && request.url.encodedPath.endsWith("/upload/resumable") -> {
            onCreate(request)
            respond(
                content = ByteReadChannel(""),
                status = HttpStatusCode.Created,
                headers = headersOf("Location", TUS_SESSION_URL),
            )
        }
        request.method == HttpMethod.Patch -> respond(
            content = ByteReadChannel(""),
            status = HttpStatusCode.NoContent,
            headers = headersOf("Upload-Offset", BYTES.size.toString()),
        )
        else -> error("Unexpected request: ${request.method} ${request.url}")
    }
}

@OptIn(SupabaseInternal::class)
class VideosRepositoryUploadTest {

    @Test
    fun upload_recovers_from_poisoned_expired_tus_cache_entry() = runTest {
        // Older builds cached the TUS content type as the literal string "null"
        // (supabase-kt stores contentType.toString()). Resuming such an entry after
        // its 1-day expiry throws BadContentTypeFormatException("Bad Content-Type
        // format: null") — the exact failure behind the re-analyze bug.
        val cache = MemoryResumableCache()
        val client = TestSupabase.client(resumableCache = cache, handler = tusHandler())
        client.signInAs(UID)
        cache.set(
            Fingerprint(VIDEO_ID, BYTES.size.toLong()),
            ResumableCacheEntry(
                url = TUS_SESSION_URL,
                path = "$UID/$VIDEO_ID.mp4",
                bucketId = "videos",
                expiresAt = Clock.System.now() - 1.days,
                upsert = false,
                contentType = "null",
            ),
        )
        val repo = VideosRepositoryImpl(client)
        val states = repo.uploadVideo(VIDEO_ID, BYTES.size.toLong()) { ByteReadChannel(BYTES) }.toList()
        states.last() shouldBe UploadState.Done
    }

    @Test
    fun upload_creates_tus_session_with_upsert() = runTest {
        // Re-analyze re-uploads to the same storage path; without x-upsert the
        // create call 409s ("Specified path already exists") once the first
        // upload completed.
        var createHeaders: Headers? = null
        val client = TestSupabase.client(
            resumableCache = MemoryResumableCache(),
            handler = tusHandler(onCreate = { createHeaders = it.headers }),
        )
        client.signInAs(UID)
        val repo = VideosRepositoryImpl(client)
        val states = repo.uploadVideo(VIDEO_ID, BYTES.size.toLong()) { ByteReadChannel(BYTES) }.toList()
        states.last() shouldBe UploadState.Done
        createHeaders.shouldNotBeNull()["x-upsert"] shouldBe "true"
    }

    @Test
    fun resume_of_an_already_complete_upload_reports_done() = runTest {
        // Crash window: the app died after the last chunk uploaded but before the
        // TUS cache entry was removed. Resuming within the entry's 1-day lifetime
        // makes supabase-kt throw IllegalStateException("File already uploaded")
        // — but the file IS in storage, so the upload must report Done, not fail
        // every retry until the entry expires.
        val cache = MemoryResumableCache()
        val client = TestSupabase.client(resumableCache = cache) { request ->
            when {
                // TUS HEAD: server already holds every byte.
                request.method == HttpMethod.Head -> respond(
                    content = ByteReadChannel(""),
                    status = HttpStatusCode.OK,
                    headers = headersOf("Upload-Offset", BYTES.size.toString()),
                )
                else -> error("Unexpected request: ${request.method} ${request.url}")
            }
        }
        client.signInAs(UID)
        cache.set(
            Fingerprint(VIDEO_ID, BYTES.size.toLong()),
            ResumableCacheEntry(
                url = TUS_SESSION_URL,
                path = "$UID/$VIDEO_ID.mp4",
                bucketId = "videos",
                expiresAt = Clock.System.now() + 1.days,
                upsert = true,
                contentType = "video/mp4",
            ),
        )
        val repo = VideosRepositoryImpl(client)
        val states = repo.uploadVideo(VIDEO_ID, BYTES.size.toLong()) { ByteReadChannel(BYTES) }.toList()
        // The clue is here because this test has failed once on CI, on the iOS
        // target only, reporting nothing but "AssertionFailedError at null:-1".
        // It has NOT been reproduced: 5 local runs idle and 3 under CPU load all
        // passed, the jvm target runs this same commonTest assertion and has never
        // failed it, and a re-run of the very same CI commit went green. The cause
        // is unknown, so nothing here is patched around it.
        //
        // What the clue buys: uploadVideo funnels every throwable into
        // UploadState.Failed(message) through its trailing catch, and this mock's
        // else branch throws IllegalStateException("Unexpected request: ..."). If
        // an unexpected request is what happens on the failing runs, that message
        // names the method and URL. Printing the whole list also separates "ended
        // on Failed" from "never emitted Done at all".
        withClue("upload states were: $states") {
            states.last() shouldBe UploadState.Done
        }
    }

    @Test
    fun upload_caches_real_content_type_for_future_resumes() = runTest {
        // The cache entry must hold a parseable content type, not "null" — it is
        // fed back through ContentType.parse() when an expired entry is resumed.
        val cache = MemoryResumableCache()
        val client = TestSupabase.client(resumableCache = cache) { request ->
            when {
                request.method == HttpMethod.Post && request.url.encodedPath.endsWith("/upload/resumable") ->
                    respond(
                        content = ByteReadChannel(""),
                        status = HttpStatusCode.Created,
                        headers = headersOf("Location", TUS_SESSION_URL),
                    )
                // Park the chunk upload forever so the cache entry (removed on
                // completion) stays observable.
                else -> awaitCancellation()
            }
        }
        client.signInAs(UID)
        val repo = VideosRepositoryImpl(client)
        repo.uploadVideo(VIDEO_ID, BYTES.size.toLong()) { ByteReadChannel(BYTES) }.test {
            awaitItem().shouldBeInstanceOf<UploadState.InProgress>()
            val entry = cache.get(Fingerprint(VIDEO_ID, BYTES.size.toLong())).shouldNotBeNull()
            entry.contentType shouldContain "video/mp4"
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun an_upload_without_a_valid_token_asks_nothing_of_the_server() = runTest {
        var requests = 0
        val client = TestSupabase.client(resumableCache = MemoryResumableCache()) {
            requests++
            respond(ByteReadChannel(""), HttpStatusCode.Forbidden)
        }
        client.signInAs(UID)
        client.auth.setSessionStatus(
            SessionStatus.RefreshFailure(RefreshFailureCause.NetworkError(IllegalStateException("offline"))),
        )

        val states = VideosRepositoryImpl(client)
            .uploadVideo(VIDEO_ID, BYTES.size.toLong()) { ByteReadChannel(BYTES) }.toList()

        states.last() shouldBe UploadState.Failed("Upload failed — check your connection")
        requests shouldBe 0
    }

    /** As the app builds it, but with pieces of 10 bytes and hardly a wait before trying again. */
    private fun smallPieces(handler: MockRequestHandler) =
        createSupabaseClient(TestSupabase.config.url, TestSupabase.config.anonKey) {
            httpEngine = MockEngine { handler(it) }
            httpConfig { install(resumableUploadGuard(TestSupabase.config.anonKey)) }
            install(Auth) { sessionManager = HeldSessionManager(SettingsSessionManager(MapSettings())) }
            install(Storage) {
                resumable {
                    cache = MemoryResumableCache()
                    defaultChunkSize = 10
                    retryTimeout = 20.milliseconds
                }
            }
        }

    /**
     * supabase-kt reads the next piece of the file after a refused one and sends
     * it to the place of the first. The server then holds a video with a piece
     * missing and another one twice, and the upload reports Done.
     */
    @Test
    fun a_piece_the_server_refuses_is_sent_again_and_not_skipped() = runTest {
        val video = ByteArray(40) { it.toByte() }
        for (reason in listOf("token gone", "refused")) withClue(reason) {
            lateinit var client: SupabaseClient
            var stored = byteArrayOf()
            var pieces = 0
            client = smallPieces { request ->
                when (request.method) {
                    HttpMethod.Post -> respond(
                        ByteReadChannel(""), HttpStatusCode.Created, headersOf("Location", TUS_SESSION_URL),
                    )
                    HttpMethod.Head -> respond(
                        ByteReadChannel(""), HttpStatusCode.OK, headersOf("Upload-Offset", stored.size.toString()),
                    )
                    else -> {
                        val refused = ++pieces == 2 && reason == "refused"
                        if (!refused && request.headers["Authorization"] == "Bearer test-token") {
                            request.headers["Upload-Offset"] shouldBe stored.size.toString()
                            stored += request.body.toByteArray()
                            if (pieces == 1 && reason == "token gone") {
                                // The app leaves the screen, and is back a moment later.
                                val status = client.auth.sessionStatus.value
                                client.auth.setSessionStatus(SessionStatus.Initializing)
                                CoroutineScope(Dispatchers.Default).launch {
                                    delay(100.milliseconds)
                                    client.auth.setSessionStatus(status)
                                }
                            }
                            respond(
                                ByteReadChannel(""), HttpStatusCode.NoContent,
                                headersOf("Upload-Offset", stored.size.toString()),
                            )
                        } else {
                            if (reason == "token gone") delay(60.milliseconds)
                            respond(ByteReadChannel("no"), HttpStatusCode.Forbidden)
                        }
                    }
                }
            }
            client.signInAs(UID)

            val states = VideosRepositoryImpl(client).uploadVideo(VIDEO_ID, video.size.toLong()) { offset ->
                ByteReadChannel(video.copyOfRange(offset.toInt(), video.size))
            }.toList()

            states.last() shouldBe UploadState.Done
            stored.toList() shouldBe video.toList()
        }
    }

    /**
     * An upload that was finished but not yet registered when the app was closed
     * is sent again at the next start. The storage server asks for every piece
     * whether it may replace what is there, and supabase-kt says so only when it
     * opens the upload.
     */
    @Test
    fun a_video_the_server_already_has_can_be_uploaded_again() = runTest {
        var stored = byteArrayOf()
        val client = smallPieces { request ->
            when (request.method) {
                HttpMethod.Post -> respond(
                    ByteReadChannel(""), HttpStatusCode.Created, headersOf("Location", TUS_SESSION_URL),
                )
                HttpMethod.Head -> respond(
                    ByteReadChannel(""), HttpStatusCode.OK, headersOf("Upload-Offset", stored.size.toString()),
                )
                else -> if (request.headers["x-upsert"] == "true") {
                    stored += request.body.toByteArray()
                    respond(
                        ByteReadChannel(""), HttpStatusCode.NoContent, headersOf("Upload-Offset", stored.size.toString()),
                    )
                } else {
                    respond(ByteReadChannel("The resource already exists"), HttpStatusCode.Conflict)
                }
            }
        }
        client.signInAs(UID)
        val video = ByteArray(25) { it.toByte() }

        val states = withContext(Dispatchers.Default) {
            withTimeoutOrNull(5.seconds) {
                VideosRepositoryImpl(client).uploadVideo(VIDEO_ID, video.size.toLong()) { offset ->
                    ByteReadChannel(video.copyOfRange(offset.toInt(), video.size))
                }.toList()
            }
        }

        states.shouldNotBeNull().last() shouldBe UploadState.Done
        stored.toList() shouldBe video.toList()
    }
}
