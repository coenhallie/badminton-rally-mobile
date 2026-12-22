import SwiftUI
import Shared

/// Coach roster with search, player creation and match actions. The header
/// keeps Settings and the background-work indicator available during search.
/// Each row's detail is read off the match list (`listModel`, the app's one
/// instance), the same list a player's Matches tab filters, so the count on
/// the row and the matches behind it cannot disagree.
struct PlayersScreen: View {
    let model: PlayersModel
    let listModel: ClipListModel
    var accessModel: PlayerAccessModel? = nil
    let onOpenPlayer: (String) -> Void
    var onOpenLinkedProfile: (String) -> Void = { _ in }
    let onAllMatches: () -> Void
    let onAdd: () -> Void
    let onSettings: () -> Void
    /// Whether the add-player sheet is open. HomeView folds it into "nothing
    /// above the list", which gates announcing a finished run.
    let onOverlayChange: (Bool) -> Void
    /// What the root says. Owned by HomeView.
    @Binding var toast: ToastMessage?

    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var addingPlayer = false
    @State private var playerSearch = ""
    @State private var searching = false
    @FocusState private var searchFocused: Bool

    var body: some View {
        VStack(spacing: 0) {
            rosterHeader
            content
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            if !searchFocused { rosterActions }
        }
        .background(Volleya.bg)
        // The action bar stays outside the scroll view.
        .volleyaToast($toast, bottomInset: 88, endsWhenScreenGoes: false)
        // Both while this screen is in front, and stopped under a push: the
        // rows' details read the match list, and nothing else runs its loops
        // while Players is the screen on top. See `ClipListModel.start()`.
        .task { await listModel.start() }
        .task { await model.start() }
        .sheet(isPresented: $addingPlayer) {
            PlayerNameSheet(
                title: PlayersCopy.shared.ADD_DIALOG_TITLE,
                initialName: playerSearch.trimmingCharacters(in: .whitespacesAndNewlines)
                    .prefix(sharedLength: Int(MatchDetailsKt.MAX_PLAYER_NAME)),
                initialArm: nil,
                showArm: true
            ) { name, arm in
                // The new row appears on its own, through the repository's
                // list; a failure stays in the sheet with the name typed.
                switch await model.create(name: name, arm: arm) {
                case .created:
                    playerSearch = ""
                    searching = false
                    return nil
                case .failed(let message): return message
                }
            }
        }
        .onChange(of: addingPlayer, initial: true) { _, open in onOverlayChange(open) }
        // Leaving the screen takes its sheet with it, whatever was last said.
        .onDisappear { onOverlayChange(false) }
    }

