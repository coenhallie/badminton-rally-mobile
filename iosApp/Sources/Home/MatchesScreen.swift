import SwiftUI
import Shared

/// All matches and shared videos, with filtering, sorting and a toolbar
/// action that opens the same match sheet as the roster.
struct MatchesScreen: View {
    let rally: RallyApp
    let analyze: AnalyzeCoordinator
    let intake: LocalVideoIntake
    let model: ClipListModel
    let playersModel: PlayersModel
    let heroPaused: Bool
    let onMatchTap: (MatchRoute) -> Void
    let onCourtMarking: (CourtMarkingRoute) -> Void
    let onOverlayChange: (Bool) -> Void
    /// The Add sheet, for a match that pre-fills nobody, as on Players.
    let onAdd: () -> Void
    /// What the root says. Owned by HomeView, which hears the runs land.
    @Binding var toast: ToastMessage?

    /// The list's filter and order. See `MatchesList.filter`.
    @State private var filter: MatchListFilter = .all
    @State private var sort: MatchListSort = .newest

    var body: some View {
        MatchesList(
            rally: rally, analyze: analyze, intake: intake, model: model, playersModel: playersModel,
            onMatchTap: onMatchTap, onCourtMarking: onCourtMarking,
            heroPaused: heroPaused, onOverlayChange: onOverlayChange,
            playerId: nil,
            bottomInset: 16,
            filter: $filter,
            sort: $sort,
            onAddMatch: onAdd
        )
        .background(Volleya.bg)
        .navigationTitle(PlayersCopy.shared.ALL_MATCHES)
        .navigationBarTitleDisplayMode(.inline)
        .volleyaNavigationBarBackground()
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) { AddMatchButton(action: onAdd) }
            ToolbarItem(placement: .topBarTrailing) { BackgroundWorkAction() }
        }
        .volleyaToast($toast, bottomInset: 16, endsWhenScreenGoes: false)
    }
}
