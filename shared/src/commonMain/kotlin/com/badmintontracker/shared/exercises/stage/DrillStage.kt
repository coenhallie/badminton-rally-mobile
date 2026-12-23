package com.badmintontracker.shared.exercises.stage

import com.badmintontracker.analysis.geometry.Court
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Where the coach stands. [AROUND] is wherever a finger dragged the camera to. */
enum class StageCamera { COACH, SIDE, FRONT, BACK, COURT, ABOVE, AROUND }

/**
 * One drill on its stage: the clock, the camera and the picture of any instant.
 *
 * Not thread-safe. Whoever paints owns it: the render thread on Android, the main thread on iOS.
 */
class DrillStage(private val kit: StageKit, performance: ByteArray, leftHanded: Boolean) {
    private val motion = DrillMotion(kit, performance)
    private val pose = Pose(kit.parents.size)

    // Scratch space, so that a frame allocates next to nothing.
    private val place = FloatArray(3)
    private val turned = FloatArray(4)
    private val before = FloatArray(4)
    private val spin = FloatArray(4)
    private val way = FloatArray(3)
    private val lens = Lens()
    private val lamp = Lens()
    private val lampFrom = FloatArray(3)
    private val seen = FloatArray(3)
    private val side = FloatArray(3)
    private val along = FloatArray(3)
    private val arc = FloatArray((ARC + 1) * 3)
    private val lastArc = FloatArray(arc.size)
    private val point = FloatArray(3)

    // ---- clock -------------------------------------------------------------------------------------------
    val seconds: Float get() = motion.seconds
    val cues: List<StageCue> get() = motion.cues
    var time: Float = motion.poster
        private set
    var playing: Boolean = false
    var speed: Float = 1f

    /** The athlete, their racket and the court they cover are reflected for a left-hander. */
    var leftHanded: Boolean = leftHanded
        set(value) {
            field = value
            settled = false
            snap = true
        }

    private var settled = false

    /** The cue on show: each one's words appear just before its moment, the first one's just before the loop restarts. */
    val cueIndex: Int
        get() {
            if (time >= seconds - lead(seconds - cues.last().seconds)) return 0
            var found = 0
            for (i in 1..cues.lastIndex) if (time >= cues[i].seconds - lead(cues[i].seconds - cues[i - 1].seconds)) found = i
            return found
        }

    private fun lead(gap: Float) = min(0.22f, gap / 2f)

    fun seek(to: Float) {
        time = motion.wrap(to)
        settled = false
    }

    /** Stops on a cue, exactly at its moment. */
    fun showCue(index: Int) {
        playing = false
        seek(cues[(index % cues.size + cues.size) % cues.size].seconds)
    }

    fun showPoster() = seek(motion.poster)

    /** Moves the clock and the camera on. False when nothing changed, so the last picture still holds. */
    fun advance(elapsed: Float): Boolean {
        val dt = elapsed.coerceIn(0f, 0.05f)
        if (playing) time = motion.wrap(time + dt * speed * ease(time))
        val moving = steer(dt)
        val changed = playing || moving || !settled
        settled = !playing && !moving
        return changed
    }

    /** Time slows through each contact, so the eye catches the racket face. */
    private fun ease(t: Float): Float {
        var near = 0f
        for (hit in motion.hits) {
            val gap = motion.wrap(t - hit + seconds / 2f) - seconds / 2f + 0.02f
            near = max(near, exp(-(gap / 0.10f) * (gap / 0.10f)))
        }
        return 1f - 0.8f * near
    }

    // ---- camera ------------------------------------------------------------------------------------------
    private val walled = motion.gear.any { it.mesh == "wall" }

    val cameras: List<StageCamera> = buildList {
        add(StageCamera.COACH)
        add(StageCamera.SIDE)
        if (!walled) add(StageCamera.FRONT)
        add(StageCamera.BACK)
        add(if (motion.onCourt) StageCamera.COURT else StageCamera.ABOVE)
    }

    var camera: StageCamera = StageCamera.COACH
        private set
    private val path = motion.cameraPath()
    private var turn = motion.view[0]
    private var tilt = motion.view[1]
    private var away = motion.view[2]
    private var wantTurn = turn
    private var wantTilt = tilt
    private var wantAway = away
    private var pinch = 1f
    private var wantPinch = 1f
    private var fixed = 0f
    private var snap = true
    private val look = FloatArray(3)
    private val eye = FloatArray(3)

    /** How much of the picture's height is under other things, at its top and bottom. The athlete keeps clear of both. */
    fun cover(top: Float, bottom: Float) {
        coveredTop = top
        coveredBottom = bottom
        settled = false
    }

    private var coveredTop = 0f
    private var coveredBottom = 0f

