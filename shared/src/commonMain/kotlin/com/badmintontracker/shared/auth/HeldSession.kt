package com.badmintontracker.shared.auth

import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import kotlin.concurrent.Volatile

/**
 * Remembers the session [storage] holds, for [accountOrNull]. supabase-kt loads,
 * saves and deletes every session through here before it reports a status about it.
 *
 * Every client the repositories get needs one. Public for the Android tests, which
 * cannot build theirs with [com.badmintontracker.shared.buildSupabaseClient].
 */
class HeldSessionManager(private val storage: SessionManager) : SessionManager {

    @Volatile
    internal var session: UserSession? = null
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
 * when nobody is signed in or the session has not been read yet.
 *
 * The session that is held decides, not the status supabase-kt reports, because
 * that one is about the access token. An hour in a sports hall without a signal
 * is a refresh failure, and on Android an app that leaves the screen is
 * initializing again and one that returns can be "not authenticated" until a
 * refresh gets through. None of those is a sign-out: a match scored then belongs
 * to this account like any other.
 *
 * It says nothing about whether the server can be asked. What needs the account
 * is refused until there is a token, see
 * [com.badmintontracker.shared.buildSupabaseClient].
 */
internal fun Auth.accountOrNull(): UserInfo? = (sessionManager as HeldSessionManager).session?.user
