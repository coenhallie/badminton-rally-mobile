package com.badmintontracker.android.match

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.badmintontracker.android.cliplist.ClipListViewModel
import com.badmintontracker.android.cliplist.MatchSummarySheet
import com.badmintontracker.android.cliplist.MatchSummaryViewModel
import com.badmintontracker.android.cliplist.formatDate
import com.badmintontracker.android.cliplist.topRallyName
import com.badmintontracker.android.localanalysis.BackgroundWorkAction
import com.badmintontracker.android.localvideo.MatchDetailsSheet
import com.badmintontracker.android.players.AddPlayer
import com.badmintontracker.android.scoring.AttachIntent
import com.badmintontracker.android.scoring.EditMatchDetailsDialog
import com.badmintontracker.android.share.ShareSheet
import com.badmintontracker.android.ui.components.CourtsideMenu
import com.badmintontracker.android.ui.components.LocalPillLabelCeiling
import com.badmintontracker.android.ui.components.PillLabelCeiling
import com.badmintontracker.android.ui.components.VolleyaButton
import com.badmintontracker.android.ui.components.VolleyaButtonVariant
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.shareText
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.shared.localvideo.LocalVideoEntry
import com.badmintontracker.shared.matchlist.MatchAction
import com.badmintontracker.shared.matchlist.MatchListCopy
import com.badmintontracker.shared.matchlist.MatchListItem
import com.badmintontracker.shared.matchpage.MatchPageCopy
import com.badmintontracker.shared.matchpage.MatchPageSection
import com.badmintontracker.shared.matchpage.analysisId
import com.badmintontracker.shared.matchpage.matchPageItem
import com.badmintontracker.shared.matchpage.matchPageSections
import com.badmintontracker.shared.matchpage.pageOffersVideoRemoval
import com.badmintontracker.shared.matchpage.shownSection
import com.badmintontracker.shared.matchpage.showsStatusBanner
import com.badmintontracker.shared.model.MatchLabelSummary
import com.badmintontracker.shared.model.RallyClip
import com.badmintontracker.shared.players.MatchPlayers
import com.badmintontracker.shared.players.PlayersTarget
import com.badmintontracker.shared.players.endsDraft
import com.badmintontracker.shared.players.playersTarget
import com.badmintontracker.shared.players.scoreLogPlayersDraft
import com.badmintontracker.shared.players.videoPlayersDraft
import com.badmintontracker.shared.repo.MediaRepository
import com.badmintontracker.shared.repo.SharesRepository
import com.badmintontracker.shared.scoring.MAX_MATCH_TITLE
import com.badmintontracker.shared.scoring.MatchVideoAction
import com.badmintontracker.shared.scoring.VIDEO_MATCH_TITLE_CAP
import com.badmintontracker.shared.scoring.exportMatchText
import com.badmintontracker.shared.scoring.matchDetailsLine
import com.badmintontracker.shared.scoring.matchTimeline
import com.badmintontracker.shared.scoring.matchVideoPrompt
import com.badmintontracker.shared.scoring.playersLine

