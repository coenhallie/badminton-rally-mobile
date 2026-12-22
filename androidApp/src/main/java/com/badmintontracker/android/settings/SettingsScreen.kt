package com.badmintontracker.android.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.badmintontracker.android.BuildConfig
import com.badmintontracker.android.localanalysis.BackgroundWorkAction
import com.badmintontracker.android.ui.components.ConfirmDialog
import com.badmintontracker.android.ui.components.CourtsideGlyph
import com.badmintontracker.android.ui.components.CourtsideHeading
import com.badmintontracker.android.ui.components.LARGE_FONT_SCALE
import com.badmintontracker.android.ui.components.courtsideContentWidth
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.shared.home.HomeCopy
import com.badmintontracker.shared.invites.PlayerInviteCopy
import com.badmintontracker.shared.matchpage.MatchPageCopy
import com.badmintontracker.shared.prefs.ThemeMode
import com.badmintontracker.shared.repo.AccountRole

/**
 * Everything the drawer's footer and Home's overflow once held, now behind the
 * list's gear. The version line used to be drawn twice, from two string
 * templates; it is drawn once, here. The sign-in screen keeps its own theme
 * toggle: it is reached before there is a list to put a gear on.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    onToggleTheme: () -> Unit,
    email: String?,
    onLabels: () -> Unit,
    onSignOut: () -> Unit,
    onBack: () -> Unit,
    accountRole: AccountRole = AccountRole.COACH,
    onJoinCoach: (() -> Unit)? = null,
) {
    var confirmSignOut by remember { mutableStateOf(false) }
    val showIcons = LocalDensity.current.fontScale < LARGE_FONT_SCALE

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(MatchPageCopy.SETTINGS) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = { if (accountRole == AccountRole.COACH) BackgroundWorkAction() },
                // Pinned to what the other pushed screens' bars draw by
                // default (Material's surface / onSurface, and surface is the
                // page's bg in both themes), so this bar cannot drift from
                // theirs if Material's defaults move.
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        },
    ) { padding ->
        val layoutDirection = LocalLayoutDirection.current
        Box(
            Modifier
                .fillMaxSize()
                // The bar's height and the side insets outside the scroll; the
                // bottom inset inside it, so the version line scrolls clear of
                // the gesture bar rather than being clipped under it.
                .padding(top = padding.calculateTopPadding())
                .padding(
                    start = padding.calculateStartPadding(layoutDirection),
                    end = padding.calculateEndPadding(layoutDirection),
                )
                .verticalScroll(rememberScrollState()),
        ) {
            Column(
                Modifier
                    .courtsideContentWidth()
                    // 24dp, the page gutter: the list and the match page's
                    // sections sit on the same line, so the cards do not jump
                    // sideways against the screen the coach just left.
                    .padding(horizontal = VolleyaSpacing.page)
                    .padding(top = 8.dp, bottom = 16.dp + padding.calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(VolleyaSpacing.contentGap),
            ) {
                SettingsCard {
                    if (accountRole == AccountRole.COACH) {
                        SettingsRow(Modifier.clickable(role = Role.Button, onClick = onLabels)) {
                            if (showIcons) {
                                CourtsideGlyph(icon = VolleyaIcons.Tag, tint = MaterialTheme.colorScheme.primary)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(VolleyaSpacing.textGap)) {
                                Text(HomeCopy.SETTINGS_LABELS, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
                                Text(HomeCopy.SETTINGS_LABELS_DETAIL, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(VolleyaIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    if (onJoinCoach != null) {
                        SettingsRow(Modifier.clickable(role = Role.Button, onClick = onJoinCoach)) {
                            if (showIcons) {
                                CourtsideGlyph(icon = VolleyaIcons.PersonPlus, tint = VolleyaTheme.extended.violet)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(VolleyaSpacing.textGap)) {
                                Text(PlayerInviteCopy.JOIN_ANOTHER_COACH, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
                                Text(PlayerInviteCopy.JOIN_ANOTHER_COACH_DETAIL, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(VolleyaIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    SettingsRow(
                        Modifier.toggleable(
                            value = themeMode == ThemeMode.DARK,
                            role = Role.Switch,
                            onValueChange = { onToggleTheme() },
                        ),
                    ) {
                        if (showIcons) {
                            CourtsideGlyph(icon = VolleyaIcons.Moon, tint = VolleyaTheme.extended.violet)
                        }
                        Text(HomeCopy.SETTINGS_DARK_THEME, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
                        Switch(
                            checked = themeMode == ThemeMode.DARK,
                            // The row is the target; a second handler on the switch
                            // would toggle twice on a tap that lands on it.
                            onCheckedChange = null,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                                // Not bgTertiary: at 1.07:1 on this card's surfaceVariant in light it is
                                // invisible; the off state's outline must clear 3:1 on the card.
                                uncheckedTrackColor = MaterialTheme.colorScheme.background,
                                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
                CourtsideHeading(title = "Account", modifier = Modifier.padding(top = 8.dp))
                SettingsCard {
                    if (email != null) {
                        SettingsRow {
                            if (showIcons) {
                                CourtsideGlyph(icon = VolleyaIcons.PersonCircle, tint = MaterialTheme.colorScheme.primary)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(VolleyaSpacing.textGap)) {
                                Text(HomeCopy.SETTINGS_SIGNED_IN_AS, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(email, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    SettingsRow(Modifier.clickable(role = Role.Button) { confirmSignOut = true }) {
                        if (showIcons) {
                            CourtsideGlyph(icon = VolleyaIcons.Logout, tint = MaterialTheme.colorScheme.error)
                        }
                        Text(
                            HomeCopy.SETTINGS_SIGN_OUT,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Text(
                    HomeCopy.version(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toString()),
                    style = MaterialTheme.typography.bodySmall,
                    color = VolleyaTheme.extended.textTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }
        }
    }

    if (confirmSignOut) {
        ConfirmDialog(
            title = "Sign out?",
            message = "You'll need to sign in again to access your cloud matches and labels.",
            confirmLabel = HomeCopy.SETTINGS_SIGN_OUT,
            onConfirm = {
                confirmSignOut = false
                onSignOut()
            },
            onDismiss = { confirmSignOut = false },
        )
    }
}

/** surfaceVariant (bgSecondary) on the page's bg: never bgInput on bgTertiary, which are one colour in light. */
@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(VolleyaRadius.large)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant, shape)
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f), shape),
    ) { content() }
}

@Composable
private fun SettingsRow(interaction: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(interaction)
            .padding(horizontal = VolleyaSpacing.panel, vertical = VolleyaSpacing.contentGap),
        horizontalArrangement = Arrangement.spacedBy(VolleyaSpacing.contentGap),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
