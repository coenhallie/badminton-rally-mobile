import Shared
import SwiftUI

extension PlayerTrackStore.Stored {
    func courtReplay() -> CourtReplay? {
        CourtReplay.companion.fromTracks(
            near: near, far: tracks.first { $0.side == .far }?.track, fps: fps, encoded: replayData
        )
    }
}

extension SkeletonStore.Stored {
    func replayScene() -> ReplayScene {
        ReplayScene(
            marks: marks, videoWidth: Int32(videoWidth), videoHeight: Int32(videoHeight),
            near: poses, far: tracks.first { $0.side == .far }?.poses ?? [], fps: fps
        )
    }
}

struct ReplayCourt: View {
    let scene: ReplayScene
    let replay: CourtReplay
    let seconds: Double
    @Environment(\.replaySides) private var startingSides
    @Environment(\.courtStudy) private var study
    @ScaledMetric(relativeTo: .body) private var legendSize = VolleyaType.labelSmall.size
    @State private var yaw = 22.0
    @State private var elevation = 30.0
    @GestureState private var drag = CGSize.zero

    var body: some View {
        GeometryReader { proxy in
            let width = proxy.size.width - 2 * VolleyaSpacing.rowGap
            court(rows: Int(ReplayLegend.shared.rows(width: width, textSize: legendSize)))
        }
    }