    fun choose(camera: StageCamera) {
        this.camera = camera
        val coach = motion.view
        val (t, e, d) = when (camera) {
            StageCamera.COACH -> coach
            StageCamera.SIDE -> listOf(90f, 6f, coach[2])
            StageCamera.FRONT -> listOf(180f, 10f, coach[2])
            StageCamera.BACK -> listOf(0f, 13f, coach[2])
            StageCamera.COURT -> listOf(coach[0] * 0.5f, 44f, 0f)
            StageCamera.ABOVE -> listOf(coach[0], 66f, coach[2] * 1.12f)
            StageCamera.AROUND -> return
        }
        wantTurn = t
        while (wantTurn - turn > 180f) wantTurn -= 360f
        while (wantTurn - turn < -180f) wantTurn += 360f
        wantTilt = e
        wantAway = d
        wantPinch = 1f
        settled = false
    }

    /** A drag, in fractions of the stage's width and height. */
    fun orbit(dx: Float, dy: Float) {
        if (camera == StageCamera.COURT) wantAway = motion.view[2] * 1.25f
        if (camera != StageCamera.AROUND) wantPinch = pinch
        camera = StageCamera.AROUND
        wantTurn -= dx * 190f * hand
        wantTilt = (wantTilt + dy * 120f).coerceIn(2f, 84f)
        turn = wantTurn
        tilt = wantTilt
        settled = false
    }

    fun zoom(by: Float) {
        wantPinch = (wantPinch / by).coerceIn(0.4f, 1.8f)
        pinch = wantPinch
        settled = false
    }

    private val hand: Float get() = if (leftHanded) -1f else 1f

    private fun steer(dt: Float): Boolean {
        val k = if (snap) 1f else 1f - exp(-dt * 6f)
        val whole = if (camera == StageCamera.COURT) 1f else 0f
        val left = abs(wantTurn - turn) + abs(wantTilt - tilt) + abs(wantAway - away) * 10f + abs(wantPinch - pinch) * 10f + abs(whole - fixed) * 10f
        turn += (wantTurn - turn) * k
        tilt += (wantTilt - tilt) * k
        away += (wantAway - away) * k
        pinch += (wantPinch - pinch) * k
        fixed += (whole - fixed) * k
        snap = false
        return left > 0.05f
    }

    /** The point the picture is centred on at [t], before any reflection. */
    private fun subject(t: Float, out: FloatArray) {
        if (motion.roams) {
            val f = motion.wrap(t) / seconds * (path.size / 3 - 1)
            val i = f.toInt().coerceAtMost(path.size / 3 - 2)
            for (k in 0..2) out[k] = mix(path[i * 3 + k], path[i * 3 + 3 + k], f - i)
        } else {
            for (k in 0..2) out[k] = motion.focus[k]
        }
    }

    /** Drills for the wrist and fingers are shown from up close, where the feet are not the point. */
    private val nearby = motion.view[2] < 2.3f
    private val extremes = (if (nearby) HANDS else HANDS + FEET).map(kit::joint)
    private val crown = kit.joint("Head")

    /** Fingertips, toes, crown, racket tip and the ends of bands at [t], measured from [from]; returns where it stopped writing. */
    private fun outline(t: Float, of: Pose, from: FloatArray, out: FloatArray, start: Int): Int {
        var o = start
        fun add(x: Float, y: Float, z: Float) {
            out[o++] = x - from[0]; out[o++] = y - from[1]; out[o++] = z - from[2]
        }
        for (j in extremes) add(of.places[j * 3], of.places[j * 3 + 1], of.places[j * 3 + 2])
        way.fill(0f)
        Turn.add(of.turns, crown * 4, 0f, 0f, 1f, way, 0)
        add(of.places[crown * 3] + way[0] * 0.2f, of.places[crown * 3 + 1] + way[1] * 0.2f, of.places[crown * 3 + 2] + way[2] * 0.2f)
        if (sweet != null) {
            trail(t, 0, place)
            trail(t, 3, way)
            add(place[0] + way[0] * 0.13f, place[1] + way[1] * 0.13f, place[2] + way[2] * 0.13f)
        }
        for (cord in motion.cords) {
            cord.read(motion.frame(t), cordPoints)
            for (end in intArrayOf(0, (cord.count - 1) * 3)) add(cordPoints[end], cordPoints[end + 1], cordPoints[end + 2])
        }
        return o
    }

    private val outlineFloats get() = (extremes.size + 1 + (if (sweet != null) 1 else 0) + motion.cords.size * 2) * 3

