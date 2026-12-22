package com.badmintontracker.shared.repo

import com.badmintontracker.shared.auth.accountOrNull
import com.badmintontracker.shared.model.AnnotationLabel
import com.badmintontracker.shared.model.LabelColor
import com.badmintontracker.shared.model.LabelUsage
import com.badmintontracker.shared.util.SyncLock
import com.badmintontracker.shared.util.recoverSuspendCatching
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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

interface AnnotationLabelsRepository {
    /** Last known list, creation order. Survives a cold start offline. */
    val labels: StateFlow<List<AnnotationLabel>>

    /**
     * The subset the courtside board may tag a rally with, and the subset the
     * clip and local-video note pickers offer.
     *
     * Derived here rather than exported as a predicate for each screen to apply:
     * six surfaces want a subset, and six copies of the same filter is six
     * chances for two of them to disagree about what "on the board" means.
     */
    val scoreboardLabels: StateFlow<List<AnnotationLabel>>
    val clipLabels: StateFlow<List<AnnotationLabel>>

    suspend fun refresh(): Result<Unit>
    /** [color] null picks a swatch automatically. */
    suspend fun create(name: String, color: LabelColor?, usage: LabelUsage): Result<AnnotationLabel>
    suspend fun rename(id: String, name: String): Result<Unit>
    suspend fun recolor(id: String, color: LabelColor): Result<Unit>
    suspend fun setUsage(id: String, usage: LabelUsage): Result<Unit>
    suspend fun delete(id: String): Result<Unit>
}

