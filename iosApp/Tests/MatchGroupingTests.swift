import XCTest
import Shared
@testable import iosApp

final class MatchGroupingTests: XCTestCase {
    private func clip(
        id: String, videoId: String, owner: String = "me",
        rallyIndex: Int32, createdAt: Int64
    ) -> ClipInfo {
        ClipInfo(
            id: id, videoId: videoId, ownerId: owner, rallyIndex: rallyIndex,
            createdAtMillis: createdAt, title: nil, durationSeconds: 10,
            annotationCount: 0
        )
    }

    func testGroupsByVideoCoverIsMinRallyIndexSortedByLatestDesc() {
        let clips = [
            clip(id: "a", videoId: "v1", rallyIndex: 2, createdAt: 100),
            clip(id: "b", videoId: "v1", rallyIndex: 1, createdAt: 200),
            clip(id: "c", videoId: "v2", rallyIndex: 1, createdAt: 300),
        ]
        let result = MatchGrouping.matches(from: clips, currentUserId: "me", sharerByVideoId: [:], metadataByVideoId: [:])
        XCTAssertEqual(result.owned.map(\.videoId), ["v2", "v1"])   // latestCreatedAt desc
        XCTAssertEqual(result.owned[1].coverClipId, "b")            // min rallyIndex
        XCTAssertEqual(result.owned[1].rallyCount, 2)
        XCTAssertEqual(result.owned[1].latestCreatedAtMillis, 200)  // max createdAt
        XCTAssertTrue(result.shared.isEmpty)
    }

    func testPartitionsSharedMatchesWithSharerEmail() {
        let clips = [clip(id: "a", videoId: "v9", owner: "someone-else", rallyIndex: 1, createdAt: 50)]
        let result = MatchGrouping.matches(
            from: clips, currentUserId: "me", sharerByVideoId: ["v9": "coach@x.com"],
            metadataByVideoId: [:]
        )
        XCTAssertTrue(result.owned.isEmpty)
        XCTAssertEqual(result.shared.first?.sharerEmail, "coach@x.com")
        XCTAssertEqual(result.shared.first?.isOwned, false)
    }

    // MARK: - Match name (mirrors Android ClipListViewModelTest / MatchRowLabelsTest)

    private func titledClip(
        id: String, videoId: String, rallyIndex: Int32, title: String?
    ) -> ClipInfo {
        ClipInfo(
            id: id, videoId: videoId, ownerId: "me", rallyIndex: rallyIndex,
            createdAtMillis: 1_784_980_800_000, title: title,
            durationSeconds: 10, annotationCount: 0
        )
    }

    func testMatchTitleComesFromTheClipsMatchName() {
        let clips = [
            titledClip(id: "a", videoId: "v1", rallyIndex: 0, title: "Thu League vs Marco"),
            titledClip(id: "b", videoId: "v1", rallyIndex: 1, title: "Thu League vs Marco"),
        ]
        let result = MatchGrouping.matches(from: clips, currentUserId: "me", sharerByVideoId: [:], metadataByVideoId: [:])
        XCTAssertEqual(result.owned.first?.title, "Thu League vs Marco")
    }

    func testMatchTitleIsNilWhenNoClipCarriesOne() {
        let clips = [titledClip(id: "a", videoId: "v1", rallyIndex: 0, title: nil)]
        let result = MatchGrouping.matches(from: clips, currentUserId: "me", sharerByVideoId: [:], metadataByVideoId: [:])
        XCTAssertNil(result.owned.first?.title)
    }

    func testMatchTitleSurvivesASingleClipBeingRenamed() {
        let clips = [
            titledClip(id: "a", videoId: "v1", rallyIndex: 0, title: "Great smash"),
            titledClip(id: "b", videoId: "v1", rallyIndex: 1, title: "Thu League vs Marco"),
            titledClip(id: "c", videoId: "v1", rallyIndex: 2, title: "Thu League vs Marco"),
        ]
        let result = MatchGrouping.matches(from: clips, currentUserId: "me", sharerByVideoId: [:], metadataByVideoId: [:])
        XCTAssertEqual(result.owned.first?.title, "Thu League vs Marco")
    }

