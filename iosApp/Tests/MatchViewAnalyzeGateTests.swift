import Shared
import XCTest
@testable import iosApp

/// The match page's own "Analyze" overflow item. Mirrors Android's
/// `MatchScreenAnalyzeGateTest`. Delegates to `LocalVideoStatus.canAnalyze`,
/// already exhaustively tested in `LocalVideoStatusTests`, so these pin the
/// match page's own wiring of it rather than re-proving the underlying rule.
final class MatchViewAnalyzeGateTests: XCTestCase {

    private func entry(stage: AnalyzeStage) -> LocalVideoEntry {
        LocalVideoEntry(
            id: "e1", uri: "file:///v/e1.mp4", displayName: "e1.mp4",
            durationMs: 1_000, sizeBytes: 1, addedAtEpochMs: 0,
            title: nil, description: nil, keypoints: nil, stage: stage,
            failedStep: nil, failureMessage: nil, resultSeen: false, scoreLogId: nil
        )
    }

    func testAnalyzeIsOfferedForAFreshOrFailedEntryWithNoDeviceRun() {
        XCTAssertTrue(canAnalyzeLocalVideo(entry: entry(stage: .local), device: .idle))
        XCTAssertTrue(canAnalyzeLocalVideo(entry: entry(stage: .failed), device: .idle))
    }

    func testAnalyzeIsHiddenWhileADeviceRunIsInFlight() {
        // A device run leaves the stage on LOCAL for its whole length; asking
        // the stage alone leaves this item live over the run it started - the
        // same trap Remove was fixed for one item above this one.
        XCTAssertFalse(canAnalyzeLocalVideo(entry: entry(stage: .local), device: .analysing(fraction: 0.4)))
        XCTAssertFalse(canAnalyzeLocalVideo(entry: entry(stage: .failed), device: .cutting(done: 1, total: 9)))
    }

    func testAnalyzeIsHiddenForASettledOrMidPipelineStage() {
        XCTAssertFalse(canAnalyzeLocalVideo(entry: entry(stage: .uploading), device: .idle))
        XCTAssertFalse(canAnalyzeLocalVideo(entry: entry(stage: .processing), device: .idle))
        XCTAssertFalse(canAnalyzeLocalVideo(entry: entry(stage: .analyzed), device: .idle))
    }

    func testAnalyzeIsHiddenWhenThereIsNoEntry() {
        XCTAssertFalse(canAnalyzeLocalVideo(entry: nil, device: .idle))
    }
}
