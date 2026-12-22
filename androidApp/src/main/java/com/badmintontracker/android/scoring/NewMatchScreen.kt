package com.badmintontracker.android.scoring

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.badmintontracker.android.localanalysis.BackgroundWorkAction
import com.badmintontracker.android.ui.components.CourtsideHeading
import com.badmintontracker.android.ui.components.VolleyaButton
import com.badmintontracker.android.ui.components.VolleyaOutlinedTextField
import com.badmintontracker.android.ui.components.VolleyaPillTabs
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.components.courtsidePanel
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.shared.scoring.GamePoints
import com.badmintontracker.shared.scoring.MAX_MATCH_TITLE
import com.badmintontracker.shared.scoring.MatchSets

/**
 * The match a coach creates before there is any video - §2 step 1. It asks only for
 * what the fold cannot guess: how long a game is and how many sets. The name arrives
 * filled in with the time and, where the phone will say, the place, so the form can
 * be submitted the moment it opens.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewMatchScreen(
    vm: NewMatchViewModel,
    onCreated: (String) -> Unit,
    onBack: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    PlaceForTitle(onAllowed = vm::addPlaceToTitle)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("New match") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = { BackgroundWorkAction() },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState()),
        ) {
            Column(
                modifier = Modifier
                    .courtsideContentWidth()
                    .padding(horizontal = VolleyaSpacing.page, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                VolleyaOutlinedTextField(
                    value = state.title,
                    onValueChange = vm::setTitle,
                    label = "Match name",
                    maxLength = MAX_MATCH_TITLE,
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(
                    modifier = Modifier.courtsidePanel(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CourtsideHeading(
                        title = "Match format",
                        icon = VolleyaIcons.Hash,
                        tint = VolleyaTheme.extended.violet,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionLabel("Points")
                        VolleyaPillTabs(
                            labels = GamePoints.entries.map { "${it.pointsToWin}" },
                            selectedIndex = state.points.ordinal,
                            onSelect = { vm.setPoints(GamePoints.entries[it]) },
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionLabel("Sets")
                        VolleyaPillTabs(
                            labels = MatchSets.entries.map { "${it.sets}" },
                            selectedIndex = state.sets.ordinal,
                            onSelect = { vm.setSets(MatchSets.entries[it]) },
                        )
                    }
                }

                state.problem?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                VolleyaButton(
                    text = "Create match",
                    onClick = { vm.create()?.let(onCreated) },
                    enabled = state.canCreate,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * Asks for the place once, and only ever once: a second prompt after a no is
 * nagging for something the form works perfectly well without. After a refusal
 * Android reports that a rationale is due, and that is read here as "already
 * asked, and the answer was no".
 */
@Composable
private fun PlaceForTitle(onAllowed: () -> Unit) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onAllowed()
    }
    LaunchedEffect(Unit) {
        when {
            AndroidPlaceNames.hasPermission(context) -> onAllowed()
            context.findActivity()?.shouldShowRequestPermissionRationale(AndroidPlaceNames.PERMISSION) == true -> Unit
            else -> launcher.launch(AndroidPlaceNames.PERMISSION)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** The small uppercase heading over a group of fields. Shared with [EditMatchDetailsDialog]. */
@Composable
internal fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
