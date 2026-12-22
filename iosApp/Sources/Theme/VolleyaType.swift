import os
import SwiftUI
import UIKit

/// The type scale, in Archivo.
///
/// Roles carry their raw numbers so the scale can be asserted from a unit test,
/// which a built `Font` cannot be. Mirrors androidApp's VolleyaScale number for
/// number; the two are checked against each other by VolleyaTypeTests and
/// VolleyaTypeTest.
///
/// Tracking is stored in em, the unit the design is expressed in, and converted
/// to points on the way out. Storing points would mean re-deriving the
/// conversion by hand every time a size changes.
enum VolleyaType {
    enum Weight: String, Hashable {
        case regular  = "Archivo-Regular"
        case medium   = "Archivo-Medium"
        case semibold = "Archivo-SemiBold"
        case bold     = "Archivo-Bold"
    }

    struct Role {
        let name: String
        let size: CGFloat
        let weight: Weight
        let trackingEm: CGFloat
        let lineHeightMultiple: CGFloat
        /// Extra leading in points, which is what `.lineSpacing` takes.
        ///
        /// Precomputed once per role (backed by a static natural-line-height
        /// cache) rather than calling `UIFont(name:size:)` on every
        /// `.volleyaType(...)` body evaluation. Clamped at zero: `.lineSpacing`
        /// adds to the font's natural line height and cannot subtract from it,
        /// so a target tighter than Archivo's own leading is unreachable this
        /// way. See `View.volleyaType(_:)`.
        let lineSpacing: CGFloat

        init(
            name: String,
            size: CGFloat,
            weight: Weight,
            trackingEm: CGFloat,
            lineHeightMultiple: CGFloat
        ) {
            self.name = name
            self.size = size
            self.weight = weight
            self.trackingEm = trackingEm
            self.lineHeightMultiple = lineHeightMultiple
            let natural = Self.cachedNaturalLineHeight(weight: weight, size: size)
            self.lineSpacing = max(0, size * lineHeightMultiple - natural)
        }

        /// Tracking in points, which is what `.kerning` takes.
        var kerning: CGFloat { size * trackingEm }

        private struct LineHeightKey: Hashable {
            let weight: Weight
            let size: CGFloat
        }

        private static let naturalLineHeightCache = OSAllocatedUnfairLock<[LineHeightKey: CGFloat]>(
            initialState: [:]
        )

        private static func cachedNaturalLineHeight(weight: Weight, size: CGFloat) -> CGFloat {
            let key = LineHeightKey(weight: weight, size: size)
            if let cached = naturalLineHeightCache.withLock({ $0[key] }) {
                return cached
            }
            let computed = UIFont(name: weight.rawValue, size: size)?.lineHeight
                ?? UIFont.systemFont(ofSize: size).lineHeight
            naturalLineHeightCache.withLock { $0[key] = computed }
            return computed
        }

        /// The same role at a different size, which is androidApp's
        /// `style.copy(fontSize = ...)`.
        ///
        /// For the handful of places where the scale's step is wrong but its
        /// face and its tracking are right - the number inside a 26pt progress
        /// ring, where labelSmall's 11pt does not leave room for three digits.
        /// Tracking follows the new size, because it is a fraction of it.
        func at(size: CGFloat) -> Role {
            Role(
                name: "\(name)@\(Int(size))",
                size: size,
                weight: weight,
                trackingEm: trackingEm,
                lineHeightMultiple: lineHeightMultiple
            )
        }

        /// The SwiftUI font. Falls back to the system font at the same size if
        /// Archivo is somehow missing, so a bundling mistake degrades rather
        /// than crashes. ArchivoFontTests is what catches it properly.
        var font: Font {
            .custom(weight.rawValue, size: size)
        }

        /// The same face at exactly `size`, whatever the text size setting:
        /// for lettering sized to a shape that does not grow with the text,
        /// such as a player avatar's initials on its fixed disc.
        var fixedFont: Font {
            .custom(weight.rawValue, fixedSize: size)
        }
    }

