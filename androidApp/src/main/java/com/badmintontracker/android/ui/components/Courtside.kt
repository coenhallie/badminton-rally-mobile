package com.badmintontracker.android.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.android.ui.icons.VolleyaIcons
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaScale
import com.badmintontracker.android.ui.theme.VolleyaSpacing
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.android.ui.theme.VolleyaTypeExtras
import com.badmintontracker.shared.analytics.CourtSideNames
import com.badmintontracker.shared.analytics.sideToggleLabel
import com.badmintontracker.shared.matchpage.MatchPageSection
import com.badmintontracker.shared.players.Player
import com.badmintontracker.shared.players.initials
import kotlin.math.roundToInt

/** Standard square size of [CourtsideGlyph]. Mirrors iOS `CourtsideGlyph.size`. */
val CourtsideGlyphSize = 40.dp

/** Readable width cap for courts and square replays on tablets and landscape screens. */
val CourtsideMaxCourtWidth = 520.dp

/**
 * Keeps lists, cards, and forms at a comfortable reading width on tablets while
 * staying full-width on phones.
 */
fun Modifier.courtsideContentWidth(maxWidth: Dp = 680.dp): Modifier =
    this.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = maxWidth).fillMaxWidth()

/**
 * Current window dimensions in [Dp] from [LocalWindowInfo], keeping responsive
 * breakpoints accurate across phones, tablets, split-screen, and foldables.
 */
@Composable
fun courtsideWindowSize(): DpSize {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { DpSize(size.width.toDp(), size.height.toDp()) }
}

/**
 * Deterministic 4-swatch index from UTF-8 bytes of [playerId], matching iOS
 * `Courtside.avatar`'s `player.id.utf8.reduce(0) { ($0 * 31 + Int($1)) % 4 }`.
 */
internal fun courtsideAvatarSwatchIndex(playerId: String): Int =
    playerId.encodeToByteArray().fold(0) { acc, b -> (acc * 31 + (b.toInt() and 0xFF)) % 4 }

/**
 * Player avatar disc tinted with a deterministic swatch from the Courtside
 * 4-color palette (lime, violet, teal, coral). Keeps the same tint through
 * edits, searches, and switches, encoding no performance data.
 *
 * Mirrors iosApp's `Courtside.avatar(_:size:)`.
 */
@Composable
fun CourtsideAvatar(
    player: Player,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val swatches = listOf(
        MaterialTheme.colorScheme.primary,
        VolleyaTheme.extended.violet,
        VolleyaTheme.extended.teal,
        VolleyaTheme.extended.coral,
    )
    val tint = swatches[courtsideAvatarSwatchIndex(player.id)]
    // Fixed to the disc size rather than fontScale so two initials never overrun
    // the fixed circle at large accessibility font sizes.
    val letterSize = with(LocalDensity.current) { (size * 0.36f).toSp() }
    Box(
        modifier = modifier
            .size(size)
            .background(tint.copy(alpha = 0.13f), CircleShape)
            .border(1.dp, tint.copy(alpha = 0.33f), CircleShape)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initials(player.name),
            style = VolleyaTypeExtras.wordmark.copy(
                fontSize = letterSize,
                lineHeight = letterSize,
                letterSpacing = letterSize * VolleyaScale.wordmark.trackingEm,
            ),
            color = tint,
            maxLines = 1,
        )
    }
}

/**
 * Elevated Courtside card surface with subtle hairline border and inner [inset].
 * Mirrors iosApp's `View.courtsidePanel(inset:radius:)`.
 */
@Composable
fun Modifier.courtsidePanel(
    inset: Dp = VolleyaSpacing.panel,
    radius: Dp = VolleyaRadius.large,
): Modifier {
    val shape = RoundedCornerShape(radius)
    return this
        .fillMaxWidth()
        .clip(shape)
        .background(MaterialTheme.colorScheme.surfaceVariant, shape)
        .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.065f), shape)
        .padding(inset)
}

/**
 * 40dp rounded-square badge carrying a centered 18dp [icon] over an 11%-opacity
 * tint wash. Decorative to accessibility services.
 * Mirrors iosApp's `CourtsideGlyph`.
 */
