import SwiftUI
import Shared

/// The overview uses the same membership rules as Matches and Drills.
struct PlayerActivity {
    let matches: [MatchListItem]
    let sessions: [DrillSessionLog]

    init(playerId: String, list: MatchList, logs: [DrillSessionLog]) {
        matches = list.forPlayer(playerId: playerId).sorted { $0.sortAtEpochMs > $1.sortAtEpochMs }
        sessions = DrillProgressRepositoryKt.filterDrillLogs(logs: logs, playerId: playerId)
            .sorted { $0.completedAtEpochMs > $1.completedAtEpochMs }
    }
}

/// One player's page: the title row (avatar and name, the switcher), then
/// Profile (playing hand and three tiles) and Matches (the match list filtered
/// to this player, with its filters and sort).
///
/// The page's title is a row under the bar: the player's avatar and name as a
/// switcher, a menu of every player, where picking one replaces this page
/// (`onSwitchPlayer`, see `HomePath.toPlayer`). The bar holds only Back, the
/// background-work indicator and the overflow; see `TitleRow` for why the
/// name is not in it. The overflow renames the player, sets the playing
/// hand, or deletes the player; once they leave the list, by that delete or
/// any other way, the page asks to be closed (`onGone`, see `gone`).
///
/// The Add button here is for this player: HomeView's Add sheet starts a
/// match that has them at home (`onAdd`).
///
/// `model` and `listModel` are HomeView's one instance each, so the tiles,
/// the Matches tab and the Players row all read one list. The page is a list
/// screen for the root announcements: it draws the root toast, and reports
/// every sheet and dialog it has up (`onOverlayChange`), so the failed-run
/// dialog never takes one of them down.
///
/// Mirrors androidApp's PlayerScreen.kt, except that androidApp puts the
/// switcher in its top bar (Ruling 23).
struct PlayerView: View {
    let rally: RallyApp
    let analyze: AnalyzeCoordinator
    let intake: LocalVideoIntake
    let playerId: String
    let model: PlayersModel
    let listModel: ClipListModel
    var accessModel: PlayerAccessModel? = nil
    /// Another player picked in the title's menu: their page replaces this one.
    let onSwitchPlayer: (String) -> Void
    /// The player has left the list: see `gone`.
    let onGone: () -> Void
    let onMatchTap: (MatchRoute) -> Void
    let onCourtMarking: (CourtMarkingRoute) -> Void
    /// The Add sheet, for this player.
    let onAdd: () -> Void
    /// Any sheet or dialog over the page, the Matches tab's included.
    let onOverlayChange: (Bool) -> Void
    /// What the root says. Owned by HomeView.
    @Binding var toast: ToastMessage?
    /// Incremented by HomeView when a video is imported/recorded for this
    /// player so the page switches to its Matches tab with the new row visible.
    var showMatchesTrigger: Int = 0

    /// The experimental coach flow opens the complete history immediately.
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var tab = Courtside.enabled ? Self.matchesTab : Self.profileTab
    /// The player as last seen, so a page closing after a delete keeps its
    /// name on screen while it animates away rather than going blank.
    @State private var lastPlayer: Player? = nil
    @State private var renaming = false
    @State private var choosingHand = false
    @State private var confirmingDelete = false
    @State private var inviteSheetOpen = false
    /// Any sheet or dialog the Matches tab's list has open.
    @State private var listOverlayOpen = false
    /// The Matches tab's filter and order, kept here so they outlive a trip
    /// to Profile, which takes the list down. See `MatchesList.filter`.
    @State private var matchesFilter: MatchListFilter = .all
    @State private var matchesSort: MatchListSort = .newest

    private static let profileTab = Courtside.enabled ? 1 : 0
    private static let matchesTab = Courtside.enabled ? 0 : 1
    private static let drillsTab = 2

