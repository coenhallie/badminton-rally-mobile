package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.Matrix3x3
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.apply
import com.badmintontracker.analysis.geometry.courtFitAt
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Which side of the BODY a measurement belongs to - a left elbow against a
 * right one.
 *
 * Not `com.badmintontracker.shared.scoring.Side`, which is HOME and AWAY, and
 * named apart from it deliberately: both modules are exported into one
 * Objective-C framework for iOS, where two enums called `Side` collide and
 * Kotlin renames one of them to `Side_` - silently, and on whichever of the
 * two the compiler reaches second.
 */
enum class BodySide { LEFT, RIGHT }

/**
 * What one frame of the player's joints measures, or does not.
 *
 * Every field is nullable and null means "not measurable in this frame": a
 * joint under the confidence threshold, no court homography, ankles that do
 * not project. A number is never estimated from a joint the model was unsure
 * of, because a coach reading "174°" cannot tell a guess from a measurement.
 *
 * The court-plane fields are in metres, with the ankles read as if they were
 * on the floor. Each foot therefore lies further from the camera than in the
 * heatmap, which allows for the ankle's height
 * ([NearPlayerSelector.shoesOf]): from a camera 1.8 m up the stance reads 5%
 * long and a position at the far baseline is 0.9 m off. The angles are
 * image-plane angles: the true angle projected onto the camera, exact when
 * the joint's plane faces the camera and increasingly wrong as it turns
 * edge-on. See the 2026-09-07 research, §3 and §4.
 */
data class PoseMetrics(
    /** Distance between the two ankles on the court, metres. */
    val stanceM: Double?,
    /**
     * Ankle midpoint's distance behind the player's own service line in metres.
     * Null if the physical end is unknown or the midpoint is on the wrong half.
     */
    val behindServiceLineM: Double?,
    /**
     * Ankle midpoint's signed distance from the centre line, metres, positive
     * to the frame's right.
     *
     * No tile shows this yet. It is kept because the 2026-09-07 research lists
     * it among the tier A court-plane measurements, so it is the next tile to
     * add, and because callers reading [PoseMetrics] directly can use it now.
     */
    val fromCentreLineM: Double?,
    /** Angle at the elbow between shoulder and wrist; 180 is a straight arm. */
    val elbowLeftDeg: Double?,
    val elbowRightDeg: Double?,
    /** Angle at the shoulder between elbow and hip; 0 is an arm hanging along the torso. */
    val armLeftDeg: Double?,
    val armRightDeg: Double?,
    /** Angle at the knee between hip and ankle; 180 is a straight leg. */
    val kneeLeftDeg: Double?,
    val kneeRightDeg: Double?,
    /** Hip midpoint to shoulder midpoint, degrees from vertical, positive toward the frame's right. */
    val trunkLeanDeg: Double?,
    /**
     * The shoulder line's tilt from the image horizontal, degrees, positive
     * when the end nearer the frame's right is higher. Between -90 and 90 so
     * it reads the same whichever way the player faces: the joints are the
     * player's anatomical left and right, and a figure facing the camera
     * would otherwise come out near 180.
     */
    val shoulderTiltDeg: Double?,
    /** The hip line's tilt, on the same terms as [shoulderTiltDeg]. */
    val hipTiltDeg: Double?,
) {
    companion object {
        val NONE = PoseMetrics(null, null, null, null, null, null, null, null, null, null, null, null)
    }
}

/**
 * The measurements a coach can pick, one per tile.
 *
 * [range] is the graph's fixed vertical extent, fixed so a curve keeps its
 * shape from frame to frame instead of rescaling under the eye. [angleJoints]
 * is (a, vertex, c) for the overlay's arc, null for the kinds with no arc.
 */
