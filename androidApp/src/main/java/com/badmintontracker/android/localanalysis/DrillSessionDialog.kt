package com.badmintontracker.android.localanalysis

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.badmintontracker.android.drillstage.DrillStageView
import com.badmintontracker.android.drillstage.LiveStage
import com.badmintontracker.android.drillstage.StageCameras
import com.badmintontracker.android.drillstage.StageSpeed
import com.badmintontracker.android.drillstage.StageSteps
import com.badmintontracker.android.drillstage.rememberLiveStage
import com.badmintontracker.android.drillstage.rememberReduceMotion
import com.badmintontracker.android.ui.components.ConfirmDialog
import com.badmintontracker.android.ui.components.CourtsideHeading
import com.badmintontracker.android.ui.components.VolleyaButton
import com.badmintontracker.android.ui.components.VolleyaButtonVariant
import com.badmintontracker.android.ui.components.VolleyaStatTile
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.components.courtsideWindowSize
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.android.ui.theme.VolleyaTypeExtras
import com.badmintontracker.android.ui.theme.VolleyaVideoOverlay
import com.badmintontracker.shared.exercises.DrillCueEvent
import com.badmintontracker.shared.exercises.DrillEffort
import com.badmintontracker.shared.exercises.DrillPhase
import com.badmintontracker.shared.exercises.DrillProgressRepository
import com.badmintontracker.shared.exercises.DrillSessionState
import com.badmintontracker.shared.exercises.DrillWorkMode
import com.badmintontracker.shared.exercises.Exercise
import com.badmintontracker.shared.exercises.ExercisesCopy
import com.badmintontracker.shared.exercises.adjustPlanRest
import com.badmintontracker.shared.exercises.adjustPlanSets
import com.badmintontracker.shared.exercises.adjustPlanWork
import com.badmintontracker.shared.exercises.allDrillEfforts
import com.badmintontracker.shared.exercises.completeCurrentSet
import com.badmintontracker.shared.exercises.createDrillSessionWithPlan
import com.badmintontracker.shared.exercises.extendRest
import com.badmintontracker.shared.exercises.finishSessionEarly
import com.badmintontracker.shared.exercises.formatClockSeconds
import com.badmintontracker.shared.exercises.formatPlanSummary
import com.badmintontracker.shared.exercises.skipGetReady
import com.badmintontracker.shared.exercises.skipRest
import com.badmintontracker.shared.exercises.startDrillSession
import com.badmintontracker.shared.exercises.tickDrillSession
import com.badmintontracker.shared.exercises.toggleSessionPause
import com.badmintontracker.shared.prefs.RacketArm
import kotlinx.coroutines.delay

/**
 * Full-screen courtside guided drill runner supporting both timed interval
 * drills (auto Get Ready -> Work -> Rest) and self-paced rep/shuttle drills
 * (Complete Set -> auto Rest), with audio/haptic cues, keep-awake, and 1-tap
 * completion logging.
 */
