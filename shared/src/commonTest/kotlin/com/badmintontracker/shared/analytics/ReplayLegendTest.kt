package com.badmintontracker.shared.analytics

import kotlin.test.Test
import kotlin.test.assertEquals

class ReplayLegendTest {
    @Test
    fun legendReflowsWithTheAvailableWidthAndScaledText() {
        // Pixel 9a after page and court insets, then small phone and tablet.
        assertEquals(1, ReplayLegend.rows(347.0, 11.0))
        assertEquals(2, ReplayLegend.rows(347.0, 16.5))
        assertEquals(3, ReplayLegend.rows(347.0, 22.0))
        assertEquals(2, ReplayLegend.rows(256.0, 11.0))
        assertEquals(1, ReplayLegend.rows(504.0, 16.5))
    }

    @Test
    fun labelsKeepTrackingStatusAndSkipMissingOrRedundantNames() {
        assertEquals("Near", ReplayLegend.label("Near", null))
        assertEquals("Far", ReplayLegend.label("Far", "Far"))
        assertEquals("Near lost · Marco", ReplayLegend.label("Near lost", "Marco"))
        assertEquals("Far est. · Opponent", ReplayLegend.label("Far est.", "Opponent"))
    }
}
