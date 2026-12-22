import SwiftUI
import Shared

/// Shared by the coach’s match and player toolbars so the action stays
/// available without covering list rows or the player invitation.
struct AddMatchButton: View {
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: "plus")
                .foregroundStyle(Volleya.analysisGlyph)
        }
        .accessibilityLabel(HomeCopy.shared.ADD_MATCH)
    }
}
