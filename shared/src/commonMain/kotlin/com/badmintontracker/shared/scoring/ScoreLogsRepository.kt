package com.badmintontracker.shared.scoring

import com.badmintontracker.shared.auth.accountOrNull
import com.badmintontracker.shared.players.MatchPlayers
import com.badmintontracker.shared.players.forgetting
import com.badmintontracker.shared.players.holds
import com.badmintontracker.shared.players.matchPlayers
import com.badmintontracker.shared.repo.rpcAllPages
import com.badmintontracker.shared.repo.selectAllPages
import com.badmintontracker.shared.util.SyncLock
import com.badmintontracker.shared.util.backupCorrupt
import com.badmintontracker.shared.util.randomUuid
import com.badmintontracker.shared.util.runSuspendCatching
import com.badmintontracker.shared.util.withLock
import com.russhwolf.settings.Settings
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Every match this account has scored, local first.
 *
 * Local first is not an optimisation here. A coach scores in a sports hall with no
 * signal, on a phone that goes in a bag between games, so every mutation lands in
 * memory and on disk synchronously and nothing between rallies awaits a network
 * call. [sync] is the only suspending write.
 *
 * Registry pattern from [com.badmintontracker.shared.localvideo.LocalVideoRepository];
 * owner-scoped cache envelope from
 * [com.badmintontracker.shared.repo.AnnotationLabelsRepositoryImpl].
 */
