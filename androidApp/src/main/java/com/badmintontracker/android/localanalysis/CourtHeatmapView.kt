package com.badmintontracker.android.localanalysis

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.player.CourtAnalysis
import com.badmintontracker.analysis.player.CourtOccupancy
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.player.PlayerTrack
import com.badmintontracker.analysis.player.PositionMap
import com.badmintontracker.analysis.player.RallyFrames
import com.badmintontracker.analysis.player.RejectionReason
import com.badmintontracker.android.ui.components.CourtsideHeading
import com.badmintontracker.android.ui.components.CourtsideMaxCourtWidth
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.components.courtsidePanel
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.CourtShares
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.android.ui.theme.VolleyaTypeExtras
import com.badmintontracker.shared.analytics.HEATMAP_NO_RALLY_SAMPLES
import com.badmintontracker.shared.local.courtQuality
import com.badmintontracker.shared.local.courtTime
import com.badmintontracker.shared.local.courtZones
import java.util.Locale
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Off-thread heatmap computation result so Gaussian blur and Bitmap creation never block composition. */
private data class HeatmapRender(
    val totalSeconds: Double,
    val coverage: Double,
    val image: ImageBitmap?,
    val map: PositionMap?,
    val zones: String = "",
    val timeLabel: String = "",
    val quality: String = "",
    val poseOnly: Boolean = false,
    val shares: CourtShares? = null,
)