    private func court(rows: Int) -> some View {
        let lineHeight = legendSize * VolleyaType.labelSmall.lineHeightMultiple
        let legendHeight = (lineHeight + VolleyaSpacing.textGap) * CGFloat(rows) + VolleyaSpacing.contentGap
        let frame = replay.frameAt(seconds: seconds)
        let sides = Courtside.enabled ? startingSides?.atTime(study: study, seconds: seconds) : nil
        return ZStack {
            if Courtside.enabled { CourtsideArena() } else { Color(rgb: 0x101f20) }
            Canvas { context, size in
                let shapes = scene.draw(
                    frame: frame,
                    yaw: yaw + drag.width * 0.55,
                    elevation: min(90, max(8, elevation + drag.height * 0.30)),
                    width: size.width, height: size.height
                )
                for shape in shapes {
                    let source = UInt32(shape.rgb)
                    let color = GraphicsContext.Shading.color(CourtsideMaterials.color(source).opacity(shape.alpha))
                    let points = shape.points
                    guard let first = points.first else { continue }
                    if points.count == 1 {
                        let r = shape.width
                        let disk = CGRect(x: first.x-r, y: first.y-r, width: 2*r, height: 2*r)
                        if Courtside.enabled, source == 0x57FCA8 || source == 0x8FC3FF {
                            CourtsideMaterials.position(CGPoint(x: first.x, y: first.y),
                                                        near: source == 0x57FCA8, in: &context)
                        } else if Courtside.enabled, source == 0xFFDC66, r >= 10 {
                            context.drawLayer { layer in
                                layer.addFilter(.shadow(color: Color(rgb: 0xFFF3B2), radius: 7))
                                layer.fill(Path(ellipseIn: disk), with: color)
                            }
                        } else {
                            context.fill(Path(ellipseIn: disk), with: color)
                        }
                    } else {
                        var path = Path()
                        path.move(to: CGPoint(x: first.x, y: first.y))
                        for p in points.dropFirst() { path.addLine(to: CGPoint(x: p.x, y: p.y)) }
                        if shape.width == 0 { context.fill(path, with: color) }
                        else { context.stroke(path, with: color, style: StrokeStyle(lineWidth: shape.width, lineCap: .round)) }
                    }
                }
            }
            .contentShape(Rectangle())
            .gesture(DragGesture()
                .updating($drag) { gesture, state, _ in state = gesture.translation }
                .onEnded { gesture in
                    yaw += gesture.translation.width * 0.55
                    elevation = max(8, min(90, elevation + gesture.translation.height * 0.30))
                })
            .padding(.top, 28)
            .padding(.bottom, legendHeight)
            .accessibilityLabel("3D court. Drag to rotate.")
            VStack {
                if Courtside.enabled {
                    HStack {
                        Menu {
                            angle("Orbit", 22, 30)
                            angle("End", 0, 24)
                            angle("Side", 90, 14)
                            angle("Top", 0, 90)
                        } label: {
                            Image(systemName: "rotate.3d")
                                .foregroundStyle(.white)
                                .volleyaFixedType(VolleyaType.titleLarge.at(size: 18))
                                .frame(width: 36, height: 36)
                                .background(.white.opacity(0.11), in: Circle())
                                .frame(width: 44, height: 44)
                        }
                        .accessibilityLabel("Court angle")
                        Spacer()
                    }
                    .padding(.leading, 8)
                } else {
                    HStack(spacing: 20) {
                        angle("Orbit", 22, 30)
                        angle("End", 0, 24)
                        angle("Side", 90, 14)
                        angle("Top", 0, 90)
                    }
                    .foregroundStyle(.white)
                }
                Spacer()
                let layout = rows == 3
                    ? AnyLayout(VStackLayout(spacing: VolleyaSpacing.textGap))
                    : AnyLayout(HStackLayout(spacing: VolleyaSpacing.contentGap))
                let players = rows == 1
                    ? AnyLayout(HStackLayout(spacing: VolleyaSpacing.contentGap))
                    : AnyLayout(VStackLayout(alignment: rows == 3 ? .center : .leading, spacing: VolleyaSpacing.textGap))
                layout {
                    players {
                        if let label = frame.nearLabel {
                            Text("● \(ReplayLegend.shared.label(side: label, name: sides?.near))")
                                .lineLimit(1)
                                .foregroundStyle(Color(rgb: frame.near == nil ? 0xd3d3d3 : (Courtside.enabled ? 0xc2fc62 : 0x45f398)))
                        }
                        if let label = frame.farLabel {
                            Text("● \(ReplayLegend.shared.label(side: label, name: sides?.far))")
                                .lineLimit(1)
                                .foregroundStyle(Color(rgb: frame.far == nil ? 0xd3d3d3 : (Courtside.enabled ? 0xba9bff : 0x74adff)))
                        }
                    }
                    if let shuttle = frame.shuttle {
                        Text(String(format: "≈ %.1f m high", shuttle.y))
                            .lineLimit(1)
                            .layoutPriority(1)
                            .foregroundStyle(Color(rgb: 0xffdc66))
                    }
                }
                .padding([.horizontal, .bottom], VolleyaSpacing.rowGap)
            }
            .volleyaType(VolleyaType.labelSmall)
        }
        .clipped()
    }

    private func angle(_ label: String, _ angle: Double, _ tilt: Double) -> some View {
        Button(label) { yaw = angle; elevation = tilt }
            .buttonStyle(.plain).frame(minHeight: 44)
    }
}

