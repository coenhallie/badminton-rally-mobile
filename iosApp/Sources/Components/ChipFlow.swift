import SwiftUI

/// Chips wrap onto further lines instead of running off the container, the way
/// Android's `FlowRow` does. A plain `HStack` fits six skip intervals at the
/// default text size and nothing like it at accessibility sizes.
///
/// Lives here rather than inside `PlaybackSettingsSheet` because the courtside
/// board needs the same behaviour, and a second copy of a wrapping layout in
/// the same target is worse than one shared one.
struct ChipFlow: Layout {
    var spacing: CGFloat = 8
    /// The gap between rows, when it differs from the gap between chips. Nil is
    /// `spacing`, so every flow that never asked keeps one spacing both ways.
    var rowSpacing: CGFloat? = nil
    /// Centres each row in the width rather than starting it at the leading edge.
    /// For the replay page's label row, which sits under a centred transport.
    var centered = false

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let available = proposal.width ?? .infinity
        let rows = rows(of: subviews, within: available)
        let height = rows.reduce(0) { $0 + $1.height } + lineSpacing * CGFloat(max(rows.count - 1, 0))
        // Claim the full proposed width so `placeSubviews` wraps against exactly
        // the width the rows were measured against.
        let width = available.isFinite ? available : (rows.map(\.width).max() ?? 0)
        return CGSize(width: width, height: height)
    }

    func placeSubviews(
        in bounds: CGRect,
        proposal: ProposedViewSize,
        subviews: Subviews,
        cache: inout ()
    ) {
        var y = bounds.minY
        for row in rows(of: subviews, within: bounds.width) {
            var x = bounds.minX + (centered ? max(0, (bounds.width - row.width) / 2) : 0)
            for index in row.indices {
                let size = chipSize(subviews[index], within: bounds.width)
                subviews[index].place(
                    at: CGPoint(x: x, y: y),
                    anchor: .topLeading,
                    proposal: ProposedViewSize(size)
                )
                x += size.width + spacing
            }
            y += row.height + lineSpacing
        }
    }

    private var lineSpacing: CGFloat { rowSpacing ?? spacing }

    private struct Row {
        var indices: [Int] = []
        var width: CGFloat = 0
        var height: CGFloat = 0
    }

    // A single long label may exceed the entire row at larger text sizes.
    // Use its wrapped height for both measurement and placement.
    private func chipSize(_ chip: LayoutSubview, within width: CGFloat) -> CGSize {
        let ideal = chip.sizeThatFits(.unspecified)
        guard ideal.width > width else { return ideal }
        return chip.sizeThatFits(ProposedViewSize(width: width, height: nil))
    }

    private func rows(of subviews: Subviews, within available: CGFloat) -> [Row] {
        var rows: [Row] = []
        var row = Row()
        for index in subviews.indices {
            let size = chipSize(subviews[index], within: available)
            let extended = row.indices.isEmpty ? size.width : row.width + spacing + size.width
            if !row.indices.isEmpty && extended > available {
                rows.append(row)
                row = Row(indices: [index], width: size.width, height: size.height)
            } else {
                row.indices.append(index)
                row.width = extended
                row.height = max(row.height, size.height)
            }
        }
        if !row.indices.isEmpty { rows.append(row) }
        return rows
    }
}