    /// Whether the player this page is for has gone: deleted here (the shared
    /// delete drops them from the list once the server has), or on another
    /// device and dropped by a refresh. `wasPresent` is whether the page has
    /// seen them; a page opened before the players have loaded waits for the
    /// first refresh to settle (`loaded`) before it concludes they are not
    /// coming. Mirrors androidApp's `playerPageGone`.
    static func gone(present: Bool, wasPresent: Bool, loaded: Bool) -> Bool {
        !present && (wasPresent || loaded)
    }

    private var player: Player? { model.players.first { $0.id == playerId } }

    private var isGone: Bool {
        Self.gone(present: player != nil, wasPresent: lastPlayer != nil, loaded: model.loaded)
    }

    private var overlayOpen: Bool {
        renaming || choosingHand || confirmingDelete || inviteSheetOpen || listOverlayOpen
    }

    var body: some View {
        let shown = player ?? lastPlayer
        // Worked out here, once per change of the list: the tiles and the
        // delete dialog's count read it.
        let summary = PlayerMatchesKt.playerSummary(list: listModel.matchList, playerId: playerId)
        return page(shown: shown, summary: summary)
            .background(Courtside.enabled ? Courtside.canvas : Volleya.bg)
            .navigationBarTitleDisplayMode(.inline)
            .volleyaNavigationBarBackground()
            .toolbar { toolbarContent(matchCount: Int(summary.matchCount)) }
            .volleyaToast($toast, bottomInset: 16, endsWhenScreenGoes: false)
            // While this page is in front, the players list is followed here:
            // the Players screen's own loop stops under the push. The match
            // list's loops run from whichever tab is shown: Profile's own
            // `.task`, or the Matches tab's list.
            .task { await model.start() }
            .onChange(of: player, initial: true) { _, current in
                if let current { lastPlayer = current }
            }
            .onChange(of: showMatchesTrigger) { _, newValue in
                guard newValue > 0 else { return }
                tab = Self.matchesTab
                matchesFilter = .all
            }
            // Closed only while in front (`HomePath.closingPlayer`), so this
            // asks again whenever the page comes back into view.
            .onChange(of: isGone, initial: true) { _, gone in
                if gone { onGone() }
            }
            .onAppear { if isGone { onGone() } }
            // The dialogs act on the player as the list has them now, and
            // close with the page if the player goes.
            .onChange(of: player == nil) { _, missing in
                if missing {
                    renaming = false
                    choosingHand = false
                    confirmingDelete = false
                    inviteSheetOpen = false
                }
            }
            .modifier(Dialogs(
                player: player, model: model, renaming: $renaming, choosingHand: $choosingHand
            ))
            .sheet(isPresented: $inviteSheetOpen) {
                if let shown = player ?? lastPlayer, let accessModel {
                    let accessState = accessModel.accessByPlayerId[playerId]
                    let phoneOnlyCount = listModel.matchList.forPlayer(playerId: playerId)
                        .filter { $0.`where` == .phone }
                        .count
                    PlayerInviteSheet(
                        playerName: shown.name,
                        code: accessState?.pendingCode,
                        expiresAt: accessState?.pendingExpiresAt,
                        phoneOnlyMatchCount: phoneOnlyCount,
                        loading: accessModel.busyPlayerId == playerId,
                        onCopyCode: {
                            toast = ToastMessage(text: PlayerInviteCopy.shared.CODE_COPIED, actionLabel: nil, action: nil)
                        },
                        onGenerateNewCode: {
                            Task { await accessModel.createInvite(playerId: playerId) }
                        },
                        onCancelInvite: {
                            Task {
                                if await accessModel.revokeInvite(playerId: playerId) {
                                    inviteSheetOpen = false
                                }
                            }
                        }
                    )
                }
            }
            .onChange(of: overlayOpen, initial: true) { _, open in onOverlayChange(open) }
            // Leaving the page takes its sheets with it, whatever was last said.
            .onDisappear { onOverlayChange(false) }
    }

