import SwiftUI
import Shared

/// The list of matches, on All matches: one row per match, wherever its
/// video is, with "Shared with me" below. Given a `playerId`, on that
/// player's page: their matches only, with no "Shared with me" (a shared
/// match is never one of this coach's players'), and their own empty state.
///
/// Every row comes from the shared builder (`ClipListModel.matchList`); this
/// view only draws them and turns their taps, menus and swipes into model
/// calls and the closures below. Mirrors androidApp's ClipListScreen.kt.
///
/// HomeView owns every navigation destination this list used to register and
/// hands this view closures instead: `onMatchTap` and `onCourtMarking` report
/// a tap upward, and HomeView pushes the route onto its one path (see
/// `HomeRoute`).
struct MatchesList: View {
    let rally: RallyApp
    let analyze: AnalyzeCoordinator
    /// Owned outside this list, like every destination it used to register.
    /// The Players screen's Add button is what starts a record or import, and
    /// HomeView surfaces `intake.error` and consumes `intake.lastAddedId`.
    let intake: LocalVideoIntake
    /// Owned by Home, like every destination this list used to register. It has
    /// to be one instance for the whole app rather than one per screen: its own
    /// `localEntries` is documented as "the single source of truth for every
    /// video on this phone", and a second instance would make that false while
    /// doubling four flow subscriptions and four network calls per refresh.
    /// The match page reads the same one.
    let model: ClipListModel
    /// The coach's players, for the row's "Edit details" sheet: its pickers
    /// and their "Add player". Home's one instance.
    let playersModel: PlayersModel
    let onMatchTap: (MatchRoute) -> Void
    let onCourtMarking: (CourtMarkingRoute) -> Void
    /// The empty state's hero ticker stops while something is pushed or
    /// presented over the list.
    let heroPaused: Bool
    /// Whether any sheet or dialog this list owns is open. HomeView folds it
    /// into "nothing above the list", which gates announcing a finished run.
    let onOverlayChange: (Bool) -> Void
    /// The player whose matches these are, or nil for All matches.
    let playerId: String?
    /// Room below the last row for the host screen’s bottom margin.
    let bottomInset: CGFloat
    /// The chosen filter. What the list applies is `effectiveFilter` of it, so
    /// a filter whose chips are hidden never filters anything. Held by the
    /// screen rather than here: a player's page builds this list only while
    /// its Matches tab is shown, and the coach's choice outlives a trip to
    /// Profile.
    @Binding var filter: MatchListFilter
    /// The chosen order, applied through `effectiveSort` on the same rule, and
    /// held by the screen for the same reason.
    @Binding var sort: MatchListSort
    /// Empty-state message when `playerId` is set and has no matches yet.
    var emptyMessage: String = PlayersCopy.shared.MATCHES_EMPTY_BODY

    /// Only coaches can add matches. Linked players see their own explanation.
    var onAddMatch: (() -> Void)? = nil

    @State private var shareTarget: ShareTarget? = nil
    @State private var thumbnails = LocalThumbnails()
    @State private var detailsTarget: MatchDetailsTarget? = nil
    @State private var legendOpen = false
    // A row the coach asked to delete or remove, waiting on a confirmation:
    // the two-way choice when a swipe finds both a file here and a match to
    // delete, the single dialog otherwise. Held by key and looked up in the
    // list as it is now (`itemWithKey`), not as the item the gesture saw: the
    // list is rebuilt under an open dialog (stored results land, a run
    // settles, clips sync), and the dialog has to say what removing or
    // deleting the row does as it is drawn now. Android's list showed the
    // stale version; this is the same rule on both.
    @State private var choiceKey: String? = nil
    @State private var deleteKey: String? = nil
    /// Held until the coach confirms: a destructive action with a consequence
    /// worth stating needs a beat to read it.
    @State private var removeKey: String? = nil

    private var choiceTarget: MatchListItem? { target(choiceKey, .choice) }
    private var deleteTarget: MatchListItem? { target(deleteKey, .delete) }
    private var removeTarget: MatchListItem? { target(removeKey, .remove) }

