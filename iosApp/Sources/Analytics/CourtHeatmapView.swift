import Shared
import SwiftUI

/// Where the player spent the match, drawn on the court rather than on the
/// video. Port of Android's `CourtHeatmapView`.
///
/// The court is the frame of reference on purpose. The web app bins into
/// video-normalised pixels, which ties the picture to where the camera stood:
/// two matches cannot be compared, and because perspective makes a pixel near
/// the camera cover less court than one at the far baseline, a fixed pixel blur
/// is a spatially varying blur in the real world. Drawn in metres, one cell is
/// one cell everywhere.
///
/// Aspect ratio comes from the real court, so the drawing cannot silently
/// stretch and misrepresent how far the player actually ranged.
///
/// `rallies`, when given, draws play alone: the map, the time under it and the
/// share of frames with the player are all over the rally frames. Nil is the
/// whole match.
struct CourtHeatmapView: View {
    let track: PlayerTrack
    let fps: Double
    var rallies: RallyFrames? = nil
    var cellSizeM: Double = CourtOccupancy.companion.DEFAULT_CELL_SIZE_M

    var study: CourtAnalysis? = nil
    var side: CourtSide = .near
    @State private var estimates = true
    @State private var rendered: RenderedHeatmap? = nil

    @State private var renderedFor: Inputs?
    @State private var expanded = false
    @Environment(\.dynamicTypeSize) private var typeSize

    private struct RenderedHeatmap: Sendable {
        let image: CGImage?
        let totalSeconds: Double
        let coverage: Double
        let hasRallies: Bool
        var zones = ""
        var timeLabel = ""
        var quality = ""
        var poseOnly = false
        var shares: CourtShares?
    }

    private struct Inputs: Equatable {
        let study: ObjectIdentifier?
        let side: CourtSide
        let estimates: Bool
        let trackId: ObjectIdentifier
        let sampleCount: Int
        let framesWithPose: Int32
        let fps: Double
        let cellSizeM: Double
        let hasRallies: Bool
        let rallyFrameCount: Int32
        let firstSampleRallyEnd: Int32?
    }

    private var inputs: Inputs {
        Inputs(
            study: study.map { ObjectIdentifier($0) },
            side: side, estimates: estimates,
            trackId: ObjectIdentifier(track),
            sampleCount: track.samples.count,
            framesWithPose: track.framesWithPose,
            fps: fps,
            cellSizeM: cellSizeM,
            hasRallies: rallies != nil,
            rallyFrameCount: rallies?.frameCount ?? -1,
            firstSampleRallyEnd: track.samples.first.flatMap { rallies?.endOf(frame: $0.frame)?.int32Value }
        )
    }

    var body: some View {
        Group {
            if track.samples.isEmpty {
                PanelMessage(text: whyEmpty(track))
            } else if let rendered, renderedFor == inputs {
                if rendered.hasRallies && rendered.totalSeconds == 0 {
                    PanelMessage(text: HeatmapScopeKt.HEATMAP_NO_RALLY_SAMPLES)
                } else if Courtside.enabled {
                    report(rendered)
                } else {
                    VStack(spacing: 0) {
                        courtCard(rendered)
                        scale
                        if !rendered.zones.isEmpty {
                            VStack(alignment: .leading, spacing: 8) {
                                Text(rendered.zones).volleyaType(VolleyaType.bodyMedium)
                                Text(rendered.timeLabel).foregroundStyle(Volleya.textSecondary)
                                Toggle("Estimate short gaps", isOn: $estimates)
                                if !rendered.quality.isEmpty {
                                    Text(rendered.quality).foregroundStyle(Volleya.textSecondary)
                                }
                            }
                            .volleyaType(VolleyaType.bodySmall)
                            .padding(.horizontal, VolleyaGutter.page)
                            .padding(.bottom, 12)
                        }
                        summary(totalSeconds: rendered.totalSeconds, coverage: rendered.coverage, poseOnly: rendered.poseOnly)
                        Spacer(minLength: VolleyaGutter.page)
                    }
                }
            } else {
                // One frame while occupancy binning and smoothing run off the main thread.
                if Courtside.enabled { ProgressView().frame(maxWidth: .infinity, minHeight: 220) }
                else { Color.clear.frame(height: 0) }
            }
        }
        .task(id: inputs) {
            guard !track.samples.isEmpty else {
                rendered = nil
                return
            }
            let key = inputs
            let track = track
            let fps = fps
            let rallies = rallies
            let cellSizeM = cellSizeM
            let study = study
            let side = side
            let estimates = estimates
            let result = await Task.detached(priority: .userInitiated) {
                CourtHeatmapView.render(track: track, fps: fps, rallies: rallies, cellSizeM: cellSizeM,
                                        study: study, side: side, estimates: estimates)
            }.value
            guard !Task.isCancelled else { return }
            renderedFor = key
            rendered = result
        }
    }

