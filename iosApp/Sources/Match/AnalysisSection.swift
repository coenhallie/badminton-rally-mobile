import Shared
import SwiftUI

/// A profile can be mapped only to a unique known end. Names may be
/// duplicated and a home player can start at either end.
enum AnalysisFocus {
    static func side(for id: String?, names: CourtSideNames?) -> CourtSide? {
        guard let id, let names, names.nearPlayerId != names.farPlayerId else { return nil }
        if names.nearPlayerId == id { return .near }
        if names.farPlayerId == id { return .far }
        return nil
    }

    static func openingPanel(_ panels: [AnalyticsPanel], playerSide: CourtSide?, tracked: [CourtSide]) -> AnalyticsPanel {
        if panels.contains(.replay) { return .replay }
        if let playerSide {
            if tracked.contains(playerSide), panels.contains(.heatmap) { return .heatmap }
            if panels.contains(.skeleton) { return .skeleton }
        }
        return panels.first ?? .heatmap
    }

    // A skeleton has its own measurements. A missing position track must
    // never suppress that panel or the whole-match replay.
    static func missingPosition(for side: CourtSide, tracked: [CourtSide], panel: AnalyticsPanel) -> Bool {
        !tracked.isEmpty && !tracked.contains(side) && [.heatmap, .base, .drills].contains(panel)
    }
}

/// A match owns the selection, never a report or the app's global preferences.
/// Player ids survive an assignment correction. An unlinked end has no id.
@Observable @MainActor final class MatchReview {
    private var videoId: String?
    private var origin: String?
    private(set) var playerId: String?
    private(set) var end: CourtSide?
    var panel: AnalyticsPanel?
    var scope: HeatmapScope = .rallies
    var mode: ReplayDisplay = .court
    var byEnd = false
    // The current time is sampled by the next player on mount, not by the
    // surrounding screen at playback frequency.
    @ObservationIgnored private(set) var seconds: Double?

    func begin(video: String, player: String?) {
        guard videoId != video || origin != player else { return }
        videoId = video
        origin = player
        playerId = player
        end = nil
        panel = nil
        scope = .rallies
        mode = .court
        byEnd = false
        seconds = nil
    }

    func select(_ side: CourtSide, names: CourtSideNames?) {
        let id = CourtSideNamesKt.profilePlayerId(side: side, names: names)
        playerId = AnalysisFocus.side(for: id, names: names) == side ? id : nil
        end = playerId == nil ? side : nil
    }

    func startingSide(_ names: CourtSideNames?) -> CourtSide? {
        end ?? AnalysisFocus.side(for: playerId, names: names)
    }

    func remember(seconds value: Double, video: String) {
        guard video == videoId, value.isFinite, value >= 0 else { return }
        seconds = value
    }
}

private struct FocusedAnalysisPlayerKey: EnvironmentKey {
    static let defaultValue: String? = nil
}

extension EnvironmentValues {
    @Entry var matchReview: MatchReview? = nil

    var focusedAnalysisPlayer: String? {
        get { self[FocusedAnalysisPlayerKey.self] }
        set { self[FocusedAnalysisPlayerKey.self] = newValue }
    }
}

/// The Analysis section: what one analysed match has to show, on the match
/// page's Analysis toggle. Port of androidApp's `AnalysisSection`.
///
/// A pill tab row over the panels that have content, or the plain "HEATMAP"
/// heading when only one does - which is the ordinary case, since a run that was
/// not asked for a skeleton leaves none. Gated the same way the match page gates
/// its section row: a pill must have something behind it. Which panels those are
/// is `availablePanels`, in `shared`, so a panel offered on one phone and not the
/// other cannot happen.
///
/// The panels are `HeatmapPanel`, `BasePositionPanel` and `SkeletonPanel` on
/// androidApp. Here the first is `CourtHeatmapView` and the other two are their
/// own views, and this section resolves what all three read - the track, the
/// rally windows, whether a skeleton was kept - so a pill and the panel behind it
/// cannot disagree about which run they are showing.
///
/// `analysisId` is `analysisId(item)`: the heatmap's own id, else the entry.
/// `sideNames` names the player at each end on the three panels' toggle, and
/// supplies a profile's playing hand to the skeleton's metrics.
struct AnalysisSection: View {
    let rally: RallyApp
    let localAnalysis: LocalAnalysisRunner?
    let analysisId: String
    /// Who stands at each end (`courtSideNames`); nil while the match does not
    /// say which end Home was at.
    let sideNames: CourtSideNames?
    var focusedPlayerId: String? = nil
    var isDoubles = false
    var onLinkPlayer: (() -> Void)? = nil
    var hasCloudPose: Bool = false
    var onCloudPoseInstalled: (() -> Void)? = nil
    var currentUserId: String? = nil
    var otherPartyLabel: String? = nil
    var isCoach: Bool = true
    var onSyncDrills: (() -> Void)? = nil