@Composable
fun DrillSessionDialog(
    exercise: Exercise,
    racketArm: RacketArm?,
    playerId: String?,
    matchId: String?,
    drillProgress: DrillProgressRepository,
    onDismiss: () -> Unit,
    onSessionSaved: () -> Unit = {},
) {
    var state by remember(exercise.id) {
        mutableStateOf(
            createDrillSessionWithPlan(exercise, drillProgress.planForExercise(exercise)),
        )
    }
    var soundEnabled by remember { mutableStateOf(true) }
    var confirmExit by remember { mutableStateOf(false) }
    var selectedEffort by remember(exercise.id) { mutableStateOf(DrillEffort.SOLID) }
    var noteText by remember(exercise.id) { mutableStateOf("") }

    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val windowSize = courtsideWindowSize()
    val toneGenerator = remember {
        runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 80) }.getOrNull()
    }
    DisposableEffect(toneGenerator) {
        onDispose { runCatching { toneGenerator?.release() } }
    }

    val activeRunning = !state.paused &&
        (state.phase == DrillPhase.GET_READY || state.phase == DrillPhase.WORK || state.phase == DrillPhase.REST)
    DisposableEffect(view, activeRunning) {
        val previous = view.keepScreenOn
        if (activeRunning) view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }

    fun playCue(cue: DrillCueEvent) {
        if (cue == DrillCueEvent.NONE) return
        when (cue) {
            DrillCueEvent.COUNTDOWN_TICK -> {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                if (soundEnabled) runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 90) }
            }
            DrillCueEvent.WORK_START -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                if (soundEnabled) runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 220) }
            }
            DrillCueEvent.REST_START -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                if (soundEnabled) runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_ACK, 180) }
            }
            DrillCueEvent.SESSION_COMPLETE -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                if (soundEnabled) runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_PROMPT, 350) }
            }
            DrillCueEvent.NONE -> Unit
        }
    }

    LaunchedEffect(activeRunning, state.phase) {
        if (!activeRunning) return@LaunchedEffect
        while (true) {
            delay(1000L)
            val transition = tickDrillSession(state)
            state = transition.state
            playCue(transition.cue)
        }
    }

    fun requestClose() {
        val midWorkout = state.phase in setOf(DrillPhase.GET_READY, DrillPhase.WORK, DrillPhase.REST) &&
            (state.completedSets > 0 || state.elapsedSeconds >= 5)
        if (midWorkout) {
            confirmExit = true
        } else {
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = ::requestClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val live = rememberLiveStage(exercise.id, leftHanded = racketArm == RacketArm.LEFT)
        val reduceMotion = rememberReduceMotion()
        val onStage = state.phase != DrillPhase.SUMMARY
        SystemIcons(overStage = onStage)

        // Between sets the athlete rests too, and starts again with the work.
        LaunchedEffect(live, state.phase, state.paused) {
            if (state.phase == DrillPhase.SETUP) return@LaunchedEffect
            live.play(!reduceMotion && !state.paused && state.phase != DrillPhase.REST && onStage)
        }

        val soundToggle: @Composable () -> Unit = {
            StageCornerButton(
                icon = if (soundEnabled) VolleyaIcons.VolumeOn else VolleyaIcons.VolumeOff,
                label = "Sound",
                state = if (soundEnabled) "On" else "Off",
                onClick = { soundEnabled = !soundEnabled },
            )
        }

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            if (!onStage) {
                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    IconButton(onClick = ::requestClose, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onBackground)
                    }
                    SummaryStage(
                        exercise = exercise,
                        state = state,
                        selectedEffort = selectedEffort,
                        onSelectEffort = { selectedEffort = it },
                        noteText = noteText,
                        onNoteChange = { noteText = it },
                        onSave = {
                            drillProgress.recordSession(
                                exerciseId = exercise.id,
                                playerId = playerId,
                                matchId = matchId,
                                setsCompleted = state.completedSets,
                                setsTarget = state.plan.sets,
                                durationSeconds = state.elapsedSeconds,
                                effort = selectedEffort,
                                note = noteText,
                            )
                            onSessionSaved()
                            onDismiss()
                        },
                        onDiscard = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                }
                return@Surface
            }

            val setup = state.phase == DrillPhase.SETUP
            val stage: @Composable (Modifier) -> Unit = { stageModifier ->
                Box(stageModifier) {
                    val top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
                    DrillStageView(
                        live = live,
                        topInset = top + 4.dp,
                        dim = state.phase == DrillPhase.REST,
                        scrubber = setup,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Start))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        StageCornerButton(Icons.Default.Close, "Close", onClick = ::requestClose)
                        Spacer(Modifier.weight(1f))
                        if (setup) StageSpeed(live) else soundToggle()
                    }
                }
            }
            val words: @Composable (Modifier) -> Unit = { wordsModifier ->
                if (setup) SetupStage(
                    exercise = exercise,
                    live = live,
                    state = state,
                    onAdjustSets = { state = adjustPlanSets(state, it) },
                    onAdjustWork = { state = adjustPlanWork(state, it) },
                    onAdjustRest = { state = adjustPlanRest(state, it) },
                    onStart = {
                        drillProgress.savePlan(exercise.id, state.plan)
                        val next = startDrillSession(state)
                        state = next.state
                        playCue(next.cue)
                    },
                    modifier = wordsModifier,
                ) else ActiveStage(
                    exercise = exercise,
                    state = state,
                    windowSize = windowSize,
                    onSkipReady = {
                        val next = skipGetReady(state)
                        state = next.state
                        playCue(next.cue)
                    },
                    onCompleteSet = {
                        val next = completeCurrentSet(state)
                        state = next.state
                        playCue(next.cue)
                    },
                    onSkipRest = {
                        val next = skipRest(state)
                        state = next.state
                        playCue(next.cue)
                    },
                    onExtendRest = { state = extendRest(state, 15) },
                    onTogglePause = { state = toggleSessionPause(state) },
                    onFinishEarly = {
                        val next = finishSessionEarly(state)
                        state = next.state
                        playCue(next.cue)
                    },
                    modifier = wordsModifier,
                )
            }

            if (windowSize.width > windowSize.height && windowSize.width >= 560.dp) {
                Row(Modifier.fillMaxSize()) {
                    stage(Modifier.weight(1.15f).fillMaxHeight())
                    words(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End)),
                    )
                }
            } else {
                // The timer and its buttons need more of a small screen than the plan does.
                val share = if (setup) 0.54f else if (LocalDensity.current.fontScale >= 1.3f) 0.34f else 0.44f
                Column(Modifier.fillMaxSize()) {
                    stage(Modifier.fillMaxWidth().height(windowSize.height * share))
                    words(
                        Modifier
                            .weight(1f)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
                    )
                }
            }
        }
    }

    if (confirmExit) {
        ConfirmDialog(
            title = "End drill session?",
            message = "Your current sets will not be saved if you leave now.",
            confirmLabel = "End session",
            onConfirm = {
                confirmExit = false
                onDismiss()
            },
            onDismiss = { confirmExit = false },
        )
    }
}

