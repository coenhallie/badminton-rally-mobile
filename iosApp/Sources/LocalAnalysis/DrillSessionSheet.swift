import AudioToolbox
import Shared
import SwiftUI
import UIKit

/// Full-screen courtside guided drill runner supporting timed interval drills
/// (auto Get Ready -> Work -> Rest) and self-paced rep/shuttle drills
/// (Complete Set -> auto Rest), with audio/haptic cues, `KeepAwake`, and 1-tap
/// completion logging. Port of androidApp's `DrillSessionDialog`.
struct DrillSessionSheet: View {
    let exercise: Exercise
    let racketArm: RacketArm?
    let playerId: String?
    let matchId: String?
    let drillProgress: DrillProgressRepository
    var onSessionSaved: (() -> Void)? = nil

    @Environment(\.dismiss) private var dismiss
    @Environment(KeepAwake.self) private var keepAwake: KeepAwake?

    @State private var state: DrillSessionState
    @State private var soundEnabled = true
    @State private var confirmExit = false
    @State private var selectedEffort: DrillEffort = .solid
    @State private var noteText = ""
    @State private var awakeId = UUID()
    @State private var live: LiveStage
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize

    init(
        exercise: Exercise,
        racketArm: RacketArm?,
        playerId: String?,
        matchId: String?,
        drillProgress: DrillProgressRepository,
        onSessionSaved: (() -> Void)? = nil
    ) {
        self.exercise = exercise
        self.racketArm = racketArm
        self.playerId = playerId
        self.matchId = matchId
        self.drillProgress = drillProgress
        self.onSessionSaved = onSessionSaved
        let initialPlan = drillProgress.planForExercise(exercise: exercise)
        _state = State(initialValue: DrillSessionKt.createDrillSessionWithPlan(exercise: exercise, plan: initialPlan))
        _live = State(
            initialValue: LiveStage(
                exerciseId: exercise.id,
                leftHanded: racketArm == .left,
                playing: !UIAccessibility.isReduceMotionEnabled
            )
        )
    }

    private var onStage: Bool { state.phase != .summary }
    private var setup: Bool { state.phase == .setup }

    /// Between sets the athlete rests too, and starts again with the work.
    private var athleteMoves: Bool {
        !reduceMotion && !state.paused && (state.phase == .getReady || state.phase == .work)
    }

    private var activeRunning: Bool {
        !state.paused && (state.phase == .getReady || state.phase == .work || state.phase == .rest)
    }

    private struct TimerKey: Equatable {
        let running: Bool
        let phase: DrillPhase
    }

