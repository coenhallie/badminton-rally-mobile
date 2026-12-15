import Shared
import SwiftUI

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
    var hasCloudPose: Bool = false
    var onCloudPoseInstalled: (() -> Void)? = nil
    var currentUserId: String? = nil
    var otherPartyLabel: String? = nil
    var isCoach: Bool = true
    var onSyncDrills: (() -> Void)? = nil

    @State private var chosen: AnalyticsPanel?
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
    @State private var side: CourtSide = .near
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
    private var panel: AnalyticsPanel {
        if let chosen, panels.contains(chosen) { return chosen }
        return panels.first ?? .heatmap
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
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if !diskLoaded {
                    ProgressView().frame(maxWidth: .infinity)
                } else {
                    if panels.count > 1 {
                        ShuttlPillTabs(
                            labels: panels.map(\.label),
                            selectedIndex: panels.firstIndex(of: panel) ?? 0,
                            onSelect: { chosen = panels[$0] },
                            accessibilityLabel: MatchPageCopy.shared.ANALYSIS_PANELS,
                            // Secondary: this row is Analysis's own, under the
                            // page's section row, and must not read as its peer.
                            secondary: true
                        )
                        // No top padding, here or on the heading below: the gap
                        // under the page's section row is the stack's, below.
                        .padding(.horizontal, ShuttlGutter.page)
                        .padding(.bottom, 16)
                    } else {
                        // Styled as a small uppercase section label, not as a title:
                        // the label sits under the page's own section row, and two
                        // treatments of the same thing there reads as two different
                        // kinds of heading.
                        Text(MatchPageCopy.shared.HEATMAP_HEADING)
                            .shuttlType(ShuttlType.labelSmall)
                            .foregroundStyle(Shuttl.textSecondary)
                            .padding(.horizontal, ShuttlGutter.page)
                            .padding(.bottom, 12)
                    }
                    switch panel {
                    case .heatmap:
                        heatmap
                    case .replay:
                        if let replay {
                            if let localAnalysis, hasSkeleton {
                                SkeletonPanel(
                                    entryId: analysisId, videoRelativePath: entry?.uri, runner: localAnalysis,
                                    prefs: rally.playbackPrefs, racketArmPrefs: rally.racketArmPrefs,
                                    sideNames: sideNames, replay: replay, replaySource: replaySource
                                )
                                .id(analysisId)
                            } else {
                                StandaloneReplay(replay: replay)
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
                                sideNames: sideNames
                            )
                        }
                    case .base:
                        BasePositionPanel(source: source, windows: windows, sideNames: sideNames)
                    case .drills:
                        ExercisesPanel(
                            source: source,
                            windows: windows,
                            sideNames: sideNames,
                            drillProgress: rally.drillProgress,
                            matchId: analysisId,
                            currentUserId: currentUserId,
                            otherPartyLabel: otherPartyLabel,
                            isCoach: isCoach,
                            onSyncDrills: onSyncDrills
                        )
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            // The page's `sectionGap`, inside the scroll rather than above it
            // as the other sections take it: a pill row at the scroll view's
            // top edge lost the upper half of its 44pt target, since nothing
            // outside a scroll view's bounds takes a touch.
            .padding(.top, MatchPageLayout.sectionGap)
        }
        .background(Shuttl.bg)
        // One task keyed on `analysisId` (never two `.task(id:)` with the same
        // id, which races in SwiftUI): reads disk immediately, then watches the
        // clip cache so cloud runs landing after open bring in the Base panel.
        .task(id: analysisId) {
            chosen = nil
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
            guard diskLoaded, source == nil, hasCloudPose, !downloading, !downloadCompleted, downloadError == nil else { return }
            downloading = true
            downloadProgress = 0
            let runner = localAnalysis
            let videoId = analysisId
            do {
                let err = try await AnalyzeCoordinatorIosKt.installCloudPoseOrMessage(
                    rally: rally,
                    videoId: videoId,
                    onProgress: { frac in
                        let v = frac.floatValue
                        Task { @MainActor in downloadProgress = v }
                    },
                    saveCloudAnalysis: { id, outcome in
                        try? runner?.saveCloudAnalysis(entryId: id, outcome: outcome)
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

        guard !Task.isCancelled, id == analysisId else { return }
        replay = stored.replay
        replaySource = stored.track?.source
        source = heatmapSource(done: done, stored: stored.track)
        hasSkeleton = stored.hasSkeleton
        // One source for the whole section. A median taken over one run's rally
        // boundaries and plotted from another run's track is two answers on one
        // court, so whichever run `heatmapSource` drew also supplies the windows.
        windows = CloudRallyWindowsKt.rallyWindowsFor(
            preferCloud: stored.track?.source == .cloud,
            cloud: CloudRallyWindowsKt.cloudRallyWindows(clips: cloudClips, videoId: id),
            device: rallyWindows(done: done?.clips ?? [], stored: stored.clips)
        )
    }

    /// One match's court heatmap, or an honest line saying why there is none.
    ///
    /// In memory if the run is still loaded, from disk otherwise - `reload`
    /// resolves which. A pose run costs minutes to half an hour, so losing its
    /// result to a termination and asking for another one is not an option.
    @ViewBuilder
    private var heatmap: some View {
        if let source {
            let shown = source.tracks.first { $0.side == side } ?? source.tracks[0]
            let scopes = HeatmapScopeKt.heatmapScopes(windows: windows)
            let shownScope = scopes.contains(scope) ? scope : scopes[0]
            VStack(spacing: 0) {
                if source.tracks.count > 1 {
                    SideToggle(
                        sides: source.tracks.map(\.side),
                        selected: shown.side,
                        onSelect: { side = $0 },
                        names: sideNames
                    )
                    // The court's gutter, as on Base and Skeleton: at 16pt this
                    // row stood wider than the section and panel rows above it
                    // and jumped sideways on every switch to Base.
                    .padding(.horizontal, ShuttlGutter.page)
                    .padding(.vertical, 8)
                }
                if scopes.count > 1 {
                    // Under Near | Far rather than beside it, so that row keeps
                    // the full width it has on Base and does not change size on
                    // a switch between the two.
                    ShuttlPillTabs(
                        labels: scopes.map(\.label),
                        selectedIndex: scopes.firstIndex(of: shownScope) ?? 0,
                        onSelect: { scope = scopes[$0] },
                        accessibilityLabel: "Which part of the match",
                        secondary: true
                    )
                    .padding(.horizontal, ShuttlGutter.page)
                    .padding(.top, source.tracks.count > 1 ? 0 : 8)
                    .padding(.bottom, 8)
                }
                CourtHeatmapView(
                    track: shown.track,
                    fps: source.fps,
                    rallies: shownScope == .rallies
                        ? RallyFrames.companion.of(windows: windows, fps: source.fps)
                        : nil
                )
            }
        } else if downloading || (hasCloudPose && !downloadCompleted && downloadError == nil) {
            VStack(spacing: 12) {
                Text(PlayerInviteCopy.shared.ANALYSIS_DOWNLOADING)
                    .shuttlType(ShuttlType.bodyMedium)
                    .foregroundStyle(Shuttl.textSecondary)
                if downloadProgress > 0 {
                    ProgressView(value: Double(downloadProgress), total: 1.0)
                        .tint(Shuttl.accent)
                } else {
                    ProgressView()
                        .tint(Shuttl.accent)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.horizontal, ShuttlGutter.page)
            .padding(.vertical, 32)
        } else if let downloadError {
            VStack(spacing: 14) {
                Text(downloadError)
                    .shuttlType(ShuttlType.bodyMedium)
                    .foregroundStyle(Shuttl.textSecondary)
                    .multilineTextAlignment(.center)
                Button(PlayerInviteCopy.shared.ANALYSIS_RETRY) {
                    self.downloadError = nil
                    self.downloadCompleted = false
                    downloadAttempt += 1
                }
                .buttonStyle(CompactPillButtonStyle(secondary: true, fullTarget: true))
            }
            .frame(maxWidth: .infinity)
            .padding(.horizontal, ShuttlGutter.page)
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
        ShuttlPillTabs(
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
