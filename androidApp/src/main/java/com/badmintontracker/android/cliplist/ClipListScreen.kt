package com.badmintontracker.android.cliplist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.badmintontracker.android.home.MatchesEmptyState
import com.badmintontracker.android.localvideo.MatchDetailsSheet
import com.badmintontracker.android.match.MatchPageGutter
import com.badmintontracker.android.players.AddPlayer
import com.badmintontracker.android.players.PlayerHistoryTotals
import com.badmintontracker.android.players.PlayerTabTopInset
import com.badmintontracker.android.runSuspendCatching
import com.badmintontracker.android.share.ShareSheet
import com.badmintontracker.android.ui.components.ConfirmDialog
import com.badmintontracker.android.ui.components.CourtsideMatchGlyph
import com.badmintontracker.android.ui.components.VolleyaEmptyState
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.android.ui.theme.VolleyaTypeExtras
import com.badmintontracker.shared.localvideo.LocalVideoEntry
import com.badmintontracker.shared.localvideo.canEditLocalVideoDetails
import com.badmintontracker.shared.matchlist.MatchAction
import com.badmintontracker.shared.matchlist.MatchConfirmation
import com.badmintontracker.shared.matchlist.MatchDelete
import com.badmintontracker.shared.matchlist.MatchList
import com.badmintontracker.shared.matchlist.MatchListCopy
import com.badmintontracker.shared.matchlist.MatchListFilter
import com.badmintontracker.shared.matchlist.MatchListItem
import com.badmintontracker.shared.matchlist.MatchListSort
import com.badmintontracker.shared.matchlist.effectiveFilter
import com.badmintontracker.shared.matchlist.effectiveSort
import com.badmintontracker.shared.matchlist.passes
import com.badmintontracker.shared.matchlist.rallyRowMeta
import com.badmintontracker.shared.matchlist.showsFilters
import com.badmintontracker.shared.matchlist.sortMatches
import com.badmintontracker.shared.matchpage.MatchPageSection
import com.badmintontracker.shared.matchpage.matchPageSections
import com.badmintontracker.shared.model.RallyClip
import com.badmintontracker.shared.players.PlayersCopy
import com.badmintontracker.shared.players.PlayersTarget
import com.badmintontracker.shared.players.endsDraft
import com.badmintontracker.shared.players.forPlayer
import com.badmintontracker.shared.players.matchPlayers
import com.badmintontracker.shared.players.playerSummary
import com.badmintontracker.shared.players.playersTarget
import com.badmintontracker.shared.repo.MediaRepository
import com.badmintontracker.shared.repo.SharesRepository
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime

/**
 * Quick-jump pill order for a player's match history row: Analysis, Rallies,
 * Points, Video (MATCH). Filtered to the sections the match actually holds.
 * Mirrors iOS `PlayerHistoryRow`.
 */
internal fun playerHistorySectionPills(sections: List<MatchPageSection>): List<MatchPageSection> =
    PLAYER_HISTORY_SECTION_ORDER.filter { it in sections }

private val PLAYER_HISTORY_SECTION_ORDER = listOf(
    MatchPageSection.ANALYSIS,
    MatchPageSection.RALLIES,
    MatchPageSection.POINTS,
    MatchPageSection.MATCH,
)

