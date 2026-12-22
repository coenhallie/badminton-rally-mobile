import Shared
import XCTest
@testable import iosApp

/// Tests the Swift decision ladder and Kotlin bridge for `ExercisesPanel`,
/// mirroring androidApp's `ExercisesPanelTest` and `BasePositionPanelTests`.
final class ExercisesPanelTests: XCTestCase {

    private func track(samples: Int) -> PlayerTrack {
        PlayerTrack(
            samples: (0..<samples).map {
                PlayerSample(frame: Int32($0), courtPosition: Point(x: 3.05, y: 10.0))
            },
            framesWithPose: Int32(samples),
            rejections: [:]
        )
    }

    func testUnloadedAnalysisSaysSo() {
        XCTAssertEqual(
            exercisesMessage(track: nil, windows: [], report: nil, measured: true),
            ExercisesCopy.shared.NOT_LOADED
        )
    }

    func testEmptyTrackUsesHeatmapWording() {
        let empty = PlayerTrack(samples: [], framesWithPose: 0, rejections: [:])
        XCTAssertEqual(
            exercisesMessage(track: empty, windows: [RallyWindow(index: 1, startSeconds: 0, endSeconds: 4)], report: nil, measured: true),
            whyEmpty(empty)
        )
    }

    func testUnboundedWindowsSaysWindowsWereNotKept() {
        XCTAssertEqual(
            exercisesMessage(
                track: track(samples: 100),
                windows: [RallyWindow(index: 1, startSeconds: 0, endSeconds: 0)],
                report: nil,
                measured: true
            ),
            ExercisesCopy.shared.NO_BOUNDED_WINDOWS
        )
    }

    func testWaitsForMeasurementBeforeReporting() {
        XCTAssertNil(
            exercisesMessage(
                track: track(samples: 100),
                windows: [RallyWindow(index: 1, startSeconds: 0, endSeconds: 4)],
                report: nil,
                measured: false
            )
        )
    }

    func testMeasuredNilReportExplainsNoCountedRallies() {
        XCTAssertEqual(
            exercisesMessage(
                track: track(samples: 100),
                windows: [RallyWindow(index: 1, startSeconds: 0, endSeconds: 4)],
                report: nil,
                measured: true
            ),
            ExercisesCopy.shared.NO_COUNTED_RALLIES
        )
    }

    func testMeasuredReportRendersPanelContent() {
        let windows = [RallyWindow(index: 1, startSeconds: 0, endSeconds: 4)]
        let statuses: [ExerciseReportStatus] = [.insufficientData, .balanced, .suggestions]
        for status in statuses {
            let report = ExerciseReport(status: status, message: "msg", summary: nil, suggestions: [])
            XCTAssertNil(exercisesMessage(track: track(samples: 100), windows: windows, report: report, measured: true))
        }
    }

    func testAdviseExercisesForTrackWorksFromSwiftForNearAndFarWithProfileArms() throws {
        let fps = 20.0
        let windows = (0..<4).map { r in
            RallyWindow(index: Int32(r + 1), startSeconds: Double(r) * 3.0, endSeconds: Double(r) * 3.0 + 2.0)
        }
        // Near biased +0.60 m to player right (x = 3.65); Far biased +0.60 m to player right facing net (x = 2.45).
        let nearSamples = (0..<4).flatMap { r in
            (0..<40).map { f in PlayerSample(frame: Int32(r * 60 + f), courtPosition: Point(x: 3.65, y: 10.0)) }
        }
        let farSamples = (0..<4).flatMap { r in
            (0..<40).map { f in PlayerSample(frame: Int32(r * 60 + f), courtPosition: Point(x: 2.45, y: 3.4)) }
        }
        let names = CourtSideNames(near: "Marco", far: "Jip", nearArm: .right, farArm: .left)

        let nearReport = ExerciseAdvisorKt.adviseExercisesForTrack(
            track: PlayerTrack(samples: nearSamples, framesWithPose: Int32(nearSamples.count), rejections: [:]),
            fps: fps,
            windows: windows,
            side: .near,
            racketArm: CourtSideNamesKt.profileArm(side: .near, names: names),
            isDoubles: false
        )
        let farReport = ExerciseAdvisorKt.adviseExercisesForTrack(
            track: PlayerTrack(samples: farSamples, framesWithPose: Int32(farSamples.count), rejections: [:]),
            fps: fps,
            windows: windows,
            side: .far,
            racketArm: CourtSideNamesKt.profileArm(side: .far, names: names),
            isDoubles: false
        )

        XCTAssertEqual(nearReport.status, .suggestions)
        XCTAssertEqual(nearReport.suggestions.first?.finding, .lateralBias)
        XCTAssertTrue(try XCTUnwrap(nearReport.suggestions.first?.evidence).contains("forehand side"))

        XCTAssertEqual(farReport.status, .suggestions)
        XCTAssertEqual(farReport.suggestions.first?.finding, .lateralBias)
        XCTAssertTrue(try XCTUnwrap(farReport.suggestions.first?.evidence).contains("backhand side"))
    }