struct ReplayStatus: View {
    let replay: CourtReplay
    let seconds: Double
    let seek: (Double) -> Void
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let frame = replay.frameAt(seconds: seconds)
        VStack(spacing: 8) {
            if Courtside.enabled {
                if replay.shotCount > 0 {
                    CourtsideFlights(replay: replay, shot: frame.shot, seek: seek).equatable()
                } else {
                    CourtsideHeading(title: "Player tracking", detail: "No reliable shuttle flight was recorded.", icon: "figure.badminton")
                        .courtsidePanel(inset: 13)
                }
            }
            if replay.rallyCount > 0 {
                let index = replay.rallyIndex(seconds: seconds)
                navRow(centerIsInteractive: true) {
                    Button("‹ Rally") { seek(replay.rallyTime(index: index - 1, review: false)) }
                        .disabled(index == 0)
                } center: {
                    Button("Review \(index + 1) / \(replay.rallyCount)") {
                        seek(replay.rallyTime(index: index, review: true))
                    }
                } trailing: {
                    Button("Rally ›") { seek(replay.rallyTime(index: index + 1, review: false)) }
                        .disabled(index + 1 >= replay.rallyCount)
                }
                RallyEndingCard(replay: replay, index: index, seek: seek)
                    .id(index)
            }
            if replay.shotCount > 0 {
                navRow {
                    Button("Previous") { seek(replay.adjacentShot(seconds: seconds, forward: false)) }
                } center: {
                    Text(frame.shot > 0 ? "Shot \(frame.shot) / \(replay.shotCount)" : "Between shots")
                } trailing: {
                    Button("Next") { seek(replay.adjacentShot(seconds: seconds, forward: true)) }
                }
            }
            if let zone = replay.originZone(shot: frame.shot) {
                Text("Estimated origin · \(zone)")
            }
            Group {
                if replay.shotCount == 0 {
                    if !Courtside.enabled { Text("Player positions only · No reliable shuttle flight.") }
                } else if frame.estimatedReceiver != nil {
                    Text("Recovered flight · Ring shows estimated position")
                } else if frame.recovered {
                    Text("Recovered flight · Estimated from video")
                } else if let clearance = frame.clearance {
                    Text(String(format: "Estimated net clearance %.1f m · Single camera", clearance.doubleValue))
                } else if frame.shot > 0 {
                    Text("Estimated flight · Single camera")
                } else {
                    Text("Shuttle hidden where tracking is uncertain.")
                }
            }
            .foregroundStyle(Volleya.textSecondary)
        }
        .volleyaType(Courtside.enabled ? VolleyaType.bodyMedium : VolleyaType.bodySmall)
        .padding(.horizontal, VolleyaGutter.page)
        .padding(.vertical, 12)
    }

    private func navRow<Leading: View, Center: View, Trailing: View>(
        centerIsInteractive: Bool = false,
        @ViewBuilder leading: () -> Leading,
        @ViewBuilder center: () -> Center,
        @ViewBuilder trailing: () -> Trailing
    ) -> some View {
        let minTarget: CGFloat? = Courtside.enabled ? 44 : nil
        let stacked = VStack(spacing: 4) {
            HStack(spacing: 12) {
                leading()
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
                Spacer(minLength: 8)
                trailing()
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
            }
            .frame(minHeight: minTarget)
            center()
                .multilineTextAlignment(.center)
                .frame(minHeight: centerIsInteractive ? minTarget : nil)
        }
        return Group {
            if typeSize >= .xxLarge {
                stacked
            } else {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 8) {
                        leading()
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                        Spacer(minLength: 8)
                        center()
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                        Spacer(minLength: 8)
                        trailing()
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                    }
                    .frame(minHeight: minTarget)
                    stacked
                }
            }
        }
        .tint(Volleya.accent)
    }
}

/// Playback with no local video, including cloud downloads on a second phone.
struct StandaloneReplay: View {
    @Environment(\.matchReview) private var review
    @Environment(\.verticalSizeClass) private var verticalSizeClass
    let videoId: String?
    let replay: CourtReplay
    @State private var seconds: Double
    @State private var playing = false
    @State private var lastTick: TimeInterval?
    @State private var rate = 0.5
    @Environment(\.scenePhase) private var phase
    @State private var scene: ReplayScene

    init(replay: CourtReplay, scene: ReplayScene? = nil, initialTime: Double? = nil, videoId: String? = nil) {
        self.videoId = videoId
        _scene = State(initialValue: scene ?? ReplayScene(
            marks: nil, videoWidth: 0, videoHeight: 0, near: [], far: [], fps: 30
        ))
        self.replay = replay
        _seconds = State(initialValue: min(replay.end, max(replay.start, initialTime ?? replay.openingTime)))
    }