    let review: MatchReview
    @Environment(\.dynamicTypeSize) private var typeSize

    @State private var chosen: AnalyticsPanel?
    @State private var seek: Double?
    @State private var reloadVersion = 0
    @State private var pendingEnds: String?
    @State private var replay: CourtReplay?
    @State private var replaySource: TrackSource?

    /// What this match has, read once per opening rather than per redraw.
    ///
    /// `storedTrack` is a full parse - about a megabyte for a 30-minute match -
    /// and `hasStoredSkeleton` a file header. Resolved in a computed property
    /// they would run several times per body evaluation, once for the panel set,
    /// again for the panel held to it, and again for the panel itself: the same
    /// per-redraw file cost `storedTrackIds` exists to keep off the match list.
    @State private var source: HeatmapSource? = nil
    /// Held by side rather than by index, so a reload that reordered or dropped
    /// a side cannot silently swap which player the court is showing.
    @State private var sideOverride: CourtSide?
    @State private var showWholeMatch = false

    private var byEnd: Bool { Courtside.enabled ? review.byEnd : showWholeMatch }
    private var playerNames: CourtSideNames? { Courtside.enabled && isDoubles ? nil : sideNames }
    private var focus: String? {
        guard !isDoubles, Courtside.enabled || !byEnd else { return nil }
        return Courtside.enabled ? review.playerId : focusedPlayerId
    }
    private var startingSide: CourtSide? {
        if Courtside.enabled { return review.startingSide(playerNames) }
        return AnalysisFocus.side(for: focus, names: sideNames)
    }
    private var replayTime: Double? { Courtside.enabled ? review.seconds : seek }

    private var focusWarning: String? {
        guard !byEnd else { return nil }
        let selectedEnd = Courtside.enabled && !isDoubles && review.end != nil
        guard focusedPlayerId != nil || focus != nil || selectedEnd else { return nil }
        if isDoubles { return "Tracking in this doubles match is grouped by court end." }
        guard let startingSide else { return "This recording doesn’t identify the player’s starting end." }
        if AnalysisFocus.missingPosition(for: startingSide, tracked: trackedSides, panel: panel) {
            return "No court position was recorded for this player. Only the opposite end was tracked."
        }
        return nil
    }

    /// The coach's pick, resolved against what is on offer in `heatmap`, so
    /// clips landing a beat after the section opens bring the toggle in on its
    /// default rather than on a stale choice.
    @State private var scope: HeatmapScope = .rallies
    @State private var hasSkeleton = false
    /// The cut rallies as spans, for the Base panel and for the pill that offers
    /// it. Read here rather than in the panel for the same reason `source` is:
    /// `storedClips` parses a sidecar off disk.
    @State private var windows: [RallyWindow] = []
    /// `rally_clips` for this video: the rally truth for a CLOUD-analysed one,
    /// which cuts nothing on this phone. Without these the Base panel could never
    /// appear for a cloud run, however good its track.
    @State private var cloudClips: [RallyClip] = []
    @State private var diskLoaded = false
    @State private var downloading = false
    @State private var downloadCompleted = false
    @State private var downloadProgress: Float = 0
    @State private var downloadError: String? = nil
    @State private var downloadAttempt = 0

    private var panels: [AnalyticsPanel] {
        AnalyticsPanelKt.availablePanels(
            hasTrack: source != nil,
            hasBoundedClips: windows.contains { $0.isBounded },
            hasSkeleton: hasSkeleton,
            // A cloud analysis lands on a phone that never held the footage,
            // so the Skeleton panel has nothing to overlay. Same resolution
            // SkeletonPanel uses for the file it plays.
            hasVideo: rally.localVideos.get(id: analysisId)?.uri != nil,
            hasReplay: replay != nil
        )
    }

    /// The coach's pick held to the panels on offer, the same way the metrics
    /// strip holds its own: a stored skeleton can go while this section is up.
    private var trackedSides: [CourtSide] { source?.tracks.map(\.side) ?? [] }

    private var panel: AnalyticsPanel {
        if let selected = Courtside.enabled ? review.panel : chosen, panels.contains(selected) { return selected }
        // Changing the inspected player must never change the active report.
        let original = AnalysisFocus.side(for: focusedPlayerId, names: playerNames)
        return AnalysisFocus.openingPanel(panels, playerSide: Courtside.enabled ? original : startingSide, tracked: trackedSides)
    }

