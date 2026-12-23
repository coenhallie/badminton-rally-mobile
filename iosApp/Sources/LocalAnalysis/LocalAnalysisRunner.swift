import Foundation
import os
import Shared
import SwiftUI

/// Where a local analysis has got to, per video. Port of Android's
/// `LocalAnalysisState`, plus one case Android has no need of - see `.paused`.
enum LocalAnalysisState: Equatable {
    case idle
    case preparing(message: String)
    case analysing(fraction: Float)
    case cutting(done: Int, total: Int)
    case done(Done)
    case failed(message: String)

    /// A run that is not progressing, because the app is in the background.
    ///
    /// iOS has no foreground service and no wake lock. `beginBackgroundTask`
    /// buys seconds, and `BGProcessingTaskRequest` runs when the system chooses,
    /// typically overnight on charge - neither can carry an analysis that costs
    /// minutes and was started by a button press. The honest options were to run
    /// only in the foreground or to promise background analysis and deliver a
    /// run that dies silently at 4%.
    ///
    /// So the run SAYS it has stopped, and it is NOT cancelled. The system
    /// freezes the process seconds after it goes to the background and thaws it
    /// on return, so the pass resumes on the frame it was on; cancelling would
    /// throw away minutes of work the OS was about to hand back intact. This
    /// state is what a row shows in the meantime, and `resumeFromBackground`
    /// clears it.
    ///
    /// What is genuinely lost is a run the system kills while suspended, which
    /// takes with it everything not yet on disk. The track and the skeleton are
    /// written before clip cutting - minutes of work - so a kill during THAT
    /// step keeps them, and what the models found is kept from the moment they
    /// are done (`RawCheckpoint`). A kill while they are still at it keeps
    /// nothing, and the next start of the app says so (`reportInterrupted`).
    ///
    /// Carries the state it interrupted rather than a bare fraction, because a
    /// run can be frozen while preparing or while cutting clips too, and
    /// neither of those has a fraction to carry. `resumeFromBackground` puts
    /// exactly that state back.
    indirect case paused(LocalAnalysisState)

    /// How far a run had got when it was paused, if it was paused during the
    /// analysis. Nil while preparing and while cutting, neither of which
    /// reports one.
    var pausedFraction: Float? {
        if case .paused(.analysing(let fraction)) = self { return fraction }
        return nil
    }

    /// Whether the run has stopped, whichever way it stopped.
    ///
    /// Both outcomes, not `.done` alone: the track is written before the clips
    /// are cut, so a run that failed in the cut still left one behind and the
    /// screens that read it can still open it.
    ///
    /// A paused run has not stopped. `.paused` carries the state it interrupted
    /// and none of the states it can interrupt is an outcome.
    var hasSettled: Bool {
        switch self {
        case .done, .failed: return true
        case .idle, .preparing, .analysing, .cutting, .paused: return false
        }
    }

    struct Done: Equatable {
        let rallies: Int
        let shuttleVisible: Int
        let totalFrames: Int
        let clips: [PlayerTrackStore.Clip]
        let elapsedSeconds: Double
        /// Empty unless a metric that needs pose was asked for.
        let playerTrack: PlayerTrack
        let fps: Double
        /// Whether this run stored a skeleton. Carried because the track can
        /// be empty while the skeleton is not (the poses were found but the
        /// near/far gate kept no player), and that is still a result.
        let skeletonSaved: Bool
        var farTrack: PlayerTrack? = nil

        /// Whether the run left anything to show: a cut rally, a track or a
        /// skeleton. A clips-only run on a video with no rally in it finishes
        /// with none, and must not be announced as analyzed over a row that
        /// still says "Not analyzed". Decided from the run's own outcome, not
        /// from the match list, which can lag a run. Mirrors androidApp's
        /// `LocalAnalysisState.Done.foundSomething`.
        var foundSomething: Bool {
            !clips.isEmpty || !playerTrack.samples.isEmpty || farTrack?.samples.isEmpty == false || skeletonSaved
        }

        static func == (lhs: Done, rhs: Done) -> Bool {
            lhs.rallies == rhs.rallies && lhs.totalFrames == rhs.totalFrames
                && lhs.clips == rhs.clips && lhs.fps == rhs.fps
                && lhs.skeletonSaved == rhs.skeletonSaved && lhs.farTrack == rhs.farTrack
        }
    }
}