    /**
     * The outline all through the drill, seen from the point the camera follows. Whatever the shape
     * of the screen, the camera stands far enough back for all of it: see [distance].
     */
    private val reaches: FloatArray by lazy {
        val own = Pose(kit.parents.size)
        val from = FloatArray(3)
        FloatArray(FIT_SAMPLES * outlineFloats).also { out ->
            var o = 0
            for (i in 0 until FIT_SAMPLES) {
                val t = seconds * i / FIT_SAMPLES
                motion.pose(t, own)
                subject(t, from)
                o = outline(t, own, from, out, o)
            }
        }
    }
    private val instant by lazy { FloatArray(outlineFloats) }

    /**
     * The middle of [reach] as the camera sees it, in [centre], and how far back from there the eye
     * must be for every point to be in the picture.
     */
    private fun fit(reach: FloatArray, tall: Float, wide: Float, margin: Float): Float {
        for (k in 0..2) centre[k] = 0f
        for (axis in frameAxes) {
            var low = Float.MAX_VALUE
            var high = -Float.MAX_VALUE
            for (i in reach.indices step 3) {
                val v = reach[i] * hand * axis[0] + reach[i + 1] * axis[1] + reach[i + 2] * axis[2]
                low = min(low, v)
                high = max(high, v)
            }
            for (k in 0..2) centre[k] += axis[k] * (low + high) / 2f
        }
        var far = 0f
        for (i in reach.indices step 3) {
            val x = reach[i] * hand - centre[0]
            val y = reach[i + 1] - centre[1]
            val z = reach[i + 2] - centre[2]
            val depth = x * lens.ahead[0] + y * lens.ahead[1] + z * lens.ahead[2]
            val across = abs(x * lens.right[0] + y * lens.right[1] + z * lens.right[2]) + margin
            val up = abs(x * lens.up[0] + y * lens.up[1] + z * lens.up[2]) + margin
            far = max(far, max(across / wide, up / tall) - depth)
        }
        return far
    }

    private val centre = FloatArray(3)
    private val frameAxes = arrayOf(lens.right, lens.up)


    // ---- what is on stage --------------------------------------------------------------------------------
    private val frame = StageFrame(kit.parents.size)

    /** A draw from the kit, with the material written into its block once. */
    private inner class Item(part: StagePart, blend: StageBlend, shadow: Boolean, skinned: Boolean, private val kind: Float) {
        val draw = frame.draw(isMark = false, blend, shadow)
        private val material = part.material
        private val full = part.count
        private val skin = skinned

        init {
            draw.first = part.first
        }

        fun dress() {
            val o = draw.slot * StageFrame.DRAW_FLOATS
            val u = frame.uniforms
            for (k in 0..2) u[o + 12 + k] = material.rgb[k]
            u[o + 15] = 1f
            u[o + 16] = material.roughness; u[o + 17] = material.metal; u[o + 18] = material.surroundings; u[o + 19] = kind
            u[o + 20] = material.normalScale; u[o + 21] = material.normalTiling
            u[o + 22] = if (material.normals >= 0) 1f else 0f
            u[o + 23] = if (skin) 1f else 0f
        }

        fun show(on: Boolean) {
            draw.count = if (on) full else 0
            draw.paint = if (leftHanded) material.leftTexture else material.texture
            draw.normals = material.normals
        }

        fun put(place: FloatArray, turn: FloatArray, scale: Float = 1f) =
            Turn.rows(turn, 0, place, 0, null, 0, scale, frame.uniforms, draw.slot * StageFrame.DRAW_FLOATS)
    }

    private class Thing(val path: GearPath?, val items: List<Item>, val wall: Boolean = false)

    private val routeDraws: List<StageDraw>
    private val printDraw: StageDraw
    private val ringDraw: StageDraw
    private val dressed = ArrayList<Item>()
    private val worn: List<Item>
    private val things: List<Thing>
    private val shuttles: List<Thing>
    private val cordDraw: StageDraw
    private val glowDraw: StageDraw
    private val flashDraw: StageDraw
    private val netting: List<Item>

