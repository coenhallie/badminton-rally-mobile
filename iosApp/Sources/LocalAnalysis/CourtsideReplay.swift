import Shared
import SwiftUI

/// Map the shared renderer's material colors at the drawing boundary. The
/// camera, court geometry, pose, visibility and all trajectory samples stay shared.
enum CourtsideMaterials {
    static let colors: [UInt32: UInt32] = [
        0x061D1D: 0x161329, 0x064137: 0x2D264E, 0x105646: 0x57458A,
        0x098566: 0x493A7C, 0x3AC385: 0xBB9AFB, 0xE6FFF6: 0xEBE7FF,
        0x06121D: 0x111024, 0x95DFD4: 0xBEB4DF, 0xBBEDDE: 0xEBE5FF,
        0xFFBC5A: 0xEEE9FF, 0xFFDC66: 0xFFF1B5, 0x021F21: 0x100C29,
        0x57FCA8: 0xC2FC62, 0x16CC79: 0x9ADE3B, 0x08765C: 0x49641F,
        0x8FC3FF: 0xBA9BFF, 0x408BFD: 0x9764EB, 0x24459C: 0x4B3381,
        // Shared drill diagrams use a different set of materials.
        0x0A191E: 0x111022, 0x193D3E: 0x352F54, 0x0C2024: 0x1B192F,
        0x053531: 0x231F3F, 0x09514A: 0x44366A, 0x56C2AC: 0xBCA8F9,
        0x0B6659: 0x524087, 0x0D8B71: 0x705AA6, 0x076253: 0x453776,
        0x67EFAF: 0xB398FF, 0xB4FFDC: 0xDAD0FA, 0x59FFAD: 0xC2FC62,
        0x104844: 0x2F2B51, 0x116354: 0x4B3C78, 0x103934: 0x30254B,
        0xADFFCD: 0xDAFFA2, 0x35ED92: 0xA9E048, 0x009266: 0x558426,
        0x4BED99: 0xB1EC57, 0x15BA7C: 0x82BD38, 0x056953: 0x476B20
    ]

    static func color(_ rgb: UInt32) -> Color {
        Color(rgb: Courtside.enabled ? colors[rgb] ?? rgb : rgb)
    }

    /// Used only for tracked point markers, when there is no body pose.
    static func position(_ point: CGPoint, near: Bool, in context: inout GraphicsContext) {
        let tint = Color(rgb: near ? CourtsideInk.lime.dark : CourtsideInk.violet.dark)
        let center = CGPoint(x: point.x, y: point.y - 9)
        let disc = Path(ellipseIn: CGRect(x: center.x - 10, y: center.y - 10, width: 20, height: 20))
        context.drawLayer { layer in
            layer.addFilter(.shadow(color: tint.opacity(0.75), radius: 6))
            layer.fill(disc, with: .color(tint))
        }
        context.stroke(disc, with: .color(Color(rgb: 0x171329)), lineWidth: 1.6)
        let text = Text(near ? "N" : "F").volleyaCanvasType(VolleyaType.wordmark.at(size: 12)).foregroundColor(Color(rgb: 0x171329))
        context.draw(text, at: center)
    }
}

struct CourtsideArena: View {
    var body: some View {
        GeometryReader { proxy in
            RadialGradient(colors: [Color(rgb: 0x42346C), Color(rgb: 0x1B1833), Color(rgb: 0x0B0C10)],
                           center: .center, startRadius: 0, endRadius: max(proxy.size.width, proxy.size.height) * 0.61)
                .overlay {
                    Canvas { context, size in
                        var mesh = Path()
                        let step = size.width / 14
                        for i in -22...22 {
                            let x = CGFloat(i) * step
                            mesh.move(to: CGPoint(x: size.width / 2 + x * 0.42, y: 0))
                            mesh.addLine(to: CGPoint(x: size.width / 2 + x * 1.7, y: size.height))
                        }
                        for i in 1...20 {
                            let t = CGFloat(i) / 20
                            let y = t * (0.4 + 0.6 * t) * size.height
                            mesh.move(to: CGPoint(x: 0, y: y))
                            mesh.addLine(to: CGPoint(x: size.width, y: y))
                        }
                        context.stroke(mesh, with: .color(.white.opacity(0.045)), lineWidth: 0.65)
                    }
                }
        }
        .accessibilityHidden(true)
    }
}

