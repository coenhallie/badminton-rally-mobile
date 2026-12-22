import Shared
import SwiftUI

/// Where the player played from, rally by rally, on the court.
/// Port of Android's `BasePositionPanel`.
///
/// The median position of each rally, which the 2026-09-08 research found to be
/// the most trustworthy number the stored track supports: two pose models agree
/// on it to a centimetre or two. Drawn on the same court as the heatmap so the
/// two read together, then said in words against the two lines the near player
/// plays around.
///
/// The rally windows are the stored clips', which carry two seconds of pre-roll
/// and one and a half of post-roll around the detected rally. A median does not
/// notice: the player is standing at or near their base during both.
///
/// The track and the windows are resolved by `AnalysisSection` and handed
/// in, rather than read here. On Android each panel resolves its own because
/// `remember` keys them to the entry; SwiftUI has no such key, and a panel
/// re-reading a megabyte of track on every redraw is the per-row file cost
/// `storedTrackIds` exists to keep off the match list. It also means the
/// panel pills and the panel behind them cannot disagree about which run they
/// show.
struct BasePositionPanel: View {
    let source: HeatmapSource?
    let windows: [RallyWindow]
    /// Who stands at each end, for the toggle's names. See `SideToggle`.
    let sideNames: CourtSideNames?
    var onSwitch: (Int32) -> Void = { _ in }
    var onReview: (Double) -> Void = { _ in }

    /// The medians, held rather than computed in the body.
    ///
    /// `basePositions` sorts every sample in the match and then scans that sort
    /// once per rally - a couple of million comparisons on a long match. That is
    /// fine once per opening and wrong on every redraw, which is what a computed
    /// property would make it. `.task(id:)` below is androidApp's
    /// `remember(source, windows)`.
    @State private var bases: BasePositions? = nil
    /// Whether `bases` has been resolved at all, so an empty result and a result
    /// still being computed do not read the same.
    @State private var resolved = false
    /// Which player is measured. See `shown`.
    @Environment(\.focusedAnalysisPlayer) private var focusedPlayerId
    @Environment(\.matchReview) private var review
    @State private var sideOverride: CourtSide?
    private var side: CourtSide {
        if let review { return review.startingSide(sideNames) ?? .near }
        return sideOverride ?? AnalysisFocus.side(for: focusedPlayerId, names: sideNames) ?? .near
    }
    @State private var focus: Int32?

    var body: some View {
        Group {
            if let source, source.tracks.count > 1, let shown {
                // Above the ladder, not inside it: the toggle has to stay on
                // screen when the shown side is the one with nothing to say,
                // or the coach cannot switch back.
                VStack(spacing: 0) {
                    SideToggle(
                        sides: source.tracks.map(\.side),
                        selected: shown.side,
                        onSelect: { next in
                            if let review { review.select(next, names: sideNames) }
                            else { sideOverride = next }
                        },
                        names: sideNames
                    )
                    .padding(.horizontal, VolleyaGutter.page)
                    .padding(.vertical, Courtside.enabled ? 0 : VolleyaSpacing.rowGap)
                    if let study = source.study, !study.switchWindows.isEmpty {
                        Menu {
                            ForEach(study.switchWindows, id: \.index) { window in
                                let action = study.switchedBefore(index: window.index) ? "Undo switch" : "Switch"
                                Button("\(action) before rally \(window.index) · \(Int(window.startSeconds)) s") {
                                    onSwitch(window.index)
                                }
                            }
                        } label: {
                            let count = windows.filter { study.switchedBefore(index: $0.index) }.count
                            Label("Change ends · \(count) marked", systemImage: "arrow.up.arrow.down")
                        }
                        .tint(Volleya.accent)
                        Text("Players follow their starting end. Mark the first rally after each change.")
                            .volleyaType(VolleyaType.bodySmall)
                            .foregroundStyle(Volleya.textSecondary)
                            .padding(.horizontal, VolleyaGutter.page)
                            .padding(.top, 6)
                    }
                    inner
                }
            } else {
                inner
            }
        }
        // Off the main actor, and awaited: `measure` is the couple of million
        // comparisons the property above describes, and a `.task` body with no
        // suspension point in it runs to completion on the main thread - which
        // blocked every open of this tab, and made the blank branch below
        // unreachable rather than one frame long. `SkeletonPanelModel.loadSkeleton`
        // reads its track the same way.
        .task(id: inputs) {
            focus = nil
            if let player = source?.study?.player(side: shownSide) {
                bases = player.bases
                resolved = true
                return
            }
            resolved = false
            bases = nil
            let chosen = shown?.track
            let rate = source?.fps ?? 0
            let rallies = windows
            let measured = await Task.detached(priority: .userInitiated) {
                BasePositionPanel.measure(track: chosen, fps: rate, windows: rallies)
            }.value
            guard !Task.isCancelled else { return }
            bases = measured
            resolved = true
        }
    }

