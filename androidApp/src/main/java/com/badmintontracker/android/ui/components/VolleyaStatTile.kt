package com.badmintontracker.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.badmintontracker.android.ui.theme.VolleyaRadius
import com.badmintontracker.android.ui.theme.VolleyaTheme
import com.badmintontracker.android.ui.theme.VolleyaTypeExtras

/** The number with its unit appended in [unitStyle]. */
private fun statTileText(value: String, unit: String, unitStyle: TextStyle): AnnotatedString = buildAnnotatedString {
    append(value)
    withStyle(unitStyle.toSpanStyle()) { append(unit) }
}

/**
 * One number with its unit and a caption, on a card: the mock's stat tile,
 * shared by the heatmap's summary and the skeleton view's measurements.
 *
 * The unit is set smaller and quieter than the number, in the same line, so
 * "1.76 m" reads as one value with the number carrying the weight. The
 * caption sits above the number when the tile is one of a row that a coach
 * scans by name first (the measurements), and below it when the number is
 * the thing (the heatmap's summary); [labelAbove] picks.
 *
 * A selectable tile draws a one-pixel accent border when chosen and a
 * transparent one otherwise, so choosing a tile never moves its neighbours.
 *
 * [labelMaxLines] is iOS's `labelLineLimit`: a caption longer than half a
 * phone, like the heatmap's "Frames with the player", needs two, or it is
 * cut off at the last word that fits with nothing to say so.
 *
 * [compact] is a tile three to a row (a player's profile). On a 360dp phone
 * with the page gutters such a tile is about 99dp wide, which leaves about
 * 75dp for the value in compact's 12dp of padding. At the stat size (26sp)
 * "May 28" is about 80dp and "None yet" about 100dp, so the value is set at
 * titleLarge (16sp), where the profile's values all keep to one line: "Oct 28"
 * and "Oct '25" are about 47-55dp and "None yet" about 64dp. At a large font
 * scale a value wraps between words rather than being cut, and the caption
 * sits at the tile's foot; a row of compact tiles gives them one height
 * (IntrinsicSize.Min and fillMaxHeight), so their captions stay level then.
 */
@Composable
fun VolleyaStatTile(
    value: String,
    unit: String,
    label: String,
    modifier: Modifier = Modifier,
    labelAbove: Boolean = false,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    labelMaxLines: Int = 2,
    compact: Boolean = false,
) {
    val shape = RoundedCornerShape(VolleyaRadius.large)
    val border = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    val unitColor = VolleyaTheme.extended.textTertiary
    val fontScale = LocalDensity.current.fontScale
    val horizontalPadding = if (compact || fontScale >= 1.3f) 12.dp else 16.dp
    Column(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant, shape)
            .border(1.dp, border, shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = horizontalPadding, vertical = if (compact) 12.dp else 16.dp),
        verticalArrangement = if (compact) Arrangement.SpaceBetween else Arrangement.Top,
    ) {
        if (labelAbove) Caption(label, maxLines = labelMaxLines)
        val valueColor = if (value.firstOrNull()?.isDigit() == true) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onBackground
        }
        Text(
            statTileText(value, unit, MaterialTheme.typography.bodyMedium.copy(color = unitColor)),
            style = if (compact) MaterialTheme.typography.titleLarge else VolleyaTypeExtras.statNumber,
            color = valueColor,
            maxLines = if (compact) Int.MAX_VALUE else 1,
            overflow = if (compact) TextOverflow.Clip else TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = if (labelAbove) 4.dp else 0.dp),
        )
        if (!labelAbove) Caption(label, maxLines = labelMaxLines, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun Caption(label: String, maxLines: Int, modifier: Modifier = Modifier) {
    Text(
        label,
        style = MaterialTheme.typography.bodySmall,
        color = VolleyaTheme.extended.textTertiary,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}
