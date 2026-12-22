package com.badmintontracker.android.localanalysis

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.replay.CourtReplay
import com.badmintontracker.analysis.replay.RallyEnding
import com.badmintontracker.analysis.replay.ReplayScene
import com.badmintontracker.android.match.LocalMatchReview
import com.badmintontracker.android.ui.components.CourtsideMaxCourtWidth
import com.badmintontracker.android.ui.components.CourtsideMenu
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.components.courtsidePanel
import com.badmintontracker.android.ui.components.courtsideWindowSize
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.android.ui.theme.VolleyaTypeExtras
import com.badmintontracker.shared.analytics.CourtSideNames
import com.badmintontracker.shared.analytics.ReplayLegend
import com.badmintontracker.shared.local.ContactTimeline
import com.badmintontracker.shared.local.EndingReview
import com.badmintontracker.shared.local.PressureReview
import com.badmintontracker.shared.local.RallyDecision
import com.badmintontracker.shared.local.RallyNotebook
import com.badmintontracker.shared.local.ReviewReport
import com.badmintontracker.shared.prefs.RacketArm
import java.util.Locale

private enum class CourtAngle(val label: String, val yaw: Double, val elevation: Double) {
    ORBIT("Orbit", 22.0, 30.0),
    END("End", 0.0, 24.0),
    SIDE("Side", 90.0, 14.0),
    TOP("Top", 0.0, 90.0),
}

internal fun PlayerTrackStore.Stored.courtReplay() = CourtReplay.fromTracks(
    near, tracks.firstOrNull { it.side == CourtSide.FAR }?.track, fps, replayData,
)

@Composable
internal fun replayScene(stored: SkeletonStore.Stored?): ReplayScene = remember(stored) {
    ReplayScene(
        stored?.marks, stored?.videoWidth ?: 0, stored?.videoHeight ?: 0, stored?.poses.orEmpty(),
        stored?.tracks?.firstOrNull { it.side == CourtSide.FAR }?.poses.orEmpty(), stored?.fps ?: 30.0,
    )
}

