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
    @State private var yaw = 22.0
    @State private var elevation = 30.0
    @GestureState private var drag = CGSize.zero

    var body: some View {
        let frame = replay.frameAt(seconds: seconds)
        ZStack {
            Color(rgb: 0x101f20)
            Canvas { context, size in
                let shapes = scene.draw(
                    frame: frame,
                    yaw: yaw + drag.width * 0.55,
                    elevation: min(90, max(8, elevation + drag.height * 0.30)),
                    width: size.width, height: size.height
                )
                for shape in shapes {
                    let color = GraphicsContext.Shading.color(Color(rgb: UInt32(shape.rgb)).opacity(shape.alpha))
                    let points = shape.points
                    guard let first = points.first else { continue }
                    if points.count == 1 {
                        let r = shape.width
                        let disk = CGRect(x: first.x-r, y: first.y-r, width: 2*r, height: 2*r)
                        context.fill(Path(ellipseIn: disk), with: color)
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
            .padding(.vertical, 28)
            .accessibilityLabel("3D court. Drag to rotate.")
            VStack {
                HStack(spacing: 20) {
                    angle("Orbit", 22, 30)
                    angle("End", 0, 24)
                    angle("Side", 90, 14)
                    angle("Top", 0, 90)
                }
                .foregroundStyle(.white)
                Spacer()
                HStack(spacing: 12) {
                    if frame.near != nil { Text("● Near").foregroundStyle(Color(rgb: 0x45f398)) }
                    if frame.far != nil { Text("● Far").foregroundStyle(Color(rgb: 0x74adff)) }
                    if let shuttle = frame.shuttle {
                        Text(String(format: "≈ %.1f m high", shuttle.y)).foregroundStyle(Color(rgb: 0xffdc66))
                    }
                }
                .padding(.bottom, 10)
            }
            .shuttlType(ShuttlType.labelSmall)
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

    var body: some View {
        let frame = replay.frameAt(seconds: seconds)
        VStack(spacing: 8) {
            if replay.shotCount > 0 {
                HStack {
                    Button("Previous") { seek(replay.adjacentShot(seconds: seconds, forward: false)) }
                    Spacer()
                    Text(frame.shot > 0 ? "Shot \(frame.shot) / \(replay.shotCount)" : "Between shots")
                    Spacer()
                    Button("Next") { seek(replay.adjacentShot(seconds: seconds, forward: true)) }
                }
                .tint(Shuttl.accent)
            }
            Group {
                if replay.shotCount == 0 {
                    Text("Player positions only · No reliable shuttle flight.")
                } else if let clearance = frame.clearance {
                    Text(String(format: "Estimated net clearance %.1f m · Single camera", clearance.doubleValue))
                } else {
                    Text("Shuttle hidden where tracking is uncertain.")
                }
            }
            .foregroundStyle(Shuttl.textSecondary)
        }
        .shuttlType(ShuttlType.bodySmall)
        .padding(.horizontal, ShuttlGutter.page)
        .padding(.vertical, 12)
    }
}

/// Playback with no local video, including cloud downloads on a second phone.
struct StandaloneReplay: View {
    let replay: CourtReplay
    @State private var seconds: Double
    @State private var playing = false
    @State private var rate = 0.5
    @Environment(\.scenePhase) private var phase
    @State private var scene: ReplayScene

    init(replay: CourtReplay, scene: ReplayScene? = nil) {
        _scene = State(initialValue: scene ?? ReplayScene(
            marks: nil, videoWidth: 0, videoHeight: 0, near: [], far: [], fps: 30
        ))
        self.replay = replay
        _seconds = State(initialValue: replay.openingTime)
    }

    var body: some View {
        VStack {
            ReplayCourt(scene: scene, replay: replay, seconds: seconds)
                .aspectRatio(1, contentMode: .fit)
                .clipShape(RoundedRectangle(cornerRadius: 16))
            Slider(value: $seconds, in: replay.start...replay.end)
                .accessibilityLabel("Replay position")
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
            ReplayStatus(replay: replay, seconds: seconds) { seconds = $0 }
        }
        .padding(.horizontal, ShuttlGutter.page)
        .tint(Shuttl.accent)
        .onChange(of: phase) { _, value in if value != .active { playing = false } }
        .task(id: playing) {
            var previous = ProcessInfo.processInfo.systemUptime
            while playing && !Task.isCancelled {
                do { try await Task.sleep(for: .milliseconds(16)) } catch { return }
                let now = ProcessInfo.processInfo.systemUptime
                seconds = min(replay.end, seconds + (now - previous) * rate)
                previous = now
                if seconds >= replay.end { playing = false }
            }
        }
    }
}