/**
 * The match list: one row per match, wherever its video is, with
 * "Shared with me" below it. Given a [playerId], the list is that player's
 * matches alone (a player's Matches tab): see [listedMatches].
 *
 * Every row comes from the shared builder ([ClipListState.matchList]); this
 * screen only draws them and turns their taps, menus and swipes into the
 * callbacks below. A tap hands the whole row up: the match page is found by
 * whichever of its ids the list still has, so the caller needs them all.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipListScreen(
    vm: ClipListViewModel,
    shares: SharesRepository,
    media: MediaRepository,
    /** Every row opens its match page, whatever the match has: see matchPageSections. */
    onOpenMatch: (MatchListItem) -> Unit,
    /** Analyze, or analyze again: court marking, or a resume when the run can resume. */
    onAnalyze: (entryId: String) -> Unit = {},
    /** Court marking for this entry: a scored match's video that has not been marked yet. */
    onMarkCourt: (entryId: String) -> Unit = {},
    /** Frees the file and keeps the tracks: see LocalVideoListViewModel.remove. */
    onRemoveFromPhone: (entryId: String) -> Unit = {},
    /** "Add player" in the details sheet's pickers: PlayersViewModel.create. */
    onAddPlayer: AddPlayer,
    /** Hoisted to the screen that hosts the list. */
    listState: LazyListState,
    /** Whether any sheet or dialog this list owns is open. */
    onOverlayChange: (Boolean) -> Unit = {},
    /** The empty state's hero ticker stops while something covers it. */
    heroPaused: Boolean = false,
    /** Room at the bottom so the last row and its menu scroll clear of the gesture bar and whatever floats over it. */
    contentPadding: PaddingValues = PaddingValues(),
    /** The player whose matches these are, or null for All matches. */
    playerId: String? = null,
    /** Empty-state body copy when [playerId] is set and has no matches yet. */
    emptyBody: String = PlayersCopy.MATCHES_EMPTY_BODY,
    /** Optional section-aware opener for player history quick-jump pills. */
    onOpenMatchSection: ((MatchListItem, MatchPageSection?) -> Unit)? = null,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var sheetVideoId by remember { mutableStateOf<String?>(null) }
    // The row menu's "Edit details". The sheet that opens on its own after a
    // recording or an import is AutoMatchDetailsHost's, above the NavHost.
    var detailsEntry by remember { mutableStateOf<LocalVideoEntry?>(null) }
    var legendOpen by remember { mutableStateOf(false) }
    // A row the coach asked to delete, waiting on a confirmation: the choice
    // sheet when it has two things to delete, the single dialog otherwise.
    // Held by key and looked up in the list as it is now (itemWithKey), not
    // as the item the gesture saw: the list is rebuilt under an open dialog
    // (stored results land, a run settles, clips sync), and the dialog has to
    // say what removing or deleting the row does as it is drawn now.
    var choiceKey by remember { mutableStateOf<String?>(null) }
    var deleteKey by remember { mutableStateOf<String?>(null) }
    var removeKey by remember { mutableStateOf<String?>(null) }
    val choiceTarget = choiceKey?.let { state.matchList.confirmationTarget(it, MatchConfirmation.CHOICE) }
    val deleteTarget = deleteKey?.let { state.matchList.confirmationTarget(it, MatchConfirmation.DELETE) }
    val removeTarget = removeKey?.let { state.matchList.confirmationTarget(it, MatchConfirmation.REMOVE) }
    // A row that left the list, or no longer offers what its dialog confirms,
    // takes the confirmation with it for good, rather than leaving a key that
    // would reopen the dialog if the row came back. iOS clears its keys on the
    // same rule.
    LaunchedEffect(choiceTarget, deleteTarget, removeTarget) {
        if (choiceTarget == null) choiceKey = null
        if (deleteTarget == null) deleteKey = null
        if (removeTarget == null) removeKey = null
    }

    var filter by rememberSaveable { mutableStateOf(MatchListFilter.ALL) }
    var sort by rememberSaveable { mutableStateOf(MatchListSort.NEWEST) }
    // Remembered: the list is rebuilt on each analysis progress tick, and a
    // player's filter walks every row.
    val listed = remember(state.matchList, playerId) { listedMatches(state.matchList, playerId) }
    val mine = listed.mine
    val shared = listed.shared
    val showChips = showsFilters(mine.size)
    // Review focus 5: a filter whose chips have gone would go on hiding
    // matches with nothing on screen to undo it. Reset on the chips going
    // away, not on their being absent: the first frame draws the view model's
    // empty initial state, and resetting against that would wipe a filter the
    // coach chose before a rotation or a process restore. effectiveFilter
    // already stops a filter applying while its chips are hidden; this makes
    // the choice itself forget once they go. The sort sits in the same row
    // and goes with it, on the same rule.
    val chipsShown by rememberUpdatedState(showChips)
    LaunchedEffect(Unit) {
        var wereShown = false
        snapshotFlow { chipsShown }.collect { shown ->
            if (wereShown && !shown) {
                filter = MatchListFilter.ALL
                sort = MatchListSort.NEWEST
            }
            wereShown = shown
        }
    }
    val applied = effectiveFilter(filter, mine.size)
    val appliedSort = effectiveSort(sort, mine.size)
    val visible = remember(mine, applied, appliedSort) {
        sortMatches(mine.filter { it.passes(applied) }, appliedSort)
    }
    val sharedVisible = remember(shared, appliedSort) {
        sortMatches(shared, appliedSort)
    }
    val playerSummaryValue = remember(state.matchList, playerId) {
        playerId?.let { playerSummary(state.matchList, it) }
    }

    // The list's error message and a failed run's result dialog are not drawn
    // here: RootAnnouncementsHost shows them over whichever screen is in front.

    val overlayOpen = sheetVideoId != null || detailsEntry != null || legendOpen ||
        choiceTarget != null || deleteTarget != null || removeTarget != null
    LaunchedEffect(overlayOpen) { onOverlayChange(overlayOpen) }

    fun act(item: MatchListItem) {
        val entryId = item.entryId
        when (item.action) {
            // Every action goes by the row's own entry, never by looking it up
            // again from the match: the builder may have joined the entry to its
            // log by the log's video id, which a scoreLogId lookup would miss,
            // leaving a button that does nothing under a status that says why
            // it is there. Retry is Analyze: the caller's resume-or-mark-court
            // decision is the same one either way.
            MatchAction.ANALYZE, MatchAction.RETRY -> entryId?.let(onAnalyze)
            MatchAction.MARK_COURT -> entryId?.let(onMarkCourt)
            MatchAction.NONE, MatchAction.RUNNING, MatchAction.PAUSED -> Unit
        }
    }

    fun deleteEverywhere(item: MatchListItem) {
        when (val call = deleteEverywhereFor(item)) {
            is DeleteEverywhere.VideoMatch -> vm.deleteMatch(call.videoId, entryId = call.entryId)
            is DeleteEverywhere.ScoreMatch -> vm.deleteScoreMatch(call.scoreLogId, entryId = call.entryId)
            is DeleteEverywhere.BoundMatch -> vm.deleteBoundMatch(call.videoId, call.scoreLogId, entryId = call.entryId)
            is DeleteEverywhere.LeaveShare -> vm.leaveShare(call.videoId)
            null -> Unit
        }
    }

    fun menuFor(item: MatchListItem): List<RowMenuItem> = buildList {
        val entryId = item.entryId
        val videoId = item.videoId
        if (item.canShare && videoId != null) add(RowMenuItem(MatchListCopy.MENU_SHARE) { sheetVideoId = videoId })
        if (item.canEditDetails) {
            state.localEntries.firstOrNull { it.id == entryId }?.let { entry ->
                add(RowMenuItem(MatchListCopy.MENU_EDIT_DETAILS) { detailsEntry = entry })
            }
        }
        if (item.canAnalyzeAgain && entryId != null) add(RowMenuItem(MatchListCopy.MENU_ANALYZE_AGAIN) { onAnalyze(entryId) })
        if (item.canRemoveFromPhone) add(RowMenuItem(MatchListCopy.MENU_REMOVE_FROM_PHONE) { removeKey = item.key })
        // Straight to the one confirmation, not the choice sheet: removing the
        // file alone is already its own item just above.
        when (item.delete) {
            MatchDelete.NONE -> Unit
            MatchDelete.LEAVE_SHARE -> add(RowMenuItem(MatchListCopy.MENU_LEAVE_SHARE) { deleteKey = item.key })
            else -> add(RowMenuItem(MatchListCopy.MENU_DELETE) { deleteKey = item.key })
        }
    }

    fun openSection(item: MatchListItem, section: MatchPageSection?) {
        if (onOpenMatchSection != null) {
            onOpenMatchSection(item, section)
        } else {
            onOpenMatch(item)
        }
    }

    fun LazyListScope.rows(items: List<MatchListItem>, asPlayerHistory: Boolean) {
        items(items, key = { it.key }) { item ->
            val swipe = swipeFor(item)
            val onSwipeTrigger = {
                when (swipe) {
                    Swipe.CHOOSE -> choiceKey = item.key
                    Swipe.DELETE, Swipe.LEAVE -> deleteKey = item.key
                    Swipe.REMOVE -> removeKey = item.key
                    null -> Unit
                }
            }
            if (asPlayerHistory) {
                PlayerHistoryRow(
                    item = item,
                    menu = menuFor(item),
                    onOpen = { section -> openSection(item, section) },
                    onAction = { act(item) },
                    swipeLabel = swipe?.label,
                    onSwiped = onSwipeTrigger,
                )
            } else {
                MatchListRow(
                    item = item,
                    media = media,
                    onClick = { onOpenMatch(item) },
                    onAction = { act(item) },
                    menu = menuFor(item),
                    swipeLabel = swipe?.label,
                    refreshGeneration = state.refreshGeneration,
                    onSwiped = onSwipeTrigger,
                )
            }
        }
    }

    // No Scaffold: the hosting screen owns the Scaffold and the title bar. This
    // is its content, not a screen of its own,
    // so a plain Box is all it needs to lay its own two states (empty, list) on
    // top of pull to refresh.
    Box(Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = vm::refresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            if (mine.isEmpty() && shared.isEmpty() && !state.isRefreshing) {
                // Scrollable even though nothing scrolls: PullToRefreshBox only
                // sees the gesture through a nested-scroll child, so without
                // this a pull on the empty list did nothing. Top-aligned, not
                // centred: the hero sits at a fixed offset so the cycling line
                // does not shift the layout.
                Box(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                ) {
                    if (playerId == null) {
                        MatchesEmptyState(
                            isPaused = heroPaused,
                            modifier = Modifier.padding(bottom = contentPadding.calculateBottomPadding()),
                        )
                    } else {
                        // Not the hero: it welcomes a coach with no matches at
                        // all, and this is one player with none yet.
                        VolleyaEmptyState(
                            icon = VolleyaIcons.Trophy,
                            title = PlayersCopy.NO_MATCHES_YET,
                            body = emptyBody,
                            modifier = Modifier
                                .courtsideContentWidth()
                                .padding(top = PlayerTabTopInset, bottom = contentPadding.calculateBottomPadding()),
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    // An inset list, not a full-bleed one: rows are cards on the
                    // panel separated by a gap, so there are no dividers to
                    // draw. "Shared with me" carries its own label padding, so
                    // the gap above it is the label's plus this spacing.
                    contentPadding = PaddingValues(
                        top = if (playerId == null) DrawerList.listTopInset else PlayerTabTopInset,
                        bottom = contentPadding.calculateBottomPadding(),
                    ),
                    verticalArrangement = Arrangement.spacedBy(DrawerList.rowGap),
                ) {
                    if (playerId != null && playerSummaryValue != null && mine.isNotEmpty()) {
                        item(key = "player-history-totals") {
                            PlayerHistoryTotals(
                                summary = playerSummaryValue,
                                modifier = Modifier
                                    .courtsideContentWidth()
                                    .padding(horizontal = DrawerList.sideMargin)
                                    .padding(bottom = 4.dp),
                            )
                        }
                    }
                    if (playerId != null && !showChips && mine.isNotEmpty()) {
                        item(key = "match-history-heading") {
                            Text(
                                text = "Match history",
                                style = VolleyaTypeExtras.sectionTitle,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .courtsideContentWidth()
                                    .padding(horizontal = DrawerList.sideMargin)
                                    .padding(vertical = VolleyaSpacing.textGap)
                                    .semantics { heading() },
                            )
                        }
                    } else if (mine.isNotEmpty() || shared.isNotEmpty()) {
                        item(key = "filters") {
                            MatchFilterRow(
                                showChips = showChips,
                                selected = applied,
                                onSelect = { filter = it },
                                sort = appliedSort,
                                onSort = { sort = it },
                                onLegend = { legendOpen = true },
                            )
                        }
                    }
                    rows(visible, asPlayerHistory = playerId != null)
                    if (visible.isEmpty() && mine.isNotEmpty()) {
                        item(key = "filter-empty") {
                            Text(
                                text = if (applied == MatchListFilter.ON_THIS_PHONE) MatchListCopy.EMPTY_ON_THIS_PHONE
                                       else MatchListCopy.EMPTY_NOT_ANALYZED,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .courtsideContentWidth()
                                    .padding(horizontal = DrawerList.sideMargin, vertical = 12.dp),
                            )
                        }
                    }
                    if (shared.isNotEmpty()) {
                        item(key = "header-shared") { DrawerSectionLabel(MatchListCopy.SHARED_SECTION) }
                        // Never filtered: the chips are about the coach's own
                        // matches, and a shared one is neither on this phone
                        // nor waiting on this coach to analyze it. Sorted,
                        // though: the order is the whole list's.
                        rows(sharedVisible, asPlayerHistory = false)
                    }
                }
            }
        }
    }

    sheetVideoId?.let { vid ->
        ShareSheet(
            videoId = vid,
            sharesRepository = shares,
            onDismiss = { sheetVideoId = null },
        )
    }

    if (legendOpen) MatchLegendSheet(onDismiss = { legendOpen = false })

    detailsEntry?.let { entry ->
        // Keyed on the entry, so the fields always start from this entry's own.
        key(entry.id) {
            MatchDetailsSheet(
                initialTitle = entry.title,
                initialDescription = entry.description,
                detailsEditable = canEditLocalVideoDetails(entry.stage),
                playersDraft = remember { endsDraft(entry.matchPlayers, entry.nearSide, null) },
                playersEditable = playersTarget(null, entry, null) != PlayersTarget.UPLOADING,
                roster = state.players,
                onAddPlayer = onAddPlayer,
                autoOpened = false,
                onDismiss = { detailsEntry = null },
                onSave = { title, description, players, nearSide ->
                    vm.saveEntryDetails(entry.id, title, description, players, nearSide)
                    detailsEntry = null
                },
            )
        }
    }

    choiceTarget?.let { item ->
        DeleteChoiceSheet(
            item = item,
            onRemoveFromPhone = { choiceKey = null; item.entryId?.let(onRemoveFromPhone) },
            onDeleteEverywhere = { choiceKey = null; deleteEverywhere(item) },
            onDismiss = { choiceKey = null },
        )
    }

    removeTarget?.let { item ->
        ConfirmDialog(
            title = MatchListCopy.REMOVE_VIDEO_TITLE,
            // Per row: what goes and what stays depends on whether the match
            // has a cloud copy, which is the only thing that lists a kept
            // track again once the file is gone.
            message = MatchListCopy.removeFromPhoneDetail(item),
            confirmLabel = MatchListCopy.CONFIRM_REMOVE,
            onConfirm = { removeKey = null; item.entryId?.let(onRemoveFromPhone) },
            onDismiss = { removeKey = null },
        )
    }

    deleteTarget?.let { item ->
        val title = MatchListCopy.deleteTitle(item.delete) ?: return@let
        val confirm = MatchListCopy.deleteConfirmLabel(item.delete) ?: return@let
        // The file goes too whenever the row has one: a delete is only offered
        // on such a row once the file is free to discard.
        val message = MatchListCopy.deleteMessage(item.delete, onThisPhone = item.entryId != null) ?: return@let
        ConfirmDialog(
            title = title,
            message = message,
            confirmLabel = confirm,
            onConfirm = { deleteKey = null; deleteEverywhere(item) },
            onDismiss = { deleteKey = null },
        )
    }
}

