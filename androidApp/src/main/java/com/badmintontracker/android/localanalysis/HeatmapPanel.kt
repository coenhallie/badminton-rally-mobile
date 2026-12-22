package com.badmintontracker.android.localanalysis

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.badmintontracker.analysis.player.CourtAnalysis
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.player.RallyFrames
import com.badmintontracker.analysis.player.RallyWindow
import com.badmintontracker.android.match.AnalysisFocus
import com.badmintontracker.android.match.LocalFocusedAnalysisPlayer
import com.badmintontracker.android.match.LocalMatchReview
import com.badmintontracker.android.ui.components.CourtsideMenu
import com.badmintontracker.android.ui.components.CourtsidePlayerSwitch
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaTypeExtras
import com.badmintontracker.shared.analytics.CourtSideNames
import com.badmintontracker.shared.analytics.HeatmapScope
import com.badmintontracker.shared.analytics.heatmapScopes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The tracks to draw and the frame rate they were sampled at, which must
 * travel together.
 *
 * A list because a cloud analysis carries both players. Returning the pair is
 * still the point: the fps belongs to the tracks it was measured with, and
 * picking each independently paired them by coincidence.
 */
internal data class HeatmapSource(val tracks: List<PlayerTrackStore.SideTrack>, val fps: Double)

/**
 * Which track a heatmap should draw: the one still in memory, the one on disk, or
 * neither.
 *
 * A finished run is preferred, but only when it actually carries samples. A run
 * that asked for no pose metric completes with an EMPTY PlayerTrack, and
 * LocalAnalysisRunner only writes one to disk when `samples.isNotEmpty()`, so
 * preferring the in-memory run blindly replaced a perfectly good stored heatmap
 * with CourtHeatmapView's "No pose data for this video. It was analysed for
 * rallies only." Court marking seeds its metrics to RALLY_CLIPS alone, so a
 * pose-less run is the DEFAULT: "pose last week, clips today, open the heatmap"
 * is an ordinary coach path, not a corner.
 *
 * Second, quieter consequence, kept deliberately. An empty track also means a
 * pose run that found nobody on the near court, and such a run saves nothing. So
 * a coach who waits on that run now sees the PREVIOUS run's heatmap and summary
 * rather than "The player was not found...". The alternative is discarding a good
 * heatmap because a later run failed, which is worse; the run's own outcome is
 * reported where runs are reported, not here.
 *
 * Returning the pair is the point: the fps belongs to the track it was measured
 * with, and picking each independently paired them by coincidence.
 */
internal fun heatmapSource(
    done: LocalAnalysisState.Done?,
    stored: PlayerTrackStore.Stored?,
): HeatmapSource? {
    // Only sides anyone was actually found on. A toggle whose second option
    // draws an empty court is a control that cannot usefully be actuated.
    val fromDisk = stored?.tracks?.filter { it.track.samples.isNotEmpty() }
        ?.takeIf { it.isNotEmpty() }
        ?.let { HeatmapSource(it, stored.fps) }
    val fromMemory = done?.let { run ->
        val tracks = listOfNotNull(
            run.playerTrack.takeIf { it.samples.isNotEmpty() }?.let { PlayerTrackStore.SideTrack(CourtSide.NEAR, it) },
            run.farTrack?.takeIf { it.samples.isNotEmpty() }?.let { PlayerTrackStore.SideTrack(CourtSide.FAR, it) },
        )
        tracks.takeIf { it.isNotEmpty() }?.let { HeatmapSource(it, run.fps) }
    }
    // A completed local run supersedes an older local file, never a cloud run.
    return when {
        stored?.source == TrackSource.CLOUD && fromDisk != null -> fromDisk
        fromMemory != null -> fromMemory
        else -> fromDisk
    }
}

/**
 * One entry's court heatmap, or an honest line saying why there is none.
 *
 * AnalysisSection's Heatmap tab draws this. Which track it draws is
 * [heatmapSource]'s, which BasePositionPanel calls too: one resolution for the
 * two panels on the same court, since a second copy is how one of them rots
 * while the other still looks fine, and this is how a coach returns to a run
 * that cost half an hour.
 *
 * [windows] are the Base panel's, from the same run as the track, and say
 * which frames were play. Where any has bounds the court is drawn from the
 * rallies alone by default, with the whole match one tap away; see
 * `heatmapScopes`.
 */
