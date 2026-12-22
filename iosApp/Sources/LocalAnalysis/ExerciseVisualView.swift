import Shared
import SwiftUI

/// A closed card has no playback clock. The expanded guide owns playback.
struct ExerciseThumbnail: View {
    let exerciseId: String
    let racketArm: RacketArm?

    var body: some View {
        DrillCanvas(shapes: DrillSceneKt.drillThumbnail(exerciseId: exerciseId, mirrorX: racketArm == .left))
            .frame(width: 60, height: 60)
            .clipShape(RoundedRectangle(cornerRadius: VolleyaRadius.small))
            .accessibilityHidden(true)
    }
}

/// The court and figure use the same clock for playback, stepping and slow motion.
struct ExerciseVisualView: View {
    let exerciseId: String
    let racketArm: RacketArm?

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var paused = false
    @State private var slowMo = false
    @State private var anchorDate = Date()
    @State private var anchorElapsed: TimeInterval = 0

    var body: some View {
        let visual = ExerciseVisualsKt.visualFor(exerciseId: exerciseId)
        let mirrorX = racketArm == .left
        let frameCount = max(1, visual.pose.keyframes.count)
        let poseCycle = max(0.4, visual.pose.cycleSeconds)

        TimelineView(.animation(paused: reduceMotion || paused)) { timeline in
            let speed = slowMo ? 0.5 : 1.0
            let elapsed = paused
                ? anchorElapsed
                : anchorElapsed + max(0, timeline.date.timeIntervalSince(anchorDate)) * speed
            let posePhase = phase01(elapsed: reduceMotion ? anchorElapsed : elapsed, cycleSeconds: poseCycle)
            let sampledPose = ExerciseVisualsKt.samplePose(
                sequence: visual.pose,
                phase01: posePhase,
                mirrorX: mirrorX
            )
            let courtState = visual.courtPath.map {
                ExerciseVisualsKt.sampleCourtState(path: $0, phase01: posePhase, mirrorX: mirrorX)
            }
            let stepBy: (Int) -> Void = { delta in
                let index = (Int(sampledPose.keyframeIndex) + delta + frameCount) % frameCount
                anchorElapsed = Double(visual.pose.phaseAt(index: Int32(index))) * poseCycle
                paused = true
            }
            let destination = visual.courtPath?.destinationLabel(index: sampledPose.keyframeIndex, mirrorX: mirrorX)
                ?? ExercisesCopy.shared.COURT_VISUAL_CAPTION
            let summary = visual.courtPath != nil
                ? "\(destination), \(ExercisesCopy.shared.poseCaption(phaseLabel: sampledPose.label))"
                : ExercisesCopy.shared.poseCaption(phaseLabel: sampledPose.label)

            VStack(alignment: .leading, spacing: 8) {
                Button {
                    reduceMotion ? stepBy(1) : togglePlayback()
                } label: {
                    if let path = visual.courtPath, let courtState {
                        HStack(alignment: .top, spacing: 8) {
                            VisualTile(
                                caption: destination,
                                captionColor: Volleya.textSecondary,
                                tileHeight: 152
                            ) {
                                DrillCanvas(shapes: DrillCourtKt.drillCourt(path: path, state: courtState, mirrorX: mirrorX))
                            }
                            VisualTile(
                                caption: sampledPose.label,
                                captionColor: Volleya.accentDark,
                                tileHeight: 152
                            ) {
                                DrillCanvas(shapes: DrillAthleteKt.drillAthlete(pose: sampledPose))
                            }
                        }
                    } else {
                        VisualTile(
                            caption: sampledPose.label,
                            captionColor: Volleya.accentDark,
                            tileHeight: 164
                        ) {
                            DrillCanvas(shapes: DrillAthleteKt.drillAthlete(pose: sampledPose))
                        }
                    }
                }
                .buttonStyle(.plain)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(summary)
                .accessibilityHint(
                    reduceMotion
                        ? "Double tap to step through poses"
                        : (paused ? "Double tap to play animation" : "Double tap to pause animation")
                )

                // Step through the same milestones at either playback speed.
                HStack(alignment: .center) {
                    HStack(spacing: 6) {
                        ControlPill(label: "Prev", highlighted: false) { stepBy(-1) }
                        Text("\(sampledPose.keyframeIndex + 1) / \(frameCount)")
                            .volleyaType(VolleyaType.labelSmall)
                            .monospacedDigit()
                            .foregroundStyle(Volleya.textSecondary)
                        ControlPill(label: "Next", highlighted: false) { stepBy(1) }
                    }

                    Spacer(minLength: 8)

                    HStack(spacing: 6) {
                        if !reduceMotion {
                            ControlPill(
                                label: slowMo ? ExercisesCopy.shared.SPEED_SLOW : ExercisesCopy.shared.SPEED_NORMAL,
                                highlighted: slowMo
                            ) {
                                let now = Date()
                                if !paused {
                                    anchorElapsed += max(0, now.timeIntervalSince(anchorDate)) * (slowMo ? 0.5 : 1.0)
                                    anchorDate = now
                                }
                                slowMo.toggle()
                            }
                            ControlPill(label: paused ? "Play" : "Pause", highlighted: false) {
                                togglePlayback()
                            }
                        }
                    }
                }
            }
        }
        .onChange(of: reduceMotion) {
            if reduceMotion {
                anchorElapsed = 0
                paused = true
            }
        }
    }

