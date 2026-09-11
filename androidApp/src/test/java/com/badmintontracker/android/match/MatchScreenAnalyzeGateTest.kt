package com.badmintontracker.android.match

import com.badmintontracker.shared.localvideo.AnalyzeStage
import com.badmintontracker.shared.localvideo.LocalVideoEntry
import io.kotest.matchers.shouldBe
import kotlin.test.Test

/**
 * The match page's own "Analyze" overflow item. Mirrors
 * `LocalVideoListViewModel.kt`'s `canAnalyze` rule exactly, because the two
 * screens must agree on when an ungated Analyze item leaves the coach with a
 * live-looking button over a run already in progress - see
 * `LocalAnalysisRunner.kt`'s own doc comment for what pressing it then does.
 */
class MatchScreenAnalyzeGateTest {

    private fun entry(stage: AnalyzeStage) = LocalVideoEntry(
        id = "e1", uri = "file:///v/e1.mp4", displayName = "e1.mp4",
        durationMs = 1_000, sizeBytes = 1, addedAtEpochMs = 0, stage = stage,
    )

    @Test
    fun analyze_is_offered_for_a_fresh_or_failed_entry_with_no_device_run() {
        canAnalyzeLocalVideo(entry(AnalyzeStage.LOCAL), deviceRunning = false) shouldBe true
        canAnalyzeLocalVideo(entry(AnalyzeStage.FAILED), deviceRunning = false) shouldBe true
    }

    @Test
    fun analyze_is_hidden_while_a_device_run_is_in_flight() {
        // A device run leaves the stage on LOCAL for its whole length; asking
        // the stage alone leaves this item live over the run it started - the
        // same trap Remove was fixed for one item above this one.
        canAnalyzeLocalVideo(entry(AnalyzeStage.LOCAL), deviceRunning = true) shouldBe false
        canAnalyzeLocalVideo(entry(AnalyzeStage.FAILED), deviceRunning = true) shouldBe false
    }

    @Test
    fun analyze_is_hidden_for_a_settled_or_mid_pipeline_stage() {
        canAnalyzeLocalVideo(entry(AnalyzeStage.UPLOADING), deviceRunning = false) shouldBe false
        canAnalyzeLocalVideo(entry(AnalyzeStage.PROCESSING), deviceRunning = false) shouldBe false
        canAnalyzeLocalVideo(entry(AnalyzeStage.ANALYZED), deviceRunning = false) shouldBe false
    }

    @Test
    fun analyze_is_hidden_when_there_is_no_entry() {
        canAnalyzeLocalVideo(null, deviceRunning = false) shouldBe false
    }
}
