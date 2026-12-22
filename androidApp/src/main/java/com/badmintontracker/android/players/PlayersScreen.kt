package com.badmintontracker.android.players

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.badmintontracker.android.cliplist.ClipListViewModel
import com.badmintontracker.android.cliplist.DrawerList
import com.badmintontracker.android.cliplist.DrawerRowContainer
import com.badmintontracker.android.home.AddMatchSheet
import com.badmintontracker.android.home.HorizontalSafeDrawing
import com.badmintontracker.android.invites.PlayerAccessViewModel
import com.badmintontracker.android.localanalysis.BackgroundWorkAction
import com.badmintontracker.android.ui.components.CourtsideAvatar
import com.badmintontracker.android.ui.components.LARGE_FONT_SCALE
import com.badmintontracker.android.ui.components.VolleyaButton
import com.badmintontracker.android.ui.components.VolleyaButtonVariant
import com.badmintontracker.android.ui.components.VolleyaEmptyState
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaScale
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.android.ui.theme.VolleyaTypeExtras
import com.badmintontracker.shared.home.HomeCopy
import com.badmintontracker.shared.invites.LinkedPlayerProfile
import com.badmintontracker.shared.invites.PlayerAccessStatus
import com.badmintontracker.shared.invites.PlayerInviteCopy
import com.badmintontracker.shared.matchpage.MatchPageCopy
import com.badmintontracker.shared.players.Player
import com.badmintontracker.shared.players.PlayerSummary
import com.badmintontracker.shared.players.PlayersCopy
import com.badmintontracker.shared.players.playerRowDetail
import com.badmintontracker.shared.players.playerSummaries
import com.badmintontracker.shared.scoring.MAX_PLAYER_NAME
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Filters the coach roster by case-insensitive substring match against [query]. */
internal fun filterPlayers(players: List<Player>, query: String): List<Player> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return players
    return players.filter { it.name.contains(trimmed, ignoreCase = true) }
}