/// Whether an on-device run is currently working on this video.
///
/// Port of Android's `isDeviceRunInFlight`, and it exists for the same reason:
/// a device run never moves `LocalVideoEntry.stage`, so the stage-based rules in
/// shared (`isAnalysisRunning` and friends) cannot see one. Any screen offering
/// an "Analyze" button has to ask this as well, or it leaves a live-looking
/// button over a run already in progress - pressing it walks the coach through
/// marking the court again and then `start` returns immediately, because the
/// entry is already running. Android shipped that: twelve taps, no effect, no
/// explanation.
///
/// An exhaustive switch rather than a set membership test, so adding a state
/// fails to compile here rather than quietly defaulting to "not running".
func isDeviceRunInFlight(_ state: LocalAnalysisState) -> Bool {
    switch state {
    case .preparing, .analysing, .cutting, .paused:
        // `.paused` counts, because nothing was cancelled. A row that treated it
        // as finished would offer a live button over a pass that is still there,
        // `start` would refuse it on its own guard, and the coach would get
        // exactly the Android defect this function exists to prevent.
        return true
    // Outcomes, not work. `.idle` covers both "never started" and "finished and
    // forgotten after a termination".
    case .failed, .done, .idle:
        return false
    }
}

/// This state as the shared code's own model of a run, or nil when nothing is
/// happening.
///
/// The one reduction from the device pipeline's state to `DeviceWork`, so the
/// chrome indicator and a list row cannot disagree about what a run is doing or
/// what it is called - shared `deviceWorkLabel` turns one into words.
///
/// `.cutting` reports no fraction on purpose: its done/total counts clips, not
/// frames, so rendering it as the analysis percentage would show the bar
/// restarting near the end of a run.
func toDeviceWork(entryId: String, state: LocalAnalysisState) -> DeviceWork? {
    switch state {
    case .idle, .done:
        return nil
    case .preparing:
        return DeviceWork(entryId: entryId, phase: .preparing, fraction: nil, failed: false)
    case .analysing(let fraction):
        return DeviceWork(entryId: entryId, phase: .analysing, fraction: KotlinFloat(float: fraction), failed: false)
    case .cutting:
        return DeviceWork(entryId: entryId, phase: .cutting, fraction: nil, failed: false)
    case .failed:
        return DeviceWork(entryId: entryId, phase: .analysing, fraction: nil, failed: true)
    // Nothing to light. The indicator is only on screen while the app is
    // active, and `.paused` is cleared on the way back to active, so all this
    // could do is contradict the row - which says the run has stopped - for the
    // one frame before it goes.
    case .paused:
        return nil
    }
}

/// Runs the on-device pipeline for one video and keeps its progress.
///
/// Port of Android's `LocalAnalysisRunner`. Held by the app rather than by a
/// view, because an analysis outlives the screen that starts it and navigating
/// away must not cancel it.
///
/// Deliberately not merged into `AnalyzeCoordinator`. That drives the cloud
/// path, and the whole point of running both is that they stay separable enough
/// to compare.
@Observable @MainActor
final class LocalAnalysisRunner {

    private(set) var states: [String: LocalAnalysisState] = [:]

    /// Which runs have stopped. Observe this, not `states`, to learn that one
    /// has.
    ///
    /// `@Observable` tracks a property, not a key: reading `states` at all -
    /// `state(for:)` included - subscribes the reader to every write to the
    /// dictionary, and a run in flight writes one per analysed frame. A screen
    /// that only wants to re-read the disk when a run finishes was redrawing
    /// itself, and its panels with it, at the rate of the progress bar. This set
    /// changes twice per run.
    private(set) var settledRuns: Set<String> = []

    /// The one place `states` changes.
    ///
    /// Every write goes through here so `settledRuns` is derived rather than
    /// kept by hand: a dozen assignment sites and a second collection to
    /// remember at each of them is a drift waiting to happen.
    private func set(_ state: LocalAnalysisState?, for entryId: String) {
        states[entryId] = state
        if state?.hasSettled == true {
            settledRuns.insert(entryId)
        } else {
            settledRuns.remove(entryId)
        }
        // Written only when the reduction moves, never per frame: an analysing
        // run is RUNNING/ANALYSING at 3% and at 97%, and the match list
        // rebuilds itself on every change to this map.
        let run = state.flatMap(LocalVideoStatus.deviceRun(for:))
        if deviceRuns[entryId] != run {
            deviceRuns[entryId] = run
        }
        if state == nil && !running.contains(entryId) {
            entryGenerations.removeValue(forKey: entryId)
        }
    }

    /// Every run as the shared match list sees it, keyed by entry id. Derived
    /// in `set(_:for:)` like `settledRuns`, and for the same reason: a list
    /// observing `states` would redraw at the rate of the progress bar, and
    /// this changes a handful of times per run.
    private(set) var deviceRuns: [String: DeviceRun] = [:]

    // `nonisolated`, because `analyse` is: both stores are stateless value
    // types over the file system, and the run reaches them from the queue it
    // works on rather than from the main one.
    private nonisolated let tracks = PlayerTrackStore()
    private nonisolated let skeletons = SkeletonStore()
    private nonisolated let log: @Sendable (String) -> Void
    private nonisolated let throughput: DeviceThroughputRepository?

    /// Share of a pose-enabled decode+inference pass attributed to base work,
    /// matching Android's `LocalAnalysisRunner.BASE_SHARE`.
    nonisolated static let baseThroughputShare = 0.51

