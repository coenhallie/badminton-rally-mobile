import SwiftUI
import XCTest
@testable import iosApp

/// The board's rally note, hosted for real: what goes wrong here is which text a
/// field starts with when the row moves on, and only SwiftUI decides that.
@MainActor
final class NoteFieldTests: XCTestCase {

    @Observable @MainActor
    final class Row {
        var ordinal = 0
        var typed: [Int: String] = [:]
    }

    private struct Host: View {
        let row: Row
        var body: some View {
            let ordinal = row.ordinal
            NoteField(
                ordinal: ordinal, original: "",
                onText: { row.typed[ordinal] = $0 }, onCommit: {}, onClose: {}
            )
        }
    }

    func testTheNextRallysNoteStartsEmpty() async throws {
        let row = Row()
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.first as? UIWindowScene)
        let window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(rootView: Host(row: row))
        window.makeKeyAndVisible()
        defer { window.isHidden = true }
        let first = try await field(in: window)
        first.becomeFirstResponder()
        first.insertText("net cord")
        try await Task.sleep(for: .milliseconds(100))

        // A rally is scored with the note still open.
        row.ordinal = 1
        try await Task.sleep(for: .milliseconds(200))

        let next = try await field(in: window)
        XCTAssertEqual(next.text ?? "", "")
        row.ordinal = 2
        try await Task.sleep(for: .milliseconds(200))
        XCTAssertEqual(row.typed[0], "net cord")
        XCTAssertNil(row.typed[1], "the first rally's note was written onto the second")
    }

    private func field(in window: UIWindow) async throws -> UITextField {
        for _ in 0..<50 {
            window.layoutIfNeeded()
            if let found = Self.find(in: window) { return found }
            try await Task.sleep(for: .milliseconds(20))
        }
        return try XCTUnwrap(Self.find(in: window), "no text field on screen")
    }

    private static func find(in view: UIView) -> UITextField? {
        (view as? UITextField) ?? view.subviews.lazy.compactMap(find).first
    }
}
