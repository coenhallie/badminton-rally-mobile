package com.badmintontracker.shared.exercises.stage

import kotlinx.serialization.Serializable
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max

/** Where every joint is at one instant: a turn and a place each. */
internal class Pose(joints: Int) {
    val turns = FloatArray(joints * 4)
    val places = FloatArray(joints * 3)
}

/** A racket, ball or dumbbell: still, moving on its own, or riding on a hand. */
internal class GearPath(private val on: Int, private val places: Track?, private val turns: Track?, private val at: List<Float>, private val rot: List<Float>) {
    fun read(frame: Float, pose: Pose, place: FloatArray, turn: FloatArray) {
        if (places == null || turns == null) {
            for (k in 0..2) place[k] = at[k]
            for (k in 0..3) turn[k] = rot[k]
            return
        }
        places.read(frame, place, 0)
        turns.read(frame, turn, 0)
        if (on < 0) return
        val x = place[0]; val y = place[1]; val z = place[2]
        pose.places.copyInto(place, 0, on * 3, on * 3 + 3)
        Turn.add(pose.turns, on * 4, x, y, z, place, 0)
        Turn.times(pose.turns, on * 4, turn, 0, turn, 0)
    }
}

/** A stretch of shuttle flight, already solved for gravity and drag. */
internal class Flight(val start: Float, val seconds: Float, private val points: FloatArray, val struck: Boolean) {
    private val last = points.size / 3 - 1

    /** Position and unit direction [t] seconds into the flight. */
    fun read(t: Float, place: FloatArray, way: FloatArray) {
        val f = (t / seconds).coerceIn(0f, 1f) * last
        val i = f.toInt().coerceAtMost(last - 1)
        for (k in 0..2) {
            place[k] = mix(points[i * 3 + k], points[i * 3 + 3 + k], f - i)
            way[k] = points[i * 3 + 3 + k] - points[i * 3 + k]
        }
        unit(way)
    }
}

internal class HeldShuttle(val from: Float, val to: Float, val places: Track, val ways: Track)

/** A band, rope or towel: the same number of points in every sampled frame. */
internal class Cord(val radii: List<Float>, val rgb: List<Float>, val count: Int, private val every: Int, private val frames: Int, private val points: FloatArray) {
    fun read(frame: Float, out: FloatArray) {
        val f = (frame / every).coerceIn(0f, (frames - 1).toFloat())
        val i = f.toInt().coerceAtMost(max(0, frames - 2))
        val size = count * 3
        val next = if (frames > 1) size else 0
        for (k in 0 until size) out[k] = mix(points[i * size + k], points[i * size + next + k], f - i)
    }
}

internal class Footprint(val time: Float, val x: Float, val y: Float, val yaw: Float, val right: Boolean)

/** The line one run takes across the floor. */
internal class Route(val start: Float, val seconds: Float, val points: FloatArray)

internal class GearItem(val mesh: String, val path: GearPath)

/** One teaching position: what to look at, when it happens, and the written step it belongs to. */
data class StageCue(val label: String, val seconds: Float, val step: Int)

/** One drill's performance, read from `motion/<id>.bin`. */
internal class DrillMotion(private val kit: StageKit, bytes: ByteArray) {
    private val file = StageFile(bytes)
    private val head = StageFile.format.decodeFromString<MotionHead>(file.json)

    val seconds = head.T
    val onCourt = head.court
    val roams = head.court || head.roams
    val focus = head.focus
    val view = head.view
    val poster = head.poster
    val cues = head.cues.map { StageCue(it.label, it.seconds, it.step) }
    val gear = head.props.map { GearItem(it.mesh, path(it)) }
    val racket = head.racket?.let(::path)
    val cords = head.cords.map { Cord(it.radii, it.c, it.n, it.every, it.frames, file.floats(it.p, it.n * it.frames * 3)) }
    val flights = head.legs.map { Flight(it.t, it.dur, file.floats(it.p, it.n * 3), it.hit) }
    val held = head.held.map { HeldShuttle(it.t0, it.t1, Track.place(file, it.p), Track.place(file, it.d)) }
    val footprints = head.steps.map { Footprint(it[0], it[1], it[2], it[3], it[4] > 0f) }
    val routes = head.runs.map { r -> Route(r.t0, r.dur, FloatArray(r.p.size * 2) { r.p[it / 2][it % 2] }) }

    /** Instants of racket contact. */
    val hits = flights.filter { it.struck }.map { it.start }

    private val hips = Track.place(file, head.hips)
    private val joints = head.joints.entries.map { it.key.toInt() to Track.turn(file, it.value) }
    private val hands = listOf(head.hand.Left, head.hand.Right).map { keys -> keys.sortedBy { it.seconds } }
    private val local = FloatArray(kit.parents.size * 4)
    private val last = head.rate * seconds
    private val finger = FloatArray(8)

    init {
        for (j in kit.parents.indices) Turn.identity(local, j * 4)
    }

    private fun path(g: GearHead) = GearPath(
        on = g.on, places = g.p?.let { Track.place(file, it) }, turns = g.q?.let { Track.turn(file, it) }, at = g.at, rot = g.rot,
    )

