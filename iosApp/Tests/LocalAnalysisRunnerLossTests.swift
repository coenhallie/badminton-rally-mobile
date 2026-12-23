import Shared
import XCTest
@testable import iosApp

/// The ways an on-device run used to be lost: to a later step, or with the app.
/// Android's `LocalAnalysisRunnerLossTest`, without the service iOS does not have.
@MainActor
final class LocalAnalysisRunnerLossTests: XCTestCase {

    private var owner = ""
    private var root: URL!
    private var video: URL!
    private var apps: [RallyApp] = []

    override func setUpWithError() throws {
        owner = "loss-\(UUID().uuidString)"
        AnalysisFiles.setActiveOwner(owner)
        root = try XCTUnwrap(AnalysisFiles.activeDirectory)
        video = FileManager.default.temporaryDirectory.appendingPathComponent("\(owner).mp4")
        try Data([1, 2, 3]).write(to: video)
    }

    override func tearDownWithError() throws {
        for entry in ["m", "first", "second", "done", "failed", "stopped", "signed-out"] {
            rally().deviceRuns.end(ownerId: owner, entryId: entry)
            AnalysisFiles.deleteAll(entryId: entry, reason: .discarded, root: root)
        }
        if root.standardizedFileURL != AnalysisFiles.baseDirectory.standardizedFileURL {
            try? FileManager.default.removeItem(at: root)
        }
        try? FileManager.default.removeItem(at: video)
        apps.forEach { $0.close() }
        apps = []
        AnalysisFiles.resetOwnerScopeForTesting()
    }

    /// The app as it starts: a new graph over the same storage.
    private func rally() -> RallyApp {
        let app = RallyAppIosKt.createRallyApp(
            url: "https://placeholder.invalid", anonKey: "placeholder",
            deleteLocalVideoFile: { _ in }, deleteLocalAnalysis: { _, _ in },
            allowPlaintextFallback: true, debugLog: false
        )
        apps.append(app)
        return app
    }

    private func runner(_ models: FakeModels, cuts: Cuts = Cuts()) -> LocalAnalysisRunner {
        LocalAnalysisRunner(
            ledger: rally().deviceRuns,
            makeEngine: { _, _, isCancelled in FakeEngine(models: models, isCancelled: isCancelled) },
            cutClips: { _, _, _, _, _ in
                if cuts.fail { throw NSError(domain: "t", code: 1, userInfo: [NSLocalizedDescriptionKey: "No space left"]) }
                return []
            }
        )
    }

    private func analyze(_ runner: LocalAnalysisRunner, _ entryId: String = "m") {
        runner.start(entryId: entryId, videoPath: video.path, keypoints: court())
    }

    private func court() -> CourtKeypoints {
        CourtKeypoints(
            topLeft: [100, 100], topRight: [500, 100], bottomRight: [550, 400], bottomLeft: [50, 400],
            netLeft: [75, 250], netRight: [525, 250],
            serviceLineNearLeft: [65, 300], serviceLineNearRight: [535, 300],
            serviceLineFarLeft: [85, 200], serviceLineFarRight: [515, 200],
            centerNear: [300, 400], centerFar: [300, 100],
            markedAtSeconds: 0.1
        )
    }

    private func settle(_ runner: LocalAnalysisRunner, _ entryId: String = "m") async throws -> LocalAnalysisState {
        try await until { runner.state(for: entryId).hasSettled }
        return runner.state(for: entryId)
    }

    private func until(_ line: UInt = #line, _ met: () -> Bool) async throws {
        for _ in 0..<1000 where !met() { try await Task.sleep(nanoseconds: 10_000_000) }
        XCTAssertTrue(met(), "timed out", line: line)
    }

    private var kept: [String] {
        (try? FileManager.default.contentsOfDirectory(atPath: root.appendingPathComponent("checkpoints").path)) ?? []
    }

    func testAFailedClipDoesNotCostTheInference() async throws {
        let models = FakeModels()
        let cuts = Cuts()
        cuts.fail = true
        let runner = runner(models, cuts: cuts)
        analyze(runner)
        guard case .failed("No space left") = try await settle(runner) else {
            return XCTFail("\(runner.state(for: "m"))")
        }
        XCTAssertEqual(kept, ["m.raw"])

        cuts.fail = false
        try await until { !runner.isRunning }
        analyze(runner)
        guard case .done = try await settle(runner) else { return XCTFail("\(runner.state(for: "m"))") }
        XCTAssertEqual(models.inferences, 1)
        XCTAssertEqual(kept, [], "40 MB and more, and nothing left to pick up")
    }

    func testAnUnfinishedRunsInferenceGoesWithItsVideo() throws {
        let dir = try AnalysisFiles.directory("checkpoints", root: root)
        for reason in [LocalVideoRemoval.discarded, .videoOnly] {
            try Data([1]).write(to: dir.appendingPathComponent("m.raw"))
            try Data([1]).write(to: dir.appendingPathComponent("m.raw.tmp"))
            AnalysisFiles.deleteAll(entryId: "m", reason: reason, root: root)
            XCTAssertEqual(kept, [])
        }
    }

