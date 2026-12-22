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
                "v1": MatchMetadata(
                    videoId: "v1", title: "Thu League vs Marco", description: "Indoor court 2.",
                    homePlayers: [], awayPlayers: [], format: nil,
                    homePlayerId: nil, awayPlayerId: nil, nearSide: nil, homeNames: [], awayNames: [],
                    hasCloudPose: false
                )
            ]
        )

        XCTAssertEqual(result.owned.first?.title, "Thu League vs Marco")
        XCTAssertEqual(result.owned.first?.description, "Indoor court 2.")
    }

    func testMatchTakesItsPlayersAndFormatFromTheMetadataMap() {
        // A match that was only ever filmed keeps these on its videos row, and
        // its list row must read them the way a scored match's does.
        let clips = [titledClip(id: "a", videoId: "v1", rallyIndex: 0, title: nil)]

        let result = MatchGrouping.matches(
            from: clips, currentUserId: "me", sharerByVideoId: [:],
            metadataByVideoId: [
                "v1": MatchMetadata(
                    videoId: "v1", title: "Club final", description: nil,
                    homePlayers: ["Coen", "Ana"], awayPlayers: ["Marco", "Li"], format: .mixedDoubles,
                    homePlayerId: nil, awayPlayerId: nil, nearSide: nil,
                    homeNames: ["Coen", "Ana"], awayNames: ["Marco", "Li"],
                    hasCloudPose: false
                )
            ]
        )

        XCTAssertEqual(result.owned.first?.playersLine, "Coen / Ana vs Marco / Li")
        XCTAssertEqual(result.owned.first?.format, .mixedDoubles)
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
        XCTAssertNil(result.owned.first?.playersLine)
    }

    func testMatchWithNeitherSourceKeepsItsDateHeadline() {
        let clips = [titledClip(id: "a", videoId: "v1", rallyIndex: 0, title: nil)]

        let result = MatchGrouping.matches(
            from: clips, currentUserId: "me", sharerByVideoId: [:], metadataByVideoId: [:]
        )

        XCTAssertNil(result.owned.first?.title)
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

    func testFormatMatchDateFormatsExpectedEnglishPosixDate() {
        // 2026-01-05T12:00:00Z falls on Jan 5, 2026 in UTC-11..UTC+11.
        let millis: Int64 = 1_767_614_400_000
        let formatted = formatMatchDate(millis: millis)
        XCTAssertTrue(formatted.contains("2026"), "unexpected formatted date: \(formatted)")
        XCTAssertTrue(formatted.hasPrefix("Jan "), "unexpected formatted date: \(formatted)")
    }
}
