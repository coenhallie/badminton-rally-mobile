package com.badmintontracker.android.localanalysis

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.BasePositions
import com.badmintontracker.analysis.player.CourtAnalysis
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.player.RallyWindow
import com.badmintontracker.analysis.player.basePositions
import com.badmintontracker.android.match.AnalysisFocus
import com.badmintontracker.android.match.LocalFocusedAnalysisPlayer
import com.badmintontracker.android.match.LocalMatchReview
import com.badmintontracker.android.ui.components.CourtsideHeading
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.components.courtsidePanel
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.shared.analytics.CourtSideNames
import com.badmintontracker.shared.local.RallyMark
import com.badmintontracker.shared.local.baseSummary
import com.badmintontracker.shared.local.describeRally
import com.badmintontracker.shared.local.describeTypicalBase
import com.badmintontracker.shared.local.placeRallyLabels
import com.badmintontracker.shared.local.receivingLabel
import com.badmintontracker.shared.local.recoveryLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Where the player played from, rally by rally, on the court.
 *
 * The median position of each rally, which the 2026-09-08 research found to be
 * the most trustworthy number the stored track supports: two pose models agree
 * on it to a centimetre or two. Drawn on the same court as the heatmap so the
 * two read together, then said in words against the two lines the near player
 * plays around.
 */
