package com.badmintontracker.android

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import kotlin.test.Test

class RunSuspendCatchingTest {

    @Test
    fun rethrows_cancellation_exception() {
        shouldThrow<CancellationException> {
            runSuspendCatching { throw CancellationException("cancelled") }
        }
    }

    @Test
    fun wraps_ordinary_exceptions_as_failure() {
        val result = runSuspendCatching { throw IllegalStateException("boom") }
        result.isFailure shouldBe true
        result.exceptionOrNull()?.message shouldBe "boom"
    }

    @Test
    fun returns_success_value() {
        runSuspendCatching { 42 }.getOrNull() shouldBe 42
    }
}
