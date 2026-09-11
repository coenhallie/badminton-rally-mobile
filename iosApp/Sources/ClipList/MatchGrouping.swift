import Foundation
import Shared

/// Swift value mirror of RallyClip so grouping is unit-testable without Kotlin construction.
struct ClipInfo: Equatable {
    let id: String
    let videoId: String
    let ownerId: String
    let rallyIndex: Int32
    let createdAtMillis: Int64
    let title: String?
    let durationSeconds: Float
    let annotationCount: Int32
}

extension ClipInfo {
    init(_ clip: RallyClip) {
        self.init(
            id: clip.id, videoId: clip.videoId, ownerId: clip.ownerId,
            rallyIndex: clip.rallyIndex, createdAtMillis: clip.createdAt.toEpochMilliseconds(),
            title: clip.title, durationSeconds: clip.durationSeconds,
            annotationCount: clip.annotationCount
        )
    }
}

struct MatchSummary: Equatable {
    let videoId: String
    let rallyCount: Int
    let latestCreatedAtMillis: Int64
    let coverClipId: String
    let isOwned: Bool
    let sharerEmail: String?
    /// Match name, from videos.title (typed on the phone or in the web app).
    let title: String?
    /// Match description, from videos.description. Phone-only; the web app has no field.
    let description: String?
}

/// The match name the web app stamps onto every clip of a video at cut time.
/// Takes the most common non-nil title rather than the cover clip's, so
/// retitling a single clip in this app doesn't relabel the whole match.
/// Port of Android's `List<RallyClip>.matchTitle()`.
func matchTitle(of clips: [ClipInfo]) -> String? {
    var counts: [String: Int] = [:]
    var order: [String] = []
    for case let title? in clips.map(\.title) {
        if counts[title] == nil { order.append(title) }
        counts[title, default: 0] += 1
    }
    return order.max { (counts[$0] ?? 0) < (counts[$1] ?? 0) }
}

enum MatchGrouping {
    /// Port of ClipListViewModel.toMatches: group by videoId, cover = min rallyIndex,
    /// sort by latest createdAt desc, partition into owned/shared.
    static func matches(
        from clips: [ClipInfo],
        currentUserId: String?,
        sharerByVideoId: [String: String],
        metadataByVideoId: [String: MatchMetadata]
    ) -> (owned: [MatchSummary], shared: [MatchSummary]) {
        let all = Dictionary(grouping: clips, by: \.videoId)
            .map { videoId, list -> MatchSummary in
                let cover = list.min { $0.rallyIndex < $1.rallyIndex } ?? list[0]
                // The shared rule, not a second copy of it: a clip on this
                // phone belongs to whoever is holding the phone, checked first
                // and OR'd in rather than folded into a currentUserId
                // comparison, because currentUserId() is nil in the window
                // before supabase-kt restores the session and gating a local
                // match on it there would flip the coach's own match to "Shared
                // with me" until it finished restoring.
                let owned = LocalClipsKt.isOwnedBy(
                    clipId: cover.id, ownerId: cover.ownerId, currentUserId: currentUserId
                )
                return MatchSummary(
                    videoId: videoId,
                    rallyCount: list.count,
                    latestCreatedAtMillis: list.map(\.createdAtMillis).max() ?? 0,
                    coverClipId: cover.id,
                    isOwned: owned,
                    sharerEmail: owned ? nil : sharerByVideoId[videoId],
                    // videos.title is authoritative; the clip-stamped copy is the
                    // fallback that keeps names on screen when the RPC is unreachable.
                    title: metadataByVideoId[videoId]?.title ?? matchTitle(of: list),
                    description: metadataByVideoId[videoId]?.description_
                )
            }
            .sorted { $0.latestCreatedAtMillis > $1.latestCreatedAtMillis }
        return (all.filter(\.isOwned), all.filter { !$0.isOwned })
    }
}

/// A scored match plus whatever video it has acquired. Port of Android's
/// `MatchRow.Score`.
struct ScoreRowContent: Identifiable {
    let card: ScoreMatchCard
    /// Non-nil once the pipeline has produced clips for this match's video.
    let video: MatchSummary?
    /// Non-nil while a video is attached but not yet clipped.
    let attach: AttachStatus?

    var id: String { card.scoreLogId }
}

/// One row of the match list, which since live scoring holds two kinds of thing: a
/// match cut from a video, and a match scored courtside that may never have one.
/// Port of Android's `MatchRow`.
enum MatchRow: Identifiable {
    case video(MatchSummary)
    case score(ScoreRowContent)

