package com.badmintontracker.android.localanalysis

import io.kotest.matchers.shouldBe
import org.junit.Test

class RunningClockTest {

    private var now = 1_000_000L
    private val watch = DecodeStallWatch(RunningClock(clockMs = { now }))

    /** The decode loop waiting: it asks every 20 ms. */
    private fun waitFor(ms: Long) = repeat((ms / 20).toInt()) { now += 20; watch.stalled() }

    @Test
    fun a_process_that_was_frozen_is_not_a_decoder_that_hung() {
        watch.inputQueued()
        waitFor(100)
        now += 3 * 60 * 60 * 1000L
        watch.stalled() shouldBe false
    }

    @Test
    fun a_decoder_that_does_not_answer_still_stalls_at_15_s() {
        watch.inputQueued()
        waitFor(14_980)
        watch.stalled() shouldBe false
        waitFor(20)
        watch.stalled() shouldBe true
    }
}
