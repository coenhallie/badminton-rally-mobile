package com.badmintontracker.analysis.compare

import com.badmintontracker.analysis.geometry.CourtKeypoints
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.raw.*
import com.badmintontracker.analysis.replay.reconstructReplay
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Run the shared solver on tools/corpus/motion_review.py output, without loading a detector or an app cache. */
object MotionReplay {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private class Motion(
        val width: Int, val height: Int, val fps: Double,
        val marks: Map<String, List<Double>>, val times: List<Double>,
        val players: List<Map<String, List<Double>>>, val stabilizedShuttle: List<List<Double>?>,
    )

    internal data class Input(val raw: RawInference, val marks: CourtKeypoints, val players: List<PlayerSelection>)

    internal fun read(text: String): Input {
        val m = json.decodeFromString<Motion>(text)
        val marks = requireNotNull(CourtKeypoints.fromMap(m.marks)) { "Replay requires all twelve court marks" }
        val n = m.times.size
        require(n > 0 && m.players.size == n && m.stabilizedShuttle.size == n) { "Inconsistent frame counts" }
        require(m.width > 0 && m.height > 0 && m.fps > 0)
        // Pixels already refer to the marking frame. Applying camera motion here would shift them twice.
        val header = RawHeader(2, m.fps, n, m.width, m.height, "motion-only")
        val frames = m.times.mapIndexed { i, t ->
            val shuttle = m.stabilizedShuttle[i]?.let { xy ->
                require(xy.size == 2)
                RawShuttle(xy[0].toFloat(), xy[1].toFloat(), 1f, true)
            }
            RawFrame(i, t, shuttle, emptyList(), emptyList())
        }
        val players = CourtSide.entries.map { side ->
            val samples = m.players.mapIndexedNotNull { i, positions ->
                val xy = positions[side.name] ?: return@mapIndexedNotNull null
                require(xy.size == 2)
                PlayerSample(i, Point(xy[0], xy[1]))
            }
            PlayerSelection(side, PlayerTrack(samples, 0, emptyMap()), emptyList())
        }
        return Input(RawInference(header, frames), marks, players)
    }

    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size == 2) { "Expected motion.json and output replay.json paths" }
        val source = File(args[0]).canonicalFile
        val output = File(args[1]).canonicalFile
        require(output != source) { "Keep input and output separate" }
        val (raw, marks, players) = read(source.readText())
        val replay = requireNotNull(reconstructReplay(raw, marks, players)) {
            "Replay requires increasing timestamps and at least one player observation"
        }
        output.writeText(replay)
    }
}
