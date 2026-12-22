import Shared
import XCTest
@testable import iosApp

/// A player's page and what it starts: the matches its Matches tab lists, when
/// the page closes itself, and the player a match added from it is for. A new
/// scored match has them at home; a recorded or imported video has them at
/// home and at the near end. Mirrors androidApp's PlayerScreenStateTest,
/// NewMatchViewModelTest and NewLocalVideoEntryTest on the same rules.
@MainActor
final class PlayerViewTests: XCTestCase {

    private let t0 = KotlinInstant.companion.fromEpochMilliseconds(epochMilliseconds: 1_787_940_000_000)

    // MARK: - New match

    func testANewMatchForAPlayerMakesThemHome() {
        let repo = SwiftInteropKt.testScoreLogsRepository(now: t0, ownerId: "owner-1")

        let id = NewMatchView.createMatch(
            in: repo, title: "Thu League", rules: ScoringRules.companion.BWF_21, playerId: "p-marco"
        )

        let log = repo.get(id: id)
        XCTAssertEqual(log?.homePlayerId, "p-marco")
        XCTAssertNil(log?.awayPlayerId)
        XCTAssertEqual(log?.homePlayers, [])
        XCTAssertEqual(log?.awayPlayers, [])
        XCTAssertEqual(log?.title, "Thu League")
    }

    func testANewMatchFromPlayersHasNobodyOnIt() {
        let repo = SwiftInteropKt.testScoreLogsRepository(now: t0, ownerId: "owner-1")

        let id = NewMatchView.createMatch(
            in: repo, title: "Thu League", rules: ScoringRules.companion.BWF_21, playerId: nil
        )

        XCTAssertNil(repo.get(id: id)?.homePlayerId)
        XCTAssertNil(repo.get(id: id)?.awayPlayerId)
    }

    // MARK: - A video added for a player

    private func newEntry(forMatch: MatchTarget?, forPlayer: String?) -> LocalVideoEntry {
        LocalVideoIntake.newEntry(
            id: "e1", uri: "LocalVideos/e1.mp4", displayName: "m.mp4",
            durationMs: 1000, sizeBytes: 2, addedAtEpochMs: 1,
            forMatch: forMatch, forPlayer: forPlayer
        )
    }

    func testAVideoAddedForAPlayerHasThemAtHomeAndAtTheNearEnd() {
        let entry = newEntry(forMatch: nil, forPlayer: "p-marco")

        XCTAssertEqual(entry.homePlayerId, "p-marco")
        XCTAssertEqual(entry.nearSide, .home)
        XCTAssertNil(entry.awayPlayerId)
        XCTAssertEqual(entry.homePlayers, [])
        XCTAssertEqual(entry.awayPlayers, [])
        XCTAssertEqual(entry.stage, .local)
    }

    func testAVideoAddedFromElsewhereHasNobodyAndNoEnd() {
        let entry = newEntry(forMatch: MatchTarget(scoreLogId: "log-1", title: "Thu League"), forPlayer: nil)

        XCTAssertNil(entry.homePlayerId)
        XCTAssertNil(entry.nearSide, "an end was claimed for a video nobody said who was in")
        // A pick for a match carries that match's name and link, as before.
        XCTAssertEqual(entry.scoreLogId, "log-1")
        XCTAssertEqual(entry.title, "Thu League")
    }

    // MARK: - The Matches tab

    private func entry(_ id: String, home: String?) -> LocalVideoEntry {
        LocalVideoEntry(
            id: id, uri: "LocalVideos/\(id).mp4", displayName: "m.mp4",
            durationMs: 48_000, sizeBytes: 2, addedAtEpochMs: 1_787_940_000_000,
            title: nil, description: nil, keypoints: nil,
            stage: .local, failedStep: nil, failureMessage: nil, resultSeen: false,
            scoreLogId: nil,
            homePlayerId: home, awayPlayerId: nil, homePlayers: [], awayPlayers: [], nearSide: nil
        )
    }

    private func sharedClip() -> RallyClip {
        RallyClip(
            id: "v-shared-c1", videoId: "v-shared", ownerId: "user-other",
            rallyIndex: 1, startTimestamp: 0, endTimestamp: 5, durationSeconds: 5,
            clipStoragePath: "user-other/v-shared/rally_1.mp4",
            thumbnailStoragePath: nil, title: nil, annotationCount: 0,
            createdAt: t0
        )
    }

