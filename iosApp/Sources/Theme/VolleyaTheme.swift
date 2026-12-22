import SwiftUI

extension UIColor {
    convenience init(rgb: UInt32) {
        self.init(
            red: CGFloat((rgb >> 16) & 0xFF) / 255,
            green: CGFloat((rgb >> 8) & 0xFF) / 255,
            blue: CGFloat(rgb & 0xFF) / 255,
            alpha: 1
        )
    }
}

extension Color {
    init(rgb: UInt32) { self.init(UIColor(rgb: rgb)) }
    init(light: UInt32, dark: UInt32) {
        self.init(UIColor { trait in
            trait.userInterfaceStyle == .dark ? UIColor(rgb: dark) : UIColor(rgb: light)
        })
    }
}

/// The design tokens, resolved for the current interface style.
///
/// Values live in `VolleyaPalette`; this is the SwiftUI-facing view of them.
/// Ported from androidApp's ui/theme/VolleyaColors.kt, which mirrors this file
/// token for token. Radii live in `VolleyaRadius`, type in `VolleyaType`.
enum Volleya {
    private static func token(_ pair: VolleyaPalette.Pair) -> Color {
        Color(light: pair.light, dark: pair.dark)
    }

    static let bg              = token(Courtside.enabled ? CourtsideInk.canvas : VolleyaPalette.bg)
    static let bgSecondary     = token(Courtside.enabled ? CourtsideInk.surface : VolleyaPalette.bgSecondary)
    static let bgTertiary      = token(Courtside.enabled ? CourtsideInk.surface : VolleyaPalette.bgTertiary)
    static let bgInput         = token(Courtside.enabled ? CourtsideInk.raised : VolleyaPalette.bgInput)
    /// One step above a raised card, for a self-drawn menu or dialog. See
    /// `VolleyaPalette.bgRaised`.
    static let bgRaised        = token(Courtside.enabled ? CourtsideInk.raised : VolleyaPalette.bgRaised)
    /// A sheet holding a pill track. See `VolleyaPalette.bgDialog`.
    static let bgDialog        = token(Courtside.enabled ? CourtsideInk.surface : VolleyaPalette.bgDialog)
    static let border          = token(Courtside.enabled ? CourtsideInk.border : VolleyaPalette.border)
    static let borderSecondary = token(Courtside.enabled ? CourtsideInk.divider : VolleyaPalette.borderSecondary)
    static let textHeading     = token(Courtside.enabled ? CourtsideInk.text : VolleyaPalette.textHeading)
    static let text            = token(Courtside.enabled ? CourtsideInk.text : VolleyaPalette.text)
    static let textSecondary   = token(Courtside.enabled ? CourtsideInk.muted : VolleyaPalette.textSecondary)
    static let textTertiary    = token(Courtside.enabled ? CourtsideInk.muted : VolleyaPalette.textTertiary)
    static let textMuted       = token(VolleyaPalette.textMuted)
    static let accent          = token(Courtside.enabled ? CourtsideInk.lime : VolleyaPalette.accent)
    static let onAccent        = token(Courtside.enabled ? CourtsideInk.canvas : VolleyaPalette.onAccent)
    static let accentDark      = token(Courtside.enabled ? CourtsideInk.lime : VolleyaPalette.accentDark)
    /// Accent text on a `textHeading` fill (the toast's action). See
    /// `VolleyaPalette.inverseAccent`.
    static let inverseAccent   = token(Courtside.enabled ? CourtsideInk.canvas : VolleyaPalette.inverseAccent)
    /// The match list's analysis glyph and the chip it sits in. See
    /// `VolleyaPalette.analysisGlyph` for why the glyph is not plain `accent`.
    static let analysisGlyph   = token(Courtside.enabled ? CourtsideInk.lime : VolleyaPalette.analysisGlyph)
    static let analysisChip    = Courtside.enabled ? Courtside.accent.opacity(0.12) : Color(UIColor { trait in
        let dark = trait.userInterfaceStyle == .dark
        return UIColor(rgb: dark ? VolleyaPalette.accent.dark : VolleyaPalette.accent.light)
            .withAlphaComponent(dark ? VolleyaPalette.analysisChipOpacity.dark : VolleyaPalette.analysisChipOpacity.light)
    })
    static let error           = token(VolleyaPalette.error)
    static let onError         = token(VolleyaPalette.onError)
    static let warning         = token(VolleyaPalette.warning)
    static let info            = token(VolleyaPalette.info)

    // The two sides of the scoreboard. Deliberately not the accent green and the
    // info blue: those are interface colours sized for a chip, and these are
    // full-bleed halves carrying white numerals, so they are picked for contrast
    // against white first and family resemblance second. Deeper in dark, where a
    // lit-up half at arm's length in a dim hall is the thing to avoid. Mirrors
    // androidApp's VolleyaExtendedColors.sideHome / sideAway.
    static let sideHome        = Courtside.enabled ? Color(light: 0x355B17, dark: 0x2A421E) : token(VolleyaPalette.sideHome)
    static let sideAway        = Courtside.enabled ? Color(light: 0x59408F, dark: 0x423063) : token(VolleyaPalette.sideAway)
    /// A player avatar's letters, on its `sideHome` disc.
    static let playerInitials  = token(Courtside.enabled ? (0xFFFFFF, 0xC2FC62) : VolleyaPalette.playerInitials)

    /// Tiny uppercase tracked label - matches Android labelSmall.
    static func sectionLabel(_ text: String) -> some View {
        Text(text.uppercased())
            .volleyaType(VolleyaType.labelSmall)
            .foregroundStyle(Volleya.textSecondary)
    }
}