    @ViewBuilder
    private func page(shown: Player?, summary: PlayerSummary) -> some View {
        if let shown {
            VStack(spacing: 0) {
                TitleRow(
                    current: shown,
                    players: model.players,
                    onPick: { picked in
                        if picked != shown.id { onSwitchPlayer(picked) }
                    }
                )
                .padding(.horizontal, VolleyaGutter.page)
                Group {
                    let copy = PlayersCopy.shared
                    let labels = Courtside.enabled
                        ? [copy.TAB_MATCHES, copy.TAB_PROFILE, copy.TAB_DRILLS]
                        : [copy.TAB_PROFILE, copy.TAB_MATCHES, copy.TAB_DRILLS]
                    if Courtside.enabled && !typeSize.isAccessibilitySize {
                        CourtsideTabs(
                            labels: labels, icons: ["rectangle.stack", "person.crop.circle", "figure.badminton"],
                            selected: tab, title: copy.PAGE_SECTIONS
                        ) { tab = $0 }
                    } else {
                        VolleyaPillTabs(
                            labels: labels,
                            selectedIndex: tab,
                            onSelect: { tab = $0 },
                            accessibilityLabel: copy.PAGE_SECTIONS,
                            setsCeiling: true,
                            menuWhenNarrow: true
                        )
                    }
                }
                .padding(.horizontal, VolleyaGutter.page)
                .padding(.top, 8)
                // Profile and Matches stay mounted so `MatchesList` keeps its scroll
                // position across tab switches; Drills mounts when active.
                ZStack {
                    ProfileTab(
                        player: shown,
                        summary: summary,
                        list: listModel.matchList,
                        drillProgress: rally.drillProgress,
                        openMatches: { tab = Self.matchesTab },
                        openDrills: { tab = Self.drillsTab },
                        openMatch: onMatchTap,
                        accessState: accessModel?.accessByPlayerId[playerId],
                        showAccessCard: accessModel != nil,
                        accessBusy: accessModel?.busyPlayerId == playerId,
                        onOpenInvite: {
                            guard let accessModel else { return }
                            let current = accessModel.accessByPlayerId[playerId]
                            if current?.status == .pending,
                               let code = current?.pendingCode,
                               !code.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                                inviteSheetOpen = true
                            } else if current?.status != .linked {
                                inviteSheetOpen = true
                                Task {
                                    if !(await accessModel.openInvite(playerId: playerId)) {
                                        inviteSheetOpen = false
                                    }
                                }
                            }
                        },
                        onCancelInvite: {
                            Task { _ = await accessModel?.revokeInvite(playerId: playerId) }
                        },
                        onRemoveAccess: {
                            Task { _ = await accessModel?.unlinkPlayer(playerId: playerId) }
                        }
                    )
                        .opacity(tab == Self.profileTab ? 1 : 0)
                        .zIndex(tab == Self.profileTab ? 1 : 0)
                        .allowsHitTesting(tab == Self.profileTab)
                        .accessibilityHidden(tab != Self.profileTab)
                    MatchesList(
                        rally: rally, analyze: analyze, intake: intake, model: listModel,
                        playersModel: model,
                        onMatchTap: onMatchTap, onCourtMarking: onCourtMarking,
                        // A player's list never draws the hero.
                        heroPaused: true,
                        onOverlayChange: { listOverlayOpen = $0 },
                        playerId: playerId,
                        bottomInset: 16,
                        filter: $matchesFilter,
                        sort: $matchesSort,
                        onAddMatch: onAdd
                    )
                    .opacity(tab == Self.matchesTab ? 1 : 0)
                    .zIndex(tab == Self.matchesTab ? 1 : 0)
                    .allowsHitTesting(tab == Self.matchesTab)
                    .accessibilityHidden(tab != Self.matchesTab)
                    if tab == Self.drillsTab {
                        PlayerDrillsTab(
                            playerId: playerId,
                            racketArm: shown.racketArm,
                            drillProgress: rally.drillProgress,
                            currentUserId: rally.auth.currentUserId(),
                            otherPartyLabel: shown.name,
                            isCoach: true,
                            onSyncDrills: { listModel.syncDrills() }
                        )
                        .zIndex(2)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            .pillLabelCeilingHost()
        } else {
            Color.clear
        }
    }

    @ToolbarContentBuilder
    private func toolbarContent(matchCount: Int) -> some ToolbarContent {
        // First in the bar's trailing group, so it keeps its place as each
        // screen's own actions come and go. See `BackgroundWorkAction`.
        ToolbarItem(placement: .topBarTrailing) { BackgroundWorkAction() }
        if let player {
            if tab != Self.drillsTab {
                ToolbarItem(placement: .topBarTrailing) { AddMatchButton(action: onAdd) }
            }
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    Button(PlayersCopy.shared.MENU_RENAME) { renaming = true }
                    Button(PlayersCopy.shared.MENU_PLAYING_HAND) { choosingHand = true }
                    Button(PlayersCopy.shared.MENU_DELETE, role: .destructive) { confirmingDelete = true }
                } label: {
                    Image(systemName: "ellipsis.circle")
                }
                .accessibilityLabel(PlayersCopy.shared.PLAYER_OPTIONS)
                // On the button the coach tapped: iOS 26 draws the dialog as
                // a popover from the view it hangs on, and from the page it
                // pointed into the tiles.
                .modifier(DeleteConfirmation(
                    player: player, matchCount: matchCount, model: model,
                    isPresented: $confirmingDelete, onDeleted: onGone
                ))
            }
        }
    }
}