    func testEvaluateReportsBySidePrecomputesAllSidesWithRespectiveArms() throws {
        let windows = (0..<4).map { r in
            RallyWindow(index: Int32(r + 1), startSeconds: Double(r) * 3.0, endSeconds: Double(r) * 3.0 + 2.0)
        }
        let nearSamples = (0..<4).flatMap { r in
            (0..<40).map { f in PlayerSample(frame: Int32(r * 60 + f), courtPosition: Point(x: 3.65, y: 10.0)) }
        }
        let farSamples = (0..<4).flatMap { r in
            (0..<40).map { f in PlayerSample(frame: Int32(r * 60 + f), courtPosition: Point(x: 2.45, y: 3.4)) }
        }
        let source = HeatmapSource(
            tracks: [
                PlayerTrackStore.SideTrack(
                    side: .near,
                    track: PlayerTrack(samples: nearSamples, framesWithPose: Int32(nearSamples.count), rejections: [:])
                ),
                PlayerTrackStore.SideTrack(
                    side: .far,
                    track: PlayerTrack(samples: farSamples, framesWithPose: Int32(farSamples.count), rejections: [:])
                ),
            ],
            fps: 20.0
        )
        let names = CourtSideNames(near: "Marco", far: "Jip", nearArm: .right, farArm: .left)

        let reports = evaluateReportsBySide(source: source, windows: windows, sideNames: names)

        XCTAssertEqual(Set(reports.keys), Set([CourtSide.near, CourtSide.far]))
        XCTAssertTrue(try XCTUnwrap(reports[.near]?.suggestions.first?.evidence).contains("forehand side"))
        XCTAssertTrue(try XCTUnwrap(reports[.far]?.suggestions.first?.evidence).contains("backhand side"))
    }

    func testExerciseVisualsBridgeSupportsSamplingAndLeftHandMirroring() throws {
        let onCourt = ExerciseVisualsKt.visualFor(exerciseId: "forecourt-lunge-net-kill")
        let path = try XCTUnwrap(onCourt.courtPath)

        let rightPose = ExerciseVisualsKt.samplePose(sequence: onCourt.pose, phase01: 0.35, mirrorX: false)
        let leftPose = ExerciseVisualsKt.samplePose(sequence: onCourt.pose, phase01: 0.35, mirrorX: true)
        XCTAssertEqual(leftPose.label, rightPose.label)
        XCTAssertEqual(leftPose.figure.head.x, 1.0 - rightPose.figure.head.x, accuracy: 0.001)
        let rightTip = try XCTUnwrap(rightPose.figure.racketTip)
        let leftTip = try XCTUnwrap(leftPose.figure.racketTip)
        XCTAssertEqual(leftTip.x, 1.0 - rightTip.x, accuracy: 0.001)

        let rightCourt = ExerciseVisualsKt.sampleCourtState(path: path, phase01: 0.25, mirrorX: false)
        let leftCourt = ExerciseVisualsKt.sampleCourtState(path: path, phase01: 0.25, mirrorX: true)
        let width = Float(Court.shared.WIDTH_DOUBLES)
        XCTAssertEqual(leftCourt.playerPosition.x, width - rightCourt.playerPosition.x, accuracy: 0.002)
        XCTAssertEqual(leftCourt.playerPosition.y, rightCourt.playerPosition.y, accuracy: 0.002)
        XCTAssertEqual(rightCourt.playerTrail.count, 6)
        XCTAssertNotNil(rightCourt.shuttlePosition)
        XCTAssertFalse(rightCourt.smoothRoute.isEmpty)

        let smash = ExerciseVisualsKt.visualFor(exerciseId: "jump-smash-and-follow")
        let hit = try XCTUnwrap(smash.pose.keyframes.firstIndex { $0.shot == .smash })
        let phase = smash.pose.phaseAt(index: Int32(hit))
        let impactPose = ExerciseVisualsKt.samplePose(sequence: smash.pose, phase01: phase, mirrorX: false)
        XCTAssertGreaterThan(try XCTUnwrap(impactPose.shuttle).impactFlash, 0.99)
        XCTAssertEqual(Int(impactPose.keyframeIndex), hit)
        let smashPath = try XCTUnwrap(smash.courtPath)
        XCTAssertEqual(smashPath.destinationLabel(index: Int32(hit), mirrorX: false), "Rear right")
        XCTAssertEqual(smashPath.destinationLabel(index: Int32(hit), mirrorX: true), "Rear left")
        XCTAssertGreaterThan(impactPose.keyframeCount, 1)

        let offCourt = ExerciseVisualsKt.visualFor(exerciseId: "split-squat-endurance")
        XCTAssertNil(offCourt.courtPath)
        let squatPose = ExerciseVisualsKt.samplePose(sequence: offCourt.pose, phase01: 0.5, mirrorX: false)
        XCTAssertNil(squatPose.figure.racketTip)
        XCTAssertNil(squatPose.shuttle)
    }