    func testStoppingOneRunLeavesTheOtherGoing() async throws {
        let models = FakeModels(waiting: true)
        let runner = runner(models)
        analyze(runner, "first")
        analyze(runner, "second")
        try await until { models.inferences == 2 }

        runner.cancel(entryId: "first")
        XCTAssertEqual(runner.state(for: "first"), .idle)
        XCTAssertNil(runner.deviceRuns["first"])
        XCTAssertTrue(runner.isRunning)

        models.finish()
        guard case .done = try await settle(runner, "second") else { return XCTFail("\(runner.state(for: "second"))") }
        XCTAssertEqual(runner.state(for: "first"), .idle)
        try await until { !runner.isRunning }
    }

    func testAStoppedVideoCanBeStartedAgainAtOnce() async throws {
        let models = FakeModels(waiting: true)
        let runner = runner(models)
        analyze(runner)
        try await until { models.inferences == 1 }
        runner.cancel(entryId: "m")
        XCTAssertFalse(runner.isRunning, "the screen may lock again")

        analyze(runner)
        try await until { models.inferences == 2 }
        // The first run has noticed by now that it was stopped. It is not the
        // one the row is about any more, and must not end it.
        try await Task.sleep(nanoseconds: 100_000_000)
        XCTAssertTrue(runner.isRunning)

        models.finish()
        guard case .done = try await settle(runner) else { return XCTFail("\(runner.state(for: "m"))") }
    }

    func testARunTheAppWasClosedUnderSaysSoAtTheNextStart() async throws {
        let models = FakeModels(waiting: true)
        let closed = runner(models)
        analyze(closed)
        try await until { models.inferences == 1 }

        let reopened = runner(FakeModels())
        reopened.reportInterrupted(entryIds: ["m"])
        XCTAssertEqual(reopened.state(for: "m"), .failed(message: DeviceRunCopy.shared.INTERRUPTED))
        XCTAssertEqual(reopened.deviceRuns["m"]?.kind, .failed)
        closed.cancelAll()
    }

    func testRunsThatEndedAreNotReported() async throws {
        let cuts = Cuts()
        let models = FakeModels()
        let runner = runner(models, cuts: cuts)
        analyze(runner, "done")
        _ = try await settle(runner, "done")
        cuts.fail = true
        analyze(runner, "failed")
        _ = try await settle(runner, "failed")
        models.wait()
        analyze(runner, "stopped")
        try await until { models.inferences == 3 }
        runner.cancel(entryId: "stopped")
        analyze(runner, "signed-out")
        try await until { models.inferences == 4 }
        runner.cancelAll()
        models.finish()

        let reopened = self.runner(FakeModels())
        reopened.reportInterrupted(entryIds: ["done", "failed", "stopped", "signed-out"])
        XCTAssertEqual(reopened.states, [:])
    }
}

private final class Cuts: @unchecked Sendable { var fail = false }

/// What the models do in a test: count, and wait when told to.
private final class FakeModels: @unchecked Sendable {
    private let lock = NSLock()
    private var count = 0
    private var waiting: Bool

    init(waiting: Bool = false) { self.waiting = waiting }

    var inferences: Int { lock.withLock { count } }
    var isWaiting: Bool { lock.withLock { waiting } }
    func begin() { lock.withLock { count += 1 } }
    func wait() { lock.withLock { waiting = true } }
    func finish() { lock.withLock { waiting = false } }

    /// One rally of 4 s in a video of 8 s, so there is a clip to cut.
    static func inference() -> RawInference {
        let header = RawHeader(
            version: RawInferenceCodec.shared.VERSION, fps: 30, totalFrames: 240,
            videoWidth: 640, videoHeight: 480, modelVersion: "test"
        )
        let frames = (0..<240).map { i -> RawFrame in
            var shuttle: RawShuttle?
            if (60...180).contains(i) {
                let x = Float(200 + (i % 60) * 3)
                let y = Float(150 + (i % 30) * 4)
                shuttle = RawShuttle(x: x, y: y, confidence: 1, visible: true)
            }
            return RawFrame(frame: Int32(i), timestamp: Double(i) / 30, shuttle: shuttle, boxes: [], persons: [])
        }
        return RawInference(header: header, frames: frames, camera: nil, contentTimes: nil)
    }
}

private final class FakeEngine: NSObject, LocalInferenceEngine {
    private let models: FakeModels
    private let isCancelled: @Sendable () -> Bool

    init(models: FakeModels, isCancelled: @escaping @Sendable () -> Bool) {
        self.models = models
        self.isCancelled = isCancelled
    }

    func __run(
        videoPath: String, markingTimeS: KotlinDouble?, onProgress: @escaping (KotlinFloat) -> Void,
        completionHandler: @escaping @Sendable (RawInference?, Error?) -> Void
    ) {
        models.begin()
        DispatchQueue.global().async { [models, isCancelled] in
            while models.isWaiting && !isCancelled() { usleep(5_000) }
            if isCancelled() { completionHandler(nil, CancellationError()) }
            else { completionHandler(FakeModels.inference(), nil) }
        }
    }
}
