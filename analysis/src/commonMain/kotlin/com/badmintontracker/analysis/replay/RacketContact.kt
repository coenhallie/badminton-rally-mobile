package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.apply
import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.player.Coco
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.raw.RawInference
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.hypot

@Serializable
enum class ContactArm { LEFT, RIGHT }

@Serializable
enum class ContactReach { LEFT, RIGHT, OVERHEAD, UNCLEAR }

/** Arm labels describe the observed pose. Only the coach or a player profile knows the racket hand. */
@Serializable
data class RacketContact(
    val time: Double,
    val point: ReplayPoint,
    val arm: ContactArm?,
    val reach: ContactReach,
    // Raised on the playing side across poses. Still needs an independently supplied racket hand.
    val openOverhead: Boolean = false,
) {
    val near: Boolean get() = point.z > 0
    val zone: String? get() = zoneOf(point)
}

/** An endpoint is only a candidate. Check the raw video observations even when two fits meet. */
internal fun RawInference.racketContacts(
    view: ReplayCamera, players: List<PlayerSelection>, flights: List<Flight>, rally: ReplayRally,
): List<RacketContact> {
    if (players.isEmpty() || flights.isEmpty()) return emptyList()
    val endpoints = mutableMapOf<Double, MutableList<ReplayPoint>>()
    val start = flights.lastFlightIndex(rally.start).coerceAtLeast(0)
    for (i in start..flights.lastFlightIndex(rally.end)) {
        val flight = flights[i]
        if (flight.pixelError > 7 * view.scale) continue
        for (p in listOf(flight.path.first(), flight.path.last())) {
            if (p.time in rally.start..rally.end) endpoints.getOrPut(p.time) { mutableListOf() }.add(p.point)
        }
    }
    return endpoints.mapNotNull { (t, points) ->
        val p = points.first()
        if (points.any { it.distance(p) > .45 || it.z * p.z <= 0 }) return@mapNotNull null
        val hit = p.mix(points.last(), .5)
        if (hit.y !in .3..3.4 || abs(hit.z) !in .35..7.7 || abs(hit.x) > 3.65) return@mapNotNull null
        val side = if (hit.z > 0) CourtSide.NEAR else CourtSide.FAR
        val player = players.singleOrNull { it.side == side } ?: return@mapNotNull null
        val i = frames.binarySearch { it.timestamp.compareTo(t) }
        val pixel = pixel(i)?.let { stabilized(it, t) } ?: return@mapNotNull null
        val fit = view.project(hit) ?: return@mapNotNull null
        // A fixed pixel threshold alone is too permissive for a distant player.
        val measured = view.atDepth(pixel, hit.z) ?: return@mapNotNull null
        if (measured.distance(hit) > .18 || hypot(fit.x - pixel.x, fit.y - pixel.y) > 24 * view.scale) return@mapNotNull null
        val turn = shuttleTurn(i, pixel, view.scale) ?: return@mapNotNull null
        val arms = observeArms(view, player, i, pixel, hit, joinedTurn = points.size == 2 && turn)
        if (arms.isEmpty()) return@mapNotNull null
        // A smash toward the camera may barely turn in the image. Only allow
        // that exception at a joined, high contact with a raised wrist.
        if (!turn && !(points.size == 2 && hit.y >= 1.9 && arms.any { it.high })) return@mapNotNull null
        // A neighbouring frame can corroborate the striking arm. Do not let
        // the other wrist in a different frame displace one measured at contact.
        val observed = arms.filter { it.atContact }.ifEmpty { arms }
        val best = observed.minBy { it.distance }
        val distinct = observed.all { it.arm == best.arm || it.distance - best.distance >= .14 }
        val reach = when {
            best.high -> ContactReach.OVERHEAD
            distinct -> best.reach
            else -> ContactReach.UNCLEAR
        }
        RacketContact(t, hit, best.arm.takeIf { distinct }, reach, distinct && best.openOverhead)
    }
}

/** Null means incomplete or implausible evidence. Compare motion over elapsed
 * time on each side, tolerating short occlusions but never an isolated flash. */
