import XCTest
import Shared
@testable import iosApp

final class LocalVideoLogicTests: XCTestCase {
    func testOversizeMessageExactlyAtCapIsAllowed() {
        XCTAssertNil(LocalVideoLogic.oversizeMessage(bytes: 10_737_418_240))
    }

    func testOversizeMessageAboveCap() {
        XCTAssertEqual(
            LocalVideoLogic.oversizeMessage(bytes: 10_737_418_241),
            "Video is larger than 10GB. Please use a shorter recording."
        )
    }

    /// Pins the shared constant as Swift actually sees it across the interop.
    func testSharedCapIsTenGibibytes() {
        XCTAssertEqual(LocalVideoLimits.shared.MAX_SIZE_BYTES, 10_737_418_240)
    }

    func testFormatDuration() {
        XCTAssertEqual(LocalVideoLogic.formatDuration(ms: 65_000), "1:05")
        XCTAssertEqual(LocalVideoLogic.formatDuration(ms: 0), "0:00")
        XCTAssertEqual(LocalVideoLogic.formatDuration(ms: 599_999), "9:59")
    }

    func testRelativePathRoundTrip() {
        let rel = "LocalVideos/abc.mp4"
        let url = LocalVideoFiles.resolve(relativePath: rel)
        XCTAssertTrue(url.path.hasSuffix("/Documents/LocalVideos/abc.mp4"))
        XCTAssertFalse(rel.hasPrefix("/"))
    }

    func testOrphanedFileNamesFindsFilesNoEntryReferences() {
        let orphans = LocalVideoLogic.orphanedFileNames(
            inStore: ["a.mp4", "b.mp4", "c.mp4"],
            referenced: ["LocalVideos/b.mp4"]
        )
        XCTAssertEqual(orphans.sorted(), ["a.mp4", "c.mp4"])
    }

    func testOrphanedFileNamesKeepsEveryReferencedFile() {
        let orphans = LocalVideoLogic.orphanedFileNames(
            inStore: ["a.mp4", "b.mp4"],
            referenced: ["LocalVideos/a.mp4", "LocalVideos/b.mp4"]
        )
        XCTAssertTrue(orphans.isEmpty)
    }

    func testOrphanedFileNamesOnAnEmptyStoreIsEmpty() {
        XCTAssertTrue(LocalVideoLogic.orphanedFileNames(inStore: [], referenced: []).isEmpty)
    }

    func testOrphanedFileNamesIgnoresEntriesWhoseFileIsAlreadyGone() {
        // A registry entry can outlive its file (manual container edit, restore
        // from a partial backup). That must not make the sweep delete anything.
        let orphans = LocalVideoLogic.orphanedFileNames(
            inStore: ["a.mp4"],
            referenced: ["LocalVideos/a.mp4", "LocalVideos/vanished.mp4"]
        )
        XCTAssertTrue(orphans.isEmpty)
    }

