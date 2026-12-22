package com.badmintontracker.shared.repo

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.minutes

class ThumbnailUrlCacheTest {
    private var clock = Instant.parse("2026-09-25T10:00:00Z")
    private val cache = ThumbnailUrlCache(ttl = 50.minutes, now = { clock })
    private var signs = 0
    private val sign: suspend (String) -> String? = { path -> signs++; "https://x/$path?t=$signs" }

    @Test
    fun a_path_is_signed_once_while_its_url_is_fresh() = runTest {
        cache.get("a.jpg", sign) shouldBe "https://x/a.jpg?t=1"
        clock = clock.plus(49.minutes)
        cache.get("a.jpg", sign) shouldBe "https://x/a.jpg?t=1"
        signs shouldBe 1
    }

    @Test
    fun a_url_is_signed_again_before_the_one_hour_signature_lapses() = runTest {
        cache.get("a.jpg", sign)
        clock = clock.plus(51.minutes)
        cache.get("a.jpg", sign) shouldBe "https://x/a.jpg?t=2"
    }

    @Test
    fun a_failed_signature_is_not_remembered() = runTest {
        cache.get("a.jpg") { null } shouldBe null
        cache.get("a.jpg", sign) shouldBe "https://x/a.jpg?t=1"
    }

    @Test
    fun cancelling_in_flight_signer_does_not_deadlock_waiters() = runTest {
        val started = CompletableDeferred<Unit>()
        val never = CompletableDeferred<Unit>()
        var attempts = 0

        val first = async {
            cache.get("a.jpg") {
                attempts++
                started.complete(Unit)
                never.await()
                "never"
            }
        }
        started.await()

        val waiter = async {
            cache.get("a.jpg") { path ->
                attempts++
                "https://x/$path?recovered=$attempts"
            }
        }
        testScheduler.runCurrent()

        first.cancel(CancellationException("caller navigated away"))
        assertFailsWith<CancellationException> { first.await() }

        // Waiter must wake up, retry, and succeed rather than hanging forever.
        waiter.await() shouldBe "https://x/a.jpg?recovered=2"
    }
}