    /// Any sheet, confirmation or alert this list owns, reported upward
    /// through `onOverlayChange` so HomeView can fold it into "nothing above
    /// the list" alongside its own sheets and pushes.
    private var overlayOpen: Bool {
        shareTarget != nil || detailsTarget != nil || legendOpen
            || choiceKey != nil || deleteKey != nil || removeKey != nil
    }

    /// The row a held key's dialog is for, while it still offers what the
    /// dialog confirms: the shared rule (`confirmationTarget`) Android uses.
    private func target(_ key: String?, _ kind: MatchConfirmation) -> MatchListItem? {
        key.flatMap { model.matchList.confirmationTarget(key: $0, kind: kind) }
    }

    var body: some View {
        // Split into stages rather than one chain: the list's modifier chain is
        // at the type-checker's limit, and one more modifier tips it into
        // "unable to type-check this expression in reasonable time".
        dialogs(listBody)
    }

    private var listBody: some View {
        content
        .task { await model.start() }
        .sheet(item: $shareTarget) { target in
            ShareSheetView(rally: rally, videoId: target.videoId)
        }
        .sheet(isPresented: $legendOpen) { MatchLegendSheet() }
        .sheet(item: $detailsTarget) { target in
            MatchDetailsSheet(
                entry: target.entry,
                roster: playersModel.players,
                onAddPlayer: playersModel.create,
                autoOpened: target.autoOpened,
                onSave: { title, description, players, nearSide in
                    // The list's own model, not this view: the save outlives
                    // the sheet, and its sentence goes to the root toast.
                    Task {
                        await model.saveEntryDetails(
                            entryId: target.entry.id, title: title, description: description,
                            players: players, nearSide: nearSide
                        )
                    }
                }
            )
        }
        .refreshable { await model.refresh() }
        .onChange(of: overlayOpen, initial: true) { _, open in onOverlayChange(open) }
        // If this list is torn down while one of its own sheets or dialogs is
        // still open, the `onChange` above never fires false and the flag it
        // reported upward would stick open for good, permanently blocking
        // "nothing above the list". This is the reset for exactly that case.
        .onDisappear { onOverlayChange(false) }
    }

    /// The rows the list draws: every match, or, for `playerId`, the coach's
    /// own matches that name the player (`forPlayer`) in the list's order and
    /// none shared. Mirrors androidApp's `listedMatches`.
    static func listed(_ list: MatchList, playerId: String?) -> MatchList {
        guard let playerId else { return list }
        return MatchList(mine: list.forPlayer(playerId: playerId), shared: [])
    }