enum class MetricKind(
    val side: BodySide?,
    val range: ClosedFloatingPointRange<Double>,
    val angleJoints: Triple<Int, Int, Int>?,
) {
    STANCE(null, 0.0..2.0, null),
    BEHIND_LINE(null, -1.0..6.0, null),
    ELBOW_LEFT(BodySide.LEFT, 0.0..180.0, Triple(Coco.LEFT_SHOULDER, Coco.LEFT_ELBOW, Coco.LEFT_WRIST)),
    ELBOW_RIGHT(BodySide.RIGHT, 0.0..180.0, Triple(Coco.RIGHT_SHOULDER, Coco.RIGHT_ELBOW, Coco.RIGHT_WRIST)),
    ARM_LEFT(BodySide.LEFT, 0.0..180.0, Triple(Coco.LEFT_ELBOW, Coco.LEFT_SHOULDER, Coco.LEFT_HIP)),
    ARM_RIGHT(BodySide.RIGHT, 0.0..180.0, Triple(Coco.RIGHT_ELBOW, Coco.RIGHT_SHOULDER, Coco.RIGHT_HIP)),
    KNEE_LEFT(BodySide.LEFT, 0.0..180.0, Triple(Coco.LEFT_HIP, Coco.LEFT_KNEE, Coco.LEFT_ANKLE)),
    KNEE_RIGHT(BodySide.RIGHT, 0.0..180.0, Triple(Coco.RIGHT_HIP, Coco.RIGHT_KNEE, Coco.RIGHT_ANKLE)),
    LEAN(null, -45.0..45.0, null),
    SHOULDERS(null, -45.0..45.0, null),
    HIPS(null, -45.0..45.0, null),
    ;

    /** (left, right) joints of a tilt line, for the overlay; null for the kinds without one. */
    val lineJoints: Pair<Int, Int>?
        get() = when (this) {
            SHOULDERS -> Coco.LEFT_SHOULDER to Coco.RIGHT_SHOULDER
            HIPS -> Coco.LEFT_HIP to Coco.RIGHT_HIP
            else -> null
        }

    /**
     * [range]'s bounds as plain numbers.
     *
     * `ClosedFloatingPointRange` crosses into Objective-C as a protocol whose
     * `start` and `endInclusive` are untyped `id`, so every Swift read of a
     * bound would be an `NSNumber` cast. Two derived accessors keep the range
     * itself the one source of both platforms' numbers.
     */
    val rangeStart: Double get() = range.start
    val rangeEnd: Double get() = range.endInclusive

    /** Angles, including the lean; the rest are metres. */
    val isAngle: Boolean get() = this != STANCE && this != BEHIND_LINE

    /** Whether this kind needs the court homography. */
    val needsCourt: Boolean get() = this == STANCE || this == BEHIND_LINE

    fun of(m: PoseMetrics): Double? = when (this) {
        STANCE -> m.stanceM
        BEHIND_LINE -> m.behindServiceLineM
        ELBOW_LEFT -> m.elbowLeftDeg
        ELBOW_RIGHT -> m.elbowRightDeg
        ARM_LEFT -> m.armLeftDeg
        ARM_RIGHT -> m.armRightDeg
        KNEE_LEFT -> m.kneeLeftDeg
        KNEE_RIGHT -> m.kneeRightDeg
        LEAN -> m.trunkLeanDeg
        SHOULDERS -> m.shoulderTiltDeg
        HIPS -> m.hipTiltDeg
    }
}

/**
 * The tilt of the line from [left] to [right] against the image horizontal,
 * degrees in (-90, 90], positive when the end nearer the frame's right sits
 * higher in the image; null when the two points coincide.
 *
 * Reduced to a line's tilt rather than a vector's direction on purpose. The
 * joints are the player's own left and right, so the vector points to the
 * frame's left whenever the player faces the camera, and its direction would
 * flip by 180 degrees for the same visible tilt.
 */
fun lineTiltDeg(left: Point, right: Point): Double? {
    if (!left.x.isFinite() || !left.y.isFinite() || !right.x.isFinite() || !right.y.isFinite()) return null
    val dx = right.x - left.x
    // Image y grows downward, so "right end higher" is left.y - right.y.
    val dy = left.y - right.y
    if (!dx.isFinite() || !dy.isFinite() || (dx == 0.0 && dy == 0.0)) return null
    var deg = atan2(dy, dx) * 180.0 / PI
    if (!deg.isFinite()) return null
    while (deg > 90.0) deg -= 180.0
    while (deg <= -90.0) deg += 180.0
    return deg
}

/** The image-plane angle at [vertex] between [a] and [c], degrees in 0..180; null when a limb has no length. */
fun jointAngleDeg(a: Point, vertex: Point, c: Point): Double? {
    if (!a.x.isFinite() || !a.y.isFinite() || !vertex.x.isFinite() || !vertex.y.isFinite() ||
        !c.x.isFinite() || !c.y.isFinite()) return null
    val ux = a.x - vertex.x
    val uy = a.y - vertex.y
    val vx = c.x - vertex.x
    val vy = c.y - vertex.y
    val lu = hypot(ux, uy)
    val lv = hypot(vx, vy)
    if (!lu.isFinite() || !lv.isFinite() || lu == 0.0 || lv == 0.0) return null
    val cos = (ux * vx + uy * vy) / (lu * lv)
    if (!cos.isFinite()) return null
    return acos(cos.coerceIn(-1.0, 1.0)) * 180.0 / PI
}

/**
 * The court fit to measure [pose] with: [h], the marking frame's fit, carried
 * through the camera [pose] was taken with (`h · camera⁻¹`), or [h] itself
 * when the pose has no camera. Null when there is no court, or when the
 * camera cannot be inverted and so has no way back to the marking frame.
 *
 * One function both Skeleton panels call, so neither platform composes
 * matrices itself (design §5.3). [h] is the residual-gated fit: whether the
 * marks fit is a property of the marking frame, and the camera does not
 * change it.
 */