    @ViewBuilder
    private var inner: some View {
        Group {
            if let message {
                PanelMessage(text: message)
            } else if let bases {
                content(bases)
            } else {
                // The one frame between the panel appearing and the medians
                // landing. Deliberately blank rather than a spinner: the work is
                // milliseconds, and a spinner that flashes for one frame is more
                // noticeable than nothing at all.
                Color.clear.frame(height: 0)
            }
        }
    }

    @ViewBuilder
    private func content(_ bases: BasePositions) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            let focused = bases.rallies.first { $0.index == focus }
            if Courtside.enabled {
                CourtsideHeading(title: "Base position",
                                 detail: BasePositionFormatKt.describeTypicalBase(bases: bases, side: shownSide),
                                 icon: "scope", tint: Courtside.violet)
                    .courtsidePanel()
                    .padding(.horizontal, VolleyaGutter.page)
                    .padding(.top, VolleyaSpacing.rowGap)
                    .padding(.bottom, VolleyaSpacing.contentGap)
            }
            if bases.rallies.count > 1 {
                Menu {
                    Button("All rally positions") { focus = nil }
                    ForEach(bases.rallies, id: \.index) { rally in
                        Button("Rally \(rally.index)") { focus = rally.index }
                    }
                } label: {
                    Label(focused.map { "Show rally \($0.index)" } ?? "Show all rally positions",
                          systemImage: "chevron.down")
                }
                .tint(Volleya.accent)
                .padding(.horizontal, VolleyaGutter.page)
                .padding(.vertical, 10)
            }
            if let focused {
                CourtBaseView(bases: BasePositions(rallies: [focused], overall: nil), side: shownSide)
                Text(BasePositionFormatKt.describeRally(base: focused, side: shownSide))
                    .volleyaType(VolleyaType.bodyMedium)
                    .padding(.horizontal, VolleyaGutter.page)
                    .padding(.top, 8)
            } else {
                CourtBaseView(bases: bases, side: shownSide)
            }
            if !Courtside.enabled {
                Text(BasePositionFormatKt.describeTypicalBase(bases: bases, side: shownSide))
                    .volleyaType(VolleyaType.bodyMedium)
                    .foregroundStyle(Volleya.text)
                    .padding(.horizontal, VolleyaGutter.page)
                    .padding(.top, 18)
            }
            Text(
                "Hollow dots indicate low confidence. "
                    + "Left and right are the player's own, facing the net."
            )
            .volleyaType(VolleyaType.bodySmall)
            .foregroundStyle(Volleya.textTertiary)
            .padding(.horizontal, VolleyaGutter.page)
            .padding(.vertical, 8)
            if let player = source?.study?.player(side: shownSide) {
                VStack(alignment: .leading, spacing: 10) {
                    Text(CourtSummaryKt.baseSummary(player: player))
                        .volleyaType(VolleyaType.bodyMedium)
                        .fixedSize(horizontal: false, vertical: true)
                    if !player.receiving.isEmpty || !player.recoveries.isEmpty {
                        DisclosureGroup("Review receiving and recovery") {
                            ForEach(player.receiving, id: \.time) { sample in
                                Button(CourtSummaryKt.receivingLabel(sample: sample, side: shownSide)) {
                                    onReview(sample.time)
                                }.padding(.vertical, 5)
                            }
                            ForEach(player.recoveries, id: \.time) { hit in
                                Button(CourtSummaryKt.recoveryLabel(sample: hit)) {
                                    onReview(hit.time)
                                }.padding(.vertical, 5)
                            }
                        }
                    }
                }
                .courtsidePanel()
                .padding(.horizontal, VolleyaGutter.page)
                .tint(Volleya.accent)
                .padding(.bottom, 10)
            }
            ForEach(bases.rallies, id: \.index) { rally in
                Text(BasePositionFormatKt.describeRally(base: rally, side: shownSide))
                    .volleyaType(VolleyaType.bodySmall)
                    .foregroundStyle(Volleya.textSecondary)
                    .padding(.horizontal, VolleyaGutter.page)
                    .padding(.vertical, 4)
            }
            Spacer(minLength: VolleyaGutter.page)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var message: String? {
        // Held back until the medians land, so the last rung does not flash
        // "not found" over the frame before they do.
        baseMessage(track: shown?.track, windows: windows, bases: resolved ? bases : nil, measured: resolved)
    }

