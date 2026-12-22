package com.badmintontracker.android.localanalysis

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InferenceMemoryTest {
    @Test fun onlyKeepModelArenasWhenThereIsRoomForAllThree() {
        val gib = 1024L * 1024 * 1024
        assertFalse(useInferenceArena(lowRam = true, totalBytes = 4 * gib))
        assertFalse(useInferenceArena(lowRam = false, totalBytes = 2 * gib))
        assertFalse(useInferenceArena(lowRam = false, totalBytes = 3 * gib))
        assertTrue(useInferenceArena(lowRam = false, totalBytes = 4 * gib))
    }
}