class ScoreLogsRepository internal constructor(
    /**
     * Null only in tests of the local half, which never reach the network. Every
     * suspending method on this class returns a failed Result rather than throwing
     * when it is null, so a mis-wired app graph surfaces as a sync error and not as
     * a crash between rallies.
     */
    private val client: SupabaseClient?,
    private val settings: Settings,
    // Internal so MatchScorer stamps moments with the same clock the store stamps rows with.
    internal val now: () -> Instant,
    /**
     * Whose matches these are. A seam for the same reason
     * [com.badmintontracker.shared.repo.AnnotationLabelsRepositoryImpl] has one:
     * the real answer comes from supabase-kt's asynchronously restored session,
     * which a test cannot control, and the owner decides whether the cache is
     * readable at all.
     */
    private val ownerId: () -> String?,
    /**
     * Called after every successful [sync] with the ids of every match this account
     * has, so a caller can reconcile things that point at matches by id.
     *
     * Here rather than at a render site because this is the only moment the set is
     * AUTHORITATIVE: [sync] pulls every row for the owner, page by page until the
     * server has no more, and already drops local logs the server no longer returns. In memory
     * the set is empty for the whole of a cold start's session restore, so a
     * consumer that asked then would conclude everything had been deleted.
     */
    private val onSynced: (Set<String>) -> Unit = {},
) {

    /**
     * The only constructor visible outside this module, and the only one the
     * exported Swift surface sees.
     */
    constructor(
        client: SupabaseClient,
        settings: Settings,
        now: () -> Instant,
        onSynced: (Set<String>) -> Unit = {},
    ) : this(client, settings, now, { client.auth.accountOrNull()?.id }, onSynced)

    /**
     * A store that never syncs. [sync] and [delete] return a failed Result; every
     * local operation works normally.
     *
     * The shape [com.badmintontracker.shared.localvideo.LocalVideoRepository] has,
     * and for the same reason: a local-first store is useful without a session, and
     * the Android view model tests live in a different Gradle module that cannot see
     * this class's internal test seam. [ownerId] is explicit because the cache is
     * owner scoped and there is no client here to ask.
     */
    constructor(settings: Settings, now: () -> Instant, ownerId: () -> String?) :
        this(null, settings, now, ownerId)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /**
     * A stored match plus whether this device has changes the server has not seen.
     * [dirty] rather than a timestamp comparison: the server stamps updated_at from
     * its own clock, and a courtside phone's clock is not something to arbitrate on.
     */
    @Serializable
    private data class StoredLog(
        val log: ScoreLog,
        val dirty: Boolean,
        val rejected: Boolean = false,
    )

    @Serializable
    private data class CachedLogs(
        @SerialName("owner_id") val ownerId: String?,
        val logs: List<StoredLog>,
        /**
         * Matches the coach deleted that the server has not confirmed deleting.
         * Defaulted, so a cache written before this field existed still reads.
         */
        @SerialName("pending_deletes") val pendingDeletes: List<String> = emptyList(),
    )

    @Serializable
    private data class CachedLinkedLogs(
        @SerialName("owner_id") val ownerId: String?,
        val logs: List<ScoreLog>,
    )

    private class Loaded(val logs: List<StoredLog>, val pendingDeletes: Set<String>)

    /**
     * Whose cache [stored] was read for. Held rather than re-asked, because the
     * answer changes underneath this store: supabase-kt restores the session
     * asynchronously, so on a cold start there is nobody signed in yet when this
     * runs. See [reloadForCurrentOwner].
     */
    private var loadedOwner: String? = currentOwnerId()

    // Two sessions for the same account must not share pending callbacks.
    private class Session(val owner: String)
    private var session = loadedOwner?.let(::Session)
    private var stored: List<StoredLog>

    /**
     * Ids deleted on this phone whose server delete has not succeeded yet. Without
     * it a delete made with no signal undoes itself: the match is gone locally,
     * still on the server, and to the merge in [sync] that is indistinguishable
     * from a match this device has simply never seen.
     */
    private var pendingDeletes: Set<String>

    init {
        val loaded = load(loadedOwner)
        stored = loaded.logs
        pendingDeletes = loaded.pendingDeletes
    }

    private val state = MutableStateFlow(stored.map { it.log })

    /** Newest first, which is the order the match list renders. */
    val logs: StateFlow<List<ScoreLog>> = state.asStateFlow()

    private val linkedState = MutableStateFlow(loadLinked(loadedOwner))

    /** Read-only coached score logs returned by `list_linked_score_logs()`. Never pushed or mutated. */
    val linkedLogs: StateFlow<List<ScoreLog>> = linkedState.asStateFlow()

    // Serializes read-modify-write cycles. The scoring surface writes from the main
    // thread and sync writes from a background dispatcher.
    private val lock = SyncLock()

    // Serializes concurrent sync() calls so two overlapping pulls/pushes cannot
    // race over pending deletes or dirty rows.
    private val syncMutex = Mutex()

    fun get(id: String): ScoreLog? = state.value.firstOrNull { it.id == id }

    /** Looks up an owned score log first, then a read-only coached score log. */
    fun getAny(id: String): ScoreLog? =
        state.value.firstOrNull { it.id == id } ?: linkedState.value.firstOrNull { it.id == id }

    fun create(
        title: String,
        rules: ScoringRules,
        setup: MatchSetup,
    ): ScoreLog {
        val timestamp = now()
        val log = ScoreLog(
            id = randomUuid(),
            videoId = null,
            title = title.trim(),
            rules = rules,
            setup = setup,
            events = emptyList(),
            status = ScoreLogStatus.LIVE,
            createdAt = timestamp,
            updatedAt = timestamp,
        )
        mutate { it + StoredLog(log, dirty = true) }
        return log
    }

    fun replaceEvents(id: String, events: List<ScoreEvent>) =
        edit(id) { it.copy(events = events) }

    /**
     * Everything the details editor can change, in one write: the title, the
     * format and who is on each side. One write, not a details write and then a
     * players write, because each can reach the server alone and the database
     * refuses a side that is both a profile and typed names, and a profile outside
     * singles - a refused row fails the whole [sync] batch. The typed names are
     * normalised here rather than trusted from the caller, so a partner typed into
     * a match that was then switched to singles is not stored: see [submittedPlayers].
     * The ids are stored as given.
     */
    fun updateDetails(
        id: String,
        title: String,
        format: MatchFormat?,
        players: MatchPlayers,
    ) = edit(id) {
        it.copy(
            title = title.trim(),
            format = format,
            homePlayerId = players.homePlayerId,
            awayPlayerId = players.awayPlayerId,
            homePlayers = submittedPlayers(players.homePlayers, format),
            awayPlayers = submittedPlayers(players.awayPlayers, format),
        )
    }

    /** Who is on each side, for a save that changes nothing else. Same normalisation as [updateDetails]. */
    fun assignPlayers(id: String, players: MatchPlayers) = edit(id) {
        it.copy(
            homePlayerId = players.homePlayerId,
            awayPlayerId = players.awayPlayerId,
            homePlayers = submittedPlayers(players.homePlayers, it.format),
            awayPlayers = submittedPlayers(players.awayPlayers, it.format),
        )
    }

    /**
     * A player was deleted: every cached match that named them keeps [name] as a
     * typed name and loses the id (the server does the same with a trigger, so a
     * dirty row pushed after it agrees). Only the matches that hold the id are
     * rewritten and marked dirty; the rest are left alone.
     *
     * A null [name] (this phone never knew it) rewrites only the dirty matches,
     * and leaves their side unnamed: see
     * [com.badmintontracker.shared.players.forgetting]. Those have to lose the id
     * now, or their push is refused and fails the whole [sync]. A clean match is
     * never pushed, so it can wait for the pull, which brings the server's row
     * with the name the trigger wrote; rewriting it here would push an empty side
     * over that name.
     */
    fun forgetPlayer(playerId: String, name: String?) = mutate { list ->
        list.map { stored ->
            val log = stored.log
            if (!log.matchPlayers.holds(playerId) || (name == null && !stored.dirty)) stored
            else {
                val after = log.matchPlayers.forgetting(playerId, name)
                StoredLog(
                    log.copy(
                        homePlayerId = after.homePlayerId,
                        awayPlayerId = after.awayPlayerId,
                        homePlayers = after.homePlayers,
                        awayPlayers = after.awayPlayers,
                        updatedAt = now(),
                    ),
                    dirty = true,
                )
            }
        }
    }

    /**
     * Who serves the first point. Only until a rally or a retirement has been
     * recorded: after that the serve is a consequence of the log, and rewriting its
     * seed would silently re-attribute every serve already played. Moments do not
     * close it, see [hasRallyOrRetirement].
     */
    fun setFirstServer(id: String, side: Side) {
        // Asked before editing, because edit() marks the row dirty and restamps it
        // whether or not anything changed.
        val log = get(id) ?: return
        if (log.events.hasRallyOrRetirement() || log.setup.firstServer == side) return
        edit(id) {
            if (it.events.hasRallyOrRetirement()) it else it.copy(setup = it.setup.copy(firstServer = side))
        }
    }

    fun finish(id: String) =
        edit(id) { it.copy(status = ScoreLogStatus.UNBOUND) }

    /**
     * Binds this match to a video. Called only once the videos row is known to
     * exist: score_logs.video_id has a foreign key to it, and sync() upserts every
     * dirty row in a single call, so pushing a binding early would stop every match
     * on the phone from syncing rather than just this one.
     */
    fun attachVideo(id: String, videoId: String) =
        edit(id) { it.copy(videoId = videoId, status = ScoreLogStatus.BOUND) }

    /**
     * Takes the video away and leaves the points. Mirrors what the database does on
     * its own when a video is deleted (the ON DELETE SET NULL plus the
     * unbind_score_log_on_video_delete trigger), so that the phone does not go on
     * advertising clips for a video that is gone until the next sync.
     *
     * Its first-class caller is [removeMatchVideoOrMessage], the match page's
     * "Remove video" / "Change video"; the match list's own delete path calls it
     * too, to mirror the trigger for a match it is deleting outright.
     */
    fun detachVideo(id: String) =
        edit(id) { it.copy(videoId = null, status = ScoreLogStatus.UNBOUND) }

    /** Drops a match from this device without touching the server. Used by [delete] and by sign-out. */
    fun removeLocally(id: String) = mutate { list -> list.filterNot { it.log.id == id } }

    private fun edit(id: String, transform: (ScoreLog) -> ScoreLog) = mutate { list ->
        list.map {
            if (it.log.id != id) it
            else StoredLog(transform(it.log).copy(updatedAt = now()), dirty = true)
        }
    }

    private fun mutate(transform: (List<StoredLog>) -> List<StoredLog>) = lock.withLock {
        // A session that has finished restoring since `stored` was read makes the
        // cache readable, and the write has to land on THAT list. Only this
        // direction: an owner that has gone away mid-session is handled by
        // persist, which keeps stamping the one it loaded for.
        val owner = currentOwnerId()
        if (owner != null && owner != loadedOwner) adopt(owner)
        persist(transform(stored))
    }

    /** Caller must hold [lock]. */
    private fun persist(next: List<StoredLog>) {
        val sorted = next.sortedByDescending { it.log.createdAt }
        stored = sorted
        // Never stamp an unknown owner onto the payload. A write landing while the
        // session is between states would otherwise make every match on the phone
        // permanently unreadable, which is far worse than whatever the write was
        // recording.
        val owner = loadedOwner
        // With nobody to write for, memory is all this touches. `stored` is the
        // empty list a cold start reads before the session is back, and a payload
        // with no owner is one loadStored refuses anyway, so writing it could only
        // ever replace a readable cache with an unreadable one.
        if (owner != null) {
            settings.putString("$KEY_CACHE:$owner", json.encodeToString(
                CachedLogs.serializer(), CachedLogs(owner, sorted, pendingDeletes.toList()),
            ))
        }
        state.value = sorted.map { it.log }
    }

    /** Caller must hold [lock], or be the constructor. */
    private fun adopt(owner: String?) {
        val loaded = load(owner)
        loadedOwner = owner
        session = owner?.let(::Session)
        stored = loaded.logs
        pendingDeletes = loaded.pendingDeletes
        linkedState.value = loadLinked(owner)
    }

    // The v1 cache used one slot for the whole device. Only its original
    // owner may migrate it. Keep the old bytes if the copy cannot be verified.
    private fun <T : Any> accountCache(
        key: String, owner: String, decode: (String) -> T, belongs: (T) -> Boolean,
    ): T? {
        val scoped = "$key:$owner"
        val current = settings.getStringOrNull(scoped)
        val activeKey = if (current != null) scoped else key
        val bytes = current ?: settings.getStringOrNull(key) ?: return null
        val decoded = runCatching { decode(bytes) }.getOrElse {
            settings.backupCorrupt(activeKey, bytes)
            return null
        }
        val value = decoded.takeIf(belongs) ?: return null
        if (current == null) {
            settings.putString(scoped, bytes)
            if (settings.getStringOrNull(scoped) == bytes) settings.remove(key)
        }
        return value
    }

    private fun load(owner: String?): Loaded {
        val nothing = Loaded(emptyList(), emptySet())
        if (owner == null) return nothing
        val cached = accountCache(KEY_CACHE, owner,
            { json.decodeFromString(CachedLogs.serializer(), it) }, { it.ownerId == owner },
        ) ?: return nothing
        return Loaded(cached.logs.sortedByDescending { it.log.createdAt }, cached.pendingDeletes.toSet())
    }

    private fun loadLinked(owner: String?): List<ScoreLog> {
        if (owner == null) return emptyList()
        val cached = accountCache(KEY_LINKED_CACHE, owner,
            { json.decodeFromString(CachedLinkedLogs.serializer(), it) }, { it.ownerId == owner },
        ) ?: return emptyList()
        return cached.logs.sortedByDescending { it.createdAt }
    }

    /** Called under the store lock at every boundary that can change owners. */
    private fun active(request: Session) = session === request && currentOwnerId() == request.owner

    private fun beginRequest(): Session? = lock.withLock {
        val owner = currentOwnerId()
        if (owner != loadedOwner) {
            adopt(owner)
            state.value = stored.map { it.log }
        }
        session
    }

    /**
     * Refreshes the signed-in player's read-only coached score logs via
     * `list_linked_score_logs()`. Never touches the writable [logs] cache.
     */
    suspend fun refreshLinkedLogs(): Result<Unit> {
        val request = beginRequest() ?: return Result.failure(IllegalStateException("Not signed in."))
        val postgrest = client?.postgrest ?: return Result.failure(
            IllegalStateException("Not signed in.")
        )
        return runSuspendCatching {
            val rows = postgrest.rpcAllPages<ScoreLog>("list_linked_score_logs") {
                check(lock.withLock { active(request) }) { "Account changed during refresh" }
                order("created_at", Order.DESCENDING)
                order("id", Order.ASCENDING)
            }.sortedByDescending { it.createdAt }
            lock.withLock {
                if (!active(request)) return@withLock
                linkedState.value = rows
                settings.putString(
                    "$KEY_LINKED_CACHE:${request.owner}",
                    json.encodeToString(CachedLinkedLogs.serializer(), CachedLinkedLogs(request.owner, rows)),
                )
            }
        }
    }

    fun reloadForCurrentOwner() {
        beginRequest()
    }

    /**
     * Pushes what this device changed, then takes the server's list for everything
     * it did not.
     *
     * Single writer per account: one phone scores a match, and a second device
     * following along is L3, which is not proposed. So a locally dirty row always
     * wins over its server copy - the only way both could have changed is a second
     * writer this release does not have. L3 replaces this rule outright, and the
     * log being append-only is what will let it replay rather than reconcile.
     */
    suspend fun sync(): Result<Unit> {
        // Capture the caller before waiting behind another sync. Even queued
        // work belongs to the account that requested it.
        val request = beginRequest() ?: return Result.failure(IllegalStateException("Not signed in."))
        return syncMutex.withLock { syncFor(request) }
    }

    private suspend fun syncFor(request: Session): Result<Unit> {
        val postgrest = client?.postgrest ?: return Result.failure(
            IllegalStateException("Not signed in.")
        )
        return runSuspendCatching {
            // Deletes first, chunked to stay well under URL length limits, so the
            // pull below already reflects them.
            val pending = lock.withLock {
                if (!active(request)) return@runSuspendCatching
                pendingDeletes.toList()
            }
            for (chunk in pending.chunked(DELETE_CHUNK)) {
                if (!lock.withLock { active(request) }) return@runSuspendCatching
                postgrest.from(TABLE).delete { filter { isIn("id", chunk) } }
                settle(request, chunk)
            }

            val dirty = lock.withLock {
                if (!active(request)) return@runSuspendCatching
                stored.filter { it.dirty && !it.rejected }.map { it.log }
            }
            val dirtyById = dirty.associateBy { it.id }
            val pushedById = mutableMapOf<String, ScoreLog>()
            val rejectedIds = mutableSetOf<String>()
            if (dirty.isNotEmpty()) {
                try {
                    for (chunk in dirty.chunked(UPSERT_CHUNK)) {
                        if (!lock.withLock { active(request) }) return@runSuspendCatching
                        // Strip owner_id so newly created logs (ownerId == null) and edited synced
                        // logs (ownerId != null) serialize with identical JSON keys (PostgREST PGRST102).
                        val wire = chunk.map { it.copy(ownerId = null) }
                        try {
                            postgrest.from(TABLE).upsert(wire)
                            chunk.forEach { pushedById[it.id] = it }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Throwable) {
                            if (!e.isPermanentScoreLogRejection()) throw e
                            if (chunk.size == 1) {
                                rejectedIds += chunk.single().id
                            } else {
                                for (row in chunk) {
                                    if (!lock.withLock { active(request) }) return@runSuspendCatching
                                    try {
                                        postgrest.from(TABLE).upsert(listOf(row.copy(ownerId = null)))
                                        pushedById[row.id] = row
                                    } catch (ce: CancellationException) {
                                        throw ce
                                    } catch (rowErr: Throwable) {
                                        if (rowErr.isPermanentScoreLogRejection()) {
                                            rejectedIds += row.id
                                        } else {
                                            throw rowErr
                                        }
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    if (rejectedIds.isNotEmpty()) {
                        lock.withLock {
                            if (active(request)) {
                                val marked = stored.map { item ->
                                    if (item.log.id in rejectedIds && item.dirty && item.log == dirtyById[item.log.id]) {
                                        item.copy(rejected = true)
                                    } else item
                                }
                                persist(marked)
                            }
                        }
                    }
                }
            }

            if (!lock.withLock { active(request) }) return@runSuspendCatching
            // Paged, because everything below reads "not in this list" as "deleted
            // elsewhere": a pull PostgREST had cut off at max_rows would remove the
            // matches past the cut from the phone.
            val remote = postgrest.from(TABLE).selectAllPages<ScoreLog> {
                check(lock.withLock { active(request) }) { "Account changed during sync" }
                order("created_at", Order.DESCENDING)
                order("id", Order.ASCENDING)
            }

            val knownIds: Set<String>? = lock.withLock {
                if (!active(request)) return@withLock null
                // Compared by content, not by id. A row that is still byte for byte
                // what we pushed is settled and takes the server's copy; a row that
                // has changed since - the coach scored while the request was on the
                // wire - is still ahead of the server and keeps its local version.
                // Comparing ids instead would silently un-score that rally.
                val localById = stored.associateBy { it.log.id }
                val merged = remote.filterNot { it.id in pendingDeletes }.map { row ->
                    val local = localById[row.id]
                    when {
                        local == null -> StoredLog(row, dirty = false)
                        local.dirty && local.log != pushedById[row.id] -> local
                        else -> StoredLog(row, dirty = false)
                    }
                }
                val remoteIds = remote.map { it.id }.toSet()
                // A dirty row the server has not acknowledged yet must not vanish
                // because the pull did not contain it.
                val unacknowledged = stored.filter { it.dirty && it.log.id !in remoteIds }
                persist(merged + unacknowledged)
                if (active(request)) stored.map { it.log.id }.toSet() else null
            }
            // Invoke onSynced OUTSIDE lock to prevent AB-BA lock-order deadlocks
            // with downstream stores (e.g. localVideos.lock).
            if (knownIds != null && lock.withLock { active(request) }) {
                onSynced(knownIds)
            }
        }
    }

    private fun Throwable.isPermanentScoreLogRejection(): Boolean {
        val text = buildString {
            append(message.orEmpty())
            if (this@isPermanentScoreLogRejection is RestException) {
                append(' ').append(error)
                append(' ').append(description.orEmpty())
            }
        }.lowercase()
        return text.contains("42501") ||
            text.contains("23503") ||
            text.contains("23514") ||
            text.contains("22p02") ||
            text.contains("row-level security") ||
            text.contains("foreign key") ||
            text.contains("check constraint") ||
            text.contains("belongs to another coach")
    }

    /**
     * Removes a match everywhere. The local removal happens whether or not the
     * server call succeeds: the row is the user's own, the gesture is explicit, and
     * a match that reappears after a failed delete is the worse outcome. A delete
     * the server did not hear is kept in [pendingDeletes], which keeps the row out
     * of the next pull and has [sync] send the delete again.
     */
    suspend fun delete(id: String): Result<Unit> {
        val request = beginRequest() ?: return Result.failure(IllegalStateException("Not signed in."))
        lock.withLock {
            if (!active(request)) return Result.failure(IllegalStateException("Account changed"))
            pendingDeletes = pendingDeletes + id
            persist(stored.filterNot { it.log.id == id })
        }
        val postgrest = client?.postgrest ?: return Result.failure(
            IllegalStateException("Not signed in.")
        )
        return runSuspendCatching {
            postgrest.from(TABLE).delete { filter { eq("id", id) } }
            settle(request, listOf(id))
        }
    }

    private fun settle(request: Session, ids: Collection<String>) = lock.withLock {
        if (!active(request)) return@withLock
        pendingDeletes = pendingDeletes - ids.toSet()
        persist(stored)
    }

    private fun currentOwnerId(): String? = ownerId()

    internal companion object {
        const val KEY_CACHE = "score_logs_cache"
        const val KEY_LINKED_CACHE = "linked_score_logs_cache_v1"
        const val TABLE = "score_logs"
        private const val DELETE_CHUNK = 100
        private const val UPSERT_CHUNK = 100
    }
}