    var body: some View {
        let courtMaxSide: CGFloat = verticalSizeClass == .compact ? 280 : 480
        VStack {
            ReplayCourt(scene: scene, replay: replay, seconds: seconds)
                .aspectRatio(1, contentMode: .fit)
                .clipShape(RoundedRectangle(cornerRadius: 16))
                .frame(maxWidth: courtMaxSide, maxHeight: courtMaxSide)
                .frame(maxWidth: .infinity)
            Slider(value: $seconds, in: replay.start...replay.end)
                .accessibilityLabel("Replay position")
            if Courtside.enabled {
                CourtsideTimes(seconds: seconds, end: replay.end)
                HStack {
                    Button(String(format: "%g×", rate)) { rate = rate == 1 ? 0.25 : rate * 2 }
                        .frame(minWidth: 44, minHeight: 44)
                    Spacer()
                    Button {
                        playing = false
                        seconds = replay.stepTime(seconds: seconds, delta: -1)
                    } label: { Image(systemName: "backward.frame.fill").frame(width: 44, height: 44) }
                    .accessibilityLabel("Previous frame")
                    Spacer()
                    Button {
                        if seconds >= replay.end { seconds = replay.openingTime }
                        playing.toggle()
                    } label: {
                        Image(systemName: playing ? "pause.fill" : "play.fill")
                            .foregroundStyle(Volleya.onAccent)
                            .frame(width: 56, height: 56).background(Courtside.accent, in: Circle())
                    }
                    .accessibilityLabel(playing ? "Pause" : "Play")
                    Spacer()
                    Button {
                        playing = false
                        seconds = replay.stepTime(seconds: seconds, delta: 1)
                    } label: { Image(systemName: "forward.frame.fill").frame(width: 44, height: 44) }
                    .accessibilityLabel("Next frame")
                    Spacer()
                    Button {
                        playing = false
                        seconds = replay.openingTime
                    } label: { Image(systemName: "arrow.counterclockwise").frame(width: 44, height: 44) }
                    .accessibilityLabel("Restart replay")
                }
                .buttonStyle(.plain)
                .foregroundStyle(Volleya.text)
            } else {
                HStack {
                    Text(String(format: "%.2f s", seconds)).monospacedDigit()
                    Spacer()
                    Button(playing ? "Pause" : "Play") {
                        if seconds >= replay.end { seconds = replay.openingTime }
                        playing.toggle()
                    }.buttonStyle(.borderedProminent)
                    Spacer()
                    Button(String(format: "%g×", rate)) { rate = rate == 1 ? 0.25 : rate * 2 }
                }
            }
            ReplayStatus(replay: replay, seconds: seconds) { playing = false; seconds = $0 }
        }
        .padding(.horizontal, VolleyaGutter.page)
        .tint(Volleya.accent)
        .onChange(of: phase) { _, value in if value != .active { playing = false } }
        .onDisappear {
            if let videoId { review?.remember(seconds: seconds, video: videoId) }
        }
        .onChange(of: playing) { _, _ in lastTick = nil }
        .background {
            if playing {
                TimelineView(.animation(minimumInterval: 1.0 / 60)) { tick in
                    Color.clear.onChange(of: tick.date, initial: true) { _, _ in
                        let now = ProcessInfo.processInfo.systemUptime
                        if let previous = lastTick {
                            seconds = min(replay.end, seconds + (now - previous) * rate)
                            if seconds >= replay.end { playing = false }
                        }
                        lastTick = now
                    }
                }
            }
        }
    }
}

private struct RallyNotebookKey: EnvironmentKey {
    static let defaultValue: RallyNotebook? = nil
}

private struct CourtStudyKey: EnvironmentKey {
    static let defaultValue: CourtAnalysis? = nil
}

private struct ReplaySidesKey: EnvironmentKey {
    static let defaultValue: CourtSideNames? = nil
}

extension EnvironmentValues {
    var courtStudy: CourtAnalysis? {
        get { self[CourtStudyKey.self] }
        set { self[CourtStudyKey.self] = newValue }
    }

    var replaySides: CourtSideNames? {
        get { self[ReplaySidesKey.self] }
        set { self[ReplaySidesKey.self] = newValue }
    }