    private var content: some View {
        let listed = Self.listed(model.matchList, playerId: playerId)
        let mine = listed.mine
        let shared = listed.shared
        let showChips = MatchListFilterKt.showsFilters(mineCount: Int32(mine.count))
        let applied = MatchListFilterKt.effectiveFilter(chosen: filter, mineCount: Int32(mine.count))
        let appliedSort = MatchListSortKt.effectiveSort(chosen: sort, mineCount: Int32(mine.count))
        let visible = MatchListSortKt.sortMatches(items: mine.filter { $0.passes(filter: applied) }, sort: appliedSort)
        let sharedVisible = MatchListSortKt.sortMatches(items: shared, sort: appliedSort)
        return List {
            // Keep this in the list so larger text scrolls and pull-to-refresh
            // remains available even with no matches.
            if mine.isEmpty && shared.isEmpty && !model.isRefreshing {
                emptyList
                    .listRowInsets(EdgeInsets())
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                    .buttonStyle(.plain)
            }
            if Courtside.enabled, let playerId, !mine.isEmpty {
                PlayerHistoryTotals(summary: PlayerMatchesKt.playerSummary(list: model.matchList, playerId: playerId))
                    .drawerListRow(top: 16)
            }
            // Rows, not `Section(header:)`: a plain list pins a header to the
            // top and scrolls the rows under it, which put a blurred card
            // behind the label. Ordinary rows scroll with the content, and the
            // list opens at the top.
            //
            // Not over the empty state: with no row at all there is nothing to
            // sort or explain, and the legend's lone button floated above
            // "No matches yet" on a player's page. androidApp draws the empty
            // state alone too.
            if Courtside.enabled, playerId != nil, !showChips, !mine.isEmpty {
                Text("Match history")
                    .volleyaType(VolleyaType.sectionTitle)
                    .padding(.vertical, VolleyaSpacing.textGap)
                    .drawerListRow(top: 10)
            } else if !(mine.isEmpty && shared.isEmpty) {
                MatchFilterRow(
                    showChips: showChips,
                    selected: applied,
                    onSelect: { filter = $0 },
                    sort: appliedSort,
                    onSort: { sort = $0 },
                    onLegend: { legendOpen = true }
                )
                .listRowInsets(EdgeInsets(
                    top: DrawerList.listTopInset, leading: DrawerList.sideMargin,
                    bottom: DrawerList.rowGap, trailing: MatchFilterRow.trailingInset
                ))
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            }
            ForEach(visible, id: \.key) { item in
                row(item)
            }
            if visible.isEmpty && !mine.isEmpty {
                Text(applied == .onThisPhone
                     ? MatchListCopy.shared.EMPTY_ON_THIS_PHONE
                     : MatchListCopy.shared.EMPTY_NOT_ANALYZED)
                    .volleyaType(VolleyaType.bodySmall)
                    .foregroundStyle(Volleya.textSecondary)
                    .padding(.vertical, 12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .drawerListRow()
            }
            if !shared.isEmpty {
                DrawerSectionLabel(MatchListCopy.shared.SHARED_SECTION)
                    .drawerListRow(top: DrawerList.sectionGap)
                // Never filtered: the chips are about the coach's own matches,
                // and a shared one is neither on this phone nor waiting on this
                // coach to analyze it. Sorted, though: the order is the whole
                // list's.
                ForEach(sharedVisible, id: \.key) { item in
                    row(item)
                }
            }
        }
        .listStyle(.plain)
        .accessibilityIdentifier(playerId == nil ? "matches.all" : "player.history")
        // The screen's own background is what should show between the inset
        // rows, not the material `List` paints over it.
        .scrollContentBackground(.hidden)
        .background(Courtside.enabled ? Courtside.canvas : Volleya.bg)
        .listSectionSpacing(0)
        // A `List` floors every row at ~44pt. A 12pt section label is well under
        // that, so the floor was padding it out and putting 29pt between a label
        // and its first card where the mock has 10.
        .environment(\.defaultMinListRowHeight, 0)
        // Review focus 5: a filter whose chips have gone would go on hiding
        // matches with nothing on screen to undo it. Reset on the chips going
        // away, not on their being absent: `onChange` does not fire for the
        // first value, so the empty list of the first frame cannot wipe a
        // chosen filter. `effectiveFilter` above already stops it applying
        // while the chips are hidden; this makes the choice itself forget.
        // The sort sits in the same row and goes with it, on the same rule.
        .onChange(of: showChips) { wasShown, isShown in
            if wasShown && !isShown {
                filter = .all
                sort = .newest
            }
        }
        // See `bottomInset`.
        .safeAreaPadding(.bottom, bottomInset)
    }

    @ViewBuilder private var emptyList: some View {
        if playerId == nil {
            VStack(alignment: .leading, spacing: 20) {
                HeroTickerView(isPaused: heroPaused)
                Text(HomeCopy.shared.EMPTY_BODY)
                    .volleyaType(VolleyaType.bodyLarge)
                    .foregroundStyle(Volleya.textSecondary)
                    .frame(maxWidth: 320, alignment: .leading)
                addMatchAction
            }
            .padding(.horizontal, VolleyaGutter.page)
            .padding(.top, 32)
        } else {
            VolleyaEmptyState(
                systemImage: "trophy",
                title: PlayersCopy.shared.NO_MATCHES_YET,
                message: onAddMatch != nil
                    ? "Score a match, record a video or import one for this player." : emptyMessage
            ) { addMatchAction }
            .padding(.top, 16)
        }
    }

    @ViewBuilder private var addMatchAction: some View {
        if let onAddMatch {
            Button(action: onAddMatch) {
                Label(HomeCopy.shared.ADD_MATCH, systemImage: "plus")
            }
            .buttonStyle(CompactPillButtonStyle(fullTarget: true))
            .accessibilityIdentifier("matches.empty.add")
        }
    }

    private func row(_ item: MatchListItem) -> some View {
        Group {
            if Courtside.enabled, let playerId {
                PlayerHistoryRow(
                    item: item, menu: menu(for: item),
                    open: { section in onMatchTap(.forPlayer(playerId, item: item, section: section)) },
                    onAction: { act(item) }
                )
            } else {
                MatchListRowView(
                    item: item,
                    thumbnails: thumbnails,
                    media: rally.media,
                    refreshGeneration: model.refreshGeneration,
                    menu: menu(for: item),
                    onTap: { open(item) },
                    onAction: { act(item) }
                )
            }
        }
        .drawerListRow()
        .swipeActions(edge: .trailing, allowsFullSwipe: true) {
            if let swipe = RowSwipe(item) {
                Button {
                    switch swipe {
                    case .choose: choiceKey = item.key
                    case .delete, .leave: deleteKey = item.key
                    case .remove: removeKey = item.key
                    }
                } label: {
                    Label(swipe.label, systemImage: "trash")
                }
                // Swipe labels render white on the tint, and white on
                // Volleya.error is 3.76:1. onError is the pairing that exists
                // for exactly this and gives 5.08:1.
                .foregroundStyle(Volleya.onError)
                .tint(Volleya.error)
            }
        }
    }

    // MARK: - What a row does

    /// Every row opens its match page, whatever the match has: see
    /// `matchPageSections`. Mirrors androidApp's `onOpenMatch`.
    private func open(_ item: MatchListItem) {
        onMatchTap(MatchRoute(scoreLogId: item.scoreLogId, videoId: item.videoId, entryId: item.entryId))
    }

    /// Every action goes by the row's own entry, never by looking it up again
    /// from the match: the builder may have joined the entry to its log by the
    /// log's video id, which a scoreLogId lookup would miss, leaving a button
    /// that does nothing under a status that says why it is there. Retry is
    /// Analyze: the resume-or-mark-court decision is the same one either way.
    private func act(_ item: MatchListItem) {
        guard let entryId = item.entryId else { return }
        switch item.action {
        case .analyze, .retry: analyzeAction(entryId: entryId)
        case .markCourt: onCourtMarking(CourtMarkingRoute(entryId: entryId))
        case .none, .running, .paused: break
        }
    }

    private func analyzeAction(entryId: String) {
        // Read from the store, not the list's cache: the decision turns on the
        // entry's saved court points and failed step as they are now.
        guard let entry = rally.localVideos.get(id: entryId) else { return }
        // The shared rule, not a hand-written copy. Android had four and the
        // drift had already happened: its old Analytics list shipped without the
        // keypoints half and sent coaches back to re-mark a court that was
        // already saved.
        switch analyseAction(for: entry) {
        case .resume(let id): analyze.retry(entryId: id)
        case .markCourt(let id): onCourtMarking(CourtMarkingRoute(entryId: id))
        }
    }

    /// The same items in the same order as Android's row menu.
    private func menu(for item: MatchListItem) -> [RowMenuItem] {
        var items: [RowMenuItem] = []
        let copy = MatchListCopy.shared
        if item.canShare, let videoId = item.videoId {
            items.append(RowMenuItem(label: copy.MENU_SHARE) { shareTarget = ShareTarget(videoId: videoId) })
        }
        if item.canEditDetails, let entry = model.localEntries.first(where: { $0.id == item.entryId }) {
            items.append(RowMenuItem(label: copy.MENU_EDIT_DETAILS) {
                detailsTarget = MatchDetailsTarget(entry: entry, autoOpened: false)
            })
        }
        if item.canAnalyzeAgain, let entryId = item.entryId {
            items.append(RowMenuItem(label: copy.MENU_ANALYZE_AGAIN) { analyzeAction(entryId: entryId) })
        }
        if item.canRemoveFromPhone {
            items.append(RowMenuItem(label: copy.MENU_REMOVE_FROM_PHONE, role: .destructive) { removeKey = item.key })
        }
        // Straight to the one confirmation, not the choice: removing the file
        // alone is already its own item just above.
        switch item.delete {
        case .none: break
        case .leaveShare:
            items.append(RowMenuItem(label: copy.MENU_LEAVE_SHARE, role: .destructive) { deleteKey = item.key })
        case .videoMatch, .scoreMatch, .boundMatch:
            items.append(RowMenuItem(label: copy.MENU_DELETE, role: .destructive) { deleteKey = item.key })
        }
        return items
    }

    private func deleteEverywhere(_ item: MatchListItem) async {
        switch DeleteEverywhere(item) {
        case .videoMatch(let videoId, let entryId):
            await model.deleteMatch(videoId: videoId, entryId: entryId)
        case .scoreMatch(let scoreLogId, let entryId):
            await model.deleteScoreMatch(scoreLogId: scoreLogId, entryId: entryId)
        case .boundMatch(let videoId, let scoreLogId, let entryId):
            await model.deleteBoundMatch(videoId: videoId, scoreLogId: scoreLogId, entryId: entryId)
        case .leaveShare(let videoId):
            await model.leaveShare(videoId: videoId)
        case nil:
            break
        }
    }

    private func removeFromPhone(_ item: MatchListItem) {
        guard let entryId = item.entryId else { return }
        model.removeFromPhone(entryId: entryId)
        thumbnails.evict(id: entryId)
    }
}

// MARK: - Confirmations

private extension MatchesList {
    func dialogs(_ list: some View) -> some View {
        list
        // The list is rebuilt under an open dialog; a row that went or no
        // longer offers the action closes its dialog for good.
        .onChange(of: model.matchList) { _, _ in dropStaleConfirmations() }
        // A swipe on a row with both a file here and a match to delete: two
        // different things, so the coach picks. The one that cannot lose data
        // is listed first.
        .confirmationDialog(
            choiceTarget?.title ?? "",
            isPresented: presence($choiceKey, .choice),
            titleVisibility: .visible,
            presenting: choiceTarget
        ) { item in
            Button(MatchListCopy.shared.CHOICE_REMOVE) {
                choiceKey = nil
                removeFromPhone(item)
            }
            Button(MatchListCopy.shared.CHOICE_DELETE, role: .destructive) {
                choiceKey = nil
                Task { await deleteEverywhere(item) }
            }
            Button(MatchListCopy.shared.CHOICE_CANCEL, role: .cancel) { choiceKey = nil }
        } message: { item in
            // Both options' details, not only the delete's: the dialog has one
            // message and no line under each button, and "Remove video from
            // this phone" needs its own consequences said as much as the delete.
            Text(MatchListCopy.shared.choiceMessage(item: item))
        }
        // The single confirmation, titled and worded as Android's dialog: the
        // message is shared copy, which also says when the video in this app
        // goes with the match (a delete is only offered on such a row once the
        // file is free to discard).
        .confirmationDialog(
            deleteTarget.flatMap { MatchListCopy.shared.deleteTitle(delete: $0.delete) } ?? "",
            isPresented: presence($deleteKey, .delete),
            titleVisibility: .visible,
            presenting: deleteTarget
        ) { item in
            Button(MatchListCopy.shared.deleteConfirmLabel(delete: item.delete) ?? MatchListCopy.shared.CONFIRM_DELETE,
                   role: .destructive) {
                deleteKey = nil
                Task { await deleteEverywhere(item) }
            }
            Button(MatchListCopy.shared.CHOICE_CANCEL, role: .cancel) { deleteKey = nil }
        } message: { item in
            Text(MatchListCopy.shared.deleteMessage(delete: item.delete, onThisPhone: item.entryId != nil) ?? "")
        }
        .alert(
            MatchListCopy.shared.REMOVE_VIDEO_TITLE,
            isPresented: presence($removeKey, .remove),
            presenting: removeTarget
        ) { item in
            Button(MatchListCopy.shared.CONFIRM_REMOVE, role: .destructive) {
                removeKey = nil
                removeFromPhone(item)
            }
            Button(MatchListCopy.shared.CHOICE_CANCEL, role: .cancel) { removeKey = nil }
        } message: { item in
            // Per row: what goes and what stays depends on whether the match
            // has a cloud copy, which is the only thing that lists a kept
            // track again once the file is gone.
            Text(MatchListCopy.shared.removeFromPhoneDetail(item: item))
        }
    }

