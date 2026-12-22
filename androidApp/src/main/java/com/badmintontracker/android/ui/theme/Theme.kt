package com.badmintontracker.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

@Composable
fun RallyTheme(
    darkTheme: Boolean = false,           // Default LIGHT — matches web.
    content:   @Composable () -> Unit,
) {
    val colors    = if (darkTheme) VolleyaDarkColorScheme else VolleyaLightColorScheme
    val extended  = if (darkTheme) VolleyaDarkExtended    else VolleyaLightExtended

    CompositionLocalProvider(LocalVolleyaColors provides extended) {
        MaterialTheme(
            colorScheme = colors,
            typography  = VolleyaTypography,
            shapes      = VolleyaShapes,
            content     = content,
        )
    }
}
