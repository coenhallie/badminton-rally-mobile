package com.badmintontracker.shared.repo

import io.github.jan.supabase.auth.status.SessionStatus

/** Platform-friendly projection of Supabase's SessionStatus (easy to consume from Swift). */
enum class AuthState { LOADING, AUTHENTICATED, UNAUTHENTICATED }

/** Account role from the signed-in JWT's `app_metadata.account_role`. Legacy accounts default to COACH. */
enum class AccountRole { COACH, PLAYER }

/**
 * What the app shows for a session status, [signedIn] being whether a session is
 * held (`accountOrNull`). Null while the status says nothing about that: the
 * session is being read, at a start or when Android brings the app back.
 */
fun SessionStatus.toAuthState(signedIn: Boolean): AuthState? = when {
    this is SessionStatus.Initializing -> null
    signedIn -> AuthState.AUTHENTICATED
    else -> AuthState.UNAUTHENTICATED
}