@Composable
fun BasePositionPanel(
    entryId: String,
    runner: LocalAnalysisRunner,
    windows: List<RallyWindow>,
    /** Who stands at each end, for the Near | Far toggle; null while the match does not say. */
    sideNames: CourtSideNames?,
    modifier: Modifier = Modifier,
    /** When true, reuse [preloadedTrack] parsed by AnalysisSection instead of re-reading disk. */
    usePreloadedTrack: Boolean = false,
    preloadedTrackLoaded: Boolean = false,
    preloadedTrack: PlayerTrackStore.Stored? = null,
    study: CourtAnalysis? = null,
    onSwitch: (Int) -> Unit = {},
    onReview: (Double) -> Unit = {},
) {
    val review = LocalMatchReview.current
    val focusedPlayerId = LocalFocusedAnalysisPlayer.current

    val done = runner.stateFor(entryId) as? LocalAnalysisState.Done
    val measured = produceState<Measured?>(
        initialValue = null,
        entryId,
        done,
        windows,
        usePreloadedTrack,
        preloadedTrackLoaded,
        preloadedTrack,
        study,
    ) {
        if (usePreloadedTrack && !preloadedTrackLoaded) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            val stored = if (usePreloadedTrack) preloadedTrack else runner.storedTrack(entryId)
            val source = heatmapSource(done, stored)
            Measured(
                source,
                windows,
                source?.tracks?.associate {
                    it.side to (study?.player(it.side)?.bases ?: basePositions(it.track, source.fps, windows))
                } ?: emptyMap(),
            )
        }
    }.value

    Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(modifier = Modifier.courtsideContentWidth()) {
            if (measured == null) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 64.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                }
                return@Column
            }
            val (source, windows, basesBySide) = measured
            var localSide by rememberSaveable { mutableStateOf(CourtSide.NEAR) }
            val activeSide = review?.startingSide(sideNames)
                ?: AnalysisFocus.side(focusedPlayerId, sideNames)
                ?: localSide
            val shown = source?.tracks?.firstOrNull { it.side == activeSide } ?: source?.tracks?.firstOrNull()
            val bases = shown?.let { basesBySide[it.side] }
            if (source != null && source.tracks.size > 1 && shown != null) {
                SideToggle(
                    sides = source.tracks.map { it.side },
                    selected = shown.side,
                    onSelect = { next ->
                        if (review != null) review.select(next, sideNames) else localSide = next
                    },
                    names = sideNames,
                    modifier = Modifier.padding(horizontal = COURT_GUTTER),
                )
            }
            if (study != null && study.switchWindows.isNotEmpty()) {
                var open by remember { mutableStateOf(false) }
                Box(Modifier.padding(horizontal = COURT_GUTTER)) {
                    TextButton(onClick = { open = true }) {
                        Text("Change ends · ${windows.count { study.switchedBefore(it.index) }} marked")
                    }
                    DropdownMenu(
                        expanded = open,
                        onDismissRequest = { open = false },
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        study.switchWindows.forEach { w ->
                            val action = if (study.switchedBefore(w.index)) "Undo switch" else "Switch"
                            DropdownMenuItem(
                                text = { Text("$action before rally ${w.index} · ${w.startSeconds.toInt()} s") },
                                onClick = { open = false; onSwitch(w.index) },
                            )
                        }
                    }
                }
                Text(
                    "Players follow their starting end. Mark the first rally after each change.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = COURT_GUTTER),
                )
            }
            val message = when {
                source == null || shown == null ->
                    "This analysis is no longer loaded. Run it again to see where the player stood."
                shown.track.samples.isEmpty() -> whyEmpty(shown.track)
                windows.none { it.isBounded } ->
                    "The rally windows for this analysis were not kept, so there is nothing to measure per rally. " +
                        "Run the analysis again."
                bases == null || bases.rallies.isEmpty() ->
                    "The player was not found for long enough in any rally to say where they stood."
                else -> null
            }
            if (message != null) {
                PanelMessage(message)
                return@Column
            }
            requireNotNull(bases)
            val shownSide = shown.side

            CourtsideHeading(
                title = "Base position",
                detail = describeTypicalBase(bases, shownSide),
                icon = VolleyaIcons.Target,
                tint = VolleyaTheme.extended.violet,
                modifier = Modifier
                    .padding(horizontal = COURT_GUTTER)
                    .padding(top = VolleyaSpacing.rowGap, bottom = VolleyaSpacing.contentGap)
                    .courtsidePanel(),
            )

            var focus by remember(bases, shownSide) { mutableStateOf<Int?>(null) }
            val focused = bases.rallies.firstOrNull { it.index == focus }
            if (bases.rallies.size > 1) {
                var menu by remember { mutableStateOf(false) }
                Box(Modifier.padding(horizontal = COURT_GUTTER)) {
                    TextButton(onClick = { menu = true }) {
                        Text(focused?.let { "Show rally ${it.index} ▾" } ?: "Show all rally positions ▾")
                    }
                    DropdownMenu(
                        expanded = menu,
                        onDismissRequest = { menu = false },
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        DropdownMenuItem(
                            text = { Text("All rally positions") },
                            onClick = { menu = false; focus = null },
                        )
                        bases.rallies.forEach { rally ->
                            DropdownMenuItem(
                                text = { Text("Rally ${rally.index}") },
                                onClick = { menu = false; focus = rally.index },
                            )
                        }
                    }
                }
            }
            val displayed = remember(bases, focused) {
                if (focused == null) bases else BasePositions(listOf(focused), null)
            }
            CourtBaseView(displayed)
            if (focused != null) {
                Text(
                    describeRally(focused, shownSide),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = COURT_GUTTER, vertical = 8.dp),
                )
            }
            Text(
                "Hollow dots indicate low confidence. " +
                    "Left and right are the player's own, facing the net.",
                style = MaterialTheme.typography.bodySmall,
                color = VolleyaTheme.extended.textTertiary,
                modifier = Modifier.padding(horizontal = COURT_GUTTER, vertical = 8.dp),
            )
            study?.player(shownSide)?.let { player ->
                var expanded by remember(player) { mutableStateOf(false) }
                Column(
                    modifier = Modifier
                        .padding(horizontal = COURT_GUTTER)
                        .padding(bottom = 10.dp)
                        .courtsidePanel(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        baseSummary(player),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (player.receiving.isNotEmpty() || player.recoveries.isNotEmpty()) {
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(if (expanded) "Hide moments" else "Review receiving and recovery")
                        }
                        if (expanded) {
                            player.receiving.forEach { sample ->
                                TextButton(onClick = { onReview(sample.time) }) {
                                    Text(receivingLabel(sample, shownSide))
                                }
                            }
                            player.recoveries.forEach { sample ->
                                TextButton(onClick = { onReview(sample.time) }) {
                                    Text(recoveryLabel(sample))
                                }
                            }
                        }
                    }
                }
            }
            bases.rallies.forEach { rally ->
                Text(
                    describeRally(rally, shownSide),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = COURT_GUTTER, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(COURT_GUTTER))
        }
    }
}

