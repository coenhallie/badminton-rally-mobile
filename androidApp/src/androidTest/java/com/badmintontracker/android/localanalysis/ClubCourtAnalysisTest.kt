package com.badmintontracker.android.localanalysis

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.badmintontracker.analysis.player.CourtAnalysis
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.raw.RawInferenceCodec
import com.badmintontracker.shared.local.LocalAnalysisCoordinator
import com.badmintontracker.shared.model.CourtKeypoints
import com.badmintontracker.shared.model.toAnalysis
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Paired with LocalInferenceEngineTests.testClubCourtAnalysis. See tools/corpus/README.md. */
@RunWith(AndroidJUnit4::class)
class ClubCourtAnalysisTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "club-test")
    private val video = File(root, "source.mov")

    private fun requireClub() {
        assumeTrue("Pass -e runClub true", InstrumentationRegistry.getArguments().getString("runClub") == "true")
        check(video.isFile) { "Stage the club recording first" }
    }

    /** Exercise both passes without running inference. A retry must restart
     * at frame zero and never duplicate a frame already sent to the consumer. */
    @Test
    fun clubHevcFrameClock() {
        requireClub()
        val source = VideoFrameSource(video)
        val first = mutableListOf<Double>()
        repeat(2) { pass ->
            var seen = 0
            source.forEachFrame { index, seconds, image ->
                assertEquals(seen++, index)
                assertEquals(1920, image.width)
                assertEquals(1080, image.height)
                if (pass == 0) {
                    assertTrue(first.isEmpty() || seconds > first.last())
                    first.add(seconds)
                } else {
                    assertEquals(first[index], seconds, .000001)
                }
            }
            assertEquals(603, seen)
        }
    }

    @Test
    fun clubReplayInputs() = runBlocking {
        requireClub()
        assumeTrue(InstrumentationRegistry.getArguments().getString("exportInputs") == "true")
        val marks = Json.decodeFromString<CourtKeypoints>(File(root, "marks.json").readText())
        val failed = AtomicBoolean()
        val engine = AndroidLocalInferenceEngine(
            context, poseModelPath = ModelCatalog.path(context, Model.POSE), marks = marks.toAnalysis(),
            log = {
                if ("Far-court pass failed" in it) failed.set(true)
                Log.i("VolleyaClub", it)
            },
        )
        val raw = engine.run(video.path, markingTimeS = 0.1) {}
        assertFalse(failed.get())
        assertEquals(603, raw.frames.size)
        File(root, "club-android.raw").writeBytes(RawInferenceCodec.encode(raw))
    }

    @Test
    fun clubCourtAnalysis() = runBlocking {
        requireClub()
        val points = File(root, "marks.json")
        val marks = Json.decodeFromString<CourtKeypoints>(points.readText())
        val failed = AtomicBoolean()
        val log: (String) -> Unit = {
            if ("Far-court pass failed" in it) failed.set(true)
            Log.i("VolleyaClub", it)
        }
        val engine = AndroidLocalInferenceEngine(
            context, poseModelPath = ModelCatalog.path(context, Model.POSE), marks = marks.toAnalysis(), log = log,
        )
        val start = SystemClock.elapsedRealtime()
        val result = LocalAnalysisCoordinator(engine, log).analyze(video.path, marks) {}.getOrThrow()
        log("Analysis took ${SystemClock.elapsedRealtime() - start} ms")
        assertEquals(603, result.result.totalFrames)
        assertFalse(failed.get())
        val store = PlayerTrackStore(root)
        assertTrue(result.selections.any { it.track.samples.isNotEmpty() })
        store.saveAll("club", TrackSource.LOCAL, result.selections, result.result.fps, result.replayData)
        val stored = checkNotNull(store.load("club"))
        val replay = checkNotNull(stored.courtReplay())
        val study = CourtAnalysis(
            stored.near, stored.tracks.firstOrNull { it.side == CourtSide.FAR }?.track, stored.fps,
            replay, emptyList(), cloud = false, changes = "",
        )
        assertTrue(study.hasSourceTimes)
        assertTrue(study.canSwitch)
        assertEquals(1, replay.rallyCount)
        val window = study.windows.single()
        assertFalse(study.uncertain(window.index))
        assertTrue(window.startSeconds in 6.0..7.3 && window.endSeconds in 15.5..17.0)
        for (side in listOf(CourtSide.NEAR, CourtSide.FAR)) {
            val map = study.heat(side, ralliesOnly = true, estimates = true)
            log("${side.name} ${map.observedSeconds} s, coverage ${map.coverage}")
            assertTrue(map.observedSeconds > 0 && map.coverage in 0.0..1.0)
        }
    }
}