    /// Whether the run for THIS match has stopped, whichever way it stopped.
    ///
    /// It is what tells this section that a run finishing behind it has written
    /// a track or a skeleton, which androidApp gets from collecting `done`. The
    /// reload it triggers is the expensive part, and that is gated on this
    /// changing.
    ///
    /// Read from `settledRuns` and not from `state(for:)`: a state read
    /// subscribes this whole section to every progress write of every run, and
    /// the redraw that follows rebuilt the panel behind it - the Base panel's
    /// rally list included - at the rate of the progress bar.
    private var runSettled: Bool {
        localAnalysis?.settledRuns.contains(analysisId) ?? false
    }

    private struct DownloadKey: Equatable {
        let analysisId: String
        let hasCloudPose: Bool
        let diskLoaded: Bool
        let hasSource: Bool
        let attempt: Int
    }

    var body: some View {
        let entry = rally.localVideos.get(id: analysisId)
        VStack(spacing: 0) {
            if Courtside.enabled, diskLoaded, panels.count > 1 {
                CourtsideTabs(
                    labels: panels.map(\.label), icons: [],
                    selected: panels.firstIndex(of: panel) ?? 0,
                    title: MatchPageCopy.shared.ANALYSIS_PANELS
                ) { review.panel = panels[$0] }
                .padding(.horizontal, VolleyaGutter.page)
                .padding(.bottom, VolleyaSpacing.rowGap)
            }
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    if !diskLoaded {
                        ProgressView().frame(maxWidth: .infinity)
                    } else {
                        if !Courtside.enabled {
                            if panels.count > 1 {
                                VolleyaPillTabs(
                                    labels: panels.map(\.label),
                                    selectedIndex: panels.firstIndex(of: panel) ?? 0,
                                    onSelect: { seek = nil; chosen = panels[$0] },
                                    accessibilityLabel: MatchPageCopy.shared.ANALYSIS_PANELS,
                                    secondary: true
                                )
                                .padding(.horizontal, VolleyaGutter.page)
                                .padding(.bottom, 16)
                            } else {
                                Text(MatchPageCopy.shared.HEATMAP_HEADING)
                                    .volleyaType(VolleyaType.labelSmall)
                                    .foregroundStyle(Volleya.textSecondary)
                                    .padding(.horizontal, VolleyaGutter.page)
                                    .padding(.bottom, 12)
                            }
                        }
                        if let warning = focusWarning {
                            VStack(spacing: 14) {
                                Text(warning).volleyaType(VolleyaType.bodyMedium)
                                Button("View match by court end") {
                                    if Courtside.enabled {
                                        review.byEnd = true
                                        review.select(trackedSides.first ?? .near, names: nil)
                                    } else {
                                        showWholeMatch = true
                                    }
                                }
                                .buttonStyle(CompactPillButtonStyle(fullTarget: true))
                                if !isDoubles, startingSide == nil, let onLinkPlayer {
                                    Button("Edit player assignments", action: onLinkPlayer)
                                        .buttonStyle(CompactPillButtonStyle(secondary: true, fullTarget: true))
                                }
                            }
                            .multilineTextAlignment(.center)
                            .frame(maxWidth: .infinity)
                            .padding(.horizontal, VolleyaGutter.page)
                        } else {
                            if focusedPlayerId != nil, trackedSides.count == 1, let end = trackedSides.first,
                               panel == .base || panel == .drills || (panel == .heatmap && !Courtside.enabled) {
                                Text("Position tracking · " + CourtSideNamesKt.sideToggleLabel(side: end, names: playerNames))
                                    .volleyaType(VolleyaType.labelMedium)
                                    .foregroundStyle(Volleya.textSecondary)
                                    .padding(.horizontal, VolleyaGutter.page)
                                    .padding(.bottom, 8)
                            }
                            if panel == .replay, hasCloudPose, replaySource == .cloud, replay?.hasClipTiming == false {
                                VStack(alignment: .leading, spacing: 4) {
                                    if downloading {
                                        ProgressView(value: Double(downloadProgress), total: 1)
                                    } else {
                                        if let message = downloadError ?? (downloadCompleted ? PlayerInviteCopy.shared.NO_REPLAY_TIMING : nil) {
                                            Text(message).volleyaType(VolleyaType.bodyMedium)
                                        }
                                        Button(PlayerInviteCopy.shared.REFRESH_REPLAY) {
                                            downloadError = nil
                                            downloadCompleted = false
                                            downloadAttempt += 1
                                        }
                                        .buttonStyle(CompactPillButtonStyle(secondary: true, fullTarget: true))
                                    }
                                }
                                .padding(.horizontal, VolleyaGutter.page)
                                .padding(.bottom, 8)
                            }
                            panelContent(entry: entry)
                        }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.top, Courtside.enabled ? 0 : MatchPageLayout.sectionGap)
            }
            .id(Courtside.enabled ? panel : nil)
        }
        .padding(.top, Courtside.enabled ? MatchPageLayout.sectionGap : 0)
        .environment(\.matchReview, Courtside.enabled ? review : nil)
        .background(Volleya.bg)
        .environment(\.focusedAnalysisPlayer, focus)
        .environment(\.replaySides, playerNames)
        .environment(\.courtStudy, source?.study)
        .environment(\.rallyNotebook, rally.rallyReviews.forVideo(video: analysisId, cloud: replaySource == .cloud))
        // One task keyed on `analysisId` (never two `.task(id:)` with the same
        // id, which races in SwiftUI): reads disk immediately, then watches the
        // clip cache so cloud runs landing after open bring in the Base panel.
        .task(id: analysisId) {
            review.begin(video: analysisId, player: focusedPlayerId)
            chosen = nil
            sideOverride = nil
            showWholeMatch = false
            seek = nil
            pendingEnds = nil
            diskLoaded = false
            downloadCompleted = false
            downloadError = nil
            await reload()
            diskLoaded = true
            for await latest in rally.clips.observeClips() {
                guard !Task.isCancelled else { break }
                cloudClips = latest
                await reload()
            }
        }
        .task(id: DownloadKey(
            analysisId: analysisId,
            hasCloudPose: hasCloudPose,
            diskLoaded: diskLoaded,
            hasSource: source != nil,
            attempt: downloadAttempt
        )) {
            let refresh = replaySource == .cloud && downloadAttempt > 0
            guard diskLoaded, source == nil || refresh, hasCloudPose, !downloading, !downloadCompleted, downloadError == nil else { return }
            downloading = true
            downloadProgress = 0
            let runner = localAnalysis
            let videoId = analysisId
            do {
                #if DEBUG
                let isDebug = true
                #else
                let isDebug = false
                #endif
                let err = try await AnalyzeCoordinatorIosKt.installCloudPoseWithOwnerOrMessage(
                    rally: rally,
                    videoId: videoId,
                    debugLog: isDebug,
                    onProgress: { frac in
                        let v = frac.floatValue
                        Task { @MainActor in downloadProgress = v }
                    },
                    saveCloudAnalysis: { ownerId, id, outcome in
                        KotlinBoolean(
                            value: runner?.saveCloudAnalysis(
                                ownerId: ownerId,
                                entryId: id,
                                outcome: outcome
                            ) == true
                        )
                    }
                )
                guard !Task.isCancelled else {
                    downloading = false
                    return
                }
                if let err {
                    downloadError = err
                } else {
                    downloadCompleted = true
                    await reload()
                    onCloudPoseInstalled?()
                }
            } catch {
                if !Task.isCancelled {
                    downloadError = PlayerInviteCopy.shared.ANALYSIS_DOWNLOAD_FAILED
                }
            }
            downloading = false
        }
        .onChange(of: runSettled) { _, _ in Task { await reload() } }
    }

    @ViewBuilder private func panelContent(entry: LocalVideoEntry?) -> some View {
        switch panel {
        case .heatmap:
            if Courtside.enabled { heatmap }
            if let study = source?.study, let book = rally.rallyReviews.forVideo(
                video: analysisId, cloud: replaySource == .cloud
            ) {
                PlayReviewButton(study: study, book: book, replay: replay, canEdit: isCoach) {
                    Task { await reload() }
                }
                .id(ObjectIdentifier(study))
            }
            if !Courtside.enabled { heatmap }
        case .replay:
            if let replay {
                if let localAnalysis, hasSkeleton {
                    SkeletonPanel(
                        entryId: analysisId, videoRelativePath: entry?.uri, runner: localAnalysis,
                        prefs: rally.playbackPrefs, racketArmPrefs: rally.racketArmPrefs,
                        sideNames: playerNames, replay: replay, replaySource: replaySource, initialTime: replayTime
                    )
                    .id(replay.hasClipTiming)
                } else {
                    StandaloneReplay(replay: replay, initialTime: replayTime, videoId: analysisId)
                }
            }
        case .skeleton:
            if let localAnalysis {
                SkeletonPanel(
                    entryId: analysisId,
                    videoRelativePath: entry?.uri,
                    runner: localAnalysis,
                    prefs: rally.playbackPrefs,
                    racketArmPrefs: rally.racketArmPrefs,
                    sideNames: playerNames, initialTime: Courtside.enabled ? replayTime : nil
                )
            }
        case .base:
            BasePositionPanel(source: source, windows: windows, sideNames: playerNames,
                onSwitch: { index in
                    guard let study = source?.study else { return }
                    let next = study.toggled(index: index)
                    pendingEnds = next
                    rally.rallyReviews.forVideo(video: analysisId, cloud: replaySource == .cloud)?.saveChanges(value: next)
                    Task { await reload() }
                },
                onReview: { time in
                    if Courtside.enabled {
                        review.remember(seconds: time, video: analysisId)
                        review.panel = .replay
                    } else {
                        seek = time
                        chosen = .replay
                    }
                })
                .id(Courtside.enabled ? startingSide : nil)
        case .drills:
            ExercisesPanel(
                source: source,
                windows: windows,
                sideNames: playerNames,
                drillProgress: rally.drillProgress,
                matchId: analysisId,
                isDoubles: isDoubles, onLinkPlayer: onLinkPlayer,
                currentUserId: currentUserId,
                otherPartyLabel: otherPartyLabel,
                isCoach: isCoach,
                onSyncDrills: onSyncDrills
            )
        }
    }

    /// What the three stored reads produced, carried back from the task that
    /// did them.
    private struct Stored {
        let track: PlayerTrackStore.Stored?
        let replay: CourtReplay?
        let hasSkeleton: Bool
        let clips: [PlayerTrackStore.Clip]
    }

    /// Re-reads what this match has. One parse of the track and one header read,
    /// on opening and whenever a run settles - never per redraw.
    ///
    /// The disk is read even when a run is in memory, because that run may be a
    /// pose-less one whose empty track has to fall through to a stored one; see
    /// `heatmapSource`.
    private func reload() async {
        reloadVersion += 1
        let version = reloadVersion
        let done: LocalAnalysisState.Done? = {
            if case .done(let done) = localAnalysis?.state(for: analysisId) ?? .idle { return done }
            return nil
        }()
        // The three disk reads off the main actor. `storedTrack`, `storedClips`
        // and `hasStoredSkeleton` are `nonisolated` precisely so they can run
        // there; calling them from a main-actor task put the megabyte track
        // parse, the clips sidecar and the skeleton header back on the main
        // thread on every open and every time a run settled behind this section.
        let runner = localAnalysis
        let id = analysisId
        let stored = await Task.detached(priority: .userInitiated) { () -> Stored in
            let track = runner?.storedTrack(entryId: id)
            return Stored(
                track: track,
                replay: track?.courtReplay(),
                hasSkeleton: runner?.hasStoredSkeleton(entryId: id) ?? false,
                clips: runner?.storedClips(entryId: id) ?? []
            )
        }.value

        guard !Task.isCancelled, id == analysisId, version == reloadVersion else { return }
        let cloud = stored.track?.source == .cloud
        let clipBounds = CloudRallyWindowsKt.rallyWindowsFor(
            preferCloud: cloud, cloud: CloudRallyWindowsKt.cloudRallyWindows(clips: cloudClips, videoId: id),
            device: rallyWindows(done: done?.clips ?? [], stored: stored.clips)
        )
        let notebook = rally.rallyReviews.forVideo(video: id, cloud: cloud)
        let edits = notebook?.playEdits() ?? ""
        let ends = notebook?.endChanges() ?? pendingEnds ?? ""
        let resolved = heatmapSource(done: done, stored: stored.track)
        let updated = await Task.detached(priority: .userInitiated) { () -> HeatmapSource? in
            guard var input = resolved else { return nil }
            input.study = CourtAnalysis(
                near: input.tracks.first { $0.side == .near }?.track,
                far: input.tracks.first { $0.side == .far }?.track,
                fps: input.fps, replay: stored.replay, storedWindows: clipBounds, cloud: cloud, changes: ends, edits: edits
            )
            return input
        }.value
        guard !Task.isCancelled, id == analysisId, version == reloadVersion else { return }
        replay = stored.replay
        replaySource = stored.track?.source
        source = updated
        hasSkeleton = stored.hasSkeleton
        windows = updated?.study?.windows ?? clipBounds
    }

    /// One match's court heatmap, or an honest line saying why there is none.
    ///
    /// In memory if the run is still loaded, from disk otherwise - `reload`
    /// resolves which. A pose run costs minutes to half an hour, so losing its
    /// result to a termination and asking for another one is not an option.
    private func heatmapControls(
        sides: [CourtSide], side: CourtSide, scopes: [HeatmapScope], scope: HeatmapScope
    ) -> some View {
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 0))
            : AnyLayout(HStackLayout(spacing: 8))
        let names = playerNames
        let title: (HeatmapScope) -> String = { $0 == .rallies ? "Rallies only" : $0.label }
        return layout {
            CourtsidePlayerSwitch(sides: sides, selected: side, names: names) {
                review.select($0, names: names)
            }
            if !typeSize.isAccessibilitySize { Spacer(minLength: 0) }
            if scopes.count > 1 {
                CourtsideMenu(
                    options: scopes, selected: scope, name: "Heatmap range",
                    identifier: "heatmap.scope", title: title, select: { review.scope = $0 }
                ) {
                    HStack(spacing: VolleyaSpacing.rowGap) {
                        Text(title(scope))
                        Image(systemName: "chevron.down").foregroundStyle(Volleya.textSecondary)
                    }
                    .volleyaType(VolleyaType.tab)
                    .foregroundStyle(Volleya.text)
                    .frame(minHeight: 44)
                }
                .layoutPriority(1)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, VolleyaGutter.page)
        .padding(.bottom, VolleyaSpacing.rowGap)
    }

    @ViewBuilder
    private var heatmap: some View {
        if let source {
            let side = sideOverride ?? startingSide ?? .near
            let shown = source.tracks.first { $0.side == side } ?? source.tracks[0]
            let scopes = HeatmapScopeKt.heatmapScopes(windows: windows)
            let selectedScope = Courtside.enabled ? review.scope : scope
            let shownScope = scopes.contains(selectedScope) ? selectedScope : scopes[0]
            VStack(spacing: 0) {
                if Courtside.enabled {
                    heatmapControls(sides: trackedSides, side: shown.side, scopes: scopes, scope: shownScope)
                } else {
                    if source.tracks.count > 1 {
                        SideToggle(
                            sides: source.tracks.map(\.side),
                            selected: shown.side,
                            onSelect: { sideOverride = $0 },
                            names: sideNames
                        )
                        // The court's gutter, as on Base and Skeleton: at 16pt this
                        // row stood wider than the section and panel rows above it
                        // and jumped sideways on every switch to Base.
                        .padding(.horizontal, VolleyaGutter.page)
                        .padding(.vertical, 8)
                    }
                    if scopes.count > 1 {
                        VolleyaPillTabs(
                            labels: scopes.map(\.label),
                            selectedIndex: scopes.firstIndex(of: shownScope) ?? 0,
                            onSelect: { scope = scopes[$0] },
                            accessibilityLabel: "Which part of the match",
                            secondary: true
                        )
                        .padding(.horizontal, VolleyaGutter.page)
                        .padding(.top, source.tracks.count > 1 ? 0 : 8)
                        .padding(.bottom, 8)
                    }
                }
                CourtHeatmapView(
                    track: source.study?.player(side: shown.side)?.track ?? shown.track,
                    fps: source.fps,
                    rallies: shownScope == .rallies
                        ? RallyFrames.companion.of(windows: windows, fps: source.fps)
                        : nil,
                    study: source.study, side: shown.side
                )
            }
        } else if downloading || (hasCloudPose && !downloadCompleted && downloadError == nil) {
            VStack(spacing: 12) {
                Text(PlayerInviteCopy.shared.ANALYSIS_DOWNLOADING)
                    .volleyaType(VolleyaType.bodyMedium)
                    .foregroundStyle(Volleya.textSecondary)
                if downloadProgress > 0 {
                    ProgressView(value: Double(downloadProgress), total: 1.0)
                        .tint(Volleya.accent)
                } else {
                    ProgressView()
                        .tint(Volleya.accent)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.horizontal, VolleyaGutter.page)
            .padding(.vertical, 32)
        } else if let downloadError {
            VStack(spacing: 14) {
                Text(downloadError)
                    .volleyaType(VolleyaType.bodyMedium)
                    .foregroundStyle(Volleya.textSecondary)
                    .multilineTextAlignment(.center)
                Button(PlayerInviteCopy.shared.ANALYSIS_RETRY) {
                    self.downloadError = nil
                    self.downloadCompleted = false
                    downloadAttempt += 1
                }
                .buttonStyle(CompactPillButtonStyle(secondary: true, fullTarget: true))
            }
            .frame(maxWidth: .infinity)
            .padding(.horizontal, VolleyaGutter.page)
            .padding(.vertical, 32)
        } else if downloadCompleted {
            PanelMessage(text: "No pose data was found for this match.")
        } else {
            // A run's state lives in memory, so it is gone after a termination.
            // Said plainly rather than drawing an empty court, which would read
            // as a player who never moved.
            PanelMessage(text: "This analysis is no longer loaded. Run it again to see the heatmap.")
        }
    }
}

