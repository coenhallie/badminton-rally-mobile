import XCTest
@testable import iosApp

/// The palette's accessibility rules, asserted rather than trusted. The mock is
/// dark-only, so the light values are a derivation and nothing but a test keeps
/// that derivation honest as the palette is edited.
final class VolleyaPaletteTests: XCTestCase {

    // MARK: WCAG 2.1 relative luminance and contrast

    private func channel(_ c: UInt32) -> Double {
        let v = Double(c) / 255
        return v <= 0.03928 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4)
    }

    private func luminance(_ rgb: UInt32) -> Double {
        0.2126 * channel((rgb >> 16) & 0xFF)
            + 0.7152 * channel((rgb >> 8) & 0xFF)
            + 0.0722 * channel(rgb & 0xFF)
    }

    private func contrast(_ a: UInt32, _ b: UInt32) -> Double {
        let (la, lb) = (luminance(a), luminance(b))
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    func testContrastHelperMatchesKnownValues() {
        // Black on white is the WCAG maximum.
        XCTAssertEqual(contrast(0x000000, 0xFFFFFF), 21.0, accuracy: 0.01)
        XCTAssertEqual(contrast(0xFFFFFF, 0xFFFFFF), 1.0, accuracy: 0.01)
    }

    // MARK: Rules

    /// Runs `body` once per theme, handing it a picker that pulls the right half
    /// out of a token's pair. Both themes get every rule; a light palette that
    /// only ever gets eyeballed in dark is how the derivation goes wrong.
    private func eachTheme(
        _ body: (_ name: String, _ pick: (VolleyaPalette.Pair) -> UInt32) -> Void
    ) {
        body("light") { $0.light }
        body("dark") { $0.dark }
    }

    func testBodyTextClearsAAOnEverySurface() {
        eachTheme { theme, pick in
            let backgrounds = [
                ("bg", pick(VolleyaPalette.bg)),
                ("bgSecondary", pick(VolleyaPalette.bgSecondary)),
                ("bgTertiary", pick(VolleyaPalette.bgTertiary)),
            ]
            let foregrounds = [
                ("error", pick(VolleyaPalette.error)),
                ("text", pick(VolleyaPalette.text)),
                ("textHeading", pick(VolleyaPalette.textHeading)),
                ("textSecondary", pick(VolleyaPalette.textSecondary)),
                ("textTertiary", pick(VolleyaPalette.textTertiary)),
            ]
            for (fgName, fg) in foregrounds {
                for (bgName, bg) in backgrounds {
                    XCTAssertGreaterThanOrEqual(
                        contrast(fg, bg), 4.5,
                        "\(theme) \(fgName) on \(bgName) is below the 4.5:1 body threshold"
                    )
                }
            }
        }
    }

    func testMutedTextClearsLargeTextThresholdOnly() {
        eachTheme { theme, pick in
            let ratio = contrast(pick(VolleyaPalette.textMuted), pick(VolleyaPalette.bg))
            // Muted is the hero line and nothing else. It is allowed to sit below
            // the body threshold, which is precisely why it is a separate token
            // from textTertiary rather than the same grey used at two sizes.
            XCTAssertGreaterThanOrEqual(ratio, 3.0, "\(theme) textMuted fails large-text contrast")
            XCTAssertLessThan(ratio, 4.5, "\(theme) textMuted now clears the body threshold; fold it into textTertiary")

            // This next assertion looks backwards - it asserts a FAILURE - but
            // that is the honest constraint. textMuted was only ever measured
            // against `bg`, its one intended consumer (phase 2's hero line). On
            // `bgTertiary` it does not clear this same 3.0:1 large-text floor
            // (2.920:1 light / 2.939:1 dark). Pinning that failure means if
            // someone later "improves" textMuted until this goes green, they are
            // forced to notice they have changed which surfaces it is valid on,
            // rather than silently gaining a surface no one verified. Text on a
            // raised surface must use textTertiary, not textMuted.
            let raisedRatio = contrast(pick(VolleyaPalette.textMuted), pick(VolleyaPalette.bgTertiary))
            XCTAssertLessThan(raisedRatio, 3.0, "\(theme) textMuted now clears bgTertiary; textMuted may be safe on raised surfaces now, update the doc comment and this test to say so")
        }
    }

    /// `bgRaised` sits one step above a raised card, for a self-drawn menu or
    /// dialog - `MatchLegendSheet` today. Checked against the two foregrounds
    /// it actually carries there (`text`, `textSecondary`), not the whole
    /// `testBodyTextClearsAAOnEverySurface` set: dark `textTertiary` reads
    /// 4.344:1 on `bgRaised.dark`, under the 4.5:1 floor, and nothing draws
    /// that pairing today. Matches Android's identical value.
    func testLegendSheetTextClearsAAOnBgRaised() {
        eachTheme { theme, pick in
            let bg = pick(VolleyaPalette.bgRaised)
            let foregrounds = [
                ("text", pick(VolleyaPalette.text)),
                ("textSecondary", pick(VolleyaPalette.textSecondary)),
            ]
            for (fgName, fg) in foregrounds {
                XCTAssertGreaterThanOrEqual(
                    contrast(fg, bg), 4.5,
                    "\(theme) \(fgName) on bgRaised is below the 4.5:1 body threshold"
                )
            }
        }
    }

    func testAccentCarriesOnAccentText() {
        eachTheme { theme, pick in
            XCTAssertGreaterThanOrEqual(
                contrast(pick(VolleyaPalette.onAccent), pick(VolleyaPalette.accent)), 4.5,
                "\(theme) onAccent is unreadable on the accent fill"
            )
        }
    }

    func testDestructiveActionsReadOnCourtsideCards() {
        eachTheme { _, pick in
            XCTAssertGreaterThanOrEqual(contrast(pick(VolleyaPalette.error), pick(CourtsideInk.surface)), 4.5)
        }
    }

    func testErrorCarriesOnErrorText() {
        eachTheme { theme, pick in
            XCTAssertGreaterThanOrEqual(
                contrast(pick(VolleyaPalette.onError), pick(VolleyaPalette.error)), 4.5,
                "\(theme) onError is unreadable on the error fill"
            )
        }
    }

    func testPlayerInitialsReadOnTheirDisc() {
        eachTheme { theme, pick in
            XCTAssertGreaterThanOrEqual(
                contrast(pick(VolleyaPalette.playerInitials), pick(VolleyaPalette.sideHome)), 4.5,
                "\(theme) playerInitials is unreadable on the sideHome disc"
            )
        }
    }

    /// The add-player sheet's hand pills sit on a bgSecondary track: the
    /// sheet's fill must not be that value, and its text must read on it.
    /// Mirrors androidApp's VolleyaPaletteTest.a_dialog_with_pills_stands_off_their_track.
    func testADialogWithPillsStandsOffTheirTrack() {
        eachTheme { theme, pick in
            XCTAssertNotEqual(
                pick(VolleyaPalette.bgDialog), pick(VolleyaPalette.bgSecondary),
                "\(theme) bgDialog is the pill track's own value"
            )
            for (name, fg) in [("text", VolleyaPalette.text), ("textSecondary", VolleyaPalette.textSecondary)] {
                XCTAssertGreaterThanOrEqual(
                    contrast(pick(fg), pick(VolleyaPalette.bgDialog)), 4.5,
                    "\(theme) \(name) is unreadable on bgDialog"
                )
            }
        }
    }

    func testAccentIsAFillColourNotATextColour() {
        // The rule this encodes: accent-coloured TEXT uses accentDark. If someone
        // brightens the light accent until it passes as text, this fails and they
        // have to decide deliberately rather than by accident.
        XCTAssertLessThan(
            contrast(VolleyaPalette.accent.light, VolleyaPalette.bg.light), 4.5,
            "light accent now passes as text; the fill-only rule needs revisiting"
        )
        eachTheme { theme, pick in
            XCTAssertGreaterThanOrEqual(
                contrast(pick(VolleyaPalette.accentDark), pick(VolleyaPalette.bg)), 4.5,
                "\(theme) accentDark must be readable as text"
            )
        }
    }

    /// The match list's analysis glyphs are the only thing saying which analysis
    /// a match has, so they are held to the 3:1 non-text floor on their chip, on
    /// every surface a chip is drawn over: the quiet row and the list's own
    /// background (bg), the raised card (bgTertiary) and the legend sheet
    /// (bgSecondary). The accent itself only makes 2.4:1 there in light, which
    /// is why the glyph is its own token. Mirrors androidApp's VolleyaPaletteTest.
    func testAnalysisGlyphReadsOnItsChipOnEveryRowSurface() {
        func blend(_ fg: UInt32, _ bg: UInt32, _ alpha: Double) -> UInt32 {
            func mix(_ shift: UInt32) -> UInt32 {
                let f = Double((fg >> shift) & 0xFF)
                let b = Double((bg >> shift) & 0xFF)
                return UInt32((alpha * f + (1 - alpha) * b).rounded()) << shift
            }
            return mix(16) | mix(8) | mix(0)
        }
        let alphas = VolleyaPalette.analysisChipOpacity
        eachTheme { theme, pick in
            let alpha = theme == "light" ? alphas.light : alphas.dark
            let surfaces = [
                ("bg", pick(VolleyaPalette.bg)),
                ("bgSecondary", pick(VolleyaPalette.bgSecondary)),
                ("bgTertiary", pick(VolleyaPalette.bgTertiary)),
            ]
            for (name, surface) in surfaces {
                let chip = blend(pick(VolleyaPalette.accent), surface, alpha)
                XCTAssertGreaterThanOrEqual(
                    contrast(pick(VolleyaPalette.analysisGlyph), chip), 3.0,
                    "\(theme) analysisGlyph on its chip on \(name) is below 3:1"
                )
            }
        }
    }

    /// The toast is the page inverted: `textHeading` as its fill, `bg` as its
    /// text, and `inverseAccent` for its View. The action is 13pt semibold,
    /// which is not WCAG "large text", so it is held to the 4.5:1 text floor
    /// rather than the 3:1 a control needs: 8.592:1 light, 4.540:1 dark. Plain
    /// `accent`, the first choice, read 1.536:1 there in dark. Mirrors
    /// androidApp's snackbar colours (`inverseSurface`, `inverseOnSurface`,
    /// `inversePrimary`).
    func testToastReadsInBothThemes() {
        eachTheme { theme, pick in
            let surface = pick(VolleyaPalette.textHeading)
            XCTAssertGreaterThanOrEqual(
                contrast(pick(VolleyaPalette.bg), surface), 4.5,
                "\(theme) toast text is below the 4.5:1 body threshold"
            )
            XCTAssertGreaterThanOrEqual(
                contrast(pick(VolleyaPalette.inverseAccent), surface), 4.5,
                "\(theme) toast action is below the 4.5:1 text threshold"
            )
        }
    }

    func testDarkPaletteMatchesTheMock() {
        // The dark values are lifted from Rally Home.dc.html. Pinning them stops
        // a well-meaning tweak from silently drifting away from the design.
        XCTAssertEqual(VolleyaPalette.bg.dark, 0x0B0C0D)
        XCTAssertEqual(VolleyaPalette.accent.dark, 0x3EE27C)
        XCTAssertEqual(VolleyaPalette.onAccent.dark, 0x06210F)
        XCTAssertEqual(VolleyaPalette.textMuted.dark, 0x5D6462)
    }
}

