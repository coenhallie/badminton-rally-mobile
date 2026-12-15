package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.PlayerPose
import com.badmintontracker.analysis.player.nearestPose
import com.badmintontracker.analysis.player.poseToleranceS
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
    private val tolerance = poseToleranceS(fps)
    private val bones = listOf(5 to 7, 7 to 9, 6 to 8, 8 to 10, 11 to 13, 13 to 15, 12 to 14, 14 to 16)

    fun draw(frame: ReplayFrame, yaw: Double, elevation: Double, width: Double, height: Double): List<ReplayShape> {
        if (width<20 || height<20) return emptyList()
        val s = sin(yaw*PI/180)
        val c = cos(yaw*PI/180)
        val tilt = elevation*PI/180
        val sn = sin(tilt)
        val cs = cos(tilt)
        fun project(p: ReplayPoint): Point {
            val depth = s*p.x + c*p.z
            val scale = 1/(1-(depth*cs+(p.y-1)*sn)/30)
            return Point((c*p.x-s*p.z)*scale,(depth*sn-(p.y-1)*cs)*scale)
        }
        val extent = frame.extent
        val corners = listOf(-1,1).flatMap { x ->
            listOf(-1,1).flatMap { z ->
                listOf(0.0, extent.y).map { y -> project(ReplayPoint(extent.x*x, y, extent.z*z)) }
            }
        } + listOfNotNull(frame.shuttle?.let(::project))
        val l = corners.minOf { it.x }; val r = corners.maxOf { it.x }
        val t = corners.minOf { it.y }; val b = corners.maxOf { it.y }
        val scale = min((width-18)/(r-l),(height-18)/(b-t))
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
        path(0x06453e,0.0,rectangle(wide+.28,half+.28))
        path(0x0b7862,0.0,rectangle(wide,half))
        for (sign in listOf(-1,1)) {
            for (x in listOf(wide,Court.WIDTH_SINGLES/2)) line(floor(sign*x,-half),floor(sign*x,half))
            for (z in listOf(half,half-.76,Court.SERVICE_LINE)) line(floor(-wide,sign*z),floor(wide,sign*z))
            line(floor(0.0,sign*Court.SERVICE_LINE),floor(0.0,sign*half))
        }
        fun player(p: ReplayPoint, poses: List<PlayerPose>, color: Int) {
            dot(p,0x00130f,scale*.37,.4)
            dot(p,color,scale*.24)
            val pose = nearestPose(poses,frame.timestamp,tolerance) ?: return
            val source = camera ?: return
            val inverse = pose.camera?.let { invert3x3(it) ?: return }
            // Only the ground position is known in 3D. Show observed joint
            // motion on the player's depth plane. Never invent hidden limbs.
            val joints = pose.keypoints.mapIndexed { k,pixel ->
                if (pose.confidence[k]<.5f) return@mapIndexed null
                val q = if (inverse == null) pixel else inverse.apply(pixel.x,pixel.y) ?: return@mapIndexed null
                source.atDepth(q,p.z)?.takeIf { abs(it.x-p.x)<1.8 && it.y in -.25..3.25 }
            }
            for ((a,bone) in bones) {
                val u = joints[a] ?: continue
                val v = joints[bone] ?: continue
                if (u.distance(v) > 1.15) continue
                line(u,v,0x071d24,scale*.15,1.0)
                line(u,v,if (a<11) 0xffe2bb else 0xb9d7e3,scale*.085,1.0)
            }
            val torso = listOfNotNull(joints[5],joints[6],joints[12],joints[11])
            if (torso.size >= 3) path(color,0.0,torso)
            joints[0]?.let { dot(it,0xffdfb4,scale*.15) }
        }
        val players = listOfNotNull(
            frame.far?.let { Triple(it,far,0x74adff) }, frame.near?.let { Triple(it,near,0x45f398) },
        )
        val (behind,inFront) = players.partition { it.first.z*c<0 }
        behind.forEach { (p,poses,rgb) -> player(p,poses,rgb) }
        fun post(x: Double, y: Double) = ReplayPoint(x,y,0.0)
        path(0x06121d,0.0,listOf(post(-wide,.78),post(wide,.78),post(wide,1.55),post(-wide,1.55)),.55)
        for (x in listOf(-wide,wide)) line(post(x,0.0),post(x,1.55),0xffbc5a,2.0)
        line(post(-wide,1.55),post(0.0,1.524),weight=1.7)
        line(post(0.0,1.524),post(wide,1.55),weight=1.7)
        inFront.forEach { (p,poses,rgb) -> player(p,poses,rgb) }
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
