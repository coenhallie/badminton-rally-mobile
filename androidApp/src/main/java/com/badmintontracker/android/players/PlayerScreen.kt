package com.badmintontracker.android.players

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.badmintontracker.android.cliplist.ClipListScreen
import com.badmintontracker.android.cliplist.ClipListViewModel
import com.badmintontracker.android.cliplist.DrawerList
import com.badmintontracker.android.cliplist.formatDate
import com.badmintontracker.android.home.ADD_BUTTON_CLEARANCE
import com.badmintontracker.android.home.AddMatchButton
import com.badmintontracker.android.home.AddMatchSheet
import com.badmintontracker.android.home.HorizontalSafeDrawing
import com.badmintontracker.android.home.addButtonExpanded
import com.badmintontracker.android.invites.PlayerAccessCard
import com.badmintontracker.android.invites.PlayerAccessViewModel
import com.badmintontracker.android.invites.PlayerInviteSheet
import com.badmintontracker.android.localanalysis.BackgroundWorkAction
import com.badmintontracker.android.localanalysis.PlayerDrillsTab
import com.badmintontracker.android.match.MatchPageGutter
import com.badmintontracker.android.ui.components.ConfirmDialog
import com.badmintontracker.android.ui.components.CourtsideAvatar
import com.badmintontracker.android.ui.components.CourtsideTabs
import com.badmintontracker.android.ui.components.LARGE_FONT_SCALE
import com.badmintontracker.android.ui.components.VolleyaPillTabs
import com.badmintontracker.android.ui.components.VolleyaStatTile
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaScale
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.android.ui.theme.VolleyaTypeExtras
import com.badmintontracker.shared.exercises.DrillProgressRepository
import com.badmintontracker.shared.exercises.DrillSessionLog
import com.badmintontracker.shared.exercises.ExerciseCatalog
import com.badmintontracker.shared.exercises.filterDrillLogs
import com.badmintontracker.shared.exercises.formatClockSeconds
import com.badmintontracker.shared.invites.PlayerAccessState
import com.badmintontracker.shared.invites.PlayerAccessStatus
import com.badmintontracker.shared.invites.PlayerInviteCopy
import com.badmintontracker.shared.matchlist.MatchList
import com.badmintontracker.shared.matchlist.MatchListItem
import com.badmintontracker.shared.matchlist.MatchWhere
import com.badmintontracker.shared.matchpage.MatchPageSection
import com.badmintontracker.shared.players.Player
import com.badmintontracker.shared.players.PlayerSummary
import com.badmintontracker.shared.players.PlayersCopy
import com.badmintontracker.shared.players.forPlayer
import com.badmintontracker.shared.players.lastMatchTile
import com.badmintontracker.shared.players.playerSummary
import com.badmintontracker.shared.repo.MediaRepository
import com.badmintontracker.shared.repo.SharesRepository
import kotlin.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The page's three sections, in Courtside draw order: Matches (default), Profile, Drills. */
internal const val TAB_MATCHES = 0
internal const val TAB_PROFILE = 1
internal const val TAB_DRILLS = 2

/** Keep the shared totals card at the same height when switching player tabs. */
internal val PlayerTabTopInset = 16.dp

/** Font scale threshold where CourtsideTabs switches to VolleyaPillTabs(menuWhenNarrow = true). */
private const val ACCESSIBILITY_FONT_SCALE = 1.4f

/**
 * The overview uses the same membership and recency rules as Matches and Drills.
 * Mirrors iOS `PlayerActivity`.
 */
internal data class PlayerActivity(
    val matches: List<MatchListItem>,
    val sessions: List<DrillSessionLog>,
)

internal fun playerActivity(
    playerId: String,
    list: MatchList,
    logs: List<DrillSessionLog>,
): PlayerActivity = PlayerActivity(
    matches = list.forPlayer(playerId).sortedByDescending { it.sortAtEpochMs },
    sessions = filterDrillLogs(logs, playerId).sortedByDescending { it.completedAtEpochMs },
)