/**
 * Where the player spent the match, drawn on the court rather than on the video.
 *
 * The court is the frame of reference on purpose. Drawn in metres, one cell is
 * one cell everywhere. Aspect ratio comes from the real court, so the drawing
 * cannot silently stretch and misrepresent how far the player actually ranged.
 *
 * [rallies], when given, draws play alone: the map, the time under it and the
 * share of frames with the player are all over the rally frames. Null is the
 * whole match.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourtHeatmapView(
    track: PlayerTrack,
    fps: Double,
    modifier: Modifier = Modifier,
    rallies: RallyFrames? = null,
    cellSizeM: Double = CourtOccupancy.DEFAULT_CELL_SIZE_M,
    study: CourtAnalysis? = null,
    side: CourtSide = CourtSide.NEAR,
) {
    var estimates by rememberSaveable { mutableStateOf(true) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val render by produceState<HeatmapRender?>(null, track, fps, rallies, cellSizeM, study, side, estimates) {
        value = null
        if (track.samples.isEmpty()) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            if (study != null) {
                val map = study.heat(side, rallies != null, estimates)
                val shares = if (map.observedSeconds + map.estimatedSeconds > 0.0) {
                    CourtShares.of(map.frontShare, map.midShare, map.rearShare)
                } else {
                    null
                }
                return@withContext HeatmapRender(
                    totalSeconds = map.observedSeconds,
                    coverage = map.coverage,
                    image = heatImage(map.grid, map.peak),
                    map = map,
                    zones = courtZones(map),
                    timeLabel = courtTime(map),
                    quality = courtQuality(study, map, rallies != null),
                    poseOnly = map.poseCoverageOnly,
                    shares = shares,
                )
            }
            val occupancy = CourtOccupancy(cellSizeM).also { it.addAll(track.samples, fps, within = rallies) }
            val coverage = rallies?.coverage(track) ?: track.coverage
            val grid = occupancy.smoothed()
            val peak = grid.flatten().maxOrNull() ?: 0.0
            HeatmapRender(
                totalSeconds = occupancy.totalSeconds,
                coverage = coverage,
                image = heatImage(grid, peak),
                map = null,
            )
        }
    }

    Column(modifier) {
        if (track.samples.isEmpty()) {
            PanelMessage(whyEmpty(track))
            return@Column
        }
        val current = render
        if (current == null) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 64.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
            }
            return@Column
        }
        if (rallies != null && current.totalSeconds == 0.0) {
            PanelMessage(HEATMAP_NO_RALLY_SAMPLES)
            return@Column
        }

        val hasRallies = rallies != null
        val coverageSuffix = if (current.poseOnly) "of pose frames" else "of frames"
        val detail = String.format(
            Locale.US,
            "%.1f%% %s observed · %.2f s",
            current.coverage * 100.0,
            coverageSuffix,
            current.totalSeconds,
        )
        val spoken = spokenHeatmap(current, hasRallies)
        val fontScale = LocalDensity.current.fontScale
        val footerTextStyle = VolleyaTypeExtras.sectionDetail

        Column(
            modifier = Modifier
                .courtsideContentWidth()
                .padding(horizontal = COURT_GUTTER)
                .courtsidePanel(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CourtsideHeading(
                    title = "Court position",
                    detail = detail,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f), CircleShape)
                        .clickable(role = Role.Button) { expanded = true }
                        .semantics { contentDescription = "Enlarge heatmap" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = VolleyaIcons.Maximize,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            val miniCourt: @Composable (Modifier) -> Unit = { courtModifier ->
                Column(
                    modifier = courtModifier,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val miniShape = RoundedCornerShape(12.dp)
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(COURT_ASPECT_RATIO)
                            .clip(miniShape)
                            .background(COURTSIDE_COURT_BG, miniShape)
                            .semantics { contentDescription = spoken },
                    ) {
                        if (current.image != null) {
                            drawImage(
                                image = current.image,
                                dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                                filterQuality = FilterQuality.High,
                            )
                        }
                        drawCourt(marginM = COURT_DRAW_MARGIN_M)
                    }
                    HeatIntensityLegend()
                }
            }

            val zoneBars: @Composable (CourtShares, Modifier) -> Unit = { shares, barModifier ->
                Column(
                    modifier = barModifier,
                    verticalArrangement = Arrangement.spacedBy(21.dp),
                ) {
                    ZoneShareBar("Front", shares.front, VolleyaTheme.extended.violet)
                    ZoneShareBar("Midcourt", shares.middle, MaterialTheme.colorScheme.primary)
                    ZoneShareBar("Rear", shares.rear, VolleyaTheme.extended.rearCoral)
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val shares = current.shares
                val stacked = shares == null || maxWidth < 300.dp || fontScale >= 1.3f
                if (stacked) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        miniCourt(Modifier.widthIn(max = 208.dp).fillMaxWidth())
                        shares?.let { s ->
                            zoneBars(s, Modifier.fillMaxWidth())
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        miniCourt(Modifier.widthIn(max = 125.dp).fillMaxWidth())
                        zoneBars(shares, Modifier.weight(1f))
                    }
                }
            }

            if (current.zones.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Estimate short gaps",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = estimates, onCheckedChange = { estimates = it })
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = current.timeLabel,
                        style = footerTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (current.quality.isNotEmpty()) {
                        Text(
                            text = current.quality,
                            style = footerTextStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        if (expanded) {
            ModalBottomSheet(
                onDismissRequest = { expanded = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Column(
                    modifier = Modifier
                        .courtsideContentWidth()
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = COURT_GUTTER),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Court position",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { expanded = false }) {
                            Text("Done")
                        }
                    }
                    CourtCard(maxWidth = CourtsideMaxCourtWidth) {
                        if (current.image != null) {
                            drawImage(
                                image = current.image,
                                dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                                filterQuality = FilterQuality.High,
                            )
                        }
                        drawCourt(marginM = COURT_DRAW_MARGIN_M)
                    }
                    HeatIntensityLegend(
                        modifier = Modifier
                            .widthIn(max = CourtsideMaxCourtWidth)
                            .padding(horizontal = 32.dp),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = COURT_GUTTER),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (current.zones.isNotEmpty()) {
                            Text(
                                text = current.zones,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (current.timeLabel.isNotEmpty()) {
                            Text(
                                text = current.timeLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun spokenHeatmap(rendered: HeatmapRender, hasRallies: Boolean): String {
    val scope = if (hasRallies) "during rallies" else "across the whole match"
    val seconds = String.format(Locale.US, "%.1f", rendered.totalSeconds)
    val frames = if (rendered.poseOnly) "frames with a pose" else "frames"
    return "Court position heatmap $scope. $seconds seconds observed, player found in ${(rendered.coverage * 100).toInt()} percent of $frames."
}

@Composable
private fun HeatIntensityLegend(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Low",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(4.dp)
                .clip(CircleShape)
                .background(COURTSIDE_HEAT_LEGEND_BRUSH),
        )
        Text(
            text = "High",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ZoneShareBar(
    name: String,
    fraction: Double,
    tint: Color,
) {
    val clamped = fraction.toFloat().coerceIn(0f, 1f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = name,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = String.format(Locale.US, "%.1f%%", fraction * 100.0),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
        ) {
            if (clamped > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clamped)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(tint),
                )
            }
        }
    }
}

/** The page gutter the mock lays every card in. */
internal val COURT_GUTTER = VolleyaSpacing.page

