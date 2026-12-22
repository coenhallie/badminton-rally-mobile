import SwiftUI
import Shared

/// The match page's Points section: the score header, the tag tally and one row
/// per rally or moment, newest first. Lifted from `ScoreMatchView`: same header,
/// same tally gate, same newest-first list, which is the match's timeline so a
/// moment sits among the rallies by when it was logged. The Score/Resume button
/// is omitted rather than disabled once there is nothing left to score - undo
/// lives on the board itself, not on this page.
///
/// Every row sits in the page's 24pt gutter, as every other section does: at the
/// list's own inset, switching from Points to Match moved the page's left edge.
/// The vertical insets are androidApp's `PointsFacet`'s, the header's top being
/// `MatchPageLayout.rowInset` like a rally row's, which the page's gap under the
/// section row counts on.
struct PointsFacet: View {
    let log: ScoreLog
    /// The coach's players: a side a profile holds is named from these.
    let players: [Player]
    let card: ScoreMatchCard?
    let tally: ScoreTagSummary
    let timeline: [TimelineEntry]
    let match: MatchState?
    var canScore: Bool = true
    /// `MatchView` pushes the board itself now, rather than this being a bare
    /// `NavigationLink(value:)` resolved by an ambient destination - the match
    /// page it lands back on after a finish must be this exact instance, not a
    /// freshly pushed one, and only the pusher can guarantee that.
    let onScore: () -> Void

