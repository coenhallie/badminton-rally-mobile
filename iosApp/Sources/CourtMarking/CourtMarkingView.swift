import Shared
import SwiftUI
import UIKit

struct CourtMarkingRoute: Hashable {
    let entryId: String
}

/// Which of the two setup steps is on screen.
///
/// Android's `SetupStep`, and the same two: the court is marked, then what the
/// run should produce is chosen. Split rather than stacked because the mapping
/// step wants the whole screen for a video frame and the options step wants a
/// scrolling column.
private enum SetupStep {
    case mapping
    case options

    var title: String {
        switch self {
        case .mapping: return "Court mapping"
        case .options: return "What to analyze"
        }
    }
}

struct CourtMarkingView: View {
    let rally: RallyApp
    let analyze: AnalyzeCoordinator
    /// The on-device pipeline, or nil where only the cloud is offered.
    ///
    /// Optional rather than always present so a build with no ONNX graphs
    /// staged - CI's, and any checkout that has not run the export scripts -
    /// shows one button rather than a second that fails on the tap.
    let localAnalysis: LocalAnalysisRunner?
    let entryId: String
    @Environment(\.dismiss) private var dismiss
    @State private var step: SetupStep = .mapping
    @State private var courtFrame: CourtFrame? = nil
    /// Start with full replay when the pose graph is available. Every
    /// metric remains individually optional in the existing picker.
    @State private var metrics: Set<AnalysisMetric> = ModelCatalog.path(.pose) == nil
        ? [.rallyClips] : [.rallyClips, .playerMovement, .skeletonPlayback]
    @State private var throughput: DeviceThroughput = DeviceThroughput(
        baseMsPerFrame: DeviceThroughput.companion.SEED_BASE_MS,
        poseMsPerFrame: DeviceThroughput.companion.SEED_POSE_MS,
        cutMsPerClipSecond: DeviceThroughput.companion.SEED_CUT_MS,
        measured: false
    )
    @State private var frame: UIImage? = nil
    @State private var marking: CourtMarkingState? = nil
    /// Whether the marks on screen are the ones the last run used, untouched.
    ///
    /// Set when the screen opens on them and cleared by the first edit: Undo,
    /// Clear, moving a point or Find court. Picking a point up to move it is
    /// not an edit yet. androidApp keeps the same flag in `CourtMarkingUiState`.
    @State private var showsSavedMarks = false
    /// Where the court finder stands, which the instruction line and the note
    /// say. androidApp keeps the same in `CourtMarkingUiState.status`, and the
    /// functions below mirror its `CourtMarkingViewModel` one for one.
    @State private var finderStatus: CourtFinderStatus = .idle
    /// The finder call in flight, if any. An edit by the coach cancels it: his
    /// hand wins over an answer about a marking he has since changed, and the
    /// busy line would otherwise stand in for the instruction he needs while
    /// he taps. The search itself cannot be stopped, so every answer checks
    /// for the cancel before it touches the screen.
    @State private var finderTask: Task<Void, Never>? = nil
    /// The court's lines through the marking, fitted once per marking rather
    /// than on every body evaluation (each pinch frame is one): androidApp's
    /// `remember(marking)`.
    @State private var courtLinesCache = CourtLinesCache()
    @State private var error: String? = nil
    /// Whether the "what each run produces" sheet is up.
    @State private var showCapabilities = false
    @State private var scale: CGFloat = 1
    @State private var offset: CGSize = .zero
    @State private var lastPanTranslation: CGSize = .zero
    @GestureState private var magnifyFrom: CGFloat = 1
    @GestureState private var isPanning = false
    @State private var loadAttempt = 0
    @State private var showDiscardAlert = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @ScaledMetric(relativeTo: .body) private var helpRingSize: CGFloat = 26

    /// True when leaving Step 1 would silently discard court points the coach
    /// placed or edited in this session.
    private var shouldConfirmBack: Bool {
        step == .mapping && !(marking?.points.isEmpty ?? true) && !showsSavedMarks
    }

