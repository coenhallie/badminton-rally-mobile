package com.badmintontracker.android.localanalysis

import io.kotest.matchers.shouldBe
import kotlin.test.Test

class ClipCutterMessageTest {
    @Test
    fun an_empty_window_names_the_file_it_was_cut_from() {
        // The message is shown to the coach verbatim, and used to end in the
        // literal text "${source.name}": an escaped dollar sign left over from a
        // template.
        emptyWindowMessage(12.5, 20.0, "match.mp4") shouldBe
            "no frames fell inside 12.50..20.00s of match.mp4"
    }

    @Test
    fun readFrameRate_handles_int_fractional_float_missing_and_invalid_values() {
        // Standard integer fps.
        readFrameRate(
            containsKey = { true },
            readInt = { 60 },
            readFloat = { error("not needed") },
        ) shouldBe 60

        // Fractional float fps (29.97 / 59.94) throws ClassCastException on getInteger().
        readFrameRate(
            containsKey = { true },
            readInt = { throw ClassCastException("Float cannot be cast to Integer") },
            readFloat = { 29.97f },
        ) shouldBe 30
        readFrameRate(
            containsKey = { true },
            readInt = { throw ClassCastException("Float cannot be cast to Integer") },
            readFloat = { 59.94f },
        ) shouldBe 60

        // Missing key or non-finite float falls back to 30.
        readFrameRate(
            containsKey = { false },
            readInt = { error("not called") },
            readFloat = { error("not called") },
        ) shouldBe 30
        readFrameRate(
            containsKey = { true },
            readInt = { throw ClassCastException() },
            readFloat = { Float.NaN },
        ) shouldBe 30

        // Zero / negative values are clamped to at least 1.
        readFrameRate(
            containsKey = { true },
            readInt = { 0 },
            readFloat = { error("not needed") },
        ) shouldBe 1
        readFrameRate(
            containsKey = { true },
            readInt = { throw ClassCastException() },
            readFloat = { 0.2f },
        ) shouldBe 1
    }
}