/// The rename and playing-hand sheets, apart from the page's body so its
/// modifier chain stays within what the type checker settles in time.
private struct Dialogs: ViewModifier {
    let player: Player?
    let model: PlayersModel
    @Binding var renaming: Bool
    @Binding var choosingHand: Bool

    func body(content: Content) -> some View {
        let copy = PlayersCopy.shared
        content
            .sheet(isPresented: $renaming) {
                if let player {
                    PlayerNameSheet(
                        title: copy.RENAME_DIALOG_TITLE,
                        initialName: player.name,
                        initialArm: player.racketArm,
                        showArm: false
                    ) { name, _ in
                        // A failure stays in the sheet with the name typed, as
                        // the add sheet's does.
                        await model.rename(id: player.id, name: name)
                    }
                }
            }
            .sheet(isPresented: $choosingHand) {
                if let player {
                    PlayingHandSheet(initialArm: player.racketArm) { arm in
                        // A failure is said on the root toast.
                        Task { await model.setRacketArm(id: player.id, arm: arm) }
                    }
                }
            }
    }
}

/// "Delete {name}?", on the overflow button that asks it, so the popover iOS
/// 26 draws for a confirmation dialog points at that button. The button goes
/// with the player, and the dialog with it.
private struct DeleteConfirmation: ViewModifier {
    let player: Player
    let matchCount: Int
    let model: PlayersModel
    @Binding var isPresented: Bool
    /// The server deleted the player: the page closes.
    let onDeleted: () -> Void

    func body(content: Content) -> some View {
        let copy = PlayersCopy.shared
        content
            .confirmationDialog(
                copy.deleteTitle(name: player.name),
                isPresented: $isPresented,
                titleVisibility: .visible
            ) {
                Button(copy.DELETE_CONFIRM, role: .destructive) {
                    // The shared delete: the matches keep the name and lose the
                    // id. The page closes once the server has agreed; a refusal
                    // is said on the root toast and the page stays.
                    Task {
                        if await model.delete(player) { onDeleted() }
                    }
                }
                Button(copy.CANCEL, role: .cancel) {}
            } message: {
                // Counted from the list the Matches tab shows, so the dialog
                // says exactly what the coach has just been looking at.
                Text(copy.deleteBody(matchCount: Int32(matchCount)))
            }
    }
}

