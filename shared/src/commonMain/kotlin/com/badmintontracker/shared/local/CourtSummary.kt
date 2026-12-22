package com.badmintontracker.shared.local

import com.badmintontracker.analysis.player.*
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private fun seconds(value: Double): String {
    val tenths = (value*10).roundToInt()
    return "${tenths/10}.${tenths%10} s"
}

/** Millisecond precision for input. A text field must not silently trim a source frame. */
fun playSeconds(value: Double): String {
    val ms = (value * 1000).roundToLong()
    return "${ms/1000}.${(ms%1000).toString().padStart(3, '0')}".trimEnd('0').trimEnd('.')
}

fun playPreviewText(preview: PlayPreview): String {
    fun delta(value: Double) = (if (value < -.00001) "−" else "+") + seconds(abs(value))
    return "Tracked time change · " + listOfNotNull(
        preview.nearDelta?.let { "Near ${delta(it)}" }, preview.farDelta?.let { "Far ${delta(it)}" }
    ).joinToString(" · ")
}

fun courtZones(map: PositionMap): String {
    val front = (map.frontShare*100).roundToInt()
    val rear = (map.rearShare*100).roundToInt().coerceAtMost(100-front)
    return "Front $front%   ·   Mid ${(100-front-rear).coerceAtLeast(0)}%   ·   Rear $rear%"
}

fun courtTime(map: PositionMap): String = buildList {
    add("${seconds(map.observedSeconds)} observed")
    if (map.estimatedSeconds > 0) add("${seconds(map.estimatedSeconds)} estimated")
    map.unknownSeconds?.let { add("${seconds(it)} unknown") }
}.joinToString("  ·  ")

fun courtQuality(study: CourtAnalysis, map: PositionMap, ralliesOnly: Boolean): String = buildList {
    val missing = map.unknownSeconds ?: 0.0
    if (map.coverage < .5 || map.observedSeconds + 1e-6 < missing + map.estimatedSeconds) {
        add("Low coverage. Treat hotspots as tentative.")
    }
    val gaps = study.cameraGapFrames(ralliesOnly)
    if (gaps > 0) add("Camera gaps left $gaps frames without a court position. They count toward unknown time.")
    if (ralliesOnly && study.editedCount > 0) add("Manually timed rallies · ${study.editedCount}.")
    if (!study.hasSourceTimes) add("Times use the recording’s frame rate.")
    if (ralliesOnly && study.fallbackCount > 0) add("Clip timing used for ${study.fallbackCount} of ${study.windows.size} rallies.")
    if (study.canSwitch) {
        add("Both players use the same colour scale for this view.")
        if (study.windows.any { study.switchedBefore(it.index) }) add("Players are shown from their starting ends.")
    }
}.joinToString(" ")

fun baseSummary(player: CourtPlayer): String = buildList {
    val profile = player.profile
    add("${profile.countedRallies} of ${player.bases.rallies.size} positions have enough tracking for coaching")
    profile.baseSpreadM?.let { add("Median distance from the typical position · ${metres(it)}") }
    profile.baseDepthDriftM?.let {
        val direction = when {
            abs(it) < .005 -> "No change in depth"
            it > 0 -> "${metres(it)} deeper"
            else -> "${metres(-it)} closer to the net"
        }
        add("First third to last third · $direction")
    }
    val returns = player.recoveries.map { it.seconds }
    add(recoverySummary(returns))
    if (returns.isNotEmpty()) {
        add("A recovery means returning within 0.75 m of the typical position in well-tracked rallies for at least 0.12 s after a displaced hit.")
    }
    add("Receiving positions at estimated opponent contact · ${player.receiving.size}")
}.joinToString("\n")

internal fun recoverySummary(returns: List<Double>): String {
    if (returns.isEmpty()) return "No continuous recovery measured."
    if (returns.size == 1) return "One measured recovery · ${seconds(returns.single())}"
    val sorted = returns.sorted()
    val median = (sorted[sorted.size / 2] + sorted[(sorted.size - 1) / 2]) / 2
    return "Median recovery · ${seconds(median)} across ${returns.size} returns"
}

fun receivingLabel(sample: ReceivingPosition, side: CourtSide) =
    "Rally ${sample.index} · ${seconds(sample.time)} · ${describeBase(sample.position,side)}"

fun recoveryLabel(sample: Recovery) =
    "Rally ${sample.index} · Hit at ${seconds(sample.time)} · Recovered in ${seconds(sample.seconds)}"
