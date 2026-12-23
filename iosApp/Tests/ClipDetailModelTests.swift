import Shared
import XCTest
@testable import iosApp

/// Saving a note on a clip, up to the point where the server takes over.
@MainActor
final class ClipDetailModelTests: XCTestCase {

    private let t0 = KotlinInstant.companion.fromEpochMilliseconds(epochMilliseconds: 1_787_853_600_000)

    private func model(send: @escaping ClipDetailModel.SendNote) -> ClipDetailModel {
        let rally = RallyAppIosKt.createRallyApp(
            url: "https://test.supabase.co", anonKey: "test-anon-key",
            deleteLocalVideoFile: { _ in }, deleteLocalAnalysis: { _, _ in }
        )
        return ClipDetailModel(rally: rally, clipId: "c1", isOwner: true, sendNote: send)
    }

    private func row(_ seconds: Float, _ body: String) -> RallyAnnotation {
        RallyAnnotation(
            id: "a1", clipId: "c1", timestampSeconds: seconds, body: body,
            labelName: nil, labelColor: nil, createdAt: t0
        )
    }

    func testANoteThatDidNotSaveSaysSoToTheSheetStillHoldingIt() async {
        let m = model { _, _, _ in (nil, "Couldn't add note") }
        let problem = await m.saveNote(label: nil, body: "late to the net", atSeconds: 2)
        XCTAssertEqual(problem, "Couldn't add note")
        // Said in the sheet. The banner is behind it.
        XCTAssertNil(m.actionError)
        XCTAssertTrue(m.annotations.isEmpty)
    }

    func testASavedNoteIsOnTheClipAtTheTimeItWasOpened() async {
        let m = model { [self] seconds, body, _ in (row(seconds, body), nil) }
        let problem = await m.saveNote(label: nil, body: " late to the net ", atSeconds: 2)
        XCTAssertNil(problem)
        XCTAssertEqual(m.annotations.map(\.body), ["late to the net"])
        XCTAssertEqual(m.annotations.map(\.timestampSeconds), [2])
    }
}
