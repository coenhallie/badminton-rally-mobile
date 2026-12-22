package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.Coco
import com.badmintontracker.analysis.player.PlayerPose
import kotlin.math.*

internal operator fun ReplayPoint.plus(b: ReplayPoint) = ReplayPoint(x+b.x, y+b.y, z+b.z)
internal operator fun ReplayPoint.minus(b: ReplayPoint) = ReplayPoint(x-b.x, y-b.y, z-b.z)
internal operator fun ReplayPoint.times(k: Double) = ReplayPoint(x*k, y*k, z*k)
internal fun ReplayPoint.mix(b: ReplayPoint, t: Double) = this + (b-this)*t

/**
 * A display-only skeleton. Read a short neighbourhood, even on random seeks.
 * All comparisons are in the marking frame. Never feed synthetic joints back
 * to contact fitting, heatmaps, shot counts or the stored pose measurements.
 */
internal class ReplayBody(
    private val camera: ReplayCamera,
    private val poses: List<PlayerPose>,
    fps: Double,
) {
    private val gap = min(.105, 3.05 / (if (fps.isFinite()) fps.coerceAtLeast(1.0) else 1.0))

    private fun adjacent(a: Int, b: Int) = a >= 0 && b <= poses.lastIndex &&
        poses[b].frame == poses[a].frame + 1 && poses[b].timestamp - poses[a].timestamp in .001..min(.055, gap)

    /**
     * Per-call memoisation scratch so [sample] has no shared mutable state and
     * [ReplayScene.draw] is safe to call concurrently from any thread on JVM,
     * Android, and Kotlin/Native.
     */
    private inner class Scratch {
        private val cache = mutableMapOf<Int, List<Point?>>()
        private val oriented = mutableMapOf<Int, List<Point?>>()
        private val filtered = mutableMapOf<Int, List<Point?>>()

        private fun points(i: Int): List<Point?> = cache.getOrPut(i) {
            val pose = poses[i]
            val inv = pose.camera?.let { invert3x3(it) }
            List(Coco.COUNT) { k ->
                val p = pose.keypoints.getOrNull(k) ?: return@List null
                val conf = pose.confidence.getOrNull(k) ?: 0f
                if (!(conf >= .5f) || !p.x.isFinite() || !p.y.isFinite()) null
                else if (pose.camera == null) p else inv?.apply(p.x, p.y)
            }
        }

        // A run of inverted lower-body labels is common during crossover steps.
        // Require both flanking observations to agree, stable hip orientation and
        // both knees and ankles to have flipped together. A turn is not a swap.
        private fun flipped(i: Int): Boolean {
            fun order(j: Int, k: Int): Int {
                val p = points(j)
                val left = p[k] ?: return 0
                val right = p[k + 1] ?: return 0
                val dx = right.x - left.x
                return if (abs(dx) < 2 * camera.scale) 0 else if (dx > 0) 1 else -1
            }
            val hips = order(i, 11)
            if (hips == 0 || order(i, 13) != -hips || order(i, 15) != -hips) return false
            fun anchored(step: Int): Boolean {
                var j = i + step
                while (j in poses.indices && abs(poses[j].timestamp - poses[i].timestamp) <= .26) {
                    if (abs(poses[j].timestamp - poses[j - step].timestamp) > gap || order(j, 11) == -hips) return false
                    if (order(j, 13) == hips && order(j, 15) == hips) return true
                    j += step
                }
                return false
            }
            return anchored(-1) && anchored(1)
        }

        private fun labelled(i: Int): List<Point?> = oriented.getOrPut(i) {
            val p = points(i)
            if (!flipped(i)) p else List(Coco.COUNT) { k -> p[if (k >= 13) 13 + ((k - 13) xor 1) else k] }
        }

        // Filter each observation once, independently of playback direction and
        // frame rate. Sample the very same endpoints on and between video frames.
        fun observation(i: Int): List<Point?> = filtered.getOrPut(i) {
            val p = labelled(i)
            if (!adjacent(i - 1, i) || !adjacent(i, i + 1)) return@getOrPut p
            val left = labelled(i - 1)
            val right = labelled(i + 1)
            val t = (poses[i].timestamp - poses[i - 1].timestamp) / (poses[i + 1].timestamp - poses[i - 1].timestamp)
            List(Coco.COUNT) { k ->
                val centre = p[k] ?: return@List null
                val u = left[k] ?: return@List centre
                val v = right[k] ?: return@List centre
                if (hypot(v.x - u.x, v.y - u.y) > 100 * camera.scale) return@List centre
                val dx = u.x + (v.x - u.x) * t - centre.x
                val dy = u.y + (v.y - u.y) * t - centre.y
                // A fast swing should retain its peak. Limit the influence of outliers.
                val weight = if (k == 9 || k == 10) .20 else .5
                val amount = min(weight, 10 * camera.scale / max(.001, hypot(dx, dy)))
                Point(centre.x + dx * amount, centre.y + dy * amount)
            }
        }
    }

    fun sample(seconds: Double, base: ReplayPoint): List<ReplayPoint?> {
        val result = MutableList<ReplayPoint?>(Coco.COUNT) { null }
        if (poses.isEmpty() || !seconds.isFinite() || !base.x.isFinite() || !base.y.isFinite() || !base.z.isFinite()) {
            return result
        }
        val scratch = Scratch()
        val at = poses.binarySearch { it.timestamp.compareTo(seconds) }
        val mid = if (at >= 0) at else -at - 1
        val lo = (mid - 3).coerceAtLeast(0)
        val hi = (mid + 3).coerceAtMost(poses.lastIndex)
        fun joint(k: Int): Point? {
            var a = min(mid, hi)
            var b = mid
            while (a >= lo && (poses[a].timestamp > seconds || scratch.observation(a)[k] == null)) a--
            while (b <= hi && (poses[b].timestamp < seconds || scratch.observation(b)[k] == null)) b++
            if (a < lo || b > hi) return null
            val p = scratch.observation(a)[k] ?: return null
            if (a == b) return p
            val q = scratch.observation(b)[k] ?: return null
            val dt = poses[b].timestamp - poses[a].timestamp
            if (dt !in .001..gap || hypot(p.x - q.x, p.y - q.y) > 160 * camera.scale) return null
            val u = (seconds - poses[a].timestamp) / dt
            // No tangent across occlusions, dropped frames or identity jumps.
            val contiguous = adjacent(a, b)
            val left = if (contiguous && adjacent(a - 1, a)) scratch.observation(a - 1)[k]?.takeIf {
                hypot(it.x - p.x, it.y - p.y) <= 160 * camera.scale
            } else null
            val right = if (contiguous && adjacent(b, b + 1)) scratch.observation(b + 1)[k]?.takeIf {
                hypot(it.x - q.x, it.y - q.y) <= 160 * camera.scale
            } else null
            val before = if (left == null) .0 else poses[a].timestamp - poses[a - 1].timestamp
            val after = if (right == null) .0 else poses[b + 1].timestamp - poses[b].timestamp
            return Point(
                motionCoordinate(p.x, q.x, u, dt, left?.x, before, right?.x, after),
                motionCoordinate(p.y, q.y, u, dt, left?.y, before, right?.y, after),
            )
        }
        val forward = if (base.z > 0) -1.0 else 1.0
        val pixels = List(Coco.COUNT, ::joint)
        fun lift(k: Int, depth: Double): ReplayPoint? {
            val p = pixels[k] ?: return null
            val v = camera.atDepth(p,depth) ?: return null
            return v.takeIf { abs(it.x-base.x)<1.8 && it.y in -.28..3.25 }
        }
        // The track uses the ankle midpoint on the floor. Intersecting the
        // same rays at ankle height can push BOTH far shoes well in front of
        // that midpoint. Keep their relative depth before limiting the stride.
        fun ankleDepth(k: Int) = pixels[k]?.let { camera.onFloor(it, .075)?.z }?.takeIf { it.isFinite() }
        val left = ankleDepth(Coco.LEFT_ANKLE)
        val right = ankleDepth(Coco.RIGHT_ANKLE)
        val bias = if (base.z < 0 && left != null && right != null) (left + right) / 2 - base.z else 0.0
        for (side in 0..1) {
            val hip = 11+side
            val shoulder = 5+side
            result[hip] = lift(hip,base.z)
            result[shoulder] = lift(shoulder,base.z+.095*forward)
            val ankle = Coco.LEFT_ANKLE + side
            val depth = if (side == 0) left else right
            if (depth != null) {
                val z = (depth - bias).coerceIn(base.z - .62, base.z + .62)
                result[ankle] = lift(ankle,z)?.let { it.copy(y=it.y.coerceAtLeast(.065)) }
            }
            val footDepth = result[ankle]?.z ?: base.z
            result[13+side] = lift(13+side,(base.z+footDepth)*.5 + .11*forward)
            // Fit the depth component of foreshortened arm segments. Shoulder
            // and wrist depth are estimates, constrained by their image rays.
            for (k in listOf(7+side,9+side)) {
                val parent = result[k-2]
                val flat = lift(k,parent?.z ?: base.z) ?: continue
                if (parent == null) { result[k]=flat; continue }
                val length = if (k < 9) .29 else .26
                val d = flat.distance(parent)
                val dz = sqrt(max(0.0,length*length-d*d))*.72
                val child = lift(k,parent.z+forward*dz) ?: flat
                val radius = child.distance(parent)
                if (radius in .035.. .72) result[k] = parent.mix(child,min(1.0,length*1.32/radius))
            }
        }
        result[0] = lift(0,base.z+forward*.14)
        return result
    }
}
