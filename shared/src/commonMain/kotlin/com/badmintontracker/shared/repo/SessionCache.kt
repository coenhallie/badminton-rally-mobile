package com.badmintontracker.shared.repo

import com.badmintontracker.shared.util.SyncLock
import com.badmintontracker.shared.util.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A snapshot shared by screens. Network calls always run outside the lock. */
internal class SessionCache<T>(private val empty: T) {
    private val lock = SyncLock()
    private val state = MutableStateFlow(empty)
    val values = state.asStateFlow()

    // A clear invalidates every pending operation. A save or a newer refresh
    // invalidates only older reads, so independent saves can still both land.
    private var sessionId = 0L
    private var revision = 0L
    val session: Long get() = lock.withLock { sessionId }

    suspend fun refresh(load: suspend () -> T): T {
        val request = lock.withLock { ++revision }
        val rows = load()
        return lock.withLock {
            if (request == revision) state.value = rows
            state.value
        }
    }

    fun update(forSession: Long = session, change: (T) -> T) = lock.withLock {
        if (forSession != sessionId) return@withLock
        revision++
        state.value = change(state.value)
    }

    fun clear() = lock.withLock {
        sessionId++
        revision++
        state.value = empty
    }
}