    var body: some View {
        Group {
            if onStage {
                stageAndWords
            } else {
                VStack(spacing: 0) {
                    Button(action: requestClose) {
                        Image(systemName: "xmark")
                            .imageScale(.medium)
                            .foregroundStyle(Volleya.textHeading)
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Close")
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 4)
                    summaryStage
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Volleya.bg)
        .statusBarHidden(onStage)
        .onChange(of: athleteMoves) { _, moves in
            if !setup { live.play(moves) }
        }
        .onChange(of: activeRunning, initial: true) { _, running in
            if running {
                keepAwake?.boardAppeared(awakeId)
            } else {
                keepAwake?.boardDisappeared(awakeId)
            }
        }
        .onDisappear {
            keepAwake?.boardDisappeared(awakeId)
        }
        .task(id: TimerKey(running: activeRunning, phase: state.phase)) {
            guard activeRunning else { return }
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                guard !Task.isCancelled else { break }
                let next = DrillSessionKt.tickDrillSession(state: state)
                state = next.state
                playCue(next.cue)
            }
        }
        .alert("End drill session?", isPresented: $confirmExit) {
            Button("End session", role: .destructive) { dismiss() }
            Button("Keep going", role: .cancel) {}
        } message: {
            Text("Your current sets will not be saved if you leave now.")
        }
    }

    /// The drill on top, edge to edge, and what goes with it underneath.
    private var stageAndWords: some View {
        GeometryReader { space in
            let whole = space.size.height + space.safeAreaInsets.top + space.safeAreaInsets.bottom
            // The timer and its buttons need more of a small screen than the plan does.
            let share = setup ? 0.54 : typeSize >= .xxxLarge ? 0.34 : 0.44
            VStack(spacing: 0) {
                ZStack(alignment: .top) {
                    DrillStageView(
                        live: live,
                        topInset: space.safeAreaInsets.top + 4,
                        dim: state.phase == .rest,
                        scrubber: setup
                    )
                    HStack {
                        StageCornerButton(symbol: "xmark", label: "Close", action: requestClose)
                        Spacer()
                        if setup {
                            StageSpeed(live: live)
                        } else {
                            StageCornerButton(
                                symbol: soundEnabled ? "speaker.wave.2.fill" : "speaker.slash.fill",
                                label: "Sound",
                                value: soundEnabled ? "On" : "Off"
                            ) { soundEnabled.toggle() }
                        }
                    }
                    .padding(.horizontal, 10)
                    .padding(.top, space.safeAreaInsets.top + 4)
                }
                .frame(height: whole * share)
                if setup {
                    setupStage
                } else {
                    activeStage
                }
            }
            .ignoresSafeArea(edges: .top)
        }
    }

    private var setupStage: some View {
        let plan = state.plan
        return VStack(spacing: 0) {
            ScrollView {
                StageCameras(live: live)
                    .padding(.top, 8)
                VStack(alignment: .leading, spacing: 20) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("\(exercise.category.label) · \(exercise.focus.label)".uppercased())
                            .volleyaType(VolleyaType.labelSmall)
                            .foregroundStyle(Volleya.accentDark)
                        Text(exercise.title)
                            .volleyaType(VolleyaType.headlineMedium)
                            .foregroundStyle(Volleya.textHeading)
                            .accessibilityAddTraits(.isHeader)
                        Text(exercise.prescription)
                            .volleyaType(VolleyaType.bodyMedium)
                            .foregroundStyle(Volleya.textSecondary)
                    }

                    VStack(alignment: .leading, spacing: 4) {
                        Text(ExercisesCopy.shared.STEPS_HEADING)
                            .volleyaType(VolleyaType.titleMedium)
                            .foregroundStyle(Volleya.textHeading)
                            .accessibilityAddTraits(.isHeader)
                        StageSteps(live: live, steps: exercise.steps)
                    }

                    VStack(alignment: .leading, spacing: 10) {
                        note(ExercisesCopy.shared.SETUP_LABEL, exercise.setup)
                        note(ExercisesCopy.shared.CUE_LABEL, exercise.coachingCue)
                    }

                    VStack(alignment: .leading, spacing: 12) {
                        CourtsideHeading(title: ExercisesCopy.shared.PLAN_HEADING, icon: "timer", tint: Courtside.violet)
                        Text(DrillSessionKt.formatPlanSummary(plan: plan))
                            .volleyaType(VolleyaType.titleMedium)
                            .foregroundStyle(Volleya.textHeading)

                        StepperRow(
                            label: "Sets",
                            valueText: "\(plan.sets)",
                            minusEnabled: plan.sets > 1,
                            plusEnabled: plan.sets < 15,
                            onMinus: { state = DrillSessionKt.adjustPlanSets(state: state, delta: -1) },
                            onPlus: { state = DrillSessionKt.adjustPlanSets(state: state, delta: 1) }
                        )

                        if plan.mode == .timed {
                            StepperRow(
                                label: "Work",
                                valueText: "\(plan.workSeconds) s",
                                minusEnabled: plan.workSeconds > 5,
                                plusEnabled: plan.workSeconds < 180,
                                onMinus: { state = DrillSessionKt.adjustPlanWork(state: state, delta: -5) },
                                onPlus: { state = DrillSessionKt.adjustPlanWork(state: state, delta: 5) }
                            )
                        } else {
                            StepperRow(
                                label: "Target / set",
                                valueText: "\(plan.targetReps) \(plan.repUnit)",
                                minusEnabled: plan.targetReps > 1,
                                plusEnabled: plan.targetReps < 60,
                                onMinus: { state = DrillSessionKt.adjustPlanWork(state: state, delta: -1) },
                                onPlus: { state = DrillSessionKt.adjustPlanWork(state: state, delta: 1) }
                            )
                        }

                        StepperRow(
                            label: "Rest",
                            valueText: plan.restSeconds == 0 ? "Off" : "\(plan.restSeconds) s",
                            minusEnabled: plan.restSeconds > 0,
                            plusEnabled: plan.restSeconds < 120,
                            onMinus: { state = DrillSessionKt.adjustPlanRest(state: state, delta: -5) },
                            onPlus: { state = DrillSessionKt.adjustPlanRest(state: state, delta: 5) }
                        )
                    }
                    .padding(16)
                    .background(Volleya.bgSecondary, in: RoundedRectangle(cornerRadius: VolleyaRadius.large))
                    .overlay(
                        RoundedRectangle(cornerRadius: VolleyaRadius.large)
                            .stroke(Volleya.border, lineWidth: 1)
                    )

                    Text(ExercisesCopy.shared.STAGE_CREDITS)
                        .volleyaType(VolleyaType.bodySmall)
                        .foregroundStyle(Volleya.textTertiary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, VolleyaGutter.page)
                .padding(.top, 8)
                .padding(.bottom, 16)
            }

            Button(ExercisesCopy.shared.START_SESSION) {
                drillProgress.savePlan(exerciseId: exercise.id, plan: state.plan)
                let next = DrillSessionKt.startDrillSession(state: state)
                state = next.state
                playCue(next.cue)
            }
            .buttonStyle(PrimaryButtonStyle())
            .padding(.horizontal, VolleyaGutter.page)
            .padding(.vertical, 10)
        }
    }

