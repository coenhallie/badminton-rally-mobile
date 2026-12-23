package com.badmintontracker.shared.local

import com.badmintontracker.analysis.raw.RawFrame
import com.badmintontracker.analysis.raw.RawHeader
import com.badmintontracker.analysis.raw.RawInference
import com.badmintontracker.analysis.raw.RawInferenceCodec
import com.badmintontracker.analysis.raw.RawShuttle
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PosixCheckpointFileTest {

    private val path = NSTemporaryDirectory() + "checkpoint-${NSUUID().UUIDString}.raw"
    private val file = PosixCheckpointFile(path)

    /** Several pieces long. */
    private val raw = RawInference(
        RawHeader(RawInferenceCodec.VERSION, 30.0, 9000, 1920, 1080, "models@1"),
        List(9000) { RawFrame(it, it / 30.0, RawShuttle(it * 0.5f, 400f, 0.9f, true), emptyList(), emptyList()) },
    )

    private fun exists(at: String) = NSFileManager.defaultManager.fileExistsAtPath(at)

    @AfterTest
    fun removeTheFile() = file.delete()

    @Test
    fun an_inference_comes_back_from_disk() {
        RawCheckpoint(file, "k").save(raw)
        assertEquals(raw, RawCheckpoint(file, "k").load())
        assertFalse(exists("$path.tmp"))
    }

    @Test
    fun no_file_is_no_inference() = assertNull(RawCheckpoint(file, "k").load())

    @Test
    fun a_write_that_fails_leaves_the_old_file() {
        RawCheckpoint(file, "k").save(raw)
        runCatching {
            file.write { append ->
                append(ByteArray(10), 10)
                error("No space left on device")
            }
        }
        assertEquals(raw, RawCheckpoint(file, "k").load())
        assertFalse(exists("$path.tmp"))
    }

    @Test
    fun a_directory_that_is_not_there_costs_nothing() {
        val lost = PosixCheckpointFile(NSTemporaryDirectory() + "not-there/x.raw")
        RawCheckpoint(lost, "k").save(raw)
        assertNull(RawCheckpoint(lost, "k").load())
    }

    @Test
    fun clearing_removes_it() {
        RawCheckpoint(file, "k").save(raw)
        assertTrue(exists(path))
        RawCheckpoint(file, "k").clear()
        assertFalse(exists(path))
    }
}