/**
 * Whether the player this page is for has gone: deleted here (the shared
 * delete drops them from the list once the server has), or on another device
 * and dropped by a refresh. [wasPresent] is whether the page has seen them; a
 * page restored before the players have loaded waits for the first refresh to
 * settle ([loaded]) before it concludes they are not coming.
 */
internal fun playerPageGone(present: Boolean, wasPresent: Boolean, loaded: Boolean): Boolean =
    !present && (wasPresent || loaded)

/**
 * One player's page: player switcher header, then Matches (default), Profile
 * (totals, latest match, recent drills, access), and Drills.
 *
 * Mirrors iosApp's PlayerView.swift.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    playerId: String,
    vm: PlayersViewModel,
    clipListVm: ClipListViewModel,
    shares: SharesRepository,
    media: MediaRepository,
    drillProgress: DrillProgressRepository,
    onBack: () -> Unit,
    /** Another player picked in the title's menu: their page replaces this one. */
    onSwitchPlayer: (playerId: String) -> Unit,
    /** The player has left the list: see [playerPageGone]. */
    onGone: () -> Unit,
    onOpenMatch: (MatchListItem) -> Unit,
    onAnalyze: (entryId: String) -> Unit,
    onMarkCourt: (entryId: String) -> Unit,
    onRemoveFromPhone: (entryId: String) -> Unit,
    onNewMatch: () -> Unit,
    onRecord: () -> Unit,
    onImport: () -> Unit,
    /** AuthGate's one root host: see RootAnnouncementsHost. */
    snackbarHostState: SnackbarHostState,
    /** Any sheet or dialog over the page: see AuthGate's finished-run watcher. */
    onOverlayChange: (Boolean) -> Unit,
    /** Incremented when a video is imported/recorded for this player so the
     *  page switches to its Matches tab with the new row visible. */
    showMatchesTrigger: Int = 0,
    accessVm: PlayerAccessViewModel? = null,
    currentUserId: String? = null,
    /** Section-aware match launcher used by quick-jump pills on player match history. */
    onOpenMatchSection: (MatchListItem, MatchPageSection?) -> Unit = { item, _ -> onOpenMatch(item) },
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val listState by clipListVm.state.collectAsStateWithLifecycle()
    val drillLogs by drillProgress.logs.collectAsStateWithLifecycle()
    val accessUi = accessVm?.state?.collectAsStateWithLifecycle()?.value
    val playerAccessState = accessUi?.accessByPlayerId?.get(playerId)
    val accessBusy = accessUi?.busyPlayerId == playerId
    val player = state.players.firstOrNull { it.id == playerId }
    // The player as last seen, so a page closing after a delete keeps its
    // name on screen while it animates away rather than going blank.
    var lastPlayer by remember { mutableStateOf<Player?>(null) }
    LaunchedEffect(player) { if (player != null) lastPlayer = player }
    val shown = player ?: lastPlayer

    // Closed only while in front: a page still drawn under a push (or a pop)
    // must not pop whatever is above it. Keyed on the lifecycle too, so a
    // player who went while the page was covered closes it once it is back.
    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value
        .isAtLeast(Lifecycle.State.RESUMED)
    val gone = playerPageGone(present = player != null, wasPresent = lastPlayer != null, loaded = state.loaded)
    LaunchedEffect(gone, resumed) { if (gone && resumed) onGone() }

    // Remembered against the list: it is rebuilt on each analysis progress tick.
    val summary = remember(listState.matchList, playerId) { playerSummary(listState.matchList, playerId) }
    val phoneOnlyMatchCount = remember(listState.matchList, playerId) {
        listState.matchList.forPlayer(playerId).count { it.where == MatchWhere.PHONE }
    }

    var tab by rememberSaveable { mutableIntStateOf(TAB_MATCHES) }
    // Hoisted so the Add button can read it, and so it keeps its scroll
    // across a trip to Profile and back.
    val matchesListState = rememberLazyListState()
    var handledMatchesTrigger by rememberSaveable { mutableIntStateOf(showMatchesTrigger) }
    LaunchedEffect(showMatchesTrigger) {
        if (showMatchesTrigger > 0 && showMatchesTrigger != handledMatchesTrigger) {
            handledMatchesTrigger = showMatchesTrigger
            tab = TAB_MATCHES
            matchesListState.scrollToItem(0)
        }
    }
    // The Matches tab leaves composition on a trip to Profile; this keeps the
    // list's own saved state (its filter and sort) for when it comes back.
    val tabStates = rememberSaveableStateHolder()

    // Every flag saved, so a recreation brings back whichever was open.
    var switcherOpen by rememberSaveable { mutableStateOf(false) }
    var overflowOpen by rememberSaveable { mutableStateOf(false) }
    var renameOpen by rememberSaveable { mutableStateOf(false) }
    var handOpen by rememberSaveable { mutableStateOf(false) }
    var deleteOpen by rememberSaveable { mutableStateOf(false) }
    var addSheetOpen by rememberSaveable { mutableStateOf(false) }
    var inviteSheetOpen by rememberSaveable { mutableStateOf(false) }
    var listOverlayOpen by remember { mutableStateOf(false) }
    // The rename's save, as PlayersScreen holds the add's: in flight, or failed
    // with this sentence, and the wait cancelled when the dialog closes.
    var renameSaving by remember { mutableStateOf(false) }
    var renameError by remember { mutableStateOf<String?>(null) }
    var renameWait by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    val overlayOpen = renameOpen || handOpen || deleteOpen || addSheetOpen || inviteSheetOpen || listOverlayOpen
    LaunchedEffect(overlayOpen) { onOverlayChange(overlayOpen) }
    // Leaving the screen takes its overlays with it, whatever was last said.
    DisposableEffect(Unit) { onDispose { onOverlayChange(false) } }

    // A failed hand change or delete. Taken off the view model before it is
    // posted, so the Players screen does not say it again after Back.
    LaunchedEffect(state.errorMessage) {
        val err = state.errorMessage ?: return@LaunchedEffect
        vm.errorShown()
        scope.launch { snackbarHostState.showSnackbar(err) }
    }

    LaunchedEffect(accessUi?.errorMessage) {
        val err = accessUi?.errorMessage ?: return@LaunchedEffect
        accessVm.dismissError()
        scope.launch { snackbarHostState.showSnackbar(err) }
    }

    val largeTabs = LocalDensity.current.fontScale >= ACCESSIBILITY_FONT_SCALE

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        // The bar takes the status bar itself; the Add button, the snackbar and
        // the list take the bottom inset, as on All matches.
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom),
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    // First in the bar so it keeps its place as each screen's own
                    // actions come and go.
                    BackgroundWorkAction()
                    if (player != null) {
                        Box {
                            IconButton(onClick = { overflowOpen = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = PlayersCopy.PLAYER_OPTIONS)
                            }
                            DropdownMenu(
                                expanded = overflowOpen,
                                onDismissRequest = { overflowOpen = false },
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                DropdownMenuItem(
                                    text = { Text(PlayersCopy.MENU_RENAME) },
                                    onClick = { overflowOpen = false; renameOpen = true },
                                )
                                DropdownMenuItem(
                                    text = { Text(PlayersCopy.MENU_PLAYING_HAND) },
                                    onClick = { overflowOpen = false; handOpen = true },
                                )
                                DropdownMenuItem(
                                    text = { Text(PlayersCopy.MENU_DELETE) },
                                    onClick = { overflowOpen = false; deleteOpen = true },
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        },
        floatingActionButton = {
            if (player != null && tab != TAB_DRILLS) {
                // Labelled on Profile, which does not scroll far; on Matches it
                // folds to "+" once the list is scrolled, as on Players.
                val expanded by remember {
                    derivedStateOf { tab == TAB_PROFILE || addButtonExpanded(matchesListState.firstVisibleItemIndex) }
                }
                AddMatchButton(
                    expanded = expanded,
                    onClick = { addSheetOpen = true },
                    modifier = Modifier.windowInsetsPadding(HorizontalSafeDrawing),
                )
            }
        },
        // The shape set here, not left to the theme's extraSmall (8dp): the
        // iOS toast is VolleyaRadius.medium, and the two are one message.
        snackbarHost = {
            SnackbarHost(snackbarHostState, Modifier.windowInsetsPadding(HorizontalSafeDrawing)) { data ->
                Snackbar(data, shape = RoundedCornerShape(VolleyaRadius.medium))
            }
        },
    ) { padding ->
        // Both tabs scroll clear of the Add button: `padding` is the gesture
        // inset alone, so the button's own footprint goes on top of it.
        val bottom = padding.calculateBottomPadding() + ADD_BUTTON_CLEARANCE
        val p = shown ?: return@Scaffold
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .windowInsetsPadding(HorizontalSafeDrawing),
        ) {
            PlayerTitleRow(
                current = p,
                players = state.players,
                open = switcherOpen,
                onOpen = { switcherOpen = it },
                onPick = { picked ->
                    switcherOpen = false
                    if (picked.id != p.id) onSwitchPlayer(picked.id)
                },
                modifier = Modifier
                    .courtsideContentWidth()
                    .padding(horizontal = MatchPageGutter),
            )
            val tabLabels = listOf(PlayersCopy.TAB_MATCHES, PlayersCopy.TAB_PROFILE, PlayersCopy.TAB_DRILLS)
            val tabIcons = listOf(VolleyaIcons.Stack, VolleyaIcons.PersonCircle, VolleyaIcons.Badminton)
            if (largeTabs) {
                VolleyaPillTabs(
                    labels = tabLabels,
                    selectedIndex = tab,
                    onSelect = { tab = it },
                    modifier = Modifier
                        .courtsideContentWidth()
                        .padding(start = MatchPageGutter, end = MatchPageGutter, top = 8.dp),
                    groupLabel = PlayersCopy.PAGE_SECTIONS,
                    menuWhenNarrow = true,
                )
            } else {
                CourtsideTabs(
                    labels = tabLabels,
                    icons = tabIcons,
                    selected = tab,
                    title = PlayersCopy.PAGE_SECTIONS,
                    onSelect = { tab = it },
                    modifier = Modifier
                        .courtsideContentWidth()
                        .padding(start = MatchPageGutter, end = MatchPageGutter, top = 8.dp),
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    TAB_PROFILE -> ProfileTab(
                        player = p,
                        summary = summary,
                        matchList = listState.matchList,
                        drillLogs = drillLogs,
                        onOpenMatches = { tab = TAB_MATCHES },
                        onOpenDrills = { tab = TAB_DRILLS },
                        onOpenMatch = { onOpenMatchSection(it, null) },
                        bottom = bottom,
                        accessState = playerAccessState,
                        showAccessCard = accessVm != null,
                        accessBusy = accessBusy,
                        onOpenInvite = {
                            val vmAccess = accessVm ?: return@ProfileTab
                            if (playerAccessState?.status == PlayerAccessStatus.PENDING &&
                                !playerAccessState.pendingCode.isNullOrBlank()
                            ) {
                                inviteSheetOpen = true
                            } else {
                                inviteSheetOpen = true
                                scope.launch {
                                    if (!vmAccess.openInvite(playerId)) {
                                        inviteSheetOpen = false
                                    }
                                }
                            }
                        },
                        onCancelInvite = {
                            val vmAccess = accessVm ?: return@ProfileTab
                            scope.launch { vmAccess.revokeInvite(playerId) }
                        },
                        onRemoveAccess = {
                            val vmAccess = accessVm ?: return@ProfileTab
                            scope.launch { vmAccess.unlinkPlayer(playerId) }
                        },
                    )
                    TAB_DRILLS -> tabStates.SaveableStateProvider(TAB_DRILLS) {
                        PlayerDrillsTab(
                            playerId = playerId,
                            racketArm = p.racketArm,
                            drillProgress = drillProgress,
                            bottomPadding = padding.calculateBottomPadding() + 24.dp,
                            currentUserId = currentUserId,
                            otherPartyLabel = p.name,
                            isCoach = true,
                            onSyncDrills = clipListVm::syncDrills,
                        )
                    }
                    else -> tabStates.SaveableStateProvider(TAB_MATCHES) {
                        MatchesTab(
                            playerId = playerId,
                            clipListVm = clipListVm,
                            shares = shares,
                            media = media,
                            listState = matchesListState,
                            onOpenMatch = onOpenMatch,
                            onOpenMatchSection = onOpenMatchSection,
                            onAnalyze = onAnalyze,
                            onMarkCourt = onMarkCourt,
                            onRemoveFromPhone = onRemoveFromPhone,
                            onAddPlayer = vm::create,
                            onOverlayChange = { listOverlayOpen = it },
                            bottom = PaddingValues(bottom = bottom),
                        )
                    }
                }
            }
        }
    }

    // The dialogs act on the player as the list has them now; each closes
    // with the page if the player goes (player null).
    if (addSheetOpen && player != null) {
        AddMatchSheet(
            onNewMatch = { addSheetOpen = false; onNewMatch() },
            onRecord = { addSheetOpen = false; onRecord() },
            onImport = { addSheetOpen = false; onImport() },
            onDismiss = { addSheetOpen = false },
        )
    }

    if (renameOpen && player != null) {
        fun close() {
            renameWait?.cancel()
            renameWait = null
            renameOpen = false
            renameSaving = false
            renameError = null
        }
        PlayerNameDialog(
            title = PlayersCopy.RENAME_DIALOG_TITLE,
            initialName = player.name,
            initialArm = player.racketArm,
            showArm = false,
            onDismiss = ::close,
            onSave = { name, _ ->
                renameSaving = true
                renameError = null
                renameWait = scope.launch {
                    // A failure stays in the dialog with the name typed, as
                    // the add dialog's does.
                    when (val problem = vm.rename(player.id, name)) {
                        null -> close()
                        else -> {
                            renameSaving = false
                            renameError = problem
                        }
                    }
                }
            },
            error = renameError,
            saving = renameSaving,
        )
    }

    if (handOpen && player != null) {
        PlayingHandDialog(
            initialArm = player.racketArm,
            onDismiss = { handOpen = false },
            // Nothing typed to lose, so it closes at once; a failure is said
            // on the snackbar.
            onSave = { arm -> handOpen = false; vm.setRacketArm(player.id, arm) },
        )
    }

    if (deleteOpen && player != null) {
        ConfirmDialog(
            title = PlayersCopy.deleteTitle(player.name),
            // Counted from the list the Matches tab shows, so the dialog says
            // exactly what the coach has just been looking at.
            message = PlayersCopy.deleteBody(summary.matchCount),
            confirmLabel = PlayersCopy.DELETE_CONFIRM,
            // The page closes once the player leaves the list (onGone), which
            // the shared delete does only when the server has deleted them.
            onConfirm = { deleteOpen = false; vm.delete(player) },
            onDismiss = { deleteOpen = false },
        )
    }

    if (inviteSheetOpen && player != null && accessVm != null) {
        PlayerInviteSheet(
            playerName = player.name,
            code = playerAccessState?.pendingCode,
            expiresAt = playerAccessState?.pendingExpiresAt,
            phoneOnlyMatchCount = phoneOnlyMatchCount,
            loading = accessBusy,
            onCopyCode = {
                scope.launch { snackbarHostState.showSnackbar(PlayerInviteCopy.CODE_COPIED) }
            },
            onGenerateNewCode = {
                scope.launch { accessVm.createInvite(player.id) }
            },
            onCancelInvite = {
                scope.launch {
                    if (accessVm.revokeInvite(player.id).isSuccess) {
                        inviteSheetOpen = false
                    }
                }
            },
            onDismiss = { inviteSheetOpen = false },
        )
    }
}

