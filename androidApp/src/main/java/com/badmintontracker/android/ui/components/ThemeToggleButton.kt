package com.badmintontracker.android.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.shared.prefs.ThemeMode

/**
 * The sign-in screen's theme switch, in the title bar. Drawn the way the
 * Players screen's Settings gear is (PlayersScreen): a bare glyph in a 48dp IconButton,
 * 20dp, onSurfaceVariant. It used to sit in a bordered square, a box nothing
 * else in the app draws.
 *
 * The glyph is the theme a tap switches to: a moon while light. The spoken
 * label comes from the caller (SignInCopy.themeToggle on sign-in), so this
 * component carries no screen's copy.
 */
@Composable
fun ThemeToggleButton(
    mode:               ThemeMode,
    contentDescription: String,
    onToggle:           () -> Unit,
    modifier:           Modifier = Modifier,
) {
    val icon = when (mode) {
        ThemeMode.LIGHT -> VolleyaIcons.Moon
        ThemeMode.DARK  -> VolleyaIcons.Sun
    }
    IconButton(onClick = onToggle, modifier = modifier) {
        Icon(
            imageVector        = icon,
            contentDescription = contentDescription,
            tint               = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier           = Modifier.size(20.dp),
        )
    }
}