    private func summary(title: String?, rallyCount: Int = 12) -> MatchSummary {
        MatchSummary(
            videoId: "v", rallyCount: rallyCount,
            latestCreatedAtMillis: 1_784_980_800_000,
            coverClipId: "c", isOwned: true, sharerEmail: nil, title: title,
            description: nil
        )
    }

    func testNamedMatchLeadsWithTheMatchName() {
        XCTAssertEqual(matchRowPrimary(summary(title: "Thu League vs Marco")), "Thu League vs Marco")
    }

    func testNamedMatchKeepsTheDateBesideTheRallyCount() {
        XCTAssertEqual(
            matchRowSecondary(summary(title: "Thu League vs Marco")),
            // Sentence case: the drawer's redesign carries no uppercase, and
            // Analytics applies its own `.uppercased()` at the call site in
            // AnalyticsRows.swift, which AnalyticsRowsTests still pins.
            "12 rallies \u{00B7} Jul 25, 2026"
        )
    }

    func testUnnamedMatchKeepsTheOriginalDateHeadline() {
        XCTAssertEqual(matchRowPrimary(summary(title: nil)), "Match \u{00B7} Jul 25, 2026")
    }

    func testUnnamedMatchSecondaryStaysRallyCountOnly() {
        XCTAssertEqual(matchRowSecondary(summary(title: nil)), "12 rallies")
    }

    func testSingleRallyIsNotPluralised() {
        XCTAssertEqual(matchRowSecondary(summary(title: nil, rallyCount: 1)), "1 rally")
    }

    // MARK: - Rally row labels (mirrors Android MatchRowLabelsTest)

    func testClipCarryingOnlyTheMatchNameShowsItsRallyNumber() {
        let c = titledClip(id: "a", videoId: "v1", rallyIndex: 3, title: "Thu League vs Marco")
        XCTAssertEqual(clipRowTitle(c, matchTitle: "Thu League vs Marco"), "Rally #3")
    }

    func testClipRenamedByTheUserKeepsItsOwnTitle() {
        let c = titledClip(id: "a", videoId: "v1", rallyIndex: 3, title: "Great smash")
        XCTAssertEqual(clipRowTitle(c, matchTitle: "Thu League vs Marco"), "Great smash")
    }

    func testUntitledClipShowsItsRallyNumber() {
        let c = titledClip(id: "a", videoId: "v1", rallyIndex: 3, title: nil)
        XCTAssertEqual(clipRowTitle(c, matchTitle: "Thu League vs Marco"), "Rally #3")
    }

    func testUntitledClipInAnUnnamedMatchShowsItsRallyNumber() {
        let c = titledClip(id: "a", videoId: "v1", rallyIndex: 3, title: nil)
        XCTAssertEqual(clipRowTitle(c, matchTitle: nil), "Rally #3")
    }

    // MARK: - Match metadata merge (mirrors Android MatchMetadataMergeTest)

    func testMatchTakesItsTitleAndDescriptionFromTheMetadataMap() {
        let clips = [titledClip(id: "a", videoId: "v1", rallyIndex: 0, title: nil)]

        let result = MatchGrouping.matches(
            from: clips, currentUserId: "me", sharerByVideoId: [:],
            metadataByVideoId: [
                "v1": MatchMetadata(videoId: "v1", title: "Thu League vs Marco", description: "Indoor court 2.")
            ]
        )

        XCTAssertEqual(result.owned.first?.title, "Thu League vs Marco")
        XCTAssertEqual(result.owned.first?.description, "Indoor court 2.")
    }

    func testVideoAbsentFromTheMapFallsBackToTheClipStampedName() {
        // The RPC is soft-failing, so an empty map is the transient-error case as
        // well as the never-named case; neither may blank out a visible name.
        let clips = [titledClip(id: "a", videoId: "v1", rallyIndex: 0, title: "Thu League vs Marco")]

        let result = MatchGrouping.matches(
            from: clips, currentUserId: "me", sharerByVideoId: [:], metadataByVideoId: [:]
        )

        XCTAssertEqual(result.owned.first?.title, "Thu League vs Marco")
        XCTAssertNil(result.owned.first?.description)
    }

