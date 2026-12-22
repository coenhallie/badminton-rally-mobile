import Shared
import XCTest
@testable import iosApp

/// The runner, driven the way a tap drives it.
///
/// `LocalInferenceEngineTests` covers what the engine produces; this covers what
/// the app does with it - which thread the work happens on, and what a row says
/// while the coach is somewhere else.
@MainActor
final class LocalAnalysisRunnerTests: XCTestCase {

    private var scratch: URL!

    override func setUpWithError() throws {
        try XCTSkipUnless(
            ModelCatalog.canAnalyseOnDevice,
            "no ONNX graphs staged: build with the models exported"
        )
        scratch = URL(fileURLWithPath: NSTemporaryDirectory())
            .appendingPathComponent("LocalAnalysisRunnerTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: scratch, withIntermediateDirectories: true)
    }

    override func tearDownWithError() throws {
        if let scratch { try? FileManager.default.removeItem(at: scratch) }
    }

    /// Short on purpose. This is not a throughput measurement - it is the one
    /// place the whole runner is exercised - and every frame costs a TrackNet, a
    /// detector and a pose pass.
    private func video(frames: Int = 12) throws -> URL {
        let url = scratch.appendingPathComponent("clip.mp4")
        try TestVideo.write(frames: frames, width: 320, height: 180, to: url, test: self)
        return url
    }

    private func court() -> CourtKeypoints {
        func point(_ x: Double, _ y: Double) -> [KotlinFloat] {
            [KotlinFloat(float: Float(x * 320)), KotlinFloat(float: Float(y * 180))]
        }
        return CourtKeypoints(
            topLeft: point(0.2, 0.2), topRight: point(0.8, 0.2),
            bottomRight: point(0.95, 0.9), bottomLeft: point(0.05, 0.9),
            netLeft: point(0.1, 0.55), netRight: point(0.9, 0.55),
            serviceLineNearLeft: point(0.08, 0.75), serviceLineNearRight: point(0.92, 0.75),
            serviceLineFarLeft: point(0.22, 0.3), serviceLineFarRight: point(0.78, 0.3),
            centerNear: point(0.5, 0.9), centerFar: point(0.5, 0.2),
            markedAtSeconds: nil
        )
    }

    /// Polls rather than awaiting a continuation: `start` is fire and forget by
    /// design - an analysis outlives the screen that began it - so there is no
    /// handle to await, and the state map is the only thing it reports through.
    private func wait(
        _ runner: LocalAnalysisRunner, entryId: String, seconds: Double = 180,
        until predicate: (LocalAnalysisState) -> Bool
    ) async throws -> LocalAnalysisState {
        let deadline = Date().addingTimeInterval(seconds)
        while Date() < deadline {
            let state = runner.state(for: entryId)
            if predicate(state) { return state }
            if case .failed(let message) = state { XCTFail("run failed: \(message)") ; return state }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTFail("timed out in \(runner.state(for: entryId))")
        return runner.state(for: entryId)
    }

    func testTheRunDoesNotHappenOnTheMainThread() async throws {
        // A method of a `@MainActor` class is main-actor isolated unless it says
        // otherwise, and `analyse` did not: the track write, the skeleton write
        // and above all ClipCutter - which re-encodes every rally and blocks its
        // thread for as long as that takes - all ran on the main thread, and the
        // app was frozen for the length of the cut.
        //
        // `log` is the probe because `analyse` calls it directly, outside the
        // MainActor.run hops it uses for state.
        let threads = Threads()
        let runner = LocalAnalysisRunner { line in threads.record(line) }
        let url = try video()

        runner.start(entryId: "e1", videoPath: url.path, keypoints: court())
        let state = try await wait(runner, entryId: "e1") {
            if case .done = $0 { return true } else { return false }
        }

        guard case .done = state else { return }
        XCTAssertFalse(
            threads.sawMainThread,
            "the analysis logged from the main thread, so its file and encoder work is there too"
        )
        XCTAssertTrue(threads.sawAnything, "no log line: the probe checked nothing")
    }

    func testLeavingTheAppPausesTheRowAndComingBackUndoesIt() async throws {
        // The one divergence from Android this port carries: no foreground
        // service, so a run in the background gets no CPU. What it must NOT do
        // is throw the run away - the system freezes the process and thaws it,
        // and the pass carries on from the frame it was on.
        let runner = LocalAnalysisRunner()
        let url = try video()

        runner.start(entryId: "e1", videoPath: url.path, keypoints: court())
        _ = try await wait(runner, entryId: "e1") {
            if case .analysing = $0 { return true } else { return false }
        }

        runner.suspendForBackground()
        guard case .paused = runner.state(for: "e1") else {
            return XCTFail("backgrounding left the row saying \(runner.state(for: "e1"))")
        }
        // Still in flight, so a row cannot offer an "Analyze" button over it.
        XCTAssertTrue(isDeviceRunInFlight(runner.state(for: "e1")))

        runner.resumeFromBackground()
        // Back to the state it interrupted, not to a guessed one: a run frozen
        // while cutting clips has to come back cutting clips.
        guard case .analysing = runner.state(for: "e1") else {
            return XCTFail("coming back left the row saying \(runner.state(for: "e1"))")
        }

        // And the run itself was never cancelled by any of that.
        let state = try await wait(runner, entryId: "e1") {
            if case .done = $0 { return true } else { return false }
        }
        guard case .done(let done) = state else { return XCTFail("run did not finish") }
        XCTAssertEqual(done.totalFrames, 12)
    }
}

/// Which threads the runner logged from.
///
/// A class rather than a captured local, because the closure is `@Sendable` and
/// is called from whatever thread the run is on.
private final class Threads: @unchecked Sendable {
    private let lock = NSLock()
    private var main = false
    private var any = false

    func record(_ line: String) {
        let isMain = Thread.isMainThread
        lock.lock()
        any = true
        main = main || isMain
        lock.unlock()
    }

    var sawMainThread: Bool { lock.lock(); defer { lock.unlock() }; return main }
    var sawAnything: Bool { lock.lock(); defer { lock.unlock() }; return any }
}

/// Model-independent runner hardening tests (always executed even when
/// `ONNX_MODELS_OPTIONAL=YES`).
@MainActor
final class LocalAnalysisRunnerHardeningTests: XCTestCase {

    override func tearDown() {
        AnalysisFiles.resetOwnerScopeForTesting()
        super.tearDown()
    }

    private func sampleKeypoints() -> CourtKeypoints {
        CourtKeypoints(
            topLeft: [0, 0], topRight: [1, 0], bottomRight: [1, 1], bottomLeft: [0, 1],
            netLeft: [0, 0.5], netRight: [1, 0.5],
            serviceLineNearLeft: [0, 0.7], serviceLineNearRight: [1, 0.7],
            serviceLineFarLeft: [0, 0.3], serviceLineFarRight: [1, 0.3],
            centerNear: [0.5, 0.7], centerFar: [0.5, 0.3],
            markedAtSeconds: nil
        )
    }

    func testSignedOutStartFailsClosed() {
        AnalysisFiles.setActiveOwner(nil)
        let runner = LocalAnalysisRunner()
        runner.start(entryId: "signed-out-run", videoPath: "/nonexistent.mp4", keypoints: sampleKeypoints())

        guard case .failed(let message) = runner.state(for: "signed-out-run") else {
            return XCTFail("expected .failed when signed out, got \(runner.state(for: "signed-out-run"))")
        }
        XCTAssertEqual(message, AnalysisFiles.Failure.signedOut.localizedDescription)
        XCTAssertFalse(runner.isRunning)
    }

    func testCancelAllClearsStatesSettledRunsAndDeviceRuns() {
        AnalysisFiles.setActiveOwner(nil)
        let runner = LocalAnalysisRunner()
        runner.start(entryId: "entry-cancel-1", videoPath: "/nonexistent.mp4", keypoints: sampleKeypoints())
        XCTAssertTrue(runner.settledRuns.contains("entry-cancel-1"))
        XCTAssertNotNil(runner.deviceRuns["entry-cancel-1"])

        runner.cancelAll()

        XCTAssertTrue(runner.states.isEmpty)
        XCTAssertTrue(runner.settledRuns.isEmpty)
        XCTAssertTrue(runner.deviceRuns.isEmpty)
        XCTAssertFalse(runner.isRunning)
        XCTAssertEqual(runner.state(for: "entry-cancel-1"), .idle)
    }

    func testSaveCloudAnalysisWithExplicitOwnerWritesToOwnersRootEvenWhenSignedOut() throws {
        // Simulates the cold-start race (X-H4): AnalysisFiles is still signed out,
        // yet AnalyzeCoordinator delivers a verified ownerId for cloud pose storage.
        AnalysisFiles.setActiveOwner(nil)
        let ownerId = "owner-\(UUID().uuidString)"
        let entryId = "cloud-entry-\(UUID().uuidString)"
        guard let ownerRoot = AnalysisFiles.accountRoot(ownerId: ownerId) else {
            return XCTFail("could not resolve account root for \(ownerId)")
        }
        defer {
            AnalysisFiles.deleteAll(entryId: entryId, reason: .discarded, root: ownerRoot)
            if ownerRoot.standardizedFileURL != AnalysisFiles.baseDirectory.standardizedFileURL {
                try? FileManager.default.removeItem(at: ownerRoot)
            }
        }

        let sample = PlayerSample(frame: 1, courtPosition: Point(x: 2.0, y: 4.0))
        let track = PlayerTrack(samples: [sample], framesWithPose: 1, rejections: [:])
        let selection = PlayerSelection(side: .near, track: track, poses: [])
        let outcome = CloudPoseOutcome(
            replayData: nil,
            selections: [selection],
            fps: 30.0,
            videoWidth: 1920,
            videoHeight: 1080,
            marks: sampleKeypoints().toAnalysis()
        )

        let runner = LocalAnalysisRunner()
        // Without explicit owner while signed out: must fail closed.
        XCTAssertFalse(runner.saveCloudAnalysis(entryId: entryId, outcome: outcome))

        // With explicit ownerId: writes directly into ownerRoot even while activeDirectory is nil.
        XCTAssertTrue(runner.saveCloudAnalysis(ownerId: ownerId, entryId: entryId, outcome: outcome))
        XCTAssertTrue(PlayerTrackStore(root: ownerRoot).has(entryId: entryId, source: .cloud))
    }

    func testMeasuredThroughputRecordingMatchesAndroidBaseShareParity() {
        let keys = [
            "throughput.base.ms",
            "throughput.pose.ms",
            "throughput.cut.ms",
            "throughput.measured",
        ]
        let defaults = UserDefaults.standard
        let snapshot = Dictionary(uniqueKeysWithValues: keys.map { ($0, defaults.object(forKey: $0)) })
        for key in keys { defaults.removeObject(forKey: key) }
        defer {
            for (key, value) in snapshot {
                if let value { defaults.set(value, forKey: key) } else { defaults.removeObject(forKey: key) }
            }
        }

        let rally = RallyAppIosKt.createRallyApp(
            url: "https://test.supabase.co",
            anonKey: "test-anon-key",
            deleteLocalVideoFile: { _ in },
            deleteLocalAnalysis: { _, _ in },
            allowPlaintextFallback: true,
            debugLog: false
        )
        defer { rally.close() }
        let repo = rally.deviceThroughput
        XCTAssertFalse(repo.throughput.value.measured)

        // Zero frames must not record.
        LocalAnalysisRunner.recordMeasuredThroughput(into: repo, inferenceMs: 1000, totalFrames: 0, wantsPose: true)
        XCTAssertFalse(repo.throughput.value.measured)

        // First pose run replaces seed outright with BASE_SHARE = 0.51 split.
        LocalAnalysisRunner.recordMeasuredThroughput(into: repo, inferenceMs: 1000, totalFrames: 10, wantsPose: true)
        XCTAssertTrue(repo.throughput.value.measured)
        XCTAssertEqual(repo.throughput.value.baseMsPerFrame, 51.0, accuracy: 1e-6)
        XCTAssertEqual(repo.throughput.value.poseMsPerFrame, 49.0, accuracy: 1e-6)

        // Subsequent rally-only run blends baseMsPerFrame (weight 0.4) and preserves poseMsPerFrame.
        LocalAnalysisRunner.recordMeasuredThroughput(into: repo, inferenceMs: 2000, totalFrames: 10, wantsPose: false)
        XCTAssertEqual(repo.throughput.value.baseMsPerFrame, 51.0 * 0.6 + 200.0 * 0.4, accuracy: 1e-6)
        XCTAssertEqual(repo.throughput.value.poseMsPerFrame, 49.0, accuracy: 1e-6)
    }

    func testNoSuchVideoFailureOmitsFullContainerPath() {
        let secretPath = "/var/mobile/Containers/Data/Application/12345678-SECRET/Documents/LocalVideos/match-42.mp4"
        let message = IosLocalInferenceEngine.Failure.noSuchVideo(secretPath).localizedDescription
        XCTAssertTrue(message.contains("match-42.mp4"))
        XCTAssertFalse(message.contains("Containers"))
        XCTAssertFalse(message.contains("12345678-SECRET"))
    }

    func testClearStatesBeforeGenerationPreservesNewerAccountRunAndClearsOlderRun() {
        let runner = LocalAnalysisRunner()
        let ownerA = "clear-gen-a-\(UUID().uuidString)"
        let ownerB = "clear-gen-b-\(UUID().uuidString)"
        var createdRoots: [URL] = []
        defer {
            runner.cancelAll()
            for root in createdRoots where root.standardizedFileURL != AnalysisFiles.baseDirectory.standardizedFileURL {
                try? FileManager.default.removeItem(at: root)
            }
        }

        // Account A starts an entry at generation 0.
        AnalysisFiles.setActiveOwner(ownerA)
        if let rootA = AnalysisFiles.activeDirectory { createdRoots.append(rootA) }
        runner.start(entryId: "entry-account-a", videoPath: "/nonexistent-a.mp4", keypoints: sampleKeypoints())
        XCTAssertNotEqual(runner.state(for: "entry-account-a"), .idle)

        // Account switch synchronously invalidates generation 0 -> returns generation G (1),
        // before the main-actor cleanup runs.
        let gen = runner.invalidateInFlightRuns()

        // Account B starts a new entry at generation G before Account A's async cleanup executes.
        AnalysisFiles.setActiveOwner(ownerB)
        if let rootB = AnalysisFiles.activeDirectory { createdRoots.append(rootB) }
        runner.start(entryId: "entry-account-b", videoPath: "/nonexistent-b.mp4", keypoints: sampleKeypoints())
        let accountBStateBeforeCleanup = runner.state(for: "entry-account-b")
        XCTAssertNotEqual(accountBStateBeforeCleanup, .idle)

        // Account A's delayed main-actor cleanup runs for generation G.
        runner.clearStatesBefore(generation: gen)

        // Account A's entry (< G) must be cleared from every collection.
        XCTAssertEqual(runner.state(for: "entry-account-a"), .idle)
        XCTAssertNil(runner.states["entry-account-a"])
        XCTAssertFalse(runner.settledRuns.contains("entry-account-a"))
        XCTAssertNil(runner.deviceRuns["entry-account-a"])

        // Account B's entry (>= G) must survive completely untouched.
        XCTAssertEqual(runner.state(for: "entry-account-b"), accountBStateBeforeCleanup)
        XCTAssertNotNil(runner.states["entry-account-b"])
        if accountBStateBeforeCleanup.hasSettled {
            XCTAssertTrue(runner.settledRuns.contains("entry-account-b"))
        } else {
            XCTAssertTrue(runner.isRunning)
        }
        XCTAssertNotNil(runner.deviceRuns["entry-account-b"])

        // A later cleanup at generation > G clears Account B's entry too.
        let nextGen = runner.invalidateInFlightRuns()
        runner.clearStatesBefore(generation: nextGen)
        XCTAssertEqual(runner.state(for: "entry-account-b"), .idle)
        XCTAssertNil(runner.states["entry-account-b"])
        XCTAssertFalse(runner.settledRuns.contains("entry-account-b"))
        XCTAssertNil(runner.deviceRuns["entry-account-b"])
        XCTAssertFalse(runner.isRunning)
    }
}