    init {
        // Order matters: marks on the floor, then what is solid, then what is seen through.
        routeDraws = motion.routes.map { frame.draw(isMark = true, StageBlend.OVER) }
        printDraw = frame.draw(isMark = true, StageBlend.OVER)
        ringDraw = frame.draw(isMark = true, StageBlend.OVER)
        fun solid(name: String, skinned: Boolean = false, shadow: Boolean = true) = kit.mesh(name)
            .filter { it.material.cutout == Cutout.NONE || it.material.cutout == Cutout.HAIR }
            .map { Item(it, StageBlend.SOLID, shadow, skinned, if (it.material.cutout == Cutout.HAIR) 1f else 0f).also(dressed::add) }

        fun sheer(name: String, kind: Float, skinned: Boolean = false, only: Cutout? = null) = kit.mesh(name)
            .filter { only == null || it.material.cutout == only }
            .map { Item(it, StageBlend.OVER, false, skinned, kind).also(dressed::add) }

        val body = listOf("body", "eyes", "shirt", "shorts", "socks", "shoes", "hair").flatMap { solid(it, skinned = true) }
        val gear = motion.gear.map { Thing(it.path, solid(it.mesh, shadow = it.mesh != "wall"), wall = it.mesh == "wall") }
        val racket = motion.racket?.let { Thing(it, solid("racket")) }
        shuttles = if (motion.flights.isEmpty() && motion.held.isEmpty()) emptyList() else List(SHUTTLES) { Thing(null, solid("shuttle")) }
        val net = if (motion.onCourt) solid("net") else emptyList()
        cordDraw = frame.draw(isMark = true, StageBlend.SOLID, castsShadow = true)
        netting = if (motion.onCourt) sheer("netting", 4f) else emptyList()
        val fringe = sheer("hair", 2f, skinned = true) + sheer("eyebrows", 2f, skinned = true) + sheer("eyelashes", 2f, skinned = true)
        val strings = motion.racket?.let { Thing(it, sheer("racket", 3f, only = Cutout.STRINGS)) }
        glowDraw = frame.draw(isMark = true, StageBlend.GLOW)
        flashDraw = frame.draw(isMark = true, StageBlend.GLOW)
        worn = body + fringe
        things = gear + listOfNotNull(racket, strings)
        frame.seal()
        dressed.forEach { it.dress() }
        for (item in net + netting) {
            item.put(ORIGIN, STILL)
            item.show(true)
        }
        kindOf(printDraw, 1f)
        kindOf(ringDraw, 2f)
        kindOf(glowDraw, 3f)
        kindOf(flashDraw, 2f)
        kindOf(cordDraw, 4f)
        routeDraws.forEach { kindOf(it, 0f) }
    }

    private fun kindOf(draw: StageDraw, kind: Float) {
        frame.uniforms[draw.slot * StageFrame.DRAW_FLOATS + 19] = kind
    }

    // ---- the racket head's whole path, so a trail can look back along it -----------------------------------
    private val sweet: FloatArray? = motion.racket?.let { racket ->
        val n = (seconds * TRAIL_RATE).toInt()
        FloatArray(n * 6).also { out ->
            for (i in 0 until n) {
                val t = i / TRAIL_RATE
                motion.pose(t, pose)
                racket.read(motion.frame(t), pose, place, turned)
                val s = i * 6
                Turn.add(turned, 0, 0f, 1f, 0f, out, s + 3)
                for (k in 0..2) out[s + k] = place[k] + out[s + 3 + k] * kit.sweetSpot
            }
        }
    }

    private val cordPoints = FloatArray(motion.cords.maxOfOrNull { it.count * 3 } ?: 0)
    private val shadows = CONTACTS.map { (name, _) -> kit.joint(name) }

    /**
     * Fills and returns the one frame this stage owns, for a picture of [width] by [height] pixels.
     * A [still] is framed on its own instant, larger than the moving picture can be.
     */
    fun compose(width: Int, height: Int, still: Boolean = false): StageFrame {
        motion.pose(time, pose)
        val now = motion.frame(time)
        frame.markCount = 0
        light(width.toFloat() / height, still)
        for (j in kit.parents.indices) Turn.rows(pose.turns, j * 4, pose.places, j * 3, kit.heads, j * 3, 1f, frame.bones, j * 12)
        contacts()
        worn.forEach { it.show(true) }
        for (thing in things) {
            thing.path!!.read(now, pose, place, turned)
            // Seen from behind, a wall would be all there is to see.
            val on = !(thing.wall && eye[1] > place[1] - 0.05f)
            for (item in thing.items) {
                item.put(place, turned)
                item.show(on)
            }
        }
        ground()
        cords(now)
        flight()
        return frame
    }