/// The page's title, as a large title sits under a bar: the player's avatar
/// and name with a chevron, which opens a menu of every player (sorted by
/// name, as the repository publishes them), the current one ticked.
///
/// In the page rather than in the bar. A bar sizes its items from their ideal
/// width and decides from that whether to fold the others into "•••", and it
/// never offers an item more than that ideal back, so a name in the bar either
/// ran over Back, pushed the background-work indicator into "•••", or needed a
/// width worked out from the bar's metrics on one iOS version (probed on iOS
/// 26.5: task-13-report.md, fix round 1). Here the row is offered the page's
/// width like any other view: the avatar and chevron keep their size and the
/// name takes the rest, cut with an ellipsis, on every width and iOS version.
///
/// One line, except at an accessibility text size: there one line held only
/// the first word of most names, and the page shows the name nowhere else, so
/// it wraps to up to three. The avatar and the chevron stay centred on it.
///
/// The whole row is the menu's button, at least 44pt tall. VoiceOver hears
/// the name as the page's heading and as a pop-up button (Ruling 21).
private struct TitleRow: View {
    let current: Player
    let players: [Player]
    let onPick: (String) -> Void

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        Menu {
            // A picker inside the menu, so the current player carries the
            // system's own tick.
            Picker(PlayersCopy.shared.SWITCH_PLAYER, selection: Binding(
                get: { current.id },
                set: { onPick($0) }
            )) {
                ForEach(players, id: \.id) { player in
                    Text(player.name).tag(player.id)
                }
            }
        } label: {
            HStack(spacing: VolleyaSpacing.contentGap) {
                if !dynamicTypeSize.isAccessibilitySize {
                    if Courtside.enabled {
                        Courtside.avatar(current, size: 50)
                    } else {
                        PlayerAvatar(name: current.name, size: PlayerAvatar.rowSize)
                    }
                }
                HStack(spacing: 6) {
                    Text(current.name)
                        .volleyaType(dynamicTypeSize.isAccessibilitySize
                            ? VolleyaType.titleMedium
                            : (Courtside.enabled ? VolleyaType.wordmark.at(size: 22) : VolleyaType.headlineMedium))
                        .foregroundStyle(Volleya.textHeading)
                        .multilineTextAlignment(.leading)
                        .lineLimit(dynamicTypeSize.isAccessibilitySize ? 4 : 3)
                        .minimumScaleFactor(0.75)
                        .fixedSize(horizontal: false, vertical: true)
                        .truncationMode(.tail)
                    Image(systemName: "chevron.down")
                        .volleyaFixedType(VolleyaType.labelMedium)
                        .foregroundStyle(Volleya.textSecondary)
                        // Never the one cut: the name gives way first.
                        .layoutPriority(1)
                }
            }
            .frame(minHeight: VolleyaTarget.minimum)
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(current.name)
        .accessibilityIdentifier("activity.player")
        .accessibilityHint(PlayersCopy.shared.SWITCH_PLAYER)
        .accessibilityAddTraits(.isHeader)
    }
}

/// Profile: the playing hand (no line when it is not set), then Matches,
/// Rallies and Last match. The avatar and name are the page's title row,
/// above the pills, so they are not repeated here. Scrolls, so the tiles at a
/// large text size never fall out of reach.
private struct ProfileTab: View {
    let player: Player
    let summary: PlayerSummary
    let list: MatchList
    let drillProgress: DrillProgressRepository
    let openMatches: () -> Void
    let openDrills: () -> Void
    let openMatch: (MatchRoute) -> Void
    var accessState: PlayerAccessState? = nil
    var showAccessCard: Bool = false
    var accessBusy: Bool = false
    var onOpenInvite: () -> Void = {}
    var onCancelInvite: () -> Void = {}
    var onRemoveAccess: () -> Void = {}