    private var list: MatchList {
        let marco = Player(id: "p-marco", ownerId: "user-self", name: "Marco", racketArm: nil, createdAt: t0, updatedAt: t0)
        return MatchListBuilderKt.buildMatchList(input: MatchListInput(
            clips: [sharedClip()], currentUserId: "user-self",
            sharerByVideoId: [:], metadataByVideoId: [:], scoreLogs: [],
            localEntries: [entry("e-marco", home: "p-marco"), entry("e-nobody", home: nil)],
            cloudProgress: [:], deviceRuns: [:],
            storedTrackIds: [], storedSkeletonIds: [],
            deviceClipCounts: [:], localNoteCounts: [:],
            players: [marco],
            linkedProfiles: [],
            linkedScoreLogs: []
        ))
    }

    func testAPlayersMatchesAreTheirOwnAndNoneShared() {
        let all = list
        XCTAssertFalse(all.shared.isEmpty, "the fixture has no shared match to hide")

        let theirs = MatchesList.listed(all, playerId: "p-marco")

        XCTAssertEqual(theirs.mine.map(\.key), ["video-e-marco"])
        XCTAssertTrue(theirs.shared.isEmpty, "Shared with me showed on a player's page")
    }

    func testPlayerMatchRoutingUsesTheAvailableSectionsAndNeverBorrowsTracking() throws {
        let owner = "p-marco"
        let player = Player(id: owner, ownerId: "user-self", name: "Marco", racketArm: nil, createdAt: t0, updatedAt: t0)
        let ids = ["tracked", "raw", "other", "fourth", "fifth"]
        let rows = MatchListBuilderKt.buildMatchList(input: MatchListInput(
            clips: [sharedClip()], currentUserId: "user-self",
            sharerByVideoId: [:], metadataByVideoId: [:], scoreLogs: [],
            localEntries: ids.map { entry($0, home: $0 == "other" ? "p-other" : owner) },
            cloudProgress: [:], deviceRuns: [:], storedTrackIds: ["tracked", "other"], storedSkeletonIds: [],
            deviceClipCounts: ["tracked": KotlinInt(int: 2)], localNoteCounts: [:],
            players: [player], linkedProfiles: [], linkedScoreLogs: []
        ))
        let matches = MatchesList.listed(rows, playerId: owner).mine
        XCTAssertEqual(Set(matches.compactMap(\.entryId)), ["tracked", "raw", "fourth", "fifth"])
        let tracked = try XCTUnwrap(matches.first { $0.entryId == "tracked" })
        let raw = try XCTUnwrap(matches.first { $0.entryId == "raw" })
        let route = MatchRoute.forPlayer(owner, item: tracked)
        XCTAssertEqual(route.section, .analysis)
        XCTAssertEqual(route.focusedPlayerId, owner)
        XCTAssertEqual(route.entryId, "tracked")
        XCTAssertEqual(MatchRoute.forPlayer(owner, item: raw, section: .analysis).section, .match)
        XCTAssertEqual(MatchRoute.forPlayer(owner, item: tracked, section: .rallies).section, .rallies)
        XCTAssertNil(MatchRoute.forPlayer("p-other", item: tracked).focusedPlayerId)
    }

    func testAnalysisSideFollowsIdentityNotDisplayNameOrMatchOrder() {
        let both = CourtSideNames(near: "Alex", far: "Alex", nearArm: nil, farArm: nil,
                                  nearPlayerId: "p1", farPlayerId: "p2")
        XCTAssertEqual(AnalysisFocus.side(for: "p1", names: both), .near)
        XCTAssertEqual(AnalysisFocus.side(for: "p2", names: both), .far)
        XCTAssertNil(AnalysisFocus.side(for: "p2", names: nil))
        XCTAssertNil(AnalysisFocus.side(for: "unknown", names: both))
        XCTAssertNil(AnalysisFocus.side(for: nil, names: both))
        XCTAssertNil(AnalysisFocus.side(for: "p1", names: CourtSideNames(
            near: "A", far: "A", nearArm: nil, farArm: nil, nearPlayerId: "p1", farPlayerId: "p1"
        )))
    }

    func testAnalysisOpensOnReplayFromMatchesAndPlayerHistory() {
        let panels: [AnalyticsPanel] = [.replay, .heatmap, .base, .drills]
        XCTAssertEqual(AnalysisFocus.openingPanel(panels, playerSide: .far, tracked: [.near, .far]), .replay)
        XCTAssertEqual(AnalysisFocus.openingPanel(panels, playerSide: nil, tracked: [.near, .far]), .replay)
        XCTAssertEqual(AnalysisFocus.openingPanel(panels, playerSide: .far, tracked: [.near]), .replay)
    }