    private fun light(aspect: Float, still: Boolean) {
        if (still) look.fill(0f) else {
            subject(time, look)
            for (k in 0..2) look[k] = mix(look[k], WHOLE_COURT[k], fixed)
        }
        val s = frame.scene
        val h = hand
        val shift = if (motion.onCourt) Court.WIDTH_DOUBLES.toFloat() else 0f
        if (leftHanded) look[0] = (if (still) 0f else shift) - look[0]
        val a = turn * DEGREES * h
        val e = tilt * DEGREES
        val reach = tan(FIELD * DEGREES / 2f)
        val wide = reach * aspect
        val clear = 1f - coveredTop - coveredBottom
        val open = reach * clear
        val lift = coveredBottom - coveredTop
        way[0] = -sin(a) * cos(e); way[1] = cos(a) * cos(e); way[2] = -sin(e)
        lens.aim(ORIGIN, way)
        var far: Float
        if (still) {
            point.fill(0f)
            outline(time, pose, point, instant, 0)
            far = fit(instant, open, wide, if (motion.onCourt) 0.26f else 0.17f)
            for (k in 0..2) look[k] = centre[k]
            if (leftHanded) look[0] += shift
        } else {
            val court = if (fixed > 0f) fit(HALF_COURT, open, wide, 0.25f) else 0f
            for (k in 0..2) look[k] += centre[k] * fixed
            val body = max(away * if (motion.onCourt) 0.8f else FRAMING, fit(reaches, open, wide, 0.11f))
            for (k in 0..2) look[k] += centre[k] * (1f - fixed)
            far = mix(body, court, fixed) * pinch
        }
        eye[0] = look[0] + sin(a) * cos(e) * far
        eye[1] = look[1] - cos(a) * cos(e) * far
        eye[2] = max(0.12f, look[2] + sin(e) * far)
        lens.aim(eye, look)
        lens.perspective(eye, FIELD, aspect, 0.1f, 80f, s, 0)
        for (c in 0..3) s[c * 4 + 1] += lift * s[c * 4 + 3]
        for (k in 0..2) {
            s[13 * 4 + k] = lens.right[k] * wide
            s[14 * 4 + k] = lens.up[k] * reach
            s[15 * 4 + k] = lens.ahead[k] - lens.up[k] * reach * lift
            s[8 * 4 + k] = eye[k]
        }
        // The key lamp stands still in the hall, off the coach's shoulder.
        val lampTurn = (motion.view[0] - if (motion.onCourt) 98f else 58f) * DEGREES * h
        val rise = (if (motion.onCourt) 60f else 54f) * DEGREES
        way[0] = sin(lampTurn) * cos(rise); way[1] = -cos(lampTurn) * cos(rise); way[2] = sin(rise)
        write(s, 9, way, 3.3f)
        val fx = mix(look[0], pose.places[0].let { if (leftHanded) shift - it else it }, fixed)
        val fy = mix(look[1], pose.places[1], fixed)
        point[0] = fx; point[1] = fy; point[2] = 0.8f
        s[64] = fx; s[65] = fy; s[66] = mix(0.34f, 0.8f, fixed)
        for (k in 0..2) lampFrom[k] = point[k] + way[k] * 6f
        lamp.aim(lampFrom, point)
        lamp.parallel(lampFrom, 2.7f, 12f, s, 4 * 4)
        way[0] = look[0] - eye[0]; way[1] = look[1] - eye[1]; way[2] = 3.2f
        unit(way)
        write(s, 10, way, 1.5f)
        way[0] = eye[0] - look[0]; way[1] = eye[1] - look[1]; way[2] = eye[2] - look[2] + 2f
        unit(way)
        write(s, 11, way, 1.25f)
        s[48] = h; s[49] = if (leftHanded) shift else 0f; s[50] = if (motion.onCourt) 1f else 0f
        // Ribbons are built on the unreflected stage, so they need to know where the eye is there.
        seen[0] = if (leftHanded) shift - eye[0] else eye[0]
        seen[1] = eye[1]
        seen[2] = eye[2]
    }

    private fun write(s: FloatArray, row: Int, v: FloatArray, w: Float) {
        for (k in 0..2) s[row * 4 + k] = v[k]
        s[row * 4 + 3] = w
    }

    private fun contacts() {
        val s = frame.scene
        for ((i, joint) in shadows.withIndex()) {
            val (_, size) = CONTACTS[i]
            val o = (18 + i) * 4
            val clear = max(0f, pose.places[joint * 3 + 2] - size.y)
            s[o] = pose.places[joint * 3] * s[48] + s[49]
            s[o + 1] = pose.places[joint * 3 + 1]
            s[o + 2] = size.x + clear * 0.5f
            s[o + 3] = 0.62f * max(0f, 1f - clear / 0.24f).pow(2)
        }
    }

    // ---- the floor: footprints, and the way to the next stop -------------------------------------------------
    private fun mark(draw: StageDraw, build: () -> Unit) {
        draw.first = frame.markCount
        build()
        draw.count = frame.markCount - draw.first
    }