    /// What `bases` was measured from. Changing any of it re-measures; nothing
    /// else can.
    ///
    /// Flattened to numbers rather than holding the windows themselves: a
    /// `RallyWindow` is a Kotlin class reaching Swift through Objective-C, and
    /// keying a `.task` on its identity would tie a redraw to which side of the
    /// bridge the object came from.
    private struct Inputs: Equatable {
        let study: ObjectIdentifier?
        let samples: Int
        /// In the key so switching sides re-measures. Two sides with the same
        /// sample count would otherwise reuse the first one's medians.
        let side: CourtSide
        let fps: Double
        let bounds: [Double]
    }

    /// The side on screen. Held by side rather than by index so a reload that
    /// reordered or dropped one cannot silently swap which player is measured.
    /// The side the sentences are about: the shown track's, near when none is shown.
    private var shownSide: CourtSide { shown?.side ?? .near }

    private var shown: PlayerTrackStore.SideTrack? {
        source.map { $0.tracks.first { $0.side == side } ?? $0.tracks[0] }
    }

    private var inputs: Inputs {
        Inputs(
            study: source?.study.map { ObjectIdentifier($0) },
            samples: shown?.track.samples.count ?? 0,
            side: side,
            fps: source?.fps ?? 0,
            bounds: windows.flatMap { [Double($0.index), $0.startSeconds, $0.endSeconds] }
        )
    }

    /// Static so the detached task above carries the two values it needs rather
    /// than the view, and `nonisolated` because a `View` is main-actor-isolated
    /// and everything it declares inherits that - which would put this straight
    /// back on the thread the task exists to keep it off (an error outright
    /// under the Swift 6 language mode).
    private nonisolated static func measure(
        track: PlayerTrack?, fps: Double, windows: [RallyWindow]
    ) -> BasePositions? {
        guard let track else { return nil }
        return BasePositionKt.basePositions(
            track: track,
            fps: fps,
            windows: windows,
            minSeconds: BasePositionKt.MIN_RALLY_SECONDS
        )
    }
}

/// Why the base panel has nothing to draw, or nil when it has.
///
/// Four answers, kept apart because they ask four different things of the coach:
/// run it again, mark the court again, analyse for pose, or accept that this
/// match does not support the number. Android's `BasePositionPanel` has the same
/// ladder in the same order.
///
/// [measured] is whether [bases] has been computed at all. Without it a panel
/// one frame from its answer says the player was never found, which is a claim
/// about the match rather than about the frame.
///
/// Takes the SHOWN track rather than the whole source: with two players the
/// panel draws one of them, and an emptiness message about the other would be
/// answering a question the coach did not ask.
func baseMessage(
    track: PlayerTrack?,
    windows: [RallyWindow],
    bases: BasePositions?,
    measured: Bool
) -> String? {
    guard let track else {
        return "This analysis is no longer loaded. Run it again to see where the player stood."
    }
    if track.samples.isEmpty { return whyEmpty(track) }
    if !windows.contains(where: { $0.isBounded }) {
        return "The rally windows for this analysis were not kept, so there is nothing to measure "
            + "per rally. Run the analysis again."
    }
    if measured, bases?.rallies.isEmpty ?? true {
        return "The player was not found for long enough in any rally to say where they stood."
    }
    return nil
}

/// The court with one dot per rally and a ring for the whole match.
///
/// Dots for rallies with bases centimetres apart land on top of each other,
/// and that is the picture: a player whose base does not move draws one spot.
private struct CourtBaseView: View {
    let bases: BasePositions
    /// Whose base this is: the sentences measure from that player's own lines.
    let side: CourtSide

