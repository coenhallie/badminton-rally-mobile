package com.badmintontracker.shared.local

import com.badmintontracker.analysis.replay.CourtReplay
import com.badmintontracker.analysis.replay.RallyEnding
import com.badmintontracker.analysis.replay.ReceiverMovement
import com.badmintontracker.analysis.replay.ReturnPressure
import com.russhwolf.settings.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class ReviewQuestion(val title: String, val options: List<String>, val selected: String)

/** The same short decision tree drives the two native sheets. No inference from handedness or court side. */
@Serializable
data class RallyDecision internal constructor(
    private val outcome: String = "",
    private val player: String = "Unsure",
    private val stroke: String = "Unsure",
    private val opportunity: String = "Unclear",
    private val factor: String = "Unknown",
) {
    private val confirmedError get() = (outcome == "Net" || outcome == "Out") && player != "Unsure"
    private val hasStroke get() = outcome in listOf("Net", "Out", "Winner")
    val canSave: Boolean get() = outcome in outcomes
    val questions: List<ReviewQuestion> get() = buildList {
        add(ReviewQuestion("Outcome", outcomes, outcome))
        if (hasStroke || outcome == "Missed return") {
            add(ReviewQuestion("Player", listOf("Near", "Far", "Unsure"), player))
        }
        if (hasStroke) add(ReviewQuestion("Stroke", listOf("Forehand", "Backhand", "Unsure"), stroke))
        if (confirmedError) {
            add(ReviewQuestion("Opportunity", listOf("Playable", "Pressured", "Unclear"), opportunity))
            add(ReviewQuestion("Possible factor", listOf("Unknown", "Late contact", "Off balance",
                "Stretched reach", "Slow recovery"), factor))
        }
    }

    val summary: String get() = buildList {
        if (player != "Unsure") add(player)
        if (confirmedError) when (opportunity) {
            "Playable" -> add("Unforced error")
            "Pressured" -> add("Forced error")
            else -> add("Pressure unclear")
        }
        if (canSave) add(outcome)
        if (hasStroke && stroke != "Unsure") add(stroke)
        if (confirmedError && factor != "Unknown") add("Possible factor · $factor")
    }.joinToString(" · ")

    internal val outcomeCall: String? get() = outcome.takeIf { canSave && it != "Unclear" }

    internal fun errorBy(receiver: ReceiverMovement): Boolean =
        confirmedError && player == (if (receiver.near) "Near" else "Far")

    internal val pressureCall: ReturnPressure? get() = when {
        !confirmedError -> null
        opportunity == "Playable" -> ReturnPressure.PLAYABLE
        opportunity == "Pressured" -> ReturnPressure.PRESSURED
        else -> null
    }

    internal fun agreesWith(receiver: ReceiverMovement): Boolean? {
        val pressure = pressureCall ?: return null
        if (receiver.pressure == ReturnPressure.UNCLEAR || !errorBy(receiver)) return null
        return pressure == receiver.pressure
    }

    fun choose(title: String, value: String): RallyDecision {
        val question = questions.firstOrNull { it.title == title } ?: return this
        if (question.selected == value || value !in question.options) return this
        return when (title) {
            "Outcome" -> RallyDecision(outcome = value)
            "Player" -> RallyDecision(outcome = outcome, player = value)
            "Stroke" -> copy(stroke = value)
            "Opportunity" -> copy(opportunity = value)
            "Possible factor" -> copy(factor = value)
            else -> this
        }
    }

    companion object {
        private val outcomes = listOf("Net", "Out", "Missed return", "Winner", "Unclear")
    }
}

data class CallCandidate(val key: String, val label: String)
data class UnmatchedCall(val key: String, val label: String, val candidates: List<CallCandidate>)

private data class CallSpan(val start: Long, val end: Long) {
    val label get() = "${playSeconds(start / 1000.0)}–${playSeconds(end / 1000.0)} s"
    fun separation(other: CallSpan) = maxOf(start,other.start) - minOf(end,other.end)
}

private fun String.span(): CallSpan? {
    val parts = split('-')
    if (parts.size != 3 || parts.any { it.toLongOrNull() == null }) return null
    return CallSpan(parts[0].toLong(),parts[1].toLong()).takeIf { it.end >= it.start }
}

/** Per-account local notes. A sheet opened before sign-out cannot read or save under the next user. */
class RallyReviews(private val settings: Settings, private val ownerId: () -> String?) {
    private fun prefix(owner: String, video: String) = "rally_review_v1:${owner.length}:$owner:${video.length}:$video:"

    fun forVideo(video: String, cloud: Boolean): RallyNotebook? {
        val owner = ownerId()?.takeIf { it.isNotBlank() } ?: return null
        if (video.isBlank()) return null
        return RallyNotebook(settings, prefix(owner, video) + (if (cloud) "cloud:" else "device:")) {
            ownerId() == owner
        }
    }

    fun discard(video: String) {
        val owner = ownerId() ?: return
        val start = prefix(owner, video)
        settings.keys.filter { it.startsWith(start) }.forEach(settings::remove)
    }
}

