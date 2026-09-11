import XCTest
import Shared
@testable import iosApp

/// Mirrors Android's `LocalMatchRulesTest` one for one - same three rules, same
/// names, same reasoning. See that file's own comments for why each assertion
/// exists; this file does not repeat them at length.
final class LocalMatchRulesTests: XCTestCase {

    private let t0 = KotlinInstant.companion.fromEpochMilliseconds(epochMilliseconds: 0)

    private func clip(id: String, owner: String) -> RallyClip {
        RallyClip(
            id: id, videoId: "e1", ownerId: owner, rallyIndex: 1,
            startTimestamp: 0, endTimestamp: 5, durationSeconds: 5,
            clipStoragePath: "x", thumbnailStoragePath: nil, title: nil,
            annotationCount: 0, createdAt: t0
        )
    }

    /// The rule ClipDetailViewModel and ClipDetailModel both apply.
    private func isOwner(_ clip: RallyClip, currentUserId: String?) -> Bool {
        LocalClipsKt.isLocalClipId(id: clip.id) || clip.ownerId == currentUserId
    }

    func testAMatchWhoseRalliesAreLocalCannotBeShared() {
        XCTAssertEqual(
            LocalClipsKt.isLocalMatch(
                [clip(id: LocalClipsKt.localClipId(entryId: "e1", index: 1), owner: LocalClipsKt.LOCAL_CLIP_OWNER)]
            ),
            true
        )
        XCTAssertEqual(
            LocalClipsKt.isLocalMatch(
                [clip(id: "6f1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9", owner: "owner")]
            ),
            false
        )
        // Empty is not local: a match page with no rallies yet is a cloud match
        // still being clipped, and calling it local would hide its share button.
        XCTAssertEqual(LocalClipsKt.isLocalMatch([]), false)
    }

    func testALocalRallyIsAlwaysTheViewersOwn() {
        // currentUserId() is nil in the window before supabase-kt restores the
        // session. Comparing against it there renders a coach's own rallies
        // read-only: no Add note, no delete, intermittently, after a cold start.
        let local = clip(id: LocalClipsKt.localClipId(entryId: "e1", index: 1), owner: LocalClipsKt.LOCAL_CLIP_OWNER)
        XCTAssertTrue(isOwner(local, currentUserId: nil))
        XCTAssertTrue(isOwner(local, currentUserId: "someone"))
    }

    func testACloudRallyStillComparesOwners() {
        let cloud = clip(id: "6f1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9", owner: "owner")
        XCTAssertTrue(isOwner(cloud, currentUserId: "owner"))
        XCTAssertFalse(isOwner(cloud, currentUserId: "someone else"))
        XCTAssertFalse(isOwner(cloud, currentUserId: nil))
    }
}
