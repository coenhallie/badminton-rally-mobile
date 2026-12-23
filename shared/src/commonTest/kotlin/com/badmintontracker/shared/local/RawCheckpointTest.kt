package com.badmintontracker.shared.local

import com.badmintontracker.analysis.raw.RawFrame
import com.badmintontracker.analysis.raw.RawHeader
import com.badmintontracker.analysis.raw.RawInference
import com.badmintontracker.analysis.raw.RawInferenceCodec
import com.badmintontracker.analysis.raw.RawShuttle
import com.badmintontracker.shared.model.CourtKeypoints
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

class RawCheckpointTest {

    private class MemoryFile(var bytes: ByteArray? = null, private val full: Boolean = false) : CheckpointFile {
        override fun read(block: (Long, (ByteArray, Int, Int) -> Int) -> Unit) {
            val all = bytes ?: return
            var at = 0
            block(all.size.toLong()) { into, offset, count ->
                val n = minOf(count, all.size - at)
                all.copyInto(into, offset, at, at + n)
                at += n
                n
            }
        }

        override fun write(block: ((ByteArray, Int) -> Unit) -> Unit) {
            var out = ByteArray(0)
            block { piece, count ->
                if (full) error("No space left on device")
                out += piece.copyOf(count)
            }
            bytes = out
        }

        override fun delete() { bytes = null }
    }

    private class FakeEngine(private val result: () -> RawInference) : LocalInferenceEngine {
        var ran = 0
        override suspend fun run(videoPath: String, markingTimeS: Double?, onProgress: (Float) -> Unit): RawInference {
            ran++
            return result()
        }
    }

    private val marks = CourtKeypoints(
        topLeft = listOf(200f, 200f), topRight = listOf(1700f, 200f),
        bottomRight = listOf(1700f, 900f), bottomLeft = listOf(200f, 900f),
        netLeft = listOf(200f, 550f), netRight = listOf(1700f, 550f),
        serviceLineNearLeft = listOf(200f, 430f), serviceLineNearRight = listOf(1700f, 430f),
        serviceLineFarLeft = listOf(200f, 670f), serviceLineFarRight = listOf(1700f, 670f),
        centerNear = listOf(950f, 430f), centerFar = listOf(950f, 670f),
        markedAtSeconds = 0.1,
    )

    private val raw = RawInference(
        RawHeader(RawInferenceCodec.VERSION, 30.0, 90, 1920, 1080, "models@1"),
        List(90) { RawFrame(it, it / 30.0, RawShuttle(300f + it, 400f, 0.9f, true), emptyList(), emptyList()) },
    )

    @Test
    fun a_run_that_ended_after_the_inference_is_picked_up_there() = runTest {
        val file = MemoryFile()
        // The first run gets no further than the inference: these marks cannot be read.
        val unreadable = marks.copy(topLeft = emptyList())
        val first = LocalAnalysisCoordinator(FakeEngine { raw }, checkpoint = RawCheckpoint(file, "k"))
            .analyze("m.mp4", unreadable)
        first.isFailure shouldBe true

        val engine = FakeEngine { error("the models ran again") }
        val second = LocalAnalysisCoordinator(engine, checkpoint = RawCheckpoint(file, "k"))
            .analyze("m.mp4", marks).getOrThrow()

        engine.ran shouldBe 0
        second.inferenceReused shouldBe true
        second.result.totalFrames shouldBe 90
    }

    @Test
    fun a_first_run_is_not_a_reused_one() = runTest {
        LocalAnalysisCoordinator(FakeEngine { raw }, checkpoint = RawCheckpoint(MemoryFile(), "k"))
            .analyze("m.mp4", marks).getOrThrow().inferenceReused shouldBe false
    }

    @Test
    fun what_was_kept_is_what_was_found() {
        val file = MemoryFile()
        RawCheckpoint(file, "k").save(raw)
        RawCheckpoint(file, "k").load() shouldBe raw
    }

    @Test
    fun an_inference_made_from_something_else_is_not_used() {
        val file = MemoryFile()
        RawCheckpoint(file, "k").save(raw)
        RawCheckpoint(file, "other").load().shouldBeNull()
        RawCheckpoint(file, "kk").load().shouldBeNull()
    }

    @Test
    fun a_damaged_file_is_as_good_as_none() {
        val file = MemoryFile()
        RawCheckpoint(file, "k").save(raw)
        val whole = file.bytes!!
        for (damaged in listOf(whole.copyOf(whole.size / 2), whole.copyOf(3), ByteArray(0), ByteArray(9) { -1 })) {
            RawCheckpoint(MemoryFile(damaged), "k").load().shouldBeNull()
        }
    }

    @Test
    fun a_full_phone_does_not_fail_the_run() = runTest {
        val outcome = LocalAnalysisCoordinator(FakeEngine { raw }, checkpoint = RawCheckpoint(MemoryFile(full = true), "k"))
            .analyze("m.mp4", marks)
        outcome.isSuccess shouldBe true
    }

    @Test
    fun clearing_removes_the_file() {
        val file = MemoryFile()
        RawCheckpoint(file, "k").run { save(raw); clear() }
        file.bytes.shouldBeNull()
    }

    @Test
    fun the_key_names_everything_the_inference_depends_on() {
        fun key(
            marks: CourtKeypoints = this.marks, pose: Boolean = true, bytes: Long = 10,
            models: String = "models@1", build: String = "33",
        ) = rawCheckpointKey(marks, pose, bytes, models, build)
        val moved = marks.copy(topLeft = listOf(201f, 200f))

        key() shouldBe key()
        key(marks = moved) shouldNotBe key()
        key(marks = marks.copy(markedAtSeconds = 0.2)) shouldNotBe key()
        key(pose = false) shouldNotBe key()
        key(bytes = 11) shouldNotBe key()
        key(models = "models@2") shouldNotBe key()
        key(build = "34") shouldNotBe key()
        // Without players the marks were never looked at.
        key(marks = moved, pose = false) shouldBe key(pose = false)
    }
}