    /// One run of one video, and whether it was stopped.
    private final class CancellationFlag: @unchecked Sendable {
        /// The account it is for. Nil when there are no accounts, in tests.
        let owner: String?
        init(owner: String?) { self.owner = owner }

        private let state = OSAllocatedUnfairLock<Bool>(initialState: false)
        var isCancelled: Bool { state.withLock { $0 } }
        func cancel() { state.withLock { $0 = true } }
    }

    private struct RunBookkeeping {
        var generation: UInt64 = 0
        var activeTasks: [String: Task<Void, Never>] = [:]
        var cancelFlags: [String: CancellationFlag] = [:]
    }

    private nonisolated let runLock = OSAllocatedUnfairLock<RunBookkeeping>(initialState: RunBookkeeping())

    /// Which analyses are in flight.
    ///
    /// Tracked apart from `states` because the state is what the UI reads and it
    /// moves through preparing, analysing and cutting; "is anything running" is
    /// a different question, and the idle timer's lifetime depends on getting it
    /// right rather than on matching a particular state.
    private var running: Set<String> = []

    /// Generation at which each entry's state was started on the main actor.
    /// Used by `clearStatesBefore(generation:)` so an account-clear cleanup
    /// queued for generation `G` drops older entries (`< G`) without clobbering
    /// runs already started by a newly signed-in account at `>= G`.
    private var entryGenerations: [String: UInt64] = [:]

    /// Whether the app is in the background, and so whether a run in flight is
    /// getting any CPU.
    ///
    /// Presentational only. There is nothing here to cancel: the pass is a
    /// synchronous loop over a decoder on a dispatch queue, and the system
    /// freezes and thaws it with the rest of the process. This flag decides
    /// which of two words a row uses for the same live run.
    private var isBackgrounded = false

    typealias MakeEngine = @Sendable (
        _ wantsPose: Bool, _ marks: AnalysisCourtKeypoints, _ isCancelled: @escaping @Sendable () -> Bool
    ) -> LocalInferenceEngine
    typealias CutClips = @Sendable (
        _ source: URL, _ windows: [ClipWindow], _ stage: URL,
        _ onProgress: @escaping @Sendable (Int) -> Void, _ isCancelled: @escaping @Sendable () -> Bool
    ) async throws -> [PlayerTrackStore.Clip]

    /// Which runs are going, for the next start of the app.
    private nonisolated let ledger: DeviceRunLedger?
    /// Nil: this build's own models, if it has them.
    private nonisolated let makeEngine: MakeEngine?
    private nonisolated let cutClips: CutClips

    /// `makeEngine` and `cutClips` are for tests: the first needs models and
    /// minutes, the second a full phone to fail.
    init(
        log: @escaping @Sendable (String) -> Void = { _ in },
        throughput: DeviceThroughputRepository? = nil,
        ledger: DeviceRunLedger? = nil,
        makeEngine: MakeEngine? = nil,
        cutClips: @escaping CutClips = { source, windows, stage, onProgress, isCancelled in
            try await ClipCutter().cut(
                source: source, windows: windows, into: stage, onProgress: onProgress, isCancelled: isCancelled
            )
        }
    ) {
        self.log = log
        self.throughput = throughput
        self.ledger = ledger
        self.makeEngine = makeEngine
        self.cutClips = cutClips
    }

    /// The sink the app hands its runners: the system log, under this app's
    /// bundle id and the category Android's logcat tag uses.
    ///
    /// Without it the engine's and the coordinator's lines went nowhere, and
    /// the one that says how the camera tracking went ("camera: N samples
    /// followed, M dropped") is the only way to tell a run that followed the
    /// camera from one that fell back to the fixed marks. Debug builds log
    /// publicly so `log show` prints them; Release builds use default OSLog
    /// redaction. Tests keep the silent default.
    nonisolated static let systemLog: @Sendable (String) -> Void = { line in
        #if DEBUG
        logger.notice("\(line, privacy: .public)")
        #else
        logger.notice("\(line)")
        #endif
    }

    private nonisolated static let logger = Logger(subsystem: "com.badmintontracker.ios", category: "LocalAnalysis")

    func state(for entryId: String) -> LocalAnalysisState { states[entryId] ?? .idle }

    /// Every run the chrome indicator should show.
    var deviceWork: [DeviceWork] {
        states.compactMap { toDeviceWork(entryId: $0.key, state: $0.value) }
    }

    /// Whether anything is running.
    ///
    /// Read by `RootView`, which owns `isIdleTimerDisabled` for the whole app.
    /// Not set here: an upload already drives that same global flag, and two
    /// writers means whichever finishes first turns the screen lock back on
    /// under the other one - which for a 20-minute analysis is the run dying.
    var isRunning: Bool { !running.isEmpty }

    // MARK: - Stored results