    /// Prefixed: both ids are UUIDs from the same generator and would otherwise collide.
    var id: String {
        switch self {
        case .video(let match):   return "video-\(match.videoId)"
        case .score(let content): return "score-\(content.card.scoreLogId)"
        }
    }

    var sortAtEpochMs: Int64 {
        switch self {
        case .video(let match):   return match.latestCreatedAtMillis
        case .score(let content): return content.card.createdAtEpochMs
        }
    }
}

/// Interleaves the two kinds into one newest-first list, folding a video match into
/// the score match that claims it. Score logs are owner-only by RLS, so this only
/// ever builds the owned section.
///
/// Sorting a bound row on the score log's createdAt rather than its clips' is
/// deliberate: the match was created before the video existed and must not jump
/// down the list when the clips arrive.
///
/// The tie-break on `id` is not decoration, and it must match Android's exactly:
/// the same account on two phones has to produce the same order.
/// Port of Android's `mergeMatchRows`.
func mergeMatchRows(
    videoMatches: [MatchSummary],
    scoreMatches: [ScoreMatchCard],
    attachByScoreLogId: [String: AttachStatus],
    /// Which match each local entry was filmed for, keyed by video id.
    ///
    /// The second way a score match claims a video, and the only one that works
    /// before the cloud pipeline has run: `score_logs.video_id` has a foreign key
    /// to `videos(id)` and stays null until CREATE_ROW, which a device run never
    /// reaches, so the binding lives on `LocalVideoEntry.scoreLogId` instead.
    /// Without this a device-analysed video filmed for a scored match is two rows.
    scoreLogIdByVideoId: [String: String] = [:]
) -> [MatchRow] {
    // uniquingKeysWith rather than uniqueKeysWithValues: a duplicate videoId is
    // unreachable today, but Kotlin's associateBy silently last-wins on one, and
    // this must not trap where Android would not.
    let videoById = Dictionary(videoMatches.map { ($0.videoId, $0) }, uniquingKeysWith: { _, last in last })
    let logIds = Set(scoreMatches.map(\.scoreLogId))
    var claimed = Set(scoreMatches.compactMap(\.videoId))
    // `if let` rather than `?? ""`: an empty-string fallback would let a score
    // card whose id happened to be "" claim every unbound video. Kotlin's `in
    // logIds` cannot make that mistake because null is never a Set member, and
    // this is a port pair whose doc says the two must agree exactly.
    for match in videoMatches {
        if let bound = scoreLogIdByVideoId[match.videoId], logIds.contains(bound) {
            claimed.insert(match.videoId)
        }
    }
    let scoreRows = scoreMatches.map { card in
        MatchRow.score(ScoreRowContent(
            card: card,
            video: card.videoId.flatMap { videoById[$0] }
                ?? videoMatches.first { scoreLogIdByVideoId[$0.videoId] == card.scoreLogId },
            attach: attachByScoreLogId[card.scoreLogId]
        ))
    }
    let videoRows = videoMatches.filter { !claimed.contains($0.videoId) }.map(MatchRow.video)
    return (videoRows + scoreRows).sorted {
        $0.sortAtEpochMs != $1.sortAtEpochMs
            ? $0.sortAtEpochMs > $1.sortAtEpochMs
            : $0.id < $1.id
    }
}

private let matchDateFormatter: DateFormatter = {
    let f = DateFormatter()
    f.locale = Locale(identifier: "en_US_POSIX")
    f.dateFormat = "MMM d, yyyy"   // "Jan 5, 2026" — matches Android formatDate
    return f
}()

func formatMatchDate(millis: Int64) -> String {
    matchDateFormatter.string(from: Date(timeIntervalSince1970: Double(millis) / 1000))
}

/// Label for a single rally row. Every clip of a match carries the match name,
/// so showing it again per row would make the rallies indistinguishable — fall
/// back to the rally number unless the user gave this clip its own title.
/// Port of Android's `clipRowTitle`.
func clipRowTitle(_ clip: ClipInfo, matchTitle: String?) -> String {
    if let title = clip.title, title != matchTitle { return title }
    return "Rally #\(clip.rallyIndex)"
}

/// Headline for a match row. A named match leads with its name; an unnamed one
/// keeps the original date headline. Port of Android's `matchRowPrimary`.
func matchRowPrimary(_ match: MatchSummary) -> String {
    match.title ?? "Match · \(formatMatchDate(millis: match.latestCreatedAtMillis))"
}