    static let display          = Role(name: "display", size: 40, weight: .medium, trackingEm: -0.035, lineHeightMultiple: 1.08)
    static let headlineLarge    = Role(name: "headlineLarge", size: 28, weight: .medium, trackingEm: -0.030, lineHeightMultiple: 1.15)
    static let headlineMedium   = Role(name: "headlineMedium", size: 22, weight: .medium, trackingEm: -0.020, lineHeightMultiple: 1.20)
    static let statNumber       = Role(name: "statNumber", size: 26, weight: .medium, trackingEm: -0.030, lineHeightMultiple: 1.15)
    static let wordmark         = Role(name: "wordmark", size: 24, weight: .bold, trackingEm: -0.010, lineHeightMultiple: 1.20)
    static let titleLarge       = Role(name: "titleLarge", size: 16, weight: .semibold, trackingEm: -0.010, lineHeightMultiple: 1.30)
    static let titleMedium      = Role(name: "titleMedium", size: 15, weight: .semibold, trackingEm: -0.010, lineHeightMultiple: 1.30)
    static let labelMedium      = Role(name: "labelMedium", size: 13, weight: .semibold, trackingEm: -0.010, lineHeightMultiple: 1.30)
    static let bodyLarge        = Role(name: "bodyLarge", size: 16, weight: .regular, trackingEm: 0, lineHeightMultiple: 1.45)
    static let bodyMedium       = Role(name: "bodyMedium", size: 14, weight: .regular, trackingEm: 0, lineHeightMultiple: 1.45)
    static let bodySmall        = Role(name: "bodySmall", size: 12, weight: .regular, trackingEm: 0, lineHeightMultiple: 1.40)
    static let labelSmall       = Role(name: "labelSmall", size: 11, weight: .medium, trackingEm: 0.050, lineHeightMultiple: 1.30)

    static let sectionTitle = wordmark.at(size: 19)
    static let sectionDetail = bodySmall.at(size: 13)
    static let tab = labelMedium.at(size: 14)
    static let filterLabel = labelMedium.at(size: 12)

    static let allRoles: [Role] = [
        display, headlineLarge, headlineMedium, statNumber, wordmark,
        titleLarge, titleMedium, labelMedium, bodyLarge, bodyMedium, bodySmall, labelSmall,
    ]
}

extension Text {
    /// A role applied to text that will be drawn inside a `Canvas`.
    ///
    /// `GraphicsContext.resolve` takes a `Text`, not a view, so the `View`
    /// modifier below cannot reach it - and a canvas label left to set its own
    /// `.font` is how a drawing quietly reverts to San Francisco while every
    /// screen around it is on Archivo.
    ///
    /// Leading is the one part of a role a canvas label cannot carry: a resolved
    /// `Text` is positioned by the drawing, not laid out in a stack, so there is
    /// no line spacing to set. Every canvas label in this app is a single line.
    ///
    /// Named apart from `volleyaType(_:)` deliberately. An overload on `Text`
    /// returning `Text` would win resolution at every ordinary `Text(...)
    /// .volleyaType(...)` call site in the app and silently drop the leading
    /// those DO need.
    func volleyaCanvasType(_ role: VolleyaType.Role) -> Text {
        self.font(role.font).kerning(role.kerning)
    }
}

extension View {
    /// Applies a role's font, tracking and leading together, which is the only
    /// correct way to use one: kerning and leading are both derived from the
    /// size, so setting the font alone silently ships the wrong metrics.
    ///
    /// Leading is approximate in one direction. SwiftUI's `.lineSpacing` is
    /// ADDITIVE - it adds to the font's natural line height and cannot subtract
    /// from it - so a role whose target sits below Archivo's natural leading
    /// gets that natural leading instead, and reads slightly looser than the
    /// design. Only the display role is affected. The hero is the one place
    /// where that difference is visible, and phase 2 draws it as two separate
    /// `Text` views in a `VStack` with explicit spacing, which sidesteps
    /// leading entirely and hits 1.08 exactly.
    func volleyaType(_ role: VolleyaType.Role) -> some View {
        self.font(role.font)
            .kerning(role.kerning)
            .lineSpacing(role.lineSpacing)
    }

    /// Same as `volleyaType(_:)`, at the role's size whatever the text size
    /// setting. Only for lettering inside a fixed shape: see `Role.fixedFont`.
    func volleyaFixedType(_ role: VolleyaType.Role) -> some View {
        self.font(role.fixedFont)
            .kerning(role.kerning)
            .lineSpacing(role.lineSpacing)
    }

    /// Same as `volleyaType(_:)`, with monospaced digits - for timers and counts
    /// that must not shift width as their digits change.
    func volleyaType(_ role: VolleyaType.Role, monospacedDigit: Bool) -> some View {
        self.font(monospacedDigit ? role.font.monospacedDigit() : role.font)
            .kerning(role.kerning)
            .lineSpacing(role.lineSpacing)
    }
}
