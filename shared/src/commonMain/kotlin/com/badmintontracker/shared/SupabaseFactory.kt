package com.badmintontracker.shared

import com.badmintontracker.shared.auth.HeldSessionManager
import com.badmintontracker.shared.repo.resumableUploadGuard
import com.russhwolf.settings.Settings
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.annotations.SupabaseInternal
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.SettingsCodeVerifierCache
import io.github.jan.supabase.auth.SettingsSessionManager
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.functions.Functions
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.storage.Storage
import io.github.jan.supabase.storage.resumable.ResumableCache
import io.github.jan.supabase.storage.resumable.SettingsResumableCache
import io.ktor.client.engine.HttpClientEngine

@OptIn(SupabaseInternal::class) // for httpConfig
fun buildSupabaseClient(
    config: SupabaseConfig,
    settings: Settings,
    /**
     * Where the auth session (access + refresh token) is persisted. Kept separate
     * from [settings] so platforms can back it with secure storage - iOS passes a
     * Keychain-backed store. Defaults to [settings] for callers that don't care.
     */
    sessionSettings: Settings = settings,
    httpEngine: HttpClientEngine? = null,
    /** Override the TUS upload-url cache (tests inject an in-memory one). */
    resumableCache: ResumableCache? = null,
): SupabaseClient {
    if (httpEngine == null) {
        require(config.url.startsWith("https://", ignoreCase = true)) {
            "Supabase URL must use https://"
        }
    }
    return createSupabaseClient(
        supabaseUrl = config.url,
        supabaseKey = config.anonKey,
    ) {
        httpEngine?.let { this.httpEngine = it }
        install(Auth) {
            scheme = config.deeplinkScheme
            host   = config.deeplinkHost
            sessionManager = HeldSessionManager(SettingsSessionManager(sessionSettings))
            // The PKCE verifier is auth material with the same lifetime as the
            // session, so it belongs beside it rather than wherever the platform
            // default puts it - on iOS that means the Keychain-backed store the
            // session already uses. It also completes this factory's promise: every
            // other store here is injected, and the default cache is the one thing
            // that still reached for platform storage on its own, eagerly, whether
            // or not a PKCE flow was ever used. Only signInWith(Email) is, today.
            codeVerifierCache = SettingsCodeVerifierCache(sessionSettings)
        }
        // Without a valid token supabase-kt sends a request with the public key.
        // Row level security then answers as it does to a stranger: reads are
        // empty, which a sync takes for "deleted elsewhere", and writes are
        // refused for good. Uploads need the guard, they do not read the setting.
        // Functions stay open, an invite is redeemed signed out.
        httpConfig { install(resumableUploadGuard(config.anonKey)) }
        install(Postgrest) {
            requireValidSession = true
        }
        install(Storage) {
            requireValidSession = true
            resumable {
                cache = resumableCache ?: SettingsResumableCache(settings)
            }
        }
        install(Functions)
    }
}
