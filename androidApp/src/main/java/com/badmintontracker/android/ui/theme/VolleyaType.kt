package com.badmintontracker.android.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.badmintontracker.android.R

/**
 * The type scale as raw numbers.
 *
 * Split out from the TextStyles so it can be asserted from a unit test with no
 * font resource and no Android runtime. Mirrors iosApp's VolleyaType.Role number
 * for number.
 *
 * Tracking is stored in em, the unit the design is expressed in, and converted
 * on the way out; storing sp would mean re-deriving it by hand on every size
 * change.
 */
internal object VolleyaScale {
    data class Role(
        val sizeSp: Float,
        val weight: FontWeight,
        val trackingEm: Float,
        val lineHeightMultiple: Float,
    ) {
        val trackingSp: Float get() = sizeSp * trackingEm
    }

    val display        = Role(40f, FontWeight.Medium, -0.035f, 1.08f)
    val headlineLarge  = Role(28f, FontWeight.Medium, -0.030f, 1.15f)
    val headlineMedium = Role(22f, FontWeight.Medium, -0.020f, 1.20f)
    val statNumber     = Role(26f, FontWeight.Medium, -0.030f, 1.15f)
    val wordmark       = Role(24f, FontWeight.Bold, -0.010f, 1.20f)
    val titleLarge     = Role(16f, FontWeight.SemiBold, -0.010f, 1.30f)
    val titleMedium    = Role(15f, FontWeight.SemiBold, -0.010f, 1.30f)
    val labelMedium    = Role(13f, FontWeight.SemiBold, -0.010f, 1.30f)
    val bodyLarge      = Role(16f, FontWeight.Normal, 0f, 1.45f)
    val bodyMedium     = Role(14f, FontWeight.Normal, 0f, 1.45f)
    val bodySmall      = Role(12f, FontWeight.Normal, 0f, 1.40f)
    val labelSmall     = Role(11f, FontWeight.Medium, 0.050f, 1.30f)

    // Derive size variants before computing line height and tracking.
    val sectionTitle = wordmark.copy(sizeSp = 19f)
    val sectionDetail = bodySmall.copy(sizeSp = 13f)
    val tab = labelMedium.copy(sizeSp = 14f)
    val filterLabel = labelMedium.copy(sizeSp = 12f)
    val clock = labelSmall.copy(sizeSp = 13f)
}

internal val Archivo = FontFamily(
    Font(R.font.archivo_regular, FontWeight.Normal),
    Font(R.font.archivo_medium, FontWeight.Medium),
    Font(R.font.archivo_semibold, FontWeight.SemiBold),
    Font(R.font.archivo_bold, FontWeight.Bold),
)

private fun VolleyaScale.Role.toTextStyle() = TextStyle(
    fontFamily    = Archivo,
    fontWeight    = weight,
    fontSize      = sizeSp.sp,
    lineHeight    = (sizeSp * lineHeightMultiple).sp,
    letterSpacing = trackingSp.sp,
)

private val Default = Typography()

/**
 * M3's default metrics with the family swapped to Archivo. Used for the six
 * [Typography] slots the design mock does not specify a size for
 * (displayLarge/Medium/Small, headlineSmall, titleSmall, labelLarge).
 * Inventing sizes for them would be design work this task has no mandate
 * for; keeping M3's own metrics and only changing the typeface still gets
 * the whole app off the system font, which is what this task is actually
 * for.
 */
private fun TextStyle.archivo() = copy(fontFamily = Archivo)

internal val VolleyaTypography = Typography(
    displayLarge   = Default.displayLarge.archivo(),
    displayMedium  = Default.displayMedium.archivo(),
    displaySmall   = Default.displaySmall.archivo(),
    headlineLarge  = VolleyaScale.headlineLarge.toTextStyle(),
    headlineMedium = VolleyaScale.headlineMedium.toTextStyle(),
    headlineSmall  = Default.headlineSmall.archivo(),
    titleLarge     = VolleyaScale.titleLarge.toTextStyle(),
    titleMedium    = VolleyaScale.titleMedium.toTextStyle(),
    titleSmall     = Default.titleSmall.archivo(),
    bodyLarge      = VolleyaScale.bodyLarge.toTextStyle(),
    bodyMedium     = VolleyaScale.bodyMedium.toTextStyle(),
    bodySmall      = VolleyaScale.bodySmall.toTextStyle(),
    labelLarge     = Default.labelLarge.archivo(),
    labelMedium    = VolleyaScale.labelMedium.toTextStyle(),
    // Tiny uppercase tracked label. The uppercasing is the caller's job, the
    // tracking is this style's.
    labelSmall     = VolleyaScale.labelSmall.toTextStyle(),
)

/**
 * Roles M3's [Typography] has no slot for. Phase 2's hero uses [display];
 * phase 3's stat tiles use [statNumber]; the sign-in brand mark uses
 * [wordmark]. [labelMedium] has an M3 slot of its own now (see
 * [VolleyaTypography]), so it is not duplicated here.
 */
internal object VolleyaTypeExtras {
    val sectionTitle = VolleyaScale.sectionTitle.toTextStyle()
    val sectionDetail = VolleyaScale.sectionDetail.toTextStyle()
    val tab = VolleyaScale.tab.toTextStyle()
    val filterLabel = VolleyaScale.filterLabel.toTextStyle()
    val clock = VolleyaScale.clock.toTextStyle().copy(fontFeatureSettings = "tnum")
    val display     = VolleyaScale.display.toTextStyle()
    val statNumber  = VolleyaScale.statNumber.toTextStyle()
    val wordmark    = VolleyaScale.wordmark.toTextStyle()
}