    func testDrillLibraryFiltersCoverEveryCatalogExerciseFromSwift() {
        let all = ExerciseCatalog.shared.all
        XCTAssertEqual(all.count, 61)
        XCTAssertEqual(ExerciseCatalog.shared.filtered(filter: .all).count, all.count)
        let subFilters = ExerciseCatalog.shared.allFilters.filter { $0 != .all }
        let combinedIds = subFilters.flatMap { ExerciseCatalog.shared.filtered(filter: $0).map(\.id) }
        XCTAssertEqual(combinedIds.count, all.count)
        XCTAssertEqual(Set(combinedIds).count, all.count)
        for exercise in all {
            XCTAssertEqual(ExerciseVisualsKt.visualFor(exerciseId: exercise.id).exerciseId, exercise.id)
        }
    }

    func testDrillSessionAndProgressBridgeFromSwift() {
        let timed = ExerciseCatalog.shared.byId(id: "base-mark-6-corner-shadow")
        var session = DrillSessionKt.createDrillSession(exercise: timed)
        XCTAssertEqual(session.phase, .setup)
        session = DrillSessionKt.adjustPlanSets(state: session, delta: -2)
        XCTAssertEqual(session.plan.sets, 2)

        let started = DrillSessionKt.startDrillSession(state: session)
        XCTAssertEqual(started.state.phase, .getReady)
        let working = DrillSessionKt.skipGetReady(state: started.state)
        XCTAssertEqual(working.state.phase, .work)
        let resting = DrillSessionKt.completeCurrentSet(state: working.state)
        XCTAssertEqual(resting.state.phase, .rest)
        let extended = DrillSessionKt.extendRest(state: resting.state, extraSeconds: 15)
        XCTAssertEqual(extended.remainingSeconds, resting.state.remainingSeconds + 15)
        let nextSet = DrillSessionKt.skipRest(state: extended)
        XCTAssertEqual(nextSet.state.currentSet, 2)
        let done = DrillSessionKt.completeCurrentSet(state: nextSet.state)
        XCTAssertEqual(done.state.phase, .summary)
        XCTAssertEqual(done.cue, .sessionComplete)

        let nowMs: Int64 = 1_750_000_000_000
        let sampleLog = DrillSessionLog(
            id: "log-1",
            exerciseId: timed.id,
            playerId: "player-1",
            matchId: nil,
            completedAtEpochMs: nowMs,
            setsCompleted: 2,
            setsTarget: 2,
            durationSeconds: 180,
            effort: .solid,
            note: "Sharp base",
            loggedByUserId: nil
        )
        let summary = DrillProgressRepositoryKt.progressForExercise(
            logs: [sampleLog],
            exerciseId: timed.id,
            nowEpochMs: nowMs
        )
        XCTAssertEqual(summary.totalSessions, 1)
        XCTAssertTrue(summary.completedToday)
        let badgeMap = DrillProgressRepositoryKt.badgeMapByExercise(logs: [sampleLog], nowEpochMs: nowMs)
        XCTAssertEqual(badgeMap[timed.id], "Done today")
        XCTAssertNil(badgeMap["split-squat-endurance"])

        let sideWithIds = CourtSideNames(
            near: "Marco",
            far: "Jip",
            nearArm: .right,
            farArm: .left,
            nearPlayerId: "p-marco",
            farPlayerId: "p-jip"
        )
        XCTAssertEqual(CourtSideNamesKt.profilePlayerId(side: .near, names: sideWithIds), "p-marco")
        XCTAssertEqual(CourtSideNamesKt.profilePlayerId(side: .far, names: sideWithIds), "p-jip")

        let searchMatches = ExerciseCatalog.shared.search(exercises: ExerciseCatalog.shared.all, query: "6-corner")
        XCTAssertTrue(searchMatches.contains { $0.id == timed.id })
        XCTAssertEqual(ExerciseCatalog.shared.byIdOrNull(id: timed.id)?.id, timed.id)
        XCTAssertNil(ExerciseCatalog.shared.byIdOrNull(id: "unknown-drill"))
        XCTAssertEqual(
            Int(ExerciseCatalog.shared.filterCount(filter: .all)),
            ExerciseCatalog.shared.all.count
        )
        let recent = ExerciseCatalog.shared.recentExercises(logs: [sampleLog])
        XCTAssertEqual(recent.map(\.id), [timed.id])

        let customPlan = DrillSessionKt.defaultPlanFor(exercise: timed)
        let seeded = DrillSessionKt.createDrillSessionWithPlan(exercise: timed, plan: customPlan)
        XCTAssertEqual(seeded.plan.sets, customPlan.sets)
    }
}