internal val COURT_CARD_MAX_WIDTH = 300.dp

internal val COURTSIDE_COURT_BG = Color(0xFF1E1A39)

private val COURT_ASPECT_RATIO =
    (Court.WIDTH_DOUBLES + 2 * COURT_DRAW_MARGIN_M).toFloat() / (Court.LENGTH + 2 * COURT_DRAW_MARGIN_M).toFloat()

/**
 * The court on a bordered card, centred and no wider than [maxWidth].
 *
 * The court is 1.7 times taller than it is wide, so a court the full width of
 * a phone is taller than the screen and takes the summary under it off the
 * bottom. Capped at [maxWidth] instead, and centred.
 */
@Composable
internal fun CourtCard(
    maxWidth: Dp = COURT_CARD_MAX_WIDTH,
    onCanvasSizeChanged: ((IntSize) -> Unit)? = null,
    draw: DrawScope.() -> Unit,
) {
    val shape = RoundedCornerShape(VolleyaRadius.medium)
    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = COURT_GUTTER), contentAlignment = Alignment.Center) {
        Canvas(
            modifier = Modifier
                // The cap goes outside the fill: a fill applied first would
                // take the whole gutter and leave the cap nothing to cap.
                .widthIn(max = maxWidth)
                .fillMaxWidth()
                .aspectRatio(COURT_ASPECT_RATIO)
                .clip(shape)
                .background(COURTSIDE_COURT_BG, shape)
                .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                .then(if (onCanvasSizeChanged != null) Modifier.onSizeChanged(onCanvasSizeChanged) else Modifier),
            onDraw = draw,
        )
    }
}

/**
 * The occupancy field as one small image, one pixel per cell.
 * Uses the 6-stop perceptual Courtside ramp with alpha boost `min(1.0, t * 2.2)`.
 */
private fun heatImage(grid: List<List<Double>>, peak: Double): ImageBitmap? {
    if (peak <= 0.0 || grid.isEmpty()) return null
    val rows = grid.size
    val columns = grid[0].size
    val pixels = IntArray(rows * columns)
    for (r in 0 until rows) {
        for (c in 0 until columns) {
            val t = sqrt((grid[r][c] / peak).coerceAtLeast(0.0)).coerceIn(0.0, 1.0)
            val (red, green, blue) = heatRamp(t)
            val alpha = (min(1.0, t * 2.2) * 255.0).toInt().coerceIn(0, 255)
            pixels[r * columns + c] = android.graphics.Color.argb(alpha, red, green, blue)
        }
    }
    return android.graphics.Bitmap
        .createBitmap(pixels, columns, rows, android.graphics.Bitmap.Config.ARGB_8888)
        .asImageBitmap()
}

private fun heatRamp(t: Double): Triple<Int, Int, Int> {
    val step = t * (HEAT_STOPS.size - 1)
    val index = step.toInt().coerceAtMost(HEAT_STOPS.size - 2)
    val weight = step - index
    val a = HEAT_STOPS[index]
    val b = HEAT_STOPS[index + 1]
    return Triple(
        (a.first + (b.first - a.first) * weight).toInt().coerceIn(0, 255),
        (a.second + (b.second - a.second) * weight).toInt().coerceIn(0, 255),
        (a.third + (b.third - a.third) * weight).toInt().coerceIn(0, 255),
    )
}