    private nonisolated static func render(
        track: PlayerTrack,
        fps: Double,
        rallies: RallyFrames?,
        cellSizeM: Double,
        study: CourtAnalysis?, side: CourtSide, estimates: Bool
    ) -> RenderedHeatmap {
        if let study {
            let map = study.heat(side: side, ralliesOnly: rallies != nil, estimates: estimates)
            let grid = map.grid.map { $0.map { $0.doubleValue } }
            return RenderedHeatmap(
                image: Self.heatImage(grid: grid, peak: map.peak),
                totalSeconds: map.observedSeconds, coverage: map.coverage, hasRallies: rallies != nil,
                zones: CourtSummaryKt.courtZones(map: map), timeLabel: CourtSummaryKt.courtTime(map: map),
                quality: CourtSummaryKt.courtQuality(study: study, map: map, ralliesOnly: rallies != nil),
                poseOnly: map.poseCoverageOnly,
                shares: map.observedSeconds + map.estimatedSeconds > 0
                    ? CourtShares(front: map.frontShare, middle: map.midShare, rear: map.rearShare) : nil
            )
        }
        let occupancy = CourtOccupancy(cellSizeM: cellSizeM, marginM: CourtLayout.marginM)
        occupancy.addAll(samples: track.samples, fps: fps, within: rallies)
        let coverage = rallies?.coverage(track: track) ?? track.coverage
        if rallies != nil && occupancy.totalSeconds == 0 {
            return RenderedHeatmap(image: nil, totalSeconds: 0, coverage: coverage, hasRallies: true)
        }
        let grid = occupancy.smoothed(sigmaM: CourtOccupancy.companion.DEFAULT_SIGMA_M)
            .map { $0.map { $0.doubleValue } }
        let peak = grid.flatMap { $0 }.max() ?? 0
        let image = Self.heatImage(grid: grid, peak: peak)
        return RenderedHeatmap(
            image: image,
            totalSeconds: occupancy.totalSeconds,
            coverage: coverage,
            hasRallies: rallies != nil
        )
    }

    // MARK: - The court

