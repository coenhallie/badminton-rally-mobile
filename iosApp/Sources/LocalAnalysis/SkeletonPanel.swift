import AVFoundation
import Shared
import SwiftUI

/// Everything the panel reads that does not change with the playhead, plus
/// frame-resolved pose state and an isolated playhead object.
///
/// One observable object rather than a screenful of `@State`, with the 30 Hz
/// playhead isolated inside `PlaybackPlayhead` and poses/series pre-converted
/// into pure-Swift arrays off the main actor so playback never bridges Kotlin
/// lists or invalidates `SkeletonPanel`'s outer layout at 30 Hz.
@Observable @MainActor
final class SkeletonPanelModel {
    enum Load {
        case loading
        case loaded(Loaded)
    }

    /// Pure-Swift cached pose built once off the main actor during load so
    /// binary search, overlay drawing, and tile updates never cross Objective-C
    /// or re-compute `poseMetrics` on every frame.
    struct CachedPose {
        let frame: Int32
        let timestamp: Double
        let keypoints: [CGPoint]
        let confidence: [Float]
        let source: PlayerPose
        let metrics: PoseMetrics
    }

    struct Loaded {
        let stored: SkeletonStore.Stored?
        let scene: ReplayScene?
        /// The court fit for ankles from the file's marks
        /// (`NearPlayerSelector.ankleFit`), the one the tracks were made with;
        /// non-nil only when `courtFit` is `.ok`. It fits the marking frame: a
        /// pose is measured through `poseCourtFit(h:pose:)`, which carries it
        /// through that pose's camera.
        let homography: [[KotlinDouble]]?
        let courtFit: CourtFit
        /// Pure-Swift cached poses per side for O(log N) lookup and zero-bridge
        /// skeleton rendering.
        let cachedPosesBySide: [CourtSide: [CachedPose]]
        /// Pure-Swift cached metric series per side for zero-bridge graph drawing.
        let cachedSeriesBySide: [CourtSide: [CachedMetricSample]]
        /// Precomputed pose match tolerance matching `PoseLookupKt.poseToleranceS`.
        let poseToleranceS: Double

        /// Computed on demand so production does not retain a redundant Kotlin
        /// `[CourtSide: [MetricSample]]` graph alongside `cachedSeriesBySide`.
        var seriesBySide: [CourtSide: [MetricSample]] {
            cachedPosesBySide.mapValues { poses in
                poses.map { MetricSample(timestamp: $0.timestamp, metrics: $0.metrics) }
            }
        }
    }

    /// The side on screen. Held by side rather than by index so a reload that
    /// reordered or dropped one cannot silently swap which player is drawn.
    private(set) var side: CourtSide = .near
    private var followedPlayerId: String?
    private var followedEnd: CourtSide?
    private var following: Bool { followedPlayerId != nil || followedEnd != nil }

    // A change of ends swaps the starting and current court coordinates.
    // The same swap converts a tap on the video back to the starting end.
    func translateEnd(_ end: CourtSide) -> CourtSide {
        guard study?.reversedAt(seconds: Double(position.positionMs) / 1000) == true else { return end }
        return end == .near ? .far : .near
    }
    private var identityMissing = false

    /// A recorded end change can move the selected player to a different
    /// physical pose track. Do not use the other person's data to fill gaps.
    func follow(playerId: String?, startingEnd: CourtSide? = nil) {
        followedEnd = startingEnd
        followedPlayerId = playerId
        resolvePose()
    }

    var missingPlayerPose: Bool {
        identityMissing || (following && !drawableSides.contains(side))
    }

    /// The sides this file has joints for, in file order.
    var drawableSides: [CourtSide] {
        guard case .loaded(let l) = load, let stored = l.stored else { return [] }
        return stored.tracks.filter { !$0.poses.isEmpty }.map(\.side)
    }

    /// The shown side's joints. Not `stored.poses`, which is always near.
    var shownPoses: [PlayerPose] {
        guard !identityMissing, case .loaded(let l) = load, let stored = l.stored else { return [] }
        let drawable = stored.tracks.filter { !$0.poses.isEmpty }
        let selected = shownSide
        return drawable.first { $0.side == selected }?.poses ?? []
    }

