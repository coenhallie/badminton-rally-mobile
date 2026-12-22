package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.raw.*
import kotlinx.serialization.json.Json
import kotlin.math.*
import kotlin.random.Random
import kotlin.test.*

/** Exchanges from an independent simulator, seen through a pinhole camera at (0,5,12), f=1200 px. */
internal fun simulatedPixel(p: ReplayPoint): Point {
    val d = 13 - (12*p.z + 5*p.y) / 13
    return Point(960 + 1200*p.x/d, 540 + 1200*(5*p.z - 12*p.y)/(13*d))
}

internal val simulatedMarks = COURT_KEYPOINT_POSITIONS.map { simulatedPixel(ReplayPoint(it.x-3.05, 0.0, it.y-6.7)) }.let {
    CourtKeypoints(it[0],it[1],it[2],it[3],it[4],it[5],it[6],it[7],it[8],it[9],it[10],it[11])
}

internal class Shot(val from: ReplayPoint, val to: ReplayPoint, val start: Double, val seconds: Double) {
    private val velocity = run {
        var v = ReplayPoint((to.x-from.x)/seconds, (to.y-from.y)/seconds + 5*seconds, (to.z-from.z)/seconds)
        // Shooting method: correct the launch by the miss at the target.
        repeat(200) {
            val miss = fly(v, seconds)
            v = ReplayPoint(v.x + .6*(to.x-miss.x)/seconds, v.y + .6*(to.y-miss.y)/seconds, v.z + .6*(to.z-miss.z)/seconds)
        }
        v
    }
    private fun fly(v: ReplayPoint, t: Double): ReplayPoint {
        var (x, y, z) = from
        var (u, w, q) = v
        val n = ceil(t*2000).toInt()
        repeat(n) {
            val h = t/n
            val k = .19*sqrt(u*u + w*w + q*q)
            u -= h*k*u; w -= h*(k*w + 9.81); q -= h*k*q
            x += h*u; y += h*w; z += h*q
        }
        return ReplayPoint(x, y, z)
    }
    fun at(time: Double) = fly(velocity, time-start)
    val end get() = start + seconds
}

internal fun rally(vararg stops: Pair<ReplayPoint, Double>): List<Shot> {
    var t = .5
    return stops.toList().zipWithNext { (a, seconds), (b, _) -> Shot(a, b, t, seconds).also { t += seconds } }
}

internal class Scene(val raw: RawInference, val shots: List<Shot>, val players: List<PlayerSelection>, val content: List<Double>)

/** The players walk between the ends of [shots]. Nobody goes after the shuttle in [ending], and it stays where it lands. */
internal fun scene(
    shots: List<Shot>, fps: Double = 30.0, far: Boolean = true, content: ((Int) -> Double)? = null,
    nearFoot: ReplayPoint? = null, ending: List<Shot> = emptyList(), quiet: Double = .2,
    held: (Double) -> ReplayPoint? = { t -> ending.lastOrNull()?.takeIf { t > it.end }?.to },
    seen: (Double, Point) -> Boolean = { _, p -> p.y >= 0 },
): Scene {
    val random = Random(5)
    val flown = shots + ending
    val n = ((flown.last().end + quiet)*fps).toInt()
    val clock = List(n) { content?.invoke(it) ?: (it/fps) }
    val noise = HashMap<Double, Point>()
    val frames = clock.mapIndexed { i, t ->
        val p = (flown.firstOrNull { t in it.start-1e-9..it.end+1e-9 }?.at(t) ?: held(t))?.let(::simulatedPixel)?.takeIf { seen(t, it) }?.let {
            val e = noise.getOrPut(t) { Point(random.nextDouble(-2.0, 2.0), random.nextDouble(-2.0, 2.0)) }
            Point(it.x+e.x, it.y+e.y)
        }
        RawFrame(i+1, i/fps, p?.let { RawShuttle(it.x.toFloat(), it.y.toFloat(), 1f, true) }, emptyList(), emptyList())
    }
    // Each player walks between the places where they hit.
    fun feet(sign: Int): List<PlayerSample> {
        val hits = (shots.map { it.start to it.from } + (shots.last().end to shots.last().to)).filter { it.second.z*sign > 0 }
        return clock.mapIndexed { i, t ->
            val b = hits.firstOrNull { it.first >= t } ?: hits.last()
            val a = hits.lastOrNull { it.first <= t } ?: hits.first()
            val u = if (b.first > a.first) (t-a.first)/(b.first-a.first) else 0.0
            val x = nearFoot?.x?.takeIf { sign > 0 } ?: (a.second.x + (b.second.x-a.second.x)*u + .4)
            val z = nearFoot?.z?.takeIf { sign > 0 } ?: (a.second.z + (b.second.z-a.second.z)*u + .3*sign)
            PlayerSample(i+1, Point(x+3.05, z+6.7))
        }
    }
    val players = CourtSide.entries.map { side ->
        val samples = if (side == CourtSide.NEAR) feet(1) else if (far) feet(-1) else emptyList()
        PlayerSelection(side, PlayerTrack(samples, n, emptyMap()), emptyList())
    }
    val raw = RawInference(RawHeader(RawInferenceCodec.VERSION, fps, n, 1920, 1080, "test"), frames,
        contentTimes = content?.let { clock })
    return Scene(raw, shots, players, clock)
}

internal fun solve(scene: Scene): ReplayData =
    Json.decodeFromString(assertNotNull(reconstructReplay(scene.raw, simulatedMarks, scene.players)))
