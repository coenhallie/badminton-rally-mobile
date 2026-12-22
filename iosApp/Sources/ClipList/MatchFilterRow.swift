import Shared
import SwiftUI

/// The chips and the sort above the list, and the legend's way in. With fewer
/// matches than `showsFilters` asks for, only the legend button is left, at
/// the end of a slim row: the glyphs still need naming on a short list, where
/// a filter or an order would not earn its chrome. Mirrors androidApp's
/// MatchFilterRow.kt.
struct MatchFilterRow: View {
    let showChips: Bool
    let selected: MatchListFilter
    let onSelect: (MatchListFilter) -> Void
    let sort: MatchListSort
    let onSort: (MatchListSort) -> Void
    let onLegend: () -> Void

    // Keep full words visible even when an individual filter is wider than
    // the available space beside the sort. "Not analyzed" must keep its "Not".
    var body: some View {
        if showChips {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 0) {
                    chips.fixedSize()
                    Spacer(minLength: 0)
                    sortMenu.fixedSize()
                    legend
                }
                VStack(alignment: .leading, spacing: 4) {
                    ViewThatFits(in: .horizontal) {
                        chips.fixedSize()
                        filterMenu
                    }
                    HStack(spacing: 4) {
                        sortMenu
                        Spacer(minLength: 0)
                        legend
                    }
                }
            }
        } else {
            legend.frame(maxWidth: .infinity, alignment: .trailing)
        }
    }

    private var filters: [(String, MatchListFilter)] {
        [
            (MatchListCopy.shared.FILTER_ALL, .all),
            (MatchListCopy.shared.FILTER_ON_THIS_PHONE, .onThisPhone),
            (MatchListCopy.shared.FILTER_NOT_ANALYZED, .notAnalyzed),
        ]
    }

    private var chips: some View {
        HStack(spacing: 6) {
            ForEach(filters, id: \.1) { title, filter in
                pill(title, filter)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(MatchListCopy.shared.FILTER_GROUP)
    }

    private var filterMenu: some View {
        let name = filters.first { $0.1 == selected }?.0 ?? MatchListCopy.shared.FILTER_ALL
        return Menu {
            Picker(MatchListCopy.shared.FILTER_GROUP, selection: Binding(get: { selected }, set: onSelect)) {
                ForEach(filters, id: \.1) { title, filter in
                    Text(title).tag(filter)
                }
            }
        } label: {
            HStack(spacing: 8) {
                Image(systemName: "line.3.horizontal.decrease.circle")
                    .volleyaFixedType(VolleyaType.titleLarge)
                Text(name)
                    .volleyaType(VolleyaType.filterLabel)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
                Image(systemName: "chevron.down").volleyaFixedType(VolleyaType.labelMedium)
            }
            .foregroundStyle(Volleya.text)
            .padding(.horizontal, 12).padding(.vertical, 6)
            .frame(minHeight: VolleyaTarget.minimum)
            .background(Volleya.bgSecondary, in: RoundedRectangle(cornerRadius: VolleyaRadius.medium))
            .contentShape(Rectangle())
        }
        .accessibilityLabel(MatchListCopy.shared.FILTER_GROUP)
        .accessibilityValue(name)
    }

    private var legend: some View {
        Button(action: onLegend) {
            Image(systemName: "info.circle")
                .volleyaFixedType(VolleyaType.titleLarge)
                .foregroundStyle(Volleya.textSecondary)
                .frame(width: VolleyaTarget.minimum, height: VolleyaTarget.minimum)
                .contentShape(Rectangle())
        }
        .buttonStyle(.borderless)
        .accessibilityLabel(MatchListCopy.shared.LEGEND_BUTTON)
    }

    /// The list's order, as its name and a chevron, opening the four orders.
    /// Plain text rather than a fourth pill: the pills are one choice of what
    /// to show, and an outlined "Newest" among them read as another filter.
    ///
    /// Reserve the widest name so changing order cannot change the layout.
    private var sortMenu: some View {
        Menu {
            Picker(MatchListCopy.shared.SORT, selection: Binding(get: { sort }, set: onSort)) {
                ForEach(MatchListSort.allCases, id: \.self) { option in
                    Text(MatchListCopy.shared.sortLabel(sort: option)).tag(option)
                }
            }
        } label: {
            ZStack(alignment: .trailing) {
                ForEach(MatchListSort.allCases, id: \.self) { option in
                    sortLabel(option).opacity(option == sort ? 1 : 0)
                }
            }
            .padding(.leading, Self.sortPaddingLeading)
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        // Top to bottom as the shared enum lists them, wherever the row sits:
        // a menu that opens upward would otherwise reverse them.
        .menuOrder(.fixed)
        // What the control does and the order the list is in: the label
        // replaces the visible text for VoiceOver, so it carries both.
        .accessibilityLabel(MatchListCopy.shared.sortDescription(sort: sort))
    }

    private func sortLabel(_ option: MatchListSort) -> some View {
        HStack(spacing: 3) {
            Text(MatchListCopy.shared.sortLabel(sort: option))
                .volleyaType(VolleyaType.filterLabel)
                .fixedSize(horizontal: false, vertical: true)
            Image(systemName: "chevron.down")
                .volleyaFixedType(VolleyaType.labelSmall)
                .imageScale(.small)
        }
        .foregroundStyle(Volleya.textSecondary)
    }

    private static let sortPaddingLeading: CGFloat = 4

    /// The row's trailing inset in the list: a card's edge plus its padding,
    /// less the 12pt the info glyph sits inside its centred 44pt box.
    static let trailingInset = DrawerList.sideMargin + DrawerList.rowPaddingH - 12

    /// One filter, as a pill: three radio choices on the list background,
    /// outlined until chosen. The drawn pill is about 30pt tall; the hit area
    /// around it is the row's full 44pt, taken by a clear frame outside the
    /// drawn shape.
    ///
    private func pill(_ text: String, _ filter: MatchListFilter) -> some View {
        let isSelected = selected == filter
        return Button { onSelect(filter) } label: {
            Text(text)
                .volleyaType(VolleyaType.filterLabel)
                .foregroundStyle(isSelected ? Volleya.bg : Volleya.textSecondary)
                .lineLimit(1)
                .padding(.horizontal, 9)
                .padding(.vertical, 7)
                .background {
                    if isSelected {
                        Capsule().fill(Courtside.enabled ? Courtside.accent : Volleya.text)
                    } else {
                        Capsule().strokeBorder(Volleya.borderSecondary, lineWidth: 1)
                    }
                }
                .frame(minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? [.isSelected] : [])
    }
}

/// Which glyph explains one row of `MatchListCopy.LEGEND`. Not an `Image`
/// directly: a case is what a test can compare, and `image` is the one place
/// that turns it into the glyph the row and its legend both draw.
enum LegendGlyphKind: Equatable {
    case wherePhone
    case whereCloud
    case analysis(MatchAnalysis)

    var isWhere: Bool {
        switch self {
        case .wherePhone, .whereCloud: return true
        case .analysis: return false
        }
    }

    var image: Image {
        switch self {
        case .wherePhone: return MatchGlyph.phone
        case .whereCloud: return MatchGlyph.cloud
        case .analysis(let analysis): return MatchGlyph.analysis(analysis)
        }
    }
}

/// Names the status line's glyphs. The match page says the same things in
/// words, so the glyphs are a scan aid, not the only place this is said.
struct MatchLegendSheet: View {
    @State private var contentHeight: CGFloat = 420

    /// Which glyph a legend row's own label names, keyed on the label rather
    /// than on the row's position in `MatchListCopy.LEGEND`: pairing by index
    /// (a `zip` against a hand-written glyph list) silently mispairs the
    /// moment a row is added, removed or reordered in the shared copy without
    /// a matching change here, and nothing would fail to compile or to run.
    static func glyphKind(forLegendLabel label: String) -> LegendGlyphKind? {
        switch label {
        case MatchListCopy.shared.WHERE_PHONE: return .wherePhone
        case MatchListCopy.shared.WHERE_CLOUD: return .whereCloud
        case MatchListCopy.shared.ANALYSIS_RALLIES: return .analysis(.rallies)
        case MatchListCopy.shared.ANALYSIS_HEATMAP: return .analysis(.heatmap)
        case MatchListCopy.shared.ANALYSIS_SKELETON: return .analysis(.skeleton)
        case MatchListCopy.shared.ANALYSIS_SCORE: return .analysis(.score)
        default: return nil
        }
    }

    var body: some View {
        let legend = MatchListCopy.shared.LEGEND
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text(MatchListCopy.shared.LEGEND_TITLE)
                    .volleyaType(VolleyaType.titleLarge)
                    .foregroundStyle(Volleya.text)
                ForEach(Array(legend.enumerated()), id: \.offset) { _, pair in
                    let label = pair.first as? String ?? ""
                    let detail = pair.second as? String ?? ""
                    let kind = Self.glyphKind(forLegendLabel: label)
                    // The row always draws, glyph or not: the coach came here
                    // to read what an icon means, and a row whose icon this
                    // file has not been taught yet must not vanish along with
                    // it - that hides the very explanation he opened this
                    // sheet for. `kind == nil` is a bug to fix in this file
                    // (`MatchLegendTests` pins that every LEGEND label maps to
                    // one); it is not a reason to say nothing.
                    HStack(alignment: .top, spacing: DrawerList.gap) {
                        // One 18pt slot for both kinds, so the labels line up
                        // down the sheet whether the glyph is bare, chipped or
                        // (a bug elsewhere notwithstanding) empty. Hidden from
                        // VoiceOver: the label and its line already say what
                        // the glyph means, and reading "iPhone" or "flame"
                        // over that would add noise rather than information.
                        Group {
                            if let kind {
                                if kind.isWhere { WhereGlyph(image: kind.image) } else { AnalysisChip(image: kind.image) }
                            } else {
                                Color.clear
                            }
                        }
                        .frame(width: MatchGlyph.chipSize, height: MatchGlyph.chipSize)
                        .padding(.top, 2)
                        .accessibilityHidden(true)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(label)
                                .volleyaType(VolleyaType.bodyLarge)
                                .foregroundStyle(Volleya.text)
                            Text(detail)
                                .volleyaType(VolleyaType.bodySmall)
                                .foregroundStyle(Volleya.textSecondary)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                    .accessibilityElement(children: .combine)
                }
            }
            .padding(.horizontal, VolleyaGutter.page)
            .padding(.top, 24)
            .padding(.bottom, 16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background {
                GeometryReader { proxy in
                    Color.clear.onChange(of: proxy.size.height, initial: true) { _, height in
                        contentHeight = height
                    }
                }
            }
        }
        .scrollBounceBehavior(.basedOnSize)
        // As tall as its content, the way PlaybackSettingsSheet sizes itself:
        // a half-sheet would clip the last rows, a full one would be mostly empty.
        .presentationDetents([.height(contentHeight)])
        .presentationDragIndicator(.visible)
        // One step above the raised cards it explains: this sheet is a
        // surface the app draws itself, unlike the row `Menu` above, which is
        // a system material SwiftUI gives no background to override.
        .presentationBackground(Volleya.bgRaised)
    }
}