    // All `nonisolated`: every one of these reads a file through a stateless
    // store and touches nothing this actor owns, and the skeleton panel measures
    // 6,000 poses off the main thread before it can draw anything. Isolating
    // them would put that parse and that pass back on the main actor, which is
    // the defect `analyse` was already fixed for once.

    /// The track to draw for this entry: the cloud's if there is one, else
    /// this phone's.
    ///
    /// Cloud wins, and silently. It comes from a large model on a GPU and
    /// carries both players, so it is strictly the better track; a picker
    /// between the two would be a third selector on a screen that already has
    /// panel tabs and a player toggle. Matches Android's `storedTrack`.
    nonisolated func storedTrack(entryId: String) -> PlayerTrackStore.Stored? {
        tracks.load(entryId: entryId, source: .cloud) ?? tracks.load(entryId: entryId, source: .local)
    }

    /// Whether `storedTrack` has anything to return, without loading it. For a
    /// list deciding what each of its rows can do.
    nonisolated func hasStoredTrack(entryId: String) -> Bool {
        tracks.has(entryId: entryId, source: .cloud) || tracks.has(entryId: entryId, source: .local)
    }

    /// The clips from an earlier run, for the same reason.
    nonisolated func storedClips(entryId: String) -> [PlayerTrackStore.Clip] { tracks.loadClips(entryId: entryId) }

    /// The cloud's skeleton if there is one, else this phone's. See `storedTrack`.
    nonisolated func storedSkeleton(entryId: String, source: TrackSource? = nil) -> SkeletonStore.Stored? {
        if let source { return skeletons.load(entryId: entryId, source: source) }
        return skeletons.load(entryId: entryId, source: .cloud) ?? skeletons.load(entryId: entryId, source: .local)
    }

    /// Header-only, for a screen deciding whether it has a second renderer to
    /// offer.
    nonisolated func hasStoredSkeleton(entryId: String) -> Bool {
        skeletons.has(entryId: entryId, source: .cloud) || skeletons.has(entryId: entryId, source: .local)
    }

    /// Store what a cloud analysis produced for an explicit `ownerId`, writing
    /// directly to that owner's account root regardless of cold-start or
    /// concurrent `AnalysisFiles.activeDirectory` transitions.
    nonisolated func saveCloudAnalysis(ownerId: String, entryId: String, outcome: CloudPoseOutcome) -> Bool {
        guard let root = AnalysisFiles.accountRoot(baseDir: AnalysisFiles.baseDirectory, ownerId: ownerId) else {
            return false
        }
        return saveCloudAnalysis(root: root, entryId: entryId, outcome: outcome)
    }

    /// Store what a cloud analysis produced for this entry under the current
    /// active analysis directory.
    ///
    /// Writes into the cloud subtree, which is what keeps `skeletonAction` -
    /// "a completed run is the new truth for its entry" - from being able to
    /// delete it on the next rally-only device run. Android's
    /// `saveCloudAnalysis`, field for field.
    nonisolated func saveCloudAnalysis(entryId: String, outcome: CloudPoseOutcome) -> Bool {
        guard let root = AnalysisFiles.activeDirectory else { return false }
        return saveCloudAnalysis(root: root, entryId: entryId, outcome: outcome)
    }

    private nonisolated func saveCloudAnalysis(root: URL, entryId: String, outcome: CloudPoseOutcome) -> Bool {
        guard outcome.selections.contains(where: { !$0.track.samples.isEmpty }) else { return false }
        let pinnedTracks = PlayerTrackStore(root: root)
        let pinnedSkeletons = SkeletonStore(root: root)
        do {
            // The track makes this analysis discoverable. Publish it last.
            try pinnedSkeletons.saveAll(
                entryId: entryId, source: .cloud,
                selections: outcome.selections, fps: outcome.fps,
                videoWidth: Int(outcome.videoWidth), videoHeight: Int(outcome.videoHeight),
                marks: outcome.marks
            )
            try pinnedTracks.saveAll(
                entryId: entryId, source: .cloud,
                selections: outcome.selections, fps: outcome.fps, replayData: outcome.replayData
            )
            return pinnedTracks.load(entryId: entryId, source: .cloud) != nil
        } catch {
            return false
        }
    }

    /// Every entry with a track this app can draw.
    ///
    /// The list asks once for the whole list rather than once per row, matching
    /// Android's `storedTrackIds`: `has` is a small read, and a list of forty
    /// matches is forty of them on every recomposition otherwise.
    ///
    /// Asks `hasStoredTrack` rather than the store. The store's `has` defaults
    /// to the local subtree, and a cloud run writes only to the cloud one, so
    /// asking it directly made every finished cloud analysis read as never
    /// analysed on the list while the detail screen could open it. One rule,
    /// in one place, is what keeps the two screens from disagreeing again.
    nonisolated func storedTrackIds(among entryIds: [String]) -> Set<String> {
        Set(entryIds.filter { hasStoredTrack(entryId: $0) })
    }

