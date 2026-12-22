import XCTest

/// The replay controls on a real player: the gear where the speed chip used to be,
/// the speed in the transport row, one-tap tagging, and fullscreen with the
/// floating label window.
///
/// Drives the local video player, which needs no network and shares every piece
/// under test with the rally replay page (`VolleyaPlayer`).
final class ReplayPlayerUITests: XCTestCase {

    override func setUp() {
        continueAfterFailure = false
    }

    func testPlaybackTargetsAtDefaultAndLargestTextSizes() throws {
        let app = XCUIApplication()
        for size in ["L", "AccessibilityXXXL"] {
            app.launchArguments = ["-VolleyaCourtside", size == "L" ? "NO" : "YES",
                                   "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategory" + size]
            app.launch()
            let matches = app.buttons["All matches"].firstMatch
            guard matches.waitForExistence(timeout: 10) else { throw XCTSkip("Needs a signed-in coach") }
            matches.tap()
            // A local, unanalyzed recording opens straight into the video player.
            let local = NSPredicate(format: "label ENDSWITH %@", "On this phone. Not analyzed.")
            let video = app.buttons.matching(local).firstMatch
            guard video.waitForExistence(timeout: 5) else { throw XCTSkip("Needs a local video") }
            video.tap()
            let settings = app.buttons["Playback settings"].firstMatch
            XCTAssertTrue(settings.waitForExistence(timeout: 5))
            for prefix in ["Skip back ", "Skip forward ", "Speed "] {
                let button = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", prefix)).firstMatch
                checkTarget(button)
            }
            settings.tap()
            for title in ["Done", "0.25×", "0.5×", "1×", "1.5×", "2×", "1s", "2s", "5s", "10s", "15s", "30s"] {
                checkTarget(app.buttons[title].firstMatch)
            }
            app.buttons["Done"].firstMatch.tap()
            XCTAssertTrue(settings.isHittable)
            if size == "AccessibilityXXXL" {
                app.buttons["Fullscreen"].firstMatch.tap()
                let exit = app.buttons["Exit fullscreen"].firstMatch
                XCTAssertTrue(exit.waitForExistence(timeout: 5))
                let clock = app.staticTexts.matching(identifier: "playback.timecode").firstMatch
                XCTAssertTrue(clock.waitForExistence(timeout: 5))
                XCTAssertEqual(clock.frame.midY, exit.frame.midY, accuracy: 2)
                XCTAssertLessThan(clock.frame.maxX, exit.frame.minX)
                exit.tap()
                XCTAssertTrue(app.buttons["Fullscreen"].firstMatch.waitForExistence(timeout: 5))
            }
        }
    }

    private func checkTarget(_ button: XCUIElement) {
        XCTAssertTrue(button.exists)
        XCTAssertGreaterThanOrEqual(button.frame.width, 44, button.label)
        XCTAssertGreaterThanOrEqual(button.frame.height, 44, button.label)
    }

    func testTaggingFromTheRowAndFromTheFullscreenWindow() throws {
        let app = XCUIApplication()
        app.launch()

        // Gated on the Players screen's Settings gear, which only exists
        // behind sign-in, rather than on a control this test otherwise needs.
        guard app.buttons["Settings"].firstMatch.waitForExistence(timeout: 15) else {
            throw XCTSkip("not signed in on this simulator - cannot reach a player")
        }
        // The match list is All matches, pushed from Players.
        app.buttons["All matches"].firstMatch.tap()
        let video = app.staticTexts["Chrome fixture"].firstMatch
        guard video.waitForExistence(timeout: 5) else {
            throw XCTSkip("the fixture video is not on this simulator")
        }
        // The row can exist in the accessibility tree before the list has
        // finished laying out on launch, and off screen it cannot be tapped.
        let onScreen = XCTNSPredicateExpectation(predicate: NSPredicate(format: "isHittable == true"), object: video)
        XCTAssertEqual(XCTWaiter().wait(for: [onScreen], timeout: 5), .completed, "the row never became tappable")
        video.tap()

        // (b): a gear, not "1x", on the card - and the speed in the transport row.
        XCTAssertTrue(app.buttons["Playback settings"].firstMatch.waitForExistence(timeout: 10), "no settings gear on the video card")
        let speed = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Speed '")).firstMatch
        XCTAssertTrue(speed.exists, "the speed is not read out in the transport row")

        // (a), not fullscreen: a chip under the transport tags in one tap.
        let chip = app.buttons["Good shot"].firstMatch
        guard chip.waitForExistence(timeout: 5) else {
            throw XCTSkip("this account has no 'Good shot' label scoped to clips")
        }
        chip.tap()
        let tagged = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Tagged Good shot at'")).firstMatch
        XCTAssertTrue(tagged.waitForExistence(timeout: 3), "tapping a label did not tag the moment")
        Thread.sleep(forTimeInterval: 2)

        // (a), fullscreen: the same chips in a window over the video.
        app.buttons["Fullscreen"].firstMatch.tap()
        let window = app.otherElements["Labels window. Drag to move."].firstMatch
        XCTAssertTrue(window.waitForExistence(timeout: 8), "fullscreen has no labels window")
        XCTAssertTrue(app.buttons["Exit fullscreen"].firstMatch.exists)
        Thread.sleep(forTimeInterval: 3)

        // Dragged by its title bar, towards the middle of the screen.
        let start = window.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.5))
        let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.35, dy: 0.4))
        start.press(forDuration: 0.2, thenDragTo: end)
        Thread.sleep(forTimeInterval: 3)

        app.buttons["Hide labels"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Show labels"].firstMatch.waitForExistence(timeout: 3), "the window did not fold")
        Thread.sleep(forTimeInterval: 2)

        app.buttons["Exit fullscreen"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Fullscreen"].firstMatch.waitForExistence(timeout: 8), "did not come back from fullscreen")

        // Leave the fixture as it was found.
        let delete = app.buttons["Delete note"].firstMatch
        if delete.waitForExistence(timeout: 3) {
            delete.tap()
            app.buttons["Delete"].firstMatch.tap()
        }
    }
}