    @ViewBuilder
    private func courtCard(_ rendered: RenderedHeatmap) -> some View {
        CourtCard {
            // One pixel per cell, scaled up by the renderer rather than drawn as
            // rectangles.
            //
            // Rectangles produced two artefacts on Android that made a smooth
            // field look like data it is not: each cell drawn a pixel oversized
            // to avoid hairline gaps, so neighbours double-blended into a bright
            // grid; and every cell with any value floored to 15% opacity, which
            // turned the Gaussian tail into a solid plateau with a hard
            // rectangular edge. Interpolating an image has no seams to cover and
            // lets the tail reach zero.
            if let image = rendered.image {
                Image(decorative: image, scale: 1)
                    .resizable()
                    .interpolation(.high)
            }
            Canvas { context, size in
                Self.drawCourt(context: &context, size: size, marginM: CourtLayout.marginM)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Self.spoken(rendered))
    }

    private static func spoken(_ rendered: RenderedHeatmap) -> String {
        let scope = rendered.hasRallies ? "during rallies" : "across the whole match"
        let seconds = String(format: "%.1f", rendered.totalSeconds)
        let frames = rendered.poseOnly ? "frames with a pose" : "frames"
        return "Court position heatmap \(scope). \(seconds) seconds observed, player found in \(Int(rendered.coverage * 100)) percent of \(frames)."
    }

    /// The scale, said once under the court as the mock says it: the ramp itself
    /// from nothing to the hottest cell, and the words for its ends.
    private var scale: some View {
        HStack(spacing: 12) {
            LinearGradient(
                colors: [Self.cool.opacity(0), Self.cool, Self.hot],
                startPoint: .leading, endPoint: .trailing
            )
            .frame(height: 3)
            .clipShape(Capsule())
            Text("Low to high")
                .volleyaType(VolleyaType.bodySmall)
                .foregroundStyle(Volleya.textTertiary)
        }
        .padding(.horizontal, VolleyaGutter.page)
        .padding(.vertical, 18)
    }

    private func summary(totalSeconds: Double, coverage: Double, poseOnly: Bool) -> some View {
        HStack(spacing: 8) {
            // Two lines for the caption: both of these run longer than half a
            // phone, and the shared tile's one-line default would ellipsize
            // "Frames with the player" to "Frames with the…".
            VolleyaStatTile(
                value: String(format: "%.1f", totalSeconds < 60 ? totalSeconds : totalSeconds / 60),
                unit: totalSeconds < 60 ? " s" : " min", label: "Observed", labelLineLimit: 2
            )
            VolleyaStatTile(
                value: "\(Int(coverage * 100))",
                unit: "%", label: poseOnly ? "Pose frames with position" : "Frames with the player", labelLineLimit: 2
            )
        }
        .padding(.horizontal, VolleyaGutter.page)
    }

    // MARK: - Drawing

    /// The occupancy field as one small image, one pixel per cell.
    ///
    /// Alpha rises with occupancy and reaches zero where there is none, so the
    /// edge of the data is where the player stopped going rather than where the
    /// grid happens to end.
    nonisolated static func heatImage(grid: [[Double]], peak: Double) -> CGImage? {
        guard peak > 0, let first = grid.first, !first.isEmpty else { return nil }
        let rows = grid.count
        let columns = first.count
        var pixels = [UInt8](repeating: 0, count: rows * columns * 4)
        for r in 0..<rows {
            for c in 0..<columns {
                // Square root rather than linear: occupancy is heavily peaked
                // around a base position, and a linear ramp renders everywhere
                // else as empty when it is not.
                let t = min(max((grid[r][c] / peak).squareRoot(), 0), 1)
                let colour = Self.ramp(t)
                let alpha = Courtside.enabled ? min(1, t * 2.2) : t
                // Premultiplied, because that is what the bitmap context below
                // declares. Storing straight alpha there tints the cool end
                // toward white as it fades.
                let at = (r * columns + c) * 4
                pixels[at] = UInt8(colour.0 * alpha * 255)
                pixels[at + 1] = UInt8(colour.1 * alpha * 255)
                pixels[at + 2] = UInt8(colour.2 * alpha * 255)
                pixels[at + 3] = UInt8(alpha * 255)
            }
        }
        guard let provider = CGDataProvider(data: Data(pixels) as CFData) else { return nil }
        return CGImage(
            width: columns, height: rows, bitsPerComponent: 8, bitsPerPixel: 32,
            bytesPerRow: columns * 4,
            space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue),
            provider: provider, decode: nil, shouldInterpolate: true,
            intent: .defaultIntent
        )
    }

    /// Court lines, in the same metre space as the grid underneath.
    ///
    /// Drawn from `Court`'s dimensions rather than hand-placed fractions, so the
    /// lines and the data cannot drift apart.
    static func drawCourt(context: inout GraphicsContext, size: CGSize, marginM: Double) {
        let court = Court.shared
        let totalW = court.WIDTH_DOUBLES + 2 * marginM
        let totalH = court.LENGTH + 2 * marginM
        func x(_ m: Double) -> CGFloat { CGFloat((m + marginM) / totalW) * size.width }
        func y(_ m: Double) -> CGFloat { CGFloat((m + marginM) / totalH) * size.height }
        // 0.75 alpha is measured, not chosen by eye. Against the real
        // backgrounds the court lines come out at 3.8:1 light and 3.9:1 dark,
        // which clears WCAG 1.4.11's 3:1 for a non-text graphical object - and
        // this view's whole argument is that the court IS the frame of
        // reference, so the lines are not decoration.
        let colour = GraphicsContext.Shading.color((Courtside.enabled ? Color.white : Volleya.textSecondary).opacity(0.75))

        func line(_ x1: Double, _ y1: Double, _ x2: Double, _ y2: Double, width: CGFloat = 1.5) {
            var path = Path()
            path.move(to: CGPoint(x: x(x1), y: y(y1)))
            path.addLine(to: CGPoint(x: x(x2), y: y(y2)))
            context.stroke(path, with: colour, lineWidth: Courtside.enabled ? width * 0.57 : width)
        }

        // Outer doubles court.
        line(0, 0, court.WIDTH_DOUBLES, 0)
        line(0, court.LENGTH, court.WIDTH_DOUBLES, court.LENGTH)
        line(0, 0, 0, court.LENGTH)
        line(court.WIDTH_DOUBLES, 0, court.WIDTH_DOUBLES, court.LENGTH)
        // Net, heavier because it is the one line that orients the whole
        // picture.
        line(0, court.LENGTH / 2, court.WIDTH_DOUBLES, court.LENGTH / 2, width: 3)
        // Singles sidelines.
        if Courtside.enabled {
            line(court.WIDTH_DOUBLES / 2, 0, court.WIDTH_DOUBLES / 2, court.LENGTH / 2 - court.SERVICE_LINE)
        }
        let inset = (court.WIDTH_DOUBLES - court.WIDTH_SINGLES) / 2
        line(inset, 0, inset, court.LENGTH)
        line(court.WIDTH_DOUBLES - inset, 0, court.WIDTH_DOUBLES - inset, court.LENGTH)
        // Short service lines, one either side of the net.
        line(0, court.LENGTH / 2 - court.SERVICE_LINE, court.WIDTH_DOUBLES, court.LENGTH / 2 - court.SERVICE_LINE)
        line(0, court.LENGTH / 2 + court.SERVICE_LINE, court.WIDTH_DOUBLES, court.LENGTH / 2 + court.SERVICE_LINE)
        // Centre line, on the near half only: this pipeline tracks one player.
        line(court.WIDTH_DOUBLES / 2, court.LENGTH / 2 + court.SERVICE_LINE,
             court.WIDTH_DOUBLES / 2, court.LENGTH)
    }

