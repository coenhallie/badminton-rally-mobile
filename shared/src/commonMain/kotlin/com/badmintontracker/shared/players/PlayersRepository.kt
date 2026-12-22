package com.badmintontracker.shared.players

import com.badmintontracker.shared.auth.accountOrNull
import com.badmintontracker.shared.prefs.RacketArm
import com.badmintontracker.shared.repo.selectAllPages
import com.badmintontracker.shared.util.SyncLock
import com.badmintontracker.shared.util.runSuspendCatching
import com.badmintontracker.shared.util.withLock
import com.russhwolf.settings.Settings
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

interface PlayersRepository {
    /** The signed-in coach's last known list, sorted by [sortedPlayers]. Survives a cold start offline. */
    val players: StateFlow<List<Player>>

    suspend fun refresh(): Result<Unit>
    /** [racketArm] null leaves the hand unsaid. */
    suspend fun create(name: String, racketArm: RacketArm?): Result<Player>
    suspend fun rename(id: String, name: String): Result<Unit>
    /** [racketArm] null clears the hand. */
    suspend fun setRacketArm(id: String, racketArm: RacketArm?): Result<Unit>
    suspend fun delete(id: String): Result<Unit>
}

/**
 * The coach's players, read and written through Postgrest and cached in
 * [Settings] under the signed-in owner.
 */
