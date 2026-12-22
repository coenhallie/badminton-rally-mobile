package com.badmintontracker.android.localanalysis

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.player.MetricKind
import com.badmintontracker.analysis.player.PoseMetrics
import com.badmintontracker.android.ui.components.VolleyaPillTabs
import com.badmintontracker.android.ui.components.VolleyaStatTile
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.components.courtsideWindowSize
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.shared.local.metricLabel
import com.badmintontracker.shared.local.metricText
import com.badmintontracker.shared.local.visibleKinds
import com.badmintontracker.shared.prefs.RacketArm

/** The page gutter the mock lays every card in. */
private val GUTTER = VolleyaSpacing.page

/** Tiles per page of the collapsed strip: two rows of two. */
private const val TILES_PER_PAGE = 4

private val RACKET_ARMS = listOf(RacketArm.LEFT to "Left arm", RacketArm.RIGHT to "Right arm", null to "Both")

/**
 * The per-frame measurements under the skeleton video, as stat tiles.
 *
 * Two layouts of the same tiles. Collapsed, they are pages of four, two rows
 * of two, swiped a page at a time, so the video, the tiles and the graph fit
 * a phone together and a coach watching one number sees it and the frame at
 * once. Expanded, they are the whole two-column grid, with the racket-arm
 * control, the caption that says once what every angle tile means, and the
 * file's own facts, none of which is read per frame. Either way every measurement is present and a
 * tap selects it for the graph and the overlay; absent is a dash so the
 * layout never jumps and a stale number is never left on screen.
 */
@Composable
fun MetricsStrip(
    metrics: PoseMetrics?,
    hasCourt: Boolean,
    racketArm: RacketArm?,
    onRacketArm: (RacketArm?) -> Unit,
    /**
     * [racketArm] is the shown player's profile hand, not a choice made here:
     * the arm control is not drawn, as it would offer to change what the
     * profile says.
     */
    racketArmFromProfile: Boolean,
    selected: MetricKind,
    onSelect: (MetricKind) -> Unit,
    expanded: Boolean,
    onExpanded: (Boolean) -> Unit,
    detail: String,
    modifier: Modifier = Modifier,
    side: CourtSide? = null,
) = MetricsStrip(
    metricsProvider = { metrics },
    side = side,
    hasCourt = hasCourt,
    racketArm = racketArm,
    onRacketArm = onRacketArm,
    racketArmFromProfile = racketArmFromProfile,
    selected = selected,
    onSelect = onSelect,
    expanded = expanded,
    onExpanded = onExpanded,
    detail = detail,
    modifier = modifier,
)