    /// Every id with a skeleton this app can draw, on the same footing as
    /// `storedTrackIds`: one header check per id, asked once for the list.
    nonisolated func storedSkeletonIds(among entryIds: [String]) -> Set<String> {
        Set(entryIds.filter { hasStoredSkeleton(entryId: $0) })
    }

    /// How many clips each entry has, for the rows that offer to play them.
    ///
    /// Asked for the whole list at once, for the same reason `storedTrackIds`
    /// is: androidApp asks `storedClips(id).size` per row, which parses an
    /// index - or lists a directory - once per row on every recomposition.
    /// Entries with none are absent rather than zero, so a caller reads
    /// "nothing to offer" as nil.
    nonisolated func storedClipCounts(among entryIds: [String]) -> [String: Int] {
        var counts: [String: Int] = [:]
        for id in entryIds {
            let count = tracks.loadClips(entryId: id).count
            if count > 0 { counts[id] = count }
        }
        return counts
    }

    /// The file the analysis actually decoded, if it is still there.
    ///
    /// A skeleton is indexed by the frames of THIS file, so a renderer that took
    /// the video from anywhere else would be drawing joints over frames they
    /// were not measured on. On iOS that reduces to the entry's own copy:
    /// importing moves the file into this app's container (`LocalVideoFiles`),
    /// so there is no second copy and no revocable grant - which is what
    /// androidApp's version of this has to reckon with and this one does not.
    /// Nil once the file is gone, in which case the skeleton has no video to sit
    /// on and the panel says so.
    nonisolated func analysedSource(relativePath: String) -> URL? {
        let url = LocalVideoFiles.resolve(relativePath: relativePath)
        return FileManager.default.isReadableFile(atPath: url.path) ? url : nil
    }

    // MARK: - Running

    /// Records measured inference throughput matching Android's `BASE_SHARE = 0.51`.
    nonisolated static func recordMeasuredThroughput(
        into throughput: DeviceThroughputRepository?,
        inferenceMs: Double,
        totalFrames: Int,
        wantsPose: Bool
    ) {
        guard let throughput, totalFrames > 0, inferenceMs.isFinite, inferenceMs > 0 else { return }
        let perFrame = inferenceMs / Double(totalFrames)
        throughput.record(
            baseMsPerFrame: wantsPose ? perFrame * baseThroughputShare : perFrame,
            poseMsPerFrame: wantsPose ? KotlinDouble(value: perFrame * (1.0 - baseThroughputShare)) : nil,
            cutMsPerClipSecond: nil
        )
    }

    func start(
        entryId: String,
        videoPath: String,
        keypoints: CourtKeypoints,
        metrics: Set<AnalysisMetric> = [.rallyClips]
    ) {
        let currentGen = runLock.withLock { $0.generation }
        guard AnalysisFiles.isValidEntryId(entryId) else {
            entryGenerations[entryId] = currentGen
            set(.failed(message: AnalysisFiles.Failure.invalidEntryId(entryId).localizedDescription), for: entryId)
            return
        }
        if running.contains(entryId), (entryGenerations[entryId] ?? 0) < currentGen {
            running.remove(entryId)
        }
        guard !running.contains(entryId) else { return }
        let runScope = AnalysisFiles.currentScope
        guard let runRoot = AnalysisFiles.activeDirectory else {
            entryGenerations[entryId] = currentGen
            set(.failed(message: AnalysisFiles.Failure.signedOut.localizedDescription), for: entryId)
            return
        }
        guard makeEngine != nil || ModelCatalog.canAnalyseOnDevice else {
            entryGenerations[entryId] = currentGen
            set(.failed(message: IosLocalInferenceEngine.Failure.noModels.localizedDescription), for: entryId)
            return
        }
        let cancelFlag = CancellationFlag(owner: Self.owner(of: runScope))
        ledger?.begin(ownerId: cancelFlag.owner, entryId: entryId)
        let runGeneration: UInt64 = runLock.withLock { state in
            state.cancelFlags[entryId] = cancelFlag
            return state.generation
        }
        entryGenerations[entryId] = runGeneration
        running.insert(entryId)
        set(.preparing(message: "Preparing video"), for: entryId)

        let wantsPose = metrics.contains { $0.needsPose }
        let isRunValid: @Sendable () -> Bool = { [weak self] in
            guard let self, !cancelFlag.isCancelled, !Task.isCancelled else { return false }
            let genMatches = self.runLock.withLock { $0.generation == runGeneration }
            guard genMatches else { return false }
            return AnalysisFiles.currentScope == runScope && AnalysisFiles.activeDirectory == runRoot
        }

        let task = Task.detached(priority: .userInitiated) { [weak self] in
            guard let self else { return }
            let started = Date()
            do {
                try await self.analyse(
                    entryId: entryId, videoPath: videoPath, keypoints: keypoints,
                    metrics: metrics, wantsPose: wantsPose, started: started,
                    runRoot: runRoot, runGeneration: runGeneration, isRunValid: isRunValid
                )
            } catch is CancellationError {
                // Cancelled via cancelAll() or account change — drop silently.
            } catch {
                await self.report(
                    entryId: entryId, with: .failed(message: error.localizedDescription), if: isRunValid
                )
            }
            await self.released(entryId, generation: runGeneration, cancelFlag: cancelFlag)
        }

        let cancelledBeforeRegister = runLock.withLock { state -> Bool in
            if state.generation != runGeneration || cancelFlag.isCancelled {
                return true
            }
            state.activeTasks[entryId] = task
            return false
        }
        if cancelledBeforeRegister {
            cancelFlag.cancel()
            task.cancel()
        }
    }

