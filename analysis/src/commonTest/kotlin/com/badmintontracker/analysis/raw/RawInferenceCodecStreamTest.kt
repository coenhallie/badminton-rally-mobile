package com.badmintontracker.analysis.raw

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlin.test.Test

/**
 * The same stream written and read in pieces. A match is 42 to 81 MB of it, and an
 * app that has the frames in memory has no room for that much again in one array.
 */
class RawInferenceCodecStreamTest {

    /** Long enough to cross a piece many times, with records of every kind. */
    private val match = RawInference(
        header = RawHeader(RawInferenceCodec.VERSION, 29.97, 3000, 1920, 1080, "tracknet@abc123"),
        frames = (0 until 3000).map { i ->
            RawFrame(
                frame = i,
                timestamp = i / 29.97,
                shuttle = if (i % 3 == 0) null else RawShuttle(i * 0.5f, i * 0.25f, 0.9f, i % 2 == 0),
                boxes = List(i % 3) { RawBox(2, 0.5f, i + 0.1f, i + 0.2f, i + 0.3f, i + 0.4f) },
                persons = List(i % 4) { p ->
                    RawPerson(
                        RawBox(0, 0.7f, 0f, 0f, 0f, 0f),
                        List(17) { k -> RawKeypoint(i + k * 1.5f, p + k * 2.5f, k * 0.01f) },
                    )
                },
            )
        },
        camera = CameraMotion(
            0.1,
            List(200) { CameraSample(it * 0.2, listOf(listOf(1.0, 0.0, it * 0.5), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0))) },
        ),
        contentTimes = List(3000) { it / 30.0 },
    )

    private fun written(): Pair<ByteArray, List<Int>> {
        val pieces = mutableListOf<ByteArray>()
        RawInferenceCodec.write(match) { bytes, count -> pieces += bytes.copyOf(count) }
        val out = ByteArray(pieces.sumOf { it.size })
        var at = 0
        pieces.forEach { it.copyInto(out, at); at += it.size }
        return out to pieces.map { it.size }
    }

    /** A source that hands over at most [most] bytes at a time, as a file may. */
    private fun read(bytes: ByteArray, size: Long = bytes.size.toLong(), most: Int = Int.MAX_VALUE): RawInference {
        var at = 0
        return RawInferenceCodec.read(size) { into, offset, count ->
            val n = minOf(count, most, bytes.size - at)
            bytes.copyInto(into, offset, at, at + n)
            at += n
            n
        }
    }

    @Test
    fun written_in_pieces_it_is_the_same_stream() {
        val (bytes, pieces) = written()
        bytes.contentEquals(RawInferenceCodec.encode(match)) shouldBe true
        pieces.max() shouldBeLessThanOrEqual 64 * 1024
    }

    @Test
    fun it_reads_back_in_pieces() {
        val bytes = RawInferenceCodec.encode(match)
        read(bytes) shouldBe match
        read(bytes, most = 7) shouldBe match
    }

    @Test
    fun a_source_that_ends_early_is_a_truncation() {
        val bytes = RawInferenceCodec.encode(match)
        shouldThrow<IllegalArgumentException> {
            read(bytes.copyOf(bytes.size - 100_000), size = bytes.size.toLong())
        }.message!! shouldContain "truncated"
    }

    @Test
    fun bytes_after_the_stream_are_rejected() {
        val bytes = RawInferenceCodec.encode(match)
        shouldThrow<IllegalArgumentException> { read(bytes + 0) }.message!! shouldContain "trailing"
    }

    private operator fun ByteArray.plus(byte: Int): ByteArray = copyOf(size + 1).also { it[size] = byte.toByte() }
}
