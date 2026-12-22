import SwiftUI
import Shared

/// Courtside is the standard app appearance. In debug builds, UI tests can
/// still pass `-VolleyaCourtside NO` to exercise the legacy layout.
enum Courtside {
    #if DEBUG
    static let enabled = UserDefaults.standard.object(forKey: "VolleyaCourtside") != nil
        ? UserDefaults.standard.bool(forKey: "VolleyaCourtside")
        : (Bundle.main.object(forInfoDictionaryKey: "VolleyaCourtside") as? Bool) ?? true
    #else
    static let enabled = true
    #endif
    static let canvas = CourtsideInk.color(CourtsideInk.canvas)
    static let surface = CourtsideInk.color(CourtsideInk.surface)
    static let accent = CourtsideInk.color(CourtsideInk.lime)
    static let violet = CourtsideInk.color(CourtsideInk.violet)

    static func avatar(_ player: Player, size: CGFloat) -> some View {
        // Same tint through edits, searches and switches. It encodes no performance data.
        let swatches = [accent, violet, Color(light: 0x007071, dark: 0x72DDD2), Color(light: 0x994218, dark: 0xFFAD89)]
        let tint = swatches[player.id.utf8.reduce(0) { ($0 * 31 + Int($1)) % swatches.count }]
        return Text(PlayerKt.initials(name: player.name))
            .volleyaFixedType(VolleyaType.wordmark.at(size: size * 0.36))
            .foregroundStyle(tint)
            .lineLimit(1)
            .frame(width: size, height: size)
            .background(tint.opacity(0.13), in: Circle())
            .overlay(Circle().strokeBorder(tint.opacity(0.33)))
            .accessibilityHidden(true)
    }
}

/// Authored values stay testable in both appearance modes.
enum CourtsideInk {
    typealias Pair = VolleyaPalette.Pair
    static let canvas: Pair = (0xF5F5FA, 0x0B0C10)
    static let surface: Pair = (0xFFFFFF, 0x191A21)
    static let raised: Pair = (0xEBEBF2, 0x24252F)
    static let muted: Pair = (0x555664, 0xAFB1C1)
    static let text: Pair = (0x15151B, 0xF6F6FB)
    static let lime: Pair = (0x356000, 0xC2FC62)
    static let violet: Pair = (0x614098, 0xBA9BFF)
    static let border: Pair = (0xDCDCE6, 0x30313C)
    static let divider: Pair = (0xD0D0DC, 0x3C3D4B)
    static func color(_ pair: Pair) -> Color { Color(light: pair.light, dark: pair.dark) }
}

struct CourtShares {
    let front: Double
    let middle: Double
    let rear: Double
    init?(front: Double, middle: Double, rear: Double) {
        guard [front, middle, rear].allSatisfy({ (0...1).contains($0) }),
              abs(front + middle + rear - 1) < 0.000001 else { return nil }
        self.front = front
        self.middle = middle
        self.rear = rear
    }
}

enum CourtsideClock {
    static func label(_ seconds: Double) -> String {
        guard seconds.isFinite, seconds >= 0, seconds < Double(Int.max) / 100 else { return "–" }
        let ticks = Int((seconds * 100).rounded())
        return String(format: "%d:%02d.%02d", ticks / 6000, ticks / 100 % 60, ticks % 100)
    }
}

extension View {
    /// Reused by lists and scrolling panels. Does not alter legacy layout.
    @ViewBuilder
    func courtsidePanel(inset: CGFloat = VolleyaSpacing.panel, radius: CGFloat = VolleyaRadius.large) -> some View {
        if Courtside.enabled {
            let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
            self.padding(inset)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(Courtside.surface, in: shape)
                .overlay(shape.strokeBorder(Volleya.text.opacity(0.065)).allowsHitTesting(false))
        } else { self }
    }
}

struct CourtsideGlyph: View {
    static let size: CGFloat = 40
    let symbol: String
    var tint = Courtside.accent
    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: 17, weight: .semibold))
            .foregroundStyle(tint)
            .frame(width: Self.size, height: Self.size)
            .background(tint.opacity(0.11), in: RoundedRectangle(cornerRadius: 13))
            .accessibilityHidden(true)
    }
}

struct CourtsideHeading: View {
    let title: String
    var detail: String? = nil
    var icon: String? = nil
    var tint = Courtside.accent