struct CourtsideFlights: View, Equatable {
    static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.replay === rhs.replay && lhs.shot == rhs.shot
    }

    let replay: CourtReplay
    let shot: Int32
    let seek: (Double) -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var detail: String {
        guard shot > 0 else { return "Estimated height over time" }
        let index = shot - 1
        let type = replay.frameAt(seconds: replay.shotTime(index: index)).recovered ? "Recovered" : "Fitted"
        guard let peak = replay.shotHeights(index: index).map(\.y).max() else { return type }
        return type + String(format: " · Estimated peak %.1f m", peak)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: VolleyaSpacing.contentGap) {
            Divider()
            CourtsideHeading(title: "Shuttle flights", detail: detail)
            ScrollViewReader { reader in
                ScrollView(.horizontal, showsIndicators: false) {
                    LazyHStack(spacing: VolleyaSpacing.rowGap) {
                        ForEach(0..<Int(replay.shotCount), id: \.self) { index in
                            Button { seek(replay.shotTime(index: Int32(index))) } label: {
                                FlightTile(replay: replay, index: Int32(index), selected: index + 1 == shot)
                                    .equatable()
                            }
                            .buttonStyle(.plain)
                            .accessibilityAddTraits(index + 1 == shot ? .isSelected : [])
                            .id(index)
                        }
                    }
                }
                .onChange(of: shot, initial: true) { old, new in
                    guard new > 0 else { return }
                    withAnimation(reduceMotion || new == old ? nil : .easeOut(duration: 0.2)) {
                        reader.scrollTo(Int(new - 1), anchor: .center)
                    }
                }
            }
        }
    }
}

/// Keep the Kotlin sample conversion out of playback ticks. Adjacent tiles
/// use the same height scale, starting at court level.
private struct FlightTile: View, Equatable {
    let replay: CourtReplay
    let index: Int32
    let selected: Bool

    static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.replay === rhs.replay && lhs.index == rhs.index && lhs.selected == rhs.selected
    }

    var body: some View {
        let path = replay.shotHeights(index: index)
        let recovered = replay.frameAt(seconds: replay.shotTime(index: index)).recovered
        let tint = recovered ? Color(light: 0x9C4B00, dark: 0xFFBC5A) : Courtside.accent
        let peak = path.map(\.y).max()
        let label = recovered ? "Recovered" : "Fitted"
        VStack(spacing: 8) {
            Canvas { context, size in
                guard let start = path.first?.x, let end = path.last?.x, end > start else { return }
                let scale = max(1, replay.highestShot)
                var arc = Path()
                for (i, sample) in path.enumerated() {
                    let p = CGPoint(x: (sample.x - start) / (end - start) * size.width,
                                    y: size.height * (1 - sample.y / scale))
                    if i == 0 { arc.move(to: p) } else { arc.addLine(to: p) }
                }
                context.stroke(arc, with: .color(tint),
                               style: StrokeStyle(lineWidth: 1.8, lineCap: .round, dash: recovered ? [2, 3] : []))
            }
            .frame(width: 40, height: 23)
            .overlay(alignment: .bottom) { Divider() }
            Text("\(index + 1)").volleyaType(VolleyaType.labelMedium)
                .lineLimit(1)
                .foregroundStyle(selected ? Courtside.accent : Volleya.textSecondary)
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 11)
        .frame(minWidth: 56)
        .background(selected ? Courtside.accent.opacity(0.10) : Courtside.surface, in: RoundedRectangle(cornerRadius: 15))
        .overlay(RoundedRectangle(cornerRadius: 15).strokeBorder(selected ? Courtside.accent : Volleya.border))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Flight \(index + 1), \(label)" + (peak.map { String(format: ", estimated peak %.1f metres", $0) } ?? ""))
    }
}