    /// DELIBERATELY raw hex, outside `VolleyaPalette`, and not a defect to fix.
    ///
    /// These two are data, not chrome. They are the endpoints of a scale that
    /// encodes occupancy, so what has to stay readable is the GRADIENT BETWEEN
    /// them - a viewer reads "here more than there" - not either endpoint's
    /// contrast against the surface behind it. A theme-swapped ramp would change
    /// what a colour MEANS between light and dark, which is the one thing a
    /// scale may not do; the court lines over it are themed precisely because
    /// they are chrome and carry no value.
    ///
    /// Blue-to-orange rather than the more common green-to-red: it survives the
    /// two most common colour-vision deficiencies, and green is already the
    /// accent, which would read as an interface colour on top of a court.
    private nonisolated static let stops: [(Double, Double, Double)] = [
        (52, 41, 125), (90, 70, 242), (155, 69, 255), (249, 79, 154), (255, 148, 70), (255, 242, 135)
    ]

    private var intensity: some View {
        HStack(spacing: 6) {
            Text("Low")
            LinearGradient(colors: Self.stops.map { Color(red: $0.0 / 255, green: $0.1 / 255, blue: $0.2 / 255) },
                           startPoint: .leading, endPoint: .trailing)
                .frame(height: 4).clipShape(Capsule())
            Text("High")
        }
        .foregroundStyle(Volleya.textSecondary)
        .volleyaType(VolleyaType.bodySmall)
        .accessibilityHidden(true)
    }