    var shownCachedPoses: [CachedPose] {
        guard !identityMissing, case .loaded(let l) = load else { return [] }
        return l.cachedPosesBySide[shownSide] ?? []
    }

    var shownSeries: [MetricSample] {
        guard !identityMissing, case .loaded(let l) = load else { return [] }
        return (l.cachedPosesBySide[shownSide] ?? []).map {
            MetricSample(timestamp: $0.timestamp, metrics: $0.metrics)
        }
    }

    var shownCachedSeries: [CachedMetricSample] {
        guard !identityMissing, case .loaded(let l) = load else { return [] }
        return l.cachedSeriesBySide[shownSide] ?? []
    }

    var shownSide: CourtSide {
        if following || drawableSides.contains(side) { return side }
        return drawableSides.first ?? .near
    }

    func setSide(_ next: CourtSide) {
        if followedPlayerId != nil {
            followedPlayerId = CourtSideNamesKt.profilePlayerId(side: next, names: currentNames)
        }
        guard next != side else { return }
        side = next
        resolvedFrame = nil
        resolvedSide = nil
        resolvePose()
    }

    private(set) var load: Load = .loading
    /// Isolated 30 Hz playhead read only by the graph plot leaf view.
    let playhead = PlaybackPlayhead()
    var position: PlaybackPosition { playhead.position }
    /// The pose the playhead is on, and what it measures.
    ///
    /// Resolved via pure-Swift binary search and only updated when the frame
    /// (or active side) actually changes.
    private(set) var cachedPose: CachedPose?
    private(set) var pose: PlayerPose?
    private(set) var metrics: PoseMetrics?
    private var resolvedFrame: Int32? = nil
    private var resolvedSide: CourtSide? = nil
    /// The per-video choice, as stored. What the metrics use is `shownArm`.
    var racketArm: RacketArm?
    /// Who stands at each end (`courtSideNames`), for a profile's playing hand.
    /// Set by the panel as the match says it, not at init: this model outlives
    /// the panel's own redraws.
    var sideNames: CourtSideNames?
    var study: CourtAnalysis?
    var currentNames: CourtSideNames? {
        sideNames?.atTime(study: study, seconds: Double(position.positionMs) / 1000)
    }

    /// The playing hand of the profile on the side shown, when it has one set.
    var profileArm: RacketArm? { CourtSideNamesKt.profileArm(side: shownSide, names: currentNames) }

    /// The arm the metrics are read for. The shown player's profile hand wins
    /// over the per-video choice: it is the one answer for that person on every
    /// video, and the pills that would contradict it are not drawn. The
    /// per-video choice is kept untouched, so a side with no profile hand (or a
    /// match with no profile) still reads it. Mirrors androidApp's SkeletonPanel.
    var shownArm: RacketArm? { profileArm ?? racketArm }
    /// The coach's pick, kept even while the racket-arm control hides its tile -
    /// see `selected`.
    var chosen: MetricKind = .elbowRight
    var expanded = false
    var playbackError: String? = nil
    private(set) var player: AVPlayer?
    /// The video's own frame rate, for whole-frame stepping. Read from the
    /// asset rather than from the skeleton file: the stored fps is the analysis
    /// pass's, which is the same number, but the transport is stepping THIS
    /// player's media.
    private var fps: Float = 0
    private var failureObservation: NSKeyValueObservation?
    private var loadedKey: LoadKey?

    private struct LoadKey: Equatable {
        let entryId: String
        let videoRelativePath: String?
        let source: TrackSource?
    }

    let entryId: String
    private let runner: LocalAnalysisRunner
    private let racketArmPrefs: RacketArmPreferenceRepository

    init(entryId: String, runner: LocalAnalysisRunner, racketArmPrefs: RacketArmPreferenceRepository) {
        self.entryId = entryId
        self.runner = runner
        self.racketArmPrefs = racketArmPrefs
        self.racketArm = racketArmPrefs.racketArm(entryId: entryId)
    }

