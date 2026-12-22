package com.badmintontracker.shared.invites

import com.badmintontracker.shared.auth.accountOrNull
import com.badmintontracker.shared.util.SyncLock
import com.badmintontracker.shared.util.recoverSuspendCatching
import com.badmintontracker.shared.util.runSuspendCatching
import com.badmintontracker.shared.util.withLock
import com.russhwolf.settings.Settings
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.SessionRequiredException
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.functions.functions
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

interface PlayerAccessRepository {
    /** Coach view: invite/link status per owned player ID. */
    val accessByPlayerId: StateFlow<Map<String, PlayerAccessState>>

    /** Player view (and dual-role coaches): coach profiles linked to the signed-in account. */
    val linkedProfiles: StateFlow<List<LinkedPlayerProfile>>

    /** True once the current account's linked profiles have loaded from cache or server. */
    val linkedProfilesLoaded: StateFlow<Boolean>

    suspend fun refreshAccessStates(): Result<Unit>
    suspend fun createInvite(playerId: String): Result<CreatedInvite>
    suspend fun revokeInvite(playerId: String): Result<Unit>
    suspend fun unlinkPlayer(playerId: String): Result<Unit>

    suspend fun refreshLinkedProfiles(): Result<Unit>
    suspend fun previewInvite(code: String): Result<InvitePreview>
    suspend fun redeemInviteNewAccount(code: String, email: String, password: String): Result<RedeemedInvite>
    suspend fun redeemInviteExistingAccount(code: String): Result<RedeemedInvite>

    fun clear()
}

