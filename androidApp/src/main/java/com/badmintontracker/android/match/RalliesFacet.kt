package com.badmintontracker.android.match

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.badmintontracker.android.cliplist.DrawerList
import com.badmintontracker.android.cliplist.MatchLabelStrip
import com.badmintontracker.android.cliplist.clipRowTitle
import com.badmintontracker.android.ui.components.CourtsideGlyph
import com.badmintontracker.android.ui.components.CourtsideHeading
import com.badmintontracker.android.ui.components.VolleyaEmptyState
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.components.courtsidePanel
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.shared.matchlist.rallyRowMeta
import com.badmintontracker.shared.model.MatchLabelSummary
import com.badmintontracker.shared.model.RallyClip
import com.badmintontracker.shared.repo.MediaRepository

enum class ClipSort { RallyOrder, MostNotes }

fun sortClips(clips: List<RallyClip>, sort: ClipSort): List<RallyClip> = when (sort) {
    ClipSort.RallyOrder -> clips.sortedBy { it.rallyIndex }
    ClipSort.MostNotes -> clips.sortedWith(
        compareByDescending<RallyClip> { it.annotationCount }.thenBy { it.rallyIndex },
    )
}

/**
 * The rally half of a match: the label summary strip, who played, the match
 * description and one card row per clip. Mirrors iOS `RalliesFacet` + `RallyRowLabel`.
 */
fun LazyListScope.ralliesFacet(
    clips: List<RallyClip>,
    summary: MatchLabelSummary?,
    matchTitle: String?,
    details: String?,
    description: String?,
    @Suppress("UNUSED_PARAMETER") media: MediaRepository,
    isRefreshing: Boolean,
    onSummaryClick: () -> Unit,
    onClipClick: (RallyClip) -> Unit,
) {
    if (summary != null && !summary.isEmpty && clips.isNotEmpty()) {
        item(key = "match-label-summary") {
            // MatchLabelStrip already applies its own courtsidePanel(inset = 0.dp) card chrome.
            MatchLabelStrip(
                summary = summary,
                onClick = onSummaryClick,
                modifier = Modifier
                    .courtsideContentWidth()
                    .padding(horizontal = MatchPageGutter, vertical = 4.dp),
            )
        }
    }
    if (details != null || description != null) {
        item(key = "match-details") {
            Column(Modifier.courtsideContentWidth().padding(horizontal = MatchPageGutter, vertical = 8.dp)) {
                details?.let { d ->
                    Text(
                        text = d,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                description?.let { d ->
                    Text(
                        text = d,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = if (details != null) Modifier.padding(top = 4.dp) else Modifier,
                    )
                }
            }
        }
    }
    if (clips.isEmpty() && !isRefreshing) {
        item(key = "no-rallies") {
            Box(
                Modifier.fillParentMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                VolleyaEmptyState(
                    icon = VolleyaIcons.Video,
                    title = "No rallies yet",
                    body = "Rallies show up here once this match's video has been clipped.",
                )
            }
        }
    } else if (clips.isNotEmpty()) {
        item(key = "rallies-heading") {
            CourtsideHeading(
                title = if (clips.size == 1) "1 rally" else "${clips.size} rallies",
                modifier = Modifier
                    .courtsideContentWidth()
                    .padding(horizontal = MatchPageGutter, vertical = 8.dp),
            )
        }
        items(clips, key = { it.id }) { clip ->
            CourtsideRallyRow(
                title = clipRowTitle(clip, matchTitle),
                meta = rallyRowMeta(clip.durationSeconds.toDouble(), clip.annotationCount),
                onClick = { onClipClick(clip) },
            )
        }
        item(key = "rallies-bottom-spacer") {
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * Shared Courtside rally card used by both cloud rallies ([ralliesFacet]) and
 * on-device rallies ([DeviceRalliesSection]). Mirrors iOS `RallyRowLabel`.
 */
@Composable
internal fun CourtsideRallyRow(
    title: String,
    meta: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val largeFont = LocalDensity.current.fontScale >= 1.3f
    val textMaxLines = if (largeFont) 3 else 2
    Row(
        modifier = modifier
            .courtsideContentWidth()
            .padding(horizontal = MatchPageGutter, vertical = 4.dp)
            .courtsidePanel(inset = 0.dp, radius = VolleyaRadius.medium)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = DrawerList.rowPaddingH, vertical = DrawerList.rowPaddingV),
        horizontalArrangement = Arrangement.spacedBy(DrawerList.gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CourtsideGlyph(
            icon = VolleyaIcons.Play,
            tint = MaterialTheme.colorScheme.primary,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(VolleyaSpacing.textGap),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = textMaxLines,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta != null) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = textMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            imageVector = VolleyaIcons.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
        )
    }
}

/** The rule color retained for callers that still reference it. */
internal val RallyDivider: Color
    @Composable get() = MaterialTheme.colorScheme.outlineVariant