class RallyNotebook internal constructor(
    private val settings: Settings, private val prefix: String, private val active: () -> Boolean,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun blank() = RallyDecision()

    /** Confirmed change-of-end times use the video clock, independent of the clip order. */
    fun endChanges(): String = if (active()) settings.getStringOrNull(prefix + KEY_ENDS).orEmpty() else ""

    fun saveChanges(value: String) {
        if (!active()) return
        if (value.isEmpty()) settings.remove(prefix + KEY_ENDS)
        else settings.putString(prefix + KEY_ENDS, value)
    }

    fun playEdits(): String = if (active()) settings.getStringOrNull(prefix + KEY_PLAY).orEmpty() else ""

    fun savePlayEdits(value: String): Boolean {
        if (!active()) return false
        val normalized = if (value.isBlank()) "" else value
        return runCatching {
            if (normalized.isEmpty()) settings.remove(prefix + KEY_PLAY)
            else settings.putString(prefix + KEY_PLAY, normalized)
            playEdits() == normalized && active()
        }.getOrDefault(false)
    }

    /** Settings keys include older decisions too. No backfill or second index can get out of sync. */
    fun unmatchedCalls(replay: CourtReplay?) = unmatched(replay?.rallyKeys.orEmpty())

    internal fun unmatched(live: List<String>): List<UnmatchedCall> {
        if (!active()) return emptyList()
        val current = live.toSet()
        val saved = settings.keys.filter { it.startsWith(prefix) }.mapTo(mutableSetOf()) { it.removePrefix(prefix) }
        return (saved - current).mapNotNull { key ->
            val old = key.span() ?: return@mapNotNull null
            val call = read(key) ?: return@mapNotNull null
            val nearby = live.mapIndexedNotNull { i, target ->
                if (target in saved) return@mapIndexedNotNull null
                val next = target.span() ?: return@mapIndexedNotNull null
                // Offer all overlapping exchanges and small timing shifts. Never choose among them.
                if (old.separation(next) > 2000) return@mapIndexedNotNull null
                CallCandidate(target, "Rally ${i+1} · ${next.label}")
            }
            UnmatchedCall(key, "${old.label} · ${call.summary}", nearby)
        }.sortedBy { it.key.span()?.start }.takeIf { active() }.orEmpty()
    }

    fun moveCall(from: String, to: String, replay: CourtReplay) = reattach(from,to,replay.rallyKeys)

    internal fun reattach(from: String, to: String, live: List<String>): Boolean {
        if (!active() || from in live || to !in live || settings.hasKey(prefix + to)) return false
        val old = from.span() ?: return false
        if (old.separation(to.span() ?: return false) > 2000) return false
        val call = read(from) ?: return false
        return runCatching {
            save(to,call) && read(to) == call && read(from) == call && clear(from)
        }.getOrDefault(false)
    }

    fun read(key: String): RallyDecision? {
        if (!active() || key in RESERVED_KEYS) return null
        val encoded = settings.getStringOrNull(prefix + key) ?: return null
        return runCatching { json.decodeFromString<RallyDecision>(encoded) }.getOrNull()?.takeIf { it.canSave }
    }

    fun save(key: String, decision: RallyDecision): Boolean {
        if (!active() || key.isBlank() || key in RESERVED_KEYS || !decision.canSave) return false
        settings.putString(prefix + key, json.encodeToString(decision))
        return true
    }

    // Run on request, off the playback thread. Recount current keys so an edit,
    // a cleared label or a changed source clock never leaves a stale tally.
    suspend fun compareCalls(replay: CourtReplay): ReviewReport? = withContext(Dispatchers.Default) {
        reviewReport((0 until replay.rallyCount).asSequence().mapNotNull(replay::rallyEnding))
    }

    internal fun reviewReport(endings: Sequence<RallyEnding>): ReviewReport? {
        if (!active()) return null
        var outcomes = 0
        var predicted = 0
        var matched = 0
        var labels = 0
        var compared = 0
        var agreed = 0
        for (ending in endings.distinctBy { it.key }) {
            val call = read(ending.key) ?: continue
            val outcome = call.outcomeCall ?: continue
            outcomes++
            ending.cue?.prediction?.let { prediction ->
                predicted++
                if (prediction == outcome) matched++
            }
            if (call.pressureCall == null) continue
            labels++
            val matches = ending.receiver?.let(call::agreesWith) ?: continue
            compared++
            if (matches) agreed++
        }
        if (!active()) return null
        return ReviewReport(OutcomeReport(outcomes, predicted, matched), PressureReport(labels, compared, agreed))
    }

    fun clear(key: String): Boolean {
        if (!active() || key in RESERVED_KEYS) return false
        settings.remove(prefix + key)
        return true
    }

    private companion object {
        const val KEY_ENDS = "ends"
        const val KEY_PLAY = "play"
        val RESERVED_KEYS = setOf(KEY_ENDS, KEY_PLAY)
    }
}