    private fun ground() {
        mark(printDraw) {
            for (p in motion.footprints) {
                val age = motion.wrap(time - p.time)
                if (age > 1.9f) continue
                val a = 0.62f * smooth(age / 0.08f) * (1f - smooth((age - 0.5f) / 1.4f))
                val yaw = p.yaw * DEGREES
                patch(p.x - sin(yaw) * 0.055f, p.y - cos(yaw) * 0.055f, yaw, 0.0575f, 0.145f, if (p.right) 1f else -1f, a)
            }
        }
        for ((i, route) in motion.routes.withIndex()) mark(routeDraws[i]) {
            val u = progress(route)
            val on = shown(u)
            if (on > 0.004f) ribbon(route, routeDraws[i], u, on)
        }
        mark(ringDraw) {
            for (route in motion.routes) {
                val u = progress(route)
                val a = shown(u) * 0.9f
                if (a < 0.004f) continue
                val r = 0.475f * (1f + if (u < 1f) 0.06f * sin(time * 9f) else 0f)
                val n = route.points.size
                patch(route.points[n - 2], route.points[n - 1], 0f, r, r, 1f, a)
            }
        }
    }

    private fun progress(route: Route): Float {
        val early = 0.12f
        val since = motion.wrap(time - route.start + early) - early
        return if (since > seconds - early - 0.01f) -1f else since / route.seconds
    }

    private fun shown(u: Float) = smooth((u + 0.10f) / 0.14f) * smooth((1.14f - u) / 0.14f)

    private fun patch(x: Float, y: Float, yaw: Float, halfWide: Float, halfLong: Float, flip: Float, a: Float) {
        val ax = sin(yaw); val ay = cos(yaw)
        for (c in QUAD) {
            val u = c.x; val v = c.y
            val px = x + ay * u * halfWide + ax * v * halfLong
            val py = y - ax * u * halfWide + ay * v * halfLong
            frame.vertex(px, py, 0.006f, u * flip, v, 0.76f, 0.99f, 0.38f, a)
        }
    }

    private fun ribbon(route: Route, draw: StageDraw, u: Float, on: Float) {
        val p = route.points
        val n = p.size / 2
        var length = 0f
        for (i in 1 until n) length += hypot(p[i * 2] - p[i * 2 - 2], p[i * 2 + 1] - p[i * 2 - 1])
        val o = draw.slot * StageFrame.DRAW_FLOATS + 12
        frame.uniforms[o] = smooth(u) * 1.02f - 0.02f
        frame.uniforms[o + 1] = length
        frame.uniforms[o + 2] = time * 1.6f
        fun corner(i: Int, s: Float) {
            val a = max(0, i - 1); val b = min(n - 1, i + 1)
            var dx = p[b * 2] - p[a * 2]; var dy = p[b * 2 + 1] - p[a * 2 + 1]
            val d = max(1e-5f, hypot(dx, dy))
            dx /= d; dy /= d
            frame.vertex(p[i * 2] - dy * s * 0.045f, p[i * 2 + 1] + dx * s * 0.045f, 0.006f, i / (n - 1f), s, 0.76f, 0.99f, 0.38f, on * 0.9f)
        }
        for (i in 0 until n - 1) {
            corner(i, -1f); corner(i, 1f); corner(i + 1, -1f)
            corner(i, 1f); corner(i + 1, 1f); corner(i + 1, -1f)
        }
    }

    // ---- bands, ropes, shuttles, trails ----------------------------------------------------------------------
    /** A strip that always shows its width to the eye. [spot] fills [point]; [width] and [tint] vary along it. */
    private inline fun strip(n: Int, r: Float, g: Float, b: Float, spot: (Int) -> Unit, width: (Int) -> Float, alpha: (Int) -> Float) {
        var ax = 0f; var ay = 0f; var az = 0f; var bx = 0f; var by = 0f; var bz = 0f; var a0 = 0f
        for (i in 0 until n) {
            // The direction of travel here: towards the next point, or on from the last one.
            spot(min(i + 1, n - 1))
            point.copyInto(along)
            spot(max(0, if (i == n - 1) i - 1 else i))
            for (k in 0..2) along[k] -= point[k]
            spot(i)
            for (k in 0..2) way[k] = seen[k] - point[k]
            cross(along, way, side)
            unit(side)
            val w = width(i)
            val x0 = point[0] + side[0] * w; val y0 = point[1] + side[1] * w; val z0 = point[2] + side[2] * w
            val x1 = point[0] - side[0] * w; val y1 = point[1] - side[1] * w; val z1 = point[2] - side[2] * w
            val a1 = alpha(i)
            if (i > 0) {
                val u0 = (i - 1f) / (n - 1f); val u1 = i / (n - 1f)
                frame.vertex(ax, ay, az, u0, 1f, r, g, b, a0); frame.vertex(bx, by, bz, u0, -1f, r, g, b, a0); frame.vertex(x0, y0, z0, u1, 1f, r, g, b, a1)
                frame.vertex(bx, by, bz, u0, -1f, r, g, b, a0); frame.vertex(x1, y1, z1, u1, -1f, r, g, b, a1); frame.vertex(x0, y0, z0, u1, 1f, r, g, b, a1)
            }
            ax = x0; ay = y0; az = z0; bx = x1; by = y1; bz = z1; a0 = a1
        }
    }

