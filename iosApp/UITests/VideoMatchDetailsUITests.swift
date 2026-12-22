import XCTest

/// A match that was only ever filmed can have its details edited: the menu a
/// scored match has, the same editor, plus the description the video carries.
///
/// Reads "cloudia", the video-born match on the verification account; skips
/// anywhere it is absent rather than failing for a reason that is not about the
/// page. Nothing is saved: the save needs the 20260922000000 migration on the
/// project, and a refused save is the unit tests' business.
final class VideoMatchDetailsUITests: XCTestCase {

    override func setUp() {
        continueAfterFailure = false
    }

    func testAVideoBornMatchOffersTheDetailsEditorWithADescription() throws {
        let app = XCUIApplication()
        app.launch()

        // Gated on the Players screen's Settings gear, which only exists
        // behind sign-in, rather than on a control this test otherwise needs.
        guard app.buttons["Settings"].firstMatch.waitForExistence(timeout: 15) else {
            throw XCTSkip("not signed in on this simulator - cannot reach a match")
        }
        // The match list is All matches, pushed from Players.
        app.buttons["All matches"].firstMatch.tap()
        // Scrolled to, not assumed on screen: the list carries the videos on this
        // phone above the matches, and a SwiftUI List is lazy, so a row below the
        // fold is not in the accessibility tree at all - see ScoringBoardUITests.
        let row = app.staticTexts["cloudia"].firstMatch
        _ = row.waitForExistence(timeout: 3)
        var scrolls = 0
        while !row.isHittable && scrolls < 10 {
            app.swipeUp()
            scrolls += 1
        }
        guard row.isHittable else {
            throw XCTSkip("the cloudia match is not on this account")
        }
        row.tap()

        // The menu a video-born match never had.
        let options = app.buttons["Match options"].firstMatch
        XCTAssertTrue(options.waitForExistence(timeout: 8), "a filmed match of the coach's own has no options menu")
        // Held for the screenshot loop that runs beside this test; see the
        // emulator-sim memory for why there is no other way in.
        Thread.sleep(forTimeInterval: 6)
        options.tap()
        let edit = app.buttons["Edit details"].firstMatch
        XCTAssertTrue(edit.waitForExistence(timeout: 5), "the menu does not offer the details editor")
        // Export is a score log's: there are no points to export here.
        XCTAssertFalse(app.buttons["Export as text"].firstMatch.exists, "a filmed match offers a points export")
        Thread.sleep(forTimeInterval: 6)
        edit.tap()

        let name = app.textFields["Match name"].firstMatch
        XCTAssertTrue(name.waitForExistence(timeout: 5), "the details editor did not open")
        XCTAssertEqual(name.value as? String, "cloudia", "the editor did not open on the video's name")
        // The field carries its label for VoiceOver; a description grows, so it
        // may surface as either kind of text input.
        XCTAssertTrue(
            app.textViews["Description"].firstMatch.exists || app.textFields["Description"].firstMatch.exists,
            "the video's description is not editable"
        )
        XCTAssertTrue(app.buttons["Doubles"].firstMatch.exists, "the format picker is missing")
        // Singles (or no format) is the Who's playing section, by court end;
        // doubles is the typed names, two a side.
        XCTAssertTrue(
            app.buttons["One player"].firstMatch.exists || app.textFields["Home player 1"].firstMatch.exists,
            "who played is missing"
        )
        Thread.sleep(forTimeInterval: 8)

        app.buttons["Cancel"].firstMatch.tap()
        XCTAssertTrue(options.waitForExistence(timeout: 5), "cancel did not return to the match")
    }
}

