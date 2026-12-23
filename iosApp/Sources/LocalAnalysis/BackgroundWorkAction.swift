import Shared
import SwiftUI

/// The chrome indicator: what is running, on every screen that carries a bar.
/// Port of Android's `BackgroundWorkAction`.
///
/// Absent rather than greyed out when nothing runs, so it costs nothing on the
/// bars it sits in when the app is idle.
///
/// Tapping opens a sheet saying what each run is doing, rather than navigating.
/// The stages differ in ways a ring cannot express - copying a video, building a
/// background plate and running inference all look like the same spin - and
/// "what is it doing" is the question the indicator provokes.
struct BackgroundWorkAction: View {
    @Environment(\.backgroundWork) private var work
    @Environment(\.backgroundWorkClick) private var goToAllMatches
    @Environment(\.stopDeviceRun) private var stopDeviceRun
    @Environment(\.backgroundWorkSheetChange) private var reportSheet
    @State private var showDetail = false

    var body: some View {
        // The `if` inside a Group rather than as the whole body: `showDetail`
        // outlives the button, and when the last run settles the button - and
        // with it the `.sheet` modifier - leaves the tree without SwiftUI
        // writing `false` back to the binding. The flag stayed set, so the
        // sheet presented itself unasked over whatever screen the coach was on
        // the moment the next run started. The reset below has to hang on
        // something that STAYS, which is what the Group is for. Android's
        // BackgroundWorkAction had the same defect and clears its own flag the
        // same way.
        Group {
            if let work {
                Button { showDetail = true } label: {
                    ring(work)
                        .frame(minWidth: VolleyaTarget.minimum, minHeight: VolleyaTarget.minimum)
                        .contentShape(Rectangle())
                }
                // The label is the accessibility label rather than only a
                // tooltip, because a progress ring on its own tells a screen
                // reader nothing about which pipeline is running or how far
                // along it is.
                .accessibilityLabel(work.label)
                .sheet(isPresented: $showDetail) {
                    BackgroundWorkSheet(work: work, onStop: stopDeviceRun) {
                        showDetail = false
                        goToAllMatches()
                    }
                }
            }
        }
        .onChange(of: work == nil) { _, nothingRunning in
            if nothingRunning { showDetail = false }
        }
        // Said upward, so HomeView holds its root announcements while the
        // sheet is up on a list screen: a dialog presented over it would take
        // it down. Cleared on the way out as well, in case the screen goes
        // with the sheet still up, and unconditionally: the sheet's "Go to
        // matches" sets `showDetail` false and pops the very screen holding
        // it in one action, and a reset that waited on `showDetail` would
        // miss it if the screen went before its `onChange` ran, leaving the
        // flag set and every root announcement held for good. A sheet does
        // not make its presenter disappear, so this never clears a live one.
        .onChange(of: showDetail) { _, open in reportSheet(open) }
        .onDisappear { reportSheet(false) }
    }

    @ViewBuilder
    private func ring(_ work: BackgroundWork) -> some View {
        ZStack {
            if work.activeCount == 0 {
                // A failure with nothing left running: a ring would imply work
                // is still happening.
                Circle()
                    .fill(Volleya.error)
                    .frame(width: 10, height: 10)
            } else {
                let fraction = work.fraction?.floatValue
                // The threshold gates the ARC, not the number. Below a couple of
                // percent a determinate ring is its own track and nothing else,
                // so it spins; but a run that has started and is at 0% is a
                // different thing from a run still copying its video, and hiding
                // the number collapsed the two into one long silent spin.
                // Whenever there is a fraction at all, it is shown.
                if let fraction, fraction >= Self.minDeterminate {
                    // The unfilled part, drawn under the arc. Without it a run
                    // at 10% is a stray tick beside a number rather than a ring
                    // one tenth of the way round, which is what a determinate
                    // indicator is FOR - androidApp gets the track from M3 and
                    // this is where it comes from here.
                    Circle()
                        .stroke(Volleya.borderSecondary, lineWidth: Self.stroke)
                        .frame(width: Self.ring, height: Self.ring)
                    Circle()
                        .trim(from: 0, to: CGFloat(fraction))
                        .stroke(Volleya.accent, style: StrokeStyle(lineWidth: Self.stroke, lineCap: .round))
                        .rotationEffect(.degrees(-90))
                        .frame(width: Self.ring, height: Self.ring)
                } else {
                    ProgressView()
                        .progressViewStyle(.circular)
                        .controlSize(.small)
                        .frame(width: Self.ring, height: Self.ring)
                }
                if let fraction {
                    // Inside the ring, so the number and the arc it belongs to
                    // are one object rather than two things to reconcile.
                    // labelSmall at 9pt, which is androidApp's
                    // `labelSmall.copy(fontSize = 9.sp)`: at 11pt three digits
                    // do not fit inside a 26pt ring.
                    Text("\(Int(fraction * 100))")
                        .volleyaType(VolleyaType.labelSmall.at(size: 9))
                        .foregroundStyle(Volleya.text)
                        .lineLimit(1)
                }
                if work.hasFailure {
                    Circle()
                        .fill(Volleya.error)
                        .frame(width: 8, height: 8)
                        .offset(x: Self.ring / 2 - 1, y: Self.ring / 2 - 1)
                }
            }
        }
        .frame(width: Self.ring, height: Self.ring)
    }