    /** The half of each band, rope or fold of cloth that faces the eye, round, so that two can lie across each other. */
    private fun cords(now: Float) = mark(cordDraw) {
        for (cord in motion.cords) {
            cord.read(now, cordPoints)
            for (i in 0 until cord.count) {
                val next = min(i + 1, cord.count - 1) * 3; val here = max(0, next - 3); val at = i * 3
                for (k in 0..2) {
                    along[k] = cordPoints[next + k] - cordPoints[here + k]
                    way[k] = seen[k] - cordPoints[at + k]
                }
                unit(along)
                cross(along, way, side)
                unit(side)
                cross(side, along, way)
                arc.copyInto(lastArc)
                for (j in 0..ARC) for (k in 0..2) arc[j * 3 + k] = cordPoints[at + k] + (side[k] * ARC_SIN[j] + way[k] * ARC_COS[j]) * cord.radii[i]
                if (i > 0) for (j in 0 until ARC) {
                    round(lastArc, j, cord); round(lastArc, j + 1, cord); round(arc, j, cord)
                    round(lastArc, j + 1, cord); round(arc, j + 1, cord); round(arc, j, cord)
                }
            }
        }
    }

    private fun round(ring: FloatArray, j: Int, cord: Cord) =
        frame.vertex(ring[j * 3], ring[j * 3 + 1], ring[j * 3 + 2], 0f, ARC_SIN[j], cord.rgb[0], cord.rgb[1], cord.rgb[2], 1f)

    private fun flight() {
        var used = 0
        fun shuttle(from: FloatArray) {
            if (used == shuttles.size) return
            Turn.about(0f, 1f, 0f, time * 16f, spin, 0)
            Turn.times(from, 0, spin, 0, turned, 0)
            for (item in shuttles[used].items) {
                item.put(place, turned, SHUTTLE_SCALE)
                item.show(true)
            }
            used++
        }
        val now = motion.wrap(time)
        mark(glowDraw) {
            for (f in motion.flights) {
                val age = motion.wrap(now - f.start)
                if (age >= f.seconds) continue
                val span = min(age, 0.30f)
                if (span > 0.004f) strip(
                    TRAIL_POINTS, 1f, 0.95f, 0.77f,
                    spot = { i -> f.read(age - span * (1f - i / (TRAIL_POINTS - 1f)), point, place) },
                    width = { i -> 0.006f + 0.016f * i / (TRAIL_POINTS - 1f) },
                    alpha = { i -> (i / (TRAIL_POINTS - 1f)).pow(2) * 0.75f * smooth(span / 0.05f) },
                )
                f.read(age, place, way)
                Turn.between(0f, -1f, 0f, way[0], way[1], way[2], before, 0)
                if (f.struck && age < TUMBLE) tumble(f, age)
                f.read(age, place, way)
                shuttle(before)
            }
            swoosh(now)
        }
        for (h in motion.held) if (now >= h.from && now <= h.to) {
            val f = (now - h.from) * HELD_RATE
            h.places.read(f, place, 0)
            h.ways.read(f, way, 0)
            unit(way)
            Turn.between(0f, -1f, 0f, way[0], way[1], way[2], before, 0)
            shuttle(before)
        }
        for (i in used until shuttles.size) shuttles[i].items.forEach { it.show(false) }
        flash(now)
    }

    /** Off the strings a shuttle is still cork-first towards them; it flips over in a few hundredths of a second. */
    private fun tumble(f: Flight, age: Float) {
        val came = motion.flights.firstOrNull { abs(motion.wrap(it.start + it.seconds - f.start + 0.02f) - 0.02f) < 0.02f && it !== f } ?: return
        came.read(came.seconds, place, way)
        Turn.between(0f, -1f, 0f, way[0], way[1], way[2], spin, 0)
        Turn.slerp(spin, 0, before, 0, smooth(age / TUMBLE), before, 0)
    }

    private fun trail(t: Float, o: Int, out: FloatArray) {
        val s = sweet ?: return
        val n = s.size / 6
        val f = motion.wrap(t) * TRAIL_RATE
        val i = f.toInt() % n
        val j = (i + 1) % n
        for (k in 0..2) out[k] = mix(s[i * 6 + o + k], s[j * 6 + o + k], f - f.toInt())
    }