    func testMatchWithNeitherSourceKeepsItsDateHeadline() {
        let clips = [titledClip(id: "a", videoId: "v1", rallyIndex: 0, title: nil)]

        let result = MatchGrouping.matches(
            from: clips, currentUserId: "me", sharerByVideoId: [:], metadataByVideoId: [:]
        )

        XCTAssertNil(result.owned.first?.title)
        XCTAssertEqual(matchRowPrimary(result.owned[0]), "Match \u{00B7} Jul 25, 2026")
    }

    // MARK: - Top rally name (mirrors Android MatchSummaryViewModelTest)

    func testTopRallyNameMatchesTheRowTheRallyShowsInTheList() {
        let clips = [
            clip(id: "c1", videoId: "v1", rallyIndex: 1, createdAt: 0),
            ClipInfo(
                id: "c2", videoId: "v1", ownerId: "me", rallyIndex: 2,
                createdAtMillis: 0, title: "The long rally", durationSeconds: 10,
                annotationCount: 0
            ),
        ]

        XCTAssertEqual(
            topRallyName(clipId: "c2", rallyIndex: 2, clips: clips, matchTitle: nil),
            "The long rally"
        )
        XCTAssertEqual(
            topRallyName(clipId: "c1", rallyIndex: 1, clips: clips, matchTitle: nil),
            "Rally #1"
        )
    }

    func testTopRallyNameFallsBackToTheRallyNumberWhenTheClipIsGone() {
        XCTAssertEqual(
            topRallyName(clipId: "pruned", rallyIndex: 7, clips: [], matchTitle: nil),
            "Rally #7"
        )
    }

    // Named (and parameter-ordered) to match Android's `scoreMatch`/`videoMatch`
    // helpers in MatchRowMergeTest.kt exactly - the cross-platform check this
    // project relies on extends to test fixtures, not only test names.
    private func scoreMatch(_ id: String, _ atMillis: Int64, videoId: String? = nil) -> ScoreMatchCard {
        ScoreMatchCard(
            scoreLogId: id,
            videoId: videoId,
            title: "Thu League",
            createdAtEpochMs: atMillis,
            playersLine: "Coen vs Marco",
            scoreLine: "11-9",
            statusLine: "Scoring",
            isLive: true,
            hasVideo: videoId != nil
        )
    }

    private func videoMatch(_ videoId: String, _ atMillis: Int64) -> MatchSummary {
        MatchSummary(
            videoId: videoId, rallyCount: 3, latestCreatedAtMillis: atMillis,
            coverClipId: "c-\(videoId)", isOwned: true, sharerEmail: nil,
            title: nil, description: nil
        )
    }

    func testScoredAndVideoMatchesInterleaveByDate() {
        let rows = mergeMatchRows(
            videoMatches: [videoMatch("v1", 300), videoMatch("v2", 100)],
            scoreMatches: [scoreMatch("s1", 200)],
            attachByScoreLogId: [:]
        )
        XCTAssertEqual(rows.map(\.id), ["video-v1", "score-s1", "video-v2"])
    }

    func testTiesKeepAFixedOrderMatchingAndroid() {
        let rows = mergeMatchRows(
            videoMatches: [videoMatch("v1", 100)],
            scoreMatches: [scoreMatch("s1", 100)],
            attachByScoreLogId: [:]
        )
        XCTAssertEqual(rows.map(\.id), ["score-s1", "video-v1"])
    }

    func testKeysFromTheTwoKindsCannotCollide() {
        let rows = mergeMatchRows(
            videoMatches: [videoMatch("same", 100)],
            scoreMatches: [scoreMatch("same", 200)],
            attachByScoreLogId: [:]
        )
        XCTAssertEqual(rows.map(\.id), ["score-same", "video-same"])
    }

    func testAnAccountWithOnlyScoredMatchesStillGetsAList() {
        XCTAssertEqual(
            mergeMatchRows(videoMatches: [], scoreMatches: [scoreMatch("s1", 100)], attachByScoreLogId: [:]).map(\.id),
            ["score-s1"]
        )
    }