/**
 * Courtside player match history card: glyph, title/players/detail/notes,
 * overflow menu, optional status line, and quick-jump section pills plus
 * trailing primary action pill. Mirrors iOS `PlayerHistoryRow`.
 */
@Composable
private fun PlayerHistoryRow(
    item: MatchListItem,
    menu: List<RowMenuItem>,
    onOpen: (MatchPageSection?) -> Unit,
    onAction: () -> Unit,
    swipeLabel: String?,
    onSwiped: () -> Unit,
) {
    val sections = remember(item) { matchPageSections(item) }
    val sectionPills = remember(sections) { playerHistorySectionPills(sections) }
    val actionLabel = MatchListCopy.actionLabel(item.action)
    val menuInset = if (menu.isEmpty()) 0.dp else DrawerList.rowPaddingH

    DrawerRowContainer(
        shape = RoundedCornerShape(VolleyaRadius.medium),
        fill = MaterialTheme.colorScheme.surfaceVariant,
        borderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
        swipeLabel = swipeLabel,
        onSwiped = { onSwiped(); false },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = DrawerList.rowPaddingV)
                .padding(start = DrawerList.rowPaddingH, end = DrawerList.rowPaddingH - menuInset),
            verticalArrangement = Arrangement.spacedBy(VolleyaSpacing.rowGap),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(role = Role.Button) { onOpen(null) },
                    horizontalArrangement = Arrangement.spacedBy(DrawerList.gap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CourtsideMatchGlyph(sections = sections)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(VolleyaSpacing.textGap),
                    ) {
                        MatchIdentity(item)
                        if (item.noteCount > 0) {
                            val noteWord = if (item.noteCount == 1) "note" else "notes"
                            Text(
                                text = "${item.noteCount} $noteWord",
                                style = MaterialTheme.typography.labelMedium,
                                color = VolleyaTheme.extended.violet,
                            )
                        }
                    }
                }
                if (menu.isNotEmpty()) {
                    RowMenu(menu = menu)
                }
            }

            item.statusText?.let { status ->
                Text(
                    text = status,
                    modifier = Modifier.padding(end = menuInset),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.statusIsError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            if (sectionPills.isNotEmpty() || actionLabel != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(end = menuInset),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        sectionPills.forEach { section ->
                            val tint = if (section == MatchPageSection.ANALYSIS) {
                                VolleyaTheme.extended.violet
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                            val label = if (section == MatchPageSection.MATCH) "Video" else section.label
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clickable(role = Role.Button) { onOpen(section) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 34.dp)
                                        .clip(CircleShape)
                                        .background(tint.copy(alpha = 0.11f), CircleShape)
                                        .padding(horizontal = 14.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = tint,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                    if (actionLabel != null) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clickable(role = Role.Button, onClick = onAction),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = actionLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The rows the list draws: every match, or, for [playerId], the coach's own
 * matches that name the player (MatchList.forPlayer) in the list's order and
 * nothing shared. A shared match never belongs to one of this coach's players.
 * The confirmations still look rows up in the whole list by key, which finds
 * the same row either way.
 */
internal fun listedMatches(list: MatchList, playerId: String?): MatchList =
    if (playerId == null) list else MatchList(mine = list.forPlayer(playerId), shared = emptyList())

/**
 * What a swipe on a row does, and what the revealed label says. Internal, not
 * private: RowGesturesTest drives it directly, as iOS's RowSwipeTests does.
 */
internal enum class Swipe(val label: String) {
    /** Both a file here and a match in the cloud: the choice sheet. */
    CHOOSE(MatchListCopy.SWIPE_DELETE),
    DELETE(MatchListCopy.SWIPE_DELETE),
    LEAVE(MatchListCopy.SWIPE_REMOVE),
    /** Only the file: the "Remove video?" dialog. */
    REMOVE(MatchListCopy.SWIPE_REMOVE),
}

/**
 * Null for a row nothing may be deleted from: a run in flight holds its file,
 * and deleting the match would delete it too.
 */
internal fun swipeFor(item: MatchListItem): Swipe? = when {
    item.delete == MatchDelete.LEAVE_SHARE -> Swipe.LEAVE
    item.delete != MatchDelete.NONE && item.canRemoveFromPhone -> Swipe.CHOOSE
    item.delete != MatchDelete.NONE -> Swipe.DELETE
    item.canRemoveFromPhone -> Swipe.REMOVE
    else -> null
}

/** The view model call a row's delete everywhere makes, with the ids it passes. */
internal sealed interface DeleteEverywhere {
    data class VideoMatch(val videoId: String, val entryId: String?) : DeleteEverywhere
    data class ScoreMatch(val scoreLogId: String, val entryId: String?) : DeleteEverywhere
    data class BoundMatch(val videoId: String, val scoreLogId: String, val entryId: String?) : DeleteEverywhere
    data class LeaveShare(val videoId: String) : DeleteEverywhere
}

/**
 * What deleting [item] everywhere calls. Always with the row's own entry, never
 * one looked up again from the match: the builder may have joined the entry to
 * its log by the log's video id, which a scoreLogId lookup would miss, and the
 * file would survive as a phone-only row of the match just deleted. Apart from
 * the screen so RowGesturesTest can hold it to that.
 */
internal fun deleteEverywhereFor(item: MatchListItem): DeleteEverywhere? {
    val videoId = item.videoId
    val scoreLogId = item.scoreLogId
    return when (item.delete) {
        MatchDelete.VIDEO_MATCH -> videoId?.let { DeleteEverywhere.VideoMatch(it, item.entryId) }
        MatchDelete.SCORE_MATCH -> scoreLogId?.let { DeleteEverywhere.ScoreMatch(it, item.entryId) }
        MatchDelete.BOUND_MATCH -> if (videoId != null && scoreLogId != null) {
            DeleteEverywhere.BoundMatch(videoId, scoreLogId, item.entryId)
        } else {
            null
        }
        MatchDelete.LEAVE_SHARE -> videoId?.let(DeleteEverywhere::LeaveShare)
        MatchDelete.NONE -> null
    }
}

private val MONTHS = listOf(
    "Jan", "Feb", "Mar", "Apr", "May", "Jun",
    "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
)

/**
 * "Sep 8, 2026". Used by [com.badmintontracker.android.match.MatchScreen]'s own
 * headline; the match list reads the shared builder's own `formatMatchDate`
 * instead (`MatchListItem.detail`), which is where `matchRowPrimary` and
 * `matchRowSecondary` used to draw its headline and sub-line before they moved
 * onto `MatchListItem`.
 */
internal fun formatDate(instant: Instant): String {
    val ldt = instant.toLocalDateTime(TimeZone.currentSystemDefault())
    return "${MONTHS[ldt.month.number - 1]} ${ldt.day}, ${ldt.year}"
}

@Composable
internal fun ClipRow(
    clip: RallyClip,
    media: MediaRepository,
    onClick: () -> Unit,
    matchTitle: String? = null,
) {
    val path = clip.thumbnailStoragePath
    val context = LocalPlatformContext.current
    val thumbUrl by produceState<String?>(initialValue = null, clip.id, path) {
        value = runSuspendCatching { media.signedThumbnailUrl(clip) }.getOrNull()
    }
    val thumbRequest = remember(thumbUrl, path, context) {
        thumbUrl?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .memoryCacheKey(path)
                .diskCacheKey(path)
                .build()
        }
    }

    val largeFont = LocalDensity.current.fontScale >= 1.3f
    val thumbShape = RoundedCornerShape(VolleyaRadius.small)
    Row(
        modifier = Modifier
            .courtsideContentWidth()
            .clickable(onClick = onClick)
            // The match page's gutter: its Rallies section is where this row lives.
            .padding(horizontal = MatchPageGutter, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(96.dp, 54.dp)
                .clip(thumbShape)
                .background(VolleyaTheme.extended.bgTertiary, thumbShape)
                .border(1.dp, MaterialTheme.colorScheme.outline, thumbShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                VolleyaIcons.Video,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AsyncImage(
                model = thumbRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                clipRowTitle(clip, matchTitle),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = if (largeFont) 3 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            // "15.6s · 3 notes" through the shared line, in the match list's
            // detail style: see rallyRowMeta.
            rallyRowMeta(clip.durationSeconds.toDouble(), clip.annotationCount)?.let { meta ->
                Text(
                    meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (largeFont) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