    /// Reads the file and measures every pose in it, off the main actor.
    ///
    /// `SkeletonStore.load` parses the whole file, and its own note prices a
    /// 30-minute match at 11MB of poses; measuring them is another pass over the
    /// same 6,000 frames. Doing either while the screen opens would jank it, so
    /// both happen here with a one-line placeholder up in the meantime.
    ///
    /// A court fit whose marks miss by more than the near-player selector's own
    /// gate is dropped rather than turned into a stance in metres that is metres
    /// wrong.
    func loadSkeleton(videoRelativePath: String?, source: TrackSource? = nil) async {
        let key = LoadKey(entryId: entryId, videoRelativePath: videoRelativePath, source: source)
        if case .loaded = load, loadedKey == key { return }
        let entryId = self.entryId
        let runner = self.runner
        let loaded = await Task.detached(priority: .userInitiated) { () -> Loaded in
            let stored = runner.storedSkeleton(entryId: entryId, source: source)
            let marks = stored?.marks
            let homography = stored.flatMap { file in
                file.marks.flatMap {
                    NearPlayerSelector(
                        keypoints: $0,
                        frameWidth: Double(file.videoWidth), frameHeight: Double(file.videoHeight),
                        minKeypointConfidence: NearPlayerSelector.companion.MIN_KEYPOINT_CONFIDENCE
                    ).ankleFit
                }
            }
            let courtFit: CourtFit = marks == nil ? .none : (homography == nil ? .bad : .ok)
            // Per side, and here rather than on selection: the metrics for a
            // 30-minute match are the expensive part of this read, and moving
            // them to the toggle would put them on the main actor. Each pose
            // through its own frame's fit: the gate above judged the marks on
            // the frame they were placed on, and a pose from a frame the camera
            // had moved in reaches the court through its camera.
            var cachedPosesBySide: [CourtSide: [CachedPose]] = [:]
            var cachedSeriesBySide: [CourtSide: [CachedMetricSample]] = [:]
            for track in stored?.tracks ?? [] {
                var cachedPoses: [CachedPose] = []
                var cachedSamples: [CachedMetricSample] = []
                cachedPoses.reserveCapacity(track.poses.count)
                cachedSamples.reserveCapacity(track.poses.count)
                for pose in track.poses {
                    let measured = PoseMetricsKt.poseMetrics(
                        keypoints: pose.keypoints,
                        confidence: pose.confidence,
                        homography: PoseMetricsKt.poseCourtFit(h: homography, pose: pose),
                        minConfidence: NearPlayerSelector.companion.MIN_KEYPOINT_CONFIDENCE,
                        side: track.side
                    )
                    cachedPoses.append(CachedPose(
                        frame: pose.frame,
                        timestamp: pose.timestamp,
                        keypoints: pose.keypoints.map { CGPoint(x: $0.x, y: $0.y) },
                        confidence: pose.confidence.map(\.floatValue),
                        source: pose,
                        metrics: measured
                    ))
                    cachedSamples.append(CachedMetricSample(timestamp: pose.timestamp, metrics: measured))
                }
                cachedPosesBySide[track.side] = cachedPoses
                cachedSeriesBySide[track.side] = cachedSamples
            }
            let tolerance = stored.map { PoseLookupKt.poseToleranceS(fps: $0.fps) } ?? 0
            return Loaded(
                stored: stored,
                scene: stored?.replayScene(),
                homography: homography,
                courtFit: courtFit,
                cachedPosesBySide: cachedPosesBySide,
                cachedSeriesBySide: cachedSeriesBySide,
                poseToleranceS: tolerance
            )
        }.value
        guard !Task.isCancelled else { return }

        load = .loaded(loaded)
        loadedKey = key
        chosen = loaded.courtFit == .ok ? .stance : .elbowRight
        // The first tick is a thirtieth of a second away and the panel draws
        // before it: without this the video's opening frame has no skeleton on
        // it and every tile reads as a dash.
        resolvedFrame = nil
        resolvedSide = nil
        resolvePose()
        guard loaded.stored != nil,
              let videoRelativePath,
              let url = runner.analysedSource(relativePath: videoRelativePath)
        else {
            failureObservation?.invalidate()
            failureObservation = nil
            player?.pause()
            player = nil
            return
        }
        preparePlayer(url: url)
        await loadFrameRate(url: url)
    }

