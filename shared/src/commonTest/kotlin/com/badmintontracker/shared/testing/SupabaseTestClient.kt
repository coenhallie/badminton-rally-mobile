package com.badmintontracker.shared.testing

import com.badmintontracker.shared.SupabaseConfig
import com.badmintontracker.shared.buildSupabaseClient
import com.russhwolf.settings.MapSettings
import com.russhwolf.settings.Settings
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.storage.resumable.ResumableCache
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel

object TestSupabase {
    val config = SupabaseConfig(
        url = "https://test.supabase.co",
        anonKey = "test-anon-key",
    )

    fun client(
        settings: Settings = MapSettings(),
        sessionSettings: Settings = settings,
        resumableCache: ResumableCache? = null,
        handler: MockRequestHandler,
    ): SupabaseClient = buildSupabaseClient(
        config = config,
        settings = settings,
        sessionSettings = sessionSettings,
        httpEngine = MockEngine { request -> handler(request) },
        resumableCache = resumableCache,
    )

    /**
     * A [client] with a coach signed in, as everything that talks to the tables
     * or the storage has in the app: without a session those requests are refused
     * before they are sent. No request of its own reaches [handler].
     */
    suspend fun signedInClient(
        settings: Settings = MapSettings(),
        userId: String = "u1",
        handler: MockRequestHandler,
    ): SupabaseClient = client(settings, handler = handler).also {
        // After the restore, which would otherwise find nothing and undo this.
        it.auth.awaitInitialization()
        it.auth.importSession(
            UserSession(
                accessToken = "test-token",
                refreshToken = "test-refresh",
                expiresIn = 3_600,
                tokenType = "Bearer",
                user = UserInfo(aud = "authenticated", id = userId),
            ),
            autoRefresh = false,
        )
    }
}

fun MockRequestHandleScope.jsonResponse(
    body: String,
    status: HttpStatusCode = HttpStatusCode.OK,
) = respond(
    content = ByteReadChannel(body),
    status = status,
    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
)