    private func note(_ label: String, _ text: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label)
                .volleyaType(VolleyaType.labelMedium)
                .foregroundStyle(Courtside.violet)
            Text(text)
                .volleyaType(VolleyaType.bodyMedium)
                .foregroundStyle(Volleya.textSecondary)
        }
    }

    /// A small phone gets a smaller clock, and very large text scrolls.
    private var activeStage: some View {
        ViewThatFits(in: .vertical) {
            activeWords(clock: 144)
            activeWords(clock: 104)
            ScrollView { activeWords(clock: 104) }
        }
    }

    private func activeWords(clock: CGFloat) -> some View {
        let plan = state.plan
        let isRest = state.phase == .rest
        let isReady = state.phase == .getReady
        let isTimedDisplay = isReady || isRest || plan.mode == .timed

        let phaseTitle: String = {
            if state.paused { return "PAUSED" }
            if isReady { return ExercisesCopy.shared.GET_READY_LABEL }
            if isRest { return "\(ExercisesCopy.shared.REST_LABEL) · NEXT SET \(state.currentSet + 1)" }
            return "\(ExercisesCopy.shared.WORK_LABEL) · SET \(state.currentSet) OF \(plan.sets)"
        }()
        let phaseColor: Color = {
            if state.paused { return Volleya.textSecondary }
            if isRest { return Volleya.warning }
            return Volleya.accentDark
        }()

        return VStack(spacing: 0) {
            // Segmented set progress bar.
            HStack(spacing: 6) {
                ForEach(1...Int(plan.sets), id: \.self) { setIdx in
                    let color: Color = {
                        if setIdx <= Int(state.completedSets) { return Volleya.accent }
                        if setIdx == Int(state.currentSet) && state.phase == .work {
                            return Volleya.accent.opacity(0.50)
                        }
                        return Volleya.border
                    }()
                    Capsule()
                        .fill(color)
                        .frame(height: 6)
                }
            }
            .padding(.top, 16)

            HStack {
                Text(ExercisesCopy.shared.setProgressLabel(currentSet: state.currentSet, totalSets: plan.sets))
                    .volleyaType(VolleyaType.labelSmall)
                    .foregroundStyle(Volleya.textSecondary)
                Spacer()
                Text(DrillSessionKt.formatClockSeconds(seconds: state.elapsedSeconds))
                    .volleyaType(VolleyaType.labelSmall)
                    .foregroundStyle(Volleya.textTertiary)
            }
            .padding(.top, 6)

            Text("\(ExercisesCopy.shared.CUE_LABEL): \(exercise.coachingCue)")
                .volleyaType(VolleyaType.bodySmall)
                .foregroundStyle(Volleya.textSecondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 10)

            Spacer(minLength: 12)

            VStack(spacing: 12) {
                Text(phaseTitle)
                    .volleyaType(VolleyaType.labelSmall)
                    .foregroundStyle(phaseColor)

                if isTimedDisplay {
                    let progress: CGFloat = state.phaseTotalSeconds > 0
                        ? CGFloat(state.remainingSeconds) / CGFloat(state.phaseTotalSeconds)
                        : 0
                    let ringColor = isRest ? (Courtside.enabled ? Courtside.violet : Volleya.warning) : Volleya.accent
                    ZStack {
                        Circle()
                            .stroke(Volleya.border, lineWidth: 8)
                        Circle()
                            .trim(from: 0, to: max(0, min(1, progress)))
                            .stroke(ringColor, style: StrokeStyle(lineWidth: 8, lineCap: .round))
                            .rotationEffect(.degrees(-90))
                        Text(isReady ? "\(state.remainingSeconds)" : DrillSessionKt.formatClockSeconds(seconds: state.remainingSeconds))
                            .volleyaFixedType(VolleyaType.display.at(size: clock * 0.28))
                            .foregroundStyle(Volleya.textHeading)
                    }
                    .frame(width: clock, height: clock)
                } else {
                    VStack(spacing: 2) {
                        Text("\(plan.targetReps)")
                            .volleyaType(VolleyaType.display)
                            .foregroundStyle(Volleya.textHeading)
                        Text(plan.repUnit)
                            .volleyaType(VolleyaType.titleMedium)
                            .foregroundStyle(Volleya.textSecondary)
                    }
                }
            }

            Spacer(minLength: 12)

            VStack(spacing: 10) {
                if isReady {
                    Button("Start now") {
                        let next = DrillSessionKt.skipGetReady(state: state)
                        state = next.state
                        playCue(next.cue)
                    }
                    .buttonStyle(PrimaryButtonStyle())
                } else if isRest {
                    Button(ExercisesCopy.shared.SKIP_REST) {
                        let next = DrillSessionKt.skipRest(state: state)
                        state = next.state
                        playCue(next.cue)
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    HStack(spacing: 10) {
                        Button(ExercisesCopy.shared.ADD_REST_15) {
                            state = DrillSessionKt.extendRest(state: state, extraSeconds: 15)
                        }
                        .buttonStyle(SecondaryPillButtonStyle())
                        Button(state.paused ? "Resume" : "Pause") {
                            state = DrillSessionKt.toggleSessionPause(state: state)
                        }
                        .buttonStyle(SecondaryPillButtonStyle())
                    }
                } else if plan.mode == .reps {
                    Button(ExercisesCopy.shared.completeSetButton(currentSet: state.currentSet, totalSets: plan.sets)) {
                        let next = DrillSessionKt.completeCurrentSet(state: state)
                        state = next.state
                        playCue(next.cue)
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    if state.completedSets > 0 {
                        Button(ExercisesCopy.shared.FINISH_EARLY) {
                            let next = DrillSessionKt.finishSessionEarly(state: state)
                            state = next.state
                            playCue(next.cue)
                        }
                        .buttonStyle(SecondaryPillButtonStyle())
                    }
                } else {
                    Button(state.paused ? "Resume" : "Pause") {
                        state = DrillSessionKt.toggleSessionPause(state: state)
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    HStack(spacing: 10) {
                        Button(ExercisesCopy.shared.COMPLETE_SET) {
                            let next = DrillSessionKt.completeCurrentSet(state: state)
                            state = next.state
                            playCue(next.cue)
                        }
                        .buttonStyle(SecondaryPillButtonStyle())
                        if state.completedSets > 0 {
                            Button(ExercisesCopy.shared.FINISH_EARLY) {
                                let next = DrillSessionKt.finishSessionEarly(state: state)
                                state = next.state
                                playCue(next.cue)
                            }
                            .buttonStyle(SecondaryPillButtonStyle())
                        }
                    }
                }
            }
            .padding(.bottom, 16)
        }
        .padding(.horizontal, VolleyaGutter.page)
    }

    private var summaryStage: some View {
        VStack(spacing: 0) {
            ScrollView {
                VStack(spacing: 16) {
                    ZStack {
                        Circle()
                            .fill(Volleya.accent)
                            .frame(width: 56, height: 56)
                        Image(systemName: "checkmark")
                            .imageScale(.large)
                            .foregroundStyle(Volleya.onAccent)
                    }
                    .padding(.top, 12)

                    Text(ExercisesCopy.shared.SESSION_COMPLETE_TITLE)
                        .volleyaType(VolleyaType.headlineMedium)
                        .foregroundStyle(Volleya.textHeading)

                    Text(exercise.title)
                        .volleyaType(VolleyaType.bodyMedium)
                        .foregroundStyle(Volleya.textSecondary)
                        .multilineTextAlignment(.center)

                    HStack(spacing: 8) {
                        VolleyaStatTile(
                            value: ExercisesCopy.shared.setsCompletedStat(
                                completed: state.completedSets,
                                target: state.plan.sets
                            ),
                            unit: "",
                            label: "Sets completed"
                        )
                        VolleyaStatTile(
                            value: DrillSessionKt.formatClockSeconds(seconds: state.elapsedSeconds),
                            unit: "",
                            label: "Duration"
                        )
                    }

                    VStack(alignment: .leading, spacing: 8) {
                        Text(ExercisesCopy.shared.HOW_DID_IT_FEEL)
                            .volleyaType(VolleyaType.labelSmall)
                            .foregroundStyle(Volleya.textSecondary)
                        HStack(spacing: 8) {
                            ForEach(DrillSessionKt.allDrillEfforts, id: \.self) { effort in
                                let active = effort == selectedEffort
                                Button {
                                    selectedEffort = effort
                                } label: {
                                    Text(effort.label)
                                        .volleyaType(VolleyaType.labelMedium)
                                        .foregroundStyle(active ? Volleya.onAccent : Volleya.textSecondary)
                                        .frame(maxWidth: .infinity)
                                        .padding(.vertical, 10)
                                        .background(active ? Volleya.accent : Volleya.bgSecondary, in: Capsule())
                                        .overlay(
                                            Capsule().stroke(active ? Volleya.accent : Volleya.border, lineWidth: 1)
                                        )
                                }
                                .buttonStyle(.plain)
                                .accessibilityAddTraits(active ? .isSelected : [])
                            }
                        }
                    }

                    TextField(ExercisesCopy.shared.NOTE_PLACEHOLDER, text: $noteText)
                        .volleyaType(VolleyaType.bodySmall)
                        .foregroundStyle(Volleya.textHeading)
                        .padding(12)
                        .background(Volleya.bgInput, in: RoundedRectangle(cornerRadius: VolleyaRadius.small))
                        .overlay(
                            RoundedRectangle(cornerRadius: VolleyaRadius.small)
                                .stroke(Volleya.border, lineWidth: 1)
                        )
                        .onChange(of: noteText) { _, value in
                            if value.count > 160 { noteText = String(value.prefix(160)) }
                        }
                }
                .padding(.horizontal, VolleyaGutter.page)
            }

            VStack(spacing: 10) {
                Button(ExercisesCopy.shared.SAVE_SESSION) {
                    drillProgress.recordSession(
                        exerciseId: exercise.id,
                        playerId: playerId,
                        matchId: matchId,
                        setsCompleted: state.completedSets,
                        setsTarget: state.plan.sets,
                        durationSeconds: state.elapsedSeconds,
                        effort: selectedEffort,
                        note: noteText
                    )
                    onSessionSaved?()
                    dismiss()
                }
                .buttonStyle(PrimaryButtonStyle())

                Button(ExercisesCopy.shared.DISCARD_SESSION) {
                    dismiss()
                }
                .buttonStyle(SecondaryPillButtonStyle())
            }
            .padding(.horizontal, VolleyaGutter.page)
            .padding(.vertical, 16)
        }
    }

    private func requestClose() {
        let midWorkout = (state.phase == .getReady || state.phase == .work || state.phase == .rest)
            && (state.completedSets > 0 || state.elapsedSeconds >= 5)
        if midWorkout {
            confirmExit = true
        } else {
            dismiss()
        }
    }

    private func playCue(_ cue: DrillCueEvent) {
        switch cue {
        case .none:
            return
        case .countdownTick:
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
            if soundEnabled { AudioServicesPlaySystemSound(1104) }
        case .workStart:
            UIImpactFeedbackGenerator(style: .medium).impactOccurred()
            if soundEnabled { AudioServicesPlaySystemSound(1057) }
        case .restStart:
            UIImpactFeedbackGenerator(style: .soft).impactOccurred()
            if soundEnabled { AudioServicesPlaySystemSound(1052) }
        case .sessionComplete:
            UINotificationFeedbackGenerator().notificationOccurred(.success)
            if soundEnabled { AudioServicesPlaySystemSound(1025) }
        }
    }
}

private struct StepperRow: View {
    let label: String
    let valueText: String
    let minusEnabled: Bool
    let plusEnabled: Bool
    let onMinus: () -> Void
    let onPlus: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            Text(label)
                .volleyaType(VolleyaType.bodyMedium)
                .foregroundStyle(Volleya.textSecondary)
                .frame(maxWidth: .infinity, alignment: .leading)
            StepperCircleButton(symbol: "-", enabled: minusEnabled, action: onMinus)
            Text(valueText)
                .volleyaType(VolleyaType.titleMedium)
                .foregroundStyle(Volleya.textHeading)
                .frame(width: 108)
                .lineLimit(1)
                .truncationMode(.tail)
            StepperCircleButton(symbol: "+", enabled: plusEnabled, action: onPlus)
        }
    }
}

private struct StepperCircleButton: View {
    let symbol: String
    let enabled: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(symbol)
                .volleyaType(VolleyaType.titleLarge)
                .foregroundStyle(Volleya.textHeading)
                .frame(width: 36, height: 36)
                .background(Volleya.bg, in: Circle())
                .overlay(Circle().stroke(Volleya.border, lineWidth: 1))
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.35)
    }
}