/** The stage is dark in both themes and runs under the status bar, so the clock and battery turn light over it. */
@Composable
private fun SystemIcons(overStage: Boolean) {
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: return
    val lightTheme = !VolleyaTheme.extended.isDark
    LaunchedEffect(window, overStage, lightTheme) {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = lightTheme && !overStage
            isAppearanceLightNavigationBars = lightTheme
        }
    }
}

@Composable
private fun StageCornerButton(icon: ImageVector, label: String, state: String? = null, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(48.dp)
            .clickable(touch, indication = null, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = label
                if (state != null) stateDescription = state
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(VolleyaVideoOverlay.scrim)
                .indication(touch, ripple()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = VolleyaVideoOverlay.text, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun SetupStage(
    exercise: Exercise,
    live: LiveStage,
    state: DrillSessionState,
    onAdjustSets: (Int) -> Unit,
    onAdjustWork: (Int) -> Unit,
    onAdjustRest: (Int) -> Unit,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val plan = state.plan
    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .courtsideContentWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            StageCameras(live, Modifier.padding(top = 8.dp), gutter = COURT_GUTTER)
            Column(
                modifier = Modifier.padding(horizontal = COURT_GUTTER).padding(top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "${exercise.category.label} · ${exercise.focus.label}".uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = VolleyaTheme.extended.accentDark,
                )
                Text(
                    exercise.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    exercise.prescription,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    ExercisesCopy.STEPS_HEADING,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.semantics { heading() },
                )
                StageSteps(live, exercise.steps)
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DrillNote(ExercisesCopy.SETUP_LABEL, exercise.setup)
                DrillNote(ExercisesCopy.CUE_LABEL, exercise.coachingCue)
            }

            // Customizable volume steppers.
            val cardShape = RoundedCornerShape(VolleyaRadius.large)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant, cardShape)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, cardShape)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CourtsideHeading(
                    title = ExercisesCopy.PLAN_HEADING,
                    icon = VolleyaIcons.Timer,
                    tint = VolleyaTheme.extended.violet,
                )
                Text(
                    formatPlanSummary(plan),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                StepperRow(
                    label = "Sets",
                    valueText = "${plan.sets}",
                    onMinus = { onAdjustSets(-1) },
                    onPlus = { onAdjustSets(1) },
                    minusEnabled = plan.sets > 1,
                    plusEnabled = plan.sets < 15,
                )
                if (plan.mode == DrillWorkMode.TIMED) {
                    StepperRow(
                        label = "Work",
                        valueText = "${plan.workSeconds} s",
                        onMinus = { onAdjustWork(-5) },
                        onPlus = { onAdjustWork(5) },
                        minusEnabled = plan.workSeconds > 5,
                        plusEnabled = plan.workSeconds < 180,
                    )
                } else {
                    StepperRow(
                        label = "Target / set",
                        valueText = "${plan.targetReps} ${plan.repUnit}",
                        onMinus = { onAdjustWork(-1) },
                        onPlus = { onAdjustWork(1) },
                        minusEnabled = plan.targetReps > 1,
                        plusEnabled = plan.targetReps < 60,
                    )
                }
                StepperRow(
                    label = "Rest",
                    valueText = if (plan.restSeconds == 0) "Off" else "${plan.restSeconds} s",
                    onMinus = { onAdjustRest(-5) },
                    onPlus = { onAdjustRest(5) },
                    minusEnabled = plan.restSeconds > 0,
                    plusEnabled = plan.restSeconds < 120,
                )
            }

            Text(
                ExercisesCopy.STAGE_CREDITS,
                style = MaterialTheme.typography.bodySmall,
                color = VolleyaTheme.extended.textTertiary,
            )
            }
        }

        Box(
            modifier = Modifier
                .courtsideContentWidth()
                .padding(horizontal = COURT_GUTTER, vertical = 10.dp),
        ) {
            VolleyaButton(
                text = ExercisesCopy.START_SESSION,
                onClick = onStart,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun DrillNote(label: String, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = VolleyaTheme.extended.violet)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StepperRow(
    label: String,
    valueText: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    minusEnabled: Boolean,
    plusEnabled: Boolean,
) {
    val stacked = LocalDensity.current.fontScale >= 1.5f
    val controls: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            StepperButton("-", enabled = minusEnabled, onClick = onMinus)
            Text(
                text = valueText,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .widthIn(min = 72.dp)
                    .padding(horizontal = 4.dp),
                maxLines = 1,
                softWrap = false,
            )
            StepperButton("+", enabled = plusEnabled, onClick = onPlus)
        }
    }
    if (stacked) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                controls()
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            controls()
        }
    }
}