internal fun RawInference.shuttleTurn(i: Int, at: Point, scale: Double): Boolean? {
    fun velocity(step: Int): Point? {
        val t = frames[i].timestamp
        var previous = at
        var last = t
        var count = 0
        var j = i + step
        while (j in frames.indices) {
            val time = frames[j].timestamp
            val dt = time - t
            if (abs(dt) > .16 || abs(time - last) > .105) break
            val source = pixel(j)
            if (source != null) {
                val p = stabilized(source, time) ?: return null
                if (hypot(p.x - previous.x, p.y - previous.y) > 3000 * scale * abs(time - last)) return null
                count++
                if (count >= 2 && abs(dt) >= .055) {
                    val v = Point((p.x - at.x) / (dt * scale), (p.y - at.y) / (dt * scale))
                    return v.takeIf { hypot(it.x, it.y) >= 90 }
                }
                previous = p
                last = time
            }
            j += step
        }
        return null
    }
    val a = velocity(-1) ?: return null
    val b = velocity(1) ?: return null
    val cosine = (a.x * b.x + a.y * b.y) / (hypot(a.x, a.y) * hypot(b.x, b.y))
    val change = hypot(a.x - b.x, a.y - b.y)
    if (change < 150) return null
    return cosine < .65 && change >= 300
}

private data class ArmSample(
    val arm: ContactArm, val distance: Double, val reach: ContactReach, val high: Boolean, val atContact: Boolean,
    val openOverhead: Boolean,
)

/** Compare wrist, shoulders and shuttle on the same camera ray depth as the
 * player's feet. These are projected distances, never a recovered racket pose. */
