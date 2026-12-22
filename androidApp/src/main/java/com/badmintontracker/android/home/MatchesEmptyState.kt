package com.badmintontracker.android.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.shared.home.HomeCopy

/**
 * An empty match list: the old Home hero, then one line saying how matches
 * get onto it. It still tells a new coach what the app is for, and gets out of
 * the way once there is a match to list.
 *
 * The screen owns the floating Add button and its scroll clearance.
 */
@Composable
fun MatchesEmptyState(isPaused: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.courtsideContentWidth().padding(horizontal = VolleyaSpacing.page)) {
        Spacer(Modifier.height(32.dp))
        HeroTickerView(isPaused = isPaused)
        Spacer(Modifier.height(22.dp))
        Text(
            HomeCopy.EMPTY_BODY,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 320.dp),
        )
    }
}