@Composable
fun HeatmapPanel(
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
    footer: (@Composable () -> Unit)? = null,
) {
    val review = LocalMatchReview.current
    val focusedPlayerId = LocalFocusedAnalysisPlayer.current

    // In memory if the run is still loaded, from AnalysisSection's cached disk
    // read when provided, or off disk otherwise. Avoids re-parsing ~1 MB of
    // track JSON whenever switching between Heatmap, Base, and Drills.
    val done = runner.stateFor(entryId) as? LocalAnalysisState.Done
    val loaded = if (usePreloadedTrack) {
        if (preloadedTrackLoaded) {
            remember(done, preloadedTrack) { Loaded(heatmapSource(done, preloadedTrack)) }
        } else {
            null
        }
    } else {
        produceState<Loaded?>(null, entryId, done) {
            value = withContext(Dispatchers.Default) {
                Loaded(heatmapSource(done, runner.storedTrack(entryId)))
            }
        }.value
    }

    // Scrolls because the court is 1.7x taller than it is wide: in landscape, or
    // portrait at a large font scale, it overflows and takes the summary line -
    // which is how much of the map to trust - off the bottom with it.
    Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        val source = loaded?.source
        when {
            loaded == null -> Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 64.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
            }
            source == null ->
                PanelMessage("This analysis is no longer loaded. Run it again to see the heatmap.")
            else -> {
                var localSide by rememberSaveable { mutableStateOf(CourtSide.NEAR) }
                val activeSide = review?.startingSide(sideNames)
                    ?: AnalysisFocus.side(focusedPlayerId, sideNames)
                    ?: localSide
                val shown = source.tracks.firstOrNull { it.side == activeSide } ?: source.tracks.first()
                var localScope by rememberSaveable { mutableStateOf(HeatmapScope.Rallies) }
                val scopes = heatmapScopes(windows)
                val selectedScope = review?.scope ?: localScope
                val shownScope = if (selectedScope in scopes) selectedScope else scopes.first()
                val rallies = remember(windows, source.fps) { RallyFrames.of(windows, source.fps) }

                HeatmapControls(
                    sides = source.tracks.map { it.side },
                    selectedSide = shown.side,
                    sideNames = sideNames,
                    onSelectSide = { next ->
                        if (review != null) review.select(next, sideNames) else localSide = next
                    },
                    scopes = scopes,
                    selectedScope = shownScope,
                    onSelectScope = { next ->
                        if (review != null) review.scope = next else localScope = next
                    },
                )
                CourtHeatmapView(
                    track = study?.player(shown.side)?.track ?: shown.track,
                    study = study,
                    side = shown.side,
                    fps = source.fps,
                    rallies = rallies.takeIf { shownScope == HeatmapScope.Rallies },
                )
                footer?.invoke()
            }
        }
    }
}

@Composable
private fun HeatmapControls(
    sides: List<CourtSide>,
    selectedSide: CourtSide,
    sideNames: CourtSideNames?,
    onSelectSide: (CourtSide) -> Unit,
    scopes: List<HeatmapScope>,
    selectedScope: HeatmapScope,
    onSelectScope: (HeatmapScope) -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    val scopeTitle: (HeatmapScope) -> String = { if (it == HeatmapScope.Rallies) "Rallies only" else it.label }

    val scopeMenu: @Composable () -> Unit = {
        if (scopes.size > 1) {
            CourtsideMenu(
                options = scopes,
                selected = selectedScope,
                name = "Heatmap range",
                title = scopeTitle,
                onSelect = onSelectScope,
            ) {
                Row(
                    modifier = Modifier.heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.spacedBy(VolleyaSpacing.rowGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = scopeTitle(selectedScope),
                        style = VolleyaTypeExtras.tab,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Icon(
                        imageVector = VolleyaIcons.ChevronDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .courtsideContentWidth()
            .padding(horizontal = COURT_GUTTER)
            .padding(bottom = VolleyaSpacing.rowGap),
    ) {
        val stacked = fontScale >= 1.3f || maxWidth < 310.dp
        if (stacked) {
            Column(modifier = Modifier.fillMaxWidth()) {
                CourtsidePlayerSwitch(
                    sides = sides,
                    selected = selectedSide,
                    names = sideNames,
                    onSelect = onSelectSide,
                )
                scopeMenu()
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    CourtsidePlayerSwitch(
                        sides = sides,
                        selected = selectedSide,
                        names = sideNames,
                        onSelect = onSelectSide,
                    )
                }
                scopeMenu()
            }
        }
    }
}

/**
 * The two ends of the court, shown only where both were found.
 * Delegates to [CourtsidePlayerSwitch] left-aligned across the full width.
 */
@Composable
internal fun SideToggle(
    sides: List<CourtSide>,
    selected: CourtSide,
    onSelect: (CourtSide) -> Unit,
    names: CourtSideNames?,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        CourtsidePlayerSwitch(
            sides = sides,
            selected = selected,
            names = names,
            onSelect = onSelect,
        )
    }
}

/**
 * A finished read. Null in place of one of these means the read is still
 * running, which is a blank frame rather than a message.
 */
private data class Loaded(val source: HeatmapSource?)
