import SwiftUI

struct ErrorBanner: View {
    let message: String

    var body: some View {
        Text(message)
            .shuttlType(ShuttlType.bodySmall)
            .foregroundStyle(Shuttl.onError)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(12)
            .background(Shuttl.error)
    }
}

/// The same bar as `ErrorBanner` for something that went RIGHT: a confirmation
/// the coach needs to see and nothing more. Its own colours rather than a
/// restyled `ErrorBanner`, because a red bar over a successful action reads as
/// a failure. `accent`/`onAccent` are the palette's paired foreground and
/// background for exactly this.
struct NoticeBanner: View {
    let message: String

    var body: some View {
        Text(message)
            .shuttlType(ShuttlType.bodySmall)
            .foregroundStyle(Shuttl.onAccent)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(12)
            .background(Shuttl.accent)
    }
}
