package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Point
import kotlin.math.*

/** Draw in depth order. Widths are physical diameters scaled to this view.
 * The ring remains when a player location is known but the joints are not. */
internal class ReplayFigure(
    private val screen: (ReplayPoint) -> Point,
    private val scale: Double,
    private val shapes: MutableList<ReplayShape>,
    private val depth: (ReplayPoint) -> Double,
) {
    private fun stroke(a: Point, b: Point, size: Double, color: Int, alpha: Double = 1.0) {
        shapes.add(ReplayShape(listOf(a,b),color,alpha,max(.45,size*scale)))
    }
    private fun patch(points: List<Point>, color: Int, alpha: Double=1.0) {
        shapes.add(ReplayShape(points,color,alpha,0.0))
    }

    private fun ball(p: ReplayPoint, radius: Double, color: Int) {
        shapes.add(ReplayShape(listOf(screen(p)),color,1.0,radius*scale))
    }

    private fun tube(a: ReplayPoint?, b: ReplayPoint?, size: Double, color: Int, light: Int) {
        if (a == null || b == null || a.distance(b)>1.15) return
        val u = screen(a)
        val v = screen(b)
        stroke(u,v,size,color)
        val k = size*scale*.13
        stroke(Point(u.x-k,u.y-k),Point(v.x-k,v.y-k),size*.64,light)
    }

    fun draw(base: ReplayPoint, joints: List<ReplayPoint?>?, near: Boolean, shuttle: ReplayPoint?) {
        val trim = if (near) 0x57fca8 else 0x8fc3ff
        val kit = if (near) 0x16cc79 else 0x408bfd
        val dark = if (near) 0x08765c else 0x24459c
        val facing = if (near) -1.0 else 1.0
        val ring = (0..24).map {
            val a = it*PI/12
            screen(ReplayPoint(base.x + cos(a)*.53,.015,base.z + sin(a)*.53))
        }
        patch(ring,kit,.24)
        shapes.add(ReplayShape(ring,trim,.9,max(.85,scale*.027)))
        val shadow = (0..15).map {
            val a = it*2*PI/16
            screen(ReplayPoint(base.x+cos(a)*.36,0.0,base.z+sin(a)*.18))
        }
        patch(shadow,0x021f21,.4)
        if (joints == null || joints.all { it == null }) {
            ball(base, .11, trim)
            return
        }
        val j = joints
        val skin = 0xb97359
        val light = 0xffc49a
        val sides = listOf(0,1).sortedBy { depth(j[5+it] ?: base) }
        for (side in sides) {
            val hip = j[11+side]
            val knee = j[13+side]
            val ankle = j[15+side]
            tube(hip,knee,.14,skin,light)
            if (hip!=null && knee!=null) tube(hip,hip.mix(knee,.50),.193,0x122737,0x263f50)
            tube(knee,ankle,.108,skin,light)
            if (ankle != null) {
                if (knee!=null) tube(ankle,ankle.mix(knee,.35),.113,0xb7dcd7,0xffffff)
                val toe = ankle + ReplayPoint(if (side==0) -.045 else .045,-.023,.17*facing)
                tube(ankle,toe,.135,0x203944,0xf3faf9)
                val a = screen(ankle)
                val b = screen(toe)
                val w = scale*.065
                patch(listOf(Point(a.x-w,a.y),Point(a.x+w,a.y),Point(b.x+w,b.y+w*.5),Point(b.x-w,b.y+w*.5)),0xe6fcf9)
            }
        }

        fun arm(side: Int) {
            val shoulder = j[5+side]
            val elbow = j[7+side]
            val hand = j[9+side]
            tube(shoulder,elbow,.104,skin,light)
            tube(elbow,hand,.084,skin,light)
            if (shoulder!=null && elbow!=null) tube(shoulder,shoulder.mix(elbow,.33),.148,dark,kit)
            if (hand!=null) ball(hand,.052,light)
        }
        arm(sides[0])
        val l = j[5]
        val r = j[6]
        val u = j[11]
        val v = j[12]
        tube(u,v,.216,0x122737,0x263f50)
        if (l!=null && r!=null && u!=null && v!=null) {
            val neck = l.mix(r,.5)
            val waist = u.mix(v,.5)
            val hem = waist.mix(neck,.14)
            tube(waist,neck,.32,dark,kit)
            val a = l.mix(r,-.08)
            val b = r.mix(l,-.08)
            val c = v.mix(u,-.18)
            val d = u.mix(v,-.18)
            patch(listOf(a,b,c,d).map(screen),kit)
            patch(listOf(a,l.mix(r,.27),d.mix(c,.32),d).map(screen),dark,.59)
            patch(listOf(a,b,b.mix(c,.18),a.mix(d,.32)).map(screen),trim,.75)
            tube(l,r,.12,dark,trim)
            tube(u.mix(hem,.2),v.mix(hem,.2),.045,dark,kit)
            val head = j[0] ?: (neck + ReplayPoint(0.0,.205,.045*facing))
            tube(neck,head,.106,skin,light)
            ball(head,.123,skin)
            ball(head+ReplayPoint(-.018,.012,.021*facing),.103,light)
            ball(head+ReplayPoint(.0,.052,-.036*facing),.112,0x14212d)
            tube(head+ReplayPoint(-.104,.043,0.0),head+ReplayPoint(.104,.043,0.0),.034,dark,trim)
        } else {
            tube(l,r,.125,dark,trim)
            tube(l,u,.105,dark,kit)
            tube(r,v,.105,dark,kit)
        }
        arm(sides[1])
        if (shuttle!=null) racket(j,shuttle)
    }

    // A short illustrative racket during a plausible reach. A pose model
    // cannot observe racket orientation or choose a hand at ambiguous reaches.
    private fun racket(j: List<ReplayPoint?>, shuttle: ReplayPoint) {
        val left = j[9] ?: return
        val right = j[10] ?: return
        val dl = left.distance(shuttle)
        val dr = right.distance(shuttle)
        if (abs(dl-dr)<.14 || min(dl,dr) !in .20..1.04) return
        val wrist = if (dl<dr) left else right
        val dir = (shuttle-wrist)*(1.0/min(dl,dr))
        val centre = wrist+dir*.54
        val a = screen(wrist)
        val b = screen(centre)
        val radius = hypot(b.x-a.x,b.y-a.y)
        if (radius<.15*scale) return
        val x = (b.x-a.x)/radius
        val y = (b.y-a.y)/radius
        val head = (0..14).map {
            val u = .13*scale*cos(it*PI/7)
            val v = .082*scale*sin(it*PI/7)
            Point(b.x+x*u-y*v,b.y+y*u+x*v)
        }
        stroke(a,head[7],.023,0xf3fcff)
        patch(head,0xd5f3ff,.24)
        shapes.add(ReplayShape(head,0xf4fffe,.98,max(.65,.022*scale)))
    }
}