    private func preparePlayer(url: URL) {
        failureObservation?.invalidate()
        failureObservation = nil
        player?.pause()
        playbackError = nil
        let created = AVPlayer(url: url)
        // Mirrors LocalPlayerModel: the analysed file can be moved or deleted
        // behind us, and without this the player just freezes silently instead
        // of saying so.
        failureObservation = created.observe(\.currentItem?.status) { [weak self] player, _ in
            guard player.currentItem?.status == .failed else { return }
            Task { @MainActor [weak self] in
                self?.playbackError =
                    "Couldn't play the analyzed video. Run the analysis again to rebuild it."
            }
        }
        player = created
    }

    private func loadFrameRate(url: URL) async {
        let asset = AVURLAsset(url: url)
        if let track = try? await asset.loadTracks(withMediaType: .video).first,
           let rate = try? await track.load(.nominalFrameRate) {
            fps = rate
        }
    }

    /// Pure-Swift port of `PoseLookupKt.nearestPose`: binary search over
    /// timestamp-sorted cached poses with zero Objective-C bridging.
    nonisolated static func nearestPose(
        in poses: [CachedPose],
        seconds: Double,
        toleranceS: Double
    ) -> CachedPose? {
        guard !poses.isEmpty else { return nil }
        var lo = 0
        var hi = poses.count - 1
        while lo < hi {
            let mid = (lo + hi) / 2
            if poses[mid].timestamp < seconds {
                lo = mid + 1
            } else {
                hi = mid
            }
        }
        let after = poses[lo]
        let best: CachedPose
        if lo > 0 {
            let before = poses[lo - 1]
            best = abs(before.timestamp - seconds) <= abs(after.timestamp - seconds) ? before : after
        } else {
            best = after
        }
        return abs(best.timestamp - seconds) <= toleranceS ? best : nil
    }

    /// Moves the playhead, and with it the pose and the measurements - but only
    /// when the frame under it actually changed. See `pose`.
    func setPosition(_ next: PlaybackPosition) {
        if playhead.position != next {
            playhead.position = next
        }
        resolvePose()
    }

    private func resolvePose() {
        guard case .loaded(let loaded) = load, loaded.stored != nil else { return }
        if let id = followedPlayerId {
            guard let physical = AnalysisFocus.side(for: id, names: currentNames) else {
                if !identityMissing {
                    identityMissing = true
                    resolvedFrame = nil
                    resolvedSide = nil
                    cachedPose = nil
                    pose = nil
                    metrics = nil
                }
                return
            }
            if physical != side { side = physical }
        } else if let followedEnd {
            let physical = translateEnd(followedEnd)
            if physical != side { side = physical }
        }
        if identityMissing { identityMissing = false }
        let activeSide = shownSide
        let found = Self.nearestPose(
            in: loaded.cachedPosesBySide[activeSide] ?? [],
            seconds: Double(playhead.position.positionMs) / 1000,
            toleranceS: loaded.poseToleranceS
        )
        // Nil is a frame with no pose and is a state of its own, so "no change"
        // has to compare the two absences too, not just two frame numbers.
        guard found?.frame != resolvedFrame
            || (found == nil) != (cachedPose == nil)
            || resolvedSide != activeSide
        else { return }
        resolvedFrame = found?.frame
        resolvedSide = activeSide
        cachedPose = found
        pose = found?.source
        metrics = found?.metrics
    }

    var hasCourt: Bool {
        guard case .loaded(let loaded) = load else { return false }
        return loaded.homography != nil
    }

    /// The coach's choice held to the tiles on screen: the racket-arm control
    /// can hide the chosen kind, and the graph and the arc must never show a
    /// kind with no tile. Derived rather than written back, so the choice itself
    /// is kept and putting the arm back brings the tile back selected.
    var selected: MetricKind {
        let visible = MetricsFormatKt.visibleKinds(hasCourt: hasCourt, racketArm: shownArm, side: drawableSides.isEmpty ? nil : shownSide)
        return visible.contains(chosen) ? chosen : (visible.first ?? .elbowRight)
    }

    func setRacketArm(_ arm: RacketArm?) {
        racketArm = arm
        racketArmPrefs.setRacketArm(entryId: entryId, arm: arm)
    }

    func stepFrames(_ delta: Int64) {
        guard let player else { return }
        let duration = player.currentItem?.duration
        player.seek(
            to: CMTime(
                seconds: FrameStepMath.targetSeconds(
                    currentSeconds: player.currentTime().isNumeric
                        ? CMTimeGetSeconds(player.currentTime()) : 0,
                    fps: fps,
                    delta: delta,
                    durationSeconds: (duration?.isNumeric == true) ? CMTimeGetSeconds(duration!) : 0
                ),
                preferredTimescale: 600
            ),
            toleranceBefore: .zero,
            toleranceAfter: .zero
        )
    }

