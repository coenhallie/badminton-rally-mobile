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
                // A clip on this phone belongs to whoever is holding the phone -
                // ownership does not route through auth. Checked first and OR'd
                // in rather than folded into a currentUserId comparison:
                // currentUserId() is nil in the window before supabase-kt
                // restores the session, and gating a local match on it there
                // would flip the coach's own match to "Shared with me" until
                // the session finished restoring.
                let owned = LocalClipsKt.isLocalClipId(id: cover.id)
                    || (currentUserId != nil && cover.ownerId == currentUserId)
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

/// Which local entry (if any) a "My matches" video row's delete swipe should
/// route removal to, because the row's video has no server row for
/// `deleteMatchOrMessage` to act against - that call always fails ("Couldn't
/// delete the match"). `nil` means the ordinary server-backed delete
/// confirmation applies. Port of Android's `localRemovalTarget`.
///
/// Only called for `.video` rows: a `.score` row's bound video is removed by
/// `deleteScoreMatch`/its bound-match path on its own, regardless of whether
/// that video is local, so this deliberately has no case for it.
func localRemovalTarget(for match: MatchSummary, localEntries: [LocalVideoEntry]) -> LocalVideoEntry? {
    guard LocalClipsKt.isLocalClipId(id: match.coverClipId) else { return nil }
    return localEntries.first { $0.id == match.videoId }
}
