package com.badmintontracker.android.cliplist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.badmintontracker.android.ui.components.CourtsideGlyphSize
import com.badmintontracker.android.ui.components.CourtsideMatchGlyph
import com.badmintontracker.android.ui.components.VolleyaButton
import com.badmintontracker.android.ui.components.VolleyaButtonVariant
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.shared.matchlist.MatchListCopy
import com.badmintontracker.shared.matchlist.MatchListItem
import com.badmintontracker.shared.matchpage.matchPageSections
import com.badmintontracker.shared.repo.MediaRepository

/** One entry in a row's overflow menu, in the order the menu lists them. */
data class RowMenuItem(val label: String, val onClick: () -> Unit)

/**
 * One match on the list: Courtside match glyph, title, players, detail, the
 * status line, then whatever the match is asking of the coach.
 *
 * [swipeLabel] null renders the same box without the gesture: a row mid-run,
 * which nothing may delete from under it.
 */
@Composable
internal fun MatchListRow(
    item: MatchListItem,
    @Suppress("UNUSED_PARAMETER") media: MediaRepository,
    onClick: () -> Unit,
    onAction: () -> Unit,
    menu: List<RowMenuItem>,
    swipeLabel: String?,
    onSwiped: () -> Unit,
    /** [ClipListState.refreshGeneration]: retained for caller signature compatibility. */
    @Suppress("UNUSED_PARAMETER") refreshGeneration: Int = 0,
) {
    DrawerRowContainer(
        shape = RoundedCornerShape(if (item.isRaised) VolleyaRadius.large else VolleyaRadius.medium),
        fill = MaterialTheme.colorScheme.surfaceVariant,
        borderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
        swipeLabel = swipeLabel,
        // false: the caller confirms first, so the row must spring back.
        onSwiped = { onSwiped(); false },
    ) {
        MatchListRowContent(item, onClick, onAction, menu)
    }
}

@Composable
private fun MatchListRowContent(
    item: MatchListItem,
    onClick: () -> Unit,
    onAction: () -> Unit,
    menu: List<RowMenuItem>,
) {
    val hasMenu = menu.isNotEmpty()
    // The 48dp target reaches the card edge. Its centred glyph shares the
    // trailing column with the menu in player history.
    val menuCompensation = if (hasMenu) DrawerList.rowPaddingH else 0.dp
    val sections = remember(item) { matchPageSections(item) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(
                start = DrawerList.rowPaddingH,
                end = DrawerList.rowPaddingH - menuCompensation,
                top = DrawerList.rowPaddingV,
                bottom = DrawerList.rowPaddingV,
            ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CourtsideMatchGlyph(sections = sections)
            Spacer(Modifier.width(DrawerList.gap))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(VolleyaSpacing.textGap)) {
                MatchIdentity(item)
                item.sharedBy?.let { RowText(it) }
                if (item.hasStatusLine) {
                    MatchStatusLine(item)
                }
            }
            if (hasMenu) RowMenu(menu)
        }
        item.statusText?.takeIf { item.statusIsError }?.let { failure ->
            Text(
                text = failure,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                // Two, not one: a pipeline's reason is a sentence, and cut to
                // one line it loses the part that says what to do.
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(
                    // Under the text column, not under the glyph.
                    start = CourtsideGlyphSize + DrawerList.gap,
                    end = menuCompensation,
                    top = 4.dp,
                ),
            )
        }
        MatchListCopy.actionLabel(item.action)?.let { label ->
            // Its own line, not a trailing pill: beside the overflow menu a pill
            // left the title about four characters wide. Full width is also how
            // Home states its two primary actions, so the card reads as one
            // clear next step.
            Spacer(Modifier.height(DrawerList.gap))
            VolleyaButton(
                text = label,
                onClick = onAction,
                variant = VolleyaButtonVariant.Primary,
                compact = true,
                modifier = Modifier.fillMaxWidth().padding(end = menuCompensation),
            )
        }
    }
}

@Composable
private fun RowText(text: String, primary: Boolean = false, maxLines: Int = 1) {
    Text(
        text,
        style = if (primary) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodySmall,
        color = if (primary) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Shared by all matches and the player's match history. */
@Composable
internal fun MatchIdentity(item: MatchListItem) {
    RowText(item.title, primary = true, maxLines = 2)
    item.playersLine?.let { RowText(it, maxLines = 2) }
    RowText(item.detail, maxLines = Int.MAX_VALUE)
}

/** Keep the entire 48dp touch target inside the card. */
@Composable
internal fun RowMenu(menu: List<RowMenuItem>) {
    var open by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    // The menu must share a Box with its anchor: DropdownMenu positions itself
    // relative to its parent.
    Box {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button) { open = true }
                .semantics { contentDescription = MatchListCopy.MATCH_MENU },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.MoreVert,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.indication(interaction, ripple(bounded = false, radius = 20.dp)),
            )
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            menu.forEach { entry ->
                DropdownMenuItem(
                    text = { Text(entry.label) },
                    onClick = { open = false; entry.onClick() },
                )
            }
        }
    }
}

/** What a thumbnail tile shows once every picture has failed or there was none. */
internal enum class ThumbnailFallback { SCORE, VIDEO_GLYPH, SCORE_GLYPH }

/**
 * A row with a video whose picture would not load is still a video: it gets
 * the video glyph, never the score's "#", which would read as a scored match.
 * The score itself wins when there is one (the tile has room for "21-18"), and
 * "#" is left for a scored match nobody has started, with no video at all.
 */
internal fun thumbnailFallback(hasVideo: Boolean, hasScore: Boolean): ThumbnailFallback = when {
    hasScore -> ThumbnailFallback.SCORE
    hasVideo -> ThumbnailFallback.VIDEO_GLYPH
    else -> ThumbnailFallback.SCORE_GLYPH
}