/**
 * Large player switcher header directly beneath the back bar: 50dp Courtside
 * avatar + 22sp Archivo wordmark name (titleMedium at accessibility scale) +
 * chevron opening a menu of every player. Mirrors iOS `TitleRow`.
 */
@Composable
private fun PlayerTitleRow(
    current: Player,
    players: List<Player>,
    open: Boolean,
    onOpen: (Boolean) -> Unit,
    onPick: (Player) -> Unit,
    modifier: Modifier = Modifier,
) {
    val largeFont = LocalDensity.current.fontScale >= ACCESSIBILITY_FONT_SCALE
    val nameStyle = if (largeFont) {
        MaterialTheme.typography.titleMedium
    } else {
        VolleyaTypeExtras.wordmark.copy(
            fontSize = 22.sp,
            lineHeight = (22f * VolleyaScale.wordmark.lineHeightMultiple).sp,
            letterSpacing = (22f * VolleyaScale.wordmark.trackingEm).sp,
        )
    }
    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(VolleyaRadius.small))
                .clickable(role = Role.DropdownList, onClickLabel = PlayersCopy.SWITCH_PLAYER) { onOpen(true) }
                .semantics(mergeDescendants = true) {
                    heading()
                    contentDescription = current.name
                    stateDescription = if (open) PlayersCopy.MENU_EXPANDED else PlayersCopy.MENU_COLLAPSED
                    if (open) collapse { onOpen(false); true } else expand { onOpen(true); true }
                }
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(VolleyaSpacing.contentGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!largeFont) {
                CourtsideAvatar(player = current, size = 50.dp)
            }
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = current.name.replace("-", "-\u200B"),
                    style = nameStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (largeFont) 4 else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    imageVector = VolleyaIcons.ChevronDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { onOpen(false) },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            players.forEach { player ->
                DropdownMenuItem(
                    text = { Text(player.name) },
                    leadingIcon = { CourtsideAvatar(player = player, size = 28.dp) },
                    trailingIcon = if (player.id == current.id) {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else {
                        null
                    },
                    onClick = { onPick(player) },
                )
            }
        }
    }
}

