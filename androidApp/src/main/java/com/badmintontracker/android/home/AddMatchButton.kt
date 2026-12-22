package com.badmintontracker.android.home

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.shared.home.HomeCopy

/**
 * Labelled while the list is at its top, "+" once it is scrolled, so the
 * button covers less of the rows (and their menus) while the coach is reading
 * them.
 */
fun addButtonExpanded(firstVisibleItemIndex: Int): Boolean = firstVisibleItemIndex == 0

/**
 * The Add button's footprint above the gesture inset: the 56dp button, its
 * 16dp margin, and 16dp of air above the last row. A list under the button
 * pads its end by this so the last row scrolls clear of it.
 */
internal val ADD_BUTTON_CLEARANCE = 88.dp

/**
 * The root screen's bottom-right "Add match". Opens the same three-option
 * sheet the Home pill used to.
 *
 * Every colour and the shape are set here rather than left to Material: the
 * default FAB is a 16dp-cornered primaryContainer square, and the mock's is an
 * accent pill with the near-black onAccent text the rest of the app's primary
 * buttons carry.
 */
@Composable
fun AddMatchButton(expanded: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ExtendedFloatingActionButton(
        text = { Text(HomeCopy.ADD_MATCH, style = MaterialTheme.typography.titleMedium) },
        // The icon names the button in both states. Material 3 (1.3.1) wraps the
        // label in clearAndSetSemantics and documents the icon as the source of
        // the button's description, so the visible "Add match" is never read
        // out: with a null description here the button had no accessible name
        // at all, expanded or collapsed (uiautomator marked it NAF).
        icon = { Icon(Icons.Default.Add, contentDescription = HomeCopy.ADD_MATCH) },
        expanded = expanded,
        onClick = onClick,
        shape = RoundedCornerShape(VolleyaRadius.pill),
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        // Scaffold already supplies 16dp at the trailing edge.
        modifier = modifier.padding(end = VolleyaSpacing.page - 16.dp),
    )
}
