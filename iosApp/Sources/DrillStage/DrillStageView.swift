import MetalKit
import Shared
import SwiftUI

/// What the stage and its controls are drawn in. The hall is dark in both
/// themes, so these do not follow the theme either.
private enum StageInk {
    /// The hall behind the athlete, for the moment before there is a picture.
    static let backdrop = LinearGradient(
        stops: [
            .init(color: Color(rgb: 0x352D4C), location: 0),
            .init(color: Color(rgb: 0x3B3159), location: 0.45),
            .init(color: Color(rgb: 0x5E45B4), location: 1),
        ],
        startPoint: .top, endPoint: .bottom
    )
    static let onAccent = Color(rgb: 0x17200A)
    static let stop = Color(rgb: 0x2A1D55)
}

/// How much of `size` to draw so that no more than `pixels` are painted.
private func fitting(_ size: CGSize, pixels: CGFloat) -> CGSize {
    guard size.width >= 1, size.height >= 1 else { return CGSize(width: 1, height: 1) }
    let scale = min(1, (pixels / (size.width * size.height)).squareRoot())
    return CGSize(width: (size.width * scale).rounded(), height: (size.height * scale).rounded())
}

/// The drill's key moment as a picture, for a card. Purely an image: the card
/// around it says what it is.
struct DrillStill: View {
    let exerciseId: String
    let leftHanded: Bool

    var body: some View {
        GeometryReader { space in
            Picture(exerciseId: exerciseId, leftHanded: leftHanded, size: space.size)
        }
        .background(StageInk.backdrop)
        .accessibilityHidden(true)
    }

    private struct Picture: View {
        let exerciseId: String
        let leftHanded: Bool
        let size: CGSize

        @Environment(\.displayScale) private var displayScale
        @State private var drawn: (key: StageEngine.StillKey, image: UIImage)?

        var body: some View {
            let pixels = fitting(
                CGSize(width: size.width * displayScale, height: size.height * displayScale),
                pixels: LiveStage.mostPixels / 2
            )
            let key = StageEngine.StillKey(
                exerciseId: exerciseId, leftHanded: leftHanded, width: Int(pixels.width), height: Int(pixels.height)
            )
            let image = drawn?.key == key ? drawn?.image : StageEngine.shared.cachedStill(key)
            ZStack {
                if let image {
                    Image(uiImage: image).resizable().transition(.opacity)
                }
            }
            .frame(width: size.width, height: size.height)
            .task(id: key) {
                guard key.width > 1, image == nil, let made = await StageEngine.shared.still(key) else { return }
                withAnimation(.easeOut(duration: 0.18)) { drawn = (key, made) }
            }
        }
    }
}

/// The drill, live. Drag to walk around it, pinch to come closer, tap to stop
/// and go. The current cue and the transport lie over the floor; `dim` quiets it
/// between sets. Port of androidApp's `DrillStageView`.
struct DrillStageView: View {
    let live: LiveStage
    var topInset: CGFloat = 0
    var dim = false
    var scrubber = true

    @State private var dragged: CGSize = .zero
    @State private var pinched: CGFloat = 1

    var body: some View {
        GeometryReader { space in
            let covered = Covered(height: space.size.height, top: topInset, bottom: scrubber ? 84 : 44)
            ZStack(alignment: .bottom) {
                StageSurface(live: live)
                    .opacity(live.painted ? 1 : 0)
                    .animation(.easeOut(duration: 0.22), value: live.painted)
                Color.black
                    .opacity(dim ? 0.5 : 0)
                    .animation(.easeInOut(duration: 0.3), value: dim)
                    .allowsHitTesting(false)
                Color.clear
                    .contentShape(Rectangle())
                    .onTapGesture { live.togglePlaying() }
                    .gesture(drag(in: space.size).simultaneously(with: pinch))
                    .accessibilityElement()
                    .accessibilityLabel(ExercisesCopy.shared.STAGE_DESCRIPTION)
                    .accessibilityValue(live.cue?.label ?? "")
                    .accessibilityAddTraits(.isImage)
                    .accessibilityAction(named: live.playing ? ExercisesCopy.shared.PAUSE : ExercisesCopy.shared.PLAY) {
                        live.togglePlaying()
                    }
                controls
            }
            .onChange(of: covered, initial: true) { _, now in
                guard now.height > 0 else { return }
                live.cover(top: now.top / now.height, bottom: now.bottom / now.height)
            }
        }
        .background(StageInk.backdrop)
        .clipped()
        .task { await live.load() }
    }

    private struct Covered: Equatable {
        let height: CGFloat
        let top: CGFloat
        let bottom: CGFloat
    }

    private func drag(in size: CGSize) -> some Gesture {
        DragGesture(minimumDistance: 6)
            .onChanged { value in
                let step = CGSize(width: value.translation.width - dragged.width, height: value.translation.height - dragged.height)
                dragged = value.translation
                live.orbit(dx: step.width / size.width, dy: step.height / size.height)
            }
            .onEnded { _ in dragged = .zero }
    }