    var rallyNotebook: RallyNotebook? {
        get { self[RallyNotebookKey.self] }
        set { self[RallyNotebookKey.self] = newValue }
    }
}

private struct RallyEndingCard: View {
    let replay: CourtReplay
    let index: Int32
    let seek: (Double) -> Void
    @Environment(\.rallyNotebook) private var book
    @Environment(\.replaySides) private var startingSides
    @Environment(\.courtStudy) private var study
    private var sides: CourtSideNames? {
        startingSides?.atTime(study: study, seconds: ending?.finish ?? 0)
    }
    @State private var hands = ContactHands()
    @State private var ending: RallyEnding?
    @State private var saved: RallyDecision?
    @State private var editing = false

    var body: some View {
        VStack(spacing: 0) {
            if let ending {
                Button {
                    seek(replay.rallyTime(index: index, review: true))
                    editing = true
                } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 4) {
                            Text("Rally ending · " + ending.displayRange)
                                .volleyaType(VolleyaType.titleMedium)
                            Text(saved?.summary ?? (book == nil ? "See tracking details" : "Add your call"))
                                .volleyaType(VolleyaType.bodyMedium).foregroundStyle(Volleya.accent)
                        }
                        Spacer()
                        Image(systemName: "chevron.right").foregroundStyle(Volleya.textSecondary)
                    }
                    .multilineTextAlignment(.leading)
                    .padding(14)
                    .background(Volleya.bgSecondary, in: RoundedRectangle(cornerRadius: 16))
                }
                .buttonStyle(.plain)
                .sheet(isPresented: $editing) {
                    EndingReviewSheet(ending: ending, index: index, replay: replay, book: book, initial: saved, hands: $hands,
                                      jump: { seek(max(replay.start, min(replay.end, $0))) },
                                      update: { saved = $0 })
                }
            }
        }
        .onChange(of: ObjectIdentifier(replay), initial: true) { _, _ in
            ending = replay.rallyEnding(index: index)
            saved = ending.flatMap { book?.read(key: $0.key) }
            hands = ContactHands(near: sides?.nearArm, far: sides?.farArm)
        }
        .onChange(of: sides?.nearArm) { _, arm in hands.near = arm }
        .onChange(of: sides?.farArm) { _, arm in hands.far = arm }
    }
}

private extension RallyEnding {
    var displayRange: String { String(format: "%.2f – %.2f s", start, finish) }
}