/// The tracks to draw and the frame rate they were sampled at, which must
/// travel together.
///
/// A list because a cloud analysis carries both players. Returning the pair is
/// still the point: the fps belongs to the tracks it was measured with, and
/// picking each independently paired them by coincidence.
struct HeatmapSource {
    let tracks: [PlayerTrackStore.SideTrack]
    let fps: Double
    var study: CourtAnalysis? = nil
}

/// The two ends of the court, shown only where both were found.
///
/// Each pill is the name of whoever stands at that end, per `names`
/// (`sideToggleLabel`), and "Near" / "Far" while the match does not say which
/// end Home was at. The tracks are assigned by net side, and the coach's own
/// record of which end each player took is what turns a side into a name; the
/// pipeline identifies no one. Names are the coach's own text, so each pill
/// keeps to one line and ends in an ellipsis, and VoiceOver reads the whole
/// name.
///
/// Mirrors androidApp's `SideToggle` in HeatmapPanel.kt, label for label.
struct SideToggle: View {
    let sides: [CourtSide]
    let selected: CourtSide
    let onSelect: (CourtSide) -> Void
    let names: CourtSideNames?

    var body: some View {
        if Courtside.enabled {
            CourtsidePlayerSwitch(sides: sides, selected: selected, names: names, select: onSelect)
                .frame(maxWidth: .infinity, alignment: .leading)
        } else {
            VolleyaPillTabs(
                labels: sides.map { CourtSideNamesKt.sideToggleLabel(side: $0, names: names) },
                selectedIndex: max(0, sides.firstIndex(of: selected) ?? 0),
                onSelect: { onSelect(sides[$0]) },
                accessibilityLabel: "Which player",
                // Secondary: the row belongs to the panel it sits in, under the
                // Analysis section's own panel row.
                secondary: true,
                singleLine: true
            )
        }
    }
}