    /// Seeks from the graph, which asks in absolute seconds rather than in a
    /// fraction. Pauses first: scrubbing a curve while the video runs away under
    /// the finger is not scrubbing.
    func seek(toSeconds seconds: Double) {
        guard let player else { return }
        if player.rate != 0 { player.pause() }
        let duration = player.currentItem?.duration
        let limit = (duration?.isNumeric == true) ? CMTimeGetSeconds(duration!) : .greatestFiniteMagnitude
        player.seek(
            to: CMTime(seconds: min(max(seconds, 0), limit), preferredTimescale: 1_000_000),
            toleranceBefore: .zero,
            toleranceAfter: .zero
        )
    }
}

enum ReplayDisplay: Int, CaseIterable {
    case court, skeleton, combined, video

    // Preserve the court's usual shape when it fits. On a short screen
    // reserve room for the actual measured video, timeline and controls.
    static func courtHeight(viewport: CGFloat, player: CGSize) -> CGFloat {
        let ideal = (player.width - 2 * VolleyaGutter.page) / 1.25
        return max(150, min(ideal, viewport - player.height - 20))
    }

    var title: String {
        switch self {
        case .court: "3D court"
        case .skeleton: "Skeleton"
        case .combined: "Court + video"
        case .video: "Video"
        }
    }
}

/// The near player's skeleton over the video it was measured on.
///
/// Two things have to exist: the poses a run kept (only when the skeleton metric
/// was ticked) and the file that run decoded. Either missing is said in one line
/// rather than drawn around, because a skeleton over the wrong frames looks like
/// tracking that is broken, and a coach cannot tell that from tracking that is
/// bad.
///
/// Under the video sit the transport, the strip and the graph: one tile per
/// measurement of the frame on screen, and the selected tile's kind drawn on the
/// skeleton as an arc and plotted over the two seconds either side of the
/// playhead. Nothing here is stored - every number is computed from the poses in
/// the file at view time, so a metric added later needs no re-run, and the two
/// court-plane tiles appear only when the file carries marks that fit.
///
/// Port of androidApp's `SkeletonPanel`.
struct SkeletonPanel: View {
    let entryId: String
    /// The entry's own path, or nil when the video it was measured on is gone.
    let videoRelativePath: String?
    let runner: LocalAnalysisRunner
    let prefs: PlaybackPreferenceRepository
    let racketArmPrefs: RacketArmPreferenceRepository
    /// Who stands at each end: the toggle's names and a profile's hand.
    let sideNames: CourtSideNames?

    let replay: CourtReplay?
    let replaySource: TrackSource?
    let initialTime: Double?
    @Environment(\.matchReview) private var review
    @Environment(\.verticalSizeClass) private var verticalSizeClass
    @State private var playerSize = CGSize.zero
    @State private var localMode: ReplayDisplay
    private var mode: ReplayDisplay {
        if replay != nil, let review { return review.mode }
        return localMode
    }
    @Environment(\.courtStudy) private var study
    @Environment(\.focusedAnalysisPlayer) private var focusedPlayerId
    @State private var model: SkeletonPanelModel

    init(
        entryId: String,
        videoRelativePath: String?,
        runner: LocalAnalysisRunner,
        prefs: PlaybackPreferenceRepository,
        racketArmPrefs: RacketArmPreferenceRepository,
        sideNames: CourtSideNames?,
        replay: CourtReplay? = nil,
        replaySource: TrackSource? = nil,
        initialTime: Double? = nil
    ) {
        self.initialTime = initialTime
        self.replay = replay
        self.replaySource = replaySource
        _localMode = State(initialValue: replay == nil ? .skeleton : .court)
        self.entryId = entryId
        self.videoRelativePath = videoRelativePath
        self.runner = runner
        self.prefs = prefs
        self.racketArmPrefs = racketArmPrefs
        self.sideNames = sideNames
        let model = SkeletonPanelModel(entryId: entryId, runner: runner, racketArmPrefs: racketArmPrefs)
        model.sideNames = sideNames
        _model = State(initialValue: model)
    }

