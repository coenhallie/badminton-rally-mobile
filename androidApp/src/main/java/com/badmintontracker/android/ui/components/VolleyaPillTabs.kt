package com.badmintontracker.android.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaTypeExtras
import com.badmintontracker.android.ui.theme.VolleyaTheme

/**
 * The mock's tab switcher: a pill-shaped track holding one pill per choice,
 * the chosen one filled with the heading colour and lettered in the page
 * colour, the rest lettered in the tertiary text colour.
 *
 * This replaces M3's SingleChoiceSegmentedButtonRow on the screens that were
 * built from the mock. That control draws a bordered, checkmarked segment,
 * which is Material's language and not this app's. Every pill takes an equal
 * share of the track, so labels of different lengths do not make the pills
 * ragged, and a long label wraps inside its pill rather than growing it.
 *
 * It wraps between words, never inside one. Where a pill is too narrow for
 * its longest word (the match page's four sections at a large font scale on a
 * 360dp phone broke "Analysis" into "Analys / is"), the pills first give up
 * some of their side padding, and only if that is not enough is every label
 * in the row set a step smaller, by the one factor the tightest word needs, so
 * the row keeps one size. Padding first because a smaller label is visible
 * against the row stacked under it (the Analysis section's panels); a few dp
 * of air inside a pill is not. See [pillPadding] and [fitScale]. The factor
 * is checked against the words measured at the size it gives, not assumed
 * from the first measure, since Android scales large text by less than small
 * text (non-linear font scaling) and a linear guess could leave a word a few
 * pixels too wide.
 *
 * [secondary] is the row that belongs to another one above it: the match
 * page's Analysis panels (Heatmap | Base | Skeleton) under its sections, and
 * the Near | Far toggle inside a panel. Shorter pills and a smaller label,
 * labelSmall's size and weight, in the same colours: three rows of one size
 * stacked in the Analysis section read as three peers, with nothing to say
 * the second was Analysis's own.
 *
 * A primary row shrinks its labels on a narrow phone at a large font scale,
 * and a secondary one under it could then come out the larger of the two.
 * [ceilingFor] is the row that sets the most the secondary rows under it may
 * draw: it records its own label size there, and every secondary row inside
 * a [LocalPillLabelCeiling] holding that ceiling draws no larger. The match
 * page's section row sets it for the whole of its sections.
 *
 * [labels] and [selectedIndex] rather than a generic type: the callers keep
 * their own enum and pass its labels, which keeps this file free of them.
 *
 * [groupLabel] names the row ("Match sections") for accessibility services,
 * as the row's content description, the way iOS gives VoiceOver its
 * `accessibilityLabel`. Without it a screen reader user meets a bare run of
 * tabs with nothing saying what they switch.
 *
 * [singleLine] is for labels that are not words of ours but somebody's text,
 * a player's name of up to 40 characters: each pill keeps its label on one line
 * at the row's size and ends it in an ellipsis, rather than wrapping (which
 * makes the row taller than its neighbours) or shrinking every label for the
 * sake of one long name. The pills still share the track equally. The full
 * label stays in the pill's semantics, so a screen reader reads the whole name.
 *
 * [enabled] false draws the whole row read-only (a value that cannot be
 * changed right now, still shown); [disabledIndices] are the pills that cannot
 * be chosen while the rest can (the details editor's Doubles and Mixed while a
 * side holds a profile). A disabled pill keeps its place and its label, dimmed,
 * and does not take a tap; a screen reader hears it as disabled.
 *
 * [menuWhenNarrow] presents the same choices in a menu if even the smallest
 * label size would split a word. This keeps fixed names such as "Scoreboard"
 * and "Matches" readable without changing the other rows.
 */