class AnnotationLabelsRepositoryImpl internal constructor(
    private val client: SupabaseClient,
    private val settings: Settings,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    observeSession: Boolean = true,
    private val awaitAuthReady: suspend () -> Unit = { client.auth.awaitInitialization() },
) : AnnotationLabelsRepository {

    /**
     * The only constructor visible outside this module - and the only one the
     * exported Swift/ObjC surface sees, unchanged from before this seam existed.
     */
    constructor(client: SupabaseClient, settings: Settings) :
        this(client, settings, awaitAuthReady = { client.auth.awaitInitialization() })

    private class Session(val owner: String?)

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = SyncLock()

    private var loadedOwner: String? = currentOwnerId()
    private var session = Session(loadedOwner)

    private val state = MutableStateFlow(loadCache(loadedOwner))
    override val labels: StateFlow<List<AnnotationLabel>> = state.asStateFlow()

    override val scoreboardLabels: StateFlow<List<AnnotationLabel>> =
        state.map { all -> all.filter { it.scope.onScoreboard } }
            .stateIn(
                scope + Dispatchers.Unconfined,
                SharingStarted.Eagerly,
                state.value.filter { it.scope.onScoreboard },
            )

    override val clipLabels: StateFlow<List<AnnotationLabel>> =
        state.map { all -> all.filter { it.scope.onClips } }
            .stateIn(
                scope + Dispatchers.Unconfined,
                SharingStarted.Eagerly,
                state.value.filter { it.scope.onClips },
            )

    /**
     * Only active for standalone instances (e.g. unit tests). When constructed by
     * [com.badmintontracker.shared.RallyApp], [observeSession] is false and
     * `sessionCacheCleaner` is the single owner-transition authority calling
     * [reloadForCurrentOwner] and [clear].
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

    @Serializable private data class NewLabelRow(
        val name: String,
        @SerialName("color_key") val colorKey: String,
        val usage: String,
    )
    @Serializable private data class NamePatch(val name: String)
    @Serializable private data class ColorPatch(@SerialName("color_key") val colorKey: String)
    @Serializable private data class UsagePatch(val usage: String)

    @Serializable private data class CachedLabels(
        @SerialName("owner_id") val ownerId: String?,
        val labels: List<AnnotationLabel>,
    )

    override suspend fun refresh(): Result<Unit> = runSuspendCatching {
        val request = beginRequest()
        val rows = client.postgrest.from(TABLE)
            .select { order("created_at", Order.ASCENDING) }
            .decodeList<AnnotationLabel>()
        publish(request) { rows }
        Unit
    }

    override suspend fun create(
        name: String,
        color: LabelColor?,
        usage: LabelUsage,
    ): Result<AnnotationLabel> {
        val trimmed = name.trim()
        val (request, swatch) = lock.withLock {
            val req = beginRequestLocked()
            validateLocked(trimmed)?.let { return Result.failure(it) }
            req to (color ?: nextUnusedColor(state.value.map { it.colorKey }))
        }
        return runSuspendCatching {
            val row = client.postgrest.from(TABLE)
                .insert(NewLabelRow(trimmed, swatch.key, usage.key)) { select() }
                .decodeSingle<AnnotationLabel>()
            publish(request) { current -> current + row }
            row
        }.recoverSuspendCatching { throw it.asDuplicateName(trimmed) }
    }

    override suspend fun rename(id: String, name: String): Result<Unit> {
        val trimmed = name.trim()
        val request = lock.withLock {
            val req = beginRequestLocked()
            validateLocked(trimmed, ignoringId = id)?.let { return Result.failure(it) }
            req
        }
        return runSuspendCatching {
            client.postgrest.from(TABLE).update(NamePatch(trimmed)) { filter { eq("id", id) } }
            publish(request) { current -> current.map { if (it.id == id) it.copy(name = trimmed) else it } }
            Unit
        }.recoverSuspendCatching { throw it.asDuplicateName(trimmed) }
    }

    override suspend fun recolor(id: String, color: LabelColor): Result<Unit> = runSuspendCatching {
        val request = beginRequest()
        client.postgrest.from(TABLE).update(ColorPatch(color.key)) { filter { eq("id", id) } }
        publish(request) { current -> current.map { if (it.id == id) it.copy(colorKey = color.key) else it } }
        Unit
    }

    override suspend fun setUsage(id: String, usage: LabelUsage): Result<Unit> = runSuspendCatching {
        val request = beginRequest()
        client.postgrest.from(TABLE).update(UsagePatch(usage.key)) { filter { eq("id", id) } }
        publish(request) { current -> current.map { if (it.id == id) it.copy(usage = usage.key) else it } }
        Unit
    }

    override suspend fun delete(id: String): Result<Unit> = runSuspendCatching {
        val request = beginRequest()
        client.postgrest.from(TABLE).delete { filter { eq("id", id) } }
        publish(request) { current -> current.filterNot { it.id == id } }
        Unit
    }

    private fun Throwable.asDuplicateName(name: String): Throwable {
        val text = message.orEmpty()
        val duplicate = "23505" in text ||
            "duplicate key" in text ||
            "annotation_labels_owner_name_key" in text
        return if (duplicate) duplicateNameError(name) else this
    }

    /** Caller must hold [lock]. */
    private fun validateLocked(trimmed: String, ignoringId: String? = null): Throwable? = when {
        trimmed.isEmpty() -> IllegalArgumentException("Give the label a name.")
        trimmed.length > MAX_NAME -> IllegalArgumentException("The name can be up to $MAX_NAME characters.")
        state.value.any { it.id != ignoringId && it.name.equals(trimmed, ignoreCase = true) } ->
            duplicateNameError(trimmed)
        else -> null
    }

    private fun duplicateNameError(name: String): Throwable =
        IllegalArgumentException("You already have a label called \"$name\".")

    /** Caller must hold [lock]. */
    private fun adoptLocked(owner: String?) {
        loadedOwner = owner
        session = Session(owner)
        state.value = loadCache(owner)
    }

    /** Caller must hold [lock]. */
    private fun beginRequestLocked(): Session {
        val owner = currentOwnerId()
        if (owner != loadedOwner) {
            adoptLocked(owner)
        }
        return session
    }

    private fun beginRequest(): Session = lock.withLock { beginRequestLocked() }

    /** Caller must hold [lock]. */
    private fun activeLocked(request: Session): Boolean =
        session === request && currentOwnerId() == request.owner

    private fun publish(
        request: Session,
        transform: (List<AnnotationLabel>) -> List<AnnotationLabel>,
    ): Boolean = lock.withLock {
        if (!activeLocked(request)) return@withLock false
        val next = transform(state.value)
        state.value = next
        val owner = request.owner ?: return@withLock true
        val envelope = CachedLabels(owner, next)
        settings.putString(KEY_CACHE, json.encodeToString(CachedLabels.serializer(), envelope))
        true
    }

    private fun loadCache(owner: String? = currentOwnerId()): List<AnnotationLabel> {
        val cached = settings.getStringOrNull(KEY_CACHE)
            ?.let { runCatching { json.decodeFromString(CachedLabels.serializer(), it) }.getOrNull() }
            ?: return emptyList()
        return if (owner != null && owner == cached.ownerId) cached.labels else emptyList()
    }

    private fun currentOwnerId(): String? = client.auth.accountOrNull()?.id

    companion object {
        private const val TABLE = "annotation_labels"
        private const val KEY_CACHE = "annotation_labels_cache"
        private const val MAX_NAME = 24

        fun nextUnusedColor(takenKeys: List<String>): LabelColor =
            LabelColor.PALETTE.firstOrNull { it.key !in takenKeys }
                ?: LabelColor.PALETTE[takenKeys.size % LabelColor.PALETTE.size]
    }
}