    // MARK: - Video attach (mirrors Android MatchRowMergeTest's four new cases)

    func testABoundMatchIsOneRowAndNotTwo() {
        let rows = mergeMatchRows(
            videoMatches: [videoMatch("v1", 300)],
            scoreMatches: [scoreMatch("s1", 200, videoId: "v1")],
            attachByScoreLogId: [:]
        )
        XCTAssertEqual(rows.map(\.id), ["score-s1"])
        guard case .score(let content) = rows[0] else { return XCTFail("expected a score row") }
        XCTAssertEqual(content.video?.videoId, "v1")
    }

    func testABoundMatchKeepsThePlaceItsScoreLogEarned() {
        let rows = mergeMatchRows(
            videoMatches: [videoMatch("v1", 900), videoMatch("v2", 500)],
            scoreMatches: [scoreMatch("s1", 100, videoId: "v1")],
            attachByScoreLogId: [:]
        )
        XCTAssertEqual(rows.map(\.id), ["video-v2", "score-s1"])
    }

    func testAVideoImportedOnItsOwnIsStillItsOwnRow() {
        let rows = mergeMatchRows(
            videoMatches: [videoMatch("v1", 300)],
            scoreMatches: [scoreMatch("s1", 200)],
            attachByScoreLogId: [:]
        )
        XCTAssertEqual(rows.map(\.id), ["video-v1", "score-s1"])
    }

    func testAMatchWhoseVideoIsStillClippingCarriesTheStatusButNoVideo() {
        let rows = mergeMatchRows(
            videoMatches: [],
            scoreMatches: [scoreMatch("s1", 200, videoId: "v1")],
            attachByScoreLogId: ["s1": AttachStatus(text: "Clipping…", kind: .clipping)]
        )
        guard case .score(let content) = rows[0] else { return XCTFail("expected a score row") }
        XCTAssertNil(content.video)
        XCTAssertEqual(content.attach?.text, "Clipping…")
    }

    // MARK: - Device-analysed video attach (mirrors Android's two new
    // MatchRowMergeTest cases). Named testADeviceAnalysedVideoFoldsIntoItsScoredMatch
    // / testABindingToAnotherMatchDoesNotClaimTheVideo rather than the task's
    // literal snake_case: XCTest only discovers methods whose selector begins
    // with `test`, and the file's own convention already maps Android's
    // snake_case names to camelCase `test...` ones (see e.g.
    // testABoundMatchIsOneRowAndNotTwo above).

    func testADeviceAnalysedVideoFoldsIntoItsScoredMatch() {
        // score_logs.video_id has a foreign key to videos(id) and is null until
        // the cloud pipeline's CREATE_ROW step, which a device run never reaches.
        // The binding lives on the entry instead. Without the second claim
        // source this emits two rows for one match: a video row of its own, and
        // a score row still offering "Add video". Measured on a real device, ten
        // of eleven videos were match-attached, so this is the common case.
        let rows = mergeMatchRows(
            videoMatches: [videoMatch("e1", 100)],
            scoreMatches: [scoreMatch("log-1", 200)],
            attachByScoreLogId: [:],
            scoreLogIdByVideoId: ["e1": "log-1"]
        )

        XCTAssertEqual(rows.count, 1)
        guard case .score(let content) = rows[0] else { return XCTFail("expected a score row") }
        XCTAssertEqual(content.card.scoreLogId, "log-1")
        XCTAssertEqual(content.video?.videoId, "e1")
    }

    func testABindingToAnotherMatchDoesNotClaimTheVideo() {
        let rows = mergeMatchRows(
            videoMatches: [videoMatch("e1", 100)],
            scoreMatches: [scoreMatch("log-1", 200)],
            attachByScoreLogId: [:],
            scoreLogIdByVideoId: ["e1": "log-2"]
        )
        XCTAssertEqual(rows.count, 2)
        // Not just the count: a fallback that ignored WHICH log id names a
        // video would also yield two rows, with the score row wrongly
        // adopting e1 instead of leaving it unclaimed.
        guard let scoreRow = rows.first(where: {
            if case .score = $0 { return true } else { return false }
        }), case .score(let content) = scoreRow else {
            return XCTFail("expected a score row")
        }
        XCTAssertNil(content.video)
    }