@Composable
fun VolleyaPillTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    secondary: Boolean = false,
    ceilingFor: PillLabelCeiling? = null,
    groupLabel: String? = null,
    enabled: Boolean = true,
    disabledIndices: Set<Int> = emptySet(),
    singleLine: Boolean = false,
    menuWhenNarrow: Boolean = false,
    sideTints: List<Color> = emptyList(),
) {
    val shape = RoundedCornerShape(VolleyaRadius.pill)
    val baseStyle = if (secondary) MaterialTheme.typography.labelMedium else VolleyaTypeExtras.tab
    val padV = if (secondary) SECONDARY_PILL_PADDING_V else PILL_PADDING_V
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // Each pill's width: the track less its padding and the gaps, shared
        // equally. A pixel under that, for the rounding the Row does when it
        // hands out the weights.
        val pillWidthPx = with(density) {
            ((maxWidth - TRACK_PADDING * 2 - GAP * (labels.size - 1).coerceAtLeast(0)) /
                labels.size.coerceAtLeast(1)).toPx() - 1f
        }
        // Only a secondary row is held under a ceiling; reading it here is
        // what redraws the row when the primary above it changes size.
        val ceilingPx = if (secondary) LocalPillLabelCeiling.current?.px else null
        val fit = remember(labels, baseStyle, pillWidthPx, density, ceilingPx, singleLine) {
            fun scaled(scale: Float) = if (scale >= 1f) baseStyle else baseStyle.copy(
                fontSize = baseStyle.fontSize * scale,
                lineHeight = baseStyle.lineHeight * scale,
                letterSpacing = baseStyle.letterSpacing * scale,
            )
            // A single-line label is never broken, so there is no word to fit.
            val words = if (singleLine) emptyList() else labels.flatMap { it.split(' ') }.filter { it.isNotEmpty() }
            fun widestWord(scale: Float): Float = words.maxOfOrNull { word ->
                measurer.measure(word, scaled(scale), softWrap = false, maxLines = 1).size.width.toFloat()
            } ?: 0f
            val padPx = pillPadding(
                pillWidth = pillWidthPx,
                widestWord = widestWord(1f),
                min = with(density) { PILL_PADDING_H_MIN.toPx() },
                max = with(density) { PILL_PADDING_H.toPx() },
            )
            var scale = fitScale(limit = pillWidthPx - padPx * 2, measure = ::widestWord)
            if (ceilingPx != null) {
                scale = minOf(scale, fitScale(limit = ceilingPx) { with(density) { scaled(it).fontSize.toPx() } })
            }
            val style = scaled(scale)
            PillFit(
                pad = with(density) { padPx.toDp() },
                style = style,
                labelPx = with(density) { style.fontSize.toPx() },
                breaksAWord = breaksAWord(limit = pillWidthPx - padPx * 2, scale = scale, measure = ::widestWord),
            )
        }
        ceilingFor?.let { ceiling ->
            SideEffect { ceiling.px = fit.labelPx }
            // Released when the row goes (a page dropping to one section), or
            // the secondary rows would stay capped at a size nothing sets any
            // more. iOS gets the same from its preference key, which goes
            // with the view that published it.
            DisposableEffect(ceiling) { onDispose { ceiling.px = Float.POSITIVE_INFINITY } }
        }
        if (menuWhenNarrow && fit.breaksAWord && selectedIndex in labels.indices) {
            SelectionMenu(labels, selectedIndex, disabledIndices, enabled, groupLabel, onSelect)
            return@BoxWithConstraints
        }
        val pad = fit.pad
        val style = fit.style
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // A wrapped option sets the height for the entire selection track.
                .height(IntrinsicSize.Min)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant, shape)
                .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.065f), shape)
                .padding(TRACK_PADDING)
                .then(if (groupLabel != null) Modifier.semantics { contentDescription = groupLabel } else Modifier)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(GAP),
        ) {
            labels.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                val pillEnabled = enabled && index !in disabledIndices
                val tint = sideTints.getOrNull(index)
                val targetBg = when {
                    !selected -> Color.Transparent
                    tint != null -> tint.copy(alpha = 0.15f)
                    else -> VolleyaTheme.extended.pillSelected
                }
                val targetBorder = if (selected && tint != null) tint.copy(alpha = 0.50f) else Color.Transparent
                val targetFg = when {
                    !selected -> MaterialTheme.colorScheme.onSurfaceVariant
                    tint != null -> tint
                    else -> MaterialTheme.colorScheme.onSurface
                }
                val pillBg by animateColorAsState(
                    targetValue = targetBg,
                    animationSpec = tween(180),
                    label = "pill-bg",
                )
                val pillBorder by animateColorAsState(
                    targetValue = targetBorder,
                    animationSpec = tween(180),
                    label = "pill-border",
                )
                val pillFg by animateColorAsState(
                    targetValue = targetFg,
                    animationSpec = tween(180),
                    label = "pill-fg",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 36.dp)
                        // The whole pill, fill included, so a chosen pill in a
                        // read-only row dims with it, as a disabled field does.
                        .alpha(if (pillEnabled) 1f else DISABLED_PILL_ALPHA)
                        .clip(shape)
                        .background(pillBg, shape)
                        .border(1.dp, pillBorder, shape)
                        .selectable(
                            selected = selected,
                            enabled = pillEnabled,
                            role = Role.Tab,
                            onClick = { onSelect(index) },
                        )
                        .padding(horizontal = pad, vertical = padV),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = style,
                        color = pillFg,
                        textAlign = TextAlign.Center,
                        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
                        overflow = if (singleLine) TextOverflow.Ellipsis else TextOverflow.Clip,
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectionMenu(
    labels: List<String>,
    selectedIndex: Int,
    unavailable: Set<Int>,
    enabled: Boolean,
    groupLabel: String?,
    onSelect: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    VolleyaMenuField(
        text = labels[selectedIndex],
        expanded = open,
        onExpandedChange = { open = it },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().semantics {
            if (groupLabel != null) contentDescription = groupLabel
        },
    ) {
        labels.forEachIndexed { index, label ->
            DropdownMenuItem(
                text = { Text(label) },
                trailingIcon = if (index == selectedIndex) {
                    { Icon(Icons.Default.Check, contentDescription = null) }
                } else {
                    null
                },
                enabled = index !in unavailable,
                modifier = Modifier.semantics { selected = index == selectedIndex },
                onClick = { open = false; onSelect(index) },
            )
        }
    }
}

private val TRACK_PADDING = 4.dp

/**
 * A disabled pill's alpha, the text field's own (VolleyaOutlinedTextField):
 * dimmed enough to read as not on offer, and still legible, since its label
 * says what is waiting to become available.
 */
private const val DISABLED_PILL_ALPHA = 0.6f
private val GAP = 4.dp
private val PILL_PADDING_H = 8.dp
private val PILL_PADDING_V = 11.dp

/** A secondary pill's: with its smaller label, 8dp shorter than a primary one. */
private val SECONDARY_PILL_PADDING_V = 7.dp
/**
 * The least air either side of a label. Below this the label's first and last
 * letters crowd the capsule's curve: tried at 2dp, "Analysis" all but touched
 * it. Past this point the label shrinks instead.
 */
private val PILL_PADDING_H_MIN = 6.dp

/**
 * A pill's side padding: [max] while the widest word fits inside it, else
 * whatever is left either side of that word, down to [min]. All in pixels.
 */
internal fun pillPadding(pillWidth: Float, widestWord: Float, min: Float, max: Float): Float =
    ((pillWidth - widestWord) / 2f).coerceIn(min, max)

/**
 * The largest factor, at most 1, at which [measure] (a width, or a size, at
 * that factor) comes to no more than [limit]. Checked against [measure]
 * again at each guess rather than assumed linear: Android scales large text
 * by less than small text, so halving a factor does not halve the width.
 * Floored at [MIN_PILL_LABEL_SCALE]: below that a label is too small to
 * read, and a break inside the word is the lesser harm.
 */
internal fun fitScale(limit: Float, measure: (Float) -> Float): Float {
    var scale = 1f
    repeat(8) {
        val size = measure(scale)
        if (size <= limit || size <= 0f || scale <= MIN_PILL_LABEL_SCALE) return scale
        // A hair under the proportional guess, so a guess that lands exactly
        // on the limit is not rounded back over it by the text measurer.
        scale = (scale * limit / size * 0.995f).coerceIn(MIN_PILL_LABEL_SCALE, 1f)
    }
    return scale
}

/**
 * Whether the widest word, [measure]d at [scale] (what fitScale settled on),
 * is still wider than [limit], a pill's room for its label: true only once
 * the floor has been reached, where the row breaks inside a word.
 */
internal fun breaksAWord(limit: Float, scale: Float, measure: (Float) -> Float): Boolean = measure(scale) > limit

/**
 * What a row draws at: its pills' side padding, its label style, that style's
 * size in pixels, and whether a word is still too wide for its pill at it.
 */
private data class PillFit(val pad: Dp, val style: TextStyle, val labelPx: Float, val breaksAWord: Boolean)

/**
 * The label size, in pixels, of the primary row that secondary rows under it
 * may not exceed. See [VolleyaPillTabs]' ceilingFor. Unbounded until that row
 * has drawn, once it has left composition, and on a page that has none.
 */
@Stable
class PillLabelCeiling {
    var px by mutableFloatStateOf(Float.POSITIVE_INFINITY)
}

/** The ceiling the secondary pill rows below read. Null where no primary row sets one. */
val LocalPillLabelCeiling = staticCompositionLocalOf<PillLabelCeiling?> { null }

internal const val MIN_PILL_LABEL_SCALE = 0.75f