fun poseCourtFit(h: Matrix3x3?, pose: PlayerPose): Matrix3x3? = h?.let { courtFitAt(it, pose.camera) }

/**
 * Measures one frame. [homography] is the resolved court fit
 * (`CourtKeypoints.homography()`), or null when the court is not known, in
 * which case only the angles are produced.
 */
fun poseMetrics(
    keypoints: List<Point>,
    confidence: List<Float>,
    homography: Matrix3x3?,
    minConfidence: Float = NearPlayerSelector.MIN_KEYPOINT_CONFIDENCE,
    side: CourtSide? = null,
): PoseMetrics {
    if (keypoints.size < Coco.COUNT || confidence.size < Coco.COUNT) return PoseMetrics.NONE
    fun ok(vararg idx: Int) = idx.all { confidence[it] >= minConfidence }
    fun angle(a: Int, vertex: Int, c: Int): Double? =
        if (ok(a, vertex, c)) jointAngleDeg(keypoints[a], keypoints[vertex], keypoints[c]) else null

    var stance: Double? = null
    var behind: Double? = null
    var fromCentre: Double? = null
    if (homography != null && ok(Coco.LEFT_ANKLE, Coco.RIGHT_ANKLE)) {
        val l = keypoints[Coco.LEFT_ANKLE].let { homography.apply(it.x, it.y) }
        val r = keypoints[Coco.RIGHT_ANKLE].let { homography.apply(it.x, it.y) }
        if (l != null && r != null) {
            stance = hypot(l.x - r.x, l.y - r.y)
            val midX = (l.x + r.x) / 2.0
            val midY = (l.y + r.y) / 2.0
            val physicalEnd = when {
                midY > Court.LENGTH / 2.0 -> CourtSide.NEAR
                midY < Court.LENGTH / 2.0 -> CourtSide.FAR
                else -> null
            }
            if (side != null && side == physicalEnd) {
                behind = behindServiceLine(Point(midX, midY), side)
                fromCentre = midX - Court.WIDTH_DOUBLES / 2.0
            }
        }
    }

    var lean: Double? = null
    if (ok(Coco.LEFT_SHOULDER, Coco.RIGHT_SHOULDER, Coco.LEFT_HIP, Coco.RIGHT_HIP)) {
        val ls = keypoints[Coco.LEFT_SHOULDER]
        val rs = keypoints[Coco.RIGHT_SHOULDER]
        val lh = keypoints[Coco.LEFT_HIP]
        val rh = keypoints[Coco.RIGHT_HIP]
        if (ls.x.isFinite() && ls.y.isFinite() && rs.x.isFinite() && rs.y.isFinite() &&
            lh.x.isFinite() && lh.y.isFinite() && rh.x.isFinite() && rh.y.isFinite()) {
            val sx = (ls.x + rs.x) / 2.0
            val sy = (ls.y + rs.y) / 2.0
            val hx = (lh.x + rh.x) / 2.0
            val hy = (lh.y + rh.y) / 2.0
            // Image y grows downward, so "up" is hy - sy.
            if (sx.isFinite() && sy.isFinite() && hx.isFinite() && hy.isFinite() && (sx != hx || sy != hy)) {
                lean = (atan2(sx - hx, hy - sy) * 180.0 / PI).takeIf { it.isFinite() }
            }
        }
    }

    fun tilt(left: Int, right: Int): Double? =
        if (ok(left, right)) lineTiltDeg(keypoints[left], keypoints[right]) else null

    return PoseMetrics(
        stanceM = stance,
        behindServiceLineM = behind,
        fromCentreLineM = fromCentre,
        elbowLeftDeg = angle(Coco.LEFT_SHOULDER, Coco.LEFT_ELBOW, Coco.LEFT_WRIST),
        elbowRightDeg = angle(Coco.RIGHT_SHOULDER, Coco.RIGHT_ELBOW, Coco.RIGHT_WRIST),
        armLeftDeg = angle(Coco.LEFT_ELBOW, Coco.LEFT_SHOULDER, Coco.LEFT_HIP),
        armRightDeg = angle(Coco.RIGHT_ELBOW, Coco.RIGHT_SHOULDER, Coco.RIGHT_HIP),
        kneeLeftDeg = angle(Coco.LEFT_HIP, Coco.LEFT_KNEE, Coco.LEFT_ANKLE),
        kneeRightDeg = angle(Coco.RIGHT_HIP, Coco.RIGHT_KNEE, Coco.RIGHT_ANKLE),
        trunkLeanDeg = lean,
        shoulderTiltDeg = tilt(Coco.LEFT_SHOULDER, Coco.RIGHT_SHOULDER),
        hipTiltDeg = tilt(Coco.LEFT_HIP, Coco.RIGHT_HIP),
    )
}