    /// Big enough to hold two digits legibly, small enough for a bar action.
    private static let ring: CGFloat = 26
    private static let stroke: CGFloat = 2.5
    /// Under this the arc is invisible, so the ring spins instead of pretending.
    private static let minDeterminate: Float = 0.02
}

/// What each run is doing, in words, under the ring that could only spin.
private struct BackgroundWorkSheet: View {
    let work: BackgroundWork
    let onStop: (String) -> Void
    let onOpenMatches: () -> Void

    @State private var contentHeight: CGFloat
    /// The entry whose run the coach is being asked about.
    @State private var stoppingId: String?

    init(work: BackgroundWork, onStop: @escaping (String) -> Void, onOpenMatches: @escaping () -> Void) {
        self.work = work
        self.onStop = onStop
        self.onOpenMatches = onOpenMatches
        _contentHeight = State(initialValue: Self.estimatedHeight(work))
    }

    /// The heading, one row per run, the caption when any run has no percentage,
    /// the button, and the padding around all of it — used as the initial detent
    /// seed so the sheet never jumps from 0pt before geometry settles.
    private static func estimatedHeight(_ work: BackgroundWork) -> CGFloat {
        let rows = CGFloat(work.items.count) * 60
        let caption: CGFloat = work.items.contains { $0.fraction == nil } ? 64 : 0
        return 160 + rows + caption
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text("Working on")
                    .volleyaType(VolleyaType.titleMedium)
                    .foregroundStyle(Volleya.textHeading)
                    .padding(.bottom, 12)

                ForEach(Array(work.items.enumerated()), id: \.offset) { _, item in
                    HStack(spacing: 16) {
                        ZStack {
                            let fraction = item.fraction?.floatValue
                            if let fraction, fraction >= 0.02 {
                                Circle().stroke(Volleya.borderSecondary, lineWidth: 2)
                                Circle()
                                    .trim(from: 0, to: CGFloat(fraction))
                                    .stroke(Volleya.accent, style: StrokeStyle(lineWidth: 2, lineCap: .round))
                                    .rotationEffect(.degrees(-90))
                            } else {
                                ProgressView().progressViewStyle(.circular).controlSize(.small)
                            }
                        }
                        .frame(width: 18, height: 18)
                        VStack(alignment: .leading, spacing: 0) {
                            Text(item.label)
                                .volleyaType(VolleyaType.bodyMedium)
                                .foregroundStyle(Volleya.text)
                            if let title = item.title {
                                Text(title)
                                    .volleyaType(VolleyaType.bodySmall)
                                    .foregroundStyle(Volleya.textTertiary)
                                    .lineLimit(1)
                            }
                        }
                        Spacer(minLength: 0)
                        if let entryId = item.stoppableEntryId {
                            stopButton(entryId, video: item.title ?? item.label)
                        }
                    }
                    .padding(.vertical, 8)
                }

                if work.items.contains(where: { $0.fraction == nil }) {
                    // Named, because a spin with no number looks stuck otherwise:
                    // before inference can report a fraction the app copies the
                    // video out of the library and builds TrackNet's background
                    // plate by sampling the whole match, and neither has a
                    // percentage to give.
                    Text(
                        "Preparing steps have no percentage: the video is copied and a "
                            + "background image of the whole match is built before analysis starts."
                    )
                    .volleyaType(VolleyaType.labelSmall)
                    .foregroundStyle(Volleya.textTertiary)
                    .padding(.top, 8)
                }

                Button("Go to matches", action: onOpenMatches)
                    .buttonStyle(CompactPillButtonStyle(fullTarget: true))
                    .padding(.top, 16)
            }
            .frame(maxWidth: .infinity, alignment: .topLeading)
            .padding(.horizontal, VolleyaGutter.page)
            .padding(.top, 24)
            .padding(.bottom, 32)
            .fixedSize(horizontal: false, vertical: true)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { new in
                if new > 0 { contentHeight = new }
            }
        }
        .scrollBounceBehavior(.basedOnSize)
        // Sized to measured content (seeded with `estimatedHeight`) so one run
        // does not leave half a screen empty and large Dynamic Type scrolls
        // instead of clipping.
        .presentationDetents([.height(contentHeight)])
        .presentationDragIndicator(.visible)
        .presentationBackground(Volleya.bgSecondary)
        // A run that ends under the question takes the question with it.
        .onChange(of: work.items.compactMap(\.stoppableEntryId)) { _, running in
            if let stoppingId, !running.contains(stoppingId) { self.stoppingId = nil }
        }
    }

    private func stopButton(_ entryId: String, video: String) -> some View {
        Button(DeviceRunCopy.shared.STOP) { stoppingId = entryId }
            .buttonStyle(CompactPillButtonStyle(fullTarget: true))
            .accessibilityLabel(DeviceRunCopy.shared.stopDescription(video: video))
            .confirmationDialog(
                DeviceRunCopy.shared.STOP_TITLE,
                isPresented: Binding(
                    get: { stoppingId == entryId },
                    set: { if !$0, stoppingId == entryId { stoppingId = nil } }
                ),
                titleVisibility: .visible
            ) {
                Button(DeviceRunCopy.shared.STOP, role: .destructive) { onStop(entryId) }
                Button(DeviceRunCopy.shared.STOP_CANCEL, role: .cancel) {}
            } message: {
                Text(DeviceRunCopy.shared.stopMessage(video: video))
            }
    }
}