@Composable
internal fun ReplayCourt(
    scene: ReplayScene,
    replay: CourtReplay,
    positionSeconds: () -> Double,
    modifier: Modifier,
) {
    var yaw by remember { mutableDoubleStateOf(CourtAngle.ORBIT.yaw) }
    var elevation by remember { mutableDoubleStateOf(CourtAngle.ORBIT.elevation) }
    var selectedAngle by remember { mutableStateOf(CourtAngle.ORBIT) }
    val path = remember { Path() }
    val measurer = rememberTextMeasurer()
    val markerTextStyle = remember {
        VolleyaTypeExtras.wordmark.copy(
            fontSize = 12.sp,
            lineHeight = 12.sp,
            color = Color(0xFF171329),
        )
    }
    val nearText = remember(measurer, markerTextStyle) { measurer.measure("N", markerTextStyle) }
    val farText = remember(measurer, markerTextStyle) { measurer.measure("F", markerTextStyle) }
    val localDensity = androidx.compose.ui.platform.LocalDensity.current
    val markerStroke = remember(localDensity) { Stroke(width = with(localDensity) { 1.6.dp.toPx() }) }

    val labelStyle = MaterialTheme.typography.labelSmall
    BoxWithConstraints(modifier) {
        val gutter = VolleyaSpacing.rowGap
        val textSize = with(localDensity) { labelStyle.fontSize.toDp() }
        val rows = ReplayLegend.rows((maxWidth - gutter * 2).value.toDouble(), textSize.value.toDouble())
        val lineHeight = with(localDensity) { labelStyle.lineHeight.toDp() }
        val legendHeight = (lineHeight + VolleyaSpacing.textGap) * rows + VolleyaSpacing.contentGap
        CourtsideArena(Modifier.matchParentSize())
        Canvas(
            Modifier.fillMaxSize().padding(top = 28.dp, bottom = legendHeight)
                .semantics { contentDescription = "3D court. Drag to rotate." }
                .pointerInput(Unit) {
                    detectDragGestures { change, delta ->
                        change.consume()
                        yaw += delta.x * 180.0 / size.width
                        elevation = (elevation + delta.y * 90.0 / size.height).coerceIn(8.0, 90.0)
                    }
                },
        ) {
            val frame = replay.frameAt(positionSeconds())
            val shapes = scene.draw(frame, yaw, elevation, (size.width / density).toDouble(), (size.height / density).toDouble())
            val markerRadius = 10.dp.toPx()
            val markerLift = 9.dp.toPx()
            val markerGlow = 6.dp.toPx()
            val shuttleGlow = 7.dp.toPx()
            for (shape in shapes) {
                val color = CourtsideMaterials.color(shape.rgb).copy(alpha = shape.alpha.toFloat())
                val weight = shape.width.toFloat() * density
                val start = shape.points.firstOrNull() ?: continue
                val origin = Offset(start.x.toFloat() * density, start.y.toFloat() * density)
                if (shape.points.size == 1) {
                    when {
                        CourtsideMaterials.isNearMarker(shape.rgb) || CourtsideMaterials.isFarMarker(shape.rgb) -> {
                            val isNear = CourtsideMaterials.isNearMarker(shape.rgb)
                            val tint = if (isNear) Color(0xFFC2FC62) else Color(0xFFBA9BFF)
                            val center = Offset(origin.x, origin.y - markerLift)
                            val auraRadius = markerRadius + markerGlow
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(tint.copy(alpha = 0.75f), tint.copy(alpha = 0f)),
                                    center = center,
                                    radius = auraRadius,
                                ),
                                radius = auraRadius,
                                center = center,
                            )
                            drawCircle(tint, markerRadius, center)
                            drawCircle(Color(0xFF171329), markerRadius, center, style = markerStroke)
                            val textLayout = if (isNear) nearText else farText
                            drawText(
                                textLayoutResult = textLayout,
                                topLeft = Offset(
                                    center.x - textLayout.size.width / 2f,
                                    center.y - textLayout.size.height / 2f,
                                ),
                            )
                        }
                        CourtsideMaterials.isShuttleBright(shape.rgb) && shape.width >= 10.0 -> {
                            val auraRadius = weight + shuttleGlow
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(Color(0xFFFFF3B2).copy(alpha = 0.75f), Color(0xFFFFF3B2).copy(alpha = 0f)),
                                    center = origin,
                                    radius = auraRadius,
                                ),
                                radius = auraRadius,
                                center = origin,
                            )
                            drawCircle(color, weight, origin)
                        }
                        else -> drawCircle(color, weight, origin)
                    }
                } else {
                    path.reset()
                    path.moveTo(origin.x, origin.y)
                    for (i in 1 until shape.points.size) {
                        val p = shape.points[i]
                        path.lineTo(p.x.toFloat() * density, p.y.toFloat() * density)
                    }
                    if (weight == 0f) drawPath(path, color)
                    else drawPath(path, color, style = Stroke(width = weight, cap = StrokeCap.Round))
                }
            }
        }
        CourtsideMenu(
            options = CourtAngle.entries,
            selected = selectedAngle,
            name = "Court angle",
            title = { it.label },
            onSelect = { angle ->
                selectedAngle = angle
                yaw = angle.yaw
                elevation = angle.elevation
            },
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 8.dp, top = 4.dp),
        ) {
            Box(
                modifier = Modifier.size(44.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.11f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = VolleyaIcons.Rotate3D,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        ReplayCourtHud(
            rows = rows,
            replay = replay,
            positionSeconds = positionSeconds,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = gutter)
                .padding(bottom = VolleyaSpacing.rowGap),
        )
    }
}

@Composable
private fun ReplayCourtHud(
    rows: Int,
    replay: CourtReplay,
    positionSeconds: () -> Double,
    modifier: Modifier = Modifier,
) {
    val startingSides = LocalReplaySides.current
    val study = LocalCourtAnalysis.current
    val seconds = positionSeconds()
    val frame = replay.frameAt(seconds)
    val sides = startingSides?.atTime(study, seconds)
    val style = MaterialTheme.typography.labelSmall
    val gap = Arrangement.spacedBy(VolleyaSpacing.textGap)

    @Composable
    fun players(itemModifier: Modifier) {
        frame.nearLabel?.let {
            Text(
                "● ${ReplayLegend.label(it, sides?.near)}",
                color = if (frame.near == null) Color(0xFFD3D3D3) else Color(0xFFC2FC62),
                style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = itemModifier,
            )
        }
        frame.farLabel?.let {
            Text(
                "● ${ReplayLegend.label(it, sides?.far)}",
                color = if (frame.far == null) Color(0xFFD3D3D3) else Color(0xFFBA9BFF),
                style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = itemModifier,
            )
        }
    }

    @Composable
    fun heightLabel() {
        frame.shuttle?.let {
            Text(
                String.format(Locale.US, "≈ %.1f m high", it.y),
                color = Color(0xFFFFDC66), style = style, maxLines = 1, softWrap = false,
            )
        }
    }

    if (rows == 3) {
        Column(modifier, verticalArrangement = gap, horizontalAlignment = Alignment.CenterHorizontally) {
            players(Modifier)
            heightLabel()
        }
    } else {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(VolleyaSpacing.contentGap, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (rows == 1) {
                players(Modifier.weight(1f, fill = false))
            } else {
                Column(Modifier.weight(1f, fill = false), verticalArrangement = gap) { players(Modifier) }
            }
            heightLabel()
        }
    }
}