/// Which track a heatmap should draw: the one still in memory, the one on disk,
/// or neither. Port of Android's `heatmapSource`.
///
/// A finished run is preferred, but only when it actually carries samples. A run
/// that asked for no pose metric completes with an EMPTY `PlayerTrack`, and the
/// runner only writes one to disk when there are samples, so preferring the
/// in-memory run blindly would replace a perfectly good stored heatmap with "No
/// pose data for this video." Court marking seeds its metrics to rally clips
/// alone, so a pose-less run is the DEFAULT: "pose last week, clips today, open
/// the heatmap" is an ordinary coach path, not a corner.
///
/// Second, quieter consequence, kept deliberately. An empty track also means a
/// pose run that found nobody on the near court, and such a run saves nothing.
/// So a coach who waits on that run sees the PREVIOUS run's heatmap rather than
/// "The player was not found...". The alternative is discarding a good heatmap
/// because a later run failed, which is worse; the run's own outcome is reported
/// where runs are reported, not here.
///
/// Returning the pair is the point: the fps belongs to the track it was measured
/// with, and picking each independently paired them by coincidence.
func heatmapSource(
    done: LocalAnalysisState.Done?,
    stored: PlayerTrackStore.Stored?
) -> HeatmapSource? {
    // Only sides anyone was actually found on. A toggle whose second option
    // draws an empty court is a control that cannot usefully be actuated.
    var fromDisk: HeatmapSource?
    if let stored {
        let drawable = stored.tracks.filter { !$0.track.samples.isEmpty }
        if !drawable.isEmpty { fromDisk = HeatmapSource(tracks: drawable, fps: stored.fps) }
    }
    // Never borrow a second player or a clock from a different analysis run.
    if stored?.source == .cloud, let fromDisk { return fromDisk }
    guard let done else { return fromDisk }
    var tracks = [PlayerTrackStore.SideTrack]()
    if !done.playerTrack.samples.isEmpty {
        tracks.append(PlayerTrackStore.SideTrack(side: .near, track: done.playerTrack))
    }
    if let far = done.farTrack, !far.samples.isEmpty {
        tracks.append(PlayerTrackStore.SideTrack(side: .far, track: far))
    }
    return tracks.isEmpty ? fromDisk : HeatmapSource(tracks: tracks, fps: done.fps)
}

