package com.badmintontracker.shared.local

import com.russhwolf.settings.MapSettings
import io.kotest.matchers.shouldBe
import kotlin.test.Test

class DeviceRunLedgerTest {

    private val disk = MapSettings()

    /** The app as it starts again: a new ledger over the same storage. */
    private fun restarted() = DeviceRunLedger(disk)

    private val all = setOf("a", "b", "c")

    @Test
    fun a_run_the_app_was_closed_under_is_told_at_the_next_start() {
        DeviceRunLedger(disk).run { begin("coach", "a"); begin("coach", "b"); end("coach", "b") }
        restarted().takeInterrupted("coach", all) shouldBe setOf("a")
    }

    @Test
    fun it_is_told_once() {
        DeviceRunLedger(disk).begin("coach", "a")
        restarted().takeInterrupted("coach", all)
        restarted().takeInterrupted("coach", all) shouldBe emptySet()
    }

    @Test
    fun a_run_still_going_is_not_an_interrupted_one() {
        DeviceRunLedger(disk).begin("coach", "a")
        val now = restarted()
        now.begin("coach", "b")
        now.takeInterrupted("coach", all) shouldBe setOf("a")
        // Still on record: this process may yet be closed under it.
        restarted().takeInterrupted("coach", all) shouldBe setOf("b")
    }

    @Test
    fun a_run_started_again_is_no_longer_interrupted() {
        DeviceRunLedger(disk).begin("coach", "a")
        restarted().run {
            begin("coach", "a")
            takeInterrupted("coach", all) shouldBe emptySet()
        }
    }

    @Test
    fun one_account_is_not_told_about_anothers() {
        DeviceRunLedger(disk).begin("coach", "a")
        restarted().takeInterrupted("other", all) shouldBe emptySet()
        restarted().takeInterrupted("coach", all) shouldBe setOf("a")
    }

    @Test
    fun a_video_the_list_does_not_have_yet_waits() {
        // The list is read from disk when the account is known, which may be after
        // the first question.
        DeviceRunLedger(disk).begin("coach", "a")
        val now = restarted()
        now.takeInterrupted("coach", emptySet()) shouldBe emptySet()
        now.takeInterrupted("coach", all) shouldBe setOf("a")
    }
}
