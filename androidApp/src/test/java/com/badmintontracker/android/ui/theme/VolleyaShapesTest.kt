package com.badmintontracker.android.ui.theme

import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import kotlin.test.Test

/**
 * The shape scale, pinned so it cannot drift from iosApp's VolleyaRadiusTests.
 * Two clients rendering the same design at different radii is the exact kind of
 * divergence nobody notices until the screenshots sit side by side.
 */
class VolleyaShapesTest {
    @Test
    fun radius_scale_matches_the_design() {
        VolleyaRadius.extraSmall shouldBe 8.dp
        VolleyaRadius.small shouldBe 12.dp
        VolleyaRadius.medium shouldBe 16.dp
        VolleyaRadius.large shouldBe 20.dp
        VolleyaRadius.extraLarge shouldBe 28.dp
        VolleyaRadius.pill shouldBe 999.dp
    }

    @Test
    fun material_shapes_are_no_longer_square() {
        // Guards the reversal itself: this scale replaced an all-0dp one, and a
        // revert would silently un-round every card in the app. Covers all five
        // M3 slots, not just two - the other three could regress to 0.dp with
        // neither this test nor radius_scale_matches_the_design noticing.
        VolleyaShapes.extraSmall shouldBe androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
        VolleyaShapes.small shouldBe androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
        VolleyaShapes.medium shouldBe androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
        VolleyaShapes.large shouldBe androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
        VolleyaShapes.extraLarge shouldBe androidx.compose.foundation.shape.RoundedCornerShape(28.dp)
    }
}