@Composable
private fun StepperButton(
    symbol: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val symbolSize = with(LocalDensity.current) { 18.dp.toSp() }
    Box(
        modifier = Modifier
            .size(48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .alpha(if (enabled) 1f else 0.35f)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.background, CircleShape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = symbol,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = symbolSize,
                    lineHeight = symbolSize,
                ),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun ActiveStage(
    exercise: Exercise,
    state: DrillSessionState,
    windowSize: DpSize,
    onSkipReady: () -> Unit,
    onCompleteSet: () -> Unit,
    onSkipRest: () -> Unit,
    onExtendRest: () -> Unit,
    onTogglePause: () -> Unit,
    onFinishEarly: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val plan = state.plan
    val isRest = state.phase == DrillPhase.REST
    val isReady = state.phase == DrillPhase.GET_READY
    val isTimedDisplay = isReady || isRest || plan.mode == DrillWorkMode.TIMED
    val density = LocalDensity.current
    val fontScale = density.fontScale
    val compactHeight = windowSize.height > 0.dp && windowSize.height < 720.dp
    val stackButtons = fontScale >= 1.3f || (windowSize.width > 0.dp && windowSize.width < 350.dp)

    Column(
        modifier = modifier.courtsideContentWidth().padding(horizontal = COURT_GUTTER),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Segmented set progress bar.
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (setIdx in 1..plan.sets) {
                val color = when {
                    setIdx <= state.completedSets -> MaterialTheme.colorScheme.primary
                    setIdx == state.currentSet && state.phase == DrillPhase.WORK ->
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.50f)
                    else -> MaterialTheme.colorScheme.outlineVariant
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(VolleyaRadius.pill))
                        .background(color),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = ExercisesCopy.setProgressLabel(state.currentSet, plan.sets),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatClockSeconds(state.elapsedSeconds),
                style = MaterialTheme.typography.labelSmall,
                color = VolleyaTheme.extended.textTertiary,
                maxLines = 1,
                softWrap = false,
            )
        }

        // Scrollable stage body so landscape phones and large font scales never clip
        // the timer ring or push controls off-screen.
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val minBodyHeight = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = minBodyHeight)
                    .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                Text(
                    text = "${ExercisesCopy.CUE_LABEL}: ${exercise.coachingCue}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = if (fontScale >= 1.3f) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )

                val phaseTitle = when {
                    state.paused -> "PAUSED"
                    isReady -> ExercisesCopy.GET_READY_LABEL
                    isRest -> "${ExercisesCopy.REST_LABEL} · NEXT SET ${state.currentSet + 1}"
                    else -> "${ExercisesCopy.WORK_LABEL} · SET ${state.currentSet} OF ${plan.sets}"
                }
                val phaseColor = when {
                    state.paused -> MaterialTheme.colorScheme.onSurfaceVariant
                    isRest -> VolleyaTheme.extended.warning
                    else -> VolleyaTheme.extended.accentDark
                }
                Text(
                    text = phaseTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = phaseColor,
                    textAlign = TextAlign.Center,
                )

                if (isTimedDisplay) {
                    val progress = if (state.phaseTotalSeconds > 0) {
                        state.remainingSeconds.toFloat() / state.phaseTotalSeconds.toFloat()
                    } else {
                        0f
                    }
                    val ringDiameter = if (compactHeight) 112.dp else 144.dp
                    // Sized proportionally to the fixed ring diameter so the clock
                    // stays centered inside the circle at 2.0x accessibility font scale.
                    val ringTextSize = with(density) { (ringDiameter * 0.23f).toSp() }
                    val ringColor = if (isRest) VolleyaTheme.extended.violet else MaterialTheme.colorScheme.primary
                    val trackColor = MaterialTheme.colorScheme.outlineVariant
                    Box(
                        modifier = Modifier.size(ringDiameter),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokeW = 8.dp.toPx()
                            drawArc(
                                color = trackColor,
                                startAngle = -90f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round),
                            )
                            drawArc(
                                color = ringColor,
                                startAngle = -90f,
                                sweepAngle = 360f * progress.coerceIn(0f, 1f),
                                useCenter = false,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round),
                            )
                        }
                        Text(
                            text = if (isReady) "${state.remainingSeconds}" else formatClockSeconds(state.remainingSeconds),
                            style = VolleyaTypeExtras.display.copy(
                                fontSize = ringTextSize,
                                lineHeight = ringTextSize * 1.08f,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                } else {
                    Text(
                        text = "${plan.targetReps}",
                        style = VolleyaTypeExtras.display,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = plan.repUnit,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Thumb-reachable bottom controls.
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when {
                isReady -> {
                    VolleyaButton(
                        text = "Start now",
                        onClick = onSkipReady,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                isRest -> {
                    VolleyaButton(
                        text = ExercisesCopy.SKIP_REST,
                        onClick = onSkipRest,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (stackButtons) {
                        VolleyaButton(
                            text = ExercisesCopy.ADD_REST_15,
                            onClick = onExtendRest,
                            variant = VolleyaButtonVariant.Secondary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        VolleyaButton(
                            text = if (state.paused) "Resume" else "Pause",
                            onClick = onTogglePause,
                            variant = VolleyaButtonVariant.Secondary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            VolleyaButton(
                                text = ExercisesCopy.ADD_REST_15,
                                onClick = onExtendRest,
                                variant = VolleyaButtonVariant.Secondary,
                                modifier = Modifier.weight(1f),
                            )
                            VolleyaButton(
                                text = if (state.paused) "Resume" else "Pause",
                                onClick = onTogglePause,
                                variant = VolleyaButtonVariant.Secondary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                plan.mode == DrillWorkMode.REPS -> {
                    VolleyaButton(
                        text = ExercisesCopy.completeSetButton(state.currentSet, plan.sets),
                        onClick = onCompleteSet,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (state.completedSets > 0) {
                        VolleyaButton(
                            text = ExercisesCopy.FINISH_EARLY,
                            onClick = onFinishEarly,
                            variant = VolleyaButtonVariant.Secondary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                else -> {
                    VolleyaButton(
                        text = if (state.paused) "Resume" else "Pause",
                        onClick = onTogglePause,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (stackButtons) {
                        VolleyaButton(
                            text = ExercisesCopy.COMPLETE_SET,
                            onClick = onCompleteSet,
                            variant = VolleyaButtonVariant.Secondary,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (state.completedSets > 0) {
                            VolleyaButton(
                                text = ExercisesCopy.FINISH_EARLY,
                                onClick = onFinishEarly,
                                variant = VolleyaButtonVariant.Secondary,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            VolleyaButton(
                                text = ExercisesCopy.COMPLETE_SET,
                                onClick = onCompleteSet,
                                variant = VolleyaButtonVariant.Secondary,
                                modifier = Modifier.weight(1f),
                            )
                            if (state.completedSets > 0) {
                                VolleyaButton(
                                    text = ExercisesCopy.FINISH_EARLY,
                                    onClick = onFinishEarly,
                                    variant = VolleyaButtonVariant.Secondary,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryStage(
    exercise: Exercise,
    state: DrillSessionState,
    selectedEffort: DrillEffort,
    onSelectEffort: (DrillEffort) -> Unit,
    noteText: String,
    onNoteChange: (String) -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stackStats = LocalDensity.current.fontScale >= 1.5f
    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .courtsideContentWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = COURT_GUTTER, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = VolleyaTheme.extended.onAccent,
                    modifier = Modifier.size(30.dp),
                )
            }
            Text(
                text = ExercisesCopy.SESSION_COMPLETE_TITLE,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = exercise.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            if (stackStats) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    VolleyaStatTile(
                        value = ExercisesCopy.setsCompletedStat(state.completedSets, state.plan.sets),
                        unit = "",
                        label = "Sets completed",
                        labelMaxLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    VolleyaStatTile(
                        value = formatClockSeconds(state.elapsedSeconds),
                        unit = "",
                        label = "Duration",
                        labelMaxLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    VolleyaStatTile(
                        value = ExercisesCopy.setsCompletedStat(state.completedSets, state.plan.sets),
                        unit = "",
                        label = "Sets completed",
                        labelMaxLines = 2,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    VolleyaStatTile(
                        value = formatClockSeconds(state.elapsedSeconds),
                        unit = "",
                        label = "Duration",
                        labelMaxLines = 2,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = ExercisesCopy.HOW_DID_IT_FEEL,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    allDrillEfforts.forEach { effort ->
                        val active = effort == selectedEffort
                        val shape = RoundedCornerShape(VolleyaRadius.pill)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(shape)
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                    shape,
                                )
                                .border(
                                    1.dp,
                                    if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                    shape,
                                )
                                .semantics { selected = active }
                                .clickable(role = Role.RadioButton) { onSelectEffort(effort) }
                                .padding(horizontal = 6.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = effort.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (active) VolleyaTheme.extended.onAccent
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = noteText,
                onValueChange = { if (it.length <= 160) onNoteChange(it) },
                placeholder = {
                    Text(
                        ExercisesCopy.NOTE_PLACEHOLDER,
                        style = MaterialTheme.typography.bodySmall,
                        color = VolleyaTheme.extended.textTertiary,
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(VolleyaRadius.small),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = VolleyaTheme.extended.bgInput,
                    unfocusedContainerColor = VolleyaTheme.extended.bgInput,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    focusedTextColor = MaterialTheme.colorScheme.onBackground,
                    unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Column(
            modifier = Modifier
                .courtsideContentWidth()
                .padding(horizontal = COURT_GUTTER, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            VolleyaButton(
                text = ExercisesCopy.SAVE_SESSION,
                onClick = onSave,
                modifier = Modifier.fillMaxWidth(),
            )
            VolleyaButton(
                text = ExercisesCopy.DISCARD_SESSION,
                onClick = onDiscard,
                variant = VolleyaButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