    private func released(_ entryId: String, generation: UInt64, cancelFlag: CancellationFlag) {
        // Only for the run the entry is waiting for. One that was stopped may get
        // here seconds later, when the entry is already another run's.
        let isCurrent = runLock.withLock { state -> Bool in
            guard state.cancelFlags[entryId] === cancelFlag else { return false }
            state.cancelFlags.removeValue(forKey: entryId)
            state.activeTasks.removeValue(forKey: entryId)
            return state.generation == generation
        }
        guard isCurrent else { return }
        ledger?.end(ownerId: cancelFlag.owner, entryId: entryId)
        if entryGenerations[entryId] == generation { running.remove(entryId) }
    }

    /// Asked here, on the main actor, and not where the news came from: a run can
    /// be stopped between the two.
    private func report(entryId: String, with state: LocalAnalysisState, if isRunValid: @Sendable () -> Bool) {
        guard isRunValid() else { return }
        set(state, for: entryId)
    }

    private nonisolated static func owner(of scope: AnalysisFiles.OwnerScope) -> String? {
        if case .user(let uid) = scope { return uid }
        return nil
    }

    /// Stops this video's run at once, as far as anyone can see: the work itself
    /// ends at the next frame it looks up from. An inference that was already
    /// complete is kept, so analyzing the video again picks it up.
    func cancel(entryId: String) {
        let stopped = runLock.withLock { state -> (CancellationFlag, Task<Void, Never>?)? in
            guard let flag = state.cancelFlags.removeValue(forKey: entryId) else { return nil }
            return (flag, state.activeTasks.removeValue(forKey: entryId))
        }
        guard let (flag, task) = stopped else { return }
        flag.cancel()
        task?.cancel()
        ledger?.end(ownerId: flag.owner, entryId: entryId)
        running.remove(entryId)
        set(nil, for: entryId)
    }

    /// Says which of `entryIds` an earlier start of the app was analyzing when it
    /// was closed. Otherwise the match reads as if it had never been asked for.
    func reportInterrupted(entryIds: Set<String>) {
        let scope = AnalysisFiles.currentScope
        guard scope != .signedOut, let ledger else { return }
        let lost = ledger.takeInterrupted(ownerId: Self.owner(of: scope), entryIds: entryIds)
        guard !lost.isEmpty else { return }
        log("local analysis: \(lost.count) runs were lost with the app")
        for entryId in lost where states[entryId] == nil {
            entryGenerations[entryId] = runLock.withLock { $0.generation }
            set(.failed(message: DeviceRunCopy.shared.INTERRUPTED), for: entryId)
        }
    }

    /// Synchronously invalidates every in-flight run from any thread (e.g.
    /// `RallyApp.registerOnAccountCleared`), returning the new generation so
    /// the caller can clear UI state on the main actor without clobbering a
    /// newer account's runs.
    @discardableResult
    nonisolated func invalidateInFlightRuns() -> UInt64 {
        let (gen, tasks, flags) = runLock.withLock { state -> (UInt64, [Task<Void, Never>], [String: CancellationFlag]) in
            state.generation &+= 1
            let tasks = Array(state.activeTasks.values)
            let flags = state.cancelFlags
            state.activeTasks.removeAll()
            state.cancelFlags.removeAll()
            return (state.generation, tasks, flags)
        }
        for (entryId, flag) in flags {
            flag.cancel()
            ledger?.end(ownerId: flag.owner, entryId: entryId)
        }
        for task in tasks { task.cancel() }
        return gen
    }

    /// Clears main-actor state only for entries recorded at a generation
    /// strictly older than `generation`, leaving any run started for a newer
    /// account at `>= generation` untouched.
    func clearStatesBefore(generation: UInt64) {
        let candidateIds = Set(states.keys)
            .union(running)
            .union(settledRuns)
            .union(deviceRuns.keys)
            .union(entryGenerations.keys)
        for entryId in candidateIds where (entryGenerations[entryId] ?? 0) < generation {
            running.remove(entryId)
            entryGenerations.removeValue(forKey: entryId)
            set(nil, for: entryId)
        }
    }