    private struct LoadTaskKey: Equatable {
        let videoRelativePath: String?
        let replaySource: TrackSource?
    }

    var body: some View {
        content
            .onChange(of: study.map { ObjectIdentifier($0) }, initial: true) { _, _ in
                model.study = study
                model.follow(playerId: focusedPlayerId, startingEnd: review?.end)
            }
            .onChange(of: sideNames) { _, names in
                model.sideNames = names
                model.follow(playerId: focusedPlayerId, startingEnd: review?.end)
            }
            .onChange(of: focusedPlayerId) { _, id in model.follow(playerId: id, startingEnd: review?.end) }
            .onChange(of: review?.end) { _, end in model.follow(playerId: focusedPlayerId, startingEnd: end) }
            .onDisappear {
                model.player?.pause()
                if let player = model.player, model.playbackError == nil {
                    review?.remember(seconds: player.currentTime().seconds, video: entryId)
                }
            }
            .task(id: LoadTaskKey(videoRelativePath: videoRelativePath, replaySource: replaySource)) {
                await model.loadSkeleton(videoRelativePath: videoRelativePath, source: replaySource)
                if let time = initialTime ?? replay?.openingTime, !Task.isCancelled { model.seek(toSeconds: time) }
            }
            .task {
                for await value in prefs.metricsExpanded {
                    model.expanded = value.boolValue
                }
            }
    }

    @ViewBuilder
    private var content: some View {
        switch model.load {
        case .loading:
            PanelMessage(text: replay == nil ? "Loading skeleton" : "Loading replay")
        case .loaded(let loaded):
            if let replay, loaded.stored == nil || model.player == nil || model.playbackError != nil {
                StandaloneReplay(replay: replay, scene: loaded.scene, initialTime: initialTime, videoId: entryId)
            } else if let stored = loaded.stored {
                if stored.videoWidth <= 0 || stored.videoHeight <= 0 {
                    // Guards the aspect ratio below, which a non-positive size
                    // would make meaningless. A stored size this broken is
                    // another "this skeleton cannot be shown" case.
                    PanelMessage(
                        text: "This skeleton's stored video size is invalid. "
                            + "Run the analysis again to rebuild it."
                    )
                } else if model.player == nil {
                    PanelMessage(
                        text: "The video this skeleton was measured on is no longer on this phone."
                    )
                } else {
                    player(stored: stored, loaded: loaded)
                }
            } else {
                PanelMessage(
                    text: "No skeleton was kept for this video. "
                        + "Run the analysis again with \"Skeleton playback\" ticked."
                )
            }
        }
    }