/**
 * The Profile tab shows [PlayerOverview] and the coach-player invite access card.
 */
@Composable
private fun ProfileTab(
    player: Player,
    summary: PlayerSummary,
    matchList: MatchList,
    drillLogs: List<DrillSessionLog>,
    onOpenMatches: () -> Unit,
    onOpenDrills: () -> Unit,
    onOpenMatch: (MatchListItem) -> Unit,
    bottom: Dp,
    accessState: PlayerAccessState? = null,
    showAccessCard: Boolean = false,
    accessBusy: Boolean = false,
    onOpenInvite: () -> Unit = {},
    onCancelInvite: () -> Unit = {},
    onRemoveAccess: () -> Unit = {},
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        Column(
            modifier = Modifier
                .courtsideContentWidth()
                .padding(start = MatchPageGutter, end = MatchPageGutter, top = PlayerTabTopInset, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PlayerOverview(
                player = player,
                summary = summary,
                matchList = matchList,
                drillLogs = drillLogs,
                onOpenMatches = onOpenMatches,
                onOpenDrills = onOpenDrills,
                onOpenMatch = onOpenMatch,
            )
            if (showAccessCard) {
                Spacer(Modifier.height(4.dp))
                PlayerAccessCard(
                    playerName = player.name,
                    accessState = accessState,
                    busy = accessBusy,
                    onOpenInvite = onOpenInvite,
                    onCancelInvite = onCancelInvite,
                    onRemoveAccess = onRemoveAccess,
                )
            }
        }
    }
}

