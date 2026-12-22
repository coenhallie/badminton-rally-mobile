import SwiftUI

/// One rally as the Rallies section lists it: its name over a small caps meta
/// line. Shared by the device rallies and the cloud ones, so a match's rallies
/// look the same wherever they were cut: the action differs (the clip sheet
/// for a device clip, the rally page for a cloud one), the row does not. Port
/// of the row androidApp's `ClipRow` and `DeviceRalliesSection` both draw.
///
/// `meta` is set in capitals here rather than by the caller, so the two lists
/// cannot disagree on it; nil draws the name alone (a device clip whose bounds
/// were lost).
struct RallyRowLabel: View {
    let title: String
    let meta: String?

    var body: some View {
        HStack(spacing: DrawerList.gap) {
            if Courtside.enabled {
                CourtsideGlyph(symbol: "play.fill", tint: Courtside.accent)
            }
            VStack(alignment: .leading, spacing: VolleyaSpacing.textGap) {
                Text(title)
                    .volleyaType(VolleyaType.titleLarge)
                    .foregroundStyle(Volleya.text)
                // Set as it reads, in the match list's detail style: in capitals
                // the seconds read "15.6S". See the shared `rallyRowMeta`.
                if let meta {
                    Text(meta)
                        .volleyaType(VolleyaType.bodySmall)
                        .foregroundStyle(Volleya.textSecondary)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if Courtside.enabled {
                Image(systemName: "chevron.right").volleyaType(VolleyaType.labelMedium)
                    .foregroundStyle(Volleya.textSecondary).accessibilityHidden(true)
            }
        }
        .padding(.horizontal, DrawerList.rowPaddingH)
        .padding(.vertical, DrawerList.rowPaddingV)
        .courtsidePanel(inset: 0, radius: VolleyaRadius.medium)
        .contentShape(Rectangle())
    }
}

/// A rally row's place in its `List`.
enum RallyRow {
    /// The page's gutter either side, and `MatchPageLayout.rowInset` above and
    /// below, the inset the cloud and device rally rows share.
    static let insets = EdgeInsets(
        top: MatchPageLayout.rowInset, leading: VolleyaGutter.page,
        bottom: MatchPageLayout.rowInset, trailing: VolleyaGutter.page
    )
}

extension View {
    /// A rally row's list chrome: `RallyRow.insets`, a separator edge to edge
    /// in the border token rather than the system grey, and no row fill of its
    /// own, so the page's background shows through.
    ///
    /// No rule above the list's first row: a plain list draws its section's
    /// top separator there, which sat 2pt under the match page's section row
    /// and read as an underline on it. Rules go between and under rows only,
    /// as Android's dividers do.
    func rallyListRow() -> some View {
        listRowInsets(Courtside.enabled
            ? EdgeInsets(top: 4, leading: VolleyaGutter.page, bottom: 4, trailing: VolleyaGutter.page)
            : RallyRow.insets)
            .fullBleedListSeparator()
            .listRowSeparator(Courtside.enabled ? .hidden : .automatic)
            .listRowSeparatorTint(Volleya.border)
            .listSectionSeparator(.hidden, edges: .top)
            .listRowBackground(Color.clear)
    }
}

extension View {
    /// The rule under a list row drawn from edge to edge, as Android's
    /// dividers between rallies and points are. The system's own starts at the
    /// row's 24pt content inset and stops 16pt short of the trailing edge,
    /// which matched neither edge of anything on the page. The guides are in
    /// the row content's coordinates, which start at the gutter, so the content
    /// is first given the row's full width: a Points header measured at its
    /// own width drew its rule halfway across.
    func fullBleedListSeparator() -> some View {
        frame(maxWidth: .infinity, alignment: .leading)
            .alignmentGuide(.listRowSeparatorLeading) { _ in -VolleyaGutter.page }
            .alignmentGuide(.listRowSeparatorTrailing) { $0.width + VolleyaGutter.page }
    }
}