    func testWithoutReplayAnalysisKeepsPlayerSpecificFallbacks() {
        let panels: [AnalyticsPanel] = [.heatmap, .skeleton]
        XCTAssertEqual(AnalysisFocus.openingPanel(panels, playerSide: nil, tracked: [.near]), .heatmap)
        XCTAssertEqual(AnalysisFocus.openingPanel(panels, playerSide: .near, tracked: [.near]), .heatmap)
        XCTAssertEqual(AnalysisFocus.openingPanel(panels, playerSide: .far, tracked: [.near]), .skeleton)
    }

    func testMissingPositionOnlyAffectsPositionPanels() {
        XCTAssertTrue(AnalysisFocus.missingPosition(for: .far, tracked: [.near], panel: .heatmap))
        XCTAssertTrue(AnalysisFocus.missingPosition(for: .far, tracked: [.near], panel: .drills))
        XCTAssertFalse(AnalysisFocus.missingPosition(for: .far, tracked: [.near], panel: .skeleton))
        XCTAssertFalse(AnalysisFocus.missingPosition(for: .far, tracked: [.near], panel: .replay))
        XCTAssertFalse(AnalysisFocus.missingPosition(for: .far, tracked: [.far], panel: .base))
    }

    func testCloudAndPhoneUUIDCasingPreservesOneMatchAndBothSources() throws {
        let local = "CFAE1287-2F17-431A-B42D-A45B9B755178"
        let cloud = local.lowercased()
        let clip = RallyClip(
            id: "rally", videoId: cloud, ownerId: "user-self", rallyIndex: 1,
            startTimestamp: 1, endTimestamp: 6, durationSeconds: 5,
            clipStoragePath: "clip.mp4", thumbnailStoragePath: nil, title: nil,
            annotationCount: 0, createdAt: t0
        )
        let matches = MatchListBuilderKt.buildMatchList(input: MatchListInput(
            clips: [clip], currentUserId: "user-self", sharerByVideoId: [:],
            metadataByVideoId: [:], scoreLogs: [], localEntries: [entry(local, home: "p1")],
            cloudProgress: [:], deviceRuns: [:], storedTrackIds: [local], storedSkeletonIds: [local],
            deviceClipCounts: [:], localNoteCounts: [:], players: [], linkedProfiles: [], linkedScoreLogs: []
        ))
        XCTAssertEqual(matches.mine.count, 1)
        let item = try XCTUnwrap(matches.forPlayer(playerId: "p1").first)
        XCTAssertEqual(item.entryId, local)
        XCTAssertEqual(item.videoId, cloud)
        XCTAssertEqual(item.heatmapId, local)
        XCTAssertEqual(item.clipCount, 1)
        XCTAssertEqual(MatchPageSectionKt.matchPageSections(item: item), [.match, .rallies, .analysis])
    }

    func testAllMatchesListsEverything() {
        let all = list

        let listed = MatchesList.listed(all, playerId: nil)

        XCTAssertEqual(listed.mine.map(\.key), all.mine.map(\.key))
        XCTAssertEqual(listed.shared.map(\.key), all.shared.map(\.key))
    }

    // MARK: - The page closing itself

    func testThePageClosesOnceThePlayerHasLeftTheList() {
        // Deleted here, or on another device and dropped by a refresh.
        XCTAssertTrue(PlayerView.gone(present: false, wasPresent: true, loaded: true))
        XCTAssertFalse(PlayerView.gone(present: true, wasPresent: true, loaded: true))
    }

    func testAPageOpenedBeforeThePlayersLoadedWaitsForThem() {
        XCTAssertFalse(PlayerView.gone(present: false, wasPresent: false, loaded: false))
        XCTAssertTrue(PlayerView.gone(present: false, wasPresent: false, loaded: true))
    }

    // MARK: - Single-pass player summaries

    func testActivityIncludesOnlyThisPlayersMatchesAndTraining() {
        func session(_ id: String, _ player: String?) -> DrillSessionLog {
            DrillSessionLog(
                id: id, exerciseId: "drill", playerId: player, matchId: nil,
                completedAtEpochMs: 100, setsCompleted: 1, setsTarget: 1,
                durationSeconds: 90, effort: .solid, note: "", loggedByUserId: nil
            )
        }
        let history = [session("unassigned", nil), session("theirs", "p-marco"), session("other", "p-li")]
        let own = PlayerActivity(playerId: "p-marco", list: list, logs: history)
        XCTAssertEqual(own.matches.map(\.key), ["video-e-marco"])
        XCTAssertEqual(own.sessions.map(\.id), ["theirs"])
        let empty = PlayerActivity(playerId: "p-empty", list: list, logs: history)
        XCTAssertTrue(empty.matches.isEmpty)
        XCTAssertTrue(empty.sessions.isEmpty)
    }