    var body: some View {
        let copy = PlayersCopy.shared
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                if let hand = copy.handLine(racketArm: player.racketArm) {
                    Text(hand)
                        .volleyaType(VolleyaType.bodyMedium)
                        .foregroundStyle(Volleya.textSecondary)
                }
                if Courtside.enabled {
                    PlayerOverview(
                        playerId: player.id, summary: summary, list: list, drillProgress: drillProgress,
                        openMatches: openMatches, openDrills: openDrills, openMatch: openMatch
                    )
                } else {
                    PlayerMatchTiles(summary: summary)
                }
                if showAccessCard {
                    PlayerAccessCard(
                        playerName: player.name,
                        accessState: accessState,
                        busy: accessBusy,
                        onOpenInvite: onOpenInvite,
                        onCancelInvite: onCancelInvite,
                        onRemoveAccess: onRemoveAccess
                    )
                    .padding(.top, 8)
                }
            }
            .padding(.horizontal, VolleyaGutter.page)
            .padding(.top, MatchPageLayout.sectionGap)
        }
        .safeAreaPadding(.bottom, 16)
        .background(Courtside.enabled ? Courtside.canvas : Volleya.bg)
    }
}

/// Match counts shared by coach and linked-player profiles.
struct PlayerMatchTiles: View {
    let summary: PlayerSummary

    var body: some View {
        let copy = PlayersCopy.shared
        VStack(spacing: VolleyaStatTileRow.spacing) {
            VolleyaStatTileRow(tiles: [
                .init(value: String(summary.matchCount), label: copy.TILE_MATCHES),
                .init(value: PlayerMatchesKt.lastMatchTile(summary: summary), label: copy.TILE_LAST_MATCH),
            ])
            VolleyaStatTileRow(tiles: [
                .init(value: summary.scoredPointsText, label: copy.TILE_POINTS),
                .init(value: String(summary.clipCount), label: copy.TILE_CLIPS),
            ])
        }
    }
}

private struct PlayerOverview: View {
    let playerId: String
    let summary: PlayerSummary
    let list: MatchList
    let drillProgress: DrillProgressRepository
    let openMatches: () -> Void
    let openDrills: () -> Void
    let openMatch: (MatchRoute) -> Void

    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var logs: [DrillSessionLog] = []

    var body: some View {
        let activity = PlayerActivity(playerId: playerId, list: list, logs: logs)
        VStack(alignment: .leading, spacing: 10) {
            PlayerHistoryTotals(summary: summary)
            heading("Latest match", action: openMatches, accessibilityLabel: "View all matches")
            if let item = activity.matches.first {
                Button {
                    openMatch(.forPlayer(playerId, item: item))
                } label: {
                    activityRow(
                        icon: item.`where` == nil ? "list.number" : "play.rectangle",
                        tint: Courtside.accent, title: item.title,
                        detail: item.noteCount > 0
                            ? "\(item.detail) · \(item.noteCount) \(item.noteCount == 1 ? "note" : "notes")"
                            : item.detail,
                        extra: item.playersLine
                    )
                }
                .accessibilityIdentifier("activity.latestMatch")
            } else {
                empty("No matches yet")
            }
            heading("Drills", action: openDrills)
            if activity.sessions.isEmpty {
                empty("No drill sessions yet")
            } else {
                ForEach(activity.sessions.prefix(2), id: \.id) { session in
                    let title = ExerciseCatalog.shared.byIdOrNull(id: session.exerciseId)?.title ?? session.exerciseId
                    let date = Date(timeIntervalSince1970: Double(session.completedAtEpochMs) / 1000)
                    let duration = DrillSessionKt.formatClockSeconds(seconds: session.durationSeconds)
                    Button(action: openDrills) {
                        activityRow(
                            icon: "figure.badminton", tint: Courtside.violet, title: title,
                            detail: "\(date.formatted(date: .abbreviated, time: .omitted)) · \(session.setsCompleted)/\(session.setsTarget) sets · \(duration)",
                            extra: session.note.isEmpty ? nil : session.note
                        )
                    }
                }
            }
        }
        .buttonStyle(.plain)
        .task {
            for await history in drillProgress.logs {
                guard !Task.isCancelled else { break }
                logs = history
            }
        }
    }