    var body: some View {
        HStack(spacing: VolleyaSpacing.contentGap) {
            if let icon {
                CourtsideGlyph(symbol: icon, tint: tint)
            }
            VStack(alignment: .leading, spacing: VolleyaSpacing.textGap) {
                Text(title)
                    .volleyaType(VolleyaType.sectionTitle)
                    .foregroundStyle(Volleya.text)
                    .accessibilityAddTraits(.isHeader)
                if let detail {
                    Text(detail)
                        .volleyaType(VolleyaType.sectionDetail)
                        .foregroundStyle(Volleya.textSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Match destinations and replay modes share button size, selection motion,
/// and a visible label. Allow scrolling when there is no room for a full row.
struct CourtsideTabs: View {
    let labels: [String]
    let icons: [String]
    let selected: Int
    var title: String
    var compact = false
    let select: (Int) -> Void
    @Namespace private var highlight
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        ViewThatFits(in: .horizontal) {
            row(distributed: true)
            row(distributed: true, symbols: false)
            ScrollViewReader { reader in
                ScrollView(.horizontal, showsIndicators: false) {
                    row(distributed: false)
                }
                .onChange(of: selected, initial: true) { _, index in
                    reader.scrollTo(index, anchor: .center)
                }
            }
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .contain)
        .accessibilityLabel(title)
    }

    private func row(distributed: Bool, symbols: Bool = true) -> some View {
        HStack(spacing: 3) {
            ForEach(labels.indices, id: \.self) { i in
                let active = selected == i
                Button { select(i) } label: {
                    HStack(spacing: 6) {
                        if symbols, icons.indices.contains(i) {
                            Image(systemName: icons[i]).font(.system(size: 14, weight: .medium))
                        }
                        Text(labels[i])
                            .volleyaType(compact ? VolleyaType.labelMedium : VolleyaType.tab)
                            .fixedSize(horizontal: true, vertical: false)
                    }
                    .foregroundStyle(active ? (compact ? Volleya.text : Volleya.onAccent) : Volleya.textSecondary)
                    .padding(.horizontal, compact ? 8 : 10)
                    .frame(maxWidth: distributed ? .infinity : nil, minHeight: 38)
                    .background {
                        if active {
                            Capsule().fill(compact ? Color(light: 0xE0E1EA, dark: 0x3C3D49) : Courtside.accent)
                                .matchedGeometryEffect(id: "tab", in: highlight)
                        }
                    }
                    .contentShape(Rectangle().inset(by: -3))
                }
                .buttonStyle(.plain)
                .id(i)
                .accessibilityLabel(labels[i])
                .accessibilityIdentifier(title + "." + labels[i])
                .accessibilityAddTraits(active ? .isSelected : [])
            }
        }
        .padding(4)
        .background(Courtside.surface, in: Capsule())
        .overlay(Capsule().strokeBorder(Volleya.text.opacity(0.06)).allowsHitTesting(false))
        .animation(reduceMotion ? nil : .snappy(duration: 0.22), value: selected)
    }
}

/// A selection menu that exposes the current value without opening it.
struct CourtsideMenu<Option: Equatable, Content: View>: View {
    let options: [Option]
    let selected: Option
    let name: String
    let identifier: String
    let title: (Option) -> String
    let select: (Option) -> Void
    @ViewBuilder let content: () -> Content

    var body: some View {
        Menu {
            ForEach(options.indices, id: \.self) { index in
                let item = options[index]
                Button { select(item) } label: {
                    if item == selected { Label(title(item), systemImage: "checkmark") }
                    else { Text(title(item)) }
                }
            }
        } label: { content().contentShape(Rectangle()) }
        .accessibilityLabel(name)
        .accessibilityValue(title(selected))
        .accessibilityIdentifier(identifier)
    }
}

struct CourtsidePlayerSwitch: View {
    let sides: [CourtSide]
    let selected: CourtSide
    let names: CourtSideNames?
    let select: (CourtSide) -> Void

    private func title(_ side: CourtSide) -> String {
        let value = CourtSideNamesKt.sideToggleLabel(side: side, names: names)
        if let names, names.near == names.far {
            return value + (side == .near ? " · Near" : " · Far")
        }
        return value
    }

    var body: some View {
        let next = sides.first { $0 != selected }
        let tint = selected == .near ? Courtside.accent : Courtside.violet
        Button { if let next { select(next) } } label: {
            HStack(spacing: VolleyaSpacing.rowGap) {
                Circle().fill(tint).frame(width: 9, height: 9)
                Text(title(selected))
                    .volleyaType(VolleyaType.titleLarge)
                    .foregroundStyle(tint)
                    .lineLimit(2)
                    .fixedSize(horizontal: false, vertical: true)
                if next != nil {
                    Image(systemName: "arrow.left.arrow.right")
                        .volleyaType(VolleyaType.labelMedium)
                        .foregroundStyle(Volleya.textSecondary)
                        .layoutPriority(1)
                }
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(next == nil)
        .accessibilityIdentifier("analysis.player")
        .accessibilityLabel(title(selected))
        .accessibilityHint(next.map { "Switch to " + title($0) } ?? "")
    }
}