private struct EndingReviewSheet: View {
    let ending: RallyEnding
    let index: Int32
    let replay: CourtReplay
    let book: RallyNotebook?
    let initial: RallyDecision?
    @Binding var hands: ContactHands
    let jump: (Double) -> Void
    let update: (RallyDecision?) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var draft: RallyDecision?
    @State private var failed = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    Text("Estimated play · " + ending.displayRange).monospacedDigit()
                    if ending.nearZone != nil || ending.farZone != nil {
                        VStack(alignment: .leading, spacing: 4) {
                            Text("Estimated feet at last tracked action").volleyaType(VolleyaType.titleMedium)
                            if let zone = ending.nearZone { Text(zone) }
                            if let zone = ending.farZone { Text(zone) }
                        }
                    } else {
                        Text("No reliable foot position at the ending.").foregroundStyle(Volleya.textSecondary)
                    }
            EndingChecks(ending: ending, saved: initial, readOnly: book == nil, hands: hands) { time in
                        dismiss()
                        jump(time)
                    }
                    if !ending.contacts.isEmpty || !ending.videoContacts.isEmpty {
                        ContactList(ending: ending, hands: $hands) { time in
                            dismiss()
                            jump(time)
                        }
                    }
                    if let book {
                        let call = draft ?? initial ?? book.blank()
                        Divider()
                        ForEach(call.questions, id: \.title) { question in
                            VStack(alignment: .leading, spacing: 6) {
                                Text(question.title).volleyaType(VolleyaType.titleMedium)
                                LazyVGrid(columns: [GridItem(.adaptive(minimum: 130), spacing: 8)], spacing: 8) {
                                    ForEach(question.options, id: \.self) { option in
                                        choice(option, question: question, call: call)
                                    }
                                }
                            }
                        }
                        if call.canSave { Text(call.summary).volleyaType(VolleyaType.labelMedium) }
                        Text("Your call stays on this phone. It does not change the score.")
                            .volleyaType(VolleyaType.bodySmall).foregroundStyle(Volleya.textSecondary)
                        if failed { Text("Could not save. Reopen the match.").foregroundStyle(.red) }
                        Button {
                            if book.save(key: ending.key, decision: call) {
                                update(call)
                                dismiss()
                            } else { failed = true }
                        } label: {
                            Text("Save call").frame(maxWidth: .infinity, minHeight: 34)
                        }
                        .buttonStyle(.borderedProminent)
                        .disabled(!call.canSave)
                        if initial != nil {
                            Button("Remove my call", role: .destructive) {
                                if book.clear(key: ending.key) {
                                    update(nil)
                                    dismiss()
                                } else { failed = true }
                            }.frame(minHeight: 44)
                        }
                        MatchCallCheck(book: book, replay: replay)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(VolleyaGutter.page)
            }
            .background(Volleya.bg)
            .navigationTitle("Rally \(index + 1) · Ending")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
        }
        .tint(Volleya.accent)
        .presentationDragIndicator(.visible)
    }

    private func choice(_ option: String, question: ReviewQuestion, call: RallyDecision) -> some View {
        let selected = question.selected == option
        return Button {
            draft = call.choose(title: question.title, value: option)
        } label: {
            Text(option).volleyaType(VolleyaType.bodyMedium)
                .frame(maxWidth: .infinity, minHeight: 44)
                .foregroundStyle(selected ? Color.black : Color.primary)
                .background(selected ? Volleya.accent : Volleya.bgSecondary, in: RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// Temporary choices stay with the current rally across seeks. They do not edit profiles.
private struct ContactHands {
    var near: RacketArm?
    var far: RacketArm?
    var expanded = false
}

private struct ContactList: View {
    let ending: RallyEnding
    @Binding var hands: ContactHands
    let jump: (Double) -> Void

    var body: some View {
        Button(hands.expanded ? "Hide contacts" : "Review possible contacts (\(ending.contacts.count + ending.videoContacts.count))") {
            hands.expanded.toggle()
        }
        .frame(minHeight: 44)
        if hands.expanded {
            let timeline = ContactTimeline(ending: ending, nearHand: hands.near, farHand: hands.far)
            Text(timeline.instruction)
                .volleyaType(VolleyaType.bodySmall).foregroundStyle(Volleya.textSecondary)
            if timeline.needsHand(near: true) { handControl("Near", selection: $hands.near) }
            if timeline.needsHand(near: false) { handControl("Far", selection: $hands.far) }
            let rows = timeline.rows
            VStack(spacing: 0) {
                ForEach(rows.indices, id: \.self) { i in
                    if i > 0 { Divider() }
                    contactRow(rows[i])
                }
            }
            .padding(.horizontal, 14)
            .background(Volleya.bgSecondary, in: RoundedRectangle(cornerRadius: 16))
        }
    }

    private func handControl(_ label: String, selection: Binding<RacketArm?>) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(label + " · Racket hand").volleyaType(VolleyaType.labelMedium)
            Picker(label + " racket hand", selection: selection) {
                Text("Left").tag(RacketArm.left as RacketArm?)
                Text("Right").tag(RacketArm.right as RacketArm?)
                Text("Unsure").tag(nil as RacketArm?)
            }
            .pickerStyle(.segmented)
        }
    }

    private func contactRow(_ contact: ContactRow) -> some View {
        let label = contact.start < contact.end
            ? String(format: "%.2f–%.2f s", contact.start, contact.end)
            : String(format: "%.2f s", contact.time)
        return Button { jump(contact.time) } label: {
            HStack(spacing: 8) {
                VStack(alignment: .leading, spacing: 3) {
                    Text(contact.position).volleyaType(VolleyaType.titleMedium)
                    Text(contact.detail).volleyaType(VolleyaType.bodySmall).foregroundStyle(Volleya.textSecondary)
                }
                Spacer(minLength: 0)
                Text(label).monospacedDigit()
                    .volleyaType(VolleyaType.titleMedium).foregroundStyle(Volleya.accent)
            }
            .multilineTextAlignment(.leading)
            .padding(.vertical, 11)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

private struct EndingChecks: View {
    let ending: RallyEnding
    let saved: RallyDecision?
    let readOnly: Bool
    let hands: ContactHands
    let jump: (Double) -> Void
    @State private var reveal = false

    var body: some View {
        let visible = readOnly || saved != nil || reveal
        if !visible || ending.cue?.time != ending.finish {
            Button("Jump to ending") { jump(ending.finish) }.frame(minHeight: 44)
        }
        if let time = ending.earlierFlight?.doubleValue {
            Button(String(format: "Last 3D flight at %.2f s", time)) { jump(time) }
                .frame(minHeight: 44)
        }
        if visible {
            if let cue = ending.cue {
                let review = EndingReview(cue: cue, movement: ending.receiver, saved: saved)
                EstimateCard(headline: review.headline, detail: review.detail, note: review.suggestion,
                             label: String(format: "Check frame at %.2f s", cue.time)) { jump(cue.time) }
            }
            if let movement = ending.receiver {
                let review = PressureReview(movement: movement, saved: saved)
                let feet = ending.approachZone.map { "Feet at approach · " + $0 + "\n" } ?? ""
                let contact = ContactTimeline(ending: ending, nearHand: hands.near, farHand: hands.far)
                    .receiverContact.map { $0 + "\n" } ?? ""
                EstimateCard(headline: review.headline, detail: contact + feet + review.detail,
                             note: review.suggestion ?? review.comparison,
                             label: String(format: "See approach at %.2f s", movement.arrival)) {
                    jump(movement.arrival)
                }
            }
        } else if ending.cue != nil || ending.receiver != nil {
            Button(ending.cue == nil ? "Show receiver estimate" : "Show ending estimate") {
                reveal = true
            }.frame(minHeight: 44)
        }
    }
}

private struct EstimateCard: View {
    let headline: String
    let detail: String
    let note: String?
    let label: String
    let jump: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(headline).volleyaType(VolleyaType.titleMedium)
            Text(detail).volleyaType(VolleyaType.bodyMedium)
            if let note { Text(note).volleyaType(VolleyaType.labelMedium) }
            Button(label, action: jump).frame(minHeight: 44)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(Volleya.bgSecondary, in: RoundedRectangle(cornerRadius: 16))
    }
}

private struct MatchCallCheck: View {
    let book: RallyNotebook
    let replay: CourtReplay
    @State private var show = false
    @State private var report: ReviewReport?
    @State private var failed = false

    var body: some View {
        if show {
            Divider()
            VStack(alignment: .leading, spacing: 6) {
                Text("Match · Saved calls").volleyaType(VolleyaType.titleMedium)
                if let report {
                    Text(report.outcomes.summary).volleyaType(VolleyaType.bodyMedium)
                    Text("Receiver pressure").volleyaType(VolleyaType.titleMedium)
                    Text(report.pressure.summary).volleyaType(VolleyaType.bodyMedium)
                } else {
                    Text(failed ? "Reopen this match to compare calls." : "Comparing saved calls…")
                        .volleyaType(VolleyaType.bodyMedium)
                }
            }
            .task {
                do {
                    report = try await book.compareCalls(replay: replay)
                    failed = report == nil
                } catch is CancellationError {
                    return
                } catch {
                    failed = true
                }
            }
        } else {
            Button("Compare saved calls") { show = true }.frame(minHeight: 44)
        }
    }
}