/// The rallies a run cut, as the spans the base positions are measured over.
/// Port of the `remember` in Android's `BasePositionPanel`.
///
/// A run still in memory may carry clips the sidecar on disk does not yet hold,
/// so it wins - but only when it actually cut some. A run asked for pose alone
/// completes with NO clips, and preferring it blindly would drop the windows a
/// previous run left behind, which is the same shape of mistake `heatmapSource`
/// exists to avoid on the track.
///
/// Clips recovered by filename have no bounds and reach `basePositions` as
/// unbounded windows, which it skips. That is the honest outcome: the panel says
/// the windows were not kept rather than measuring a median over the whole match
/// and calling it a rally.
func rallyWindows(done: [PlayerTrackStore.Clip], stored: [PlayerTrackStore.Clip]) -> [RallyWindow] {
    (done.isEmpty ? stored : done).map {
        RallyWindow(index: Int32($0.index), startSeconds: $0.startSeconds, endSeconds: $0.endSeconds)
    }
}

private struct PlayReviewButton: View {
    let study: CourtAnalysis
    let book: RallyNotebook
    let replay: CourtReplay?
    let canEdit: Bool
    let saved: () -> Void
    @State private var review: PlayReview?
    @State private var open = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let review, !review.choices.isEmpty || !review.unmatched.isEmpty {
                let count = review.unmatched.count
                Button { open = true } label: {
                    HStack {
                        if Courtside.enabled { Image(systemName: "slider.horizontal.3") }
                        Text(count == 0 ? review.title : "\(review.title) · \(count) unmatched")
                        if Courtside.enabled { Spacer(); Image(systemName: "chevron.right") }
                    }
                    .frame(minHeight: 44)
                    .courtsidePanel(inset: 12)
                }
                    .padding(.vertical, Courtside.enabled ? 12 : 0)
                    .padding(.horizontal, VolleyaGutter.page)
                    .sheet(isPresented: $open) {
                        PlayReviewSheet(review: review) {
                            open = false
                            saved()
                        }
                    }
            }
        }
        .task {
            let result = await Task.detached(priority: .userInitiated) { [study, book, replay, canEdit] in
                PlayReview(study: study, book: book, replay: replay, canEdit: canEdit)
            }.value
            if !Task.isCancelled { review = result }
        }
    }
}