    private func togglePlayback() {
        if paused {
            anchorDate = Date()
            paused = false
        } else {
            let now = Date()
            anchorElapsed += max(0, now.timeIntervalSince(anchorDate)) * (slowMo ? 0.5 : 1.0)
            anchorDate = now
            paused = true
        }
    }

    private func phase01(elapsed: TimeInterval, cycleSeconds: Double) -> Float {
        let cycle = max(0.4, cycleSeconds)
        return Float((elapsed / cycle).truncatingRemainder(dividingBy: 1.0))
    }
}

private struct ControlPill: View {
    let label: String
    let highlighted: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(label)
                .volleyaType(VolleyaType.labelSmall)
                .foregroundStyle(highlighted ? Volleya.onAccent : Volleya.textSecondary)
                .padding(.horizontal, 9)
                .padding(.vertical, 6)
                .background(highlighted ? Volleya.accent : Volleya.bg, in: Capsule())
                .overlay(
                    Capsule()
                        .stroke(highlighted ? Volleya.accent : Volleya.border, lineWidth: 1)
                )
        }
        .buttonStyle(.plain)
    }
}

private struct VisualTile<Content: View>: View {
    let caption: String
    let captionColor: Color
    let tileHeight: CGFloat
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(spacing: 4) {
            content()
                .frame(maxWidth: .infinity)
                .frame(height: tileHeight)
                .clipShape(RoundedRectangle(cornerRadius: VolleyaRadius.small))
                .overlay(
                    RoundedRectangle(cornerRadius: VolleyaRadius.small)
                        .stroke(Volleya.border, lineWidth: 1)
                )
            Text(caption)
                .volleyaType(VolleyaType.labelSmall)
                .foregroundStyle(captionColor)
                .lineLimit(2)
                .multilineTextAlignment(.center)
                .truncationMode(.tail)
        }
        .frame(maxWidth: .infinity)
    }
}

private struct DrillCanvas: View {
    let shapes: [DrillShape]

    var body: some View {
        Canvas { context, size in
            let side = min(size.width, size.height) * 0.96
            guard side > 0 else { return }
            let left = (size.width - side) / 2
            let top = (size.height - side) / 2
            func point(_ p: VisualPoint) -> CGPoint {
                CGPoint(x: left + CGFloat(p.x) * side, y: top + CGFloat(p.y) * side)
            }
            for shape in shapes {
                let points = shape.points
                guard let first = points.first else { continue }
                let start = point(first)
                var path = Path()
                if shape.radiusX > 0 {
                    let rx = CGFloat(shape.radiusX) * side
                    let ry = CGFloat(shape.radiusY) * side
                    path.addEllipse(in: CGRect(x: start.x - rx, y: start.y - ry, width: rx * 2, height: ry * 2))
                } else {
                    path.move(to: start)
                    for p in points.dropFirst() { path.addLine(to: point(p)) }
                }
                let color = CourtsideMaterials.color(UInt32(shape.rgb))
                let paint: GraphicsContext.Shading
                if let light = shape.gradient {
                    let ramp = Gradient(colors: [
                        color, CourtsideMaterials.color(UInt32(light.middleRgb)), CourtsideMaterials.color(UInt32(light.endRgb)),
                    ])
                    paint = .linearGradient(ramp, startPoint: point(light.start), endPoint: point(light.end))
                } else {
                    paint = .color(color)
                }
                context.opacity = Double(shape.alpha)
                if shape.width == 0 {
                    context.fill(path, with: paint)
                } else {
                    let style = StrokeStyle(
                        lineWidth: side * CGFloat(shape.width), lineCap: .round, lineJoin: .round,
                        dash: shape.dashed ? [0.02 * side, 0.026 * side] : []
                    )
                    context.stroke(path, with: paint, style: style)
                }
            }
        }
    }
}