/**
 * One match, however it was made, and every way into it: a row's tap on the
 * list opens this page whatever the match has, and so does a finished run's
 * View. It shows the match's
 * sections (Points, Match, Rallies, Analysis), decided by the shared
 * [matchPageSections] rule from the list's own row, with a toggle row between
 * them when there is more than one. [summaryVm] is nullable because a match
 * with no cloud video has no clips to summarise - see the caller for how the
 * effective video id is resolved.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MatchScreen(
    vm: ClipListViewModel,
    matchVm: MatchViewModel,
    summaryVm: MatchSummaryViewModel?,
    media: MediaRepository,
    shares: SharesRepository,
    scoreLogId: String?,
    videoId: String?,
    /** A video only on this phone has no cloud id and no score log: this is how the page finds it. */
    entryId: String?,
    /** Direct synchronous check against LocalVideoRepository so a freshly imported match
     *  never flashes "missing" during the single frame before ClipListViewModel's async
     *  combine pipeline emits the new row (mirrors iOS MatchView.foundDirectly). */
    entryExistsLocally: Boolean = false,
    /** The section to open on, from a finished run's View; null opens the default. */
    initialSection: MatchPageSection?,
    /** Optional player profile focused from a player's history page. */
    focusedPlayerId: String? = null,
    /** The intent carried by [com.badmintontracker.android.nav.Route.Match]'s `attach`
     *  argument - "Import" or "Record" chosen on the board's finish prompt, or null. */
    attach: String?,
    onBack: () -> Unit,
    onClipClick: (RallyClip) -> Unit,
    onScore: () -> Unit,
    onAddVideo: (AttachIntent) -> Unit,
    onMarkCourt: (entryId: String) -> Unit = {},
    onAnalyzeEntry: (entryId: String) -> Unit,
    /** "Add player" in the details editor's pickers: PlayersViewModel.create. */
    onAddPlayer: AddPlayer,
    /**
     * The three section bodies, built by AuthGate, which holds the runner and
     * the repositories they read. Slots rather than parameters so this screen
     * does not take five more dependencies to pass straight through.
     */
    matchSection: @Composable (entry: LocalVideoEntry, fullscreen: Boolean, onFullscreenChange: (Boolean) -> Unit, snackbar: SnackbarHostState, analyzeLabel: String?) -> Unit,
    analysisSection: @Composable (analysisId: String, isDoubles: Boolean, onLinkPlayer: (() -> Unit)?) -> Unit,
    deviceRalliesSection: @Composable (entryId: String) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val matchState by matchVm.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var sheetOpen by remember { mutableStateOf(false) }
    var overflowOpen by remember { mutableStateOf(false) }
    var addVideoMenuOpen by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(ClipSort.RallyOrder) }
    val summary by summaryVm?.summary?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf<MatchLabelSummary?>(null) }
    var summarySheetOpen by remember { mutableStateOf(false) }
    // Which of the two video gestures is awaiting its confirm, or null. Both are
    // irreversible, and both are behind the same dialog - see MatchVideoDialog.
    var videoAction by remember { mutableStateOf<MatchVideoAction?>(null) }
    var editingDetails by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // A summary that goes away while its sheet is open must close the sheet, not
    // leave the flag standing to reopen it when the next summary arrives.
    LaunchedEffect(summary) {
        if (summary?.isEmpty != false) summarySheetOpen = false
    }

    // Covers the case the clip-set trigger cannot see: a note added inside
    // ClipDetail and then a back press. Keyed on summaryVm because the effect
    // captures its block once per key: a page opened on a video only on this
    // phone has none, and gains one when a cloud run creates the video.
    LifecycleResumeEffect(summaryVm) {
        summaryVm?.refresh()
        onPauseOrDispose { }
    }

    LaunchedEffect(state.error) {
        val err = state.error ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(err)
        vm.dismissError()
    }

    // Its own channel, not the clip store's: removing this match's video is the
    // one thing this page does that can fail on its own.
    LaunchedEffect(matchState.error) {
        val err = matchState.error ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(err)
        matchVm.dismissError()
    }

    // rememberSaveable, not remember: court marking's exit does a bare
    // nav.popBackStack() back to this same destination, whose `attach` argument
    // is still set, so a plain `remember` flag (reset by that recomposition, and
    // lost across process death besides) let the picker reopen unprompted on
    // every return from court marking. Mirrors iOS's MatchView.attachHandled.
    var attachHandled by rememberSaveable { mutableStateOf(false) }

    // The picker is plumbed to this screen and nowhere else, so "attach a video to
    // this match" has one implementation and two entry points: this button, and the
    // prompt the board raises when a match finishes. Consumed once per push of this
    // destination, not once per recomposition - see attachHandled above.
    LaunchedEffect(attach) {
        if (attachHandled) return@LaunchedEffect
        when (attach) {
            "Import" -> { attachHandled = true; onAddVideo(AttachIntent.Import) }
            "Record" -> { attachHandled = true; onAddVideo(AttachIntent.Record) }
            else -> Unit
        }
    }

    val match = remember(state.ownedMatches, state.sharedMatches, videoId) {
        (state.ownedMatches + state.sharedMatches).firstOrNull { it.videoId == videoId }
    }
    val clipsForMatch = remember(state.clips, videoId, sort) {
        sortClips(state.clips.filter { it.videoId == videoId }, sort)
    }
    val log = matchState.log

    // The row this page is for, from the same list the Matches screen draws,
    // and the sections it has by the one shared rule: the chips on that row
    // are the toggles here. See matchPageSections.
    val matchItem = remember(state.matchList, scoreLogId, videoId, entryId) {
        state.matchList.matchPageItem(scoreLogId, videoId, entryId)
    }
    val isOwned = matchItem?.isOwned ?: (matchState.isOwnedLog || match?.isOwned == true)
    val editsDetails = isOwned && (matchState.isOwnedLog || match?.isOwned == true || matchItem?.canEditPlayers == true)
    val sections = remember(matchItem) { matchItem?.let(::matchPageSections).orEmpty() }
    // Saveable, held for the life of this page and never cleared: a section
    // can go while on screen (the file removed from the phone, a re-analysis
    // clearing the clips),
    // and shownSection falls back without forgetting what the coach picked.
    // Saveable rather than remembered also keeps the choice across a return
    // from court marking or any other pushed destination.
    var chosenSection by rememberSaveable { mutableStateOf(initialSection) }
    val section = shownSection(chosenSection, sections)
    // The section first shown counts as chosen. Without this, a section
    // appearing moves the page: a video only on this phone opens on Match
    // alone, and when the run started from under its player lands, Rallies
    // becomes the default and the player is released mid-watch. The app does
    // not change the screen on its own (a finished run is announced, not
    // opened), and a section arriving is the same kind of jump.
    LaunchedEffect(section) {
        if (chosenSection == null && section != null) chosenSection = section
    }
    var videoFullscreen by rememberSaveable { mutableStateOf(false) }
    // The section row's label size, the most any secondary pill row inside a
    // section may draw. See VolleyaPillTabs.
    val pillCeiling = remember { PillLabelCeiling() }
    val baseReview = remember { MatchReview() }
    val reviewKey = matchItem?.let(::analysisId) ?: videoId ?: entryId ?: scoreLogId
    val review = remember(baseReview, reviewKey, focusedPlayerId) {
        baseReview.apply {
            if (reviewKey != null) begin(reviewKey, focusedPlayerId)
        }
    }
    val fullscreen = videoFullscreen && section == MatchPageSection.MATCH
    val entry = matchItem?.entryId?.let { id -> state.localEntries.firstOrNull { it.id == id } }
    // Under the player only for a video with no score log. A scored match's
    // video asks through StatusBanner already; two buttons for one
    // question is the kind of drift the shared rule exists to stop.
    val analyzeLabel = matchItem?.takeIf { it.scoreLogId == null }?.action
        ?.takeIf { it == MatchAction.ANALYZE || it == MatchAction.RETRY }
        ?.let(MatchListCopy::actionLabel)
    val matchTitle = when {
        matchItem != null -> matchItem.title
        match != null -> match.title ?: "Match · ${formatDate(match.latestCreatedAt)}"
        log != null -> log.title
        else -> ""
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            // Fullscreen video owns the whole screen: see MatchVideoSection.
            if (!fullscreen) TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {
                    val fontScale = LocalDensity.current.fontScale
                    if (sections.size > 1 && section != null) {
                        CourtsideMenu(
                            options = sections,
                            selected = section,
                            name = MatchPageCopy.SECTIONS,
                            title = ::courtsideSectionLabel,
                            onSelect = { chosenSection = it },
                        ) {
                            Column(
                                modifier = Modifier.heightIn(min = 48.dp),
                                verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = courtsideSectionLabel(section),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Icon(
                                        imageVector = VolleyaIcons.ChevronDown,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                                if (matchTitle.isNotEmpty() && fontScale < 1.5f) {
                                    Text(
                                        text = matchTitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    } else if (matchTitle.isNotEmpty()) {
                        Text(matchTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    // First in the bar so it keeps its place as each screen's own
                    // actions come and go.
                    if (isOwned) BackgroundWorkAction()
                    if (isOwned && match?.isOwned == true) {
                        IconButton(onClick = { sheetOpen = true }) {
                            Icon(Icons.Default.Share, contentDescription = "Share match")
                        }
                    }
                    if (isOwned && matchState.canAddVideo) {
                        Box {
                            IconButton(onClick = { addVideoMenuOpen = true }) {
                                Icon(Icons.Default.Add, contentDescription = "Add video")
                            }
                            DropdownMenu(
                                expanded = addVideoMenuOpen,
                                onDismissRequest = { addVideoMenuOpen = false },
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Import video") },
                                    onClick = { addVideoMenuOpen = false; onAddVideo(AttachIntent.Import) },
                                )
                                DropdownMenuItem(
                                    text = { Text("Record video") },
                                    onClick = { addVideoMenuOpen = false; onAddVideo(AttachIntent.Record) },
                                )
                            }
                        }
                    }
                    // Every write affordance is gated on ownership so linked players
                    // and shared viewers never see Edit details, Export, Re-analyze, or video actions.
                    val canAnalyzeAgain = isOwned && matchItem?.canAnalyzeAgain == true
                    if (editsDetails || canAnalyzeAgain) {
                        Box {
                            IconButton(onClick = { overflowOpen = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Match options")
                            }
                            DropdownMenu(
                                expanded = overflowOpen,
                                onDismissRequest = { overflowOpen = false },
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                // First, because it is the one a coach comes here for:
                                // the new match form asks for none of this, and a video
                                // is uploaded with a name at most.
                                if (editsDetails) {
                                    DropdownMenuItem(
                                        text = { Text("Edit details") },
                                        onClick = { overflowOpen = false; editingDetails = true },
                                    )
                                }
                                if (matchState.isOwnedLog && log != null) {
                                    DropdownMenuItem(
                                        text = { Text("Export as text") },
                                        onClick = {
                                            overflowOpen = false
                                            shareText(context, log.title, exportMatchText(log, matchState.players))
                                        },
                                    )
                                }
                                // The row's own menu item, here too: the same entry,
                                // through the same resume-or-mark-court decision.
                                if (canAnalyzeAgain) {
                                    matchItem.entryId?.let { id ->
                                        DropdownMenuItem(
                                            text = { Text(MatchListCopy.MENU_ANALYZE_AGAIN) },
                                            onClick = { overflowOpen = false; onAnalyzeEntry(id) },
                                        )
                                    }
                                }
                                if (isOwned && pageOffersVideoRemoval(matchState.canRemoveVideo, matchItem)) {
                                    DropdownMenuItem(
                                        text = { Text("Change video") },
                                        onClick = { overflowOpen = false; videoAction = MatchVideoAction.CHANGE },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Remove video") },
                                        onClick = { overflowOpen = false; videoAction = MatchVideoAction.REMOVE },
                                    )
                                }
                            }
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        if (matchItem == null) {
            // Gone (deleted elsewhere, a share left, or the file removed from
            // a match that was only on this phone), or not listed yet. Only
            // the first is worth words. The list is Home's, so once it has
            // finished one refresh (refreshGeneration counts completed ones,
            // failed included) a row it lacks is not coming: the list holds
            // everything it knows about. Before that, only the lookups that
            // need no network can tell.
            val foundDirectly = (scoreLogId != null && log != null) || entryExistsLocally
            val gone = !foundDirectly && (
                state.refreshGeneration > 0 ||
                    (scoreLogId != null && log == null && match == null) ||
                    (scoreLogId == null && videoId == null && entryId != null && state.localEntries.none { it.id == entryId })
                )
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                if (gone) Text(MatchPageCopy.MISSING)
                else CircularProgressIndicator()
            }
            return@Scaffold
        }
        Column(Modifier.fillMaxSize().padding(if (fullscreen) PaddingValues() else padding)) {
            if (!fullscreen) {
                // The match list's own row, status and action both - see
                // StatusBanner. Without this the page was blind about an attach
                // in progress while simultaneously still offering "Add video",
                // because canAddVideo used to close only on a videoId.
                if (matchItem.isOwned && showsStatusBanner(matchItem)) {
                    StatusBanner(
                        item = matchItem,
                        // By the row's own entry, as the row's buttons go: the
                        // builder may have joined the entry to its log by the
                        // log's video id, which a scoreLogId lookup would miss.
                        // Retry is Analyze, as on the row: the same
                        // resume-or-mark-court decision either way.
                        onAction = {
                            val id = matchItem.entryId ?: return@StatusBanner
                            when (matchItem.action) {
                                MatchAction.MARK_COURT -> onMarkCourt(id)
                                MatchAction.ANALYZE, MatchAction.RETRY -> onAnalyzeEntry(id)
                                MatchAction.NONE, MatchAction.RUNNING, MatchAction.PAUSED -> Unit
                            }
                        },
                    )
                }
            }
            // One call site for every section, in both layouts: the Match
            // section's player lives inside it, and moving the call would
            // rebuild the player on every trip into fullscreen and back.
            val gap = when {
                fullscreen -> 0.dp
                section == MatchPageSection.POINTS || section == MatchPageSection.RALLIES -> 0.dp
                else -> MatchSectionGap
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(top = gap)) {
                CompositionLocalProvider(
                    LocalPillLabelCeiling provides pillCeiling,
                    LocalMatchReview provides review,
                ) {
                    SectionBody(
                        section = section,
                        refreshable = videoId != null || scoreLogId != null,
                        isRefreshing = state.isRefreshing,
                        onRefresh = { vm.refresh(); summaryVm?.refresh() },
                    ) {
                        when (section) {
                            MatchPageSection.POINTS -> LazyColumn(Modifier.fillMaxSize()) {
                                if (log != null) pointsFacet(
                                    log = log, players = matchState.players, card = matchState.card, tally = matchState.tally,
                                    timeline = matchState.match?.let(::matchTimeline).orEmpty(), match = matchState.match,
                                    onScore = onScore,
                                    canScore = matchItem.isOwned && matchState.isOwnedLog,
                                )
                            }
                            MatchPageSection.MATCH -> entry?.let {
                                matchSection(it, fullscreen, { on -> videoFullscreen = on }, snackbarHostState, analyzeLabel)
                            }
                            MatchPageSection.RALLIES -> {
                                // Rallies a device run cut and nothing in the cloud:
                                // those clips never leave the phone, so they are
                                // drawn from its disk rather than from rally_clips.
                                val deviceEntryId = matchItem.entryId
                                if (clipsForMatch.isEmpty() && matchItem.deviceClipCount > 0 && deviceEntryId != null) {
                                    deviceRalliesSection(deviceEntryId)
                                } else {
                                    LazyColumn(Modifier.fillMaxSize()) {
                                        // Only rallies are reordered, so the sort
                                        // lives with them; one rally has no order.
                                        if (clipsForMatch.size > 1) item(key = "sort") { RallySortRow(sort) { sort = it } }
                                        ralliesFacet(
                                            clips = clipsForMatch,
                                            summary = summary,
                                            matchTitle = match?.title,
                                            // The score log's details when there is one, the
                                            // video's own otherwise: a scored match that was later
                                            // filmed keeps the log as its record.
                                            details = matchDetailsLine(
                                                playersLine = log?.playersLine(matchState.players)
                                                    ?: matchItem.playersLine
                                                    ?: match?.playersLine,
                                                format = log?.format ?: match?.format,
                                            ),
                                            description = match?.description,
                                            media = media,
                                            isRefreshing = state.isRefreshing,
                                            onSummaryClick = { summarySheetOpen = true },
                                            onClipClick = onClipClick,
                                        )
                                    }
                                }
                            }
                            MatchPageSection.ANALYSIS -> analysisId(matchItem)?.let { id ->
                                analysisSection(
                                    id, (log?.format ?: match?.format)?.playersPerSide == 2,
                                    if (editsDetails) ({ editingDetails = true }) else null,
                                )
                            }
                            null -> Unit
                        }
                    }
                }
            }
        }
    }

    if (editingDetails) {
        // The video, for a scored match's "Home was at the" row: the row's
        // entry and the effective video id, the ids the end is routed by.
        val endVideoId = videoId ?: log?.videoId
        val endEntryId = matchItem?.entryId
        when {
            log != null -> {
                val initialNearSide = matchItem?.nearSide
                val hasVideo = endEntryId != null || endVideoId != null
                EditMatchDetailsDialog(
                    initialTitle = log.title,
                    initialDescription = null,
                    initialFormat = log.format,
                    initialPlayers = scoreLogPlayersDraft(log, initialNearSide),
                    titleCap = MAX_MATCH_TITLE,
                    players = matchState.players,
                    onAddPlayer = onAddPlayer,
                    onDismiss = { editingDetails = false },
                    onSave = { draft ->
                        // The end only when it changed: the log speaks for the
                        // players, the video learns the end alone.
                        val end = if (hasVideo && draft.nearSide != initialNearSide) {
                            VideoEndChange(draft.nearSide, endVideoId, endEntryId)
                        } else {
                            null
                        }
                        matchVm.updateDetails(draft.title, draft.format, draft.players, end)
                        editingDetails = false
                    },
                    showsEnds = hasVideo,
                    uploading = playersTarget(null, entry, endVideoId) == PlayersTarget.UPLOADING,
                )
            }
            match != null -> EditMatchDetailsDialog(
                // Every field the video carries, the description included: it was
                // typed at upload and this is the only place it can change since.
                // Who played as the list row reads it (the row's record, a
                // profile's id), so the editor and the row cannot disagree.
                initialTitle = match.title.orEmpty(),
                initialDescription = match.description.orEmpty(),
                initialFormat = match.format,
                initialPlayers = videoPlayersDraft(
                    players = matchItem?.matchPlayers ?: MatchPlayers(null, null, match.homePlayers, match.awayPlayers),
                    nearSide = matchItem?.nearSide,
                    format = match.format,
                ),
                titleCap = VIDEO_MATCH_TITLE_CAP,
                players = matchState.players,
                onAddPlayer = onAddPlayer,
                onDismiss = { editingDetails = false },
                onSave = { draft ->
                    matchVm.updateVideoDetails(
                        videoId = match.videoId,
                        title = draft.title,
                        description = draft.description.orEmpty(),
                        format = draft.format,
                        players = draft.players,
                        nearSide = draft.nearSide,
                    )
                    editingDetails = false
                },
                uploading = matchItem?.playersTarget == PlayersTarget.UPLOADING,
            )
            // A video with no score log and no clips yet: only its entry speaks
            // for it, so it gets the entry's own sheet, with who's playing at
            // any stage and the name and description only while LOCAL.
            matchItem?.canEditPlayers == true && entry != null -> key(entry.id) {
                MatchDetailsSheet(
                    initialTitle = entry.title,
                    initialDescription = entry.description,
                    detailsEditable = matchItem.canEditDetails,
                    playersDraft = remember { endsDraft(matchItem.matchPlayers, matchItem.nearSide, null) },
                    playersEditable = matchItem.playersTarget != PlayersTarget.UPLOADING,
                    roster = matchState.players,
                    onAddPlayer = onAddPlayer,
                    autoOpened = false,
                    onDismiss = { editingDetails = false },
                    onSave = { title, description, players, nearSide ->
                        matchVm.saveEntryDetails(entry.id, title, description, players, nearSide)
                        editingDetails = false
                    },
                )
            }
        }
    }

    videoAction?.let { action ->
        MatchVideoDialog(
            action = action,
            hasServerVideo = matchState.hasServerVideo,
            onDismiss = { videoAction = null },
            // Change is remove, then the picker this page already owns: once
            // removal lands the match has no video in either sense, so nothing
            // about the attach path changes. The source is chosen here rather
            // than in a second dialog afterwards.
            onConfirm = { intent ->
                videoAction = null
                matchVm.removeVideo(onRemoved = { intent?.let(onAddVideo) })
            },
        )
    }

    if (sheetOpen && videoId != null) {
        ShareSheet(
            videoId = videoId,
            sharesRepository = shares,
            onDismiss = { sheetOpen = false },
        )
    }

    val sheetSummary = summary
    if (summarySheetOpen && sheetSummary != null && !sheetSummary.isEmpty) {
        MatchSummarySheet(
            summary = sheetSummary,
            topRallyName = sheetSummary.topRally?.let {
                topRallyName(it, clipsForMatch, match?.title)
            },
            onTopRallyClick = {
                summarySheetOpen = false
                sheetSummary.topRally
                    ?.let { top -> clipsForMatch.firstOrNull { it.id == top.clipId } }
                    ?.let(onClipClick)
            },
            onDismiss = { summarySheetOpen = false },
        )
    }
}

/** Display label for match section menu options, matching iOS `MatchView.sectionLabel`. */
internal fun courtsideSectionLabel(section: MatchPageSection): String = when (section) {
    MatchPageSection.MATCH -> "Full match"
    MatchPageSection.RALLIES -> "Rally clips"
    else -> section.label
}

/**
 * The match page's one side margin, for every section: the section row, the
 * video card, the panels, the points and the rally rows all start 24dp in.
 */
internal val MatchPageGutter = VolleyaSpacing.page

/**
 * The gap between the top bar and the section under it; tightened for Courtside
 * one-row navigation (mirrors iOS `MatchPageLayout.sectionGap = 10`).
 */
internal val MatchSectionGap = 10.dp

/**
 * The top padding the first row of a list section carries (a rally row's
 * 14dp, and the Points header's, which takes the same), counted into
 * [MatchSectionGap] so a list's first line lands where the video card and
 * the panel row do.
 */
internal val MatchRowInset = VolleyaSpacing.rowVertical

/**
 * The confirm for both video gestures. What it says is built in shared
 * ([matchVideoPrompt]) rather than here, for the same reason
 * [com.badmintontracker.shared.scoring.AttachStatus]'s
 * text is: two platforms writing the same sentence are two chances to write it
 * differently. It has to say the points survive, which is the opposite of the
 * match list's bound-match confirm, so that wording could not be reused.
 *
 * [onConfirm] carries the source for a change (null for a plain removal), chosen
 * on this dialog rather than in a second one after the video is already gone.
 * The three-button shape - Cancel and Record sharing the dismiss slot - is the
 * board's own "Add the video?" prompt, in `ScoringScreen.kt`.
 */
@Composable
private fun MatchVideoDialog(
    action: MatchVideoAction,
    hasServerVideo: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (AttachIntent?) -> Unit,
) {
    val prompt = matchVideoPrompt(action, hasServerVideo)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(prompt.title) },
        text = { Text(prompt.body) },
        confirmButton = {
            if (action == MatchVideoAction.CHANGE) {
                // Stacked dialog actions so three buttons never clip inside a 280dp
                // dialog at large font scales.
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.End,
                ) {
                    TextButton(onClick = { onConfirm(AttachIntent.Import) }) { Text("Import video") }
                    TextButton(onClick = { onConfirm(AttachIntent.Record) }) { Text("Record") }
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                }
            } else {
                TextButton(onClick = { onConfirm(null) }) { Text("Remove") }
            }
        },
        dismissButton = if (action == MatchVideoAction.REMOVE) {
            { TextButton(onClick = onDismiss) { Text("Cancel") } }
        } else {
            null
        },
    )
}

/**
 * What the match list's row says about this match's video, repeated on the match
 * page itself: §4.9 of the 2026-08-28 design requires the page to say so and offer
 * the same actions, not leave the coach reading a page that says nothing while
 * "Add video" is also gone with no explanation. It takes the row's status
 * ([com.badmintontracker.android.cliplist.MatchListRow]) rather than working
 * out one of its own, so the two cannot say different things: the row's text in
 * the row's colour, the same button (Mark court, Retry or Analyze), a spinner
 * while something runs. See [showsStatusBanner].
 *
 * Not the row's size: the row's status line is bodySmall among the row's other
 * lines, and alone at the top of a page, beside the button's label, 12sp read
 * as the least important thing there. bodyMedium, as the iOS banner draws it,
 * so the two platforms match.
 */
@Composable
private fun StatusBanner(
    item: MatchListItem,
    onAction: () -> Unit,
) {
    val label = MatchListCopy.actionLabel(item.action)
    val stacked = label != null && LocalDensity.current.fontScale >= 1.3f
    if (stacked) {
        Column(
            modifier = Modifier
                .courtsideContentWidth()
                .padding(horizontal = MatchPageGutter, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = item.statusText.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = if (item.statusIsError) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            VolleyaButton(
                text = label,
                onClick = onAction,
                variant = VolleyaButtonVariant.Primary,
                compact = true,
            )
        }
    } else {
        Row(
            modifier = Modifier
                .courtsideContentWidth()
                .padding(horizontal = MatchPageGutter, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = item.statusText.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = if (item.statusIsError) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            when {
                label != null -> {
                    Spacer(Modifier.width(12.dp))
                    VolleyaButton(
                        text = label,
                        onClick = onAction,
                        variant = VolleyaButtonVariant.Primary,
                        compact = true,
                    )
                }
                item.action == MatchAction.RUNNING -> {
                    Spacer(Modifier.width(12.dp))
                    Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }
    }
}

/**
 * Pull to refresh around the sections that show cloud data (Points for a
 * filmed match, Rallies), and nothing around the others: pulling on the Match
 * section's notes or on a heatmap refreshing the clip cache would be a
 * gesture that does nothing visible. A score-only match has no video to
 * refresh, as before.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SectionBody(
    section: MatchPageSection?,
    refreshable: Boolean,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (refreshable && (section == MatchPageSection.POINTS || section == MatchPageSection.RALLIES)) {
        PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) { content() }
    } else {
        content()
    }
}

/**
 * The rally sort, at the top of the Rallies section: it only reorders rallies,
 * so it lives with them rather than in a top bar every section shares.
 */
@Composable
private fun RallySortRow(sort: ClipSort, onSort: (ClipSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.courtsideContentWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        // The menu shares a Box with its anchor: DropdownMenu positions itself
        // relative to its parent.
        val current = if (sort == ClipSort.RallyOrder) MatchPageCopy.SORT_RALLY_ORDER else MatchPageCopy.SORT_MOST_NOTES
        Box {
            TextButton(
                onClick = { open = true },
                shape = RoundedCornerShape(VolleyaRadius.pill),
                colors = ButtonDefaults.textButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    disabledContainerColor = Color.Transparent,
                    disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                ),
                // What the control does and the order it is on: the description
                // replaces the visible text for TalkBack, so it carries both.
                modifier = Modifier.semantics { contentDescription = "${MatchPageCopy.SORT}, $current" },
            ) {
                Icon(VolleyaIcons.ListOrdered, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(current, style = MaterialTheme.typography.labelMedium)
            }
            // What MenuDefaults resolves to, set explicitly: the theme maps
            // surfaceContainer to a palette token. The items likewise.
            val itemColors = MenuDefaults.itemColors(
                textColor = MaterialTheme.colorScheme.onSurface,
                leadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                trailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                disabledLeadingIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                disabledTrailingIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            )
            DropdownMenu(
                expanded = open,
                onDismissRequest = { open = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.extraSmall,
            ) {
                listOf(ClipSort.RallyOrder to MatchPageCopy.SORT_RALLY_ORDER, ClipSort.MostNotes to MatchPageCopy.SORT_MOST_NOTES)
                    .forEach { (value, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            leadingIcon = { if (sort == value) Icon(Icons.Default.Check, contentDescription = null) },
                            onClick = { onSort(value); open = false },
                            colors = itemColors,
                        )
                    }
            }
        }
    }
}