    /// A dialog's `isPresented`: its key is held and its row still offers what
    /// the dialog confirms. The setter runs only on a dismiss; a row that goes
    /// away, or stops offering the action, has its key cleared by `dialogs`'
    /// `onChange` instead, so it cannot reopen the dialog by coming back.
    func presence(_ key: Binding<String?>, _ kind: MatchConfirmation) -> Binding<Bool> {
        Binding(
            get: { target(key.wrappedValue, kind) != nil },
            set: { if !$0 { key.wrappedValue = nil } }
        )
    }

    /// Clears every held key whose dialog has lost its row, as Android's
    /// list does in its `LaunchedEffect`. Same rule on both.
    func dropStaleConfirmations() {
        if choiceKey != nil && choiceTarget == nil { choiceKey = nil }
        if deleteKey != nil && deleteTarget == nil { deleteKey = nil }
        if removeKey != nil && removeTarget == nil { removeKey = nil }
    }
}

/// What a swipe on a row does, and what the revealed label says. Nil for a row
/// nothing may be deleted from: a run in flight holds its file, and deleting
/// the match would delete it too.
///
/// Internal, not private: `RowSwipeTests` drives it directly, the same way a
/// swipe reveals the label and picks the confirmation this row's `act` runs.
enum RowSwipe {
    /// Both a file here and a match to delete: the two-way choice.
    case choose
    case delete
    case leave
    /// Only the file: the "Remove video?" dialog.
    case remove