private fun RawInference.observeArms(
    view: ReplayCamera, player: PlayerSelection, i: Int, pixel: Point, hit: ReplayPoint, joinedTurn: Boolean,
): List<ArmSample> {
    val index = player.track.samples.binarySearch { it.frame.compareTo(frames[i].frame) }
    val foot = player.track.samples.getOrNull(index)?.courtPosition ?: return emptyList()
    val z = foot.y - Court.LENGTH / 2
    if (hit.z * z <= 0 || hypot(foot.x - Court.WIDTH_DOUBLES / 2 - hit.x, z - hit.z) > 1.85) return emptyList()
    val shuttle = view.atDepth(pixel, z) ?: return emptyList()
    val facing = if (hit.z > 0) 1 else -1
    fun sample(j: Int, arm: ContactArm): ArmSample? {
        val pose = player.poses.getOrNull(j) ?: return null
        val f = frames.getOrNull(pose.frame - frames.first().frame) ?: return null
        if (abs(f.timestamp - frames[i].timestamp) > .055 || abs(pose.timestamp - f.timestamp) > .001 ||
            pose.frame != player.track.samples.getOrNull(j)?.frame) return null
        val back = camera?.at(f.timestamp)?.let(::invert3x3)
        if (camera != null && back == null) return null
        fun joint(k: Int): ReplayPoint? {
            if ((pose.confidence.getOrNull(k) ?: 0f) !in .6f..1f) return null
            val p = pose.keypoints.getOrNull(k) ?: return null
            if (p.x !in 0.0..<header.videoWidth.toDouble() || p.y !in 0.0..<header.videoHeight.toDouble()) return null
            val stable = if (back == null) p else back.apply(p.x, p.y) ?: return null
            return view.atDepth(stable, z)
        }
        val right = arm == ContactArm.RIGHT
        val wrist = joint(if (right) Coco.RIGHT_WRIST else Coco.LEFT_WRIST) ?: return null
        val gap = wrist.distance(shuttle)
        if (gap !in .09.. .9) return null
        val leftShoulder = joint(Coco.LEFT_SHOULDER) ?: return null
        val rightShoulder = joint(Coco.RIGHT_SHOULDER) ?: return null
        val shoulders = leftShoulder.mix(rightShoulder, .5)
        val high = shuttle.y - shoulders.y > .55 && wrist.y - shoulders.y > .25
        fun openOverhead(): Boolean {
            if (!high || (rightShoulder.x - leftShoulder.x) * facing < .12) return false
            val elbow = joint(if (right) Coco.RIGHT_ELBOW else Coco.LEFT_ELBOW) ?: return false
            val free = joint(if (right) Coco.LEFT_WRIST else Coco.RIGHT_WRIST) ?: return false
            val side = if (right) facing else -facing
            // A raised elbow outside the torso plus an extending forearm.
            // Allow a slightly inward racket angle but never a crossed wrist.
            return elbow.y > shoulders.y + .12 && wrist.y > elbow.y + .10 && shuttle.y > wrist.y + .10 &&
                (elbow.x - shoulders.x) * side > .10 && (wrist.x - shoulders.x) * side > .03 &&
                (shuttle.x - shoulders.x) * side > -.35 && free.y < wrist.y - .30
        }
        fun lateral(): ContactReach {
            if (shuttle.y - shoulders.y > .48) return ContactReach.UNCLEAR
            val elbow = joint(if (right) Coco.RIGHT_ELBOW else Coco.LEFT_ELBOW) ?: return ContactReach.UNCLEAR
            val left = joint(Coco.LEFT_HIP) ?: return ContactReach.UNCLEAR
            val other = joint(Coco.RIGHT_HIP) ?: return ContactReach.UNCLEAR
            val hips = (left.x + other.x) / 2
            val sign = if (shuttle.x > shoulders.x) 1 else -1
            if ((shuttle.x - shoulders.x) * sign < .42 || (shuttle.x - hips) * sign < .4 ||
                (wrist.x - shoulders.x) * sign < .15 || (wrist.x - elbow.x) * sign < .03 ||
                (shuttle.x - wrist.x) * sign < .1) return ContactReach.UNCLEAR
            return if (sign * facing > 0) ContactReach.RIGHT else ContactReach.LEFT
        }
        return ArmSample(arm, gap, lateral(), high, j == index, openOverhead())
    }
    return ContactArm.entries.mapNotNull { arm ->
        val middle = sample(index, arm)
        val before = sample(index - 1, arm)
        val after = sample(index + 1, arm)
        val samples = listOfNotNull(before, middle, after)
        // Two agreeing fits plus an observed turn can support the time of
        // a hit with one measured wrist. Stroke evidence still needs two poses.
        if (samples.size < 2 && !(joinedTurn && middle != null)) return@mapNotNull null
        val closest = middle ?: samples.minBy { it.distance }
        // Require agreement across poses. Two flanking measurements may
        // support a turn during brief wrist occlusion, never a lone wrist.
        if (middle == null && abs(samples.first().distance - samples.last().distance) > .20) return@mapNotNull null
        val consistent = samples.count { it.reach == closest.reach } >= 2
        closest.copy(reach = if (consistent) closest.reach else ContactReach.UNCLEAR,
            high = samples.count { it.high } >= 2,
            openOverhead = middle?.openOverhead == true && samples.count { it.openOverhead } >= 2)
    }
}

/** Use the two foot depths as competing hypotheses. Neither one is a shuttle depth estimate. */
internal fun RawInference.reachingSide(
    view: ReplayCamera, players: List<PlayerSelection>, i: Int, pixel: Point,
): CourtSide? {
    var result: CourtSide? = null
    for (player in players) {
        val samples = player.track.samples
        val j = samples.binarySearch { it.frame.compareTo(frames[i].frame) }
        val foot = samples.getOrNull(j)?.courtPosition ?: return null
        val z = foot.y - Court.LENGTH / 2
        if (abs(z) < .35 || (z > 0) != (player.side == CourtSide.NEAR)) return null
        val p = view.atDepth(pixel, z) ?: return null
        if (p.y !in .3..3.4 || abs(p.x) > 3.65 || abs(p.x - (foot.x - Court.WIDTH_DOUBLES / 2)) > 1.75) continue
        // Even a missed wrist on the other side could hide a real contact.
        // Require a single plausible player before trusting the arm evidence.
        if (result != null) return null
        val arms = observeArms(view, player, i, pixel, p, joinedTurn = false)
        if (arms.none { it.atContact && (p.y < 2.0 || it.high) }) return null
        result = player.side
    }
    return result
}