    var body: some View {
        VStack(spacing: 0) {
            if let error {
                // At the page gutter, as androidApp's CourtMarkingScreen puts it.
                VStack(spacing: 16) {
                    ErrorBanner(message: error)
                    Button("Retry") {
                        self.error = nil
                        loadAttempt += 1
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    .frame(maxWidth: 160)
                }
                .padding(VolleyaGutter.page)
                Spacer()
            } else if step == .options, let courtFrame, let marking, marking.isComplete {
                optionsStep(courtFrame: courtFrame, marking: marking)
            } else if let frame, let marking {
                content(frame: frame, marking: marking)
            } else {
                Spacer()
                ProgressView()
                Spacer()
            }
        }
        .navigationTitle(step.title)
        .navigationBarTitleDisplayMode(.inline)
        // Without this the bar is transparent and whatever is at the top of the
        // VStack runs up behind the title and the status bar. Seen on the
        // simulator with the error banner: a video whose file has gone paints
        // the whole top of the screen red, "Court mapping" included.
        .volleyaNavigationBarBackground()
        // The system back button REPLACED on the options step (returns to
        // mapping) and on mapping once unsaved points exist (confirms discard).
        .navigationBarBackButtonHidden(step == .options || shouldConfirmBack)
        .toolbar {
            // Back out of the options step to the mapping step rather than off
            // the screen, which is what Android's BackHandler does. Without it
            // the only way to change a mark after reaching the options is to
            // leave and start again.
            if step == .options {
                ToolbarItem(placement: .topBarLeading) {
                    Button {
                        step = .mapping
                    } label: {
                        Image(systemName: "chevron.left")
                    }
                    .accessibilityLabel("Back to court mapping")
                }
            } else if shouldConfirmBack {
                ToolbarItem(placement: .topBarLeading) {
                    Button {
                        showDiscardAlert = true
                    } label: {
                        Image(systemName: "chevron.left")
                    }
                    .accessibilityLabel("Back")
                }
            }
        }
        .alert("Discard court marks?", isPresented: $showDiscardAlert) {
            Button("Keep marking", role: .cancel) {}
            Button("Discard", role: .destructive) {
                cancelFinder()
                dismiss()
            }
        } message: {
            Text("You have placed \(marking?.points.count ?? 0) court points that haven't been saved yet.")
        }
        .task(id: loadAttempt) { await loadFrame() }
        .onDisappear { cancelFinder() }
    }

    private func loadFrame() async {
        guard marking == nil, error == nil else { return }
        guard let entry = rally.localVideos.get(id: entryId) else {
            dismiss()
            return
        }
        do {
            let loaded = try await CourtFrameLoader.loadFirstFrame(relativePath: entry.uri)
            courtFrame = loaded
            frame = loaded.image
            // Opened on the marks this entry was analysed with last time,
            // when it has any. They are persisted before either pipeline
            // starts and were read back by nothing, so a second run over a
            // video - cloud after device, a different metric set, a retry
            // that falls through to here - meant placing all twelve again.
            let restored = loaded.marking(restoring: entry.keypoints)
            marking = restored
            showsSavedMarks = restored.isComplete
            // What this phone has learned about itself, if anything. Read
            // here rather than in the selector so the selector stays a view
            // over values it is given.
            throughput = rally.deviceThroughput.throughput.value
            // Saved marks are what the coach used last time: opening on
            // them is a review, and the finder stays out of it unless he
            // asks (Find court).
            if restored.points.isEmpty { findOnOpening() }
        } catch {
            self.error = error.localizedDescription   // "Couldn't extract video frame"
        }
    }

    @ViewBuilder
    private func content(frame: UIImage, marking: CourtMarkingState) -> some View {
        // The frame is pinned to the top of the step at a height fixed by its
        // aspect ratio and the width, capped at `frameMaxShare` of the step,
        // and everything under it scrolls; Continue is pinned under that. The
        // frame used to be centred in a flexible GeometryReader, so it moved
        // whenever the text below it changed height: a note appearing, a
        // selection instruction wrapping to two lines, Continue appearing. A
        // point picked up to move then slid under the finger about to tap its
        // new spot. androidApp's MappingStep lays the step out the same way,
        // with the same cap, measured over the same region (Continue excluded).
        GeometryReader { geo in
            let aspect = CGFloat(truncating: marking.videoWidth as NSNumber)
                / CGFloat(truncating: marking.videoHeight as NSNumber)
            let displayW = min(geo.size.width, geo.size.height * Self.frameMaxShare * aspect)
            let displayH = displayW / aspect
            let displaySize = CGSize(width: displayW, height: displayH)
            VStack(spacing: 0) {
                ZStack(alignment: .topLeading) {
                    frameCanvas(frame: frame, marking: marking, displaySize: displaySize)
                        .frame(width: displayW, height: displayH)
                        .scaleEffect(scale, anchor: .topLeading)
                        .offset(offset)
                }
                .frame(width: displayW, height: displayH)
                .clipped()
                .contentShape(Rectangle())
                // Every gesture goes on the FRAME-SIZED view, before anything
                // that lays it out in a larger space (the centring below), and
                // the order is the whole point: a gesture attached after a
                // modifier that fills its parent reports locations in the
                // parent's space while `place` reads them as the frame's. That
                // was a shipped bug with `.position`: every mark landed the
                // letterbox inset too low, and the near half of the court could
                // not be marked at all.
                .gesture(tapGesture(displaySize: displaySize))
                .simultaneousGesture(magnifyGesture(displaySize: displaySize))
                .simultaneousGesture(panGesture(displaySize: displaySize))
                .onChange(of: isPanning) { _, active in
                    if !active { lastPanTranslation = .zero }
                }
                .overlay(alignment: .topTrailing) {
                    if scale > 1.01 {
                        Button {
                            withAnimation(reduceMotion ? nil : .spring(response: 0.25, dampingFraction: 0.85)) {
                                scale = 1
                                offset = .zero
                            }
                        } label: {
                            Text("Reset zoom")
                                .volleyaType(VolleyaType.labelSmall)
                                .foregroundStyle(VolleyaVideoOverlay.text)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .background(VolleyaVideoOverlay.scrim, in: Capsule())
                                .frame(minWidth: VolleyaTarget.minimum, minHeight: VolleyaTarget.minimum)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .padding(.trailing, 8)
                        .padding(.top, 4)
                        .accessibilityLabel("Reset zoom")
                    }
                }
                .frame(maxWidth: .infinity)

                ScrollView {
                    VStack(spacing: 0) {
                        instructionRow(marking: marking)
                        // Above the guide, not below it: over saved marks the
                        // guide is asking him to tap landmarks that are already
                        // down, and this is the line that says why they are.
                        // Which note wins is shared with androidApp.
                        if let note = finderStatus.screenNote(
                            marking: marking, showsSavedMarks: showsSavedMarks
                        ) {
                            setupNote(note)
                                .padding(.horizontal, 16)
                                .padding(.top, 10)
                        }
                        SchematicCourtGuide(placedCount: Int(marking.points.count))
                            .padding(.top, 12)

                        // Undo | Clear in equal halves, Find court on a row of
                        // its own under them, as androidApp lays it out: a
                        // third of a narrow phone is too little for its label.
                        VStack(spacing: 8) {
                            HStack(spacing: 8) {
                                Button("Undo") { onUndo() }
                                    .buttonStyle(SecondaryPillButtonStyle())
                                    .disabled(marking.points.isEmpty)
                                Button("Clear") { onClear() }
                                    .buttonStyle(SecondaryPillButtonStyle())
                                    .disabled(marking.points.isEmpty)
                            }
                            Button(CourtMarkingSpec.shared.FIND_COURT) { onFindCourt() }
                                .buttonStyle(SecondaryPillButtonStyle())
                                .disabled(finderStatus.isBusy)
                        }
                        .padding(.horizontal, 16)
                        .padding(.vertical, 16)
                    }
                }
            }
        }

        // Drawn whatever the count, and disabled until the twelve are down,
        // as androidApp does: a button that materialises under a finger is how
        // the wrong thing gets pressed, and its arrival changed the height the
        // frame was laid out in. Disabled too while the finder works: its
        // answer would replace the marks under the options step. Continue
        // cancels it as well, so nothing can land on marks the coach has left.
        Button("Continue") {
            cancelFinder()
            step = .options
        }
            .buttonStyle(PrimaryButtonStyle())
            .disabled(!(marking.isComplete && finderStatus.allowsContinue))
            .padding(.horizontal, 16)
            .padding(.bottom, 16)
    }

    /// A line about this video or its marks, on either step. It never blocks
    /// the button under it.
    private func setupNote(_ text: String) -> some View {
        Text(text)
            .volleyaType(VolleyaType.bodySmall)
            .foregroundStyle(Volleya.textTertiary)
            .frame(maxWidth: .infinity, alignment: .leading)
    }

    // MARK: - Step two: what the run should produce

    @ViewBuilder
    private func optionsStep(courtFrame: CourtFrame, marking: CourtMarkingState) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .firstTextBaseline) {
                    Text("What to analyze")
                        .volleyaType(VolleyaType.headlineLarge)
                        .foregroundStyle(Volleya.textHeading)
                    Spacer(minLength: 8)
                    // On the header rather than on either button: the question
                    // it answers is "what is the difference between these two",
                    // which is about the pair.
                    Button { showCapabilities = true } label: {
                        Text("?")
                            .volleyaType(VolleyaType.labelMedium)
                            .foregroundStyle(Volleya.textTertiary)
                            .frame(width: helpRingSize, height: helpRingSize)
                            .overlay(Circle().stroke(Volleya.textTertiary, lineWidth: 1))
                            // 44pt minimum touch target; the ring scales cleanly with Dynamic Type.
                            .frame(minWidth: VolleyaTarget.minimum, minHeight: VolleyaTarget.minimum)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("What each run produces")
                }
                .padding(.top, 16)
                Text(AnalysisCapabilityKt.METRIC_PICKER_LINE)
                    .volleyaType(VolleyaType.bodySmall)
                    .foregroundStyle(Volleya.textTertiary)
                    .padding(.top, 8)
                if let note = LocalVideoLimits.shared.lowResolutionNote(
                    width: marking.videoWidth, height: marking.videoHeight
                ) {
                    setupNote(note).padding(.top, 12)
                }
                MetricSelector(
                    frames: courtFrame.frameCount,
                    fps: courtFrame.fps,
                    selected: metrics,
                    throughput: throughput,
                    onToggle: { metric in
                        if metrics.contains(metric) { metrics.remove(metric) } else { metrics.insert(metric) }
                    }
                )
                .padding(.top, 22)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 16)
            .padding(.bottom, 16)
        }

