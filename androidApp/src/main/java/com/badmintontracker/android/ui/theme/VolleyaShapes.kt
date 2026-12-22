package com.badmintontracker.android.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes

/**
 * The rounded scale from the badminton-design mock.
 *
 * This replaced an all-0dp scale ported from the web app's flat aesthetic. The
 * two are not reconcilable and the mock wins on mobile, so the web tokens and
 * these have deliberately forked. Radii live in [VolleyaRadius]; this maps them
 * onto M3's slots.
 */
internal val VolleyaShapes = Shapes(
    extraSmall = RoundedCornerShape(VolleyaRadius.extraSmall),
    small      = RoundedCornerShape(VolleyaRadius.small),
    medium     = RoundedCornerShape(VolleyaRadius.medium),
    large      = RoundedCornerShape(VolleyaRadius.large),
    extraLarge = RoundedCornerShape(VolleyaRadius.extraLarge),
)