class PlayersRepositoryImpl internal constructor(
    private val client: SupabaseClient,
    private val settings: Settings,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    observeSession: Boolean = true,
    private val awaitAuthReady: suspend () -> Unit = { client.auth.awaitInitialization() },
) : PlayersRepository {

    /**
     * The only constructor visible outside this module, and the one the exported
     * Swift/ObjC surface sees.
     */
    constructor(client: SupabaseClient, settings: Settings) :
        this(client, settings, awaitAuthReady = { client.auth.awaitInitialization() })

    private class Session(val owner: String?)

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = SyncLock()

    private var loadedOwner: String? = currentOwnerId()
    private var session = Session(loadedOwner)

    private val state = MutableStateFlow(loadCache(loadedOwner))
    override val players: StateFlow<List<Player>> = state.asStateFlow()

    /**
     * Active only for standalone instances (e.g. unit tests). When constructed by
     * [com.badmintontracker.shared.RallyApp], [observeSession] is false and
     * `sessionCacheCleaner` drives [reloadForCurrentOwner] / [clear].
     */
    internal val cacheReconciliation: Job = if (observeSession) {
        scope.launch {
            runSuspendCatching {
                awaitAuthReady()
                lock.withLock {
                    val owner = currentOwnerId()
                    if (owner != null && owner != loadedOwner) {
                        adoptLocked(owner)
                    } else if (owner != null && state.value.isEmpty()) {
                        val reconciled = loadCache(owner)
                        if (reconciled.isNotEmpty()) state.value = reconciled
                    }
                }
            }
        }
    } else {
        Job().apply { complete() }
    }

    internal val ownerFollower: Job = if (observeSession) {
        scope.launch {
            client.auth.sessionStatus.collect { status ->
                when (status) {
                    is SessionStatus.Authenticated -> reloadForCurrentOwner()
                    is SessionStatus.RefreshFailure -> {
                        val nextOwner = currentOwnerId()
                        if (nextOwner != null) {
                            reloadForCurrentOwner()
                        } else if (lock.withLock { loadedOwner != null }) {
                            clear(clearDisk = false)
                        }
                    }
                    is SessionStatus.NotAuthenticated -> {
                        if (lock.withLock { loadedOwner != null }) {
                            clear(clearDisk = false)
                        }
                    }
                    is SessionStatus.Initializing -> Unit
                }
            }
        }
    } else {
        Job().apply { complete() }
    }

    internal fun reloadForCurrentOwner() = lock.withLock {
        val owner = currentOwnerId()
        if (owner == loadedOwner) return@withLock
        adoptLocked(owner)
    }

    internal fun clear(clearDisk: Boolean = false) = lock.withLock {
        loadedOwner = null
        session = Session(null)
        state.value = emptyList()
        if (clearDisk) {
            settings.remove(KEY_CACHE)
        }
    }

    internal fun currentSessionToken(): Any = lock.withLock { session }

    @Serializable private data class NewPlayerRow(
        val name: String,
        // No default on purpose: see HandPatch.
        @SerialName("racket_arm") val racketArm: RacketArm?,
    )
    @Serializable private data class NamePatch(val name: String)

    /**
     * supabase-kt's serializer omits a property equal to its default, so a
     * property defaulting to null would drop `"racket_arm":null` and a "clear the
     * hand" PATCH would send an empty body. No default, and the null is sent.
     */
    @Serializable private data class HandPatch(@SerialName("racket_arm") val racketArm: RacketArm?)

    /** The cache envelope, stamped with whoever was signed in when it was written. */
    @Serializable private data class CachedPlayers(
        @SerialName("owner_id") val ownerId: String?,
        val players: List<Player>,
    )

    override suspend fun refresh(): Result<Unit> = runSuspendCatching {
        val request = beginRequest()
        val rows = client.postgrest.from(TABLE).selectAllPages<Player> {
            order("created_at", Order.ASCENDING)
            order("id", Order.ASCENDING)
        }
        publish(request) { rows }
        Unit
    }

    override suspend fun create(name: String, racketArm: RacketArm?): Result<Player> {
        playerNameProblem(name)?.let { return Result.failure(IllegalArgumentException(it)) }
        return runSuspendCatching {
            val request = beginRequest()
            val row = client.postgrest.from(TABLE)
                .insert(NewPlayerRow(name.trim(), racketArm)) { select() }
                .decodeSingle<Player>()
            publish(request) { current -> current + row }
            row
        }
    }

    override suspend fun rename(id: String, name: String): Result<Unit> {
        playerNameProblem(name)?.let { return Result.failure(IllegalArgumentException(it)) }
        val trimmed = name.trim()
        return runSuspendCatching {
            val request = beginRequest()
            client.postgrest.from(TABLE).update(NamePatch(trimmed)) { filter { eq("id", id) } }
            publish(request) { current -> current.map { if (it.id == id) it.copy(name = trimmed) else it } }
            Unit
        }
    }

    override suspend fun setRacketArm(id: String, racketArm: RacketArm?): Result<Unit> = runSuspendCatching {
        val request = beginRequest()
        client.postgrest.from(TABLE).update(HandPatch(racketArm)) { filter { eq("id", id) } }
        publish(request) { current -> current.map { if (it.id == id) it.copy(racketArm = racketArm) else it } }
        Unit
    }

    override suspend fun delete(id: String): Result<Unit> = runSuspendCatching {
        val request = beginRequest()
        client.postgrest.from(TABLE).delete { filter { eq("id", id) } }
        publish(request) { current -> current.filterNot { it.id == id } }
        Unit
    }

    /** Caller must hold [lock]. */
    private fun adoptLocked(owner: String?) {
        loadedOwner = owner
        session = Session(owner)
        state.value = loadCache(owner)
    }

    private fun beginRequest(): Session = lock.withLock {
        val owner = currentOwnerId()
        if (owner != loadedOwner) {
            adoptLocked(owner)
        }
        session
    }

    /** Caller must hold [lock]. */
    private fun activeLocked(request: Session): Boolean =
        session === request && currentOwnerId() == request.owner

    /**
     * Shows and caches [transform] only when [request] is still the active session.
     * A delayed response from a previous user is dropped outright rather than
     * filtering to empty and wiping the next user's players or cache.
     */
    private fun publish(
        request: Session,
        transform: (List<Player>) -> List<Player>,
    ): Boolean = lock.withLock {
        if (!activeLocked(request)) return@withLock false
        val owner = request.owner
        val sorted = sortedPlayers(transform(state.value).filter { it.ownerId == owner })
        state.value = sorted
        if (owner != null) {
            val envelope = CachedPlayers(owner, sorted)
            settings.putString(KEY_CACHE, json.encodeToString(CachedPlayers.serializer(), envelope))
        }
        true
    }

    private fun loadCache(owner: String?): List<Player> {
        val cached = settings.getStringOrNull(KEY_CACHE)
            ?.let { runCatching { json.decodeFromString(CachedPlayers.serializer(), it) }.getOrNull() }
            ?: return emptyList()
        return if (owner != null && owner == cached.ownerId) sortedPlayers(cached.players) else emptyList()
    }

    private fun currentOwnerId(): String? = client.auth.accountOrNull()?.id

    private companion object {
        const val TABLE = "players"
        const val KEY_CACHE = "players_cache"
    }
}
