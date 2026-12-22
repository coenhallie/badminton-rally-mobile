package com.badmintontracker.android.localanalysis

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import com.badmintontracker.analysis.replay.CourtReplay
import com.badmintontracker.android.ui.components.CourtsideHeading
import com.badmintontracker.android.ui.components.courtsidePanel
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.CourtsideClock
import com.badmintontracker.android.ui.theme.VolleyaTypeExtras
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaTheme
import java.util.Locale
import kotlin.math.max

/**
 * Remaps the shared renderer's material colors at the drawing boundary for both
 * the 3D court replay and shared drill diagrams. Mirrors iOS `CourtsideMaterials`.
 */
object CourtsideMaterials {
    val colors: Map<Int, Int> = mapOf(
        0x061D1D to 0x161329, 0x064137 to 0x2D264E, 0x105646 to 0x57458A,
        0x098566 to 0x493A7C, 0x3AC385 to 0xBB9AFB, 0xE6FFF6 to 0xEBE7FF,
        0x06121D to 0x111024, 0x95DFD4 to 0xBEB4DF, 0xBBEDDE to 0xEBE5FF,
        0xFFBC5A to 0xEEE9FF, 0xFFDC66 to 0xFFF1B5, 0x021F21 to 0x100C29,
        0x57FCA8 to 0xC2FC62, 0x16CC79 to 0x9ADE3B, 0x08765C to 0x49641F,
        0x8FC3FF to 0xBA9BFF, 0x408BFD to 0x9764EB, 0x24459C to 0x4B3381,
        // Shared drill diagrams use a different set of materials.
        0x0A191E to 0x111022, 0x193D3E to 0x352F54, 0x0C2024 to 0x1B192F,
        0x053531 to 0x231F3F, 0x09514A to 0x44366A, 0x56C2AC to 0xBCA8F9,
        0x0B6659 to 0x524087, 0x0D8B71 to 0x705AA6, 0x076253 to 0x453776,
        0x67EFAF to 0xB398FF, 0xB4FFDC to 0xDAD0FA, 0x59FFAD to 0xC2FC62,
        0x104844 to 0x2F2B51, 0x116354 to 0x4B3C78, 0x103934 to 0x30254B,
        0xADFFCD to 0xDAFFA2, 0x35ED92 to 0xA9E048, 0x009266 to 0x558426,
        0x4BED99 to 0xB1EC57, 0x15BA7C to 0x82BD38, 0x056953 to 0x476B20,
    )

    fun remapRgb(rgb: Int): Int {
        val masked = rgb and 0x00FFFFFF
        return colors[masked] ?: masked
    }

    fun color(rgb: Int): Color = Color(0xFF000000L or remapRgb(rgb).toLong())

    fun isNearMarker(rgb: Int): Boolean = (rgb and 0x00FFFFFF) == 0x57FCA8
    fun isFarMarker(rgb: Int): Boolean = (rgb and 0x00FFFFFF) == 0x8FC3FF
    fun isShuttleBright(rgb: Int): Boolean = (rgb and 0x00FFFFFF) == 0xFFDC66
}

/**
 * Radial purple-to-obsidian arena backdrop with perspective floor mesh for the
 * 3D court replay. Mirrors iOS `CourtsideArena`.
 */
@Composable
internal fun CourtsideArena(modifier: Modifier = Modifier) {
    val meshPath = remember { Path() }
    Canvas(modifier.clearAndSetSemantics {}) {
        val w = size.width
        val h = size.height
        val radius = (max(w, h) * 0.61f).coerceAtLeast(1f)
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF42346C), Color(0xFF1B1833), Color(0xFF0B0C10)),
                center = Offset(w / 2f, h / 2f),
                radius = radius,
            ),
        )
        meshPath.reset()
        val step = w / 14f
        for (i in -22..22) {
            val x = i * step
            meshPath.moveTo(w / 2f + x * 0.42f, 0f)
            meshPath.lineTo(w / 2f + x * 1.7f, h)
        }
        for (i in 1..20) {
            val t = i / 20f
            val y = t * (0.4f + 0.6f * t) * h
            meshPath.moveTo(0f, y)
            meshPath.lineTo(w, y)
        }
        drawPath(
            path = meshPath,
            color = Color.White.copy(alpha = 0.045f),
            style = Stroke(width = 0.65.dp.toPx()),
        )
    }
}

