package com.badmintontracker.shared.repo

import io.github.jan.supabase.auth.status.RefreshFailureCause
import io.github.jan.supabase.auth.status.SessionStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AuthStateTest {

    private val refreshFailure =
        SessionStatus.RefreshFailure(RefreshFailureCause.NetworkError(RuntimeException("offline")))

    @Test
    fun aSessionThatIsBeingReadSaysNothingYet() {
        // Also what Android reports while the app is off the screen. Taking that for
        // LOADING would put the splash over a match being scored.
        assertNull(SessionStatus.Initializing.toAuthState(signedIn = false))
        assertNull(SessionStatus.Initializing.toAuthState(signedIn = true))
    }

    @Test
    fun withoutASessionNobodyIsSignedIn() {
        assertEquals(AuthState.UNAUTHENTICATED, SessionStatus.NotAuthenticated(isSignOut = true).toAuthState(signedIn = false))
        assertEquals(AuthState.UNAUTHENTICATED, refreshFailure.toAuthState(signedIn = false))
    }

    @Test
    fun aTokenThatCannotBeRefreshedIsStillSignedIn() {
        // A coach scoring in a hall with no signal for an hour must not be thrown
        // out to the sign-in screen mid-match. supabase-kt reports the first when
        // the refresh failed, the second when Android brings the app back and the
        // refresh has not got through yet.
        assertEquals(AuthState.AUTHENTICATED, refreshFailure.toAuthState(signedIn = true))
        assertEquals(AuthState.AUTHENTICATED, SessionStatus.NotAuthenticated(isSignOut = false).toAuthState(signedIn = true))
    }
}