    init?(_ item: MatchListItem) {
        switch item.delete {
        case .leaveShare: self = .leave
        case .none: if item.canRemoveFromPhone { self = .remove } else { return nil }
        case .videoMatch, .scoreMatch, .boundMatch: self = item.canRemoveFromPhone ? .choose : .delete
        }
    }

    var label: String {
        switch self {
        case .choose, .delete: return MatchListCopy.shared.SWIPE_DELETE
        case .leave, .remove: return MatchListCopy.shared.SWIPE_REMOVE
        }
    }
}

/// The model call a row's delete everywhere makes, with the ids it passes.
/// Always the row's own entry, never one looked up again from the match: the
/// builder may have joined the entry to its log by the log's video id, which a
/// scoreLogId lookup would miss, and the file would survive as a phone-only
/// row of the match just deleted. Internal so `RowSwipeTests` can hold it to
/// that. Mirrors Android's `deleteEverywhereFor`.
enum DeleteEverywhere: Equatable {
    case videoMatch(videoId: String, entryId: String?)
    case scoreMatch(scoreLogId: String, entryId: String?)
    case boundMatch(videoId: String, scoreLogId: String, entryId: String?)
    case leaveShare(videoId: String)

    init?(_ item: MatchListItem) {
        switch item.delete {
        case .videoMatch:
            guard let videoId = item.videoId else { return nil }
            self = .videoMatch(videoId: videoId, entryId: item.entryId)
        case .scoreMatch:
            guard let scoreLogId = item.scoreLogId else { return nil }
            self = .scoreMatch(scoreLogId: scoreLogId, entryId: item.entryId)
        case .boundMatch:
            guard let videoId = item.videoId, let scoreLogId = item.scoreLogId else { return nil }
            self = .boundMatch(videoId: videoId, scoreLogId: scoreLogId, entryId: item.entryId)
        case .leaveShare:
            guard let videoId = item.videoId else { return nil }
            self = .leaveShare(videoId: videoId)
        case .none:
            return nil
        }
    }
}

/// A match to share, by its cloud video.
private struct ShareTarget: Identifiable {
    let videoId: String
    var id: String { videoId }
}

/// `autoOpened` switches the sheet's dismiss label between "Skip" and "Cancel".
struct MatchDetailsTarget: Identifiable {
    let entry: LocalVideoEntry
    let autoOpened: Bool
    var id: String { entry.id }
}

/// Profile history uses exactly the destinations the match page can open.
/// A recording alone doesn't imply that the pipeline produced analytics.
private struct PlayerHistoryRow: View {
    let item: MatchListItem
    let menu: [RowMenuItem]
    let open: (MatchPageSection?) -> Void
    let onAction: () -> Void