    private func player(stored: SkeletonStore.Stored, loaded: SkeletonPanelModel.Loaded) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            if let replay, let scene = loaded.scene {
                if review == nil {
                    VolleyaPillTabs(
                        labels: ["3D court", "Skeleton", "Both"], selectedIndex: mode.rawValue,
                        onSelect: { localMode = ReplayDisplay.allCases[$0] }, accessibilityLabel: "Replay view", secondary: true
                    )
                    .padding(.horizontal, VolleyaGutter.page)
                    .padding(.bottom, 12)
                }
                if mode == .combined {
                    let court = SyncedCourt(model: model, scene: scene, replay: replay)
                    let combinedMaxWidth: CGFloat = verticalSizeClass == .compact ? 325 : 520
                    Group {
                        if review != nil, playerSize != .zero {
                            court.containerRelativeFrame(.vertical) { height, _ in
                                ReplayDisplay.courtHeight(viewport: height, player: playerSize)
                            }
                        } else {
                            court
                                .aspectRatio(1.25, contentMode: .fit)
                                .frame(maxWidth: combinedMaxWidth)
                        }
                    }
                    .clipShape(RoundedRectangle(cornerRadius: 16))
                    .frame(maxWidth: .infinity)
                    .padding(.horizontal, VolleyaGutter.page)
                }
            }
            VolleyaPlayer(
                player: model.player,
                prefs: prefs,
                step: { delta in
                    if let replay, replay.hasSourceTimes {
                        let current = Double(model.position.positionMs) / 1000
                        model.seek(toSeconds: replay.stepTime(seconds: current, delta: Int32(delta)))
                    } else { model.stepFrames(delta) }
                },
                // The video's own stored ratio, so the player fills the card
                // edge to edge and the overlay's letterbox arithmetic reduces to
                // the identity.
                aspectRatio: mode == .court ? 1 : Double(stored.videoWidth) / Double(stored.videoHeight),
                maxCardWidth: mode == .court ? (verticalSizeClass == .compact ? 280 : 480) : nil,
                onPosition: { model.setPosition($0) },
                overlay: {
                    if mode == .court, let scene = loaded.scene, let replay {
                        SyncedCourt(model: model, scene: scene, replay: replay)
                    } else if mode == .combined, let replay {
                        SyncedReplay(model: model) { seconds in
                            VideoShuttleRing(mark: replay.videoShuttle(seconds: seconds))
                        }
                    } else if mode == .skeleton {
                        SkeletonOverlayHost(
                            model: model,
                            videoWidth: Int(stored.videoWidth),
                            videoHeight: Int(stored.videoHeight)
                        )
                    }
                },
                errorContent: {
                    if let error = model.playbackError {
                        ErrorBanner(message: error).padding(16)
                    }
                }
            )
            .onGeometryChange(for: CGSize.self, of: { $0.size }) { size in
                if review != nil, mode == .combined { playerSize = size }
            }
            // The frame is the one fact read per frame. Isolated in a leaf view
            // so `VolleyaPlayer`, `VolleyaTransportBar`, `SideToggle`, and
            // `MetricsStrip` do not re-evaluate on every frame tick.
            if let replay, mode != .skeleton {
                SyncedStatus(model: model, replay: replay)
            } else if model.missingPlayerPose {
                PanelMessage(text: "No pose measurements for this player at this end.")
            } else {
                SkeletonFooterRow(model: model)
                    .padding(.horizontal, VolleyaGutter.page)
                    .padding(.top, 22)
                // With the strip rather than above it, so one row of controls does
                // not become two. Absent on a device run, which only has the near
                // player.
                if model.drawableSides.count > 1 {
                    SideToggle(
                        sides: model.drawableSides,
                        selected: model.shownSide,
                        onSelect: { side in
                            if let review { review.select(model.translateEnd(side), names: sideNames) }
                            else { model.setSide(side) }
                        },
                        names: model.currentNames
                    )
                    .padding(.horizontal, VolleyaGutter.page)
                    .padding(.vertical, 8)
                }
                SkeletonMetricsHost(model: model, loaded: loaded, prefs: prefs)
                    .padding(.top, 10)
                SkeletonGraphHost(model: model, fps: stored.fps)
                    .padding(.top, 8)
                // A court warning is shown here, not only in the expanded detail: a
                // coach looking for the Stance tile should not have to open the grid
                // to learn why it is not there.
                if let warning = SkeletonSummaryKt.courtWarning(courtFit: loaded.courtFit) {
                    Text(warning)
                        .volleyaType(VolleyaType.bodySmall)
                        .foregroundStyle(Volleya.textTertiary)
                        .padding(.horizontal, VolleyaGutter.page)
                        .padding(.vertical, 12)
                }
            }
            Spacer(minLength: VolleyaGutter.page)
        }
        .overlay(alignment: .top) {
            if let review, replay != nil, loaded.scene != nil {
                CourtsideMenu(
                    options: ReplayDisplay.allCases, selected: review.mode,
                    name: "Replay view", identifier: "replay.mode",
                    title: { $0.title }, select: { review.mode = $0 }
                ) {
                    HStack(spacing: 8) {
                        Text(review.mode.title)
                        Image(systemName: "chevron.down")
                    }
                    .volleyaType(VolleyaType.tab)
                    .foregroundStyle(.white)
                    .padding(.horizontal, 14)
                    .frame(minHeight: 36)
                    .background(Color(rgb: 0x171721).opacity(0.94), in: Capsule())
                    .overlay { Capsule().stroke(.white.opacity(0.18), lineWidth: 1) }
                    .frame(minHeight: 44)
                }
                .padding(.top, 2)
                .dynamicTypeSize(...DynamicTypeSize.xLarge)
            }
        }
    }
}

/// The 30 Hz media observer can skip shuttle frames in 50/60 fps video and only
/// updates 7–8 times a second at quarter speed. Sample the player on display ticks.
private struct SyncedReplay<Content: View>: View {
    let model: SkeletonPanelModel
    let content: (Double) -> Content
    @State private var playing = false