/// Read-only. Exercises the signed-in roster without assuming particular player names.
final class CourtsideRosterUITests: XCTestCase {
    func testLargeTextKeepsFilterAndSortSeparate() throws {
        let app = XCUIApplication()
        app.launchArguments += ["-VolleyaCourtside", "NO",
                                "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch()
        let matches = app.buttons["All matches"].firstMatch
        guard matches.waitForExistence(timeout: 10) else { throw XCTSkip("Needs a signed-in coach") }
        matches.tap()
        let sort = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Sort matches,'")).firstMatch
        guard sort.waitForExistence(timeout: 5) else { throw XCTSkip("Needs enough matches to show filters") }
        let filter = app.buttons["Filter"].firstMatch
        if filter.exists { filter.tap() }
        app.buttons["Not analyzed"].firstMatch.tap()
        for choice in ["Most clips", "Most notes"] {
            sort.tap()
            app.buttons[choice].firstMatch.tap()
            XCTAssertEqual(sort.label, "Sort matches, " + choice)
            let legend = app.buttons["What the icons mean"].firstMatch
            XCTAssertLessThanOrEqual(sort.frame.maxX, legend.frame.minX)
            if app.frame.width <= 430 {
                XCTAssertEqual(filter.value as? String, "Not analyzed")
                XCTAssertLessThanOrEqual(filter.frame.maxY, sort.frame.minY)
            }
        }
    }

    func testLargeTextPlayerSectionsRemainSelectable() throws {
        let app = XCUIApplication()
        app.launchArguments += ["-VolleyaCourtside", "NO",
                                "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch()
        let row = app.buttons.matching(identifier: "roster.player").firstMatch
        guard row.waitForExistence(timeout: 10) else { throw XCTSkip("Needs a coach roster") }
        row.tap()
        let menu = app.buttons["Player sections"].firstMatch
        for section in ["Matches", "Drills", "Profile"] {
            if menu.exists { menu.tap() }
            let choice = app.buttons[section].firstMatch
            XCTAssertTrue(choice.waitForExistence(timeout: 4))
            choice.tap()
            if menu.exists {
                XCTAssertEqual(menu.value as? String, section)
            } else {
                XCTAssertTrue(choice.isSelected)
            }
        }
    }

    func testDarkThemeLabelAndControlShareOneRow() throws {
        try checkThemeAlignment(courtside: false)
    }

    func testCourtsideDarkThemeAlignment() throws {
        try checkThemeAlignment(courtside: true)
    }

    private func checkThemeAlignment(courtside: Bool) throws {
        let app = XCUIApplication()
        app.launchArguments += ["-VolleyaCourtside", courtside ? "YES" : "NO",
                                "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryL"]
        app.launch()
        let settings = app.buttons["Settings"].firstMatch
        guard settings.waitForExistence(timeout: 10) else {
            throw XCTSkip("Needs a signed-in account")
        }
        settings.tap()
        let row = app.switches["Dark theme"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 5))
        let moon = row.images.firstMatch
        let title = row.staticTexts["Dark theme"].firstMatch
        let control = row.switches.firstMatch
        XCTAssertTrue(moon.exists && title.exists && control.exists)
        XCTAssertLessThan(moon.frame.maxX, title.frame.minX)
        XCTAssertLessThan(title.frame.maxX, control.frame.minX)
        XCTAssertEqual(moon.frame.midY, title.frame.midY, accuracy: 1)
        XCTAssertEqual(title.frame.midY, control.frame.midY, accuracy: 1)
    }

    func testEmptySearchPrefillsANewPlayerDraft() throws {
        let app = XCUIApplication()
        app.launchArguments += ["-VolleyaCourtside", "NO"]
        app.launch()
        let player = app.buttons.matching(identifier: "roster.player").firstMatch
        guard player.waitForExistence(timeout: 10) else {
            throw XCTSkip("A signed-in coach with players is required")
        }
        app.buttons["Search players"].tap()
        let query = "ZzMissingPlayer999"
        let search = app.textFields["Search players"]
        XCTAssertTrue(search.waitForExistence(timeout: 5))
        search.typeText(query)
        XCTAssertTrue(player.waitForNonExistence(timeout: 5))
        app.buttons["Add player"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Cancel"].waitForExistence(timeout: 5))
        XCTAssertEqual(app.textFields.firstMatch.value as? String, query)
        app.buttons["Cancel"].tap()
        app.buttons["Close search"].tap()
        XCTAssertTrue(player.waitForExistence(timeout: 5))
    }

    func testVisibleRosterRowsOpenTheirOwnHistory() throws {
        let app = XCUIApplication()
        app.launchArguments += ["-VolleyaCourtside", "YES"]
        app.launch()
        let rows = app.buttons.matching(identifier: "roster.player")
        guard rows.firstMatch.waitForExistence(timeout: 10) else {
            throw XCTSkip("A signed-in coach with players is required")
        }
        let history = app.descendants(matching: .any)["player.history"].firstMatch
        let name = app.descendants(matching: .any)["activity.player"].firstMatch
        for index in 0..<rows.count {
            let row = rows.element(boundBy: index)
            guard row.isHittable else { continue }
            let label = row.label
            row.tap()
            XCTAssertTrue(history.waitForExistence(timeout: 5))
            XCTAssertFalse(name.label.isEmpty)
            XCTAssertTrue(label.contains(name.label))
            let matches = app.buttons.matching(identifier: "activity.match")
            if label.contains("No matches yet") {
                XCTAssertEqual(matches.count, 0)
            } else if let count = label.firstMatch(of: #/(\d+) match(?:es)?\b/#).flatMap({ Int($0.1) }) {
                // Long lists mount only the visible cells.
                if count <= 2 { XCTAssertEqual(matches.count, count) }
                XCTAssertTrue(matches.firstMatch.exists)
            }
            let links = app.buttons.matching(identifier: "activity.section.Analysis")
            for link in links.allElementsBoundByIndex where link.isHittable {
                link.tap()
                XCTAssertTrue(history.waitForNonExistence(timeout: 5))
                let progress = app.staticTexts["Downloading analysis…"].firstMatch
                if progress.exists { XCTAssertTrue(progress.waitForNonExistence(timeout: 15)) }
                let storageError = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Check available storage"))
                XCTAssertFalse(storageError.firstMatch.exists)
                app.navigationBars.buttons.firstMatch.tap()
                XCTAssertTrue(history.waitForExistence(timeout: 5))
            }
            app.navigationBars.buttons.firstMatch.tap()
            XCTAssertTrue(row.waitForExistence(timeout: 5))
            XCTAssertEqual(row.label, label)
        }
    }

    func testOpeningAPlayerAndReturningToTheRoster() throws {
        let app = XCUIApplication()
        app.launchArguments += ["-VolleyaCourtside", "YES"]
        app.launch()
        let rows = app.buttons.matching(identifier: "roster.player")
        guard rows.firstMatch.waitForExistence(timeout: 10) else {
            throw XCTSkip("A signed-in coach with players is required")
        }
        let player = rows.element(boundBy: rows.count > 1 ? 1 : 0)
        let original = player.label
        player.tap()
        let history = app.descendants(matching: .any)["player.history"].firstMatch
        XCTAssertTrue(history.waitForExistence(timeout: 5))
        let name = app.descendants(matching: .any).matching(identifier: "activity.player").firstMatch
        XCTAssertTrue(name.exists)
        XCTAssertFalse(name.label.isEmpty)
        XCTAssertTrue(original.contains(name.label))
        let match = app.buttons["activity.match"].firstMatch
        if match.exists && match.isHittable {
            match.tap()
            XCTAssertTrue(match.waitForNonExistence(timeout: 5))
            app.navigationBars.buttons.firstMatch.tap()
            XCTAssertTrue(match.waitForExistence(timeout: 5))
        }
        app.navigationBars.buttons.firstMatch.tap()
        XCTAssertTrue(player.waitForExistence(timeout: 5))
        XCTAssertEqual(player.label, original)

        app.buttons["Search players"].tap()
        let search = app.textFields["Search players"]
        XCTAssertTrue(search.waitForExistence(timeout: 3))
        search.tap()
        search.typeText("ZzMissingPlayer999")
        XCTAssertTrue(rows.firstMatch.waitForNonExistence(timeout: 3))
        app.buttons["Clear search"].tap()
        XCTAssertTrue(player.waitForExistence(timeout: 3))
        app.buttons["Close search"].tap()
    }
}

extension CourtsideRosterUITests {
    /// A read-only pass on a signed-in simulator. No assumptions about player names or order.
    func testCourtsideReview() throws {
        let app = XCUIApplication()
        app.launchArguments += ["-VolleyaCourtside", "YES"]
        app.launch()
        let rows = app.buttons.matching(identifier: "roster.player")
        guard rows.firstMatch.waitForExistence(timeout: 10) else { throw XCTSkip("Needs a coach roster") }
        let history = app.descendants(matching: .any)["player.history"].firstMatch
        let link = app.buttons["activity.section.Analysis"].firstMatch
        for index in (0..<rows.count).reversed() {
            let row = rows.element(boundBy: index)
            guard row.isHittable else { continue }
            row.tap()
            XCTAssertTrue(history.waitForExistence(timeout: 5))
            if link.exists && link.isHittable {
                for label in ["Profile", "Drills", "Matches"] {
                    let tab = app.buttons[label].firstMatch
                    XCTAssertTrue(tab.waitForExistence(timeout: 3))
                    tab.tap()
                    XCTAssertTrue(tab.isSelected)
                }
                XCTAssertTrue(history.waitForExistence(timeout: 5))
                link.tap()
                XCTAssertTrue(history.waitForNonExistence(timeout: 5))
                let heatmap = app.buttons["Heatmap"].firstMatch
                guard heatmap.waitForExistence(timeout: 15) else {
                    throw XCTSkip("No heatmap for this recording")
                }
                heatmap.tap()
                XCTAssertTrue(heatmap.isSelected)
                let expand = app.buttons["Enlarge heatmap"].firstMatch
                guard expand.waitForExistence(timeout: 8) else {
                    throw XCTSkip("Needs a player with court position data")
                }
                func capture(_ name: String) {
                    guard ProcessInfo.processInfo.environment["VOLLEYA_REVIEW_SCREENSHOTS"] == "1" else { return }
                    let shot = XCTAttachment(screenshot: app.screenshot())
                    shot.name = "courtside-" + name
                    shot.lifetime = .keepAlways
                    add(shot)
                }
                func choose(_ menu: XCUIElement, _ title: String) {
                    XCTAssertTrue(menu.waitForExistence(timeout: 4))
                    menu.tap()
                    let action = app.buttons[title].firstMatch
                    XCTAssertTrue(action.waitForExistence(timeout: 3), title)
                    action.tap()
                    XCTAssertEqual(menu.value as? String, title)
                }

                capture("heat")
                let scope = app.buttons["heatmap.scope"].firstMatch
                let player = app.buttons["analysis.player"].firstMatch
                let section = app.buttons["match.section"].firstMatch
                XCTAssertTrue(player.exists)
                let initial = player.label
                let canSwitch = player.isEnabled
                if canSwitch {
                    player.tap()
                    XCTAssertNotEqual(player.label, initial)
                }
                let selected = player.label
                let hasScope = scope.exists
                if hasScope { choose(scope, "Whole match") }
                for name in ["Base", "Drills"] {
                    let tab = app.buttons[name].firstMatch
                    if tab.exists {
                        tab.tap()
                        XCTAssertTrue(tab.isSelected)
                        if canSwitch {
                            XCTAssertTrue(player.waitForExistence(timeout: 3))
                            XCTAssertEqual(player.label, selected)
                        }
                        capture(name)
                    }
                }
                heatmap.tap()
                XCTAssertEqual(player.label, selected)
                if hasScope {
                    XCTAssertEqual(scope.value as? String, "Whole match")
                    choose(scope, "Rallies only")
                }
                expand.tap()
                let done = app.buttons["Done"].firstMatch
                XCTAssertTrue(done.waitForExistence(timeout: 3))
                done.tap()

                let replay = app.buttons["Replay"].firstMatch
                guard replay.waitForExistence(timeout: 3) else { return }
                replay.tap()
                let mode = app.buttons["replay.mode"].firstMatch
                guard mode.waitForExistence(timeout: 8) else { return }
                capture("replay")
                choose(mode, "Skeleton")
                if canSwitch && player.waitForExistence(timeout: 3) {
                    XCTAssertEqual(player.label, selected)
                }
                capture("skeleton")
                choose(mode, "Video")
                capture("video")
                choose(mode, "Court + video")
                capture("both")
                let play = app.buttons["Play"].firstMatch
                XCTAssertTrue(play.isHittable)
                XCTAssertLessThan(play.frame.maxY, app.frame.maxY - 20)
                let elapsed = app.staticTexts["replay.elapsed"].firstMatch
                let before = elapsed.label
                app.buttons["Next frame"].firstMatch.tap()
                let advanced = expectation(for: NSPredicate(format: "label != %@", before), evaluatedWith: elapsed)
                wait(for: [advanced], timeout: 4)
                capture("after")
                let stepped = elapsed.label
                XCTAssertNotEqual(stepped, before)
                heatmap.tap()
                XCTAssertEqual(player.label, selected)
                replay.tap()
                XCTAssertTrue(mode.waitForExistence(timeout: 8))
                XCTAssertEqual(mode.value as? String, "Court + video")
                XCTAssertTrue(elapsed.wait(for: \.label, toEqual: stepped, timeout: 6))

                if section.exists {
                    // A recording can have clips, footage, points or just analysis.
                    section.tap()
                    let clips = app.buttons["Rally clips"].firstMatch
                    let full = app.buttons["Full match"].firstMatch
                    let points = app.buttons["Points"].firstMatch
                    if clips.waitForExistence(timeout: 2) {
                        clips.tap()
                        XCTAssertEqual(section.value as? String, "Rally clips")
                        section.tap()
                    }
                    if full.exists {
                        full.tap()
                        XCTAssertEqual(section.value as? String, "Full match")
                    } else if points.exists {
                        points.tap()
                        XCTAssertEqual(section.value as? String, "Points")
                    } else {
                        app.buttons["Analysis"].firstMatch.tap()
                        return
                    }
                    choose(section, "Analysis")
                    XCTAssertTrue(mode.waitForExistence(timeout: 8))
                    XCTAssertEqual(mode.value as? String, "Court + video")
                    XCTAssertTrue(elapsed.wait(for: \.label, toEqual: stepped, timeout: 6))
                    capture("again")
                }
                return
            }
            app.navigationBars.buttons.firstMatch.tap()
            XCTAssertTrue(row.waitForExistence(timeout: 5))
        }
        throw XCTSkip("Needs a player with saved analysis")
    }
}

extension CourtsideRosterUITests {
    func testCourtsideDestinations() throws {
        let app = XCUIApplication()
        app.launchArguments += ["-VolleyaCourtside", "YES"]
        app.launch()
        let rows = app.buttons.matching(identifier: "roster.player")
        guard rows.firstMatch.waitForExistence(timeout: 10) else { throw XCTSkip("Needs a coach roster") }
        app.buttons["All matches"].firstMatch.tap()
        XCTAssertTrue(app.descendants(matching: .any)["matches.all"].firstMatch.waitForExistence(timeout: 4))
        app.navigationBars.buttons.firstMatch.tap()
        XCTAssertTrue(rows.firstMatch.waitForExistence(timeout: 5))
        let history = app.descendants(matching: .any)["player.history"].firstMatch
        for index in 0..<rows.count {
            let row = rows.element(boundBy: index)
            guard row.isHittable else { continue }
            row.tap()
            XCTAssertTrue(history.waitForExistence(timeout: 4))
            let link = app.buttons["activity.section.Points"].firstMatch
            if link.exists && link.isHittable {
                link.tap()
                XCTAssertTrue(history.waitForNonExistence(timeout: 5))
                app.navigationBars.buttons.firstMatch.tap()
                XCTAssertTrue(history.waitForExistence(timeout: 5))
                app.navigationBars.buttons.firstMatch.tap()
                break
            }
            app.navigationBars.buttons.firstMatch.tap()
        }
        let createButton = app.buttons["Add match"].firstMatch
        XCTAssertTrue(createButton.waitForExistence(timeout: 3))
        createButton.tap()
        let newMatch = app.buttons.matching(NSPredicate(format: "label BEGINSWITH[c] %@", "New match")).firstMatch
        XCTAssertTrue(newMatch.waitForExistence(timeout: 5))
        newMatch.tap()
        XCTAssertTrue(app.buttons["Create match"].firstMatch.waitForExistence(timeout: 5))
    }
}
