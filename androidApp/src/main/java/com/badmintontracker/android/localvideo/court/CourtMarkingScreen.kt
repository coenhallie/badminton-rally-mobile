package com.badmintontracker.android.localvideo.court

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import com.badmintontracker.android.localanalysis.Model
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.badmintontracker.android.localanalysis.AnalysisTarget
import com.badmintontracker.android.localanalysis.MetricSelector
import com.badmintontracker.android.ui.components.ErrorBanner
import com.badmintontracker.android.ui.components.LARGE_FONT_SCALE
import com.badmintontracker.android.ui.components.VolleyaButton
import com.badmintontracker.android.ui.components.VolleyaButtonVariant
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.components.courtsideWindowSize
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.shared.analytics.METRIC_PICKER_LINE
import com.badmintontracker.shared.local.AnalysisMetric
import com.badmintontracker.shared.local.DeviceThroughput
import com.badmintontracker.shared.localvideo.LocalVideoLimits
import com.badmintontracker.shared.localvideo.court.CourtFinderStatus
import com.badmintontracker.shared.localvideo.court.CourtMarkingSpec
import com.badmintontracker.shared.localvideo.court.CourtMarkingState
import com.badmintontracker.shared.localvideo.court.CourtPoint
import com.badmintontracker.shared.model.CourtKeypoints
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Setting a video up for analysis, as two steps.
 *
 * Step one is the 12-point court calibration, behavior-identical to desktop
 * CourtSetup.vue: same point order/labels/colors, same overlays, same
 * display->source-pixel mapping. Mobile-only affordance: pinch-zoom/pan (never
 * changes the output). Step two is what the run should produce.
 *
 * The two were one screen, and the Rally Setup mock is what says they are not:
 * a portrait video, twelve markers, a court legend, three metric options with
 * their own time costs and two action buttons do not co-exist on a phone
 * without something being pushed off. Split, each step is a page with one
 * question on it and one button that answers it.
 *
 * Deliberately two steps of one route rather than two routes. The keypoints,
 * the frame count and the frame rate are all read from the same decoded frame
 * and all needed by step two; a second destination would either re-decode the
 * video or carry them through the back stack, and starting an analysis would
 * have to pop twice. See AuthGate's Route.CourtMarking, whose single
 * popBackStack is load-bearing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourtMarkingScreen(
    vm: CourtMarkingViewModel,
    throughput: DeviceThroughput,
    onStartAnalysis: (CourtKeypoints, AnalysisTarget, Set<AnalysisMetric>) -> Unit,
    onBack: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var savedStep by rememberSaveable { mutableStateOf(SetupStep.Mapping) }
    // Full replay needs both movement and retained joints. Respect explicit
    // choices on restore, and keep the clips-only path for builds without pose.
    // Probe the bundled asset off the main thread so initial composition never blocks on I/O.
    val appContext = LocalContext.current.applicationContext
    val hasPoseAsset by produceState<Boolean?>(initialValue = null, key1 = appContext) {
        value = withContext(Dispatchers.IO) {
            runCatching { appContext.assets.open(Model.POSE.asset).use { true } }.getOrDefault(false)
        }
    }
    var userEditedMetrics by rememberSaveable { mutableStateOf(false) }
    var metrics by rememberSaveable(
        saver = listSaver(
            save = { it.value.map(AnalysisMetric::name) },
            restore = { mutableStateOf(it.map(AnalysisMetric::valueOf).toSet()) },
        ),
    ) {
        mutableStateOf(setOf(AnalysisMetric.RALLY_CLIPS))
    }
    LaunchedEffect(hasPoseAsset) {
        if (!userEditedMetrics && hasPoseAsset == true) {
            metrics = AnalysisMetric.entries.toSet()
        }
    }

    // A restored step cannot outrank the marking it was reached from. The step
    // survives process death in the saved-state bundle and the twelve points do
    // not: the view model holds them and has no SavedStateHandle, so a phone
    // that reclaims the process while step two is open comes back to an empty
    // marking. Deriving the step rather than trusting the saved one means the
    // second page can never be drawn over one, where either Analyse button
    // would have taken toCourtKeypoints()'s incomplete check straight to a
    // crash.
    val marking = state.marking
    val step = if (marking?.isComplete == true) savedStep else SetupStep.Mapping
    // ... and the saved step is put back whenever the marking is not complete,
    // not only read past. Deriving alone left Options saved under the empty
    // marking the process came back to, so the moment it became complete again
    // (the opening find answering, or a twelfth tap) the screen jumped to step
    // two without the coach having seen the court or pressed Continue.
    LaunchedEffect(marking?.isComplete) {
        if (marking?.isComplete != true) savedStep = SetupStep.Mapping
    }

    val hasUnsavedMarks = step == SetupStep.Mapping &&
        marking != null &&
        marking.points.isNotEmpty() &&
        !state.showsSavedMarks
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }

    // The system back gesture unwinds step 2 first, and asks before discarding
    // manually placed points on step 1.
    BackHandler(enabled = step == SetupStep.Options || hasUnsavedMarks) {
        when {
            step == SetupStep.Options -> savedStep = SetupStep.Mapping
            hasUnsavedMarks -> showDiscardDialog = true
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { StepTitle(step) },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            when {
                                step == SetupStep.Options -> savedStep = SetupStep.Mapping
                                hasUnsavedMarks -> showDiscardDialog = true
                                else -> onBack()
                            }
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = { StepDots(step) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        // No scrolling at this level. Each step owns its own scrolling region
        // and pins its buttons outside it, so the button that ends a step is
        // always on screen, portrait videos and long metric lists included.
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            val error = state.error
            when {
                error != null -> Column(
                    modifier = Modifier.fillMaxWidth().padding(PagePadding),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ErrorBanner(error)
                    VolleyaButton(
                        text = "Retry",
                        onClick = vm::retry,
                        variant = VolleyaButtonVariant.Primary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                marking == null -> Column(
                    modifier = Modifier.fillMaxWidth().padding(48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator()
                    Text(
                        "Loading video frame…",
                        style = MaterialTheme.typography.bodySmall,
                        color = VolleyaTheme.extended.textTertiary,
                    )
                }
                step == SetupStep.Mapping -> MappingStep(
                    vm = vm,
                    marking = marking,
                    frame = state.frame,
                    showsSavedMarks = state.showsSavedMarks,
                    status = state.status,
                    canContinue = state.canContinue,
                    onContinue = {
                        vm.onContinue()
                        savedStep = SetupStep.Options
                    },
                )
                else -> OptionsStep(
                    videoWidth = marking.videoWidth,
                    videoHeight = marking.videoHeight,
                    frames = state.frameCount,
                    fps = state.fps,
                    throughput = throughput,
                    metrics = metrics,
                    onToggle = { metric ->
                        userEditedMetrics = true
                        metrics = if (metric in metrics) metrics - metric else metrics + metric
                    },
                    onStart = { target -> onStartAnalysis(marking.toCourtKeypoints(), target, metrics) },
                )
            }
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            title = { Text("Discard court marks?") },
            text = {
                Text(
                    "You've placed ${marking?.points?.size ?: 0} of ${CourtMarkingSpec.TOTAL} court points. " +
                        "Leaving now will discard them.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onBack()
                    },
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) { Text("Keep marking") }
            },
        )
    }
}

/** Which of the two setup steps is on screen. */
private enum class SetupStep(val title: String, val label: String) {
    Mapping("Court mapping", "Step 1 of 2"),
    Options("Analysis", "Step 2 of 2"),
}

/** The bar's two lines: what this step is, and where it sits in the pair. */
@Composable
private fun StepTitle(step: SetupStep) {
    val largeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE
    if (largeFont) {
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Text(
                step.title,
                style = MaterialTheme.typography.titleSmall.copy(
                    lineHeight = MaterialTheme.typography.titleSmall.fontSize * 1.1f,
                ),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                step.label,
                style = MaterialTheme.typography.labelSmall.copy(
                    lineHeight = MaterialTheme.typography.labelSmall.fontSize * 1.1f,
                ),
                color = VolleyaTheme.extended.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        Column {
            Text(
                step.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                step.label,
                style = MaterialTheme.typography.bodySmall,
                color = VolleyaTheme.extended.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The mock's pair of bars, the reached ones in the accent. */
@Composable
private fun StepDots(step: SetupStep) {
    Row(
        modifier = Modifier.padding(end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        SetupStep.entries.forEach { s ->
            Box(
                Modifier
                    .size(width = 18.dp, height = 3.dp)
                    .clip(RoundedCornerShape(VolleyaRadius.pill))
                    .background(
                        if (s.ordinal <= step.ordinal) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline,
                    ),
            )
        }
    }
}

// --- Step one: the twelve points ---------------------------------------------

@Composable
private fun ColumnScope.MappingStep(
    vm: CourtMarkingViewModel,
    marking: CourtMarkingState,
    frame: android.graphics.Bitmap?,
    showsSavedMarks: Boolean,
    status: CourtFinderStatus,
    canContinue: Boolean,
    onContinue: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var prevCount by remember { mutableIntStateOf(marking.points.size) }
    var prevStatus by remember { mutableStateOf(status) }
    LaunchedEffect(marking.points.size, status) {
        val newCount = marking.points.size
        when {
            status == CourtFinderStatus.ALIGNED && prevStatus != CourtFinderStatus.ALIGNED ->
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            newCount == prevCount + 1 ->
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        prevCount = newCount
        prevStatus = status
    }
    val windowSize = courtsideWindowSize()
    val isCompactLandscape = windowSize.width > windowSize.height && windowSize.height < 520.dp

    if (isCompactLandscape) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = PagePadding),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1.2f)
                    .fillMaxHeight()
                    .padding(bottom = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                FrameWithOverlay(vm = vm, marking = marking, frame = frame)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
            ) {
                MappingGuidance(
                    vm = vm,
                    marking = marking,
                    showsSavedMarks = showsSavedMarks,
                    status = status,
                    horizontalPadding = 0.dp,
                )
            }
        }
    } else {
        // The frame takes the height its own aspect ratio asks for and no more,
        // capped at most of the region so a portrait video cannot squeeze the
        // guidance out; the guidance takes what is left and scrolls. Neither can
        // push the button off screen, which was the original bug: everything here
        // was unweighted, the total exceeded the screen once the metric selector
        // was added, and the second action button was clipped away under the
        // navigation bar. The selector has its own page now.
        //
        // Whatever height is left over collects between the guidance and the
        // button, the way the mock's own `margin-top: auto` collects it, rather
        // than being split above and below a floating frame.
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val frameMax = maxHeight * FRAME_MAX_SHARE
            Column(Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = frameMax)
                        .padding(horizontal = PagePadding),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    FrameWithOverlay(vm = vm, marking = marking, frame = frame)
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    Column(modifier = Modifier.courtsideContentWidth()) {
                        MappingGuidance(
                            vm = vm,
                            marking = marking,
                            showsSavedMarks = showsSavedMarks,
                            status = status,
                            horizontalPadding = PagePadding,
                        )
                    }
                }
            }
        }
    }

    // Drawn whatever the count, and disabled until the twelve are down, rather
    // than appearing on the twelfth tap: a button that materialises under a
    // finger is how the wrong thing gets pressed, and toCourtKeypoints()
    // throws on an incomplete marking. Disabled too while the finder works:
    // its answer would replace the marks under the options step.
    VolleyaButton(
        text = "Continue",
        onClick = onContinue,
        variant = VolleyaButtonVariant.Primary,
        enabled = canContinue,
        modifier = Modifier
            .courtsideContentWidth()
            .padding(horizontal = PagePadding)
            .padding(bottom = 16.dp),
    )
}

@Composable
private fun MappingGuidance(
    vm: CourtMarkingViewModel,
    marking: CourtMarkingState,
    showsSavedMarks: Boolean,
    status: CourtFinderStatus,
    horizontalPadding: Dp,
) {
    val stackEditButtons = LocalDensity.current.fontScale >= LARGE_FONT_SCALE
    InstructionRow(marking, status, horizontalPadding = horizontalPadding)
    PlacementProgress(placed = marking.points.size, horizontalPadding = horizontalPadding)
    // Said above the guide, not below it: over saved marks the guide is
    // telling him to tap landmarks that are already down, and this is the
    // line that explains why they are. Which note wins is shared with iOS.
    val note = status.screenNote(marking, showsSavedMarks)
    if (note != null) SetupNote(note, Modifier.padding(horizontal = horizontalPadding))
    SchematicCourtGuide(
        nextIndex = marking.nextIndex,
        placedCount = marking.points.size,
        horizontalPadding = horizontalPadding,
    )

    // Find court on a row of its own, not a third beside Undo and
    // Clear: a third of a 360dp phone leaves its label about 51dp
    // inside the button's padding, and "Find court" is 74dp at the
    // default font scale. Undo and Clear stack vertically at >= 1.5x font scale.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (stackEditButtons) {
            VolleyaButton(
                text = "Undo",
                onClick = vm::onUndo,
                variant = VolleyaButtonVariant.Secondary,
                enabled = marking.points.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            )
            VolleyaButton(
                text = "Clear",
                onClick = vm::onClear,
                variant = VolleyaButtonVariant.Secondary,
                enabled = marking.points.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                VolleyaButton(
                    text = "Undo",
                    onClick = vm::onUndo,
                    variant = VolleyaButtonVariant.Secondary,
                    enabled = marking.points.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                )
                VolleyaButton(
                    text = "Clear",
                    onClick = vm::onClear,
                    variant = VolleyaButtonVariant.Secondary,
                    enabled = marking.points.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
        VolleyaButton(
            text = CourtMarkingSpec.FIND_COURT,
            onClick = vm::onFindCourt,
            variant = VolleyaButtonVariant.Secondary,
            enabled = !status.isBusy,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** A line about this video or its marks, on either step. It never blocks the button under it. */
@Composable
private fun SetupNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = VolleyaTheme.extended.textTertiary,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
    )
}

@Composable
private fun InstructionRow(
    marking: CourtMarkingState,
    status: CourtFinderStatus,
    horizontalPadding: Dp = PagePadding,
) {
    val selected = marking.selected
    val largeFont = LocalDensity.current.fontScale >= LARGE_FONT_SCALE
    val instructionContent: @Composable (Modifier) -> Unit = { contentModifier ->
        val busyLine = status.busyLine
        if (busyLine != null) {
            // The finder is looking at the frame. It stands in for the
            // instruction only while it works: a tap that places or moves a
            // point wins over its answer and brings the instruction back.
            Row(
                modifier = contentModifier,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = busyLine,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
        } else if (selected != null) {
            // The same swatch as the placing instruction: the ring on the
            // frame and this line name the same point.
            PointInstruction(
                text = CourtMarkingSpec.moveInstruction(selected),
                index = selected,
                modifier = contentModifier,
            )
        } else if (!marking.isComplete) {
            // Named, and with the point's own colour beside it: twelve
            // landmarks with names as close as "Service Near-Left" and
            // "Service Far-Left" are told apart by which one the app is
            // asking for.
            PointInstruction(
                text = "Tap: ${CourtMarkingSpec.fullLabels[marking.nextIndex]}",
                index = marking.nextIndex,
                modifier = contentModifier,
            )
        } else {
            Text(
                text = "All points placed",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = contentModifier,
            )
        }
    }

    if (largeFont) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding)
                .padding(top = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            instructionContent(Modifier.fillMaxWidth())
            Text(
                text = "${marking.points.size} / ${CourtMarkingSpec.TOTAL} points",
                style = MaterialTheme.typography.bodySmall,
                color = VolleyaTheme.extended.textTertiary,
            )
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding)
                .padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            instructionContent(Modifier.weight(1f))
            Text(
                text = "${marking.points.size} / ${CourtMarkingSpec.TOTAL} points",
                style = MaterialTheme.typography.bodySmall,
                color = VolleyaTheme.extended.textTertiary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * An instruction about the point at [index]: its colour as a swatch, the
 * words in the heading colour.
 *
 * The words used to be drawn in the point's colour, and five of the twelve
 * (Bottom-Left's yellow, Center-Near's white, the lime, green and cyan) are
 * unreadable on the light theme's white page. The swatch keeps the colour
 * telling the coach which point is meant, ringed in the schematic's grey so
 * the white and yellow ones still show. It sits on the first line, not the
 * middle of the block, when a long label wraps.
 */
@Composable
private fun PointInstruction(text: String, index: Int, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.titleLarge
    // Centred on the first line's capitals, as iOS centres it: the swatch's
    // centre sits half a cap height above the first baseline. The line box's
    // centre is lower, by the room it keeps for descenders.
    val density = LocalDensity.current
    val typeface = LocalFontFamilyResolver.current.resolve(
        fontFamily = style.fontFamily,
        fontWeight = style.fontWeight ?: FontWeight.Normal,
    ).value as? android.graphics.Typeface
    val capHeight = remember(typeface, style.fontSize, density) {
        val paint = android.graphics.Paint().apply {
            this.typeface = typeface
            textSize = with(density) { style.fontSize.toPx() }
        }
        val bounds = android.graphics.Rect()
        paint.getTextBounds("H", 0, 1, bounds)
        bounds.height()
    }
    Row(modifier = modifier) {
        Box(
            Modifier
                .alignBy { it.measuredHeight / 2 + capHeight / 2 }
                .size(INSTRUCTION_SWATCH)
                .clip(CircleShape)
                .background(Color(CourtMarkingSpec.colors[index]))
                .border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant, CircleShape),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = style,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.alignBy(FirstBaseline),
        )
    }
}

/** The mock's hairline bar under the count: how much of the marking is done. */
@Composable
private fun PlacementProgress(placed: Int, horizontalPadding: Dp = PagePadding) {
    val shape = RoundedCornerShape(VolleyaRadius.pill)
    val animatedProgress by animateFloatAsState(
        targetValue = (placed.toFloat() / CourtMarkingSpec.TOTAL).coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "courtMarkingProgress",
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .padding(top = 12.dp)
            .height(3.dp)
            .clip(shape)
            .background(VolleyaTheme.extended.bgTertiary),
    ) {
        Box(
            Modifier
                .fillMaxWidth(animatedProgress)
                .fillMaxHeight()
                .clip(shape)
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

@Composable
private fun FrameWithOverlay(
    vm: CourtMarkingViewModel,
    marking: CourtMarkingState,
    frame: android.graphics.Bitmap?,
) {
    // MutableState (not plain values) so the pointerInput(Unit) closures below
    // always read fresh values instead of stale captures.
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var layoutSize by remember { mutableStateOf(IntSize.Zero) }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Wrap the decoded bitmap once per frame so pinch-zoom/pan never re-wraps it.
    val frameBitmap = remember(frame) { frame?.asImageBitmap() }
    val markerLabelFontFamily = MaterialTheme.typography.labelSmall.fontFamily
    // Pre-measure every short label once outside Canvas.onDraw; drawPlacedPoints
    // counter-scales each label by 1/zoom around its marker centre.
    val markerLabels = remember(textMeasurer, markerLabelFontFamily) {
        val style = TextStyle(
            fontFamily = markerLabelFontFamily,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = Color.Black,
        )
        CourtMarkingSpec.shortLabels.map { textMeasurer.measure(it, style) }
    }
    // Once per marking, not per pinch frame: it fits a homography.
    val courtLines = remember(marking) { marking.courtLines() }

    // aspectRatio inside bounded constraints picks the largest fitting box:
    // width-limited for landscape videos, height-limited for portrait ones.
    Box(
        modifier = Modifier
            .aspectRatio(marking.videoWidth.toFloat() / marking.videoHeight.toFloat())
            // The mock's rounded frame. clip, not clipToBounds: the corners are
            // the point, and the zoom transform below is clipped by both alike.
            .clip(RoundedCornerShape(VolleyaRadius.large))
            .onSizeChanged { layoutSize = it }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 6f)
                    val effectiveZoom = newScale / scale
                    // Zoom around the gesture centroid, then apply the pan.
                    offset = centroid - (centroid - offset) * effectiveZoom + pan
                    scale = newScale
                    if (scale == 1f) offset = Offset.Zero
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { tap ->
                    // Inverse of the graphicsLayer transform (origin top-left).
                    val x = (tap.x - offset.x) / scale
                    val y = (tap.y - offset.y) / scale
                    if (x in 0f..layoutSize.width.toFloat() && y in 0f..layoutSize.height.toFloat()) {
                        // A point's reach (22dp) and the selected point's
                        // cancel (6dp) are that far on screen at any zoom, so
                        // in the un-zoomed layout pixels x and y are in, they
                        // shrink as the frame is zoomed in.
                        vm.onTap(
                            x,
                            y,
                            layoutSize.width.toFloat(),
                            layoutSize.height.toFloat(),
                            hitRadius = CourtMarkingSpec.SELECT_RADIUS.dp.toPx() / scale,
                            cancelRadius = CourtMarkingSpec.CANCEL_RADIUS.dp.toPx() / scale,
                        )
                    }
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        ) {
            if (frameBitmap != null) {
                Image(
                    bitmap = frameBitmap,
                    contentDescription = "Video frame for court mapping",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCourtGuide()
                // The court drawn through the twelve marks, once there are
                // twelve: a mark off its paint shows as a line off the court's
                // line, which is easier to see than a dot slightly off. The
                // corner rectangle says less and would sit on top of it.
                if (courtLines.isEmpty()) {
                    drawCornerRectangle(marking)
                } else {
                    drawCourtLines(courtLines, marking, scale)
                }
                drawPlacedPoints(marking, scale, density.density, markerLabels)
                drawSelection(marking, scale)
            }
        }
    }
}

// --- Step two: what the run should produce ------------------------------------

@Composable
private fun ColumnScope.OptionsStep(
    videoWidth: Int,
    videoHeight: Int,
    frames: Int,
    fps: Double,
    throughput: DeviceThroughput,
    metrics: Set<AnalysisMetric>,
    onToggle: (AnalysisMetric) -> Unit,
    onStart: (AnalysisTarget) -> Unit,
) {
    // There is no frame on this step, so nothing has to flex: the page is a
    // plain scrolling column with the two actions pinned under it.
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
    ) {
        Column(
            modifier = Modifier
                .courtsideContentWidth()
                .padding(horizontal = PagePadding),
        ) {
            Spacer(Modifier.height(16.dp))
            var showCapabilities by rememberSaveable { mutableStateOf(false) }
            val questionGlyphSize = with(LocalDensity.current) { 14.dp.toSp() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "What to analyze",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                // On the header rather than on either button: the question it
                // answers is "what is the difference between these two", which is
                // about the pair, and hanging it off one of them would imply the
                // other needed no explanation.
                // A drawn glyph rather than an icon: the core Material set has no
                // question mark, and Info's "i" answers a different question. The
                // 48dp box meets the minimum touch target, and the ring keeps it
                // reading as a control rather than as stray punctuation.
                IconButton(
                    onClick = { showCapabilities = true },
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .border(1.dp, VolleyaTheme.extended.textTertiary, CircleShape)
                            .semantics { contentDescription = "What each run produces" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "?",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = questionGlyphSize,
                                lineHeight = questionGlyphSize,
                            ),
                            color = VolleyaTheme.extended.textTertiary,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (showCapabilities) {
                CapabilitySheet(onDismiss = { showCapabilities = false })
            }
            Text(
                METRIC_PICKER_LINE,
                style = MaterialTheme.typography.bodySmall,
                color = VolleyaTheme.extended.textTertiary,
                modifier = Modifier.padding(top = 8.dp),
            )
            LocalVideoLimits.lowResolutionNote(videoWidth, videoHeight)?.let { SetupNote(it) }
            MetricSelector(
                frames = frames,
                fps = fps,
                selected = metrics,
                throughput = throughput,
                onToggle = onToggle,
                modifier = Modifier.padding(top = 22.dp),
            )
            Spacer(Modifier.height(16.dp))
        }
    }

    // Two buttons rather than one with a toggle: the point is to run the same
    // video through both pipelines back to back and compare, and a toggle adds
    // a step to every comparison.
    Column(
        modifier = Modifier
            .courtsideContentWidth()
            .padding(horizontal = PagePadding)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        VolleyaButton(
            text = AnalysisTarget.Cloud.label,
            onClick = { onStart(AnalysisTarget.Cloud) },
            variant = VolleyaButtonVariant.Primary,
            modifier = Modifier.fillMaxWidth(),
        )
        VolleyaButton(
            text = AnalysisTarget.Device.label,
            onClick = { onStart(AnalysisTarget.Device) },
            variant = VolleyaButtonVariant.Secondary,
            enabled = metrics.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// --- Frame overlay drawing (desktop drawCourtGuide / drawOverlay parity) -----

private val GuideGreen = Color(0x3322C55E)
private val ConnectGreen = Color(0x9922C55E)
private val GuideDashEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f))
private val CornerDashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 4f))
private val MarkerColors = CourtMarkingSpec.colors.map(::Color)

/** Semi-transparent dashed guide: court rect at 15% margins, net, service, center lines. */
private fun DrawScope.drawCourtGuide() {
    val w = size.width
    val h = size.height
    val margin = 0.15f
    val x1 = w * margin
    val y1 = h * margin
    val x2 = w * (1 - margin)
    val y2 = h * (1 - margin)

    fun line(a: Offset, b: Offset) =
        drawLine(GuideGreen, a, b, strokeWidth = 1.dp.toPx(), pathEffect = GuideDashEffect)

    // Court rectangle
    line(Offset(x1, y1), Offset(x2, y1))
    line(Offset(x2, y1), Offset(x2, y2))
    line(Offset(x2, y2), Offset(x1, y2))
    line(Offset(x1, y2), Offset(x1, y1))
    // Net line
    line(Offset(x1, h / 2), Offset(x2, h / 2))
    // Service lines (60% between boundary and net, like desktop)
    val serviceY1 = y1 + (h / 2 - y1) * 0.6f
    val serviceY2 = y2 - (y2 - h / 2) * 0.6f
    line(Offset(x1, serviceY1), Offset(x2, serviceY1))
    line(Offset(x1, serviceY2), Offset(x2, serviceY2))
    // Center line
    line(Offset(w / 2, serviceY1), Offset(w / 2, serviceY2))
}

/** Dashed rectangle connecting the first 4 corners once placed (desktop parity). */
private fun DrawScope.drawCornerRectangle(marking: CourtMarkingState) {
    if (marking.points.size < 4) return
    val toDisplay = displayFactor(marking)
    val corners = marking.points.take(4).map { Offset(it.x * toDisplay.x, it.y * toDisplay.y) }
    for (i in corners.indices) {
        drawLine(
            ConnectGreen,
            corners[i],
            corners[(i + 1) % corners.size],
            strokeWidth = 2.dp.toPx(),
            pathEffect = CornerDashEffect,
        )
    }
}

/**
 * The court's lines through the marks, [lines] in source pixels. 2dp on
 * screen at any zoom, like the markers: a stroke that grew with the zoom
 * would cover the paint it is there to be compared with. In the fixed
 * [CourtMarkingSpec.COURT_LINE_COLOR], not the theme's green, which vanishes
 * on a green court.
 */
private fun DrawScope.drawCourtLines(
    lines: List<Pair<CourtPoint, CourtPoint>>,
    marking: CourtMarkingState,
    zoom: Float,
) {
    val toDisplay = displayFactor(marking)
    val width = 2.dp.toPx() / zoom
    for ((a, b) in lines) {
        drawLine(
            CourtLineColor,
            Offset(a.x * toDisplay.x, a.y * toDisplay.y),
            Offset(b.x * toDisplay.x, b.y * toDisplay.y),
            strokeWidth = width,
        )
    }
}

/** The ring on the point a tap picked up to move, clear of its 10dp marker at any zoom. */
private fun DrawScope.drawSelection(marking: CourtMarkingState, zoom: Float) {
    val i = marking.selected ?: return
    val p = marking.points.getOrNull(i) ?: return
    val toDisplay = displayFactor(marking)
    drawCircle(
        CourtLineColor,
        radius = 16.dp.toPx() / zoom,
        center = Offset(p.x * toDisplay.x, p.y * toDisplay.y),
        style = Stroke(width = 3.dp.toPx() / zoom),
    )
}

private fun DrawScope.drawPlacedPoints(
    marking: CourtMarkingState,
    zoom: Float,
    density: Float,
    markerLabels: List<TextLayoutResult>,
) {
    val toDisplay = displayFactor(marking)
    // Constant on-screen size regardless of pinch-zoom (markers are presentation only).
    val radius = 10f * density / zoom
    // A complete marking is being checked against the paint, and twelve
    // labelled 10dp markers at phone width bury each other and the lines
    // they mark. Each point is a small dot then, except the one picked up to
    // move, which keeps its full marker and label under the ring. Drawn last,
    // so it sits over any dot it overlaps.
    val selected = marking.selected.takeIf { marking.isComplete }
    if (marking.isComplete) {
        val dot = COMPLETE_DOT_RADIUS * density / zoom
        val dotStroke = Stroke(width = COMPLETE_DOT_RING * density / zoom)
        marking.points.forEachIndexed { i, p ->
            if (i == selected) return@forEachIndexed
            val center = Offset(p.x * toDisplay.x, p.y * toDisplay.y)
            drawCircle(MarkerColors[i], dot, center)
            drawCircle(Color.Black, dot, center, style = dotStroke)
        }
    }
    val markerStroke = Stroke(width = 2f * density / zoom)
    val inverseZoom = 1f / zoom
    marking.points.forEachIndexed { i, p ->
        if (marking.isComplete && i != selected) return@forEachIndexed
        val center = Offset(p.x * toDisplay.x, p.y * toDisplay.y)
        drawCircle(MarkerColors[i], radius, center)
        drawCircle(Color.Black, radius, center, style = markerStroke)
        val label = markerLabels[i]
        scale(scale = inverseZoom, pivot = center) {
            drawText(
                label,
                topLeft = Offset(center.x - label.size.width / 2f, center.y - label.size.height / 2f),
            )
        }
    }
}

/** Source-pixel -> display-pixel factors for the frame box. */
private fun DrawScope.displayFactor(marking: CourtMarkingState) =
    Offset(size.width / marking.videoWidth, size.height / marking.videoHeight)

// --- Schematic court guide (replaces desktop's 280px MiniCourt side panel) ---

// Real court proportions from badminton-tracker homography.ts.
private const val COURT_W = 6.1f
private const val COURT_L = 13.4f
private const val SERVICE_LINE = 1.98f

private val schematicPositions: List<Pair<Float, Float>> = listOf(
    0f to 0f, COURT_W to 0f, COURT_W to COURT_L, 0f to COURT_L,               // TL TR BR BL
    0f to COURT_L / 2, COURT_W to COURT_L / 2,                                // NL NR
    0f to COURT_L / 2 - SERVICE_LINE, COURT_W to COURT_L / 2 - SERVICE_LINE,  // SNL SNR
    0f to COURT_L / 2 + SERVICE_LINE, COURT_W to COURT_L / 2 + SERVICE_LINE,  // SFL SFR
    COURT_W / 2 to COURT_L / 2 - SERVICE_LINE, COURT_W / 2 to COURT_L / 2 + SERVICE_LINE, // CTN CTF
)

@Composable
private fun SchematicCourtGuide(
    nextIndex: Int,
    placedCount: Int,
    horizontalPadding: Dp = PagePadding,
) {
    val outline = MaterialTheme.colorScheme.outline
    // Not `outline`: the court lines' grey is 1.3:1 on the light theme's white
    // page, which is enough to suggest a line and not enough to hold a marker
    // whose own fill is white. onSurfaceVariant reads against both pages.
    val ring = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .padding(top = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(
            modifier = Modifier
                .height(SCHEMATIC_HEIGHT)
                .width(SCHEMATIC_HEIGHT * (COURT_W / COURT_L)),
        ) {
            val px = size.width / COURT_W
            fun at(pos: Pair<Float, Float>) = Offset(pos.first * px, pos.second * px)

            // Court outline + lines
            drawRect(outline, style = Stroke(width = 1.dp.toPx()))
            drawLine(outline, at(0f to COURT_L / 2), at(COURT_W to COURT_L / 2), 1.dp.toPx())
            drawLine(
                outline,
                at(0f to COURT_L / 2 - SERVICE_LINE),
                at(COURT_W to COURT_L / 2 - SERVICE_LINE),
                1.dp.toPx(),
            )
            drawLine(
                outline,
                at(0f to COURT_L / 2 + SERVICE_LINE),
                at(COURT_W to COURT_L / 2 + SERVICE_LINE),
                1.dp.toPx(),
            )
            drawLine(
                outline,
                at(COURT_W / 2 to COURT_L / 2 - SERVICE_LINE),
                at(COURT_W / 2 to COURT_L / 2 + SERVICE_LINE),
                1.dp.toPx(),
            )

            schematicPositions.forEachIndexed { i, pos ->
                val placed = i < placedCount
                val isNext = i == nextIndex
                val r = if (isNext) 6.dp.toPx() else 3.5f.dp.toPx()
                val color = Color(CourtMarkingSpec.colors[i])
                val shown = if (placed || isNext) color else color.copy(alpha = 0.35f)
                drawCircle(shown, r, at(pos))
                // Every marker is ringed, and in a grey that reads on both
                // pages rather than black. Two of the twelve come from desktop
                // as white and light grey, and Center-Near - the white one -
                // was invisible on the light theme's white surface; a black
                // ring would have been as invisible on the dark one. The next
                // point is still told apart by its size.
                drawCircle(
                    ring.copy(alpha = if (placed || isNext) 1f else 0.35f),
                    r,
                    at(pos),
                    style = Stroke(1.dp.toPx()),
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        // The order sentence only while points remain: beside a complete
        // marking (a found court, restored marks) there is no order left.
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CourtMarkingSpec.guideLines(placedCount).forEach { line ->
                Text(
                    line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// --- Frame extraction ---------------------------------------------------------

/** Desktop parity: the frame at t=0.1s (avoids a black first frame), source resolution. */
suspend fun loadFirstFrame(context: Context, uri: Uri): CourtFrame =
    withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val bmp = retriever.getFrameAtTime(100_000L, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: error("Couldn't extract video frame")
            val fps = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                ?.toDoubleOrNull()
                ?.takeIf { it > 0 }
                ?: DEFAULT_FPS
            val durationMs = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            CourtFrame(
                frame = bmp,
                width = bmp.width,
                height = bmp.height,
                fps = fps,
                frameCount = (durationMs / 1000.0 * fps).toInt(),
            )
        } finally {
            retriever.release()
        }
    }

/** Only when the container does not say; most do. */
private const val DEFAULT_FPS = 30.0

/** [CourtMarkingSpec.COURT_LINE_COLOR]: the court's lines and the selection ring. */
private val CourtLineColor = Color(CourtMarkingSpec.COURT_LINE_COLOR)

/** A point's dot on a complete marking, radius and ring width in dp, at any zoom. */
private const val COMPLETE_DOT_RADIUS = 5f
private const val COMPLETE_DOT_RING = 1.5f

/** The swatch before an instruction that names a point. */
private val INSTRUCTION_SWATCH = 10.dp

/** The mock's page margin, and the app's elsewhere. */
private val PagePadding = 24.dp

/**
 * The legend's court. Smaller than the 160dp it was: it shares the guidance
 * area with the instruction, the progress bar and the edit buttons, and
 * that area is now what is left after the frame.
 */
private val SCHEMATIC_HEIGHT = 128.dp

/**
 * The most of the step the frame may take.
 *
 * Only a portrait video ever reaches it: a landscape one is width-limited well
 * under this. The remainder is the guidance's, which scrolls, so the cap is
 * what stops a tall video from pushing the instruction and the point count out
 * of sight.
 */
private const val FRAME_MAX_SHARE = 0.62f
