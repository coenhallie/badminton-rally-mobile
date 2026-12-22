import SwiftUI

/// The match list's shared metrics, from the `Rally Drawer` mock (the list's
/// home before it became the root screen).
///
/// The list is an inset one now, not a full-bleed one: rows are cards sitting on
/// the panel with a margin either side, separated by a gap rather than by a
/// divider. Everything that renders a row in this list - MatchListRowView,
/// the filter row and the section label - reads its numbers from here, so
/// they cannot drift a point apart.
///
/// Mirrors androidApp's DrawerList.kt number for number.
enum DrawerList {
    /// The panel's own gutter. The mock's `margin: … 24px`.
    static let sideMargin = VolleyaGutter.page
    static let rowPaddingH = VolleyaSpacing.panel
    static let rowPaddingV = VolleyaSpacing.rowVertical
    /// Thumbnail to text, and text to the trailing control.
    static let gap = VolleyaSpacing.contentGap
    /// Between two rows. Replaces the separator the old full-bleed list drew.
    static let rowGap = VolleyaSpacing.rowGap
    /// Above a section label. `rowGap` adds to this between two sections.
    static let sectionGap: CGFloat = 22
    /// A section label to its first row. `rowGap` adds to this.
    static let labelGap: CGFloat = 4
    /// The list's own top inset. On Android the LazyColumn carries it as
    /// contentPadding and every label carries `sectionGap`, which puts the first
    /// label 26dp below the screen's own header; `firstSectionGap` is that same sum,
    /// stated once, because a SwiftUI row carries its whole inset itself.
    static let listTopInset: CGFloat = 4
    /// Above the FIRST label, measured from the screen's own header. Unlike a
    /// later label there is no row above it to contribute `rowGap`.
    static let firstSectionGap: CGFloat = sectionGap + listTopInset
    static let thumbWidth: CGFloat = 64
    static let thumbHeight: CGFloat = 40
}

extension View {
    /// Strips the styling `List` gives a row so an inset card can be drawn in
    /// its place: no separator, no system row fill over the list's own
    /// background, and the row's margin and gap stated as insets rather than
    /// as spacing between rows (`listRowSpacing` is a `List` initialiser
    /// argument, and this list needs different gaps above a section label and
    /// above a row).
    ///
    /// [top] carries whatever extra the caller needs above this row - a section
    /// label asks for `DrawerList.sectionGap`.
    func drawerListRow(top: CGFloat = 0) -> some View {
        self
            .listRowInsets(EdgeInsets(
                top: top,
                leading: DrawerList.sideMargin,
                bottom: DrawerList.rowGap,
                trailing: DrawerList.sideMargin
            ))
            .listRowBackground(Color.clear)
            .listRowSeparator(.hidden)
    }
}

/// A section's label on the match list: 12pt, secondary, sentence case.
///
/// Deliberately not `Volleya.sectionLabel`, the uppercase tracked `labelSmall`
/// the app's older lists use: the mocks for this redesign carry no uppercase and
/// no positive tracking anywhere. ShareSheetView.swift is the last screen still
/// on the older form.
struct DrawerSectionLabel: View {
    let text: String

    init(_ text: String) { self.text = text }

    var body: some View {
        Text(text)
            .volleyaType(VolleyaType.bodySmall)
            .foregroundStyle(Volleya.textSecondary)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.bottom, DrawerList.labelGap)
    }
}
