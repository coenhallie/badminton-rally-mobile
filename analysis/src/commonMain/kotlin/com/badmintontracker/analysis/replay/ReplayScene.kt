package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.PlayerPose
import kotlin.math.*

/** Single point = disk, zero line width = filled polygon, otherwise polyline.
 * Units are logical display points on both platforms. */
class ReplayShape(val points: List<Point>, val rgb: Int, val alpha: Double, val width: Double)

/** Keep the display camera separate from the fixed, measured source camera. */
class ReplayScene(
    marks: CourtKeypoints?,
    videoWidth: Int,
    videoHeight: Int,
    private val near: List<PlayerPose>,
    private val far: List<PlayerPose>,
    fps: Double,
) {
    private val camera = marks?.let { ReplayCamera.calibrate(it,videoWidth,videoHeight) }
    private val nearBody = camera?.let { ReplayBody(it,near,fps) }
    private val farBody = camera?.let { ReplayBody(it,far,fps) }

    fun draw(frame: ReplayFrame, yaw: Double, elevation: Double, width: Double, height: Double): List<ReplayShape> {
        if (!width.isFinite() || !height.isFinite() || !yaw.isFinite() || !elevation.isFinite() ||
            width < 20 || height < 20) return emptyList()
        val s = sin(yaw*PI/180)
        val c = cos(yaw*PI/180)
        val tilt = elevation*PI/180
        val sn = sin(tilt)
        val cs = cos(tilt)
        fun project(p: ReplayPoint): Point {
            val depth = s*p.x + c*p.z
            val denom = 1 - (depth*cs + (p.y - 1)*sn) / 30
            val safeDenom = when {
                !denom.isFinite() -> 1e-6
                abs(denom) < 1e-6 -> if (denom < 0.0) -1e-6 else 1e-6
                else -> denom
            }
            val scale = 1 / safeDenom
            return Point((c*p.x - s*p.z) * scale, (depth*sn - (p.y - 1)*cs) * scale)
        }
        val extent = frame.extent
        if (!extent.x.isFinite() || !extent.y.isFinite() || !extent.z.isFinite()) return emptyList()
        val corners = listOf(-1,1).flatMap { x ->
            listOf(-1,1).flatMap { z ->
                listOf(0.0, extent.y).map { y -> project(ReplayPoint(extent.x*x, y, extent.z*z)) }
            }
        } + listOfNotNull(frame.shuttle?.takeIf { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }?.let(::project))
        val l = corners.minOf { it.x }; val r = corners.maxOf { it.x }
        val t = corners.minOf { it.y }; val b = corners.maxOf { it.y }
        if (!l.isFinite() || !r.isFinite() || !t.isFinite() || !b.isFinite() ||
            !(r - l > 1e-9) || !(b - t > 1e-9)) return emptyList()
        val scale = min((width-18)/(r-l),(height-18)/(b-t))
        if (!scale.isFinite() || scale <= 0.0) return emptyList()
        fun screen(p: ReplayPoint): Point {
            val a = project(p)
            return Point(width/2+(a.x-(l+r)/2)*scale,height/2+(a.y-(t+b)/2)*scale)
        }
        val shapes = mutableListOf<ReplayShape>()
        fun path(rgb: Int, weight: Double, points: List<ReplayPoint>, alpha: Double = 1.0) {
            shapes.add(ReplayShape(points.map(::screen),rgb,alpha,weight))
        }
        fun line(a: ReplayPoint,b: ReplayPoint, color: Int = 0xe6fff6, weight: Double = 1.1, alpha: Double = .9) =
            path(color,weight,listOf(a,b),alpha)
        fun dot(p: ReplayPoint,color: Int,radius: Double,alpha: Double = 1.0) = path(color,radius,listOf(p),alpha)
        fun floor(x: Double,z: Double) = ReplayPoint(x,0.0,z)
        fun rectangle(x: Double,z: Double) = listOf(floor(-x,-z),floor(x,-z),floor(x,z),floor(-x,z))
        val half = Court.LENGTH/2
        val wide = Court.WIDTH_DOUBLES/2
        val deck = rectangle(wide+.34,half+.34)
        path(0x061d1d,0.0,deck.map { it.copy(y=-.18) })
        for (i in deck.indices) {
            val a = deck[i]
            val b = deck[(i+1)%4]
            path(0x064137,0.0,listOf(a,b,b.copy(y=-.14),a.copy(y=-.14)))
        }
        path(0x105646,0.0,deck)
        path(0x098566,0.0,rectangle(wide,half))
        for (i in 0..7) {
            val z = -half + i*half/4
            val end = z + half/4
            path(0x3ac385,0.0,listOf(floor(-wide,z),floor(wide,z),floor(wide,end),floor(-wide,end)),
                if (i%2 == 0) .17 else .06)
        }
        for (sign in listOf(-1,1)) {
            for (x in listOf(wide,Court.WIDTH_SINGLES/2)) line(floor(sign*x,-half),floor(sign*x,half))
            for (z in listOf(half,half-.76,Court.SERVICE_LINE)) line(floor(-wide,sign*z),floor(wide,sign*z))
            line(floor(0.0,sign*Court.SERVICE_LINE),floor(0.0,sign*half))
        }
        val figure = ReplayFigure(::screen,scale,shapes) { s*it.x+c*it.z }
        frame.estimatedReceiver?.let { figure.draw(it, null, it.z > 0, null) }
        fun player(p: ReplayPoint, isNear: Boolean) {
            val body = if (isNear) nearBody else farBody
            figure.draw(p,body?.sample(frame.motionTime,p),isNear,frame.shuttle)
        }
        val players = listOfNotNull(frame.far?.let { it to false }, frame.near?.let { it to true })
            .sortedBy { s*it.first.x+c*it.first.z }
        val (behind,inFront) = players.partition { it.first.z*c<0 }
        behind.forEach { (p,isNear) -> player(p,isNear) }
        fun post(x: Double, y: Double) = ReplayPoint(x,y,0.0)
        path(0x06121d,0.0,listOf(post(-wide,.78),post(wide,.78),post(wide,1.55),post(-wide,1.55)),.55)
        for (i in 1..22) {
            val x = wide*(i/11.5-1)
            line(post(x,.78),post(x,1.525),0x95dfd4,.45,.22)
        }
        for (i in 1..4) line(post(-wide,.78+.15*i),post(wide,.78+.15*i),0xbbedde,.4,.22)
        for (x in listOf(-wide,wide)) {
            dot(post(x,0.0),0x102521,2.25)
            line(post(x,0.0),post(x,1.55),0xffbc5a,2.0)
        }
        line(post(-wide,1.55),post(0.0,1.524),weight=1.7)
        line(post(0.0,1.524),post(wide,1.55),weight=1.7)
        inFront.forEach { (p,isNear) -> player(p,isNear) }
        frame.shuttle?.let { p ->
            val foot = floor(p.x,p.z)
            line(foot,p,0xffed85,1.0,.45)
            dot(foot,0xffde67,2.6)
            if (frame.trail.size>1) {
                path(0xffbe46,5.0,frame.trail,.22)
                path(0xffdc66,2.0,frame.trail)
            }
            dot(p,0xffdc66,10.0,.23)
            dot(p,0xffdc66,5.0)
            dot(p,0xfffeed,3.5)
        }
        return shapes
    }
}