    fun wrap(t: Float): Float = (t % seconds).let { if (it < 0f) it + seconds else it }
    fun frame(t: Float): Float = (wrap(t) * head.rate).coerceAtMost(last)

    fun pose(t: Float, out: Pose) {
        val frame = frame(t)
        for ((joint, track) in joints) track.read(frame, local, joint * 4)
        fingers(wrap(t))
        // The helper bones beside elbows, knees, hips and shoulders take half of
        // the bend next to them, which is what keeps those creases from folding.
        for ((helper, joint) in kit.halves) {
            Turn.identity(finger, 0)
            Turn.slerp(finger, 0, local, joint * 4, 0.5f, local, helper * 4)
        }
        for (j in kit.parents.indices) {
            val p = kit.parents[j]
            if (p < 0) {
                local.copyInto(out.turns, j * 4, j * 4, j * 4 + 4)
                hips.read(frame, out.places, j * 3)
                continue
            }
            Turn.times(out.turns, p * 4, local, j * 4, out.turns, j * 4)
            out.places.copyInto(out.places, j * 3, p * 3, p * 3 + 3)
            Turn.add(
                out.turns, p * 4,
                kit.heads[j * 3] - kit.heads[p * 3], kit.heads[j * 3 + 1] - kit.heads[p * 3 + 1], kit.heads[j * 3 + 2] - kit.heads[p * 3 + 2],
                out.places, j * 3,
            )
        }
    }

    /** A hand takes its next shape in the last moment before the key that names it. */
    private fun fingers(t: Float) {
        for ((side, keys) in hands.withIndex()) {
            val i = keys.indexOfLast { it.seconds <= t }.let { if (it < 0) keys.lastIndex else it }
            val now = kit.poses.getValue(keys[i].shape)
            val next = keys[(i + 1) % keys.size]
            val then = kit.poses.getValue(next.shape)
            val due = if (next.seconds > t) next.seconds else next.seconds + seconds
            val u = if (keys.size == 1) 0f else smooth((t - due + HAND_SECONDS) / HAND_SECONDS)
            for (k in 0 until FINGER_JOINTS) {
                val o = (side * FINGER_JOINTS + k)
                Turn.slerp(now, o * 4, then, o * 4, u, local, kit.fingers[o] * 4)
            }
        }
    }

    /** The hips' route, evened out in both directions so a camera can follow it without lag. */
    fun cameraPath(): FloatArray {
        val n = ceil(seconds * PATH_RATE).toInt()
        val raw = FloatArray((n + 1) * 3)
        for (i in 0 until n) {
            hips.read(frame(i * seconds / n), raw, i * 3)
            raw[i * 3 + 2] = max(0.55f, raw[i * 3 + 2] * 0.5f + 0.5f)
        }
        val reach = PATH_RATE
        val spread = PATH_RATE * 0.30f
        val out = FloatArray((n + 1) * 3)
        for (i in 0..n) {
            var sum = 0f
            for (k in -reach..reach) {
                val w = exp(-0.5f * (k / spread) * (k / spread))
                val j = ((i + k) % n + n) % n
                sum += w
                for (a in 0..2) out[i * 3 + a] += raw[j * 3 + a] * w
            }
            for (a in 0..2) out[i * 3 + a] /= sum
        }
        return out
    }

    companion object {
        const val PATH_RATE = 60
        private const val HAND_SECONDS = 0.12f
        private const val FINGER_JOINTS = 15
    }
}

@Serializable
private class MotionHead(
    @Suppress("PropertyName") val T: Float,
    val rate: Int,
    val court: Boolean,
    val roams: Boolean,
    val focus: List<Float>,
    val view: List<Float>,
    val poster: Float,
    val cues: List<CueHead>,
    val hips: List<Int>,
    val joints: Map<String, List<Int>>,
    val hand: HandsHead,
    val racket: GearHead? = null,
    val props: List<GearHead>,
    val cords: List<CordHead>,
    val legs: List<LegHead>,
    val held: List<HeldHead> = emptyList(),
    val steps: List<List<Float>>,
    val runs: List<RunHead>,
)

@Serializable
private class CueHead(val label: String, val seconds: Float, val step: Int)

@Suppress("PropertyName")
@Serializable
private class HandsHead(val Left: List<HandKey>, val Right: List<HandKey>)

@Serializable
private class HandKey(val seconds: Float, val shape: String)

@Serializable
private class GearHead(
    val mesh: String = "",
    val on: Int = -1,
    val p: List<Int>? = null,
    val q: List<Int>? = null,
    val at: List<Float> = emptyList(),
    val rot: List<Float> = emptyList(),
)

@Serializable
private class CordHead(val radii: List<Float>, val c: List<Float>, val n: Int, val every: Int, val frames: Int, val p: Int)

@Serializable
private class LegHead(val t: Float, val dur: Float, val n: Int, val p: Int, val hit: Boolean)

@Serializable
private class HeldHead(val t0: Float, val t1: Float, val p: List<Int>, val d: List<Int>)

@Serializable
private class RunHead(val t0: Float, val dur: Float, val p: List<List<Float>>)
