package com.badmintontracker.android.ui.theme

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Authored Courtside palette values as raw RGB integers, light and dark.
 *
 * Separate from the Compose ColorScheme so WCAG AA contrast rules stay testable
 * from JVM unit tests without Robolectric. Mirrors iosApp's `CourtsideInk` and
 * Courtside surface tokens in `Courtside.swift` and `VolleyaTheme.swift`.
 */
internal object CourtsideInk {
    val canvas           = VolleyaPalette.Tone(0xF5F5FA, 0x0B0C10)
    val surface          = VolleyaPalette.Tone(0xFFFFFF, 0x191A21)
    val raised           = VolleyaPalette.Tone(0xEBEBF2, 0x24252F)
    val muted            = VolleyaPalette.Tone(0x555664, 0xAFB1C1)
    val text             = VolleyaPalette.Tone(0x15151B, 0xF6F6FB)
    val lime             = VolleyaPalette.Tone(0x356000, 0xC2FC62)
    val violet           = VolleyaPalette.Tone(0x614098, 0xBA9BFF)
    val border           = VolleyaPalette.Tone(0xDCDCE6, 0x30313C)
    val divider          = VolleyaPalette.Tone(0xD0D0DC, 0x3C3D4B)

    // Avatar swatches & Courtside-specific semantic accents.
    val teal             = VolleyaPalette.Tone(0x007071, 0x72DDD2)
    val coral            = VolleyaPalette.Tone(0x994218, 0xFFAD89)
    val rearCoral        = VolleyaPalette.Tone(0xB13C19, 0xFF9878)
    val recoveredAmber   = VolleyaPalette.Tone(0x9C4B00, 0xFFBC5A)
    val compactTabActive = VolleyaPalette.Tone(0xE0E1EA, 0x3C3D49)
    val pillSelected     = VolleyaPalette.Tone(0xE2E2EC, 0x3C3D49)
    val sideHome         = VolleyaPalette.Tone(0x355B17, 0x2A421E)
    val sideAway         = VolleyaPalette.Tone(0x59408F, 0x423063)
    val playerInitials   = VolleyaPalette.Tone(0xFFFFFF, 0xC2FC62)
    val playerDetail     = VolleyaPalette.Tone(0x474B57, 0xB0B2BF)
}

/**
 * Validated front / middle / rear court zone shares from the analysis pipeline.
 * Mirrors iosApp's `CourtShares` in `Courtside.swift`.
 */
data class CourtShares(
    val front: Double,
    val middle: Double,
    val rear: Double,
) {
    companion object {
        fun of(front: Double, middle: Double, rear: Double): CourtShares? {
            if (!front.isFinite() || !middle.isFinite() || !rear.isFinite()) return null
            if (front !in 0.0..1.0 || middle !in 0.0..1.0 || rear !in 0.0..1.0) return null
            if (abs(front + middle + rear - 1.0) >= 1e-6) return null
            return CourtShares(front = front, middle = middle, rear = rear)
        }
    }
}

/**
 * Formats replay timestamps as `m:ss.cc` with centisecond precision, or an
 * en-dash (`–`) when out of range. Mirrors iosApp's `CourtsideClock`.
 */
object CourtsideClock {
    private const val MAX_SECONDS = Int.MAX_VALUE / 100.0

    fun label(seconds: Double): String {
        if (!seconds.isFinite() || seconds < 0.0 || seconds >= MAX_SECONDS) return "–"
        val ticks = (seconds * 100.0).roundToInt()
        return String.format(Locale.US, "%d:%02d.%02d", ticks / 6000, (ticks / 100) % 60, ticks % 100)
    }
}