    var body: some View {
        if let player = model.player {
            TimelineView(.animation(minimumInterval: 1.0 / 60, paused: !playing)) { _ in
                // A paused seek still invalidates the view through the playhead.
                let time = playing ? player.currentTime() : .invalid
                let seconds = time.isNumeric ? time.seconds : Double(model.position.positionMs) / 1000
                content(seconds)
            }
            .onReceive(player.publisher(for: \.timeControlStatus)) { playing = $0 == .playing }
        } else {
            content(Double(model.position.positionMs) / 1000)
        }
    }
}

private struct SyncedCourt: View {
    let model: SkeletonPanelModel
    let scene: ReplayScene
    let replay: CourtReplay

    var body: some View {
        SyncedReplay(model: model) { seconds in
            ReplayCourt(scene: scene, replay: replay, seconds: seconds)
        }
    }
}

/// Transparent centre keeps the detected shuttle visible against the court or crowd.
struct VideoShuttleRing: View {
    let mark: VideoShuttle?

    var body: some View {
        Canvas { context, size in
            guard let mark else { return }
            let rect = CGRect(x: size.width * mark.x - 9, y: size.height * mark.y - 9, width: 18, height: 18)
            let circle = Path(ellipseIn: rect)
            context.stroke(circle, with: .color(.black.opacity(0.65)), lineWidth: 3.5)
            context.stroke(circle, with: .color(Color(rgb: 0xffdc66)), lineWidth: 2)
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

private struct SyncedStatus: View {
    let model: SkeletonPanelModel
    let replay: CourtReplay

    var body: some View {
        ReplayStatus(replay: replay, seconds: Double(model.position.positionMs) / 1000) {
            model.seek(toSeconds: $0)
        }
    }
}

private struct SkeletonOverlayHost: View {
    let model: SkeletonPanelModel
    let videoWidth: Int
    let videoHeight: Int

    var body: some View {
        if let pose = model.cachedPose {
            SkeletonOverlay(
                keypoints: pose.keypoints,
                confidence: pose.confidence,
                videoWidth: videoWidth,
                videoHeight: videoHeight,
                highlight: poseHighlight(for: model.selected)
            )
        }
    }
}

/// Leaf view for the per-frame footer line.
private struct SkeletonFooterRow: View {
    let model: SkeletonPanelModel

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(SkeletonSummaryKt.skeletonFooter(frame: model.cachedPose.map { KotlinInt(int: $0.frame) }))
                .volleyaType(VolleyaType.bodySmall)
                .foregroundStyle(Volleya.textTertiary)
            Spacer(minLength: 8)
        }
    }
}

/// Leaf view that observes `model.metrics` for `MetricsStrip` alone.
private struct SkeletonMetricsHost: View {
    let model: SkeletonPanelModel
    let loaded: SkeletonPanelModel.Loaded
    let prefs: PlaybackPreferenceRepository

    var body: some View {
        MetricsStrip(
            metrics: model.metrics,
            side: model.drawableSides.isEmpty ? nil : model.shownSide,
            hasCourt: model.hasCourt,
            racketArm: model.shownArm,
            onRacketArm: { model.setRacketArm($0) },
            racketArmFromProfile: model.profileArm != nil,
            selected: model.selected,
            onSelect: { model.chosen = $0 },
            expanded: model.expanded,
            onExpanded: { prefs.setMetricsExpanded(expanded: $0) },
            detail: SkeletonSummaryKt.skeletonDetail(
                frames: Int32(model.shownCachedPoses.count), courtFit: loaded.courtFit
            )
        )
    }
}

/// Leaf view that connects `MetricGraph` to `model.playhead` and the active
/// side's pre-converted pure-Swift series.
private struct SkeletonGraphHost: View {
    let model: SkeletonPanelModel
    let fps: Double

    var body: some View {
        MetricGraph(
            cachedSeries: model.shownCachedSeries,
            kind: model.selected,
            label: MetricsFormatKt.metricLabel(kind: model.selected, racketArm: model.shownArm),
            playhead: model.playhead,
            fps: fps,
            onSeek: { model.seek(toSeconds: $0) }
        )
    }
}