    // MARK: - Ownership (mirrors Android MatchOwnershipTest). A clip on this
    // phone belongs to whoever is holding the phone (design section 4.3).
    // `MatchGrouping.matches` must apply that rule too, not only
    // `ClipDetailModel`'s per-clip check (Task 9) - without it every
    // device-analysed match is classified not-owned and lands under "Shared
    // with me" instead of "My matches", and mergeMatchRows' entry-binding
    // fallback (above) never gets a video match to fold in, because `regroup()`
    // only ever hands it `owned`.

    private func localClip(entryId: String = "e1") -> ClipInfo {
        clip(
            id: LocalClipsKt.localClipId(entryId: entryId, index: 1), videoId: entryId,
            owner: LocalClipsKt.LOCAL_CLIP_OWNER, rallyIndex: 1, createdAt: 0
        )
    }

    func testAMatchCutOnThisPhoneIsOwned() {
        // currentUserId() is nil in the window before supabase-kt restores the
        // session. A local match must read as owned even then - the case that
        // would regress silently, since it only shows up in a narrow
        // cold-start window.
        let nilUser = MatchGrouping.matches(
            from: [localClip()], currentUserId: nil, sharerByVideoId: [:], metadataByVideoId: [:]
        )
        XCTAssertEqual(nilUser.owned.first?.isOwned, true)

        let realUser = MatchGrouping.matches(
            from: [localClip()], currentUserId: "real-user-uuid", sharerByVideoId: [:], metadataByVideoId: [:]
        )
        XCTAssertEqual(realUser.owned.first?.isOwned, true)
    }

    func testACloudMatchStillComparesOwners() {
        let matching = MatchGrouping.matches(
            from: [clip(id: "6f1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9", videoId: "v1", owner: "user-self", rallyIndex: 1, createdAt: 0)],
            currentUserId: "user-self", sharerByVideoId: [:], metadataByVideoId: [:]
        )
        XCTAssertEqual(matching.owned.first?.isOwned, true)

        let mismatched = MatchGrouping.matches(
            from: [clip(id: "6f1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9", videoId: "v1", owner: "someone-else", rallyIndex: 1, createdAt: 0)],
            currentUserId: "user-self", sharerByVideoId: [:], metadataByVideoId: [:]
        )
        XCTAssertEqual(mismatched.shared.first?.isOwned, false)
    }

    func testADeviceAnalysedVideoBoundToAScoredMatchIsOneRow() {
        // End-to-end proof that rule 2 actually fires in production, not just
        // against mergeMatchRows in isolation: MatchGrouping.matches ->
        // owned/shared -> mergeMatchRows, for a video whose clips are all
        // local and whose score card has no videoId yet (CREATE_ROW hasn't
        // run). Before the ownership fix, `owned` was empty here and this row
        // never resolved a video at all.
        let result = MatchGrouping.matches(
            from: [localClip()], currentUserId: "real-user-uuid", sharerByVideoId: [:], metadataByVideoId: [:]
        )
        let rows = mergeMatchRows(
            videoMatches: result.owned,
            scoreMatches: [scoreMatch("log-1", 200)],
            attachByScoreLogId: [:],
            scoreLogIdByVideoId: ["e1": "log-1"]
        )

        XCTAssertEqual(rows.count, 1)
        guard case .score(let content) = rows[0] else { return XCTFail("expected a score row") }
        XCTAssertEqual(content.video?.videoId, "e1")
    }

    // MARK: - Match row swipe (mirrors Android MatchRowSwipeTest).
    // No Swift counterpart to MatchRowSwipeTest's third case
    // (a_score_row_is_never_routed_here_even_when_its_video_is_local):
    // `matchRowSwipe(for:localEntries:deviceStates:)` takes a `MatchSummary`,
    // not a `MatchRow`, and is only ever called from `ClipListView.swift`'s
    // `.video` switch case, so a score row cannot reach it at all - a stronger,
    // compile-time version of the guarantee Android's runtime check gives.