/// Sub-line for a match row. When the name takes the headline the date moves
/// down here, so it is never lost from the list. Port of Android's
/// `matchRowSecondary`.
///
/// Sentence case, not the uppercase this used to return: the drawer's redesign
/// carries no uppercase anywhere. Analytics applies `.uppercased()` at its own
/// call site in AnalyticsRows.swift, so the casing is a screen's choice rather
/// than something baked into the string.
func matchRowSecondary(_ match: MatchSummary) -> String {
    let rallies = "\(match.rallyCount) \(match.rallyCount == 1 ? "rally" : "rallies")"
    guard match.title != nil else { return rallies }
    return "\(rallies) · \(formatMatchDate(millis: match.latestCreatedAtMillis))"
}

/// Name for the most-labelled rally in the summary sheet. Goes through the same
/// `clipRowTitle` the list row uses, so the sheet and the row can never name one
/// clip two ways. Falls back to the rally number when the clip has left the
/// list, which a prune racing an in-flight fetch can produce.
/// Port of Android's `topRallyName`.
func topRallyName(clipId: String, rallyIndex: Int32, clips: [ClipInfo], matchTitle: String?) -> String {
    guard let clip = clips.first(where: { $0.id == clipId }) else { return "Rally #\(rallyIndex)" }
    return clipRowTitle(clip, matchTitle: matchTitle)
}

/// What a "My matches" row's trailing swipe should do. Port of Android's
/// `MatchRowSwipe`.
enum MatchRowSwipe {
    /// The ordinary server-backed delete, with this row's own confirmation.
    case delete
    /// Local removal of this entry: the row's video has no server row to delete.
    case removeLocal(LocalVideoEntry)
    /// No gesture at all - see `matchRowSwipe(for:localEntries:deviceStates:)`.
    case none

    /// The entry this swipe removes, or nil for the other two cases. Exists so a
    /// test can assert the outcome without the enum having to be `Equatable`,
    /// which a Kotlin-bridged payload does not give for free.
    var removalTarget: LocalVideoEntry? {
        if case .removeLocal(let entry) = self { return entry }
        return nil
    }

    var isSuppressed: Bool {
        if case .none = self { return true }
        return false
    }

    var isServerDelete: Bool {
        if case .delete = self { return true }
        return false
    }
}

/// What a "My matches" video row's delete swipe should do.
///
/// A row whose video has no server row has nothing for `deleteMatchOrMessage`
/// to act against - that call always fails ("Couldn't delete the match") - so it
/// routes to the local-removal path instead.
///
/// `.none` is the third answer and not a redundant one. A promoted local match
/// keeps its "My matches" row for the whole of a re-run started from the match
/// page's own Analyze: a device run never moves `entry.stage`, and `invalidate`
/// only fires once the run finishes cutting, so the previous run's clips - and
/// therefore this row - persist throughout. Removing then deletes the source
/// video and the clips directory out from under a live decoder and encoder, and
/// falling through to the server delete only produces the error message above.
/// Neither is worth offering, so the gesture is withdrawn, exactly as it is on
/// the "On this phone" row and in the match page's own Remove item. The
/// predicate is `LocalVideoStatus.canRemove(stage:device:)`, the same one every
/// other local-removal affordance on this platform asks.
///
/// Only called for `.video` rows: a `.score` row's bound video is removed by
/// `deleteScoreMatch`/its bound-match path on its own, regardless of whether
/// that video is local, so this deliberately has no case for it.
///
/// Port of Android's `matchRowSwipe`.
func matchRowSwipe(
    for match: MatchSummary,
    localEntries: [LocalVideoEntry],
    deviceStates: [String: LocalAnalysisState]
) -> MatchRowSwipe {
    guard LocalClipsKt.isLocalClipId(id: match.coverClipId) else { return .delete }
    // No entry left for a video that still has clips is not reachable today -
    // the clips are derived from the entry - but the server delete has nothing
    // to act on either way, so it withdraws rather than offering a failing
    // gesture.
    guard let entry = localEntries.first(where: { $0.id == match.videoId }) else { return .none }
    let canRemove = LocalVideoStatus.canRemove(
        stage: entry.stage,
        device: deviceStates[entry.id] ?? .idle
    )
    return canRemove ? .removeLocal(entry) : .none
}
