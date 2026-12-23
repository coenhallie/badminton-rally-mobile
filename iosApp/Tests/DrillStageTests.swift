import Shared
import XCTest
@testable import iosApp

/// The Metal side of the 3D drills. What is drawn is tested in shared code
/// (`DrillStageTest`); this is that it reaches a picture here.
@MainActor
final class DrillStageTests: XCTestCase {
    func testEveryDrillPaintsAPictureForItsCard() async throws {
        for exercise in ExerciseCatalog.shared.all {
            let key = StageEngine.StillKey(exerciseId: exercise.id, leftHanded: false, width: 240, height: 148)
            let picture = await StageEngine.shared.still(key)
            let shirt = try share(of: XCTUnwrap(picture, exercise.id)) { r, g, b in g > 110 && g > r + 15 && g > b + 60 }
            // The lime shirt is the one thing every drill has in view.
            XCTAssertGreaterThan(shirt, 0.002, "\(exercise.id) shows no athlete")
        }
    }

    func testALeftHandedPlayerSeesTheirOwnSide() async throws {
        let id = "jump-smash-and-follow"
        let right = await StageEngine.shared.still(.init(exerciseId: id, leftHanded: false, width: 240, height: 148))
        let left = await StageEngine.shared.still(.init(exerciseId: id, leftHanded: true, width: 240, height: 148))
        XCTAssertNotEqual(try bytes(XCTUnwrap(right)), try bytes(XCTUnwrap(left)))
    }

    func testAStillNobodyWantsAnyMoreIsNotPainted() async {
        let key = StageEngine.StillKey(exerciseId: "split-squat-endurance", leftHanded: true, width: 96, height: 60)
        let scrolledAway = Task { await StageEngine.shared.still(key) }
        scrolledAway.cancel()
        _ = await scrolledAway.value
        let picture = await StageEngine.shared.still(key)
        XCTAssertNotNil(picture, "Giving up on a card must not lose its picture for good")
    }

    func testTheControlsMoveTheDrill() async {
        let live = LiveStage(exerciseId: "jump-smash-and-follow", leftHanded: false, playing: false)
        await live.load()
        XCTAssertGreaterThan(live.cues.count, 2)
        XCTAssertEqual(live.camera, .coach)
        XCTAssertFalse(live.playing)

        live.showCue(1)
        XCTAssertEqual(live.cueIndex, 1)
        XCTAssertEqual(live.time, live.cues[1].seconds, accuracy: 0.01)
        live.step(by: 1)
        XCTAssertEqual(live.cueIndex, 2)
        live.step(by: -3)
        XCTAssertEqual(live.cueIndex, live.cues.count - 1, "Back from the first position is the last")

        live.togglePlaying()
        XCTAssertTrue(live.playing)
        live.seek(0.5)
        XCTAssertFalse(live.playing, "Finding a moment by hand stops the drill there")
        live.cycleSpeed()
        XCTAssertEqual(live.speed, 0.5)
        live.choose(.side)
        XCTAssertEqual(live.camera, .side)
        live.orbit(dx: 0.2, dy: 0)
        XCTAssertNotEqual(live.camera, .side, "A finger has moved the camera off its mark")
    }

    private func bytes(_ image: UIImage) throws -> Data {
        try XCTUnwrap(image.cgImage?.dataProvider?.data) as Data
    }

    private func share(of image: UIImage, _ isWanted: (Int, Int, Int) -> Bool) throws -> Double {
        let data = try bytes(image)
        let wanted = stride(from: 0, to: data.count - 3, by: 4).count { isWanted(Int(data[$0 + 2]), Int(data[$0 + 1]), Int(data[$0])) }
        return Double(wanted) / Double(data.count / 4)
    }
}