    /// Cancels every in-flight on-device run and drops all in-memory states
    /// (called on sign-out and account switch).
    func cancelAll() {
        _ = invalidateInFlightRuns()
        running.removeAll()
        states.removeAll()
        settledRuns.removeAll()
        deviceRuns.removeAll()
        entryGenerations.removeAll()
    }

    /// Called by the app when the scene goes to the BACKGROUND.
    ///
    /// Not `.inactive`: an app switcher glance, a control centre pull and a
    /// notification banner all make a scene inactive while it keeps running at
    /// full speed, and telling a coach his analysis stopped because he swiped
    /// down would be false.
    ///
    /// Repaints the rows itself rather than waiting for the next progress
    /// callback, which will not arrive at all once the process is frozen. The
    /// app switcher's card is a real audience for that: iOS snapshots the scene
    /// on the way out, so a stale "Analyzing on device 42%" would sit there for
    /// as long as the coach is away.
    ///
    /// All three working states, not `.analysing` alone. The words a frozen
    /// `.cutting` row shows would still be true - "Cutting clips 3 of 12" is a
    /// position, not a rate - but its spinner would not: a ring turning on the
    /// switcher's card over a run getting no CPU says the opposite of the line
    /// beside it.
    func suspendForBackground() {
        isBackgrounded = true
        guard isRunning else { return }
        log("local analysis: the app left the foreground, the run stops until it is back")
        for (entryId, state) in states {
            switch state {
            case .preparing, .analysing, .cutting:
                set(.paused(state), for: entryId)
            // Outcomes, and a pause already recorded. Nothing here is work that
            // could have stopped.
            case .idle, .done, .failed, .paused:
                break
            }
        }
    }

    /// Called by the app when the scene becomes active again.
    ///
    /// Repaints for the same reason, in the other direction: the pass thaws
    /// mid-frame and its next callback can be a second away, which on a row
    /// still reading "Paused" looks like a run that did not come back.
    func resumeFromBackground() {
        isBackgrounded = false
        for (entryId, state) in states {
            if case .paused(let interrupted) = state { set(interrupted, for: entryId) }
        }
    }

