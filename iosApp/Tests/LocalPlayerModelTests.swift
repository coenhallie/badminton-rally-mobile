import XCTest
import Shared
@testable import iosApp

/// Mirrors Android's `LocalPlayerViewModelTest.addAnnotation_repartitions_so_the_note_lands_on_its_rally_at_once`.
///
/// Built on a real `RallyApp` (`RallyAppIosKt.createRallyApp`), the same
/// pattern `LocalVideoCleanupWiringTests` uses - `LocalPlayerModel` takes
/// `rally: RallyApp` directly, so there is no lighter-weight way to construct
/// one, and `rally.localClips` this way arrives with its own coroutine scope
/// already wired, matching production.
@MainActor
final class LocalPlayerModelTests: XCTestCase {

    func testAddAnnotationRepartitionsSoTheNoteLandsOnItsRallyAtOnce() {
        let id = "wiring-\(UUID().uuidString)"
        let clip = LocalClipFile(index: 1, startSeconds: 10, endSeconds: 20, durationSeconds: 10, url: "file:///c/1.mp4")
        let rally = RallyAppIosKt.createRallyApp(
            url: "https://test.supabase.co",
            anonKey: "test-anon-key",
            deleteLocalVideoFile: { _ in },
            deleteLocalAnalysis: { _ in },
            localClipFiles: { entryId in entryId == id ? [clip] : [] }
        )
        let entry = LocalVideoEntry(
            id: id, uri: "file:///v/\(id).mp4", displayName: "\(id).mp4",
            durationMs: 60_000, sizeBytes: 1, addedAtEpochMs: 0,
            title: nil, description: nil, keypoints: nil, stage: .local,
            failedStep: nil, failureMessage: nil, resultSeen: false, scoreLogId: nil
        )
        rally.localVideos.add(entry: entry)
        // Seeds `files.value[id]` the way a finished analysis run would (its
        // own `onClipsCut` -> `invalidate`), since the entry did not exist yet
        // when `rally.localClips`'s own construction-time sweep ran.
        rally.localClips.invalidate(entryId: id)

        let model = LocalPlayerModel(rally: rally, entry: entry)
        model.add(label: nil, body: "made while watching the whole video", atSeconds: 13)

        // Without repartition this note would sit under the whole-video key
        // (`id`) and nowhere else until the next cold start; §5.1/§5.3 of the
        // 2026-09-11 design say it belongs to the rally whose window contains
        // it. Asserted directly on the annotation store rather than on the
        // derived `RallyClip.annotationCount`, which additionally depends on
        // an async `combine` this test has no deterministic way to await.
        let clipKey = LocalClipsKt.localClipId(entryId: id, index: 1)
        XCTAssertEqual(rally.localAnnotations.byVideoId.value[clipKey]?.count, 1)
        XCTAssertNil(rally.localAnnotations.byVideoId.value[id])
    }

    func testAddAnnotationSaysWhichRallyAMovedNoteWentTo() {
        // The move above is also a disappearance: this screen's list reads the
        // entry key alone, so the note the coach just wrote leaves the list they
        // are looking at. Silence there is indistinguishable from a failed add,
        // and the obvious response is to write it again.
        let (rally, entry) = analysedEntry()
        let model = LocalPlayerModel(rally: rally, entry: entry)

        model.add(label: nil, body: "made while watching the whole video", atSeconds: 13)

        // 1-based, like every other rally number here.
        XCTAssertEqual(model.actionNotice, "Added to Rally #1")
    }

    func testAddAnnotationInDeadAirSaysNothing() {
        // The note is still in the list in front of the coach, so there is
        // nothing to account for.
        let (rally, entry) = analysedEntry()
        let model = LocalPlayerModel(rally: rally, entry: entry)

        model.add(label: nil, body: "between rallies", atSeconds: 25)

        XCTAssertNil(model.actionNotice)
    }

    /// One analysed entry whose single rally spans 10s-20s, with its clips
    /// already read - the same fixture the repartition test builds inline.
    private func analysedEntry() -> (RallyApp, LocalVideoEntry) {
        let id = "wiring-\(UUID().uuidString)"
        let clip = LocalClipFile(index: 1, startSeconds: 10, endSeconds: 20, durationSeconds: 10, url: "file:///c/1.mp4")
        let rally = RallyAppIosKt.createRallyApp(
            url: "https://test.supabase.co",
            anonKey: "test-anon-key",
            deleteLocalVideoFile: { _ in },
            deleteLocalAnalysis: { _ in },
            localClipFiles: { entryId in entryId == id ? [clip] : [] }
        )
        let entry = LocalVideoEntry(
            id: id, uri: "file:///v/\(id).mp4", displayName: "\(id).mp4",
            durationMs: 60_000, sizeBytes: 1, addedAtEpochMs: 0,
            title: nil, description: nil, keypoints: nil, stage: .local,
            failedStep: nil, failureMessage: nil, resultSeen: false, scoreLogId: nil
        )
        rally.localVideos.add(entry: entry)
        rally.localClips.invalidate(entryId: id)
        return (rally, entry)
    }
}