    @ViewBuilder private var content: some View {
        if model.players.isEmpty {
            // Until the first refresh settles, show a centered spinner rather
            // than blank space; once settled with no players, show the empty or
            // retry state.
            if model.showsNoPlayers {
                noPlayers
            } else {
                ProgressView()
                    .tint(Volleya.accent)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        } else {
            list
        }
    }

    /// Compute the roster in one pass using the same totals as both profile screens.
    static func playerSummaries(from matchList: MatchList) -> [String: PlayerSummary] {
        PlayerMatchesKt.playerSummaries(list: matchList)
    }

    private func refresh() async {
        async let playersRefresh: Void = model.refresh()
        async let matchesRefresh: Void = listModel.refresh()
        async let accessRefresh: Void = accessModel?.refreshAccessStates() ?? ()
        async let linkedRefresh: Void = accessModel?.refreshLinkedProfiles() ?? ()
        _ = await (playersRefresh, matchesRefresh, accessRefresh, linkedRefresh)
    }

    private var list: some View {
        // Precomputed once in O(M) before ForEach rather than scanning the
        // match list per player row.
        let summaries = Self.playerSummaries(from: listModel.matchList)
        let emptySummary = PlayerSummary.companion.EMPTY
        let query = playerSearch.trimmingCharacters(in: .whitespacesAndNewlines)
        let visible = query.isEmpty ? model.players : model.players.filter { $0.name.localizedStandardContains(query) }
        let linkedProfiles = accessModel?.linkedProfiles ?? []
        return ScrollView {
            LazyVStack(spacing: DrawerList.rowGap) {
                if query.isEmpty, let primaryLinked = linkedProfiles.first {
                    myProfileCard(profile: primaryLinked, totalCount: linkedProfiles.count)
                        .padding(.bottom, 6)
                }
                if visible.isEmpty {
                    ContentUnavailableView {
                        Label("No players found", systemImage: "magnifyingglass")
                    } description: {
                        Text("Check the spelling or add a player to your roster.")
                    } actions: {
                        Button(PlayersCopy.shared.ADD_PLAYER) {
                            searchFocused = false
                            addingPlayer = true
                        }
                        .buttonStyle(CompactPillButtonStyle(fullTarget: true))
                    }
                }
                ForEach(visible, id: \.id) { player in
                    PlayerRow(
                        player: player,
                        detail: PlayerMatchesKt.playerRowDetail(
                            summary: summaries[player.id] ?? emptySummary
                        ),
                        accessStatus: accessModel?.accessByPlayerId[player.id]?.status,
                        onTap: { onOpenPlayer(player.id) }
                    )
                }
            }
            .padding(.horizontal, DrawerList.sideMargin)
            .padding(.top, DrawerList.listTopInset)
        }
        .scrollDismissesKeyboard(.interactively)
        .refreshable { await refresh() }
        .safeAreaPadding(.bottom, 16)
    }

    private func myProfileCard(profile: LinkedPlayerProfile, totalCount: Int) -> some View {
        let shape = RoundedRectangle(cornerRadius: VolleyaRadius.medium)
        let subtitle = totalCount > 1
            ? "\(PlayerInviteCopy.shared.coachedBy(coachEmail: profile.coachEmail)) · +\(totalCount - 1)"
            : PlayerInviteCopy.shared.coachedBy(coachEmail: profile.coachEmail)
        return VStack(alignment: .leading, spacing: 6) {
            Text(PlayerInviteCopy.shared.MY_PROFILE_SECTION.uppercased())
                .volleyaType(VolleyaType.labelSmall)
                .foregroundStyle(Volleya.textSecondary)
            Button {
                onOpenLinkedProfile(profile.playerId)
            } label: {
                HStack(spacing: DrawerList.gap) {
                    if typeSize < .accessibility3 {
                        PlayerAvatar(name: profile.name, size: PlayerAvatar.rowSize)
                    }
                    VStack(alignment: .leading, spacing: VolleyaSpacing.textGap) {
                        Text(profile.name)
                            .volleyaType(VolleyaType.titleMedium)
                            .foregroundStyle(Volleya.text)
                            .lineLimit(typeSize.isAccessibilitySize ? nil : 2)
                        Text(subtitle)
                            .volleyaType(VolleyaType.bodySmall)
                            .foregroundStyle(Volleya.textSecondary)
                            .lineLimit(typeSize.isAccessibilitySize ? nil : 2)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    Image(systemName: "chevron.right")
                        .volleyaType(VolleyaType.labelMedium)
                        .foregroundStyle(Volleya.textSecondary)
                        .accessibilityHidden(true)
                }
                .padding(.horizontal, DrawerList.rowPaddingH)
                .padding(.vertical, DrawerList.rowPaddingV)
                .background(Volleya.bgSecondary, in: shape)
                .overlay(shape.strokeBorder(Volleya.border, lineWidth: 1))
                .contentShape(shape)
            }
            .buttonStyle(.plain)
            .accessibilityElement(children: .combine)
        }
    }

    /// No players to list: the first-run invitation, or, when the load failed
    /// with nothing cached, a retry, so a failed load never reads as "no
    /// players yet" and invites a duplicate. All matches stays below either
    /// way, so a coach with history is never stranded.
    ///
    /// Scrollable even though it rarely scrolls: at a large text size in
    /// landscape the button would otherwise fall off the bottom. Top-aligned at
    /// a fixed offset, as the match list's empty state is.
    private var noPlayers: some View {
        let copy = PlayersCopy.shared
        let linkedProfiles = accessModel?.linkedProfiles ?? []
        return ScrollView {
            VStack(spacing: 8) {
                if let primaryLinked = linkedProfiles.first {
                    myProfileCard(profile: primaryLinked, totalCount: linkedProfiles.count)
                        .padding(.horizontal, DrawerList.sideMargin)
                        .padding(.bottom, 16)
                }
                if model.loadFailed {
                    VolleyaEmptyState(
                        systemImage: "figure.stand",
                        title: copy.LOAD_FAILED,
                        message: copy.LOAD_FAILED_BODY
                    ) {
                        Button(copy.RETRY) { Task { await model.refresh() } }
                            .buttonStyle(CompactPillButtonStyle(secondary: true, fullTarget: true))
                    }
                } else {
                    VolleyaEmptyState(
                        systemImage: "figure.stand",
                        title: copy.EMPTY_TITLE,
                        message: copy.EMPTY_BODY
                    ) {
                        Button { addingPlayer = true } label: {
                            Label(copy.ADD_PLAYER, systemImage: "plus")
                        }
                        .buttonStyle(CompactPillButtonStyle(fullTarget: true))
                    }
                }
            }
            .padding(.top, linkedProfiles.isEmpty ? 24 : DrawerList.listTopInset)
        }
        .refreshable { await refresh() }
        .safeAreaPadding(.bottom, 16)
    }
}

/// One player: avatar, name, "12 matches · last Oct 28", and a chevron to
/// their page.
private struct PlayerRow: View {
    @Environment(\.dynamicTypeSize) private var typeSize
    let player: Player
    let detail: String
    var accessStatus: PlayerAccessStatus? = nil
    let onTap: () -> Void

    private var statusDotColor: Color? {
        switch accessStatus {
        case .linked: return Volleya.accent
        case .pending: return Volleya.warning
        default: return nil
        }
    }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: VolleyaRadius.medium)
        Button(action: onTap) {
            HStack(spacing: DrawerList.gap) {
                if typeSize < .accessibility3 {
                    if Courtside.enabled {
                        Courtside.avatar(player, size: 44)
                    } else {
                        PlayerAvatar(name: player.name, size: PlayerAvatar.rowSize)
                    }
                }
                VStack(alignment: .leading, spacing: VolleyaSpacing.textGap) {
                    Text(player.name)
                        .volleyaType(Courtside.enabled ? VolleyaType.titleLarge : VolleyaType.titleMedium)
                        .foregroundStyle(Volleya.text)
                        .lineLimit(typeSize.isAccessibilitySize ? nil : 2)
                    Text(detail)
                        .volleyaType(VolleyaType.bodySmall)
                        .foregroundStyle(Courtside.enabled ? Color(light: 0x474B57, dark: 0xB0B2BF) : Volleya.textSecondary)
                        .lineLimit(typeSize.isAccessibilitySize ? nil : 1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if let dotColor = statusDotColor {
                    Circle()
                        .fill(dotColor)
                        .frame(width: 8, height: 8)
                        .accessibilityLabel(
                            accessStatus == .linked
                                ? PlayerInviteCopy.shared.ACCESS_BADGE_CONNECTED
                                : PlayerInviteCopy.shared.ACCESS_BADGE_PENDING
                        )
                }
                Image(systemName: "chevron.right")
                    .volleyaType(VolleyaType.labelMedium)
                    .foregroundStyle(Volleya.textSecondary)
                    .accessibilityHidden(true)
            }
            .padding(.horizontal, DrawerList.rowPaddingH)
            .padding(.vertical, DrawerList.rowPaddingV)
            .background(Courtside.enabled ? Courtside.surface : Volleya.bgTertiary, in: shape)
            .overlay(shape.strokeBorder(Courtside.enabled ? Volleya.text.opacity(0.06) : .clear))
            // The whole card opens the page, not only its text.
            .contentShape(shape)
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("roster.player")
    }
}

private extension PlayersScreen {
    var rosterHeader: some View {
        VStack(spacing: 12) {
            HStack(spacing: 0) {
                HStack(alignment: .firstTextBaseline, spacing: 1) {
                    Text("Volleya").volleyaFixedType(VolleyaType.wordmark.at(size: 27)).tracking(-1.1)
                    Circle().fill(Volleya.accent).frame(width: 6, height: 6)
                }
                Spacer(minLength: 0)
                BackgroundWorkAction()
                if !model.players.isEmpty || searching {
                    Button {
                        withAnimation(.snappy(duration: 0.22)) {
                            searching.toggle()
                            if !searching { playerSearch = "" }
                        }
                    } label: {
                        Image(systemName: searching ? "xmark" : "magnifyingglass").frame(width: 44, height: 44)
                    }
                    .accessibilityLabel(searching ? "Close search" : "Search players")
                }
                Button(action: onSettings) {
                    Image(systemName: "gearshape").frame(width: 44, height: 44)
                }
                .accessibilityLabel(MatchPageCopy.shared.SETTINGS)
            }
            .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
            .padding(.trailing, -10)
            if searching && !model.players.isEmpty {
                HStack {
                    Image(systemName: "magnifyingglass").foregroundStyle(Volleya.textSecondary)
                    TextField("Search players", text: $playerSearch)
                        .focused($searchFocused)
                        .autocorrectionDisabled()
                        .submitLabel(.search)
                        .onSubmit { searchFocused = false }
                        .onAppear { searchFocused = true }
                    if !playerSearch.isEmpty {
                        Button { playerSearch = "" } label: {
                            Image(systemName: "xmark.circle.fill").frame(width: 44, height: 44)
                        }.accessibilityLabel("Clear search")
                    }
                }
                .padding(.leading, 14).frame(minHeight: 46)
                .background(Volleya.bgSecondary, in: RoundedRectangle(cornerRadius: 15))
            } else {
                HStack(spacing: 10) {
                    Text(PlayersCopy.shared.SCREEN_TITLE)
                        .volleyaType(VolleyaType.wordmark.at(size: typeSize.isAccessibilitySize ? 24 : 32))
                        .tracking(-0.9)
                        .lineLimit(1).minimumScaleFactor(0.7)
                        .accessibilityAddTraits(.isHeader)
                    if !model.players.isEmpty {
                        Text("\(model.players.count)")
                            .volleyaType(VolleyaType.labelMedium)
                            .padding(.horizontal, 9).padding(.vertical, 4)
                            .background(Volleya.text.opacity(0.09), in: Capsule())
                            .fixedSize()
                    }
                    Spacer(minLength: 0)
                    if !model.players.isEmpty {
                        Button { addingPlayer = true } label: {
                            ViewThatFits(in: .horizontal) {
                                Label(PlayersCopy.shared.ADD_PLAYER, systemImage: "plus")
                                    .padding(.horizontal, 14)
                                    .fixedSize()
                                Image(systemName: "person.badge.plus")
                                    .volleyaFixedType(VolleyaType.titleLarge.at(size: 20))
                                    .frame(width: 48)
                            }
                            .volleyaType(VolleyaType.labelMedium)
                            .frame(minHeight: 40)
                            .background(Volleya.accent, in: Capsule())
                            .foregroundStyle(Volleya.onAccent)
                            .frame(minHeight: VolleyaTarget.minimum)
                            .contentShape(Rectangle())
                        }
                        .accessibilityLabel(PlayersCopy.shared.ADD_PLAYER)
                    }
                }
            }
        }
        .foregroundStyle(Volleya.text)
        .buttonStyle(.plain)
        .padding(.horizontal, DrawerList.sideMargin)
        .padding(.top, 5)
        .padding(.bottom, 6)
    }

    var rosterActions: some View {
        ViewThatFits(in: .horizontal) {
            matchActions.labelStyle(.titleAndIcon)
            matchActions.labelStyle(.titleOnly)
            matchActionsStacked
        }
        .buttonStyle(.plain)
        .padding(.horizontal, DrawerList.sideMargin).padding(.vertical, 12)
        .overlay(alignment: .top) { Divider() }
    }

    private var matchActions: some View {
        HStack(spacing: 12) { matchButtons }
    }

    private var matchActionsStacked: some View {
        VStack(spacing: 8) { matchButtons }
            .labelStyle(.titleOnly)
    }

    @ViewBuilder private var matchButtons: some View {
        Button(action: onAllMatches) {
            Label(PlayersCopy.shared.ALL_MATCHES, systemImage: "rectangle.stack")
                .volleyaType(VolleyaType.titleMedium)
                .padding(.horizontal, 12).padding(.vertical, 8)
                .frame(maxWidth: .infinity, minHeight: 50)
                .background(Volleya.bgSecondary, in: Capsule())
                .contentShape(Capsule())
        }
        Button(action: onAdd) {
            Label(HomeCopy.shared.ADD_MATCH, systemImage: "plus")
                .volleyaType(VolleyaType.titleMedium)
                .foregroundStyle(Volleya.onAccent)
                .padding(.horizontal, 12).padding(.vertical, 8)
                .frame(maxWidth: .infinity, minHeight: 50)
                .background(Volleya.accent, in: Capsule())
                .contentShape(Capsule())
        }
    }
}