private struct PlayReviewSheet: View {
    let review: PlayReview
    let saved: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var choice: PlayChoice?
    @State private var from: UnmatchedCall?
    @State private var to: CallCandidate?
    @State private var failed = false

    var body: some View {
        NavigationStack {
            Form {
                if let choice {
                    PlayTimeFields(review: review, choice: choice, saved: saved)
                } else {
                    if !review.unmatched.isEmpty {
                        Section("Unmatched calls") {
                            Text("Review the old time and choose an available replay rally. Each move requires confirmation.")
                            ForEach(review.unmatched, id: \.key) { old in
                                Text(old.label).volleyaType(VolleyaType.titleMedium)
                                if old.candidates.isEmpty {
                                    Text("No nearby unlabelled rally. This call stays saved.")
                                }
                                ForEach(old.candidates, id: \.key) { candidate in
                                    Button(candidate.label) { from = old; to = candidate }
                                }
                            }
                        }
                    }
                    if !review.choices.isEmpty {
                        Section("Play times") {
                            ForEach(review.choices, id: \.index) { row in
                                Button(row.label) { choice = row }
                            }
                        }
                    }
                }
                if failed { Text("Could not save. Reopen the match and try again.").foregroundStyle(.red) }
            }
            .scrollContentBackground(Courtside.enabled ? .hidden : .automatic)
            .background(Courtside.enabled ? Courtside.canvas : Color.clear)
            .navigationTitle(choice?.label ?? review.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(choice == nil ? "Close" : "Back") {
                        if choice == nil { dismiss() } else { choice = nil }
                    }
                }
            }
            .alert("Move saved call?", isPresented: Binding(get: { to != nil }, set: { if !$0 { to = nil } }),
                   presenting: to) { target in
                Button("Move call") {
                    if let from, review.move(from: from.key, to: target.key) { saved() }
                    else { failed = true }
                }
                Button("Cancel", role: .cancel) {}
            } message: { target in
                Text("\(from?.label ?? "")\nMove to \(target.label)?")
            }
        }
    }
}