/**
 * Deferred overload that reads [metricsProvider] only inside each leaf stat
 * tile, so per-frame metric updates do not recompose the pager, dots, or header.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MetricsStrip(
    metricsProvider: () -> PoseMetrics?,
    hasCourt: Boolean,
    racketArm: RacketArm?,
    onRacketArm: (RacketArm?) -> Unit,
    racketArmFromProfile: Boolean,
    selected: MetricKind,
    onSelect: (MetricKind) -> Unit,
    expanded: Boolean,
    onExpanded: (Boolean) -> Unit,
    detail: String,
    modifier: Modifier = Modifier,
    side: CourtSide? = null,
) {
    val kinds = visibleKinds(hasCourt, racketArm, side)
    val fontScale = LocalDensity.current.fontScale
    val singleColumn = fontScale >= 1.5f
    val isTablet = courtsideWindowSize().width >= 600.dp

    if (!expanded) {
        val columns = if (singleColumn) 1 else 2
        val tilesPerPage = if (singleColumn) 2 else TILES_PER_PAGE
        val pages = kinds.chunked(tilesPerPage)
        val pagerState = rememberPagerState(pageCount = { pages.size })
        // Turn to the selected tile's page when something other than a tap on
        // it selected it - the racket-arm control hiding the chosen kind, or
        // a saved choice on opening - and leave the pager alone otherwise,
        // since a page that turns under a tap is a page that cannot be aimed at.
        LaunchedEffect(selected, kinds, tilesPerPage) {
            val index = kinds.indexOf(selected)
            if (index < 0) return@LaunchedEffect
            val page = index / tilesPerPage
            if (pagerState.currentPage != page) pagerState.animateScrollToPage(page)
        }
        Column(modifier = modifier.courtsideContentWidth()) {
            // Inside the gutter and clipped to it, not padded through
            // contentPadding: that would show the next page's edge beside the
            // current one, and the dots below already say there is more.
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth().padding(horizontal = GUTTER),
                pageSpacing = 8.dp,
                key = { page -> pages[page].first().name },
            ) { page ->
                TilePage(
                    kinds = pages[page],
                    columns = columns,
                    tilesPerPage = tilesPerPage,
                ) { kind, tileModifier ->
                    MetricTile(
                        kind = kind,
                        metricsProvider = metricsProvider,
                        racketArm = racketArm,
                        selected = kind == selected,
                        onSelect = onSelect,
                        modifier = tileModifier,
                    )
                }
            }
            // The dots say there is more, which the mock's single grid never
            // had to; the chevron opens the whole grid. One row for both, so
            // the strip costs the graph under it as little height as it can.
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = GUTTER),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.size(48.dp))
                Spacer(Modifier.weight(1f))
                if (pages.size > 1) PageDots(count = pages.size, current = pagerState.currentPage)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { onExpanded(true) }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Show all measurements")
                }
            }
        }
        return
    }

    val expandedColumns = when {
        singleColumn -> 1
        isTablet -> 3
        else -> 2
    }

    Column(modifier = modifier.courtsideContentWidth().padding(horizontal = GUTTER)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "All measurements",
                style = MaterialTheme.typography.bodySmall,
                color = VolleyaTheme.extended.textTertiary,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { onExpanded(false) }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Show one row of measurements")
            }
        }
        // Two to a row on phones (one column at >=1.5x font scale, three on
        // tablets). An incomplete last row gets empty partners so trailing
        // tiles keep the same width instead of stretching wider.
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = expandedColumns,
        ) {
            kinds.forEach { kind ->
                MetricTile(
                    kind = kind,
                    metricsProvider = metricsProvider,
                    racketArm = racketArm,
                    selected = kind == selected,
                    onSelect = onSelect,
                    modifier = Modifier.weight(1f),
                )
            }
            val remainder = kinds.size % expandedColumns
            if (remainder != 0) {
                repeat(expandedColumns - remainder) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
        // The caption and the control get a row each. Side by side they fit a
        // 412 dp phone only by touching: the caption ends on the pixel the
        // first segment starts.
        Text(
            "Angles as seen by the camera",
            style = MaterialTheme.typography.bodySmall,
            color = VolleyaTheme.extended.textTertiary,
            modifier = Modifier.padding(top = 16.dp),
        )
        if (!racketArmFromProfile) {
            VolleyaPillTabs(
                labels = RACKET_ARMS.map { it.second },
                selectedIndex = RACKET_ARMS.indexOfFirst { it.first == racketArm },
                onSelect = { onRacketArm(RACKET_ARMS[it].first) },
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Text(
            detail,
            style = MaterialTheme.typography.bodySmall,
            color = VolleyaTheme.extended.textTertiary,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

/** Leaf stat tile that scopes [metricsProvider] reads to just this card. */
@Composable
private fun MetricTile(
    kind: MetricKind,
    metricsProvider: () -> PoseMetrics?,
    racketArm: RacketArm?,
    selected: Boolean,
    onSelect: (MetricKind) -> Unit,
    modifier: Modifier = Modifier,
) {
    val text = metricText(kind, metricsProvider()?.let { kind.of(it) })
    VolleyaStatTile(
        value = text.value,
        unit = text.unit,
        label = metricLabel(kind, racketArm),
        labelAbove = true,
        labelMaxLines = 2,
        selected = selected,
        onClick = { onSelect(kind) },
        modifier = modifier,
    )
}

/**
 * One page of the collapsed strip: always two rows (two columns normally, or
 * one column at large accessibility font scales).
 *
 * A short last page is padded with invisible tiles rather than left short,
 * because the pager takes its height from the page on screen: a one-tile
 * page would be half as tall, and the graph under it would jump up on the
 * swipe to it and back down on the swipe away.
 */
@Composable
private fun TilePage(
    kinds: List<MetricKind>,
    columns: Int,
    tilesPerPage: Int,
    tile: @Composable (MetricKind, Modifier) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (0 until tilesPerPage).chunked(columns).forEach { slots ->
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                slots.forEach { slot ->
                    val kind = kinds.getOrNull(slot)
                    if (kind != null) {
                        tile(kind, Modifier.weight(1f).fillMaxHeight())
                    } else {
                        Box(Modifier.weight(1f).fillMaxHeight().alpha(0f).clearAndSetSemantics { }) {
                            VolleyaStatTile(
                                value = "0",
                                unit = "",
                                label = "",
                                labelAbove = true,
                                labelMaxLines = 2,
                                modifier = Modifier.fillMaxHeight(),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One dot per page, the current one in the accent. */
@Composable
private fun PageDots(count: Int, current: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { index ->
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(
                        if (index == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    ),
            )
        }
    }
}
