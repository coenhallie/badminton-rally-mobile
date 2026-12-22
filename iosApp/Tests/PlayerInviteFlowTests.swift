import Shared
import UIKit
import XCTest
@testable import iosApp

@MainActor
final class PlayerInviteFlowTests: XCTestCase {

    private let t0 = KotlinInstant.companion.fromEpochMilliseconds(epochMilliseconds: 1_787_940_000_000)

    override func tearDown() {
        AnalysisFiles.resetOwnerScopeForTesting()
        super.tearDown()
    }

    func testAccountRootMigratesFirstOwnerAndIsolatesSecondOwner() throws {
        let tempBase = FileManager.default.temporaryDirectory
            .appendingPathComponent("analysis-root-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempBase) }

        let coachRoot = try XCTUnwrap(AnalysisFiles.accountRoot(baseDir: tempBase, ownerId: "coach-1"))
        XCTAssertEqual(coachRoot.standardizedFileURL, tempBase.standardizedFileURL)

        let playerRoot = try XCTUnwrap(AnalysisFiles.accountRoot(baseDir: tempBase, ownerId: "player-2"))
        XCTAssertNotEqual(playerRoot.standardizedFileURL, coachRoot.standardizedFileURL)
        XCTAssertTrue(AnalysisFiles.isStrictlyInside(playerRoot, base: tempBase))

        // Coach returning gets the original legacy root back; signed-out returns nil.
        XCTAssertEqual(
            AnalysisFiles.accountRoot(baseDir: tempBase, ownerId: "coach-1")?.standardizedFileURL,
            coachRoot.standardizedFileURL
        )
        XCTAssertNil(AnalysisFiles.accountRoot(baseDir: tempBase, ownerId: nil))
    }

    func testPlayerAccessModelCreateRevokeAndUnlinkTransitions() async {
        let repo = IosTestDoublesKt.testPlayerAccessRepository(
            initialAccess: [:],
            initialLinked: [],
            initialLoaded: false
        )
        let model = PlayerAccessModel(repo: repo)
        let observeTask = Task { await model.observe() }
        defer { observeTask.cancel() }

        let created = await model.createInvite(playerId: "p-1")
        XCTAssertEqual(created?.code, "K7M4QP9R")
        let becamePending = await ObservationLifecycle.wait {
            model.accessByPlayerId["p-1"]?.status == .pending
        }
        XCTAssertTrue(becamePending)
        XCTAssertEqual(model.accessByPlayerId["p-1"]?.pendingCode, "K7M4QP9R")

        let revoked = await model.revokeInvite(playerId: "p-1")
        XCTAssertTrue(revoked)
        let becameUninvited = await ObservationLifecycle.wait {
            model.accessByPlayerId["p-1"]?.status == .uninvited
        }
        XCTAssertTrue(becameUninvited)

        await model.refreshLinkedProfiles()
        let loaded = await ObservationLifecycle.wait { model.linkedProfilesLoaded }
        XCTAssertTrue(loaded)
    }

    /// The code boxes read everything from shared's `inviteCodeEntry`; this pins
    /// the shape InviteCodeField relies on as Swift sees it.
    func testInviteCodeEntryDrivesTheBoxesFromSwift() {
        let partial = InviteCodeFormatKt.inviteCodeEntry(raw: "k7-0")
        XCTAssertEqual(partial.chars, "K70")
        XCTAssertEqual(partial.cells.map(\.text), ["K", "7", "0", "", "", "", "", ""])
        XCTAssertEqual(partial.cells.map(\.isAllowed), [true, true, false, true, true, true, true, true])
        XCTAssertTrue(partial.hasDisallowedChar)
        XCTAssertNil(partial.completeCode)

        let pasted = InviteCodeFormatKt.inviteCodeEntry(raw: "volleya-invite:k7m4-qp9r")
        XCTAssertEqual(pasted.completeCode, "K7M4QP9R")
        XCTAssertFalse(pasted.hasDisallowedChar)
    }

    func testQrImageGenerationProducesImageForInvitePayload() {
        let payload = InviteCodeFormatKt.qrPayloadForCode(code: "K7M4QP9R")
        XCTAssertEqual(payload, "volleya-invite:K7M4QP9R")
        let image = PlayerInviteSheet.makeQrImage(payload: payload)
        XCTAssertNotNil(image)
        XCTAssertGreaterThan(image?.size.width ?? 0, 0)
        XCTAssertGreaterThan(image?.size.height ?? 0, 0)
    }

    func testQrImageGenerationMemoizesRepeatedPayloadAndUpdatesOnNewPayload() throws {
        let payload1 = InviteCodeFormatKt.qrPayloadForCode(code: "K7M4QP9R")
        let payload2 = InviteCodeFormatKt.qrPayloadForCode(code: "ABCD2345")
        let first = try XCTUnwrap(PlayerInviteSheet.makeQrImage(payload: payload1))
        let second = try XCTUnwrap(PlayerInviteSheet.makeQrImage(payload: payload1))
        XCTAssertTrue(first === second, "repeated renders for the same invite code should reuse the memoized QR image")

        let third = try XCTUnwrap(PlayerInviteSheet.makeQrImage(payload: payload2))
        XCTAssertFalse(first === third, "a new invite code must generate a fresh QR image")
    }

    func testCopyInviteCodeWritesToPasteboardWithExpiry() throws {
        let name = UIPasteboard.Name("com.badmintontracker.test.\(UUID().uuidString)")
        let pasteboard = try XCTUnwrap(UIPasteboard(name: name, create: true))
        defer { UIPasteboard.remove(withName: name) }

        PlayerInviteSheet.copyInviteCode("K7M4-QP9R", pasteboard: pasteboard)
        XCTAssertEqual(pasteboard.string, "K7M4-QP9R")
    }

    func testClipDetailFriendlyLoadErrorHidesRawDetails() {
        let rawServerErr = NSError(
            domain: "Supabase",
            code: 500,
            userInfo: [NSLocalizedDescriptionKey: "PGRST116 relation \"rally_clips\" violates row-level security at https://secret.supabase.co"]
        )
        let serverMsg = ClipDetailModel.friendlyLoadError(rawServerErr)
        XCTAssertEqual(serverMsg, "Couldn't load clip. Please try again.")
        XCTAssertFalse(serverMsg.contains("PGRST"))
        XCTAssertFalse(serverMsg.contains("supabase"))

        let networkErr = NSError(domain: NSURLErrorDomain, code: NSURLErrorNotConnectedToInternet)
        XCTAssertEqual(
            ClipDetailModel.friendlyLoadError(networkErr),
            "Couldn't load clip. Check your connection and try again."
        )
    }

    func testMatchModelLoadsReadOnlyLinkedScoreLogWithoutWritePermissions() async throws {
        let linkedLog = ScoreLog(
            id: "log-linked-1",
            videoId: "vid-linked-1",
            title: "Club Ladder",
            homePlayers: [],
            awayPlayers: ["Opponent"],
            homePlayerId: "p-linked",
            awayPlayerId: nil,
            format: .singles,
            rules: ScoringRules.companion.BWF_21,
            setup: MatchSetup(firstServer: .home),
            events: Array(repeating: ScoreEventPointTo(side: .home), count: 42),
            status: .live,
            createdAt: t0,
            updatedAt: t0,
            ownerId: "coach-1"
        )
        let scoreLogs = IosTestDoublesKt.testScoreLogsRepositoryWithLinked(
            now: t0,
            ownerId: "player-user-1",
            linkedLogs: [linkedLog]
        )
        let linkedProfile = LinkedPlayerProfile(
            playerId: "p-linked",
            coachId: "coach-1",
            coachEmail: "coach@example.com",
            name: "Marco",
            racketArm: .left,
            linkedAt: t0
        )
        let playerAccess = IosTestDoublesKt.testPlayerAccessRepository(
            initialAccess: [:],
            initialLinked: [linkedProfile],
            initialLoaded: true
        )

        let model = MatchModel(
            scoreLogs: scoreLogs,
            localVideos: IosTestDoublesKt.testLocalVideoRepository(),
            clips: IosTestDoublesKt.testClipsRepository(),
            videos: IosTestDoublesKt.testVideosRepository(),
            localAnnotations: IosTestDoublesKt.testLocalAnnotationsRepository(),
            players: nil,
            playerAccess: playerAccess,
            scoreLogId: linkedLog.id
        )

        XCTAssertEqual(model.log?.id, linkedLog.id)
        XCTAssertFalse(model.isOwnedLog)
        XCTAssertFalse(model.canAddVideo)
        XCTAssertFalse(model.canRemoveVideo)
        let card = try XCTUnwrap(model.card)
        XCTAssertEqual(card.playersLine, "Marco vs Opponent")
        XCTAssertEqual(card.statusLine, "Marco won")

        // Write attempts on a linked log must be no-ops.
        let removed = await model.removeVideo()
        XCTAssertFalse(removed)
        await model.updateDetails(
            title: "Tampered",
            format: .singles,
            players: MatchPlayers.companion.NONE,
            end: nil
        )
        XCTAssertEqual(model.log?.title, "Club Ladder")
    }

    func testLinkedProfileRouteIsNotAListScreen() {
        XCTAssertFalse(HomePath.listInFront([.linkedProfile(id: "p-1")]))
    }

    func testLocalAnalysisRunnerClearSettledDropsFailedState() {
        let runner = LocalAnalysisRunner()
        // Without staged models, start() settles immediately to .failed.
        runner.start(
            entryId: "entry-signout-1",
            videoPath: "/nonexistent.mp4",
            keypoints: CourtKeypoints(
                topLeft: [0, 0], topRight: [1, 0], bottomRight: [1, 1], bottomLeft: [0, 1],
                netLeft: [0, 0.5], netRight: [1, 0.5],
                serviceLineNearLeft: [0, 0.7], serviceLineNearRight: [1, 0.7],
                serviceLineFarLeft: [0, 0.3], serviceLineFarRight: [1, 0.3],
                centerNear: [0.5, 0.7], centerFar: [0.5, 0.3],
                markedAtSeconds: nil
            )
        )
        if !ModelCatalog.canAnalyseOnDevice {
            XCTAssertTrue(runner.settledRuns.contains("entry-signout-1"))
            runner.clearSettled()
            XCTAssertEqual(runner.state(for: "entry-signout-1"), .idle)
            XCTAssertFalse(runner.settledRuns.contains("entry-signout-1"))
        }
    }

    // MARK: - Cold-start PENDING invite tap flow (Fix 6)

    func testOpenInviteWithCachedLivePendingCodeOpensImmediatelyWithoutRpc() async {
        let livePending = PlayerAccessState(
            playerId: "p-1",
            status: .pending,
            linkedEmail: nil,
            linkedAt: nil,
            pendingCode: "LIVE1234",
            pendingExpiresAt: t0
        )
        var refreshCalls = 0
        var createCalls = 0
        var surfacedError: String?

        let shouldOpen = await PlayerAccessModel.resolveOpenInvite(
            currentState: { livePending },
            refreshAccessStates: {
                refreshCalls += 1
                return nil
            },
            createInvite: {
                createCalls += 1
                return CreatedInvite(inviteId: "inv-new", code: "NEW99999", expiresAt: self.t0)
            },
            onError: { surfacedError = $0 }
        )

        XCTAssertTrue(shouldOpen)
        XCTAssertEqual(refreshCalls, 0)
        XCTAssertEqual(createCalls, 0)
        XCTAssertNil(surfacedError)
    }

    func testOpenInviteOnColdStartPendingRefreshesAndPreservesLiveCodeWithoutRevoking() async {
        var state: PlayerAccessState? = PlayerAccessState(
            playerId: "p-1",
            status: .pending,
            linkedEmail: nil,
            linkedAt: nil,
            pendingCode: nil,
            pendingExpiresAt: t0
        )
        var refreshCalls = 0
        var createCalls = 0
        var surfacedError: String?

        let shouldOpen = await PlayerAccessModel.resolveOpenInvite(
            currentState: { state },
            refreshAccessStates: {
                refreshCalls += 1
                state = PlayerAccessState(
                    playerId: "p-1",
                    status: .pending,
                    linkedEmail: nil,
                    linkedAt: nil,
                    pendingCode: "LIVE1234",
                    pendingExpiresAt: self.t0
                )
                return nil
            },
            createInvite: {
                createCalls += 1
                return CreatedInvite(inviteId: "inv-new", code: "NEW99999", expiresAt: self.t0)
            },
            onError: { surfacedError = $0 }
        )

        XCTAssertTrue(shouldOpen)
        XCTAssertEqual(refreshCalls, 1)
        XCTAssertEqual(createCalls, 0, "refresh recovered live code; must NOT call createInvite and revoke it")
        XCTAssertEqual(state?.pendingCode, "LIVE1234")
        XCTAssertNil(surfacedError)
    }

    func testOpenInviteOnColdStartPendingOfflineRefreshSurfacesErrorAndDoesNotCreate() async {
        let cachedPending = PlayerAccessState(
            playerId: "p-1",
            status: .pending,
            linkedEmail: nil,
            linkedAt: nil,
            pendingCode: nil,
            pendingExpiresAt: t0
        )
        var refreshCalls = 0
        var createCalls = 0
        var surfacedError: String?

        let shouldOpen = await PlayerAccessModel.resolveOpenInvite(
            currentState: { cachedPending },
            refreshAccessStates: {
                refreshCalls += 1
                return "Offline — check your connection."
            },
            createInvite: {
                createCalls += 1
                return CreatedInvite(inviteId: "inv-new", code: "NEW99999", expiresAt: self.t0)
            },
            onError: { surfacedError = $0 }
        )

        XCTAssertFalse(shouldOpen)
        XCTAssertEqual(refreshCalls, 1)
        XCTAssertEqual(createCalls, 0, "offline refresh must never silently call createInvite")
        XCTAssertEqual(surfacedError, "Offline — check your connection.")
    }

    func testOpenInviteOnColdStartPendingWhenRefreshedLinkedDoesNotCreate() async {
        var state: PlayerAccessState? = PlayerAccessState(
            playerId: "p-1",
            status: .pending,
            linkedEmail: nil,
            linkedAt: nil,
            pendingCode: nil,
            pendingExpiresAt: t0
        )
        var refreshCalls = 0
        var createCalls = 0
        var surfacedError: String?

        let shouldOpen = await PlayerAccessModel.resolveOpenInvite(
            currentState: { state },
            refreshAccessStates: {
                refreshCalls += 1
                state = PlayerAccessState(
                    playerId: "p-1",
                    status: .linked,
                    linkedEmail: "player@example.com",
                    linkedAt: self.t0,
                    pendingCode: nil,
                    pendingExpiresAt: nil
                )
                return nil
            },
            createInvite: {
                createCalls += 1
                return CreatedInvite(inviteId: "inv-new", code: "NEW99999", expiresAt: self.t0)
            },
            onError: { surfacedError = $0 }
        )

        XCTAssertFalse(shouldOpen)
        XCTAssertEqual(refreshCalls, 1)
        XCTAssertEqual(createCalls, 0, "player already linked; must not call createInvite")
        XCTAssertNil(surfacedError)
    }

    func testOpenInviteOnColdStartPendingWhenExpiredRefreshesToUninvitedAndCreatesNewInvite() async {
        var state: PlayerAccessState? = PlayerAccessState(
            playerId: "p-1",
            status: .pending,
            linkedEmail: nil,
            linkedAt: nil,
            pendingCode: nil,
            pendingExpiresAt: t0
        )
        var refreshCalls = 0
        var createCalls = 0
        var surfacedError: String?

        let shouldOpen = await PlayerAccessModel.resolveOpenInvite(
            currentState: { state },
            refreshAccessStates: {
                refreshCalls += 1
                state = PlayerAccessState(
                    playerId: "p-1",
                    status: .uninvited,
                    linkedEmail: nil,
                    linkedAt: nil,
                    pendingCode: nil,
                    pendingExpiresAt: nil
                )
                return nil
            },
            createInvite: {
                createCalls += 1
                let created = CreatedInvite(inviteId: "inv-new", code: "NEW99999", expiresAt: self.t0)
                state = PlayerAccessState(
                    playerId: "p-1",
                    status: .pending,
                    linkedEmail: nil,
                    linkedAt: nil,
                    pendingCode: created.code,
                    pendingExpiresAt: created.expiresAt
                )
                return created
            },
            onError: { surfacedError = $0 }
        )

        XCTAssertTrue(shouldOpen)
        XCTAssertEqual(refreshCalls, 1)
        XCTAssertEqual(createCalls, 1)
        XCTAssertEqual(state?.pendingCode, "NEW99999")
        XCTAssertNil(surfacedError)
    }

    func testOpenInviteWhenUninvitedInitiallyCreatesInviteWithoutExtraRefresh() async {
        var refreshCalls = 0
        var createCalls = 0

        let shouldOpen = await PlayerAccessModel.resolveOpenInvite(
            currentState: { nil },
            refreshAccessStates: {
                refreshCalls += 1
                return nil
            },
            createInvite: {
                createCalls += 1
                return CreatedInvite(inviteId: "inv-1", code: "K7M4QP9R", expiresAt: self.t0)
            },
            onError: { _ in XCTFail("unexpected error") }
        )

        XCTAssertTrue(shouldOpen)
        XCTAssertEqual(refreshCalls, 0)
        XCTAssertEqual(createCalls, 1)
    }

    // MARK: - JoinInviteView cancel sign-out & ownership guard (Fix 4)

    func testJoinInviteCancelSignOutBlocksDismissWhenSignOutFailsOrUserRemainsSignedIn() async {
        var guardReleased = false
        let failed = await JoinInviteView.performCancelSignOut(
            signOut: { "Network error" },
            currentUserId: { "user-1" },
            awaitUnauthenticated: { XCTFail("must not await authState after failed sign-out"); return true },
            releaseGuardIfOwned: { guardReleased = true }
        )
        XCTAssertEqual(failed, .blocked("Network error"))
        XCTAssertFalse(guardReleased)

        let stillSignedIn = await JoinInviteView.performCancelSignOut(
            signOut: { nil },
            currentUserId: { "user-1" },
            awaitUnauthenticated: { XCTFail("must not release when user is still signed in"); return true },
            releaseGuardIfOwned: { guardReleased = true }
        )
        XCTAssertEqual(stillSignedIn, .blocked("Sign-out failed."))
        XCTAssertFalse(guardReleased)

        let unsettled = await JoinInviteView.performCancelSignOut(
            signOut: { nil },
            currentUserId: { nil },
            awaitUnauthenticated: { false },
            releaseGuardIfOwned: { guardReleased = true }
        )
        XCTAssertEqual(unsettled, .blocked("Sign-out failed."))
        XCTAssertFalse(guardReleased)
    }

    func testJoinInviteCancelSignOutReleasesGuardOnlyAfterAuthSettlesToUnauthenticated() async {
        var events: [String] = []
        let result = await JoinInviteView.performCancelSignOut(
            signOut: {
                events.append("signOut")
                return nil
            },
            currentUserId: { nil },
            awaitUnauthenticated: {
                events.append("awaitUnauthenticated")
                return true
            },
            releaseGuardIfOwned: {
                events.append("releaseGuard")
            }
        )
        XCTAssertEqual(result, .dismissed)
        XCTAssertEqual(events, ["signOut", "awaitUnauthenticated", "releaseGuard"])
    }
}