@Composable
fun CourtsideGlyph(
    icon: ImageVector,
    tint: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(13.dp)
    Box(
        modifier = modifier
            .size(CourtsideGlyphSize)
            .background(tint.copy(alpha = 0.11f), shape)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * Section header with optional leading [CourtsideGlyph] and optional supporting
 * [detail] line. Title uses Archivo wordmark metrics at 19sp and carries header
 * semantics. Mirrors iosApp's `CourtsideHeading`.
 */
@Composable
fun CourtsideHeading(
    title: String,
    detail: String? = null,
    icon: ImageVector? = null,
    tint: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(VolleyaSpacing.contentGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            CourtsideGlyph(icon = icon, tint = tint)
        }
        Column(verticalArrangement = Arrangement.spacedBy(VolleyaSpacing.textGap)) {
            Text(
                text = title,
                style = VolleyaTypeExtras.sectionTitle,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            if (detail != null) {
                Text(
                    text = detail,
                    style = VolleyaTypeExtras.sectionDetail,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

internal enum class CourtsideTabsLayout {
    EQUAL_WITH_ICONS,
    EQUAL_TEXT_ONLY,
    SCROLLABLE,
}

/**
 * Chooses the 3-tier layout mirroring iOS `CourtsideTabs`'s `ViewThatFits`:
 * 1. Equal-width tabs with icons, when every tab's icon + label fits its equal share.
 * 2. Equal-width text-only tabs, when every tab's label alone fits its equal share.
 * 3. Horizontally scrollable tabs with icons, when even text-only would overflow.
 */
internal fun chooseCourtsideTabsLayout(
    availableWidthPx: Float,
    labelWidthsPx: List<Float>,
    hasIcon: List<Boolean>,
    trackPaddingPx: Float,
    gapPx: Float,
    tabPaddingHPx: Float,
    iconSlotPx: Float,
): CourtsideTabsLayout {
    if (labelWidthsPx.isEmpty()) return CourtsideTabsLayout.EQUAL_TEXT_ONLY
    val count = labelWidthsPx.size
    val equalSlotPx = (availableWidthPx - trackPaddingPx * 2f - gapPx * (count - 1)) / count
    val anyIcon = hasIcon.any { it }
    if (anyIcon) {
        val fitsWithIcons = labelWidthsPx.indices.all { i ->
            val iconExtra = if (hasIcon.getOrElse(i) { false }) iconSlotPx else 0f
            tabPaddingHPx * 2f + iconExtra + labelWidthsPx[i] <= equalSlotPx
        }
        if (fitsWithIcons) return CourtsideTabsLayout.EQUAL_WITH_ICONS
    }
    val fitsTextOnly = labelWidthsPx.all { tabPaddingHPx * 2f + it <= equalSlotPx }
    return if (fitsTextOnly) CourtsideTabsLayout.EQUAL_TEXT_ONLY else CourtsideTabsLayout.SCROLLABLE
}

/**
 * Capsule tab bar shared by player sections, analysis panels, and replay modes.
 * Adapts across 3 tiers (equal width with icons -> equal width text-only ->
 * horizontally scrollable with auto-centering on the selected tab).
 *
 * Mirrors iosApp's `CourtsideTabs`.
 */
@Composable
fun CourtsideTabs(
    labels: List<String>,
    selected: Int,
    title: String,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<ImageVector> = emptyList(),
    compact: Boolean = false,
) {
    if (labels.isEmpty()) return
    val labelStyle = if (compact) MaterialTheme.typography.labelMedium else VolleyaTypeExtras.tab
    val tabPaddingH = if (compact) 8.dp else 10.dp
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = LocalDensity.current

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val availableWidthPx = constraints.maxWidth.toFloat()
        val trackPaddingPx = with(density) { COURTSIDE_TABS_TRACK_PADDING.toPx() }
        val gapPx = with(density) { COURTSIDE_TABS_GAP.toPx() }
        val tabPaddingHPx = with(density) { tabPaddingH.toPx() }
        val iconSlotPx = with(density) { (COURTSIDE_TABS_ICON_SIZE + COURTSIDE_TABS_ICON_GAP).toPx() }

        val layout = remember(labels, icons, labelStyle, availableWidthPx, density, compact) {
            val labelWidths = labels.map { label ->
                measurer.measure(label, style = labelStyle, softWrap = false, maxLines = 1).size.width.toFloat()
            }
            val hasIcon = labels.indices.map { it in icons.indices }
            chooseCourtsideTabsLayout(
                availableWidthPx = availableWidthPx,
                labelWidthsPx = labelWidths,
                hasIcon = hasIcon,
                trackPaddingPx = trackPaddingPx,
                gapPx = gapPx,
                tabPaddingHPx = tabPaddingHPx,
                iconSlotPx = iconSlotPx,
            )
        }

        val distributed = layout != CourtsideTabsLayout.SCROLLABLE
        val showIcons = layout != CourtsideTabsLayout.EQUAL_TEXT_ONLY

        if (distributed) {
            CourtsideTabsTrack(
                labels = labels,
                icons = icons,
                selected = selected,
                title = title,
                compact = compact,
                labelStyle = labelStyle,
                tabPaddingH = tabPaddingH,
                distributed = true,
                showIcons = showIcons,
                onSelect = onSelect,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            val scrollState = rememberScrollState()
            val tabBounds = remember(labels) { mutableStateMapOf<Int, Pair<Float, Float>>() }
            LaunchedEffect(selected, tabBounds[selected], availableWidthPx, scrollState.maxValue) {
                val (left, width) = tabBounds[selected] ?: return@LaunchedEffect
                val center = left + trackPaddingPx + width / 2f
                val target = (center - availableWidthPx / 2f).roundToInt().coerceIn(0, scrollState.maxValue)
                scrollState.animateScrollTo(target)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scrollState),
            ) {
                CourtsideTabsTrack(
                    labels = labels,
                    icons = icons,
                    selected = selected,
                    title = title,
                    compact = compact,
                    labelStyle = labelStyle,
                    tabPaddingH = tabPaddingH,
                    distributed = false,
                    showIcons = true,
                    onSelect = onSelect,
                    onTabPositioned = { index, x, width -> tabBounds[index] = x to width },
                )
            }
        }
    }
}

@Composable
private fun CourtsideTabsTrack(
    labels: List<String>,
    icons: List<ImageVector>,
    selected: Int,
    title: String,
    compact: Boolean,
    labelStyle: androidx.compose.ui.text.TextStyle,
    tabPaddingH: Dp,
    distributed: Boolean,
    showIcons: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onTabPositioned: ((Int, Float, Float) -> Unit)? = null,
) {
    val activeBgColor = if (compact) VolleyaTheme.extended.compactTabActive else MaterialTheme.colorScheme.primary
    val activeFgColor = if (compact) MaterialTheme.colorScheme.onSurface else VolleyaTheme.extended.onAccent
    val inactiveFgColor = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f), CircleShape)
            .padding(COURTSIDE_TABS_TRACK_PADDING)
            .semantics { contentDescription = title }
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(COURTSIDE_TABS_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            val pillBg by animateColorAsState(
                targetValue = if (active) activeBgColor else Color.Transparent,
                animationSpec = tween(220),
                label = "courtside-tab-bg",
            )
            val pillFg by animateColorAsState(
                targetValue = if (active) activeFgColor else inactiveFgColor,
                animationSpec = tween(220),
                label = "courtside-tab-fg",
            )
            Row(
                modifier = Modifier
                    .then(if (distributed) Modifier.weight(1f) else Modifier)
                    .then(
                        if (onTabPositioned != null) {
                            Modifier.onGloballyPositioned { coords ->
                                onTabPositioned(index, coords.positionInParent().x, coords.size.width.toFloat())
                            }
                        } else {
                            Modifier
                        }
                    )
                    .heightIn(min = COURTSIDE_TABS_MIN_HEIGHT)
                    .clip(CircleShape)
                    .background(pillBg, CircleShape)
                    .selectable(
                        selected = active,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    )
                    .testTag("$title.$label")
                    .padding(horizontal = tabPaddingH, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(COURTSIDE_TABS_ICON_GAP, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val icon = if (showIcons) icons.getOrNull(index) else null
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = pillFg,
                        modifier = Modifier.size(COURTSIDE_TABS_ICON_SIZE),
                    )
                }
                Text(
                    text = label,
                    style = labelStyle,
                    color = pillFg,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

private val COURTSIDE_TABS_TRACK_PADDING = 4.dp
private val COURTSIDE_TABS_GAP = 3.dp
private val COURTSIDE_TABS_MIN_HEIGHT = 38.dp
private val COURTSIDE_TABS_ICON_SIZE = 14.dp
private val COURTSIDE_TABS_ICON_GAP = 6.dp

/**
 * Selection menu exposing its accessible [name] and current [selected] value on
 * the trigger without requiring the menu to be opened. Mirrors iosApp's
 * `CourtsideMenu`.
 */
@Composable
fun <T> CourtsideMenu(
    options: List<T>,
    selected: T,
    name: String,
    title: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    trigger: @Composable () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = title(selected)
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .clickable(role = Role.DropdownList) { expanded = true }
                .semantics(mergeDescendants = true) {
                    contentDescription = name
                    stateDescription = selectedLabel
                },
        ) {
            trigger()
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            options.forEach { item ->
                val isSelected = item == selected
                DropdownMenuItem(
                    text = {
                        Text(
                            text = title(item),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.semantics { this.selected = isSelected },
                    onClick = {
                        expanded = false
                        onSelect(item)
                    },
                )
            }
        }
    }
}

/**
 * Formats the display label for [side], disambiguating duplicate names with
 * `" · Near"` / `" · Far"` as iOS `CourtsidePlayerSwitch.title(_:)` does.
 */
internal fun courtsidePlayerSwitchTitle(side: CourtSide, names: CourtSideNames?): String {
    val value = sideToggleLabel(side, names)
    if (names != null && names.near == names.far) {
        return value + if (side == CourtSide.NEAR) " · Near" else " · Far"
    }
    return value
}

/**
 * Single-tap side switcher for analysis panels: cycles to the other available
 * [CourtSide], tinted lime for Near and violet for Far.
 * Mirrors iosApp's `CourtsidePlayerSwitch`.
 */
@Composable
fun CourtsidePlayerSwitch(
    sides: List<CourtSide>,
    selected: CourtSide,
    names: CourtSideNames?,
    onSelect: (CourtSide) -> Unit,
    modifier: Modifier = Modifier,
) {
    val next = sides.firstOrNull { it != selected }
    val tint = if (selected == CourtSide.NEAR) {
        MaterialTheme.colorScheme.primary
    } else {
        VolleyaTheme.extended.violet
    }
    val currentLabel = courtsidePlayerSwitchTitle(selected, names)
    val nextLabel = next?.let { courtsidePlayerSwitchTitle(it, names) }

    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(VolleyaRadius.extraSmall))
            .clickable(
                enabled = next != null,
                role = Role.Button,
                onClickLabel = nextLabel?.let { "Switch to $it" },
            ) {
                next?.let(onSelect)
            }
            .semantics(mergeDescendants = true) {
                contentDescription = currentLabel
            }
            .testTag("analysis.player"),
        horizontalArrangement = Arrangement.spacedBy(VolleyaSpacing.rowGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .background(tint, CircleShape),
        )
        Text(
            text = currentLabel,
            style = MaterialTheme.typography.titleLarge,
            color = tint,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (next != null) {
            Icon(
                imageVector = VolleyaIcons.Swap,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/**
 * Leading match row glyph reflecting the match's highest-priority section:
 * violet [VolleyaIcons.ChartBar] when analyzed, lime [VolleyaIcons.ListNumber]
 * for scored matches, otherwise lime [VolleyaIcons.PlayRect].
 * Mirrors iosApp's `CourtsideMatchGlyph`.
 */
@Composable
fun CourtsideMatchGlyph(
    sections: List<MatchPageSection>,
    modifier: Modifier = Modifier,
) {
    val hasAnalysis = MatchPageSection.ANALYSIS in sections
    val icon = when {
        hasAnalysis -> VolleyaIcons.ChartBar
        MatchPageSection.POINTS in sections -> VolleyaIcons.ListNumber
        else -> VolleyaIcons.PlayRect
    }
    val tint = if (hasAnalysis) VolleyaTheme.extended.violet else MaterialTheme.colorScheme.primary
    CourtsideGlyph(icon = icon, tint = tint, modifier = modifier)
}
