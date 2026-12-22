package com.badmintontracker.shared.local

import com.badmintontracker.analysis.player.CourtAnalysis
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.raw.RawInferenceCodec
import com.badmintontracker.analysis.replay.CourtReplay
import com.badmintontracker.shared.model.CourtKeypoints
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Private detections stay outside git. The marks refer to six contiguous excerpts of one edited video. */
class CourtTimingCorpusTest {
    private data class Span(val start: Double, val end: Double) {
        fun overlap(b: Span) = maxOf(0.0, minOf(end, b.end) - maxOf(start, b.start))
        val length get() = end - start
    }

    @Test fun compareDetectorReviewsAndCourtTimeTo24ApproximateIntervals() {
        val root = System.getenv("COURT_TIMING_CORPUS")?.let(::File)
        if (root == null) {
            println("SKIPPED: set COURT_TIMING_CORPUS to the directory with the six raw captures and marks.json")
            return
        }
        val marks = Json.decodeFromString<CourtKeypoints>(File(root, "marks.json").readText())
        val anchors = javaClass.getResourceAsStream("/wide-view-anchors.csv")!!.bufferedReader().useLines { lines ->
            lines.drop(1).map { line ->
                val (_, a, b) = line.split(',')
                Span(a.toDouble(), b.toDouble())
            }.toList()
        }
        val core = mutableListOf<Span>()
        val reviews = mutableListOf<Span>()
        val windows = mutableListOf<Span>()
        val starts = mapOf("desktop" to 0, "second" to 80, "dev" to 152, "validation" to 218, "final" to 300, "reserve" to 370)
        for ((clip, offset) in starts) {
            val raw = RawInferenceCodec.decode(File(root, "$clip.raw").readBytes())
            RallyPredictions.validate(raw)
            val engine = object : LocalInferenceEngine {
                override suspend fun run(videoPath: String, markingTimeS: Double?, onProgress: (Float) -> Unit) = raw
            }
            val outcome = runBlocking { LocalAnalysisCoordinator(engine).analyze(clip, marks).getOrThrow() }
            val near = outcome.playerTrack
            val far = outcome.selections.first { it.side == CourtSide.FAR }.track
            val fps = outcome.result.fps
            val replay = requireNotNull(CourtReplay.fromTracks(near, far, fps, outcome.replayData))
            val court = CourtAnalysis(near, far, fps, replay, emptyList(), false, "")
            core += outcome.clipWindows.map { Span(it.rally.startTimestamp + offset, it.rally.endTimestamp + offset) }
            reviews += (0 until replay.rallyCount).map {
                val r = requireNotNull(replay.rallyEnding(it))
                Span(r.start + offset, r.finish + offset)
            }
            windows += court.windows.map { Span(it.startSeconds + offset, it.endSeconds + offset) }
        }
        // Keep the unmerged intervals for counting splits and merges.
        val union = mutableListOf<Span>()
        for (w in windows.sortedBy { it.start }) {
            val last = union.lastOrNull()
            if (last == null || last.end < w.start) union.add(w)
            else union[union.lastIndex] = Span(last.start, maxOf(last.end, w.end))
        }
        val covered = anchors.sumOf { a -> union.sumOf(a::overlap) }
        val missed = anchors.sumOf { it.length } - covered
        val extra = union.sumOf { it.length } - covered
        val splits = anchors.count { a -> windows.count { it.overlap(a) > 0 } > 1 }
        val merges = windows.count { w -> anchors.count { it.overlap(w) > 0 } > 1 }
        for (a in anchors) {
            fun List<Span>.hits() = filter { it.overlap(a) > 0 }
            println("$a missed=${a.length - union.sumOf(a::overlap)} core=${core.hits()} replay=${reviews.hits()} court=${windows.hits()}")
        }
        val report = "marked=${anchors.size} covered=$covered missed=$missed extra=$extra splits=$splits merges=$merges"
        println(report)
        assertTrue(anchors.size == 24 && missed <= 20.160001 && extra <= 11.960001 && splits == 0 && merges == 0, report)
    }
}
