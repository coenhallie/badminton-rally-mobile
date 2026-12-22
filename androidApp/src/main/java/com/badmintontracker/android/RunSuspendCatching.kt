package com.badmintontracker.android

import kotlinx.coroutines.CancellationException

/**
 * Like [kotlin.runCatching], but always rethrows [CancellationException] so
 * structured concurrency is never defeated inside suspending functions.
 */
internal inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (ce: CancellationException) {
    throw ce
} catch (t: Throwable) {
    Result.failure(t)
}