    private func localEntry(id: String, stage: AnalyzeStage = .local) -> LocalVideoEntry {
        LocalVideoEntry(
            id: id, uri: "LocalVideos/\(id).mp4", displayName: "\(id).mp4",
            durationMs: 60_000, sizeBytes: 1_000_000, addedAtEpochMs: 0,
            title: nil, description: nil, keypoints: nil, stage: stage,
            failedStep: nil, failureMessage: nil, resultSeen: false, scoreLogId: nil
        )
    }

    func testALocalVideoRowRoutesToItsMatchingLocalEntry() {
        let result = MatchGrouping.matches(
            from: [localClip()], currentUserId: "real-user-uuid", sharerByVideoId: [:], metadataByVideoId: [:]
        )
        let swipe = matchRowSwipe(
            for: result.owned[0], localEntries: [localEntry(id: "e1")], deviceStates: [:]
        )
        XCTAssertEqual(swipe.removalTarget?.id, "e1")
    }

    func testACloudVideoRowHasNoLocalRemovalTarget() {
        let cloudClip = clip(id: "6f1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9", videoId: "v1", owner: "user-self", rallyIndex: 1, createdAt: 0)
        let result = MatchGrouping.matches(
            from: [cloudClip], currentUserId: "user-self", sharerByVideoId: [:], metadataByVideoId: [:]
        )
        let swipe = matchRowSwipe(
            for: result.owned[0], localEntries: [localEntry(id: "v1")], deviceStates: [:]
        )
        XCTAssertNil(swipe.removalTarget)
        XCTAssertTrue(swipe.isServerDelete)
    }

    func testAPromotedRowWhoseVideoIsBusyOffersNoSwipeAtAll() {
        // Falling through to the server delete here would fail with "Couldn't
        // delete the match"; removing anyway would delete the source video and
        // the clips directory out from under a live decoder. Neither: no gesture.
        let result = MatchGrouping.matches(
            from: [localClip()], currentUserId: "real-user-uuid", sharerByVideoId: [:], metadataByVideoId: [:]
        )
        let swipe = matchRowSwipe(
            for: result.owned[0],
            localEntries: [localEntry(id: "e1", stage: .uploading)],
            deviceStates: [:]
        )
        XCTAssertTrue(swipe.isSuppressed)
    }

    func testAPromotedRowIsSuppressedWhenOnlyTheDeviceRunFlagIsFlipped() {
        // The one this branch reopened: the match page's Analyze starts a device
        // run, and a device run never moves entry.stage. The entry is LOCAL and
        // canRemoveLocalVideo(LOCAL) is true, so the stage alone says "removable"
        // for the whole re-run. Only the device state differs between these two.
        let result = MatchGrouping.matches(
            from: [localClip()], currentUserId: "real-user-uuid", sharerByVideoId: [:], metadataByVideoId: [:]
        )
        let entries = [localEntry(id: "e1")]

        let idle = matchRowSwipe(for: result.owned[0], localEntries: entries, deviceStates: [:])
        let running = matchRowSwipe(
            for: result.owned[0],
            localEntries: entries,
            deviceStates: ["e1": .cutting(done: 2, total: 9)]
        )

        XCTAssertEqual(idle.removalTarget?.id, "e1")
        XCTAssertTrue(running.isSuppressed)
    }

    func testALocalVideoRowWithNoEntryLeftIsSuppressedRatherThanDeletedServerSide() {
        // Defensive: a local clip implies an entry, so this should not arise.
        // If it ever does, the server delete has nothing to act on.
        let result = MatchGrouping.matches(
            from: [localClip()], currentUserId: "real-user-uuid", sharerByVideoId: [:], metadataByVideoId: [:]
        )
        let swipe = matchRowSwipe(for: result.owned[0], localEntries: [], deviceStates: [:])
        XCTAssertTrue(swipe.isSuppressed)
    }
}