/**
 * The root screen: Courtside roster header with search & "+ Add player", one
 * row per player, and a sticky bottom bar for All matches and Add match.
 * Every other route pushes over the whole of it.
 *
 * Mirrors iosApp's PlayersScreen.swift.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayersScreen(
    vm: PlayersViewModel,
    clipListVm: ClipListViewModel,
    /** Any sheet or dialog over the screen: see AuthGate's finished-run watcher. */
    onOverlayChange: (Boolean) -> Unit,
    onOpenPlayer: (playerId: String) -> Unit,
    onAllMatches: () -> Unit,
    onSettings: () -> Unit,
    onNewMatch: () -> Unit,
    onRecord: () -> Unit,
    onImport: () -> Unit,
    /** AuthGate's one root host: see RootAnnouncementsHost. */
    snackbarHostState: SnackbarHostState,
    accessVm: PlayerAccessViewModel? = null,
    onOpenLinkedProfile: (playerId: String) -> Unit = {},
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val listState by clipListVm.state.collectAsStateWithLifecycle()
    val accessState = accessVm?.state?.collectAsStateWithLifecycle()?.value
    val accessByPlayerId = accessState?.accessByPlayerId.orEmpty()
    val linkedProfiles = accessState?.linkedProfiles.orEmpty()
    val matchList = listState.matchList
    // Saved across configuration changes.
    var addSheetOpen by rememberSaveable { mutableStateOf(false) }
    var addPlayerOpen by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var playerSearch by rememberSaveable { mutableStateOf("") }
    // The add dialog's save: in flight, or failed with this sentence. Not
    // saved: a recreation mid-save drops the wait, not the insert (see
    // PlayersViewModel.create), and the dialog comes back ready to save.
    var addSaving by remember { mutableStateOf(false) }
    var addError by remember { mutableStateOf<String?>(null) }
    // The wait on that save, cancelled when the dialog closes so a late answer
    // cannot land on a dialog opened afterwards. Only the wait: the insert
    // itself runs on the view model's scope.
    var addWait by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val lazyState = rememberLazyListState()

    // Remembered against the list and the players, not worked out per row on
    // every frame: the match list is rebuilt on each analysis progress tick.
    val details = remember(matchList, state.players) {
        val summaries = playerSummaries(matchList)
        state.players.associate { it.id to playerRowDetail(summaries[it.id] ?: PlayerSummary.EMPTY) }
    }
    val trimmedQuery = playerSearch.trim()
    val visiblePlayers = remember(state.players, trimmedQuery) {
        filterPlayers(state.players, trimmedQuery)
    }

    LaunchedEffect(addSheetOpen, addPlayerOpen) { onOverlayChange(addSheetOpen || addPlayerOpen) }
    // Leaving the screen takes its overlays with it, whatever was last said.
    DisposableEffect(Unit) { onDispose { onOverlayChange(false) } }

    BackHandler(enabled = searching) {
        searching = false
        playerSearch = ""
        focusManager.clearFocus()
    }

    LaunchedEffect(state.errorMessage) {
        val err = state.errorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(err)
        vm.errorShown()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        // Bottom insets are consumed by RosterActions (or IME/nav bar while searching).
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom),
        bottomBar = {
            if (!searching || state.players.isEmpty()) {
                RosterActions(
                    onAllMatches = onAllMatches,
                    onAddMatch = { addSheetOpen = true },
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
        Column(
            Modifier
                .fillMaxSize()
                .padding(bottom = padding.calculateBottomPadding())
                .windowInsetsPadding(HorizontalSafeDrawing),
        ) {
            RosterHeader(
                playerCount = state.players.size,
                searching = searching,
                query = playerSearch,
                onToggleSearch = {
                    searching = !searching
                    if (!searching) {
                        playerSearch = ""
                        focusManager.clearFocus()
                    }
                },
                onQueryChange = { playerSearch = it },
                onClearQuery = { playerSearch = "" },
                onSubmitSearch = { focusManager.clearFocus() },
                onAddPlayer = { addPlayerOpen = true },
                onSettings = onSettings,
            )
            // weight(1f), not fillMaxSize: measured alongside the header,
            // fillMaxSize would claim the header's height too.
            PullToRefreshBox(
                isRefreshing = state.isRefreshing && (state.loaded || state.players.isNotEmpty()),
                onRefresh = {
                    vm.refresh()
                    clipListVm.refresh()
                    accessVm?.refreshAccessStates()
                    accessVm?.refreshLinkedProfiles()
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                if (state.players.isEmpty()) {
                    if (!state.loaded) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    } else if (state.showsNoPlayers) {
                        NoPlayers(
                            loadFailed = state.loadFailed,
                            onRetry = vm::refresh,
                            onAddPlayer = { addPlayerOpen = true },
                            linkedProfile = linkedProfiles.firstOrNull(),
                            linkedProfileCount = linkedProfiles.size,
                            onOpenLinkedProfile = onOpenLinkedProfile,
                            bottom = 16.dp,
                        )
                    }
                } else {
                    LazyColumn(
                        state = lazyState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            top = DrawerList.listTopInset,
                            bottom = 16.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(DrawerList.rowGap),
                    ) {
                        if (trimmedQuery.isEmpty()) {
                            linkedProfiles.firstOrNull()?.let { linked ->
                                item(key = "my-linked-profile") {
                                    MyLinkedProfileCard(
                                        profile = linked,
                                        profileCount = linkedProfiles.size,
                                        onClick = { onOpenLinkedProfile(linked.playerId) },
                                    )
                                }
                            }
                        }
                        if (visiblePlayers.isEmpty()) {
                            item(key = "search-empty") {
                                VolleyaEmptyState(
                                    icon = VolleyaIcons.Search,
                                    title = "No players found",
                                    body = "Check the spelling or add a player to your roster.",
                                    action = {
                                        VolleyaButton(
                                            text = PlayersCopy.ADD_PLAYER,
                                            onClick = {
                                                focusManager.clearFocus()
                                                addPlayerOpen = true
                                            },
                                            compact = true,
                                        )
                                    },
                                    modifier = Modifier.courtsideContentWidth().padding(top = 16.dp),
                                )
                            }
                        }
                        items(visiblePlayers, key = { it.id }) { player ->
                            PlayerRow(
                                player = player,
                                detail = details[player.id].orEmpty(),
                                accessStatus = accessByPlayerId[player.id]?.status,
                                onClick = { onOpenPlayer(player.id) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (addSheetOpen) {
        AddMatchSheet(
            onNewMatch = { addSheetOpen = false; onNewMatch() },
            onRecord = { addSheetOpen = false; onRecord() },
            onImport = { addSheetOpen = false; onImport() },
            onDismiss = { addSheetOpen = false },
        )
    }

    if (addPlayerOpen) {
        fun close() {
            addWait?.cancel()
            addWait = null
            addPlayerOpen = false
            addSaving = false
            addError = null
        }
        PlayerNameDialog(
            title = PlayersCopy.ADD_DIALOG_TITLE,
            initialName = trimmedQuery.take(MAX_PLAYER_NAME),
            initialArm = null,
            showArm = true,
            onDismiss = ::close,
            onSave = { name, arm ->
                addSaving = true
                addError = null
                addWait = scope.launch {
                    // The new row appears on its own through the repository's
                    // list; a failure stays in the dialog with the name typed.
                    when (val result = vm.create(name, arm)) {
                        is PlayerCreation.Created -> {
                            playerSearch = ""
                            searching = false
                            close()
                        }
                        is PlayerCreation.Failed -> {
                            addSaving = false
                            addError = result.message
                        }
                    }
                }
            },
            error = addError,
            saving = addSaving,
        )
    }
}

@Composable
private fun RosterHeader(
    playerCount: Int,
    searching: Boolean,
    query: String,
    onToggleSearch: () -> Unit,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSubmitSearch: () -> Unit,
    onAddPlayer: () -> Unit,
    onSettings: () -> Unit,
) {
    val density = LocalDensity.current
    val largeFont = density.fontScale >= LARGE_FONT_SCALE
    val hasPlayers = playerCount > 0

    Column(
        modifier = Modifier
            .courtsideContentWidth()
            .statusBarsPadding()
            .padding(top = 5.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Row 1: Volleya. wordmark + background work + search toggle + settings gear.
        val wordmarkSize = with(density) { 27.dp.toSp() }
        val wordmarkTracking = with(density) { (-1.1f).dp.toSp() }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = DrawerList.sideMargin, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    text = "Volleya",
                    style = VolleyaTypeExtras.wordmark.copy(
                        fontSize = wordmarkSize,
                        lineHeight = wordmarkSize * VolleyaScale.wordmark.lineHeightMultiple,
                        letterSpacing = wordmarkTracking,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.alignBy(FirstBaseline),
                )
                Box(
                    modifier = Modifier
                        .alignBy { it.measuredHeight }
                        .size(6.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                )
            }
            Spacer(Modifier.weight(1f))
            BackgroundWorkAction()
            if (hasPlayers || searching) {
                IconButton(onClick = onToggleSearch) {
                    Icon(
                        imageVector = if (searching) VolleyaIcons.Close else VolleyaIcons.Search,
                        contentDescription = if (searching) "Close search" else "Search players",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            IconButton(onClick = onSettings) {
                Icon(
                    imageVector = VolleyaIcons.Settings,
                    contentDescription = MatchPageCopy.SETTINGS,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        // Row 2: search bar OR "Players" title + count pill + "+ Add player" lime pill.
        if (searching && hasPlayers) {
            val searchFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { searchFocus.requestFocus() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DrawerList.sideMargin)
                    .heightIn(min = 46.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(15.dp))
                    .padding(start = 14.dp, end = if (query.isEmpty()) 14.dp else 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = VolleyaIcons.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Search players",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSubmitSearch() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(searchFocus),
                    )
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = onClearQuery) {
                        Icon(
                            imageVector = VolleyaIcons.Close,
                            contentDescription = "Clear search",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        } else {
            val titleSize = if (largeFont) 24f else 32f
            val titleStyle = VolleyaTypeExtras.wordmark.copy(
                fontSize = titleSize.sp,
                lineHeight = (titleSize * VolleyaScale.wordmark.lineHeightMultiple).sp,
                letterSpacing = (-0.9).sp,
            )
            val labelStyle = MaterialTheme.typography.labelMedium
            val measurer = rememberTextMeasurer()

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DrawerList.sideMargin),
            ) {
                val availablePx = constraints.maxWidth.toFloat()
                val showFullAddLabel = remember(availablePx, playerCount, titleStyle, labelStyle, density, largeFont) {
                    if (largeFont) {
                        false
                    } else {
                        val titleW = measurer.measure(PlayersCopy.SCREEN_TITLE, titleStyle, softWrap = false, maxLines = 1).size.width
                        val countW = measurer.measure(playerCount.toString(), labelStyle, softWrap = false, maxLines = 1).size.width +
                            with(density) { 18.dp.toPx() }
                        val addW = measurer.measure(PlayersCopy.ADD_PLAYER, labelStyle, softWrap = false, maxLines = 1).size.width +
                            with(density) { (14.dp * 2 + 16.dp + 6.dp).toPx() }
                        val gaps = with(density) { 20.dp.toPx() }
                        val safetyMargin = with(density) { 24.dp.toPx() }
                        titleW + countW + addW + gaps + safetyMargin <= availablePx
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = PlayersCopy.SCREEN_TITLE,
                            style = titleStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .semantics { heading() },
                        )
                        if (hasPlayers) {
                            Text(
                                text = playerCount.toString(),
                                style = labelStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f), CircleShape)
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                    if (hasPlayers) {
                        AddPlayerHeaderButton(
                            showLabel = showFullAddLabel,
                            onClick = onAddPlayer,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AddPlayerHeaderButton(
    showLabel: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = PlayersCopy.ADD_PLAYER },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 40.dp)
                .then(if (showLabel) Modifier else Modifier.width(48.dp))
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary, CircleShape)
                .padding(horizontal = if (showLabel) 14.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showLabel) {
                Icon(
                    imageVector = VolleyaIcons.Plus,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = PlayersCopy.ADD_PLAYER,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                    maxLines = 1,
                    softWrap = false,
                )
            } else {
                Icon(
                    imageVector = VolleyaIcons.PersonPlus,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun RosterActions(
    onAllMatches: () -> Unit,
    onAddMatch: () -> Unit,
) {
    val density = LocalDensity.current
    val largeFont = density.fontScale >= LARGE_FONT_SCALE
    val labelStyle = MaterialTheme.typography.titleMedium
    val measurer = rememberTextMeasurer()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .windowInsetsPadding(HorizontalSafeDrawing),
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        BoxWithConstraints(
            modifier = Modifier
                .courtsideContentWidth()
                .padding(horizontal = DrawerList.sideMargin, vertical = 12.dp),
        ) {
            val availablePx = constraints.maxWidth.toFloat()
            val gapPx = with(density) { 12.dp.toPx() }
            val slotPx = (availablePx - gapPx) / 2f
            val padPx = with(density) { (12.dp * 2).toPx() }
            val iconExtraPx = with(density) { (18.dp + 8.dp).toPx() }
            val widestTextPx = remember(labelStyle, density) {
                maxOf(
                    measurer.measure(PlayersCopy.ALL_MATCHES, labelStyle, softWrap = false, maxLines = 1).size.width,
                    measurer.measure(HomeCopy.ADD_MATCH, labelStyle, softWrap = false, maxLines = 1).size.width,
                ).toFloat()
            }
            val stacked = largeFont || (widestTextPx + padPx > slotPx)
            val showIcons = !stacked && (widestTextPx + padPx + iconExtraPx <= slotPx)

            if (stacked) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RosterActionCapsule(
                        text = PlayersCopy.ALL_MATCHES,
                        icon = null,
                        primary = false,
                        stacked = true,
                        onClick = onAllMatches,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    RosterActionCapsule(
                        text = HomeCopy.ADD_MATCH,
                        icon = null,
                        primary = true,
                        stacked = true,
                        onClick = onAddMatch,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RosterActionCapsule(
                        text = PlayersCopy.ALL_MATCHES,
                        icon = if (showIcons) VolleyaIcons.Stack else null,
                        primary = false,
                        stacked = false,
                        onClick = onAllMatches,
                        modifier = Modifier.weight(1f),
                    )
                    RosterActionCapsule(
                        text = HomeCopy.ADD_MATCH,
                        icon = if (showIcons) VolleyaIcons.Plus else null,
                        primary = true,
                        stacked = false,
                        onClick = onAddMatch,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun RosterActionCapsule(
    text: String,
    icon: ImageVector?,
    primary: Boolean,
    stacked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (primary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = modifier
            .heightIn(min = 50.dp)
            .clip(CircleShape)
            .background(bg, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = fg,
            textAlign = TextAlign.Center,
            maxLines = if (stacked) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * No players to list: the first-run invitation, or, when the load failed with
 * nothing cached, a retry, so a failed load never reads as "no players yet"
 * and invites a duplicate. All matches stays in the sticky bar below either
 * way, so a coach with history is never stranded.
 */
@Composable
private fun NoPlayers(
    loadFailed: Boolean,
    onRetry: () -> Unit,
    onAddPlayer: () -> Unit,
    linkedProfile: LinkedPlayerProfile?,
    linkedProfileCount: Int,
    onOpenLinkedProfile: (playerId: String) -> Unit,
    bottom: Dp,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = 16.dp, bottom = bottom),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (linkedProfile != null) {
            MyLinkedProfileCard(
                profile = linkedProfile,
                profileCount = linkedProfileCount,
                onClick = { onOpenLinkedProfile(linkedProfile.playerId) },
            )
            Spacer(Modifier.height(16.dp))
        }
        if (loadFailed) {
            VolleyaEmptyState(
                icon = VolleyaIcons.PersonStanding,
                title = PlayersCopy.LOAD_FAILED,
                body = PlayersCopy.LOAD_FAILED_BODY,
                action = {
                    VolleyaButton(
                        text = PlayersCopy.RETRY,
                        onClick = onRetry,
                        variant = VolleyaButtonVariant.Secondary,
                        compact = true,
                    )
                },
                modifier = Modifier.courtsideContentWidth(),
            )
        } else {
            VolleyaEmptyState(
                icon = VolleyaIcons.PersonStanding,
                title = PlayersCopy.EMPTY_TITLE,
                body = PlayersCopy.EMPTY_BODY,
                action = {
                    VolleyaButton(
                        text = PlayersCopy.ADD_PLAYER,
                        onClick = onAddPlayer,
                        leadingIcon = VolleyaIcons.Plus,
                        compact = true,
                    )
                },
                modifier = Modifier.courtsideContentWidth(),
            )
        }
    }
}

/** Dual-role coach card: opens this account's own linked player profile from another coach. */
@Composable
private fun MyLinkedProfileCard(
    profile: LinkedPlayerProfile,
    profileCount: Int,
    onClick: () -> Unit,
) {
    val largeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE
    DrawerRowContainer(
        shape = RoundedCornerShape(VolleyaRadius.medium),
        fill = MaterialTheme.colorScheme.surfaceVariant,
        borderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
    ) {
        RowLayout(onClick = onClick) {
            if (!largeFont) {
                PlayerAvatar(profile.name, PlayerAvatarRowSize)
                Spacer(Modifier.width(DrawerList.gap))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = PlayerInviteCopy.MY_PROFILE_SECTION,
                    style = MaterialTheme.typography.labelSmall,
                    color = VolleyaTheme.extended.accentDark,
                )
                Text(
                    text = profile.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = if (largeFont) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = if (profileCount > 1) {
                    "${PlayerInviteCopy.coachedBy(profile.coachEmail)} · +${profileCount - 1} more"
                } else {
                    PlayerInviteCopy.coachedBy(profile.coachEmail)
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (largeFont) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(DrawerList.gap))
            Icon(
                VolleyaIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/** One player: Courtside avatar, name, "12 matches · last Oct 28", optional access dot, and chevron. */
@Composable
private fun PlayerRow(
    player: Player,
    detail: String,
    accessStatus: PlayerAccessStatus?,
    onClick: () -> Unit,
) {
    val largeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE
    DrawerRowContainer(
        shape = RoundedCornerShape(VolleyaRadius.medium),
        fill = MaterialTheme.colorScheme.surfaceVariant,
        borderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
    ) {
        RowLayout(onClick = onClick) {
            if (!largeFont) {
                CourtsideAvatar(player = player, size = 44.dp)
                Spacer(Modifier.width(DrawerList.gap))
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(VolleyaSpacing.textGap),
            ) {
                Text(
                    text = player.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (largeFont) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = VolleyaTheme.extended.playerDetail,
                    maxLines = if (largeFont) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val statusDotColor = when (accessStatus) {
                PlayerAccessStatus.LINKED -> MaterialTheme.colorScheme.primary
                PlayerAccessStatus.PENDING -> VolleyaTheme.extended.warning
                PlayerAccessStatus.UNINVITED, null -> null
            }
            if (statusDotColor != null) {
                val badgeLabel = if (accessStatus == PlayerAccessStatus.LINKED) {
                    PlayerInviteCopy.ACCESS_BADGE_CONNECTED
                } else {
                    PlayerInviteCopy.ACCESS_BADGE_PENDING
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(statusDotColor, CircleShape)
                        .semantics { contentDescription = badgeLabel },
                )
            }
            Spacer(Modifier.width(DrawerList.gap))
            Icon(
                VolleyaIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun RowLayout(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = DrawerList.rowPaddingH, vertical = DrawerList.rowPaddingV),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