    var body: some View {
        let sections = MatchPageSectionKt.matchPageSections(item: item)
        VStack(alignment: .leading, spacing: VolleyaSpacing.rowGap) {
            HStack(spacing: 0) {
                Button { open(nil) } label: {
                    HStack(spacing: DrawerList.gap) {
                        CourtsideMatchGlyph(sections: sections)
                        VStack(alignment: .leading, spacing: VolleyaSpacing.textGap) {
                            MatchIdentity(item: item)
                            if item.noteCount > 0 {
                                Text("\(item.noteCount) \(item.noteCount == 1 ? "note" : "notes")")
                                    .volleyaType(VolleyaType.labelMedium)
                                    .foregroundStyle(Courtside.violet)
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .contentShape(Rectangle())
                }
                .accessibilityIdentifier("activity.match")
                if !menu.isEmpty {
                    Menu {
                        ForEach(menu) { option in
                            Button(option.label, role: option.role, action: option.action)
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .foregroundStyle(Volleya.textSecondary)
                            .frame(width: 44, height: 44, alignment: .trailing)
                            .contentShape(Rectangle())
                    }
                    .accessibilityLabel("Match options")
                }
            }
            if let status = item.statusText {
                Text(status)
                    .volleyaType(VolleyaType.bodySmall)
                    .foregroundStyle(item.statusIsError ? Volleya.error : Volleya.textSecondary)
            }
            HStack(spacing: 8) {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach([MatchPageSection.analysis, .rallies, .points, .match].filter(sections.contains), id: \.self) { section in
                            let accent = section == .analysis ? Courtside.violet : Courtside.accent
                            Button { open(section) } label: {
                                Text(section == .match ? "Video" : section.label)
                                    .volleyaType(VolleyaType.labelMedium)
                                    .foregroundStyle(accent)
                                    .padding(.horizontal, 14)
                                    .frame(minHeight: 34)
                                    .background(accent.opacity(0.11), in: Capsule())
                                    .frame(minHeight: 44)
                                    .contentShape(Rectangle())
                            }
                            .accessibilityIdentifier("activity.section." + section.label)
                        }
                    }
                }
                .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
                if let action = MatchListCopy.shared.actionLabel(action: item.action) {
                    Button(action, action: onAction)
                        .volleyaType(VolleyaType.labelMedium)
                        .foregroundStyle(Courtside.canvas)
                        .padding(.horizontal, 14)
                        .frame(minHeight: 34)
                        .background(Courtside.accent, in: Capsule())
                        .frame(minHeight: 44)
                        .fixedSize(horizontal: true, vertical: false)
                }
            }
        }
        .buttonStyle(.plain)
        .padding(.horizontal, DrawerList.rowPaddingH)
        .padding(.vertical, DrawerList.rowPaddingV)
        .background(Courtside.surface, in: RoundedRectangle(cornerRadius: VolleyaRadius.medium))
    }
}