    private func report(_ data: RenderedHeatmap) -> some View {
        let coverage = data.poseOnly ? "of pose frames" : "of frames"
        let detail = String(format: "%.1f%% %@ observed · %.2f s", data.coverage * 100, coverage, data.totalSeconds)
        let stacked = typeSize >= .xxLarge || data.shares == nil
        let layout = stacked ? AnyLayout(VStackLayout(spacing: 18)) : AnyLayout(HStackLayout(spacing: 20))
        return VStack(alignment: .leading, spacing: 16) {
            HStack {
                CourtsideHeading(title: "Court position", detail: detail)
                Button { expanded = true } label: {
                    Image(systemName: "arrow.up.left.and.arrow.down.right")
                        .frame(width: 44, height: 44)
                        .background(Volleya.text.opacity(0.06), in: Circle())
                }
                .foregroundStyle(Volleya.text)
                .accessibilityLabel("Enlarge heatmap")
                .sheet(isPresented: $expanded) {
                    NavigationStack {
                        ScrollView {
                            VStack(spacing: 16) {
                                courtCard(data)
                                intensity.padding(.horizontal, 32)
                                VStack(spacing: 16) {
                                    Text(detail)
                                    if !data.zones.isEmpty { Text(data.zones) }
                                    Text(data.timeLabel)
                                }
                                .multilineTextAlignment(.center)
                                .padding(.horizontal, VolleyaGutter.page)
                            }
                            .padding(.vertical, 16)
                            .foregroundStyle(Volleya.text)
                            .volleyaType(VolleyaType.bodyMedium)
                        }
                        .background(Volleya.bg)
                        .navigationTitle("Court position")
                        .navigationBarTitleDisplayMode(.inline)
                        .toolbar { Button("Done") { expanded = false } }
                    }
                }
            }
            layout {
                VStack(spacing: 8) {
                    ZStack {
                        if let image = data.image {
                            Image(decorative: image, scale: 1).resizable().interpolation(.high)
                        }
                        Canvas { context, size in
                            Self.drawCourt(context: &context, size: size, marginM: CourtLayout.marginM)
                        }
                    }
                    .aspectRatio(CourtLayout.aspectRatio, contentMode: .fit)
                    .background(Color(rgb: 0x1E1A39), in: RoundedRectangle(cornerRadius: 12))
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(Self.spoken(data))
                    intensity
                }
                .frame(maxWidth: stacked ? 208 : 125)
                if let shares = data.shares {
                    VStack(spacing: 21) {
                        zone("Front", shares.front, Courtside.violet)
                        zone("Midcourt", shares.middle, Courtside.accent)
                        zone("Rear", shares.rear, Color(light: 0xB13C19, dark: 0xFF9878))
                    }
                }
            }
            .frame(maxWidth: .infinity)
            if !data.zones.isEmpty {
                Divider()
                Toggle("Estimate short gaps", isOn: $estimates)
                    .volleyaType(VolleyaType.labelMedium)
                VStack(alignment: .leading, spacing: 6) {
                    Text(data.timeLabel)
                    if !data.quality.isEmpty { Text(data.quality) }
                }
                .volleyaType(VolleyaType.sectionDetail)
                .foregroundStyle(Volleya.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
            }
        }
        .courtsidePanel()
        .padding(.horizontal, VolleyaGutter.page)
    }

    private func zone(_ name: String, _ fraction: Double, _ tint: Color) -> some View {
        VStack(spacing: 9) {
            HStack {
                Text(name).foregroundStyle(Volleya.textSecondary)
                Spacer(minLength: 4)
                Text(String(format: "%.1f%%", fraction * 100))
                    .monospacedDigit()
                    .lineLimit(1)
                    .layoutPriority(1)
            }
            .volleyaType(VolleyaType.labelMedium)
            GeometryReader { proxy in
                Capsule().fill(Volleya.text.opacity(0.12))
                    .overlay(alignment: .leading) {
                        Capsule().fill(tint).frame(width: proxy.size.width * fraction)
                    }
            }.frame(height: 5)
        }
        .accessibilityElement(children: .combine)
    }

    private static let cool = Color(red: 0x29 / 255, green: 0x62 / 255, blue: 0xFF / 255)
    private static let hot = Color(red: 0xFF / 255, green: 0x6D / 255, blue: 0x00 / 255)

    private nonisolated static func ramp(_ t: Double) -> (Double, Double, Double) {
        if Courtside.enabled {
            let step = t * Double(stops.count - 1)
            let index = min(Int(step), stops.count - 2)
            let a = stops[index], b = stops[index + 1]
            let weight = step - Double(index)
            func mix(_ u: Double, _ v: Double) -> Double { (u + (v - u) * weight) / 255 }
            return (mix(a.0, b.0), mix(a.1, b.1), mix(a.2, b.2))
        }
        return (
            (0x29 + (0xFF - 0x29) * t) / 255,
            (0x62 + (0x6D - 0x62) * t) / 255,
            (0xFF + (0x00 - 0xFF) * t) / 255
        )
    }
}

/// Why the heatmap is empty, said in the terms the coach can act on.
func whyEmpty(_ track: PlayerTrack) -> String {
    if track.rejections[RejectionReason.badCourt] != nil {
        return "The court marks do not fit a badminton court, so positions cannot be trusted. "
            + "Mark the court again and re-run the analysis."
    }
    if track.framesWithPose == 0 {
        return "No pose data for this video. It was analyzed for rallies only."
    }
    return "The player was not found on the near court in any of \(track.framesWithPose) frames."
}

/// One line of explanation where a panel would otherwise draw nothing.
///
/// A blank court reads as a player who never moved, which is a different claim
/// from "there is no data", and this app must not make the first one by
/// accident.
struct PanelMessage: View {
    let text: String

    var body: some View {
        Text(text)
            .volleyaType(VolleyaType.bodySmall)
            .foregroundStyle(Volleya.textTertiary)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, VolleyaGutter.page)
            .padding(.vertical, 16)
    }
}
