import MetalKit
import Observation
import Shared

/// A drill that is playing on screen: its clock and camera, what the controls
/// show, and what they can ask for. Port of androidApp's `LiveStage`.
@MainActor
@Observable
final class LiveStage: NSObject, MTKViewDelegate {
    /// More pixels than this cost battery and add nothing the eye can see on a moving figure.
    static let mostPixels: CGFloat = 1_600_000

    private(set) var seconds: Float = 1
    private(set) var cues: [StageCue] = []
    private(set) var cameras: [StageCamera] = []
    private(set) var time: Float = 0
    private(set) var cueIndex = 0
    private(set) var playing: Bool
    private(set) var speed: Float = 1
    private(set) var camera: StageCamera = .coach
    /// True once there is a picture, so the stage can fade in instead of flashing empty.
    private(set) var painted = false

    var cue: StageCue? { cues.indices.contains(cueIndex) ? cues[cueIndex] : nil }

    private let exerciseId: String
    private let leftHanded: Bool
    @ObservationIgnored private var stage: DrillStage?
    @ObservationIgnored private var painter: StagePainter?
    @ObservationIgnored private var scratch: [StageScratch] = []
    @ObservationIgnored private var turn = 0
    @ObservationIgnored private let room = DispatchSemaphore(value: 3)
    @ObservationIgnored private weak var view: MTKView?
    @ObservationIgnored private var last: CFTimeInterval = 0
    @ObservationIgnored private var stale = true
    @ObservationIgnored private var covered: (top: Float, bottom: Float) = (0, 0)

    init(exerciseId: String, leftHanded: Bool, playing: Bool) {
        self.exerciseId = exerciseId
        self.leftHanded = leftHanded
        self.playing = playing
    }

    func load() async {
        guard stage == nil, let ready = try? await StageEngine.shared.ready() else { return }
        let id = exerciseId, left = leftHanded
        let made = await Task.detached(priority: .userInitiated) { Loaded(stage: ready.library.stage(exerciseId: id, leftHanded: left)) }.value.stage
        guard stage == nil else { return }
        painter = ready.painter
        scratch = (0..<3).compactMap { _ in StageScratch(device: ready.painter.device) }
        made.playing = playing
        if playing { made.seek(to: 0) }
        made.cover(top: covered.top, bottom: covered.bottom)
        seconds = made.seconds
        cues = made.cues
        cameras = made.cameras
        stage = made
        report()
        if let view { attach(view) }
    }

    func attach(_ view: MTKView) {
        self.view = view
        guard let painter else { return }
        view.device = painter.device
        view.delegate = self
        stale = true
        wake()
    }

    /// Fractions of the height that controls or system bars lie over.
    func cover(top: CGFloat, bottom: CGFloat) {
        covered = (Float(top), Float(bottom))
        stage?.cover(top: covered.top, bottom: covered.bottom)
        wake()
    }

    func togglePlaying() { play(!playing) }
    func play(_ on: Bool) {
        // Asked for before the drill was read: `load` starts it that way.
        playing = on
        ask { $0.playing = on }
    }

    func cycleSpeed() { ask { $0.speed = $0.speed == 1 ? 0.5 : $0.speed == 0.5 ? 0.25 : 1 } }
    func seek(_ seconds: Float) {
        ask {
            $0.playing = false
            $0.seek(to: seconds)
        }
    }

    func showCue(_ index: Int) { ask { $0.showCue(index: Int32(index)) } }
    func step(by count: Int) { ask { $0.showCue(index: $0.cueIndex + Int32(count)) } }
    func choose(_ camera: StageCamera) { ask { $0.choose(camera: camera) } }
    func orbit(dx: CGFloat, dy: CGFloat) { ask { $0.orbit(dx: Float(dx), dy: Float(dy)) } }
    func zoom(_ by: CGFloat) { ask { $0.zoom(by: Float(by)) } }

    private func ask(_ change: (DrillStage) -> Void) {
        guard let stage else { return }
        change(stage)
        report()
        wake()
    }

    private func wake() {
        guard let view, view.isPaused else { return }
        last = 0
        view.isPaused = false
    }

    /// Only what changed: every write redraws the views that read it.
    private func report() {
        guard let stage else { return }
        if time != stage.time { time = stage.time }
        if cueIndex != Int(stage.cueIndex) { cueIndex = Int(stage.cueIndex) }
        if playing != stage.playing { playing = stage.playing }
        if speed != stage.speed { speed = stage.speed }
        if camera != stage.camera { camera = stage.camera }
    }

    nonisolated func mtkView(_ view: MTKView, drawableSizeWillChange size: CGSize) {
        MainActor.assumeIsolated {
            stale = true
            wake()
        }
    }

    nonisolated func draw(in view: MTKView) {
        MainActor.assumeIsolated { paint(view) }
    }

    private func paint(_ view: MTKView) {
        guard let stage, let painter, scratch.count == 3, view.drawableSize.width >= 1, view.drawableSize.height >= 1 else { return }
        let now = CACurrentMediaTime()
        let elapsed = last == 0 ? 0 : now - last
        last = now
        guard stage.advance(elapsed: Float(elapsed)) || stale else {
            // At rest: no more frames until something is asked for.
            view.isPaused = true
            return
        }
        room.wait()
        guard let pass = view.currentRenderPassDescriptor, let drawable = view.currentDrawable, let commands = painter.queue.makeCommandBuffer() else {
            room.signal()
            return
        }
        stale = false
        turn = (turn + 1) % 3
        let size = view.drawableSize
        painter.paint(stage.compose(width: Int32(size.width), height: Int32(size.height), still: false), with: scratch[turn], to: pass, in: commands)
        let room = room
        commands.addCompletedHandler { _ in room.signal() }
        commands.present(drawable)
        commands.commit()
        report()
        if !painted { painted = true }
    }
}

/// Carries a freshly made stage to the main actor, which owns it from then on.
private struct Loaded: @unchecked Sendable {
    let stage: DrillStage
}