    private func heading(_ label: String, action: @escaping () -> Void, accessibilityLabel: String? = nil) -> some View {
        Button(action: action) {
            Group {
                if typeSize >= .accessibility3 {
                    VStack(alignment: .leading, spacing: VolleyaSpacing.textGap) {
                        Text(label).volleyaType(VolleyaType.sectionTitle)
                        HStack(spacing: 4) {
                            Text("View all")
                                .volleyaType(VolleyaType.labelMedium)
                            Image(systemName: "chevron.right").volleyaType(VolleyaType.labelMedium)
                        }
                    }
                    .multilineTextAlignment(.leading)
                    .frame(maxWidth: .infinity, alignment: .leading)
                } else {
                    HStack {
                        Text(label).volleyaType(VolleyaType.sectionTitle)
                        Spacer()
                        Text("View all")
                            .volleyaType(VolleyaType.labelMedium)
                        Image(systemName: "chevron.right").volleyaType(VolleyaType.labelMedium)
                    }
                }
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .accessibilityLabel(accessibilityLabel ?? "View all \(label.lowercased())")
    }

    private func empty(_ label: String) -> some View {
        Text(label).volleyaType(VolleyaType.bodyMedium).foregroundStyle(Volleya.textSecondary)
    }

    private func activityRow(icon: String, tint: Color, title: String, detail: String, extra: String?) -> some View {
        HStack(spacing: VolleyaSpacing.contentGap) {
            Image(systemName: icon).foregroundStyle(tint)
                .frame(width: 40, height: 40)
                .background(tint.opacity(0.12), in: Circle())
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: VolleyaSpacing.textGap) {
                Text(title).volleyaType(VolleyaType.titleLarge).lineLimit(2)
                if let extra { Text(extra).volleyaType(VolleyaType.bodySmall).lineLimit(2) }
                Text(detail).volleyaType(VolleyaType.bodySmall).foregroundStyle(Volleya.textSecondary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Image(systemName: "chevron.right").volleyaType(VolleyaType.labelMedium).foregroundStyle(Volleya.textSecondary)
        }
        .padding(.horizontal, DrawerList.rowPaddingH)
        .padding(.vertical, DrawerList.rowPaddingV)
        .background(Courtside.surface, in: RoundedRectangle(cornerRadius: VolleyaRadius.medium))
        .contentShape(Rectangle())
    }
}

struct PlayerHistoryTotals: View {
    let summary: PlayerSummary

    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let large = typeSize.isAccessibilitySize
        let layout = large ? AnyLayout(VStackLayout(spacing: 8)) : AnyLayout(HStackLayout(spacing: 0))
        layout {
            total("\(summary.matchCount)", summary.matchCount == 1 ? "Match" : "Matches", Courtside.accent)
            if large { Divider() } else { Divider().frame(height: 36) }
            total("\(summary.clipCount)", summary.clipCount == 1 ? "Clip" : "Clips", Courtside.violet)
            if large { Divider() } else { Divider().frame(height: 36) }
            total(summary.scoredPointsText, "Points played", Volleya.text)
        }
        .padding(.vertical, 16)
        .padding(.horizontal, large ? 16 : 0)
        .background(Courtside.surface, in: RoundedRectangle(cornerRadius: 20))
    }

    private func total(_ value: String, _ title: String, _ tint: Color) -> some View {
        let label = Text(title).volleyaType(VolleyaType.bodySmall).foregroundStyle(Volleya.textSecondary)
        return Group {
            if typeSize.isAccessibilitySize {
                HStack {
                    label
                    Spacer(minLength: 4)
                    Text(value).volleyaType(VolleyaType.titleMedium).foregroundStyle(tint)
                }
            } else {
                VStack(spacing: 4) {
                    Text(value)
                        .volleyaType(value.first?.isNumber == true ? VolleyaType.wordmark : VolleyaType.titleLarge)
                        .foregroundStyle(tint)
                        .lineLimit(1).minimumScaleFactor(0.7)
                        .frame(minHeight: VolleyaType.wordmark.size * 1.1)
                    label.multilineTextAlignment(.center)
                }
                .padding(.horizontal, 5)
                .frame(maxWidth: .infinity)
            }
        }
        .accessibilityElement(children: .combine)
    }
}