/**
 * Horizontal flight strip below the 3D court showing each shuttle flight's
 * height curve, or an honest player-tracking panel when no reliable shuttle
 * flight was recorded. Mirrors iOS `CourtsideFlights`.
 */
@Composable
internal fun CourtsideFlights(
    replay: CourtReplay,
    shot: Int,
    seek: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (replay.shotCount == 0) {
        CourtsideHeading(
            title = "Player tracking",
            detail = "No reliable shuttle flight was recorded.",
            icon = VolleyaIcons.Badminton,
            modifier = modifier.courtsidePanel(inset = 13.dp),
        )
        return
    }

    val detail = remember(replay, shot) {
        if (shot <= 0) {
            "Estimated height over time"
        } else {
            val index = shot - 1
            val type = if (replay.frameAt(replay.shotTime(index)).recovered) "Recovered" else "Fitted"
            val peak = replay.shotHeights(index).maxOfOrNull { it.y }
            if (peak != null) String.format(Locale.US, "%s · Estimated peak %.1f m", type, peak) else type
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(shot, replay.shotCount) {
        if (shot > 0 && replay.shotCount > 0) {
            val target = (shot - 1).coerceIn(0, replay.shotCount - 1)
            listState.animateScrollToItem(target)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(VolleyaSpacing.contentGap),
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        CourtsideHeading(title = "Shuttle flights", detail = detail)
        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(VolleyaSpacing.rowGap),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(replay.shotCount, key = { it }) { index ->
                FlightTile(
                    replay = replay,
                    index = index,
                    selected = index + 1 == shot,
                    onClick = { seek(replay.shotTime(index)) },
                )
            }
        }
    }
}

@Composable
private fun FlightTile(
    replay: CourtReplay,
    index: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val samples = remember(replay, index) { replay.shotHeights(index) }
    val recovered = remember(replay, index) { replay.frameAt(replay.shotTime(index)).recovered }
    val peak = remember(samples) { samples.maxOfOrNull { it.y } }
    val accent = MaterialTheme.colorScheme.primary
    val tint = if (recovered) VolleyaTheme.extended.recoveredAmber else accent
    val shape = RoundedCornerShape(15.dp)
    val label = if (recovered) "Recovered" else "Fitted"
    val description = buildString {
        append("Flight ${index + 1}, $label")
        if (peak != null) append(String.format(Locale.US, ", estimated peak %.1f metres", peak))
    }
    val arcPath = remember { Path() }

    Column(
        modifier = Modifier
            .widthIn(min = 56.dp)
            .clip(shape)
            .background(
                if (selected) accent.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surfaceVariant,
                shape,
            )
            .border(
                width = 1.dp,
                color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant,
                shape = shape,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                this.selected = selected
            }
            .padding(horizontal = 8.dp, vertical = 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .width(40.dp)
                .height(23.dp),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val start = samples.firstOrNull()?.x ?: return@Canvas
                val end = samples.lastOrNull()?.x ?: return@Canvas
                if (end <= start) return@Canvas
                val scale = max(1.0, replay.highestShot)
                arcPath.reset()
                samples.forEachIndexed { i, sample ->
                    val x = ((sample.x - start) / (end - start) * size.width).toFloat()
                    val y = (size.height * (1.0 - sample.y / scale)).toFloat()
                    if (i == 0) arcPath.moveTo(x, y) else arcPath.lineTo(x, y)
                }
                val dash = if (recovered) {
                    PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()))
                } else {
                    null
                }
                drawPath(
                    path = arcPath,
                    color = tint,
                    style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash),
                )
            }
            HorizontalDivider(
                modifier = Modifier.align(Alignment.BottomCenter),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
        Text(
            text = "${index + 1}",
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Elapsed and total centisecond timestamps flanking a replay scrub bar.
 * Mirrors iOS `CourtsideTimes`.
 */
@Composable
internal fun CourtsideTimes(
    currentSeconds: Double,
    totalSeconds: Double,
    modifier: Modifier = Modifier,
) {
    val style = VolleyaTypeExtras.clock
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = CourtsideClock.label(currentSeconds),
            style = style,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("replay.elapsed"),
        )
        Text(
            text = if (totalSeconds > 0.0) CourtsideClock.label(totalSeconds) else "–",
            style = style,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