@Composable
internal fun ReplayStatus(replay: CourtReplay, positionSeconds: () -> Double, seek: (Double) -> Unit) {
    val seconds = positionSeconds()
    val frame = replay.frameAt(seconds)
    val fontScale = LocalDensity.current.fontScale
    val compactPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
    BoxWithConstraints(
        modifier = Modifier
            .courtsideContentWidth()
            .padding(horizontal = VolleyaSpacing.page, vertical = 12.dp),
    ) {
        val stackedNav = fontScale >= 1.3f || maxWidth < 310.dp
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CourtsideFlights(replay = replay, shot = frame.shot, seek = seek)
            if (replay.rallyCount > 0) {
                val index = replay.rallyIndex(seconds)
                val prevButton: @Composable () -> Unit = {
                    TextButton(
                        onClick = { seek(replay.rallyTime(index - 1, false)) },
                        enabled = index > 0,
                        contentPadding = compactPadding,
                    ) {
                        Text("‹ Rally", maxLines = 1, softWrap = false)
                    }
                }
                val reviewButton: @Composable () -> Unit = {
                    TextButton(
                        onClick = { seek(replay.rallyTime(index, true)) },
                        contentPadding = compactPadding,
                    ) {
                        Text(
                            "Review ${index + 1} / ${replay.rallyCount}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                val nextButton: @Composable () -> Unit = {
                    TextButton(
                        onClick = { seek(replay.rallyTime(index + 1, false)) },
                        enabled = index + 1 < replay.rallyCount,
                        contentPadding = compactPadding,
                    ) {
                        Text("Rally ›", maxLines = 1, softWrap = false)
                    }
                }
                if (stackedNav) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        reviewButton()
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            prevButton()
                            nextButton()
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        prevButton()
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            reviewButton()
                        }
                        nextButton()
                    }
                }
                remember(replay, index) { replay.rallyEnding(index) }?.let { ending ->
                    RallyEndingCard(ending, index, replay, seek)
                }
            }
            if (replay.shotCount > 0) {
                val shotLabel = if (frame.shot > 0) "Shot ${frame.shot} / ${replay.shotCount}" else "Between shots"
                val prevShotButton: @Composable () -> Unit = {
                    TextButton(
                        onClick = { seek(replay.adjacentShot(seconds, false)) },
                        contentPadding = compactPadding,
                    ) {
                        Text("Previous", maxLines = 1, softWrap = false)
                    }
                }
                val nextShotButton: @Composable () -> Unit = {
                    TextButton(
                        onClick = { seek(replay.adjacentShot(seconds, true)) },
                        contentPadding = compactPadding,
                    ) {
                        Text("Next", maxLines = 1, softWrap = false)
                    }
                }
                if (stackedNav) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(shotLabel, style = MaterialTheme.typography.bodyMedium)
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            prevShotButton()
                            nextShotButton()
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        prevShotButton()
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(
                                shotLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        nextShotButton()
                    }
                }
            }
            replay.originZone(frame.shot)?.let { zone ->
                Text("Estimated origin · $zone", style = MaterialTheme.typography.bodyMedium)
            }
            if (replay.shotCount > 0) {
                Text(
                    when {
                        frame.estimatedReceiver != null -> "Recovered flight · Ring shows estimated position"
                        frame.recovered -> "Recovered flight · Estimated from video"
                        frame.clearance != null -> String.format(Locale.US, "Estimated net clearance %.1f m · Single camera", frame.clearance)
                        frame.shot > 0 -> "Estimated flight · Single camera"
                        else -> "Shuttle hidden where tracking is uncertain."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun formatRateLabel(rate: Double): String = when (rate) {
    0.25 -> "0.25×"
    0.5 -> "0.5×"
    1.0 -> "1×"
    else -> String.format(Locale.US, "%g×", rate)
}

/** Cloud downloads and movement-only analyses can have no local video. */
@Composable
internal fun StandaloneReplay(
    replay: CourtReplay,
    stored: SkeletonStore.Stored? = null,
    initialTime: Double? = null,
    videoId: String? = null,
) {
    val review = LocalMatchReview.current
    var seconds by remember(replay) {
        mutableDoubleStateOf((initialTime ?: replay.openingTime).coerceIn(replay.start, replay.end))
    }
    var playing by remember(replay) { mutableStateOf(false) }
    var rate by remember { mutableDoubleStateOf(0.5) }
    val latestSeconds by rememberUpdatedState(seconds)

    LifecycleStartEffect(replay) { onStopOrDispose { playing = false } }
    DisposableEffect(review, videoId) {
        onDispose {
            if (videoId != null) review?.remember(latestSeconds, videoId)
        }
    }
    LaunchedEffect(playing, replay) {
        if (!playing) return@LaunchedEffect
        var before = withFrameNanos { it }
        while (playing) {
            val now = withFrameNanos { it }
            seconds = (seconds + (now - before) * 1e-9 * rate).coerceAtMost(replay.end)
            before = now
            if (seconds >= replay.end) playing = false
        }
    }
    val windowSize = courtsideWindowSize()
    val maxCourtHeight = (windowSize.height * 0.52f).coerceAtLeast(220.dp)
    val maxCourtSide = minOf(CourtsideMaxCourtWidth, maxCourtHeight)
    val transportPaddingH = if (windowSize.width > 0.dp && windowSize.width < 360.dp) 12.dp else VolleyaSpacing.page

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VolleyaSpacing.page),
            contentAlignment = Alignment.Center,
        ) {
            ReplayCourt(
                scene = replayScene(stored),
                replay = replay,
                positionSeconds = { seconds },
                modifier = Modifier
                    .widthIn(max = maxCourtSide)
                    .heightIn(max = maxCourtHeight)
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(16.dp)),
            )
        }
        Slider(
            value = seconds.toFloat(),
            onValueChange = { seconds = it.toDouble() },
            modifier = Modifier
                .courtsideContentWidth()
                .padding(horizontal = VolleyaSpacing.page)
                .semantics { contentDescription = "Replay position" },
            valueRange = replay.start.toFloat()..replay.end.toFloat(),
        )
        CourtsideTimes(
            currentSeconds = seconds,
            totalSeconds = replay.end,
            modifier = Modifier
                .courtsideContentWidth()
                .padding(horizontal = VolleyaSpacing.page),
        )
        Row(
            modifier = Modifier
                .courtsideContentWidth()
                .padding(horizontal = transportPaddingH, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) {
                        rate = if (rate == 1.0) 0.25 else rate * 2.0
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = formatRateLabel(rate),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(
                onClick = {
                    playing = false
                    seconds = replay.stepTime(seconds, -1)
                },
            ) {
                Icon(
                    imageVector = VolleyaIcons.BackwardFrame,
                    contentDescription = "Previous frame",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                    .clickable(role = Role.Button) {
                        if (seconds >= replay.end) seconds = replay.openingTime
                        playing = !playing
                    }
                    .semantics { contentDescription = if (playing) "Pause" else "Play" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (playing) VolleyaIcons.Pause else VolleyaIcons.Play,
                    contentDescription = null,
                    tint = VolleyaTheme.extended.onAccent,
                    modifier = Modifier.size(22.dp),
                )
            }
            IconButton(
                onClick = {
                    playing = false
                    seconds = replay.stepTime(seconds, 1)
                },
            ) {
                Icon(
                    imageVector = VolleyaIcons.ForwardFrame,
                    contentDescription = "Next frame",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = {
                    playing = false
                    seconds = replay.openingTime
                },
            ) {
                Icon(
                    imageVector = VolleyaIcons.Restart,
                    contentDescription = "Restart replay",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        ReplayStatus(replay, { seconds }) { playing = false; seconds = it }
    }
}

internal val LocalCourtAnalysis = staticCompositionLocalOf<com.badmintontracker.analysis.player.CourtAnalysis?> { null }
internal val LocalReplaySides = staticCompositionLocalOf<CourtSideNames?> { null }
internal val LocalRallyNotebook = staticCompositionLocalOf<RallyNotebook?> { null }

private fun timeRange(ending: RallyEnding) =
    String.format(Locale.US, "%.2f – %.2f s", ending.start, ending.finish)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RallyEndingCard(ending: RallyEnding, index: Int, replay: CourtReplay, seek: (Double) -> Unit) {
    val book = LocalRallyNotebook.current
    var saved by remember(book, ending.key) { mutableStateOf(book?.read(ending.key)) }
    var editing by remember(book, ending.key) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .courtsidePanel(inset = 0.dp, radius = 16.dp)
            .clickable(role = Role.Button) {
                seek(replay.rallyTime(index, true))
                editing = true
            }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Rally ending · " + timeRange(ending), style = MaterialTheme.typography.titleMedium)
            Text(
                saved?.summary ?: if (book == null) "See tracking details" else "Add your call",
                color = colors.primary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Icon(
            imageVector = VolleyaIcons.ChevronRight,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
        )
    }
    // Keep a hand correction while jumping between contacts in this rally.
    // It never edits either player profile or the coach's saved decision.
    val names = LocalReplaySides.current?.atTime(LocalCourtAnalysis.current, ending.finish)
    var hands by remember(replay, ending.key, names) { mutableStateOf(ContactHands(names?.nearArm, names?.farArm)) }
    if (!editing) return
    var draft by remember { mutableStateOf(saved ?: book?.blank()) }
    var failed by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = { editing = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .courtsideContentWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = VolleyaSpacing.page)
                .padding(bottom = 24.dp),
        ) {
            Text("Rally ${index + 1} · Ending", style = MaterialTheme.typography.titleLarge)
            Text("Estimated play · " + timeRange(ending), style = MaterialTheme.typography.bodyMedium)
            if (ending.nearZone != null || ending.farZone != null) {
                Text(
                    "Estimated feet at last tracked action",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 14.dp),
                )
                listOfNotNull(ending.nearZone, ending.farZone).forEach { Text(it) }
            } else {
                Text("No reliable foot position at the ending.", style = MaterialTheme.typography.bodySmall)
            }
            EndingChecks(ending, saved, book == null, hands) { time ->
                editing = false
                seek(time.coerceIn(replay.start, replay.end))
            }
            if (ending.contacts.isNotEmpty() || ending.videoContacts.isNotEmpty()) {
                ContactList(ending, hands, { hands = it }) { time ->
                    editing = false
                    seek(time.coerceIn(replay.start, replay.end))
                }
            }
            val call = draft
            if (call != null && book != null) {
                HorizontalDivider()
                for (question in call.questions) {
                    Text(
                        question.title,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (option in question.options) {
                            FilterChip(
                                selected = question.selected == option,
                                onClick = { draft = call.choose(question.title, option) },
                                label = { Text(option) },
                            )
                        }
                    }
                }
                if (call.canSave) Text(call.summary, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Your call stays on this phone. It does not change the score.",
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 10.dp),
                )
                if (failed) Text("Could not save. Reopen the match.", color = colors.error)
                Button(
                    enabled = call.canSave,
                    onClick = {
                        if (book.save(ending.key, call)) {
                            saved = call
                            editing = false
                        } else failed = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Save call") }
                if (saved != null) TextButton(onClick = {
                    if (book.clear(ending.key)) {
                        saved = null
                        editing = false
                    } else failed = true
                }) { Text("Remove my call") }
                MatchCallCheck(book, replay)
            }
            TextButton(onClick = { editing = false }) { Text("Cancel") }
        }
    }
}

private data class ContactHands(val near: RacketArm?, val far: RacketArm?, val expanded: Boolean = false)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContactList(
    ending: RallyEnding, hands: ContactHands, update: (ContactHands) -> Unit, jump: (Double) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val count = ending.contacts.size + ending.videoContacts.size
    TextButton(onClick = { update(hands.copy(expanded = !hands.expanded)) }) {
        Text(if (hands.expanded) "Hide contacts" else "Review possible contacts ($count)")
    }
    if (!hands.expanded) return
    val timeline = remember(ending, hands) { ContactTimeline(ending, hands.near, hands.far) }
    Text(timeline.instruction, style = type.bodySmall, color = colors.onSurfaceVariant)
    for (near in listOf(true, false)) {
        if (!timeline.needsHand(near)) continue
        val selected = if (near) hands.near else hands.far
        Text(
            if (near) "Near · Racket hand" else "Far · Racket hand",
            style = type.labelLarge,
            modifier = Modifier.padding(top = 10.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((arm, label) in listOf(RacketArm.LEFT to "Left", RacketArm.RIGHT to "Right", null to "Unsure")) {
                FilterChip(selected = arm == selected, onClick = {
                    update(if (near) hands.copy(near = arm) else hands.copy(far = arm))
                }, label = { Text(label) })
            }
        }
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceVariant,
        modifier = Modifier.padding(vertical = 8.dp),
    ) {
        Column {
            timeline.rows.forEachIndexed { i, contact ->
                val label = if (contact.start < contact.end) {
                    String.format(Locale.US, "%.2f–%.2f s", contact.start, contact.end)
                } else String.format(Locale.US, "%.2f s", contact.time)
                if (i > 0) HorizontalDivider()
                TextButton(
                    onClick = { jump(contact.time) },
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(contact.position, style = type.labelLarge, color = colors.onSurface)
                        Text(contact.detail, style = type.bodySmall, color = colors.onSurfaceVariant)
                    }
                    Text(label, style = type.labelLarge, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun EndingChecks(
    ending: RallyEnding, saved: RallyDecision?, readOnly: Boolean, hands: ContactHands, jump: (Double) -> Unit,
) {
    val cue = ending.cue
    val movement = ending.receiver
    // Keep the first call independent unless the coach chooses to see estimates.
    var reveal by remember(ending.key, saved, readOnly) { mutableStateOf(readOnly || saved != null) }
    if (!reveal || cue == null || cue.time != ending.finish) {
        TextButton(onClick = { jump(ending.finish) }) { Text("Jump to ending") }
    }
    ending.earlierFlight?.let { time ->
        TextButton(onClick = { jump(time) }) {
            Text(String.format(Locale.US, "Last 3D flight at %.2f s", time))
        }
    }
    if (!reveal) {
        if (cue != null || movement != null) TextButton(onClick = { reveal = true }) {
            Text(if (cue != null) "Show ending estimate" else "Show receiver estimate")
        }
        return
    }
    if (cue != null) {
        val review = remember(cue, movement, saved) { EndingReview(cue, movement, saved) }
        EstimateCard(
            review.headline, review.detail, review.suggestion,
            String.format(Locale.US, "Check frame at %.2f s", cue.time),
        ) { jump(cue.time) }
    }
    if (movement != null) {
        val review = remember(movement, saved) { PressureReview(movement, saved) }
        val label = ending.approachZone?.let { "Feet at approach · $it" }
        val contact = remember(ending, hands) { ContactTimeline(ending, hands.near, hands.far).receiverContact }
        EstimateCard(
            review.headline, listOfNotNull(contact, label, review.detail).joinToString("\n"),
            review.suggestion ?: review.comparison,
            String.format(Locale.US, "See approach at %.2f s", movement.arrival),
        ) { jump(movement.arrival) }
    }
}

@Composable
private fun EstimateCard(headline: String, detail: String, note: String?, label: String, jump: () -> Unit) {
    Surface(
        modifier = Modifier.padding(vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(headline, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium)
            note?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
            TextButton(onClick = jump) { Text(label) }
        }
    }
}

@Composable
private fun MatchCallCheck(book: RallyNotebook, replay: CourtReplay) {
    var show by remember(book, replay) { mutableStateOf(false) }
    if (!show) {
        TextButton(onClick = { show = true }) { Text("Compare saved calls") }
        return
    }
    var failed by remember(book, replay) { mutableStateOf(false) }
    val report by produceState<ReviewReport?>(null, book, replay) {
        value = book.compareCalls(replay)
        failed = value == null
    }
    HorizontalDivider()
    Text(
        "Match · Saved calls",
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(top = 14.dp),
    )
    val result = report
    if (result == null) {
        Text(if (failed) "Reopen this match to compare calls." else "Comparing saved calls…")
    } else {
        Text(result.outcomes.summary, style = MaterialTheme.typography.bodyMedium)
        Text("Receiver pressure", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
        Text(result.pressure.summary, style = MaterialTheme.typography.bodyMedium)
    }
}