    private var pinch: some Gesture {
        MagnifyGesture()
            .onChanged { value in
                live.zoom(value.magnification / pinched)
                pinched = value.magnification
            }
            .onEnded { _ in pinched = 1 }
    }

    private var controls: some View {
        VStack(spacing: 0) {
            HStack(spacing: 2) {
                Text(live.cue?.label ?? "")
                    .volleyaType(VolleyaType.headlineLarge)
                    .foregroundStyle(VolleyaVideoOverlay.progress)
                    .shadow(color: Color(rgb: 0x150C30).opacity(0.6), radius: 5, y: 1)
                    .lineLimit(2)
                    .minimumScaleFactor(0.6)
                    // Already the largest words here, and larger ones would cover the athlete.
                    .dynamicTypeSize(...DynamicTypeSize.xLarge)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.trailing, 6)
                    .allowsHitTesting(false)
                    .accessibilityHidden(true)
                transport("backward.end.fill", ExercisesCopy.shared.PREVIOUS_POSITION) { live.step(by: -1) }
                transport(
                    live.playing ? "pause.fill" : "play.fill",
                    live.playing ? ExercisesCopy.shared.PAUSE : ExercisesCopy.shared.PLAY,
                    strong: true
                ) { live.togglePlaying() }
                transport("forward.end.fill", ExercisesCopy.shared.NEXT_POSITION) { live.step(by: 1) }
            }
            if scrubber {
                StageScrubber(live: live)
            } else {
                Color.clear.frame(height: 12)
            }
        }
        .padding(.horizontal, 16)
    }

    private func transport(_ symbol: String, _ label: String, strong: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol)
                .volleyaFixedType(VolleyaType.titleLarge.at(size: strong ? 18 : 14))
                .foregroundStyle(strong ? StageInk.onAccent : VolleyaVideoOverlay.text)
                .frame(width: strong ? 46 : 38, height: strong ? 46 : 38)
                .background(strong ? VolleyaVideoOverlay.progress : VolleyaVideoOverlay.scrim, in: Circle())
                .frame(width: 48, height: 48)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

private struct StageSurface: UIViewRepresentable {
    let live: LiveStage

    func makeUIView(context: Context) -> Surface {
        let view = Surface()
        live.attach(view)
        return view
    }

    func updateUIView(_ view: Surface, context: Context) {}

    static func dismantleUIView(_ view: Surface, coordinator: ()) {
        view.isPaused = true
        view.delegate = nil
    }

    final class Surface: MTKView {
        init() {
            super.init(frame: .zero, device: nil)
            isPaused = true
            isOpaque = true
            isUserInteractionEnabled = false
            autoResizeDrawable = false
            preferredFramesPerSecond = 60
            colorPixelFormat = StagePainter.colour
            depthStencilPixelFormat = StagePainter.depth
            depthStencilStorageMode = .memoryless
            sampleCount = StagePainter.samples
        }

        @available(*, unavailable)
        required init(coder: NSCoder) { fatalError("Made in code only") }

        override func layoutSubviews() {
            super.layoutSubviews()
            let scale = window?.screen.scale ?? traitCollection.displayScale
            let wanted = fitting(
                CGSize(width: bounds.width * scale, height: bounds.height * scale), pixels: LiveStage.mostPixels
            )
            if wanted != drawableSize { drawableSize = wanted }
        }
    }
}

/// The whole movement as a line, with a stop at each cue. A press near a stop lands on it.
private struct StageScrubber: View {
    let live: LiveStage

    private static let pad: CGFloat = 7
    @State private var pressed = false

    var body: some View {
        GeometryReader { space in
            let wide = space.size.width - 2 * Self.pad
            let (cues, seconds, time) = (live.cues, live.seconds, live.time)
            Canvas { context, size in
                guard !cues.isEmpty else { return }
                let middle = size.height / 2
                func x(_ at: Float) -> CGFloat { Self.pad + wide * CGFloat(at / seconds) }
                func line(to end: CGFloat) -> Path {
                    Path(roundedRect: CGRect(x: Self.pad, y: middle - 2, width: max(0, end - Self.pad), height: 4), cornerRadius: 2)
                }
                func dot(_ at: CGFloat, _ radius: CGFloat) -> Path {
                    Path(ellipseIn: CGRect(x: at - radius, y: middle - radius, width: radius * 2, height: radius * 2))
                }
                let now = x(time)
                context.fill(line(to: Self.pad + wide), with: .color(.white.opacity(0.28)))
                context.fill(line(to: now), with: .color(VolleyaVideoOverlay.progress))
                for cue in cues {
                    context.fill(dot(x(cue.seconds), 5.5), with: .color(StageInk.stop))
                    let passed = cue.seconds <= time
                    context.fill(dot(x(cue.seconds), 3.5), with: .color(passed ? VolleyaVideoOverlay.progress : .white.opacity(0.85)))
                }
                context.fill(dot(now, 7), with: .color(.white))
            }
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        let part = Float(min(1, max(0, (value.location.x - Self.pad) / max(1, wide))))
                        let at = part * live.seconds * 0.9999
                        if !pressed {
                            pressed = true
                            let near = live.cues.indices.min { abs(live.cues[$0].seconds - at) < abs(live.cues[$1].seconds - at) }
                            if let near, CGFloat(abs(live.cues[near].seconds - at) / live.seconds) * wide < 14 {
                                return live.showCue(near)
                            }
                        } else if abs(value.translation.width) < 3 {
                            return
                        }
                        live.seek(at)
                    }
                    .onEnded { _ in pressed = false }
            )
        }
        .frame(height: 44)
        .accessibilityElement()
        .accessibilityLabel(ExercisesCopy.shared.SCRUBBER_LABEL)
        .accessibilityValue(
            live.cue.map {
                ExercisesCopy.shared.positionLabel(label: $0.label, index: Int32(live.cueIndex), count: Int32(live.cues.count))
            } ?? ""
        )
        .accessibilityAdjustableAction { direction in
            live.step(by: direction == .increment ? 1 : -1)
        }
    }
}