    /// `nonisolated`, and deliberately so.
    ///
    /// Every state write in here already hops to the main actor explicitly. What
    /// does not, and must not, is the work between them: `tracks.save`, the
    /// skeleton write and above all `ClipCutter.cut`, which re-encodes every
    /// rally and blocks its thread for as long as that takes. Isolated to the
    /// main actor - which is what a method of a `@MainActor` class is unless it
    /// says otherwise - those froze the UI for the length of the cut.
    private nonisolated func analyse(
        entryId: String,
        videoPath: String,
        keypoints: CourtKeypoints,
        metrics: Set<AnalysisMetric>,
        wantsPose: Bool,
        started: Date,
        runRoot: URL,
        runGeneration: UInt64,
        isRunValid: @escaping @Sendable () -> Bool
    ) async throws {
        guard isRunValid() else { throw CancellationError() }
        let source = URL(fileURLWithPath: videoPath)
        let pinnedTracks = PlayerTrackStore(root: runRoot)
        let pinnedSkeletons = SkeletonStore(root: runRoot)

        await MainActor.run {
            report(entryId: entryId, with: .analysing(fraction: 0), if: isRunValid)
        }

        let engine = makeEngine?(wantsPose, keypoints.toAnalysis(), { !isRunValid() }) ?? IosLocalInferenceEngine(
            wantsPose: wantsPose,
            marks: keypoints.toAnalysis(),
            log: log,
            isCancelled: { !isRunValid() }
        )
        // Best effort: a run with nowhere to keep it is a run like before.
        let checkpoint = (try? AnalysisFiles.checkpoint(entryId: entryId, root: runRoot)).map { file in
            RawCheckpoint(
                file: PosixCheckpointFile(path: file.path),
                key: RawCheckpointKt.rawCheckpointKey(
                    keypoints: keypoints,
                    wantsPose: wantsPose,
                    videoBytes: Int64((try? source.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0),
                    modelVersion: ModelCatalog.version ?? "unpinned",
                    appBuild: Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? ""
                ),
                log: log
            )
        }
        // Marks saved before they carried a time were drawn on whichever frame
        // the marking screen's generator returned, often a later sync frame
        // than the 0.1 s it asked for. Asked again, the same way, it names that
        // frame, and the camera is followed from there.
        let coordinator = LocalAnalysisCoordinatorIosKt.createIosLocalAnalysisCoordinator(
            engine: engine,
            log: log,
            legacyMarkingTime: { path, done in
                Task {
                    let seconds = await CourtFrameLoader.stillSeconds(url: URL(fileURLWithPath: path))
                    done(KotlinDouble(value: seconds))
                }
            },
            checkpoint: checkpoint
        )

        // analyzeThrowing, not analyze: Kotlin's Result reaches Objective-C as a
        // bare id, so a failed analysis would cast to nil in Swift and read as
        // "returned nothing" rather than as the decode error it was.
        let inferenceStarted = Date()
        let result = try await coordinator.analyzeThrowing(
            videoPath: source.path,
            keypoints: keypoints,
            onProgress: { [weak self] fraction in
                guard isRunValid() else { return }
                let value = fraction.floatValue
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    // One assignment, two words for it: a run in the background
                    // is still moving through frames whenever the system lets
                    // it, and it is the app's own state - not the run's - that
                    // decides which of them a row shows.
                    self.report(
                        entryId: entryId,
                        with: self.isBackgrounded
                            ? .paused(.analysing(fraction: value))
                            : .analysing(fraction: value),
                        if: isRunValid
                    )
                }
            }
        )
        guard isRunValid() else { throw CancellationError() }

        // Not when an earlier run's inference was read back, which took a second
        // and says nothing about how fast this phone analyses.
        if !result.inferenceReused {
            Self.recordMeasuredThroughput(
                into: throughput,
                inferenceMs: Date().timeIntervalSince(inferenceStarted) * 1000.0,
                totalFrames: Int(result.result.totalFrames),
                wantsPose: wantsPose
            )
        }

        guard isRunValid() else { throw CancellationError() }

        // Written before the clips are cut, which is minutes of work: a track
        // that survived the analysis should not be lost to a failure - or a
        // backgrounding - in the step after it.
        if result.selections.contains(where: { !$0.track.samples.isEmpty }) {
            try pinnedTracks.saveAll(
                entryId: entryId, source: .local, selections: result.selections,
                fps: result.result.fps, replayData: result.replayData
            )
        }

        guard isRunValid() else { throw CancellationError() }

        // Kept only for the latest run that asked for it: a run that did not ask
        // for a skeleton, or asked but found nobody, removes the previous one,
        // so what the detail offers always belongs to the latest run and a coach
        // who declined it stops paying for it. The rule itself is shared, so the
        // two platforms cannot disagree about it.
        let skeleton = SkeletonDecisionKt.skeletonAction(metrics: metrics, poses: result.selections.first { !$0.poses.isEmpty }?.poses ?? [])
        switch skeleton {
        case .save:
            try pinnedSkeletons.saveAll(
                entryId: entryId, source: .local, selections: result.selections, fps: result.result.fps,
                videoWidth: Int(result.videoWidth), videoHeight: Int(result.videoHeight),
                marks: keypoints.toAnalysis()
            )
        case .delete:
            try pinnedSkeletons.delete(entryId: entryId)
        default:
            break
        }

        guard isRunValid() else { throw CancellationError() }

        let windows = metrics.contains(.rallyClips) ? result.clipWindows : []
        await MainActor.run {
            report(
                entryId: entryId,
                with: isBackgrounded
                    ? .paused(.cutting(done: 0, total: windows.count))
                    : .cutting(done: 0, total: windows.count),
                if: isRunValid
            )
        }
        let clips: [PlayerTrackStore.Clip]
        if metrics.contains(.rallyClips) {
            clips = try await pinnedTracks.replaceClips(entryId: entryId, shouldCommit: isRunValid) { stage in
                guard !windows.isEmpty else { return [] }
                return try await cutClips(
                    source,
                    windows,
                    stage,
                    { done in
                        guard isRunValid() else { return }
                        Task { @MainActor [weak self] in
                            guard let self else { return }
                            self.report(
                                entryId: entryId,
                                with: self.isBackgrounded
                                    ? .paused(.cutting(done: done, total: windows.count))
                                    : .cutting(done: done, total: windows.count),
                                if: isRunValid
                            )
                        }
                    },
                    { !isRunValid() }
                )
            }
        } else {
            clips = []
        }

        guard isRunValid() else { throw CancellationError() }

        // Everything made of it is on disk now.
        checkpoint?.clear()

        let elapsed = Date().timeIntervalSince(started)
        await MainActor.run {
            report(
                entryId: entryId,
                with: .done(LocalAnalysisState.Done(
                    rallies: result.result.rallies.count,
                    shuttleVisible: result.result.shuttlePositions.values.filter(\.visible).count,
                    totalFrames: Int(result.result.totalFrames),
                    clips: clips,
                    elapsedSeconds: elapsed,
                    playerTrack: result.playerTrack,
                    fps: result.result.fps,
                    skeletonSaved: skeleton == .save,
                    farTrack: result.selections.first { $0.side == .far }?.track
                )),
                if: isRunValid
            )
        }
        log("local analysis done: \(clips.count) clips in \(Int(elapsed))s")
    }

    /// Drops settled (done/failed) in-memory states on sign-out so a later account never sees them.
    func clearSettled() {
        for (entryId, state) in states where !isDeviceRunInFlight(state) {
            set(nil, for: entryId)
        }
    }
}
