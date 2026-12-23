package com.badmintontracker.shared.local

import com.badmintontracker.shared.util.SyncLock
import com.badmintontracker.shared.util.withLock
import com.russhwolf.settings.Settings

/**
 * Which on-device runs have begun and not ended, on disk.
 *
 * A run lives in memory, for an hour and more. When the phone ends the app under
 * it, nothing is left to say so: the match reads "Not analyzed", as if the coach
 * had never asked. What is still listed here when the app starts again is a run
 * that was lost.
 *
 * Per account, like everything a run stores. One instance per process.
 */
class DeviceRunLedger(private val settings: Settings) {

    private val lock = SyncLock()

    /** Begun by this process, so not lost however long they have been going. */
    private val ours = mutableSetOf<Pair<String?, String>>()

    fun begin(ownerId: String?, entryId: String) = lock.withLock {
        ours += ownerId to entryId
        store(ownerId, stored(ownerId) + entryId)
    }

    /** The run is over, however it went: done, failed or stopped. */
    fun end(ownerId: String?, entryId: String) = lock.withLock {
        ours -= ownerId to entryId
        store(ownerId, stored(ownerId) - entryId)
    }

    /**
     * The runs an earlier process of the app began and never ended, of the videos in
     * [entryIds]. Each is told once: a coach who then has the match analyzed in the
     * cloud must not read about the lost run at every start.
     */
    fun takeInterrupted(ownerId: String?, entryIds: Set<String>): Set<String> = lock.withLock {
        val all = stored(ownerId)
        val lost = all.filterTo(mutableSetOf()) { it in entryIds && (ownerId to it) !in ours }
        if (lost.isNotEmpty()) store(ownerId, all - lost)
        lost
    }

    // Entry ids are letters, digits, - and _, so a comma separates them.
    private fun stored(ownerId: String?): Set<String> =
        settings.getString(key(ownerId), "").split(',').filterTo(mutableSetOf()) { it.isNotEmpty() }

    private fun store(ownerId: String?, entryIds: Set<String>) {
        if (entryIds.isEmpty()) settings.remove(key(ownerId))
        else settings.putString(key(ownerId), entryIds.joinToString(","))
    }

    private fun key(ownerId: String?) = "device_runs.${ownerId.orEmpty()}"
}