/// Speed, over the top corner of the stage.
struct StageSpeed: View {
    let live: LiveStage

    var body: some View {
        let normal = live.speed == 1
        Button { live.cycleSpeed() } label: {
            Text(ExercisesCopy.shared.speedLabel(speed: live.speed))
                .volleyaFixedType(VolleyaType.labelMedium)
                .monospacedDigit()
                .foregroundStyle(normal ? VolleyaVideoOverlay.text : StageInk.onAccent)
                .padding(.horizontal, 10)
                .frame(minWidth: 52, minHeight: 38)
                .background(normal ? VolleyaVideoOverlay.scrim : VolleyaVideoOverlay.progress, in: Capsule())
                .frame(minHeight: 48)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(ExercisesCopy.shared.speedDescription(speed: live.speed))
    }
}

/// A round button over a corner of the stage.
struct StageCornerButton: View {
    let symbol: String
    let label: String
    var value: String? = nil
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: symbol)
                .volleyaFixedType(VolleyaType.titleLarge.at(size: 15))
                .foregroundStyle(VolleyaVideoOverlay.text)
                .frame(width: 38, height: 38)
                .background(VolleyaVideoOverlay.scrim, in: Circle())
                .frame(width: 48, height: 48)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
        .accessibilityValue(value ?? "")
    }
}

/// Where to watch from. None is lit while a finger has moved the camera somewhere of its own.
struct StageCameras: View {
    let live: LiveStage

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(live.cameras, id: \.self) { camera in
                    let chosen = live.camera == camera
                    Button { live.choose(camera) } label: {
                        Text(ExercisesCopy.shared.cameraLabel(camera: camera))
                            .volleyaType(VolleyaType.labelMedium)
                            .foregroundStyle(chosen ? Volleya.onAccent : Volleya.textSecondary)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            .background(chosen ? Volleya.accent : Volleya.bgSecondary, in: Capsule())
                            .overlay(Capsule().strokeBorder(chosen ? Volleya.accent : Volleya.border, lineWidth: 1))
                            .frame(minHeight: 48)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(chosen ? .isSelected : [])
                }
            }
            .padding(.horizontal, VolleyaGutter.page)
        }
        .frame(minHeight: 48)
        .accessibilityElement(children: .contain)
        .accessibilityLabel(ExercisesCopy.shared.CAMERA_LABEL)
    }
}

/// The written steps, each lighting up as the athlete reaches it. A tap goes to its first position.
struct StageSteps: View {
    let live: LiveStage
    let steps: [String]

    @ScaledMetric(relativeTo: .footnote) private var disc: CGFloat = 26

    var body: some View {
        let current = live.cue.map { Int($0.step) }
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(steps.enumerated()), id: \.offset) { index, step in
                let now = current == index + 1
                let first = live.cues.firstIndex { Int($0.step) == index + 1 }
                let row = HStack(alignment: .top, spacing: 12) {
                    Text("\(index + 1)")
                        .volleyaType(VolleyaType.labelMedium)
                        .foregroundStyle(now ? Volleya.onAccent : Volleya.textSecondary)
                        .frame(width: disc, height: disc)
                        .background(now ? Volleya.accent : Volleya.bgSecondary, in: Circle())
                        .overlay(Circle().strokeBorder(now ? Volleya.accent : Volleya.border, lineWidth: 1))
                    Text(step)
                        .volleyaType(VolleyaType.bodyMedium)
                        .foregroundStyle(now ? Volleya.textHeading : Volleya.textSecondary)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.top, 3)
                }
                .padding(.vertical, 8)
                .frame(minHeight: 48)
                .contentShape(Rectangle())
                if let first {
                    Button { live.showCue(first) } label: { row }
                        .buttonStyle(.plain)
                        .accessibilityAddTraits(now ? .isSelected : [])
                } else {
                    row.accessibilityElement(children: .combine)
                }
            }
        }
    }
}