@Composable
private fun PlayerOverview(
    player: Player,
    summary: PlayerSummary,
    matchList: MatchList,
    drillLogs: List<DrillSessionLog>,
    onOpenMatches: () -> Unit,
    onOpenDrills: () -> Unit,
    onOpenMatch: (MatchListItem) -> Unit,
) {
    val activity = remember(player.id, matchList, drillLogs) {
        playerActivity(player.id, matchList, drillLogs)
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PlayerHistoryTotals(summary = summary)
        PlayersCopy.handLine(player.racketArm)?.let { hand ->
            Text(
                text = hand,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OverviewSectionHeading(
            label = "Latest match",
            accessibilityLabel = "View all matches",
            onClick = onOpenMatches,
        )
        val latest = activity.matches.firstOrNull()
        if (latest != null) {
            val detail = if (latest.noteCount > 0) {
                val noteWord = if (latest.noteCount == 1) "note" else "notes"
                "${latest.detail} · ${latest.noteCount} $noteWord"
            } else {
                latest.detail
            }
            PlayerActivityRow(
                icon = if (latest.where == null) VolleyaIcons.ListNumber else VolleyaIcons.PlayRect,
                tint = MaterialTheme.colorScheme.primary,
                title = latest.title,
                detail = detail,
                extra = latest.playersLine,
                onClick = { onOpenMatch(latest) },
            )
        } else {
            Text(
                text = "No matches yet",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OverviewSectionHeading(
            label = "Drills",
            accessibilityLabel = "View all drills",
            onClick = onOpenDrills,
        )
        if (activity.sessions.isEmpty()) {
            Text(
                text = "No drill sessions yet",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            activity.sessions.take(2).forEach { session ->
                val title = ExerciseCatalog.byIdOrNull(session.exerciseId)?.title ?: session.exerciseId
                val date = formatDate(Instant.fromEpochMilliseconds(session.completedAtEpochMs))
                val duration = formatClockSeconds(session.durationSeconds)
                PlayerActivityRow(
                    icon = VolleyaIcons.Badminton,
                    tint = VolleyaTheme.extended.violet,
                    title = title,
                    detail = "$date · ${session.setsCompleted}/${session.setsTarget} sets · $duration",
                    extra = session.note.takeIf { it.isNotBlank() },
                    onClick = onOpenDrills,
                )
            }
        }
    }
}

@Composable
private fun OverviewSectionHeading(
    label: String,
    accessibilityLabel: String,
    onClick: () -> Unit,
) {
    val stackHeading = LocalDensity.current.fontScale >= LARGE_FONT_SCALE
    val titleStyle = VolleyaTypeExtras.sectionTitle
    val baseModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .clip(RoundedCornerShape(VolleyaRadius.extraSmall))
        .clickable(role = Role.Button, onClick = onClick)
        .semantics(mergeDescendants = true) { contentDescription = accessibilityLabel }

    if (stackHeading) {
        Column(
            modifier = baseModifier.padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(VolleyaSpacing.textGap),
        ) {
            Text(
                text = label,
                style = titleStyle,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "View all",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Icon(
                    imageVector = VolleyaIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    } else {
        Row(
            modifier = baseModifier,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = titleStyle,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "View all",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
                Icon(
                    imageVector = VolleyaIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun PlayerActivityRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    detail: String,
    extra: String?,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(VolleyaRadius.medium)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant, shape)
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = DrawerList.rowPaddingH, vertical = DrawerList.rowPaddingV),
        horizontalArrangement = Arrangement.spacedBy(VolleyaSpacing.contentGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(tint.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(VolleyaSpacing.textGap),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (extra != null) {
                Text(
                    text = extra,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = VolleyaIcons.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
        )
    }
}

/**
 * Shared 3-column totals strip shown at the top of a player's Matches tab and
 * Profile tab: Matches (lime), Clips (violet), and Points played (onSurface).
 * Stacks vertically with horizontal dividers at accessibility font scales.
 * Mirrors iOS `PlayerHistoryTotals`.
 */
@Composable
internal fun PlayerHistoryTotals(
    summary: PlayerSummary,
    modifier: Modifier = Modifier,
) {
    val fontScale = LocalDensity.current.fontScale
    val shape = RoundedCornerShape(20.dp)
    val matchLabel = if (summary.matchCount == 1) "Match" else "Matches"
    val clipLabel = if (summary.clipCount == 1) "Clip" else "Clips"

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val stacked = fontScale >= 1.3f || maxWidth < 320.dp
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant, shape)
                .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f), shape)
                .padding(vertical = 16.dp, horizontal = if (stacked) 16.dp else 0.dp),
        ) {
            if (stacked) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StackedTotalRow(summary.matchCount.toString(), matchLabel, MaterialTheme.colorScheme.primary)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    StackedTotalRow(summary.clipCount.toString(), clipLabel, VolleyaTheme.extended.violet)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    StackedTotalRow(summary.scoredPointsText, "Points played", MaterialTheme.colorScheme.onSurface)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TotalColumn(
                        value = summary.matchCount.toString(),
                        title = matchLabel,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    VerticalDivider(
                        modifier = Modifier.height(36.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    TotalColumn(
                        value = summary.clipCount.toString(),
                        title = clipLabel,
                        tint = VolleyaTheme.extended.violet,
                        modifier = Modifier.weight(1f),
                    )
                    VerticalDivider(
                        modifier = Modifier.height(36.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    TotalColumn(
                        value = summary.scoredPointsText,
                        title = "Points played",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun TotalColumn(
    value: String,
    title: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val isNumeric = value.firstOrNull()?.isDigit() == true
    val valueStyle = if (isNumeric) VolleyaTypeExtras.wordmark else MaterialTheme.typography.titleLarge
    Column(
        modifier = modifier
            .padding(horizontal = 5.dp)
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(VolleyaSpacing.textGap),
    ) {
        Box(
            modifier = Modifier.heightIn(min = 27.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = value,
                style = valueStyle,
                color = tint,
                textAlign = TextAlign.Center,
                maxLines = if (isNumeric) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun StackedTotalRow(
    value: String,
    title: String,
    tint: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = tint,
        )
    }
}

/** Give the name the full row at large sizes, including on a linked player's own profile. */
@Composable
internal fun PlayerProfileHeader(name: String, hand: String?) {
    val large = LocalDensity.current.fontScale >= LARGE_FONT_SCALE
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (!large) {
            PlayerAvatar(name, PlayerAvatarProfileSize)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            // Android can treat a hyphenated surname as one unbreakable word.
            // Offer a line break after the hyphen in the displayed name only.
            Text(
                name.replace("-", "-\u200B"),
                style = if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (hand != null) {
                Text(
                    hand,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Shared by coach and linked-player profiles. Keep the two counts side by side. */
@Composable
internal fun PlayerMatchTiles(summary: PlayerSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val tile = Modifier.weight(1f).fillMaxHeight()
            VolleyaStatTile(
                value = summary.matchCount.toString(), unit = "", label = PlayersCopy.TILE_MATCHES,
                modifier = tile, compact = true, labelMaxLines = 2,
            )
            VolleyaStatTile(
                value = lastMatchTile(summary), unit = "", label = PlayersCopy.TILE_LAST_MATCH,
                modifier = tile, compact = true, labelMaxLines = 2,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val tile = Modifier.weight(1f).fillMaxHeight()
            VolleyaStatTile(
                value = summary.scoredPointsText, unit = "", label = PlayersCopy.TILE_POINTS,
                modifier = tile, compact = true, labelMaxLines = 2,
            )
            VolleyaStatTile(
                value = summary.clipCount.toString(), unit = "", label = PlayersCopy.TILE_CLIPS,
                modifier = tile, compact = true, labelMaxLines = 2,
            )
        }
    }
}

/** Matches: the match list, this player's rows only. */
@Composable
private fun MatchesTab(
    playerId: String,
    clipListVm: ClipListViewModel,
    shares: SharesRepository,
    media: MediaRepository,
    listState: LazyListState,
    onOpenMatch: (MatchListItem) -> Unit,
    onOpenMatchSection: (MatchListItem, MatchPageSection?) -> Unit,
    onAnalyze: (entryId: String) -> Unit,
    onMarkCourt: (entryId: String) -> Unit,
    onRemoveFromPhone: (entryId: String) -> Unit,
    onAddPlayer: AddPlayer,
    onOverlayChange: (Boolean) -> Unit,
    bottom: PaddingValues,
) {
    // The list reports its own sheets and dialogs but not its leaving, and a
    // trip to Profile takes it out of composition.
    DisposableEffect(Unit) { onDispose { onOverlayChange(false) } }
    ClipListScreen(
        vm = clipListVm, shares = shares, media = media,
        onOpenMatch = onOpenMatch,
        onOpenMatchSection = onOpenMatchSection,
        onAnalyze = onAnalyze,
        onMarkCourt = onMarkCourt,
        onRemoveFromPhone = onRemoveFromPhone,
        onAddPlayer = onAddPlayer,
        listState = listState,
        onOverlayChange = onOverlayChange,
        contentPadding = bottom,
        playerId = playerId,
    )
}
