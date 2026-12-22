package com.badmintontracker.shared.local

import com.badmintontracker.analysis.normalizeFps
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.raw.RawInference
import com.badmintontracker.analysis.raw.RawInferenceCodec
import com.badmintontracker.analysis.replay.*
import com.badmintontracker.shared.model.CourtKeypoints
import com.badmintontracker.shared.prefs.RacketArm
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardOpenOption

@Serializable
internal data class CourtEnds(val from: Double, val near: String)

@Serializable
internal data class MatchSetup(
    val ends: List<CourtEnds> = emptyList(),
    val p1Hand: RacketArm? = null,
    val p2Hand: RacketArm? = null,
) {
    init {
        require(ends.all { it.from.isFinite() && it.from >= 0 && it.near in listOf("p1", "p2") })
        require(ends.zipWithNext().all { (a, b) -> a.from < b.from })
    }

    fun actor(movement: ReceiverMovement): String? {
        val near = ends.lastOrNull { it.from <= movement.arrival }?.near ?: return null
        return if (movement.near) near else if (near == "p1") "p2" else "p1"
    }
}

/** Offline only. Use the same coordinator and replay as the phones. Never read coach calls. */
object RallyPredictions {
    private val columns = ("match_id,event_id,reviewer,start_s,dead_s,actor,outcome,pressure," +
        "last_contact_s,base_depth,base_side,contact_depth,contact_side,stroke").split(',')

    internal fun estimate(ending: RallyEnding, setup: MatchSetup): Map<String, String> = buildMap {
        // The review window is a prediction, even if the ending has no supporting contact.
        put("start_s", ending.start.toString())
        put("dead_s", ending.finish.toString())
        val cue = ending.cue ?: return@buildMap
        if (cue.prediction == null) return@buildMap
        put("outcome", cue.kind.name.lowercase())
        val receiver = ending.receiver ?: return@buildMap
        val actor = setup.actor(receiver)
        if (actor != null) put("actor", actor)
        if (EndingReview(cue, receiver, null).suggestion != null) {
            put("pressure", if (receiver.pressure == ReturnPressure.PLAYABLE) "unforced" else "forced")
        }

        // Only export a terminal stroke where the phone links it to the same receiver.
        val hand = when (actor) {
            "p1" -> setup.p1Hand
            "p2" -> setup.p2Hand
            else -> null
        }
        val timeline = ContactTimeline(ending, if (receiver.near) hand else null, if (receiver.near) null else hand)
        if (timeline.receiverContact == null) return@buildMap
        val hit = ending.contacts.single { it.near == receiver.near && it.time == receiver.arrival }
        put("last_contact_s", hit.time.toString())
        fun zone(prefix: String, value: String?) {
            val parts = value?.split(" · ") ?: return
            parts.getOrNull(1)?.let { put(prefix + "_depth", it.removeSuffix(" court")) }
            parts.getOrNull(2)?.let { put(prefix + "_side", it) }
        }
        zone("base", ending.approachZone)
        zone("contact", hit.zone)
        when (ContactReview(hit, hand).stroke) {
            "Likely forehand" -> put("stroke", "forehand")
            "Likely backhand" -> put("stroke", "backhand")
        }
    }

    internal fun validate(raw: RawInference) {
        val frames = raw.frames
        require(frames.isNotEmpty() && frames.size == raw.header.totalFrames && frames.indices.all { i ->
            val frame = frames[i]
            frame.frame == frames.first().frame + i && frame.timestamp.isFinite() && frame.timestamp >= 0 &&
                (i == 0 || frame.timestamp > frames[i - 1].timestamp)
        }) { "Incomplete capture or invalid source timestamps" }
        require(frames.any { it.shuttle != null || it.boxes.isNotEmpty() }) {
            "No shuttle or detector records. A pose-only capture cannot measure rally detection."
        }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size in 4..5) { "Usage: MATCH_ID INPUT.raw MARKS.json NEW.csv [SETUP.json]" }
        val (match, rawPath, marksPath, output) = args
        require(match.matches(Regex("[A-Za-z0-9][A-Za-z0-9_-]*")))
        val setup = args.getOrNull(4)?.let { Json.decodeFromString<MatchSetup>(File(it).readText()) } ?: MatchSetup()
        val source = Json.parseToJsonElement(File(marksPath).readText()).jsonObject
        val marks = Json.decodeFromJsonElement(CourtKeypoints.serializer(), source["manual_court_keypoints"] ?: source)
        val raw = RawInferenceCodec.decode(File(rawPath).readBytes())
        validate(raw)
        val engine = object : LocalInferenceEngine {
            override suspend fun run(videoPath: String, markingTimeS: Double?, onProgress: (Float) -> Unit) = raw
        }
        val outcome = runBlocking { LocalAnalysisCoordinator(engine).analyze(match, marks).getOrThrow() }
        requireNotNull(outcome.replayData) { "No replay generated. Check the capture and court marks." }
        val far = outcome.selections.firstOrNull { it.side == CourtSide.FAR }?.track
        val replay = requireNotNull(CourtReplay.fromTracks(
            outcome.playerTrack, far, normalizeFps(raw.header.fps).fps, outcome.replayData,
        )) { "No usable player tracks. Supply a pose capture and matching court marks." }
        val lines = (0 until replay.rallyCount).map { i ->
            val row = estimate(requireNotNull(replay.rallyEnding(i)), setup)
            listOf(match, (i + 1).toString(), "volleya").plus(columns.drop(3).map { row[it].orEmpty() }).joinToString(",")
        }
        Files.write(File(output).toPath(), listOf(columns.joinToString(",")) + lines, StandardOpenOption.CREATE_NEW)
        println("${raw.frames.size} frames, ${replay.shotCount} flights, ${lines.size} review windows")
    }
}