extension VolleyaPaletteTests {
    func testCourtsideReadingAndActionContrast() {
        eachTheme { _, pick in
            for bg in [CourtsideInk.canvas, CourtsideInk.surface, CourtsideInk.raised] {
                for fg in [CourtsideInk.text, CourtsideInk.muted, CourtsideInk.lime, CourtsideInk.violet] {
                    XCTAssertGreaterThanOrEqual(contrast(pick(fg), pick(bg)), 4.5)
                }
            }
            XCTAssertGreaterThanOrEqual(contrast(pick(CourtsideInk.lime), pick(CourtsideInk.canvas)), 4.5)
        }
    }

    func testCourtSharesRequireValidPipelineFractions() throws {
        let values = try XCTUnwrap(CourtShares(front: 0.094, middle: 0.854, rear: 0.052))
        XCTAssertEqual(values.middle, 0.854, accuracy: 0.00001)
        XCTAssertEqual(values.front, 0.094)
        XCTAssertNil(CourtShares(front: 0, middle: 0, rear: 0))
        XCTAssertNil(CourtShares(front: 0.8, middle: 0.0, rear: 0.3))
        XCTAssertNil(CourtShares(front: -0.7, middle: 0.4, rear: 0.1))
        XCTAssertNil(CourtShares(front: .nan, middle: 0.75, rear: 0.25))
    }

    func testReplayClockCarriesSecondsAndPreservesZero() {
        XCTAssertEqual(CourtsideClock.label(0), "0:00.00")
        XCTAssertEqual(CourtsideClock.label(59.997), "1:00.00")
        XCTAssertEqual(CourtsideClock.label(125.08), "2:05.08")
        XCTAssertEqual(CourtsideClock.label(.nan), "–")
    }
}