    private fun swoosh(now: Float) {
        if (sweet == null) return
        trail(now, 0, point)
        trail(now - 0.012f, 0, along)
        for (k in 0..2) along[k] -= point[k]
        val glow = smooth((sqrt(dot(along, along)) / 0.012f - 9f) / 16f)
        if (glow < 0.01f) return
        fun corner(i: Int, edge: Float) {
            val u = i / (SWOOSH_POINTS - 1f)
            val t = now - 0.10f * (1f - u)
            trail(t, 0, point)
            trail(t, 3, along)
            val reach = if (edge > 0f) 0.125f else -0.10f
            frame.vertex(
                point[0] + along[0] * reach, point[1] + along[1] * reach, point[2] + along[2] * reach,
                u, 0f, 0.714f, 1f, 0.353f, u.pow(1.8f) * 0.62f * glow,
            )
        }
        for (i in 0 until SWOOSH_POINTS - 1) {
            corner(i, 1f); corner(i, -1f); corner(i + 1, 1f)
            corner(i, -1f); corner(i + 1, -1f); corner(i + 1, 1f)
        }
    }

    private fun flash(now: Float) = mark(flashDraw) {
        for (f in motion.flights) {
            if (!f.struck) continue
            val u = motion.wrap(now - f.start) / 0.16f
            if (u >= 1f) continue
            f.read(0f, point, way)
            val r = 0.08f + 0.31f * (1f - (1f - u).pow(3))
            val h = hand
            for (c in QUAD) {
                val x = c.x * r; val y = c.y * r
                frame.vertex(
                    point[0] + (lens.right[0] * x + lens.up[0] * y) * h, point[1] + lens.right[1] * x + lens.up[1] * y, point[2] + lens.right[2] * x + lens.up[2] * y,
                    c.x, c.y, 1f, 0.945f, 0.71f, (1f - u).pow(1.5f),
                )
            }
        }
    }

    private class Corner(val x: Float, val y: Float)

    private companion object {
        const val FIELD = 32f

        /** Room for benches, posts and walls, which the fit to the athlete does not know about. */
        const val FRAMING = 1.1f
        const val FIT_SAMPLES = 160
        const val SHUTTLES = 3
        const val SHUTTLE_SCALE = 1.25f
        const val TUMBLE = 0.045f
        const val TRAIL_RATE = 120f
        const val HELD_RATE = 120f
        const val TRAIL_POINTS = 24
        const val SWOOSH_POINTS = 24

        /** Strips across the visible half of a cord. */
        const val ARC = 6
        val ARC_SIN = FloatArray(ARC + 1) { sin((it.toFloat() / ARC - 0.5f) * PI.toFloat()) }
        val ARC_COS = FloatArray(ARC + 1) { cos((it.toFloat() / ARC - 0.5f) * PI.toFloat()) }
        val WHOLE_COURT = floatArrayOf(3.05f, -3.45f, 0.4f)

        /** The player's half and the net, around [WHOLE_COURT]. */
        val HALF_COURT = floatArrayOf(-3.05f, -3.25f, -0.4f, 3.05f, -3.25f, -0.4f, -3.05f, 3.45f, 1.15f, 3.05f, 3.45f, 1.15f)
        val HANDS = listOf("LeftHandMiddle3", "RightHandMiddle3", "LeftHand", "RightHand", "LeftForeArm", "RightForeArm")
        val FEET = listOf("LeftToeBase", "RightToeBase", "LeftFoot", "RightFoot", "LeftLeg", "RightLeg", "Hips")
        val ORIGIN = floatArrayOf(0f, 0f, 0f)
        val STILL = floatArrayOf(1f, 0f, 0f, 0f)
        val QUAD = listOf(Corner(-1f, -1f), Corner(1f, -1f), Corner(1f, 1f), Corner(-1f, -1f), Corner(1f, 1f), Corner(-1f, 1f))

        /** Joints that can come near the floor: how wide a mark they leave, and how high they sit when touching it. */
        val CONTACTS = listOf(
            "LeftToeBase" to Corner(0.15f, 0.03f), "RightToeBase" to Corner(0.15f, 0.03f),
            "LeftFoot" to Corner(0.13f, 0.09f), "RightFoot" to Corner(0.13f, 0.09f),
            "LeftLeg" to Corner(0.14f, 0.06f), "RightLeg" to Corner(0.14f, 0.06f),
            "LeftHand" to Corner(0.12f, 0.045f), "RightHand" to Corner(0.12f, 0.045f),
            "LeftForeArm" to Corner(0.12f, 0.05f), "RightForeArm" to Corner(0.12f, 0.05f),
            "Hips" to Corner(0.30f, 0.13f), "Spine1" to Corner(0.28f, 0.12f),
            "Spine2" to Corner(0.28f, 0.13f), "Head" to Corner(0.17f, 0.08f),
        )

        fun hypot(x: Float, y: Float) = sqrt(x * x + y * y)
    }
}
