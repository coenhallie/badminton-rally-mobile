package com.badmintontracker.android.cliplist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaTypeExtras
import com.badmintontracker.shared.matchlist.MatchListCopy
import com.badmintontracker.shared.matchlist.MatchListFilter
import com.badmintontracker.shared.matchlist.MatchListSort
import com.badmintontracker.shared.matchlist.showsFilters

/**
 * The chips and the sort above the list, and the legend's way in. With fewer
 * matches than [showsFilters] asks for, only the legend button is left, at the
 * end of a slim row: the glyphs still need naming on a short list, where a
 * filter or an order would not earn its chrome.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MatchFilterRow(
    showChips: Boolean,
    selected: MatchListFilter,
    onSelect: (MatchListFilter) -> Unit,
    sort: MatchListSort,
    onSort: (MatchListSort) -> Unit,
    onLegend: () -> Unit,
) {
    // Keep sort and info together as an atomic unit so they wrap cleanly onto
    // a second line on compact widths instead of being squeezed beside chips.
    FlowRow(
        modifier = Modifier
            .courtsideContentWidth()
            .padding(start = DrawerList.sideMargin, end = DrawerList.sideMargin - 12.dp)
            .then(
                if (showChips) Modifier.selectableGroup().semantics { contentDescription = MatchListCopy.FILTER_GROUP }
                else Modifier,
            ),
        horizontalArrangement = if (showChips) Arrangement.spacedBy(PillGap) else Arrangement.End,
    ) {
        if (showChips) {
            FilterPill(MatchListCopy.FILTER_ALL, selected == MatchListFilter.ALL) {
                onSelect(MatchListFilter.ALL)
            }
            FilterPill(MatchListCopy.FILTER_ON_THIS_PHONE, selected == MatchListFilter.ON_THIS_PHONE) {
                onSelect(MatchListFilter.ON_THIS_PHONE)
            }
            FilterPill(MatchListCopy.FILTER_NOT_ANALYZED, selected == MatchListFilter.NOT_ANALYZED) {
                onSelect(MatchListFilter.NOT_ANALYZED)
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showChips) SortButton(sort, onSort)
            IconButton(onClick = onLegend) {
                Icon(
                    VolleyaIcons.InfoCircle,
                    contentDescription = MatchListCopy.LEGEND_BUTTON,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * One filter, as a pill. Not VolleyaChip: that one sits on a filled raised
 * surface and reads as a button, where these are three radio choices on the
 * panel itself, outlined until chosen.
 *
 * The drawn pill is about 30dp tall; the touch target around it is the full
 * 48dp of the row, taken by a transparent box with the pill centred in it.
 * The ripple is drawn on the pill itself, through a shared interaction
 * source, so a press still lights up the pill's shape and not a rectangle.
 */
@Composable
private fun FilterPill(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(VolleyaRadius.pill)
    val interactions = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .selectable(
                selected = selected,
                interactionSource = interactions,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = VolleyaTypeExtras.filterLabel,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier
                .clip(shape)
                .then(
                    if (selected) Modifier.background(MaterialTheme.colorScheme.primary, shape)
                    else Modifier.border(1.dp, MaterialTheme.colorScheme.outline, shape),
                )
                .indication(interactions, ripple())
                .padding(horizontal = PillPaddingH, vertical = 7.dp),
        )
    }
}

/**
 * The list's order, as its name and a chevron, opening the four orders.
 * Plain text rather than a fourth pill: the pills are one choice of what to
 * show, and an outlined "Newest" among them read as another filter.
 *
 * As wide as its widest name at any choice, so picking an order never moves
 * the filter chips. The name sits next to the info button.
 * The touch target is the row's full 48dp, as the pills' is, and the ripple
 * is drawn on the name's own shape.
 */
@Composable
private fun SortButton(sort: MatchListSort, onSort: (MatchListSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(VolleyaRadius.pill)
    // The menu shares a Box with its anchor: DropdownMenu positions itself
    // relative to its parent.
    Box {
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clickable(interactionSource = interactions, indication = null) { open = true }
                // The four stacked names are one button to TalkBack, which
                // hears what it does and the order the list is in.
                .clearAndSetSemantics {
                    contentDescription = MatchListCopy.sortDescription(sort)
                    role = Role.Button
                },
            contentAlignment = Alignment.CenterEnd,
        ) {
            MatchListSort.entries.forEach { option ->
                val shown = option == sort
                Row(
                    modifier = Modifier
                        .alpha(if (shown) 1f else 0f)
                        .clip(shape)
                        .then(if (shown) Modifier.indication(interactions, ripple()) else Modifier)
                        .padding(start = SortPaddingStart, end = SortPaddingEnd, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        MatchListCopy.sortLabel(option),
                        style = VolleyaTypeExtras.filterLabel,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        VolleyaIcons.ChevronDown,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            MatchListSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(MatchListCopy.sortLabel(option)) },
                    // The slot is always there, so the names line up whichever
                    // one carries the check.
                    leadingIcon = { if (option == sort) Icon(Icons.Default.Check, contentDescription = null) },
                    onClick = { onSort(option); open = false },
                    modifier = Modifier.semantics { selected = option == sort },
                )
            }
        }
    }
}

private val PillPaddingH = 10.dp
private val PillGap = 8.dp
private val SortPaddingStart = 6.dp
private val SortPaddingEnd = 4.dp