/**
 * The court with one dot per rally and a ring for the whole match.
 *
 * Dots for rallies with bases centimetres apart land on top of each other,
 * and that is the picture: a player whose base does not move draws one spot.
 */
@Composable
private fun CourtBaseView(bases: BasePositions) {
    val marker = Color(0xFFC2FC62)
    val dotFill = marker.copy(alpha = 0.8f)
    val label = MaterialTheme.typography.labelSmall.copy(color = Color.White)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val radiusPx = with(density) { 5.dp.toPx() }
    val ringPx = with(density) { 10.dp.toPx() }
    val ringStrokePx = with(density) { 2.5.dp.toPx() }
    val gapPx = with(density) { 2.dp.toPx() }
    val ringStroke = remember(ringStrokePx) { Stroke(width = ringStrokePx) }

    val texts = remember(bases.rallies, label, measurer) {
        bases.rallies.map { measurer.measure(it.index.toString(), label) }
    }
    val spots = remember(bases, texts, canvasSize, radiusPx, ringPx, ringStrokePx, gapPx) {
        if (canvasSize == IntSize.Zero) {
            emptyList()
        } else {
            val totalW = Court.WIDTH_DOUBLES + 2 * COURT_DRAW_MARGIN_M
            val totalH = Court.LENGTH + 2 * COURT_DRAW_MARGIN_M
            val w = canvasSize.width.toFloat()
            val h = canvasSize.height.toFloat()
            fun atX(x: Double) = ((x + COURT_DRAW_MARGIN_M) / totalW * w).toFloat()
            fun atY(y: Double) = ((y + COURT_DRAW_MARGIN_M) / totalH * h).toFloat()
            val overall = bases.overall
            placeRallyLabels(
                marks = bases.rallies.mapIndexed { i, rally ->
                    RallyMark(
                        atX(rally.position.x),
                        atY(rally.position.y),
                        texts[i].size.width.toFloat(),
                        texts[i].size.height.toFloat(),
                    )
                },
                dotRadius = radiusPx,
                gap = gapPx,
                ringX = overall?.let { atX(it.x) } ?: 0f,
                ringY = overall?.let { atY(it.y) } ?: 0f,
                ringReach = if (overall == null) 0f else ringPx + ringStrokePx / 2f,
                canvasWidth = w,
                canvasHeight = h,
            )
        }
    }

    CourtCard(
        maxWidth = if (bases.rallies.size <= 5) 240.dp else COURT_CARD_MAX_WIDTH,
        onCanvasSizeChanged = { canvasSize = it },
    ) {
        drawCourt(marginM = COURT_DRAW_MARGIN_M)
        val totalW = Court.WIDTH_DOUBLES + 2 * COURT_DRAW_MARGIN_M
        val totalH = Court.LENGTH + 2 * COURT_DRAW_MARGIN_M
        fun at(p: Point) = Offset(
            ((p.x + COURT_DRAW_MARGIN_M) / totalW * size.width).toFloat(),
            ((p.y + COURT_DRAW_MARGIN_M) / totalH * size.height).toFloat(),
        )
        bases.rallies.forEach { rally ->
            if (rally.reliable) drawCircle(dotFill, radius = radiusPx, center = at(rally.position))
            else drawCircle(dotFill, radius = radiusPx, center = at(rally.position), style = Stroke(width = 1.5.dp.toPx()))
        }
        bases.overall?.let {
            drawCircle(marker, radius = ringPx, center = at(it), style = ringStroke)
        }
        spots.forEach { spot ->
            drawText(textLayoutResult = texts[spot.mark], topLeft = Offset(spot.left, spot.top))
        }
    }
}

/**
 * A finished measurement. Null in place of one of these means it is still
 * running, which is a blank frame rather than any of the panel's messages.
 */
private data class Measured(
    val source: HeatmapSource?,
    val windows: List<RallyWindow>,
    /** One entry per side the analysis found somebody on. */
    val basesBySide: Map<CourtSide, BasePositions>,
)