/**
 * Court lines, in the same metre space as the grid underneath.
 *
 * Drawn from `Court`'s dimensions rather than hand-placed fractions, so the
 * lines and the data cannot drift apart.
 */
internal fun DrawScope.drawCourt(
    marginM: Double,
    lineColor: Color = Color.White.copy(alpha = 0.75f),
) {
    val totalW = Court.WIDTH_DOUBLES + 2 * marginM
    val totalH = Court.LENGTH + 2 * marginM
    fun x(m: Double) = ((m + marginM) / totalW * size.width).toFloat()
    fun y(m: Double) = ((m + marginM) / totalH * size.height).toFloat()

    fun line(x1: Double, y1: Double, x2: Double, y2: Double, width: Float = 1.5f) =
        drawLine(lineColor, Offset(x(x1), y(y1)), Offset(x(x2), y(y2)), strokeWidth = (width * 0.57f).dp.toPx())

    // Outer doubles court.
    line(0.0, 0.0, Court.WIDTH_DOUBLES, 0.0)
    line(0.0, Court.LENGTH, Court.WIDTH_DOUBLES, Court.LENGTH)
    line(0.0, 0.0, 0.0, Court.LENGTH)
    line(Court.WIDTH_DOUBLES, 0.0, Court.WIDTH_DOUBLES, Court.LENGTH)

    // Net, heavier because it is the one line that orients the whole picture.
    line(0.0, Court.LENGTH / 2, Court.WIDTH_DOUBLES, Court.LENGTH / 2, width = 3f)

    // Far-half centre service line.
    line(Court.WIDTH_DOUBLES / 2, 0.0, Court.WIDTH_DOUBLES / 2, Court.LENGTH / 2 - Court.SERVICE_LINE)

    // Singles sidelines.
    val inset = (Court.WIDTH_DOUBLES - Court.WIDTH_SINGLES) / 2
    line(inset, 0.0, inset, Court.LENGTH)
    line(Court.WIDTH_DOUBLES - inset, 0.0, Court.WIDTH_DOUBLES - inset, Court.LENGTH)

    // Short service lines, one either side of the net.
    line(0.0, Court.LENGTH / 2 - Court.SERVICE_LINE, Court.WIDTH_DOUBLES, Court.LENGTH / 2 - Court.SERVICE_LINE)
    line(0.0, Court.LENGTH / 2 + Court.SERVICE_LINE, Court.WIDTH_DOUBLES, Court.LENGTH / 2 + Court.SERVICE_LINE)

    // Near-half centre service line.
    line(Court.WIDTH_DOUBLES / 2, Court.LENGTH / 2 + Court.SERVICE_LINE, Court.WIDTH_DOUBLES / 2, Court.LENGTH)
}

internal fun whyEmpty(track: PlayerTrack): String = when {
    track.rejections.containsKey(RejectionReason.BAD_COURT) ->
        "The court marks do not fit a badminton court, so positions cannot be trusted. " +
            "Mark the court again and re-run the analysis."
    track.framesWithPose == 0 ->
        "No pose data for this video. It was analyzed for rallies only."
    else ->
        "The player was not found on the near court in any of ${track.framesWithPose} frames."
}

/** The court plus the margin the selector accepts, so a lunge past the baseline is drawn where it was. */
internal const val COURT_DRAW_MARGIN_M = 2.0

/** 6-stop perceptual Courtside heatmap palette. */
private val HEAT_STOPS = listOf(
    Triple(52.0, 41.0, 125.0),
    Triple(90.0, 70.0, 242.0),
    Triple(155.0, 69.0, 255.0),
    Triple(249.0, 79.0, 154.0),
    Triple(255.0, 148.0, 70.0),
    Triple(255.0, 242.0, 135.0),
)

private val COURTSIDE_HEAT_LEGEND_BRUSH = Brush.horizontalGradient(
    HEAT_STOPS.map { (r, g, b) -> Color(r.toInt(), g.toInt(), b.toInt()) },
)
