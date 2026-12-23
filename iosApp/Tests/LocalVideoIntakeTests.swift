import XCTest
import Shared
@testable import iosApp

/// A recording exists nowhere but in the file the camera hands over, so nothing
/// the intake does may cost the coach that file.
@MainActor
final class LocalVideoIntakeTests: XCTestCase {
    private var temps: [URL] = []
    private var rally: RallyApp!
    /// The registry is the app's own, on whichever simulator this runs. Only
    /// what a test added may be looked at, and above all removed.
    private var before: Set<String> = []
    private var added: [LocalVideoEntry] {
        rally.localVideos.entries.value.filter { !before.contains($0.id) }
    }

    override func setUp() async throws {
        rally = RallyAppIosKt.createRallyApp(
            url: "https://test.supabase.co",
            anonKey: "test-anon-key",
            deleteLocalVideoFile: { LocalVideoFiles.delete(relativePath: $0) },
            deleteLocalAnalysis: { _, _ in }
        )
        before = Set(rally.localVideos.entries.value.map(\.id))
    }

    override func tearDown() async throws {
        for entry in added { rally.localVideos.remove(id: entry.id) }
        for url in temps { try? FileManager.default.removeItem(at: url) }
    }

    func testARecordingOverTheSizeCapIsKept() async throws {
        let intake = LocalVideoIntake(rally: rally, exportToPhotos: { _ in false })
        let recording = try overCapFile()

        await intake.add(
            tempURL: recording, suggestedName: nil, isRecording: true, forMatch: nil, forPlayer: nil
        )

        let entry = try XCTUnwrap(added.first)
        XCTAssertGreaterThan(entry.sizeBytes, LocalVideoLimits.shared.MAX_SIZE_BYTES)
        XCTAssertTrue(isStored(entry))
    }

    func testAnImportOverTheSizeCapIsStillRefused() async throws {
        // Its original is in Photos, so nothing is lost by saying no.
        let intake = LocalVideoIntake(rally: rally, exportToPhotos: { _ in false })

        await intake.add(
            tempURL: try overCapFile(), suggestedName: "m.mp4", isRecording: false,
            forMatch: nil, forPlayer: nil
        )

        XCTAssertNotNil(intake.error)
        XCTAssertTrue(added.isEmpty)
    }

    func testARecordingIsRegisteredBeforePhotosIsAsked() async throws {
        // The Photos prompt can sit there for as long as it likes, and the app
        // can be killed under it. The recording must be in the app by then.
        var keptWhenAsked: Bool?
        let intake = LocalVideoIntake(rally: rally, exportToPhotos: { [self] _ in
            keptWhenAsked = added.first.map(isStored) ?? false
            return true
        })

        await intake.add(
            tempURL: try smallFile(), suggestedName: nil, isRecording: true,
            forMatch: nil, forPlayer: nil
        )

        XCTAssertEqual(keptWhenAsked, true)
    }

    func testASecondVideoAddedWhileTheFirstIsBeingSavedIsKept() async throws {
        let asked = expectation(description: "Photos was asked about the first recording")
        let answer = AsyncStream<Void>.makeStream()
        let intake = LocalVideoIntake(rally: rally, exportToPhotos: { _ in
            asked.fulfill()
            for await _ in answer.stream { break }
            return true
        })
        let first = try smallFile()
        let saving = Task {
            await intake.add(
                tempURL: first, suggestedName: nil, isRecording: true, forMatch: nil, forPlayer: nil
            )
        }
        await fulfillment(of: [asked], timeout: 5)

        await intake.add(
            tempURL: try smallFile(), suggestedName: "second.mp4", isRecording: false,
            forMatch: nil, forPlayer: nil
        )
        answer.continuation.finish()
        await saving.value

        XCTAssertEqual(added.count, 2)
        XCTAssertTrue(added.allSatisfy(isStored))
    }

    func testARecordingThatNeitherTheAppNorPhotosCouldTakeIsNotDeleted() async throws {
        struct Full: Error {}
        let intake = LocalVideoIntake(
            rally: rally, exportToPhotos: { _ in false }, store: { _ in throw Full() }
        )
        let recording = try smallFile()

        await intake.add(
            tempURL: recording, suggestedName: nil, isRecording: true, forMatch: nil, forPlayer: nil
        )

        XCTAssertNotNil(intake.error)
        XCTAssertTrue(FileManager.default.fileExists(atPath: recording.path))
    }

    // MARK: -

    private func isStored(_ entry: LocalVideoEntry) -> Bool {
        FileManager.default.fileExists(atPath: LocalVideoFiles.resolve(relativePath: entry.uri).path)
    }

    private func smallFile() throws -> URL {
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("intake-\(UUID().uuidString).mp4")
        try Data([0x00, 0x01]).write(to: url)
        temps.append(url)
        return url
    }

    /// One byte past the cap, and sparse: it takes no room on the disk.
    private func overCapFile() throws -> URL {
        let url = try smallFile()
        let handle = try FileHandle(forWritingTo: url)
        try handle.truncate(atOffset: UInt64(LocalVideoLimits.shared.MAX_SIZE_BYTES) + 1)
        try handle.close()
        return url
    }
}
