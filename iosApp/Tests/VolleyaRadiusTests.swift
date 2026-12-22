import XCTest
@testable import iosApp

/// The mirror of androidApp's VolleyaShapesTest. Same numbers, asserted on both
/// sides so the two clients cannot drift apart unnoticed.
final class VolleyaRadiusTests: XCTestCase {
    func testRadiusScaleMatchesTheDesign() {
        XCTAssertEqual(VolleyaRadius.extraSmall, 8)
        XCTAssertEqual(VolleyaRadius.small, 12)
        XCTAssertEqual(VolleyaRadius.medium, 16)
        XCTAssertEqual(VolleyaRadius.large, 20)
        XCTAssertEqual(VolleyaRadius.extraLarge, 28)
        XCTAssertEqual(VolleyaRadius.pill, 999)
    }
}