private struct PlayTimeFields: View {
    let review: PlayReview
    let choice: PlayChoice
    let saved: () -> Void
    @State private var start = ""
    @State private var end = ""
    @State private var reset = false
    @State private var preview: PlayPreview?
    @State private var failed = false

    private struct Input: Equatable {
        let start: String
        let end: String
        let reset: Bool
    }
    @State private var computed: Input?

    var body: some View {
        let input = Input(start: start, end: end, reset: reset)
        Section {
            Text(review.explanation)
            if !reset {
                LabeledContent("Start in seconds") {
                    TextField("Start", text: $start).keyboardType(.decimalPad).multilineTextAlignment(.trailing)
                }
                LabeledContent("End in seconds") {
                    TextField("End", text: $end).keyboardType(.decimalPad).multilineTextAlignment(.trailing)
                }
            }
            if let label = choice.resetLabel {
                Button(reset ? "Keep editing" : label) { reset.toggle() }
            }
            if let preview, computed == input {
                Text(CourtSummaryKt.playPreviewText(preview: preview)).volleyaType(VolleyaType.titleMedium)
                Button(reset ? "Confirm reset" : "Apply times") {
                    if review.applyPreview(preview: preview) { saved() } else { failed = true }
                }
            } else {
                Text("Change the times within the recording. Keep rallies and changes of ends separate.")
            }
            if failed { Text("Could not save. Reopen the match and try again.").foregroundStyle(.red) }
        } header: {
            Text(choice.label)
        }
        .onAppear { start = choice.start; end = choice.end }
        .task(id: input) {
            let id = choice.index
            let result = await Task.detached(priority: .userInitiated) { [review] in
                review.preview(index: id, start: input.start, end: input.end, reset: input.reset)
            }.value
            if !Task.isCancelled { preview = result; computed = input }
        }
    }
}
