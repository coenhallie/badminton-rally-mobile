package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.*
import kotlin.math.*

/** Metres from the sole to the ankle joint the pose model marks, in a shoe. */
internal const val ANKLE_HEIGHT_M = .09

/**
 * Source pixels from centred court metres. +Z points towards the near player,
 * +Y up. A floor homography alone cannot locate a flying object. Estimate the
 * missing axis using square pixels, a centred principal point and orthogonal,
 * equally scaled floor axes. Decline poorly conditioned views.
 */
internal class ReplayCamera private constructor(
    private val h: Matrix3x3,
    private val up: ReplayPoint,
    val scale: Double,
) {
    fun project(p: ReplayPoint): Point? {
        if (!p.x.isFinite() || !p.y.isFinite() || !p.z.isFinite()) return null
        val w = h[2][0]*p.x + h[2][1]*p.z + h[2][2] + up.z*p.y
        if (!w.isFinite() || !(abs(w) >= 1e-10)) return null
        val x = (h[0][0]*p.x + h[0][1]*p.z + h[0][2] + up.x*p.y) / w
        val y = (h[1][0]*p.x + h[1][1]*p.z + h[1][2] + up.y*p.y) / w
        return Point(x, y).takeIf { x.isFinite() && y.isFinite() }
    }

    fun atDepth(p: Point, z: Double): ReplayPoint? {
        val a = h[0][0] - p.x*h[2][0]
        val b = up.x - p.x*up.z
        val c = h[1][0] - p.y*h[2][0]
        val d = up.y - p.y*up.z
        val w = h[2][1]*z + h[2][2]
        val u = p.x*w - h[0][1]*z - h[0][2]
        val v = p.y*w - h[1][1]*z - h[1][2]
        val det = a*d - b*c
        if (!det.isFinite() || !(abs(det) >= 1e-9)) return null
        return ReplayPoint((u*d-v*b)/det, (a*v-c*u)/det, z).takeIf { it.x.isFinite() && it.y.isFinite() }
    }

    /**
     * Pixels to court metres for whatever is [height] metres above the floor.
     * A level plane has a homography of its own: the floor's, with the
     * vertical axis times [height] added to the origin column.
     */
    fun courtFit(height: Double): Matrix3x3? {
        val level = listOf(up.x, up.y, up.z).mapIndexed { i, rise -> listOf(h[i][0], h[i][1], h[i][2] + rise*height) }
        val fromCorner = listOf(listOf(1.0, 0.0, Court.WIDTH_DOUBLES/2), listOf(0.0, 1.0, Court.LENGTH/2), listOf(0.0, 0.0, 1.0))
        return invert3x3(level)?.let { multiply3x3(fromCorner, it) }
    }

    fun onFloor(pixel: Point, height: Double): ReplayPoint? =
        courtFit(height)?.apply(pixel.x, pixel.y)
            ?.let { ReplayPoint(it.x - Court.WIDTH_DOUBLES/2, height, it.y - Court.LENGTH/2) }

    companion object {
        fun calibrate(marks: CourtKeypoints, width: Int, height: Int): ReplayCamera? {
            if (width <= 0 || height <= 0) return null
            val tracking = marks.trackingCourt(width.toDouble(), height.toDouble())
            val world = tracking.courtPositions().map { Point(it.x - Court.WIDTH_DOUBLES/2, it.y - Court.LENGTH/2) }
            val pixels = tracking.pixels()
            for (i in 0..3) {
                val a = pixels[i]
                val b = pixels[(i+1)%4]
                val c = pixels[(i+2)%4]
                if ((b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x) < .004*width*height) return null
            }
            // A net mark may be on the tape instead of the floor.
            val seed = calculateHomography(world.take(4), tracking.corners) ?: return null
            val good = world.indices.filter { i ->
                val q = seed.apply(world[i].x, world[i].y)
                q != null && hypot(q.x-pixels[i].x, q.y-pixels[i].y) < width*.035
            }
            if (good.size < 8) return null
            val h = calculateHomography(good.map(world::get), good.map(pixels::get)) ?: return null
            val cx = width*.5
            val cy = height*.5
            fun axis(i: Int) = ReplayPoint(h[0][i]-cx*h[2][i], h[1][i]-cy*h[2][i], h[2][i])
            val a = axis(0)
            val b = axis(1)
            val dot = 2*(a.x*b.x + a.y*b.y)
            val diff = a.x*a.x + a.y*a.y - b.x*b.x - b.y*b.y
            val d = 2*a.z*b.z
            val e = a.z*a.z-b.z*b.z
            val f = sqrt(-(dot*d+diff*e)/(d*d+e*e))
            if (f !in width*.16..width*6.0) return null
            val la = hypot(hypot(a.x,a.y),a.z*f)
            val lb = hypot(hypot(b.x,b.y),b.z*f)
            if (abs(dot+d*f*f)/(2*la*lb) > .10 || abs(la/lb-1) > .10) return null
            val norm = (la+lb)*.5
            val z = (b.x*a.y-b.y*a.x)/(f*norm)
            val up = ReplayPoint(f*(b.y*a.z-b.z*a.y)/norm+cx*z, f*(b.z*a.x-b.x*a.z)/norm+cy*z, z)
            if (up.y - cy*z >= 0) return null
            return ReplayCamera(h, up, width/1920.0)
        }
    }
}
