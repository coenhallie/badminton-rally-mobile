package com.badmintontracker.android.match

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.badmintontracker.android.clipdetail.LabelBadge
import com.badmintontracker.android.cliplist.LabelCountChip
import com.badmintontracker.android.ui.components.VolleyaButton
import com.badmintontracker.android.ui.components.VolleyaButtonVariant
import com.badmintontracker.android.ui.components.VolleyaEmptyState
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.components.courtsidePanel
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.shared.players.Player
import com.badmintontracker.shared.scoring.LoggedMoment
import com.badmintontracker.shared.scoring.MatchState
import com.badmintontracker.shared.scoring.ScoreLog
import com.badmintontracker.shared.scoring.ScoreLogStatus
import com.badmintontracker.shared.scoring.ScoreMatchCard
import com.badmintontracker.shared.scoring.ScoreTagSummary
import com.badmintontracker.shared.scoring.ScoredPoint
import com.badmintontracker.shared.scoring.Side
import com.badmintontracker.shared.scoring.TimelineEntry
import com.badmintontracker.shared.scoring.clockTime
import com.badmintontracker.shared.scoring.scoreButtonLabel
import com.badmintontracker.shared.scoring.sideName

/**
 * The points half of a match: the score header card, the tag tally card, and
 * one row per rally or moment, newest first. Mirrors iOS `PointsFacet`.
 */
fun LazyListScope.pointsFacet(
    log: ScoreLog,
    players: List<Player>,
    card: ScoreMatchCard?,
    tally: ScoreTagSummary,
    timeline: List<TimelineEntry>,
    match: MatchState?,
    onScore: () -> Unit,
    canScore: Boolean = true,
) {
    item(key = "points-header") {
        Column(
            modifier = Modifier
                .courtsideContentWidth()
                .padding(start = MatchPageGutter, end = MatchPageGutter, top = MatchSectionGap, bottom = 12.dp)
                .courtsidePanel(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = card?.scoreLine.orEmpty(),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                "${log.sideName(Side.HOME, players)} vs ${log.sideName(Side.AWAY, players)}",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = listOfNotNull(card?.statusLine, log.format?.label, log.rules.summary()).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (canScore && log.status == ScoreLogStatus.LIVE) {
                VolleyaButton(
                    text = match?.let(::scoreButtonLabel) ?: "Score",
                    onClick = onScore,
                    variant = VolleyaButtonVariant.Primary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }

    if (!tally.isEmpty) {
        item(key = "points-tag-tally") {
            TagTally(tally)
        }
    }

    if (timeline.isEmpty()) {
        item(key = "no-points") {
            VolleyaEmptyState(
                icon = VolleyaIcons.ListOrdered,
                title = "Nothing logged yet",
                body = "Points you score and moments you log are listed here.",
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            )
        }
    } else {
        // Newest first: courtside, the rally you care about is the last one.
        items(timeline.asReversed(), key = {
            when (it) {
                is TimelineEntry.Rally -> "point-${it.point.ordinal}"
                is TimelineEntry.Moment -> "moment-${it.moment.id}"
                is TimelineEntry.Correction -> "correction-${it.ordinal}"
            }
        }) { entry ->
            when (entry) {
                is TimelineEntry.Rally -> PointRow(entry.point, winner = log.sideName(entry.point.wonBy, players))
                is TimelineEntry.Moment -> MomentRow(entry.moment)
                is TimelineEntry.Correction -> Text(
                    text = entry.label,
                    modifier = Modifier
                        .courtsideContentWidth()
                        .padding(horizontal = MatchPageGutter, vertical = 10.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            HorizontalDivider(
                modifier = Modifier.courtsideContentWidth(),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagTally(tally: ScoreTagSummary) {
    Column(
        modifier = Modifier
            .courtsideContentWidth()
            .padding(horizontal = MatchPageGutter, vertical = 8.dp)
            .courtsidePanel(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = tally.headline,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (tally.labels.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tally.labels.forEach { LabelCountChip(it) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PointRow(point: ScoredPoint, winner: String) {
    val badgeTint = (if (point.wonBy == Side.HOME) MaterialTheme.colorScheme.primary else VolleyaTheme.extended.violet)
        .copy(alpha = 0.14f)
    Column(
        modifier = Modifier
            .courtsideContentWidth()
            .padding(horizontal = MatchPageGutter, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${point.scoreAfter.home}-${point.scoreAfter.away}",
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .background(badgeTint, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
            Text(
                text = winner,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
        if (point.tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                point.tags.forEach { LabelBadge(name = it.labelName, colorKey = it.labelColor) }
            }
        }
        point.comment?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MomentRow(moment: LoggedMoment) {
    Column(
        modifier = Modifier
            .courtsideContentWidth()
            .padding(horizontal = MatchPageGutter, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = clockTime(moment.loggedAt),
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = "Moment",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
        if (moment.tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                moment.tags.forEach { LabelBadge(name = it.labelName, colorKey = it.labelColor) }
            }
        }
        moment.comment?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** "21 points, best of 3". Rules are shared; this sentence is Android copy. */
private fun com.badmintontracker.shared.scoring.ScoringRules.summary(): String {
    val games = if (gamesToWin == 1) "single game" else "best of ${gamesToWin * 2 - 1}"
    return "$pointsToWin points, $games"
}
