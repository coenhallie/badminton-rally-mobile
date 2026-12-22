package com.badmintontracker.android.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.badmintontracker.android.ui.components.CourtsideGlyph
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.shared.home.HomeCopy

/**
 * The three ways a match starts, behind the "Add match" button: each with
 * its Courtside glyph, detail line, and trailing chevron.
 *
 * Mirrors iosApp's AddMatchSheet.swift. The actions are unchanged from the
 * three item menu this replaces; only the way in is different.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddMatchSheet(
    onNewMatch: () -> Unit,
    onRecord: () -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // Pinned to the token that matches iOS's Volleya.bgSecondary rather
        // than left to M3's surfaceContainerLow. VolleyaColors.kt now sets that
        // role to the same value, but a sheet's colour is a design decision
        // worth stating at the sheet, not an accident of a role's default.
        // (The scrim is left
        // at its own default: BottomSheetDefaults.ScrimColor resolves M3's
        // neutral Scrim token, which is black in both schemes already, so
        // there is no platform tint to fix there.)
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
        ) {
            Row_(
                icon = VolleyaIcons.CirclePlus,
                tint = MaterialTheme.colorScheme.primary,
                title = HomeCopy.ADD_NEW_MATCH,
                detail = HomeCopy.ADD_NEW_MATCH_DETAIL,
                onClick = onNewMatch,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row_(
                icon = VolleyaIcons.Video,
                tint = VolleyaTheme.extended.violet,
                title = HomeCopy.ADD_RECORD_VIDEO,
                detail = HomeCopy.ADD_RECORD_VIDEO_DETAIL,
                onClick = onRecord,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row_(
                icon = VolleyaIcons.Download,
                tint = MaterialTheme.colorScheme.primary,
                title = HomeCopy.ADD_IMPORT_VIDEO,
                detail = HomeCopy.ADD_IMPORT_VIDEO_DETAIL,
                onClick = onImport,
            )
        }
    }
}

@Composable
private fun Row_(
    icon: ImageVector,
    tint: Color,
    title: String,
    detail: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = VolleyaSpacing.page, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CourtsideGlyph(icon = icon, tint = tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = VolleyaIcons.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
        )
    }
}
