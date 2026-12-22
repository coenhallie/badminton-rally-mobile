package com.badmintontracker.shared.repo

import com.badmintontracker.shared.auth.accountOrNull
import com.badmintontracker.shared.util.runSuspendCatching
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

interface AuthRepository {
    val sessionFlow: Flow<SessionStatus>
    fun currentUserId(): String?
    /** The signed-in account's email, for Settings. Null while signed out or if the session has none. */
    fun currentUserEmail(): String?
    /** Whether the signed-in session is a coach or an invited player account. */
    fun accountRole(): AccountRole = AccountRole.COACH
    suspend fun signInEmail(email: String, password: String): Result<Unit>
    suspend fun signOut(): Result<Unit>
}

class AuthRepositoryImpl(private val client: SupabaseClient) : AuthRepository {

    override val sessionFlow: Flow<SessionStatus> = client.auth.sessionStatus

    override fun currentUserId(): String? = client.auth.accountOrNull()?.id

    override fun currentUserEmail(): String? = client.auth.accountOrNull()?.email

    override fun accountRole(): AccountRole {
        val role = (client.auth.accountOrNull()
            ?.appMetadata
            ?.get("account_role") as? JsonPrimitive)
            ?.contentOrNull
            ?.lowercase()
        return if (role == "player") AccountRole.PLAYER else AccountRole.COACH
    }

    override suspend fun signInEmail(email: String, password: String): Result<Unit> =
        runSuspendCatching {
            client.auth.signInWith(Email) {
                this.email = email
                this.password = password
            }
        }

    override suspend fun signOut(): Result<Unit> = runSuspendCatching {
        client.auth.signOut()
    }
}
