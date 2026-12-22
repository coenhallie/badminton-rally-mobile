package com.badmintontracker.android.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Design tokens -> Compose colors. Raw values live in CourtsideInk (Courtside
// theme) and VolleyaPalette (shared status/error tokens and legacy baseline).

private fun Long.toColor(): Color = Color(0xFF000000L or this)

private val VolleyaPalette.Tone.lightColor: Color get() = light.toColor()
private val VolleyaPalette.Tone.darkColor: Color get() = dark.toColor()

internal val VolleyaLightColorScheme = lightColorScheme(
    primary                 = CourtsideInk.lime.lightColor,
    onPrimary               = CourtsideInk.canvas.lightColor,
    background              = CourtsideInk.canvas.lightColor,
    onBackground            = CourtsideInk.text.lightColor,
    surface                 = CourtsideInk.canvas.lightColor,
    onSurface               = CourtsideInk.text.lightColor,
    surfaceVariant          = CourtsideInk.surface.lightColor,
    onSurfaceVariant        = CourtsideInk.muted.lightColor,
    outline                 = CourtsideInk.divider.lightColor,
    outlineVariant          = CourtsideInk.border.lightColor,
    error                   = VolleyaPalette.error.lightColor,
    onError                 = VolleyaPalette.onError.lightColor,
    // Set rather than left to M3, whose defaults are its own lavender-tinted
    // neutrals: every DropdownMenu, AlertDialog and unpinned bottom sheet was
    // drawing one. Lowest to highest follows the page upward: canvas, surface
    // cards/sheets, then raised inputs/menus.
    surfaceContainerLowest  = CourtsideInk.canvas.lightColor,
    surfaceContainerLow     = CourtsideInk.surface.lightColor,
    surfaceContainer        = CourtsideInk.raised.lightColor,
    surfaceContainerHigh    = CourtsideInk.raised.lightColor,
    surfaceContainerHighest = CourtsideInk.raised.lightColor,
    // The snackbar's three colours: inverted page surface with canvas text and
    // action, matching iOS's Volleya.textHeading / Volleya.bg / Volleya.inverseAccent.
    inverseSurface          = CourtsideInk.text.lightColor,
    inverseOnSurface        = CourtsideInk.canvas.lightColor,
    inversePrimary          = CourtsideInk.canvas.lightColor,
)

internal val VolleyaDarkColorScheme = darkColorScheme(
    primary                 = CourtsideInk.lime.darkColor,
    onPrimary               = CourtsideInk.canvas.darkColor,
    background              = CourtsideInk.canvas.darkColor,
    onBackground            = CourtsideInk.text.darkColor,
    surface                 = CourtsideInk.canvas.darkColor,
    onSurface               = CourtsideInk.text.darkColor,
    surfaceVariant          = CourtsideInk.surface.darkColor,
    onSurfaceVariant        = CourtsideInk.muted.darkColor,
    outline                 = CourtsideInk.divider.darkColor,
    outlineVariant          = CourtsideInk.border.darkColor,
    error                   = VolleyaPalette.error.darkColor,
    onError                 = VolleyaPalette.onError.darkColor,
    // Set rather than left to M3, whose defaults are its own lavender-tinted
    // neutrals: every DropdownMenu, AlertDialog and unpinned bottom sheet was
    // drawing one. Lowest to highest follows the page upward: canvas, surface
    // cards/sheets, then raised inputs/menus.
    surfaceContainerLowest  = CourtsideInk.canvas.darkColor,
    surfaceContainerLow     = CourtsideInk.surface.darkColor,
    surfaceContainer        = CourtsideInk.raised.darkColor,
    surfaceContainerHigh    = CourtsideInk.raised.darkColor,
    surfaceContainerHighest = CourtsideInk.raised.darkColor,
    // The snackbar's three colours: inverted page surface with canvas text and
    // action, matching iOS's Volleya.textHeading / Volleya.bg / Volleya.inverseAccent.
    inverseSurface          = CourtsideInk.text.darkColor,
    inverseOnSurface        = CourtsideInk.canvas.darkColor,
    inversePrimary          = CourtsideInk.canvas.darkColor,
)

/** Extended palette beyond M3's ColorScheme. */
@Immutable
data class VolleyaExtendedColors(
    val accentDark:       Color,
    val onAccent:         Color,
    val bgInput:          Color,
    val bgTertiary:       Color,
    /** A dialog holding a pill track. See VolleyaPalette.bgDialog. */
    val bgDialog:         Color,
    val textTertiary:     Color,
    /** Display sizes only. See VolleyaPalette.textMuted. */
    val textMuted:        Color,
    val warning:          Color,
    val info:             Color,
    /** The home half of the scoreboard. Identifies the side, never the end. */
    val sideHome:         Color,
    val sideAway:         Color,
    /** A player avatar's letters, on its [sideHome] disc. */
    val playerInitials:   Color,
    /** The match list's analysis chip fill and its glyph. See VolleyaPalette.analysisGlyph. */
    val analysisChip:     Color,
    val analysisGlyph:    Color,
    /** Courtside secondary accent (far side, analysis glyphs, empty states). */
    val violet:           Color,
    /** Courtside avatar swatch: teal. */
    val teal:             Color,
    /** Courtside avatar swatch: coral. */
    val coral:            Color,
    /** Courtside rear-court zone share tint. */
    val rearCoral:        Color,
    /** Courtside recovered shuttle flight tint. */
    val recoveredAmber:   Color,
    /** Courtside compact tab active pill fill. */
    val compactTabActive: Color,
    /** Courtside VolleyaPillTabs untinted selected pill fill. */
    val pillSelected:     Color,
    /** Courtside player row secondary detail copy. */
    val playerDetail:     Color,
    /** Whether the current theme is dark mode. */
    val isDark:           Boolean,
)

internal val VolleyaLightExtended = VolleyaExtendedColors(
    accentDark       = CourtsideInk.lime.lightColor,
    onAccent         = CourtsideInk.canvas.lightColor,
    bgInput          = CourtsideInk.raised.lightColor,
    bgTertiary       = CourtsideInk.surface.lightColor,
    bgDialog         = CourtsideInk.surface.lightColor,
    textTertiary     = CourtsideInk.muted.lightColor,
    textMuted        = VolleyaPalette.textMuted.lightColor,
    warning          = VolleyaPalette.warning.lightColor,
    info             = VolleyaPalette.info.lightColor,
    sideHome         = CourtsideInk.sideHome.lightColor,
    sideAway         = CourtsideInk.sideAway.lightColor,
    playerInitials   = CourtsideInk.playerInitials.lightColor,
    analysisChip     = CourtsideInk.lime.lightColor.copy(alpha = 0.12f),
    analysisGlyph    = CourtsideInk.lime.lightColor,
    violet           = CourtsideInk.violet.lightColor,
    teal             = CourtsideInk.teal.lightColor,
    coral            = CourtsideInk.coral.lightColor,
    rearCoral        = CourtsideInk.rearCoral.lightColor,
    recoveredAmber   = CourtsideInk.recoveredAmber.lightColor,
    compactTabActive = CourtsideInk.compactTabActive.lightColor,
    pillSelected     = CourtsideInk.pillSelected.lightColor,
    playerDetail     = CourtsideInk.playerDetail.lightColor,
    isDark           = false,
)

internal val VolleyaDarkExtended = VolleyaExtendedColors(
    accentDark       = CourtsideInk.lime.darkColor,
    onAccent         = CourtsideInk.canvas.darkColor,
    bgInput          = CourtsideInk.raised.darkColor,
    bgTertiary       = CourtsideInk.surface.darkColor,
    bgDialog         = CourtsideInk.surface.darkColor,
    textTertiary     = CourtsideInk.muted.darkColor,
    textMuted        = VolleyaPalette.textMuted.darkColor,
    warning          = VolleyaPalette.warning.darkColor,
    info             = VolleyaPalette.info.darkColor,
    sideHome         = CourtsideInk.sideHome.darkColor,
    sideAway         = CourtsideInk.sideAway.darkColor,
    playerInitials   = CourtsideInk.playerInitials.darkColor,
    analysisChip     = CourtsideInk.lime.darkColor.copy(alpha = 0.12f),
    analysisGlyph    = CourtsideInk.lime.darkColor,
    violet           = CourtsideInk.violet.darkColor,
    teal             = CourtsideInk.teal.darkColor,
    coral            = CourtsideInk.coral.darkColor,
    rearCoral        = CourtsideInk.rearCoral.darkColor,
    recoveredAmber   = CourtsideInk.recoveredAmber.darkColor,
    compactTabActive = CourtsideInk.compactTabActive.darkColor,
    pillSelected     = CourtsideInk.pillSelected.darkColor,
    playerDetail     = CourtsideInk.playerDetail.darkColor,
    isDark           = true,
)

val LocalVolleyaColors = staticCompositionLocalOf { VolleyaLightExtended }

/**
 * What sits on top of a video, in both themes.
 *
 * Deliberately not themed: these draw over the frame, not over the page, and
 * the frame is whatever the camera saw. A light-theme scrim would be a pale
 * chip over a purple court, so the dark palette's values are used in both
 * themes, the way the scoreboard halves are fixed for their own reasons. Text
 * on the scrim is the dark theme's text, and accent text on it is the dark
 * theme's [VolleyaPalette.accentDark], following the rule that the accent is
 * a fill and never a text colour.
 */
object VolleyaVideoOverlay {
    /** 70% of the dark page colour, the mock's own `rgba(11,12,13,.7)`. */
    val scrim: Color = VolleyaPalette.bg.darkColor.copy(alpha = 0.7f)
    val text: Color = VolleyaPalette.text.darkColor
    val accentText: Color = VolleyaPalette.accentDark.darkColor
    /**
     * The unfilled part of the progress bar: the chips' own scrim. The mock's
     * `rgba(255,255,255,.12)` vanished on a bright frame (a lit court floor),
     * which left the bar's length, and so the scrub target, unseen.
     */
    val track: Color = scrim
    val progress: Color = CourtsideInk.lime.darkColor
}

object VolleyaTheme {
    val extended: VolleyaExtendedColors
        @Composable @ReadOnlyComposable
        get() = LocalVolleyaColors.current
}