        // Two buttons rather than one with a toggle: the point is to run the
        // same video through both pipelines back to back and compare, and a
        // toggle adds a step to every comparison.
        VStack(spacing: 10) {
            Button("Analyze in cloud") { start(onDevice: false, marking: marking) }
                .buttonStyle(PrimaryButtonStyle())
            if ModelCatalog.canAnalyseOnDevice && localAnalysis != nil {
                Button("Analyze on device") { start(onDevice: true, marking: marking) }
                    .buttonStyle(SecondaryPillButtonStyle())
                    .disabled(metrics.isEmpty)
            }
        }
        .padding(.horizontal, 16)
        .padding(.bottom, 16)
        .sheet(isPresented: $showCapabilities) { CapabilitySheet() }
    }

    private func start(onDevice: Bool, marking: CourtMarkingState) {
        let keypoints = marking.toCourtKeypoints()
        if onDevice, ModelCatalog.canAnalyseOnDevice, let localAnalysis, let entry = rally.localVideos.get(id: entryId) {
            // Saved first, as Android does and as the cloud run does inside
            // `startAnalysis`: a device run never moves the stage off LOCAL, so
            // the saved court is what tells the match list this court is
            // marked. It also prefills the marking screen for the next run.
            rally.localVideos.setKeypoints(id: entryId, keypoints: keypoints)
            localAnalysis.start(
                entryId: entryId,
                videoPath: LocalVideoFiles.resolve(relativePath: entry.uri).path,
                keypoints: keypoints,
                metrics: metrics
            )
        } else {
            analyze.startAnalysis(entryId: entryId, keypoints: keypoints)
        }
        dismiss()
    }

    private func tapGesture(displaySize: CGSize) -> some Gesture {
        SpatialTapGesture().onEnded { value in
            let p = CourtTapMath.inverse(
                tapX: value.location.x, tapY: value.location.y,
                offsetX: offset.width, offsetY: offset.height, scale: scale
            )
            guard p.x >= 0, p.y >= 0, p.x <= displaySize.width, p.y <= displaySize.height else { return }
            onTap(p, displaySize: displaySize)
        }
    }

    // MARK: - Marking and the court finder

    /// The most of the step the frame may take: androidApp's FRAME_MAX_SHARE.
    /// Only a portrait video reaches it; a landscape one is width-limited.
    private static let frameMaxShare: CGFloat = 0.62

    /// A point's dot on a complete marking, radius and ring width in points,
    /// at any zoom. androidApp's COMPLETE_DOT_RADIUS and COMPLETE_DOT_RING.
    private static let completeDotRadius: CGFloat = 5
    private static let completeDotRing: CGFloat = 1.5

    /// The swatch before an instruction that names a point.
    private static let swatchSize: CGFloat = 10

    /// A tap at `p`, in the un-zoomed display units of `displaySize`, which
    /// is what `place` maps from: places the next point, or on a complete
    /// marking picks a point up or moves it (`CourtMarkingState.tap`).
    ///
    /// Any tap while the finder works cancels it, one that only selects a
    /// point or lands on none included, as androidApp's `onTap`: a late
    /// answer would replace the points under the coach and drop a selection
    /// he just made.
    private func onTap(_ p: CGPoint, displaySize: CGSize) {
        guard let before = marking else { return }
        if finderStatus.isBusy { cancelFinder() }
        // A point's reach (22 pt) and the selected point's cancel (6 pt) are
        // that far on screen at any zoom, so in the un-zoomed units `p` is in,
        // they shrink as the frame is zoomed in.
        let spec = CourtMarkingSpec.shared
        let after = before.tap(
            displayX: Float(p.x), displayY: Float(p.y),
            displayWidth: Float(displaySize.width), displayHeight: Float(displaySize.height),
            hitRadiusDisplay: spec.SELECT_RADIUS / Float(scale),
            cancelRadiusDisplay: spec.CANCEL_RADIUS / Float(scale)
        )
        if after == before { return }
        let edited = after.points != before.points
        marking = after
        if edited {
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
            showsSavedMarks = false
            finderStatus = finderStatus.afterEdit(marking: after)
        }
        if after.justReachedFourCorners(previous: before) { completeFromCorners(after.points) }
    }

    private func onUndo() {
        cancelFinder()
        marking = marking?.undo()
        showsSavedMarks = false
        finderStatus = .idle
    }

    private func onClear() {
        cancelFinder()
        marking = marking?.clear()
        showsSavedMarks = false
        finderStatus = .idle
    }

    /// Find court: the finder on demand, replacing whatever is marked (saved
    /// marks included) as one step Undo reverses. Nothing found leaves the
    /// marking alone, and says so: `.findFailed` over marks, `.notFound` (tap
    /// the corners) over none. Ignored while the finder is already working.
    private func onFindCourt() {
        guard marking != nil, !finderStatus.isBusy else { return }
        runFinder(.finding) { image in
            let finding = await CourtFinderBridge.find(image, call: "find on demand")
            guard !Task.isCancelled, let marking else { return }
            apply(CourtAutoMarkingKt.afterFindCourt(marking: marking, finding: finding))
        }
    }

    /// The finder on an empty marking, as the screen opens. A tap before it
    /// answers wins: a court found after the coach started by hand is
    /// discarded (`afterOpeningFind`).
    private func findOnOpening() {
        runFinder(.finding) { image in
            let finding = await CourtFinderBridge.find(image, call: "find")
            guard !Task.isCancelled, let marking else { return }
            apply(CourtAutoMarkingKt.afterOpeningFind(marking: marking, finding: finding))
        }
    }

    /// The fourth corner was just tapped: ask the finder to complete the court
    /// from `corners`. Applied only onto those same four taps; anything the
    /// coach did in between wins. Undo afterwards gives the four taps back.
    private func completeFromCorners(_ corners: [CourtPoint]) {
        runFinder(.aligning) { image in
            let finding = await CourtFinderBridge.fromCorners(image, corners: corners)
            guard !Task.isCancelled else { return }
            guard let marking else {
                finderStatus = .idle
                return
            }
            let outcome = CourtAutoMarkingKt.afterCorners(marking: marking, corners: corners, finding: finding)
            if outcome.edited && outcome.marking.isComplete {
                UINotificationFeedbackGenerator().notificationOccurred(.success)
            }
            apply(outcome)
        }
    }

    /// The screen after a finder answer, by the shared rules androidApp
    /// applies too. An applied answer is an edit, which ends the saved-marks
    /// note.
    private func apply(_ outcome: CourtFinderOutcome) {
        marking = outcome.marking
        finderStatus = outcome.status
        if outcome.edited { showsSavedMarks = false }
    }

    /// Starts `work` on the frame on screen with the status `busy`, in place
    /// of any call already in flight.
    ///
    /// `work` must check `Task.isCancelled` after the finder answers: the
    /// search runs on a detached task that a cancel does not stop, so without
    /// the check a cancelled answer would land over whatever came after it.
    private func runFinder(_ busy: CourtFinderStatus, _ work: @escaping @MainActor (CGImage) async -> Void) {
        cancelFinder()
        guard let image = courtFrame?.cgImage else { return }
        finderStatus = busy
        finderTask = Task { await work(image) }
    }

    private func cancelFinder() {
        finderTask?.cancel()
        finderTask = nil
        if finderStatus.isBusy { finderStatus = .idle }
    }

    /// Clamps a topLeading-anchored zoomed pan offset so the court frame never
    /// slides out of the viewport.
    nonisolated static func clampedPanOffset(_ candidate: CGSize, scale: CGFloat, displaySize: CGSize) -> CGSize {
        guard scale > 1, displaySize.width > 0, displaySize.height > 0 else { return .zero }
        let minX = -displaySize.width * (scale - 1)
        let minY = -displaySize.height * (scale - 1)
        return CGSize(
            width: min(max(candidate.width, minX), 0),
            height: min(max(candidate.height, minY), 0)
        )
    }

    private func magnifyGesture(displaySize: CGSize) -> some Gesture {
        MagnifyGesture()
            .onChanged { value in
                let zoom = value.magnification / magnifyFrom
                let newScale = min(max(scale * zoom, 1), 6)
                let effectiveZoom = newScale / scale
                let centroid = value.startLocation
                let candidate = CGSize(
                    width: centroid.x - (centroid.x - offset.width) * effectiveZoom,
                    height: centroid.y - (centroid.y - offset.height) * effectiveZoom
                )
                scale = newScale
                offset = Self.clampedPanOffset(candidate, scale: newScale, displaySize: displaySize)
            }
            .updating($magnifyFrom) { value, state, _ in state = value.magnification }
    }

    private func panGesture(displaySize: CGSize) -> some Gesture {
        DragGesture(minimumDistance: 8)
            .updating($isPanning) { _, state, _ in state = true }
            .onChanged { value in
                guard scale > 1 else { return }
                let delta = CGSize(
                    width: value.translation.width - lastPanTranslation.width,
                    height: value.translation.height - lastPanTranslation.height
                )
                lastPanTranslation = value.translation
                let candidate = CGSize(width: offset.width + delta.width, height: offset.height + delta.height)
                offset = Self.clampedPanOffset(candidate, scale: scale, displaySize: displaySize)
            }
            .onEnded { _ in
                lastPanTranslation = .zero
            }
    }

    private func instructionRow(marking: CourtMarkingState) -> some View {
        HStack {
            Group {
                if let busyLine = finderStatus.busyLine {
                    // The finder is looking at the frame. It stands in for the
                    // instruction only while it works: a tap that places or
                    // moves a point wins over its answer and brings the
                    // instruction back.
                    HStack(spacing: 10) {
                        ProgressView()
                            .controlSize(.small)
                        Text(busyLine)
                            .foregroundStyle(Volleya.textHeading)
                    }
                } else if let selected = marking.selected?.intValue {
                    // The same swatch as the placing instruction: the ring on
                    // the frame and this line name the same point.
                    pointInstruction(
                        CourtMarkingSpec.shared.moveInstruction(index: Int32(selected)),
                        index: selected
                    )
                } else if marking.isComplete {
                    Text("All points placed")
                        .foregroundStyle(Volleya.accent)
                } else {
                    // Named, and with the point's own colour beside it: twelve
                    // landmarks with names as close as "Service Near-Left" and
                    // "Service Far-Left" are told apart by which one the app
                    // is asking for.
                    pointInstruction(
                        "Tap: \(CourtMarkingSpec.shared.fullLabels[Int(marking.nextIndex)])",
                        index: Int(marking.nextIndex)
                    )
                }
            }
            .volleyaType(VolleyaType.titleLarge)
            // First claim on the width, as the weight(1f) does on Android:
            // without it the spacer takes a share and a long move
            // instruction wraps at the hyphen in "Bottom-Left".
            .layoutPriority(1)
            Spacer(minLength: 8)
            Text("\(marking.points.count) / \(CourtMarkingSpec.shared.TOTAL) points")
                .volleyaType(VolleyaType.bodySmall)
                .foregroundStyle(Volleya.textSecondary)
                // Never wraps: the instruction's priority would otherwise
                // squeeze it to one word per line.
                .fixedSize()
        }
        .padding(.horizontal, 16)
        .padding(.top, 12)
    }

    /// An instruction about the point at `index`: its colour as a swatch, the
    /// words in the heading colour. androidApp's `PointInstruction`.
    ///
    /// The words used to be drawn in the point's colour, and five of the
    /// twelve (Bottom-Left's yellow, Center-Near's white, the lime, green and
    /// cyan) are unreadable on the light theme's white page. The swatch keeps
    /// the colour telling the coach which point is meant, ringed in the
    /// schematic's grey so the white and yellow ones still show, and centred
    /// on the first line's capitals when a long label wraps.
    private func pointInstruction(_ text: String, index: Int) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Circle()
                .fill(specColor(index))
                .overlay(Circle().strokeBorder(Volleya.textSecondary, lineWidth: 1))
                .frame(width: Self.swatchSize, height: Self.swatchSize)
                .alignmentGuide(.firstTextBaseline) { d in
                    d[VerticalAlignment.center] + Self.instructionCapHeight / 2
                }
            // Non-breaking hyphens (Archivo has U+2011): a landmark's name
            // never splits across lines. UIKit's line breaking avoids leaving
            // one word alone on the last line, so "Tap the new spot for
            // Bottom-Left Corner" otherwise wrapped at the hyphen, "Bottom-"
            // on one line and "Left Corner" on the next.
            Text(text.replacingOccurrences(of: "-", with: "\u{2011}"))
                .foregroundStyle(Volleya.textHeading)
        }
    }

    /// The instruction's cap height, which the swatch centres on.
    private static let instructionCapHeight: CGFloat = {
        let role = VolleyaType.titleLarge
        return UIFont(name: role.weight.rawValue, size: role.size)?.capHeight
            ?? UIFont.systemFont(ofSize: role.size).capHeight
    }()

    @ViewBuilder
    private func frameCanvas(frame: UIImage, marking: CourtMarkingState, displaySize: CGSize) -> some View {
        // The court drawn through the twelve marks, once there are twelve: a
        // mark off its paint shows as a line off the court's line, which is
        // easier to see than a dot slightly off.
        let courtLines = courtLinesCache.lines(for: marking)
        ZStack(alignment: .topLeading) {
            Image(uiImage: frame)
                .resizable()
                .frame(width: displaySize.width, height: displaySize.height)
            Canvas { context, size in
                drawCourtGuide(context: &context, size: size)
                // The corner rectangle says less than the court's lines and
                // would sit on top of them.
                if courtLines.isEmpty {
                    drawCornerRectangle(context: &context, size: size, marking: marking)
                } else {
                    drawCourtLines(context: &context, size: size, marking: marking, lines: courtLines)
                }
                drawPlacedPoints(context: &context, size: size, marking: marking)
                drawSelection(context: &context, size: size, marking: marking)
            }
        }
    }

    /// The court's lines through the marks, `lines` in source pixels. 2 pt on
    /// screen at any zoom, like the markers: a stroke that grew with the zoom
    /// would cover the paint it is there to be compared with. In the fixed
    /// `COURT_LINE_COLOR`, not the theme's green, which vanishes on a green
    /// court.
    private func drawCourtLines(
        context: inout GraphicsContext,
        size: CGSize,
        marking: CourtMarkingState,
        lines: [KotlinPair<CourtPoint, CourtPoint>]
    ) {
        let fx = size.width / CGFloat(truncating: marking.videoWidth as NSNumber)
        let fy = size.height / CGFloat(truncating: marking.videoHeight as NSNumber)
        var path = Path()
        for line in lines {
            guard let a = line.first, let b = line.second else { continue }
            path.move(to: CGPoint(x: CGFloat(a.x) * fx, y: CGFloat(a.y) * fy))
            path.addLine(to: CGPoint(x: CGFloat(b.x) * fx, y: CGFloat(b.y) * fy))
        }
        context.stroke(path, with: .color(courtLineColor), lineWidth: 2 / scale)
    }

    /// The ring on the point a tap picked up to move, clear of its 10 pt
    /// marker at any zoom.
    private func drawSelection(context: inout GraphicsContext, size: CGSize, marking: CourtMarkingState) {
        guard let i = marking.selected?.intValue, i < marking.points.count else { return }
        let p = marking.points[i]
        let fx = size.width / CGFloat(truncating: marking.videoWidth as NSNumber)
        let fy = size.height / CGFloat(truncating: marking.videoHeight as NSNumber)
        let centre = CGPoint(x: CGFloat(p.x) * fx, y: CGFloat(p.y) * fy)
        let radius = 16 / scale
        let ring = Path(ellipseIn: CGRect(x: centre.x - radius, y: centre.y - radius, width: radius * 2, height: radius * 2))
        context.stroke(ring, with: .color(courtLineColor), lineWidth: 3 / scale)
    }

    private func drawCourtGuide(context: inout GraphicsContext, size: CGSize) {
        let guideGreen = Volleya.accent.opacity(0.2)
        let connectGreen = Volleya.accent.opacity(0.6)
        let margin: CGFloat = 0.15
        let x1 = size.width * margin, x2 = size.width * (1 - margin)
        let y1 = size.height * margin, y2 = size.height * (1 - margin)
        let dash = StrokeStyle(lineWidth: 1, dash: [4, 4])
        var rect = Path(); rect.addRect(CGRect(x: x1, y: y1, width: x2 - x1, height: y2 - y1))
        context.stroke(rect, with: .color(guideGreen), style: dash)
        let netY = size.height / 2
        var net = Path(); net.move(to: CGPoint(x: x1, y: netY)); net.addLine(to: CGPoint(x: x2, y: netY))
        context.stroke(net, with: .color(connectGreen), style: dash)
        let serviceY1 = y1 + (netY - y1) * 0.6
        let serviceY2 = y2 - (y2 - netY) * 0.6
        for sy in [serviceY1, serviceY2] {
            var line = Path(); line.move(to: CGPoint(x: x1, y: sy)); line.addLine(to: CGPoint(x: x2, y: sy))
            context.stroke(line, with: .color(guideGreen), style: dash)
        }
        var center = Path()
        center.move(to: CGPoint(x: size.width / 2, y: serviceY1))
        center.addLine(to: CGPoint(x: size.width / 2, y: serviceY2))
        context.stroke(center, with: .color(guideGreen), style: dash)
    }

    private func drawCornerRectangle(context: inout GraphicsContext, size: CGSize, marking: CourtMarkingState) {
        guard marking.points.count >= 4 else { return }
        let fx = size.width / CGFloat(truncating: marking.videoWidth as NSNumber)
        let fy = size.height / CGFloat(truncating: marking.videoHeight as NSNumber)
        var path = Path()
        for i in 0..<4 {
            let p = marking.points[i]
            let dp = CGPoint(x: CGFloat(p.x) * fx, y: CGFloat(p.y) * fy)
            if i == 0 { path.move(to: dp) } else { path.addLine(to: dp) }
        }
        path.closeSubpath()
        context.stroke(path, with: .color(Volleya.accent.opacity(0.6)), style: StrokeStyle(lineWidth: 2, dash: [8, 4]))
    }

    private func drawPlacedPoints(context: inout GraphicsContext, size: CGSize, marking: CourtMarkingState) {
        let fx = size.width / CGFloat(truncating: marking.videoWidth as NSNumber)
        let fy = size.height / CGFloat(truncating: marking.videoHeight as NSNumber)
        let radius = 10 / scale
        // A complete marking is being checked against the paint, and twelve
        // labelled 10 pt markers at phone width bury each other and the lines
        // they mark. Each point is a small dot then, except the one picked up
        // to move, which keeps its full marker and label under the ring. Drawn
        // last, so it sits over any dot it overlaps. androidApp draws the same.
        let complete = marking.isComplete
        let selected = complete ? marking.selected?.intValue : nil
        if complete {
            let dot = Self.completeDotRadius / scale
            for (i, p) in marking.points.enumerated() where i != selected {
                let dp = CGPoint(x: CGFloat(p.x) * fx, y: CGFloat(p.y) * fy)
                let circle = Path(ellipseIn: CGRect(x: dp.x - dot, y: dp.y - dot, width: dot * 2, height: dot * 2))
                context.fill(circle, with: .color(specColor(i)))
                context.stroke(circle, with: .color(.black), lineWidth: Self.completeDotRing / scale)
            }
        }
        for (i, p) in marking.points.enumerated() where !complete || i == selected {
            let dp = CGPoint(x: CGFloat(p.x) * fx, y: CGFloat(p.y) * fy)
            let circle = Path(ellipseIn: CGRect(x: dp.x - radius, y: dp.y - radius, width: radius * 2, height: radius * 2))
            context.fill(circle, with: .color(specColor(i)))
            context.stroke(circle, with: .color(.black), lineWidth: 2 / scale)
            context.draw(
                Text(CourtMarkingSpec.shared.shortLabels[i])
                    .font(.system(size: 9 / scale, weight: .bold))
                    .foregroundColor(.black),
                at: dp
            )
        }
    }
}

