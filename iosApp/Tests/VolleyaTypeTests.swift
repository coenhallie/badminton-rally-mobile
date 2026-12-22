import XCTest
@testable import iosApp

/// The type scale's numbers, pinned against androidApp's VolleyaTypeTest.
///
/// Font objects are opaque, so what is asserted here is the scale table the
/// styles are built from. That is the part that drifts between platforms.
final class VolleyaTypeTests: XCTestCase {
    func testPlayerAndMatchListsShareThePageGrid() {
        XCTAssertEqual(DrawerList.sideMargin, 24)
        XCTAssertEqual(DrawerList.rowPaddingH, 16)
        XCTAssertEqual(DrawerList.rowPaddingV, 14)
        XCTAssertEqual(DrawerList.gap, 12)
        XCTAssertEqual(DrawerList.rowGap, 8)
    }

    func testSectionAndControlRoles() {
        let roles: [(VolleyaType.Role, CGFloat, VolleyaType.Weight, CGFloat, CGFloat)] = [
            (VolleyaType.sectionTitle, 19, .bold, -0.010, 1.20),
            (VolleyaType.sectionDetail, 13, .regular, 0, 1.40),
            (VolleyaType.tab, 14, .semibold, -0.010, 1.30),
            (VolleyaType.filterLabel, 12, .semibold, -0.010, 1.30)
        ]
        for (role, size, weight, tracking, height) in roles {
            XCTAssertEqual(role.size, size)
            XCTAssertEqual(role.weight, weight)
            XCTAssertEqual(role.trackingEm, tracking)
            XCTAssertEqual(role.lineHeightMultiple, height)
        }
    }

    func testScaleMatchesTheDesign() {
        // Every number, for every role, pinned against androidApp's
        // VolleyaTypeTest.scale_matches_the_design. This is what makes the two
        // platforms' scale tables checkable role by role - the reason the
        // scale was split out of the built styles in the first place.
        struct Expected {
            let role: VolleyaType.Role
            let size: CGFloat
            let weight: VolleyaType.Weight
            let trackingEm: CGFloat
        }

        let expectations: [Expected] = [
            Expected(role: VolleyaType.display, size: 40, weight: .medium, trackingEm: -0.035),
            Expected(role: VolleyaType.headlineLarge, size: 28, weight: .medium, trackingEm: -0.030),
            Expected(role: VolleyaType.headlineMedium, size: 22, weight: .medium, trackingEm: -0.020),
            Expected(role: VolleyaType.statNumber, size: 26, weight: .medium, trackingEm: -0.030),
            Expected(role: VolleyaType.wordmark, size: 24, weight: .bold, trackingEm: -0.010),
            Expected(role: VolleyaType.titleLarge, size: 16, weight: .semibold, trackingEm: -0.010),
            Expected(role: VolleyaType.titleMedium, size: 15, weight: .semibold, trackingEm: -0.010),
            Expected(role: VolleyaType.labelMedium, size: 13, weight: .semibold, trackingEm: -0.010),
            Expected(role: VolleyaType.bodyLarge, size: 16, weight: .regular, trackingEm: 0),
            Expected(role: VolleyaType.bodyMedium, size: 14, weight: .regular, trackingEm: 0),
            Expected(role: VolleyaType.bodySmall, size: 12, weight: .regular, trackingEm: 0),
            Expected(role: VolleyaType.labelSmall, size: 11, weight: .medium, trackingEm: 0.05),
        ]

        for e in expectations {
            XCTAssertEqual(e.role.size, e.size, "\(e.role.name) size")
            XCTAssertEqual(e.role.weight, e.weight, "\(e.role.name) weight")
            XCTAssertEqual(e.role.trackingEm, e.trackingEm, accuracy: 0.0001, "\(e.role.name) trackingEm")
        }
    }

    func testTrackingIsConvertedToPoints() {
        // -0.035em at 40pt is -1.4pt. The conversion is the thing that gets got
        // wrong when the scale is edited, so it is asserted rather than assumed.
        XCTAssertEqual(VolleyaType.display.kerning, -1.4, accuracy: 0.001)
        XCTAssertEqual(VolleyaType.labelSmall.kerning, 0.55, accuracy: 0.001)
    }

    func testEveryRoleAsksForAFontThatIsActuallyInTheBundle() {
        // Reads UIAppFonts rather than the Weight enum's own cases, which would
        // be a tautology. This catches the real failure: a role naming a weight
        // that was never added to project.yml.
        let declared = Bundle.main.object(forInfoDictionaryKey: "UIAppFonts") as? [String] ?? []
        XCTAssertFalse(declared.isEmpty, "UIAppFonts is missing from the built Info.plist")
        let bundledNames = Set(declared.map { ($0 as NSString).deletingPathExtension })
        for role in VolleyaType.allRoles {
            XCTAssertTrue(
                bundledNames.contains(role.weight.rawValue),
                "\(role.name) asks for \(role.weight.rawValue), which is not in UIAppFonts"
            )
        }
    }

    func testLineHeightsMatchAndroid() {
        // Stored on both platforms, so it is asserted on both. Android applies
        // it as `lineHeight`; what iOS does with it is documented on
        // `View.volleyaType(_:)`.
        XCTAssertEqual(VolleyaType.display.lineHeightMultiple, 1.08, accuracy: 0.001)
        XCTAssertEqual(VolleyaType.headlineLarge.lineHeightMultiple, 1.15, accuracy: 0.001)
        XCTAssertEqual(VolleyaType.headlineMedium.lineHeightMultiple, 1.20, accuracy: 0.001)
        XCTAssertEqual(VolleyaType.statNumber.lineHeightMultiple, 1.15, accuracy: 0.001)
        XCTAssertEqual(VolleyaType.wordmark.lineHeightMultiple, 1.20, accuracy: 0.001)
        XCTAssertEqual(VolleyaType.titleLarge.lineHeightMultiple, 1.30, accuracy: 0.001)
        XCTAssertEqual(VolleyaType.titleMedium.lineHeightMultiple, 1.30, accuracy: 0.001)
        XCTAssertEqual(VolleyaType.labelMedium.lineHeightMultiple, 1.30, accuracy: 0.001)
        XCTAssertEqual(VolleyaType.bodyLarge.lineHeightMultiple, 1.45, accuracy: 0.001)
        XCTAssertEqual(VolleyaType.bodyMedium.lineHeightMultiple, 1.45, accuracy: 0.001)
        XCTAssertEqual(VolleyaType.bodySmall.lineHeightMultiple, 1.40, accuracy: 0.001)
        XCTAssertEqual(VolleyaType.labelSmall.lineHeightMultiple, 1.30, accuracy: 0.001)
    }
}