    func testPlayerSummariesMatchSharedPlayerSummary() {
        let older = LocalVideoEntry(
            id: "e-older", uri: "LocalVideos/e-older.mp4", displayName: "m1.mp4",
            durationMs: 48_000, sizeBytes: 2, addedAtEpochMs: 1_787_940_000_000,
            title: nil, description: nil, keypoints: nil,
            stage: .local, failedStep: nil, failureMessage: nil, resultSeen: false,
            scoreLogId: nil,
            homePlayerId: "p-marco", awayPlayerId: "p-li", homePlayers: [], awayPlayers: [], nearSide: nil
        )
        let newer = LocalVideoEntry(
            id: "e-newer", uri: "LocalVideos/e-newer.mp4", displayName: "m2.mp4",
            durationMs: 48_000, sizeBytes: 2, addedAtEpochMs: 1_788_000_000_000,
            title: nil, description: nil, keypoints: nil,
            stage: .local, failedStep: nil, failureMessage: nil, resultSeen: false,
            scoreLogId: nil,
            homePlayerId: "p-marco", awayPlayerId: nil, homePlayers: [], awayPlayers: [], nearSide: nil
        )
        let marco = Player(id: "p-marco", ownerId: "user-self", name: "Marco", racketArm: nil, createdAt: t0, updatedAt: t0)
        let li = Player(id: "p-li", ownerId: "user-self", name: "Li", racketArm: nil, createdAt: t0, updatedAt: t0)
        let matchList = MatchListBuilderKt.buildMatchList(input: MatchListInput(
            clips: [sharedClip()], currentUserId: "user-self",
            sharerByVideoId: [:], metadataByVideoId: [:], scoreLogs: [],
            localEntries: [older, newer],
            cloudProgress: [:], deviceRuns: [:],
            storedTrackIds: [], storedSkeletonIds: [],
            deviceClipCounts: ["e-older": KotlinInt(int: 5), "e-newer": KotlinInt(int: 3)],
            localNoteCounts: [:],
            players: [marco, li],
            linkedProfiles: [],
            linkedScoreLogs: []
        ))

        let summaries = PlayersScreen.playerSummaries(from: matchList)

        XCTAssertEqual(summaries["p-marco"], PlayerMatchesKt.playerSummary(list: matchList, playerId: "p-marco"))
        XCTAssertEqual(summaries["p-li"], PlayerMatchesKt.playerSummary(list: matchList, playerId: "p-li"))
        XCTAssertNil(summaries["p-none"])
        let away = PlayerActivity(playerId: "p-li", list: matchList, logs: [])
        XCTAssertEqual(away.matches.map(\.key), ["video-e-older"])
    }
}

extension PlayerViewTests {
    func testReviewFollowsTheChosenProfileByIDAcrossReports() {
        let names = CourtSideNames(near: "Alex", far: "Alex", nearArm: nil, farArm: nil,
                                   nearPlayerId: "a", farPlayerId: "b")
        let review = MatchReview()
        review.begin(video: "match", player: "a")
        review.select(.far, names: names)
        review.panel = .base
        XCTAssertEqual(review.playerId, "b")
        XCTAssertEqual(review.startingSide(names), .far)
        let reassigned = CourtSideNames(near: "Alex", far: "Alex", nearArm: nil, farArm: nil,
                                        nearPlayerId: "b", farPlayerId: "a")
        XCTAssertEqual(review.startingSide(reassigned), .near)
        XCTAssertNil(review.startingSide(nil))
    }

    func testReviewKeepsUnlinkedEndAndPlaybackOnlyForThisRecording() {
        let review = MatchReview()
        review.begin(video: "one", player: "a")
        review.select(.far, names: nil)
        review.scope = .match
        review.panel = .replay
        review.mode = .combined
        review.remember(seconds: 6.32, video: "one")
        review.begin(video: "one", player: "a")
        XCTAssertNil(review.playerId)
        XCTAssertEqual(review.startingSide(nil), .far)
        XCTAssertEqual(review.scope, .match)
        XCTAssertEqual(review.mode, .combined)
        XCTAssertEqual(review.seconds, 6.32)
        review.begin(video: "two", player: "a")
        review.remember(seconds: 9, video: "one")
        XCTAssertEqual(review.playerId, "a")
        XCTAssertNil(review.panel)
        XCTAssertNil(review.seconds)
        XCTAssertEqual(review.scope, .rallies)
        XCTAssertEqual(review.mode, .court)
    }
}
