package com.badmintontracker.shared.auth

import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import kotlin.concurrent.Volatile

/**
 * Remembers the session [storage] holds, for [accountOrNull]. supabase-kt loads
 * and saves every session through here before it reports a status about it.
 */
internal class HeldSessionManager(private val storage: SessionManager) : SessionManager {

    @Volatile
    var session: UserSession? = null
        private set

    override suspend fun saveSession(session: UserSession) {
        storage.saveSession(session)
        this.session = session
    }

    override suspend fun loadSession(): UserSession? = storage.loadSession().also { session = it }

    override suspend fun deleteSession() {
        storage.deleteSession()
        session = null
    }
}

/**
 * Whose phone this is: the account everything stored here belongs to, or null
 * when nobody is signed in or the session is still being restored.
 *
 * Not `currentUserOrNull()`, which answers null as soon as the access token has
 * expired and there is no signal to refresh it with. That is an ordinary hour in
 * a sports hall, not a sign-out: the session is still held, and a match scored
 * then belongs to this account like any other.
 *
 * It says nothing about whether the server can be asked. Requests that need the
 * account are refused until the token is back, see
 * [com.badmintontracker.shared.buildSupabaseClient].
 */
internal fun Auth.accountOrNull(): UserInfo? = when (val status = sessionStatus.value) {
    is SessionStatus.Authenticated -> status.session.user
    is SessionStatus.RefreshFailure -> (sessionManager as HeldSessionManager).session?.user
    is SessionStatus.Initializing, is SessionStatus.NotAuthenticated -> null
}