    var body: some View {
        Section {
            VStack(alignment: .leading, spacing: 4) {
                Text(card?.scoreLine ?? "")
                    .volleyaType(VolleyaType.headlineMedium)
                    .foregroundStyle(Courtside.enabled ? Courtside.accent : Volleya.text)
                // The legend for the score above it: which number is whose. Always
                // drawn, unlike the list row's players line, so it falls back to
                // Home vs Away.
                Text("\(log.sideName(side: .home, players: players)) vs \(log.sideName(side: .away, players: players))")
                    .volleyaType(VolleyaType.bodyLarge)
                    .foregroundStyle(Volleya.text)
                Text([card?.statusLine, log.format?.label, rulesSummary(log.rules)].compactMap { $0 }.joined(separator: " · "))
                    .volleyaType(VolleyaType.bodySmall)
                    .foregroundStyle(Volleya.textSecondary)
                // Absent rather than disabled on a finished or read-only match: there is
                // nothing left to score, and undo lives on the board itself.
                if canScore && log.status == .live {
                    Button(action: onScore) {
                        Text(match.map { ScoreMatchCardKt.scoreButtonLabel(state: $0) } ?? "Score")
                            .volleyaType(VolleyaType.titleLarge)
                            .foregroundStyle(Volleya.onAccent)
                            .padding(.horizontal, 20)
                            .padding(.vertical, 10)
                            .background(Volleya.accent)
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                    .padding(.top, 8)
                }
            }
            .courtsidePanel()
            .pointsListRow(top: MatchPageLayout.rowInset, bottom: 16)
        }

        // How the match was tagged courtside, in the rally page's visual language
        // so the two summaries read as the same thing.
        if !tally.isEmpty {
            Section {
                VStack(alignment: .leading, spacing: 8) {
                    Text(tally.headline)
                        .volleyaType(VolleyaType.titleMedium)
                        .foregroundStyle(Volleya.text)
                    // A match with only note moments has a headline and no labels:
                    // an empty row would add a gap under it.
                    if !tally.labels.isEmpty {
                        // 12 across and 8 down, as androidApp's tally FlowRow.
                        ChipFlow(spacing: 12, rowSpacing: 8) {
                            ForEach(tally.labels, id: \.name) { label in
                                HStack(spacing: 4) {
                                    LabelBadge(name: label.name, colorKey: label.colorKey)
                                    Text("\(label.count)")
                                        .volleyaType(VolleyaType.bodySmall)
                                        .foregroundStyle(Volleya.textSecondary)
                                }
                            }
                        }
                    }
                }
                .courtsidePanel()
                .pointsListRow(top: 12, bottom: 12)
            }
        }

        if timeline.isEmpty {
            // No action of its own: the Score button in the header above is
            // the one that fills this list.
            Section {
                VolleyaEmptyState(
                    systemImage: "list.number",
                    title: "Nothing logged yet",
                    message: "Points you score and moments you log are listed here."
                ) { EmptyView() }
                .listRowInsets(EdgeInsets())
                .listRowSeparator(.hidden)
                .listSectionSeparator(.hidden, edges: .top)
                .listRowBackground(Color.clear)
            }
        } else {
            // Newest first: courtside, the rally you care about is the last one.
            Section {
                ForEach(timeline.reversed().map(TimelineRow.init)) { row in
                    switch onEnum(of: row.entry) {
                    case .rally(let rally): pointRow(rally.point).pointsListRow(top: 10, bottom: 10)
                    case .moment(let moment): momentRow(moment.moment).pointsListRow(top: 10, bottom: 10)
                    case .correction(let correction):
                        Text(correction.label)
                            .volleyaType(VolleyaType.titleMedium)
                            .foregroundStyle(Volleya.text)
                            .pointsListRow(top: 10, bottom: 10)
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func pointRow(_ point: ScoredPoint) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 12) {
                Text("\(point.scoreAfter.home)-\(point.scoreAfter.away)")
                    .volleyaType(VolleyaType.titleMedium)
                    .foregroundStyle(Volleya.text)
                    .monospacedDigit()
                    .padding(.horizontal, Courtside.enabled ? 12 : 0)
                    .padding(.vertical, Courtside.enabled ? 8 : 0)
                    .background(Courtside.enabled ? (point.wonBy == .home ? Courtside.accent : Courtside.violet).opacity(0.14) : .clear,
                                in: RoundedRectangle(cornerRadius: 12))
                Text(log.sideName(side: point.wonBy, players: players))
                    .volleyaType(VolleyaType.bodyLarge)
                    .foregroundStyle(Volleya.textSecondary)
            }
            if !point.tags.isEmpty {
                ChipFlow(spacing: 6) {
                    ForEach(point.tags, id: \.labelName) { tag in
                        LabelBadge(name: tag.labelName, colorKey: tag.labelColor)
                    }
                }
            }
            if let comment = point.comment, !comment.trimmingCharacters(in: .whitespaces).isEmpty {
                Text(comment).volleyaType(VolleyaType.bodySmall).foregroundStyle(Volleya.textSecondary)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// A moment, shaped like a rally's row so the two read as one list: the time
    /// where a rally has its score, and "Moment" where it has who won it.
    @ViewBuilder
    private func momentRow(_ moment: LoggedMoment) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 12) {
                Text(MomentsKt.clockTime(at: moment.loggedAt))
                    .volleyaType(VolleyaType.titleMedium)
                    .foregroundStyle(Volleya.text)
                Text("Moment")
                    .volleyaType(VolleyaType.bodyLarge)
                    .foregroundStyle(Volleya.textSecondary)
            }
            if !moment.tags.isEmpty {
                ChipFlow(spacing: 6) {
                    ForEach(moment.tags, id: \.labelName) { tag in
                        LabelBadge(name: tag.labelName, colorKey: tag.labelColor)
                    }
                }
            }
            if let comment = moment.comment, !comment.trimmingCharacters(in: .whitespaces).isEmpty {
                Text(comment).volleyaType(VolleyaType.bodySmall).foregroundStyle(Volleya.textSecondary)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// "21 points, best of 3". Rules are shared; this sentence is iOS copy.
    private func rulesSummary(_ rules: ScoringRules) -> String {
        let games = rules.gamesToWin == 1 ? "single game" : "best of \(rules.gamesToWin * 2 - 1)"
        return "\(rules.pointsToWin) points, \(games)"
    }
}

/// A timeline entry with an id that survives a new row arriving. Offsets would
/// re-identify, and so re-animate, every row below a newly logged moment.
private struct TimelineRow: Identifiable {
    let entry: TimelineEntry
    var id: String {
        switch onEnum(of: entry) {
        case .rally(let r): return "point-\(r.point.ordinal)"
        case .moment(let m): return "moment-\(m.moment.id)"
        case .correction(let correction): return "correction-\(correction.ordinal)"
        }
    }
}

private extension View {
    /// A Points row's list chrome: the page's gutter either side, the given
    /// insets above and below, a separator edge to edge in the border token
    /// rather than the system grey, no rule above a section's first row, and
    /// no fill of its own, as `.rallyListRow()` does for a rally.
    func pointsListRow(top: CGFloat, bottom: CGFloat) -> some View {
        listRowInsets(EdgeInsets(top: top, leading: VolleyaGutter.page, bottom: bottom, trailing: VolleyaGutter.page))
            .fullBleedListSeparator()
            .listRowSeparatorTint(Volleya.border)
            .listSectionSeparator(.hidden, edges: .top)
            .listRowBackground(Color.clear)
    }
}