/// `CourtMarkingState.courtLines()` for the last marking asked about. It fits
/// a homography, and SwiftUI evaluates the body on every pinch and pan frame.
/// A reference type held in `@State` so the view can fill it while it draws
/// without that being a state change: the lines are a pure function of the
/// marking, and nothing on screen reads the cache but the draw that asks.
private final class CourtLinesCache {
    private var marking: CourtMarkingState?
    private var lines: [KotlinPair<CourtPoint, CourtPoint>] = []

    func lines(for marking: CourtMarkingState) -> [KotlinPair<CourtPoint, CourtPoint>] {
        if let cached = self.marking, cached == marking { return lines }
        self.marking = marking
        lines = marking.courtLines()
        return lines
    }
}

/// `CourtMarkingSpec.COURT_LINE_COLOR`: the court's lines and the selection ring.
private let courtLineColor = Color(rgb: UInt32(truncatingIfNeeded: CourtMarkingSpec.shared.COURT_LINE_COLOR) & 0x00FFFFFF)

/// Spec colors are 0xAARRGGBB Longs from shared CourtMarkingSpec.
func specColor(_ index: Int) -> Color {
    let raw = CourtMarkingSpec.shared.colors[index]
    let rgb = UInt32(truncating: raw) & 0x00FFFFFF
    return Color(rgb: rgb)
}
