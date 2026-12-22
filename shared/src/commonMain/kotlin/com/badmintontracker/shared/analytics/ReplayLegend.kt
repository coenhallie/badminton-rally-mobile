package com.badmintontracker.shared.analytics

/** The legend shares the fixed court viewport with the players and shuttle. */
object ReplayLegend {
    /**
     * Budget about 10 em per label, including its gap. Stack the two players
     * first, then put height on a separate line. Choosing once per viewport
     * keeps the court still as names, tracking status and height change.
     */
    fun rows(width: Double, textSize: Double): Int = when {
        width >= 30 * textSize -> 1
        width >= 20 * textSize -> 2
        else -> 3
    }

    fun label(side: String, name: String?): String =
        if (name.isNullOrEmpty() || name == side) side else "$side · $name"
}
