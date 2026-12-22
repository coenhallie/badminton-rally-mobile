package com.badmintontracker.shared.util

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

/**
 * Like [kotlin.recoverCatching], but always rethrows [CancellationException]
 * both when [this] already wraps one and when [transform] throws one.
 */
internal inline fun <T> Result<T>.recoverSuspendCatching(
    transform: (Throwable) -> T,
): Result<T> = fold(
    onSuccess = { Result.success(it) },
    onFailure = { err ->
        if (err is CancellationException) throw err
        runSuspendCatching { transform(err) }
    },
)