    /// Big enough to find on a 300pt court, small enough that two rallies a
    /// stride apart are still two dots.
    private static let dotRadius: CGFloat = 5
    /// The whole-match ring, drawn around the dots rather than over them.
    private static let ringRadius: CGFloat = 10
    private static let ringLineWidth: CGFloat = 2.5
    /// Between a dot's edge and its number, and the least a number keeps
    /// from every other number, dot and the ring (see `placeRallyLabels`).
    private static let labelGap: CGFloat = 2

    var body: some View {
        CourtCard {
            Canvas { context, size in
                CourtHeatmapView.drawCourt(context: &context, size: size, marginM: CourtLayout.marginM)
                let marker = Courtside.enabled ? Color(rgb: CourtsideInk.lime.dark) : Volleya.accent
                let dot = GraphicsContext.Shading.color(marker.opacity(0.8))
                for rally in bases.rallies {
                    let centre = CourtLayout.point(rally.position, in: size)
                    let mark = Self.circle(at: centre, radius: Self.dotRadius)
                    if rally.reliable { context.fill(mark, with: dot) }
                    else { context.stroke(mark, with: dot, lineWidth: 1.5) }
                }
                if let overall = bases.overall {
                    let centre = CourtLayout.point(overall, in: size)
                    context.stroke(
                        Self.circle(at: centre, radius: Self.ringRadius),
                        with: GraphicsContext.Shading.color(marker),
                        lineWidth: Self.ringLineWidth
                    )
                }
                // Numbers last, each beside its own dot and clear of every
                // other number, dot and the whole-match marker, so none of
                // them sits on the one label that says which rally a dot is.
                // `placeRallyLabels` owns where that is, and which number to
                // leave to the list when a dot has no room; Android draws the
                // same picture through the same function.
                let ringCentre = bases.overall.map { CourtLayout.point($0, in: size) }
                let labels = bases.rallies.map { rally in
                    context.resolve(
                        Text("\(rally.index)")
                            .volleyaCanvasType(VolleyaType.labelSmall)
                            .foregroundStyle(Courtside.enabled ? .white : Volleya.text)
                    )
                }
                let marks = zip(bases.rallies, labels).map { rally, label in
                    let centre = CourtLayout.point(rally.position, in: size)
                    let measured = label.measure(in: size)
                    return RallyMark(
                        dotX: Float(centre.x),
                        dotY: Float(centre.y),
                        labelWidth: Float(measured.width),
                        labelHeight: Float(measured.height)
                    )
                }
                let spots = BasePositionFormatKt.placeRallyLabels(
                    marks: marks,
                    dotRadius: Float(Self.dotRadius),
                    gap: Float(Self.labelGap),
                    ringX: Float(ringCentre?.x ?? 0),
                    ringY: Float(ringCentre?.y ?? 0),
                    // The stroke straddles the radius, so the outer edge is
                    // half a line width past it.
                    ringReach: ringCentre == nil ? 0 : Float(Self.ringRadius + Self.ringLineWidth / 2),
                    canvasWidth: Float(size.width),
                    canvasHeight: Float(size.height)
                )
                for spot in spots {
                    context.draw(
                        labels[Int(spot.mark)],
                        at: CGPoint(x: CGFloat(spot.left), y: CGFloat(spot.top)),
                        anchor: .topLeading
                    )
                }
            }
            .accessibilityLabel(Self.spoken(bases, side: side))
        }
        .frame(maxWidth: Courtside.enabled && bases.rallies.count <= 5 ? 240 : .infinity)
        .frame(maxWidth: .infinity)
    }

    /// The picture in words, because a canvas of dots says nothing to a screen
    /// reader and the sentence under it only covers the whole match.
    private static func spoken(_ bases: BasePositions, side: CourtSide) -> String {
        if bases.overall == nil, bases.rallies.count == 1, let rally = bases.rallies.first {
            return BasePositionFormatKt.describeRally(base: rally, side: side)
        }
        return BasePositionFormatKt.describeTypicalBase(bases: bases, side: side)
    }

    private static func circle(at centre: CGPoint, radius: CGFloat) -> Path {
        Path(ellipseIn: CGRect(
            x: centre.x - radius, y: centre.y - radius,
            width: radius * 2, height: radius * 2
        ))
    }
}
