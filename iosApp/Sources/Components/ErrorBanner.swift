import SwiftUI

/// A failure the coach needs to read: a solid `error` fill with `onError`
/// text and glyph, at `VolleyaRadius.small`. androidApp's ErrorBanner draws
/// the same thing. Both themes use the tested error and onError pair.
///
/// Draws no margin of its own. A caller places it at the page gutter or in a
/// padded slot: a rounded fill running into the screen edges reads as a
/// mistake, and a full-bleed fill at the top of a page also bled up behind a
/// transparent navigation bar.
struct ErrorBanner: View {
    let message: String

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Image(systemName: "exclamationmark.circle")
                .volleyaType(VolleyaType.bodySmall)
                .accessibilityHidden(true)
            Text(message)
                .volleyaType(VolleyaType.bodySmall)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .foregroundStyle(Volleya.onError)
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(Volleya.error, in: RoundedRectangle(cornerRadius: VolleyaRadius.small))
    }
}