class PlayerAccessRepositoryImpl(
    private val client: SupabaseClient,
    private val settings: Settings,
) : PlayerAccessRepository {

    private class Session(val owner: String?)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = SyncLock()

    private var loadedOwner: String? = currentUserId()
    private var session = Session(loadedOwner)

    private val accessState = MutableStateFlow(loadAccessCache(loadedOwner))
    override val accessByPlayerId: StateFlow<Map<String, PlayerAccessState>> = accessState.asStateFlow()

    private val initialProfiles: List<LinkedPlayerProfile>? = loadProfilesCache(loadedOwner)
    private val profilesState = MutableStateFlow(initialProfiles.orEmpty())
    override val linkedProfiles: StateFlow<List<LinkedPlayerProfile>> = profilesState.asStateFlow()

    private val loadedState = MutableStateFlow(initialProfiles != null)
    override val linkedProfilesLoaded: StateFlow<Boolean> = loadedState.asStateFlow()

    /**
     * Reloads cached access/linked state for the currently signed-in owner, or clears
     * in-memory state when signed out. Driven by [com.badmintontracker.shared.RallyApp.sessionCacheCleaner]
     * so there is one owner-transition authority across all repositories.
     */
    internal fun reloadForCurrentOwner() = lock.withLock {
        val owner = currentUserId()
        if (owner == loadedOwner) return@withLock
        adoptLocked(owner)
    }

    internal fun clear(clearDisk: Boolean) = lock.withLock {
        loadedOwner = null
        session = Session(null)
        accessState.value = emptyMap()
        profilesState.value = emptyList()
        loadedState.value = false
        if (clearDisk) {
            settings.remove(KEY_ACCESS_CACHE)
            settings.remove(KEY_PROFILES_CACHE)
        }
    }

    @Serializable private data class PlayerIdArg(@SerialName("p_player_id") val playerId: String)
    @Serializable private data class CodeArg(@SerialName("p_code") val code: String)
    // No defaults on action: supabase-kt's Json omits properties equal to their default.
    @Serializable private data class PreviewBody(val action: String, val code: String)
    @Serializable private data class RedeemBody(
        val action: String,
        val code: String,
        val email: String,
        val password: String,
    )
    @Serializable private data class ErrorBody(val error: String? = null)
    @Serializable private data class AuthRedeemRow(
        @SerialName("player_id") val playerId: String? = null,
        @SerialName("player_name") val playerName: String? = null,
        @SerialName("coach_email") val coachEmail: String? = null,
        @SerialName("error_code") val errorCode: String? = null,
    )
    @Serializable private data class CachedAccess(
        @SerialName("owner_id") val ownerId: String?,
        val states: List<PlayerAccessState>,
    )
    @Serializable private data class CachedProfiles(
        @SerialName("owner_id") val ownerId: String?,
        val profiles: List<LinkedPlayerProfile>,
    )

    override suspend fun refreshAccessStates(): Result<Unit> = runSuspendCatching {
        val request = beginRequest() ?: throw IllegalStateException("Not signed in.")
        val rows = client.postgrest.rpc("list_player_access_states").decodeList<PlayerAccessState>()
        publishAccess(request) { rows.associateBy { it.playerId } }
        Unit
    }.recoverSuspendCatching { throw it.toInviteException() }

    override suspend fun createInvite(playerId: String): Result<CreatedInvite> = runSuspendCatching {
        val request = beginRequest() ?: throw IllegalStateException("Not signed in.")
        val rows = client.postgrest.rpc("create_player_invite", PlayerIdArg(playerId))
            .decodeList<CreatedInvite>()
        val created = rows.firstOrNull() ?: throw InviteException(InviteErrorKind.UNKNOWN)
        publishAccess(request) { current ->
            current + (
                playerId to PlayerAccessState(
                    playerId = playerId,
                    status = PlayerAccessStatus.PENDING,
                    pendingCode = created.code,
                    pendingExpiresAt = created.expiresAt,
                )
            )
        }
        created
    }.recoverSuspendCatching { throw it.toInviteException() }

    override suspend fun revokeInvite(playerId: String): Result<Unit> = runSuspendCatching {
        val request = beginRequest() ?: throw IllegalStateException("Not signed in.")
        client.postgrest.rpc("revoke_player_invite", PlayerIdArg(playerId))
        publishAccess(request) { current ->
            current + (playerId to PlayerAccessState(playerId = playerId, status = PlayerAccessStatus.UNINVITED))
        }
        Unit
    }.recoverSuspendCatching { throw it.toInviteException() }

    override suspend fun unlinkPlayer(playerId: String): Result<Unit> = runSuspendCatching {
        val request = beginRequest() ?: throw IllegalStateException("Not signed in.")
        client.postgrest.rpc("unlink_player_login", PlayerIdArg(playerId))
        publishAccess(request) { current ->
            current + (playerId to PlayerAccessState(playerId = playerId, status = PlayerAccessStatus.UNINVITED))
        }
        Unit
    }.recoverSuspendCatching { throw it.toInviteException() }

    override suspend fun refreshLinkedProfiles(): Result<Unit> = runSuspendCatching {
        val request = beginRequest() ?: throw IllegalStateException("Not signed in.")
        val rows = client.postgrest.rpc("list_my_player_profiles").decodeList<LinkedPlayerProfile>()
        publishProfiles(request, rows)
        Unit
    }.recoverSuspendCatching { throw it.toInviteException() }

    override suspend fun previewInvite(code: String): Result<InvitePreview> = runSuspendCatching {
        val normalized = normalizeInviteCode(code)
            ?: throw InviteException(InviteErrorKind.INVALID_OR_EXPIRED)
        val response = client.functions(
            function = EDGE_FUNCTION,
            body = PreviewBody(action = "preview", code = normalized),
            headers = jsonHeaders(),
        )
        val bodyText = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw parseEdgeError(bodyText, response.status.value)
        }
        json.decodeFromString(InvitePreview.serializer(), bodyText)
    }.recoverSuspendCatching { throw it.toInviteException() }

    override suspend fun redeemInviteNewAccount(
        code: String,
        email: String,
        password: String,
    ): Result<RedeemedInvite> = runSuspendCatching {
        val normalized = normalizeInviteCode(code)
            ?: throw InviteException(InviteErrorKind.INVALID_OR_EXPIRED)
        val trimmedEmail = email.trim().lowercase()
        if (!EMAIL_REGEX.matches(trimmedEmail)) {
            throw InviteException(InviteErrorKind.INVALID_EMAIL)
        }
        if (password.length < MIN_PASSWORD_LENGTH || password.length > MAX_PASSWORD_LENGTH) {
            throw InviteException(InviteErrorKind.WEAK_PASSWORD)
        }
        val response = client.functions(
            function = EDGE_FUNCTION,
            body = RedeemBody(action = "redeem", code = normalized, email = trimmedEmail, password = password),
            headers = jsonHeaders(),
        )
        val bodyText = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw parseEdgeError(bodyText, response.status.value)
        }
        val redeemed = json.decodeFromString(RedeemedInvite.serializer(), bodyText)
        client.auth.signInWith(Email) {
            this.email = trimmedEmail
            this.password = password
        }
        runSuspendCatching { refreshLinkedProfiles() }
        redeemed
    }.recoverSuspendCatching { throw it.toInviteException() }

    override suspend fun redeemInviteExistingAccount(code: String): Result<RedeemedInvite> = runSuspendCatching {
        val request = beginRequest() ?: throw IllegalStateException("Not signed in.")
        val normalized = normalizeInviteCode(code)
            ?: throw InviteException(InviteErrorKind.INVALID_OR_EXPIRED)
        val rows = client.postgrest.rpc("redeem_player_invite_authenticated", CodeArg(normalized))
            .decodeList<AuthRedeemRow>()
        val row = rows.firstOrNull() ?: throw InviteException(InviteErrorKind.INVALID_OR_EXPIRED)
        if (!row.errorCode.isNullOrBlank()) {
            throw mapErrorCode(row.errorCode, null, row.errorCode)
        }
        val playerId = row.playerId ?: throw InviteException(InviteErrorKind.INVALID_OR_EXPIRED)
        val playerName = row.playerName ?: throw InviteException(InviteErrorKind.INVALID_OR_EXPIRED)
        if (lock.withLock { activeLocked(request) }) {
            runSuspendCatching { refreshLinkedProfiles() }
        }
        RedeemedInvite(
            playerId = playerId,
            playerName = playerName,
            coachEmail = row.coachEmail.orEmpty(),
        )
    }.recoverSuspendCatching { throw it.toInviteException() }

    override fun clear() = clear(clearDisk = true)

    private fun jsonHeaders(): Headers = Headers.build {
        append(HttpHeaders.ContentType, ContentType.Application.Json.toString())
    }

    /** Caller must hold [lock]. */
    private fun adoptLocked(owner: String?) {
        loadedOwner = owner
        session = Session(owner)
        if (owner == null) {
            accessState.value = emptyMap()
            profilesState.value = emptyList()
            loadedState.value = false
        } else {
            accessState.value = loadAccessCache(owner)
            val cachedProfiles = loadProfilesCache(owner)
            profilesState.value = cachedProfiles.orEmpty()
            loadedState.value = cachedProfiles != null
        }
    }

    /** Caller must hold [lock]. */
    private fun activeLocked(request: Session): Boolean =
        session === request && currentUserId() == request.owner

    private fun beginRequest(): Session? = lock.withLock {
        val owner = currentUserId()
        if (owner != loadedOwner) {
            adoptLocked(owner)
        }
        if (owner == null) null else session
    }

    private fun publishAccess(
        request: Session,
        transform: (Map<String, PlayerAccessState>) -> Map<String, PlayerAccessState>,
    ): Boolean = lock.withLock {
        if (!activeLocked(request)) return@withLock false
        val next = transform(accessState.value)
        accessState.value = next
        // Never persist live single-use invite codes to plaintext Settings; keep them in memory only.
        val sanitized = next.values.map { it.copy(pendingCode = null) }
        val envelope = CachedAccess(request.owner, sanitized)
        settings.putString(KEY_ACCESS_CACHE, json.encodeToString(CachedAccess.serializer(), envelope))
        true
    }

    private fun publishProfiles(request: Session, next: List<LinkedPlayerProfile>): Boolean = lock.withLock {
        if (!activeLocked(request)) return@withLock false
        profilesState.value = next
        loadedState.value = true
        val envelope = CachedProfiles(request.owner, next)
        settings.putString(KEY_PROFILES_CACHE, json.encodeToString(CachedProfiles.serializer(), envelope))
        true
    }

    private fun loadAccessCache(owner: String?): Map<String, PlayerAccessState> {
        if (owner == null) return emptyMap()
        val cached = settings.getStringOrNull(KEY_ACCESS_CACHE)
            ?.let { runCatching { json.decodeFromString(CachedAccess.serializer(), it) }.getOrNull() }
            ?: return emptyMap()
        return if (cached.ownerId == owner) cached.states.associateBy { it.playerId } else emptyMap()
    }

    private fun loadProfilesCache(owner: String?): List<LinkedPlayerProfile>? {
        if (owner == null) return null
        val cached = settings.getStringOrNull(KEY_PROFILES_CACHE)
            ?.let { runCatching { json.decodeFromString(CachedProfiles.serializer(), it) }.getOrNull() }
            ?: return null
        return if (cached.ownerId == owner) cached.profiles else null
    }

    private fun currentUserId(): String? = client.auth.accountOrNull()?.id

    private fun parseEdgeError(bodyText: String, statusCode: Int): InviteException {
        val code = runCatching { json.decodeFromString(ErrorBody.serializer(), bodyText).error }
            .getOrNull()
        return mapErrorCode(code, statusCode, bodyText)
    }

    private fun Throwable.toInviteException(): InviteException {
        if (this is CancellationException) throw this
        if (this is InviteException) return this
        // Refused before it was sent, because the token is waiting for a signal to be refreshed.
        if (this is HttpRequestException || this is SessionRequiredException) {
            return InviteException(InviteErrorKind.NETWORK, cause = this)
        }
        if (this is RestException) {
            val raw = "${this.error} ${this.description.orEmpty()} ${this.message.orEmpty()}"
            val parsedCode = runCatching { json.decodeFromString(ErrorBody.serializer(), this.error).error }
                .getOrNull()
            return mapErrorCode(parsedCode, this.statusCode, raw, this)
        }
        val msg = message.orEmpty()
        return mapErrorCode(null, null, msg, this)
    }

    private fun mapErrorCode(
        code: String?,
        statusCode: Int?,
        raw: String,
        cause: Throwable? = null,
    ): InviteException {
        val lower = "${code.orEmpty()} $raw".lowercase()
        val kind = when {
            statusCode == 429 || lower.contains("rate_limited") -> InviteErrorKind.RATE_LIMITED
            lower.contains("email_exists") || lower.contains("already been registered") -> InviteErrorKind.EMAIL_EXISTS
            lower.contains("already_linked") || lower.contains("p0005") -> InviteErrorKind.ALREADY_LINKED
            lower.contains("cannot_invite_self") || lower.contains("p0004") -> InviteErrorKind.CANNOT_INVITE_SELF
            lower.contains("invalid_or_expired") || lower.contains("p0006") -> InviteErrorKind.INVALID_OR_EXPIRED
            lower.contains("weak_password") -> InviteErrorKind.WEAK_PASSWORD
            lower.contains("invalid_email") -> InviteErrorKind.INVALID_EMAIL
            lower.contains("not_owner") || lower.contains("p0002") -> InviteErrorKind.NOT_OWNER
            else -> InviteErrorKind.UNKNOWN
        }
        return InviteException(kind, cause = cause)
    }

    private companion object {
        const val EDGE_FUNCTION = "redeem-player-invite"
        const val KEY_ACCESS_CACHE = "player_access_cache_v1"
        const val KEY_PROFILES_CACHE = "linked_player_profiles_cache_v1"
        const val MIN_PASSWORD_LENGTH = 8
        const val MAX_PASSWORD_LENGTH = 128
        val EMAIL_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
    }
}