    func testSweepOrphansDeletesOnlyUnreferencedFiles() throws {
        // A scratch store, not the app's: these tests run inside the host app,
        // and a sweep of the real store deleted every video on the simulator.
        let store = FileManager.default.temporaryDirectory
            .appendingPathComponent("sweep-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: store, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: store) }
        let keep = store.appendingPathComponent("keep.mp4")
        let orphan = store.appendingPathComponent("orphan.mp4")
        try Data([0x00, 0x01]).write(to: keep)
        try Data([0x00, 0x01]).write(to: orphan)

        let swept = LocalVideoFiles.sweepOrphans(
            referenced: ["\(LocalVideoFiles.folderName)/keep.mp4"], in: store
        )

        XCTAssertEqual(swept, 1)
        XCTAssertTrue(FileManager.default.fileExists(atPath: keep.path))
        XCTAssertFalse(FileManager.default.fileExists(atPath: orphan.path))
    }

    func testSweepOrphansDeletesNothingWhenNothingIsReferenced() throws {
        // What settings that cannot be read yet look like: iOS can start the app
        // before the phone's first unlock. Every video on the phone would go.
        let store = FileManager.default.temporaryDirectory
            .appendingPathComponent("sweep-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: store, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: store) }
        let video = store.appendingPathComponent("match.mp4")
        try Data([0x00, 0x01]).write(to: video)

        XCTAssertEqual(LocalVideoFiles.sweepOrphans(referenced: [], in: store), 0)
        XCTAssertEqual(LocalVideoFiles.sweepOrphans(referenced: nil, in: store), 0)
        XCTAssertTrue(FileManager.default.fileExists(atPath: video.path))
    }

    func testStoreCopiesIntoLocalVideosAndDeleteRemoves() throws {
        let temp = FileManager.default.temporaryDirectory
            .appendingPathComponent("store-test-\(UUID().uuidString).mp4")
        try Data([0x00, 0x01]).write(to: temp)
        let rel = try LocalVideoFiles.store(tempURL: temp)
        XCTAssertTrue(rel.hasPrefix("LocalVideos/"))
        let stored = LocalVideoFiles.resolve(relativePath: rel)
        XCTAssertTrue(FileManager.default.fileExists(atPath: stored.path))
        LocalVideoFiles.delete(relativePath: rel)
        XCTAssertFalse(FileManager.default.fileExists(atPath: stored.path))
    }

    // MARK: - analyseAction

    private func entry(
        id: String,
        stage: AnalyzeStage = .local,
        keypoints: CourtKeypoints? = nil
    ) -> LocalVideoEntry {
        LocalVideoEntry(
            id: id, uri: "LocalVideos/\(id).mp4", displayName: "\(id).mp4",
            durationMs: 60_000, sizeBytes: 1_000_000, addedAtEpochMs: 1_787_940_000_000,
            title: nil, description: nil, keypoints: keypoints,
            stage: stage, failedStep: nil, failureMessage: nil,
            resultSeen: false, scoreLogId: nil,
            homePlayerId: nil, awayPlayerId: nil, homePlayers: [], awayPlayers: [], nearSide: nil
        )
    }

    private func court() -> CourtKeypoints {
        let p = [KotlinFloat(float: 0), KotlinFloat(float: 0)]
        return CourtKeypoints(
            topLeft: p, topRight: p, bottomRight: p, bottomLeft: p,
            netLeft: p, netRight: p,
            serviceLineNearLeft: p, serviceLineNearRight: p,
            serviceLineFarLeft: p, serviceLineFarRight: p,
            centerNear: p, centerFar: p,
            markedAtSeconds: nil
        )
    }

    func testAFailedRunWithItsCourtAlreadySavedResumesFromTheFailedStep() {
        XCTAssertEqual(
            analyseAction(for: entry(id: "e1", stage: .failed, keypoints: court())),
            .resume(entryId: "e1")
        )
    }

    func testAFailedRunWithNoCourtMustBeMarkedAgain() {
        XCTAssertEqual(analyseAction(for: entry(id: "e1", stage: .failed)), .markCourt(entryId: "e1"))
    }

    func testAFreshVideoStartsAtCourtMarking() {
        XCTAssertEqual(analyseAction(for: entry(id: "e1")), .markCourt(entryId: "e1"))
    }

    func testResolveRejectsPathsOutsideLocalVideosAndSymlinkEscapes() throws {
        let scratchDocs = FileManager.default.temporaryDirectory
            .appendingPathComponent("resolve-docs-\(UUID().uuidString)", isDirectory: true)
        let storeDir = scratchDocs.appendingPathComponent(LocalVideoFiles.folderName, isDirectory: true)
        let outsideFile = FileManager.default.temporaryDirectory
            .appendingPathComponent("outside-secret-\(UUID().uuidString).mp4")
        try FileManager.default.createDirectory(at: storeDir, withIntermediateDirectories: true)
        try Data("secret".utf8).write(to: outsideFile)
        defer {
            try? FileManager.default.removeItem(at: scratchDocs)
            try? FileManager.default.removeItem(at: outsideFile)
        }

        // Valid entry inside LocalVideos/ resolves cleanly.
        let valid = LocalVideoFiles.resolve(relativePath: "LocalVideos/match.mp4", documents: scratchDocs)
        XCTAssertTrue(valid.path.hasSuffix("/LocalVideos/match.mp4"))
        XCTAssertNotEqual(valid.lastPathComponent, "_invalid_path_")

        // Files directly under Documents/ (outside LocalVideos/), traversals,
        // absolute paths, null bytes, and empty paths must all be rejected.
        for bad in ["secret.txt", "OtherDir/video.mp4", "LocalVideos/../secret.txt", "/etc/passwd", "", "LocalVideos/a\0b.mp4", "LocalVideos"] {
            let resolved = LocalVideoFiles.resolve(relativePath: bad, documents: scratchDocs)
            XCTAssertEqual(resolved.lastPathComponent, "_invalid_path_", "expected rejection for \(bad)")
        }

        // Symlink inside LocalVideos/ pointing outside LocalVideos/ must be rejected.
        let symlink = storeDir.appendingPathComponent("escape.mp4")
        try FileManager.default.createSymbolicLink(at: symlink, withDestinationURL: outsideFile)
        let resolvedSymlink = LocalVideoFiles.resolve(relativePath: "LocalVideos/escape.mp4", documents: scratchDocs)
        XCTAssertEqual(resolvedSymlink.lastPathComponent, "_invalid_path_")
    }

    func testSweepTempVideosRemovesOnlyStaleImportAndPhotosCopies() throws {
        let scratchTemp = FileManager.default.temporaryDirectory
            .appendingPathComponent("sweep-tmp-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: scratchTemp, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: scratchTemp) }

        let staleImport = scratchTemp.appendingPathComponent("import-\(UUID().uuidString).mp4")
        let stalePhotos = scratchTemp.appendingPathComponent("photos-\(UUID().uuidString).mp4")
        let keepOtherMp4 = scratchTemp.appendingPathComponent("other-video.mp4")
        let keepNonMp4 = scratchTemp.appendingPathComponent("import-log.txt")
        for file in [staleImport, stalePhotos, keepOtherMp4, keepNonMp4] {
            try Data([0x01]).write(to: file)
        }

        let removed = LocalVideoFiles.sweepTempVideos(in: scratchTemp)

        XCTAssertEqual(removed, 2)
        XCTAssertFalse(FileManager.default.fileExists(atPath: staleImport.path))
        XCTAssertFalse(FileManager.default.fileExists(atPath: stalePhotos.path))
        XCTAssertTrue(FileManager.default.fileExists(atPath: keepOtherMp4.path))
        XCTAssertTrue(FileManager.default.fileExists(atPath: keepNonMp4.path))
    }
}
