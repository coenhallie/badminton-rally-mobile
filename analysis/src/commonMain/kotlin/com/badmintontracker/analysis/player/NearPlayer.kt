package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.CourtKeypoints
import com.badmintontracker.analysis.geometry.Matrix3x3
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.apply
import com.badmintontracker.analysis.geometry.homography
import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.geometry.maxResidualM
import com.badmintontracker.analysis.geometry.metresPerPixelAt
import com.badmintontracker.analysis.geometry.trackingCourt
import com.badmintontracker.analysis.geometry.validNetLine
import com.badmintontracker.analysis.replay.ANKLE_HEIGHT_M
import com.badmintontracker.analysis.replay.ReplayCamera
import kotlin.math.sqrt

/** COCO-17 indices, the layout every YOLO pose model emits. */
object Coco {
    const val NOSE = 0
    const val LEFT_SHOULDER = 5
    const val RIGHT_SHOULDER = 6
    const val LEFT_ELBOW = 7
    const val RIGHT_ELBOW = 8
    const val LEFT_WRIST = 9
    const val RIGHT_WRIST = 10
    const val LEFT_HIP = 11
    const val RIGHT_HIP = 12
    const val LEFT_KNEE = 13
    const val RIGHT_KNEE = 14
    const val LEFT_ANKLE = 15
    const val RIGHT_ANKLE = 16
    const val COUNT = 17
}

/** One detected person in one frame, in video pixels. */
data class PosePerson(
    val boxConfidence: Float,
    val keypoints: List<Point>,
    val keypointConfidence: List<Float>,
)

data class PoseFrame(val frame: Int, val people: List<PosePerson>)

/**
 * One accepted position, in court metres.
 *
 * The spot on the floor under the ankle midpoint. There used to be a hip
 * fallback here, flagged so quality reporting could see how much of a track
 * stood on it; it was measured on 2026-09-07 and removed. See
 * [NearPlayerSelector.ankleMidpoint] and [NearPlayerSelector.shoesOf].
 */
data class PlayerSample(
    val frame: Int,
    val courtPosition: Point,
)

/**
 * Why a frame produced no sample, kept so a thin track can be explained.
 *
 * Ordered by how far through the gates a person got, because [NearPlayerSelector]
 * reports the furthest gate reached. [BAD_COURT] is outside that order: it is
 * about the marks, not about any person, and applies to every frame at once.
 * [CAMERA_LOST] is outside it too, and last, so every existing ordinal stays
 * where it was.
 */
enum class RejectionReason {
    NO_PEOPLE,
    NO_GROUND_POINT,
    WRONG_SIDE,
    OFF_COURT,

    /**
     * On the court, but at a pixel scale no player at that depth can have: a
     * close-up from another camera. See [NearPlayerSelector.MAX_TORSO_M].
     */
    WRONG_SCALE,
    BAD_COURT,

    /**
     * The pass followed the camera and did not know where it was at this
     * frame (design §4.4). The frame is not mapped through the fixed marks,
     * which is exactly the wrong answer when the camera has moved. Outside
     * the gate order, like [BAD_COURT]: it is about the frame, not any
     * person. It never reaches the selector's `worse()`, because the frame
     * is rejected before any person is examined.
     */
    CAMERA_LOST,

    /**
     * Somebody passed every gate on this side, but not the side's player:
     * the per-side path (SidePath.kt) chose no one here, because everyone who
     * passed was out of reach of where the player was a moment ago, or the
     * one it chose was the other side's player reaching across the net
     * (`crossedFrom`). Outside
     * the gate order like the two above, and appended last so every stored
     * or logged ordinal stays where it was.
     */
    NOT_ON_PATH,
}

/**
 * Which half of the court a player stands on.
 *
 * Decided at the shoes by the marked net line, never by a pixel midline: on
 * an angled camera a midline misclassifies play at the net, and the net is
 * already marked by hand. See [NearPlayerSelector.isFarSide].
 *
 * NEAR is the half the camera sits behind. Both local and cloud analyses
 * can populate both halves. Either track can have gaps.
 */
enum class CourtSide { NEAR, FAR }

/**
 * Picks the player on a requested side of the net out of one frame of pose
 * detections, NEAR by default.
 *
 * [selectPlayers] follows one player on each side. [FarCourtRecovery]
 * reuses these gates for a cropped pass where the full frame missed the
 * far player. Either way, test candidates in the court marking frame.
 *
 * Four gates in order, cheapest first, each rejecting something different: a
 * person with no usable ankles, a person on the side of the net that
 * was not requested, a person who is not on the court at all, and a person
 * whose torso is too long for the court scale where they stand. The third is
 * not optional: when NEAR is requested it is what keeps the crowd on the far
 * side of the net line out, and on real footage it rejected more detections
 * than it kept. The fourth catches a close-up from another camera, which
 * lands on the court at a scale no player there could have; see
 * [plausibleScale].
 */
class NearPlayerSelector(
    private val keypoints: CourtKeypoints,
    private val frameWidth: Double,
    private val frameHeight: Double,
    private val minKeypointConfidence: Float = MIN_KEYPOINT_CONFIDENCE,
) {
    private val measuredHomography = keypoints.homography()

    /**
     * Whether the net line can be trusted to decide sides.
     *
     * A degenerate line silently classifies every point in the frame as one
     * side, which switches player identity off entirely rather than failing.
     */
    val netLineUsable: Boolean =
        validNetLine(keypoints.netLeft, keypoints.netRight, frameWidth, frameHeight)

    /**
     * How badly the marks fit a court, in metres; null when there is no fit.
     *
     * Well-placed marks on the three corpus videos fit to between 0.17m and
     * 0.37m at the worst point. A corner clicked in the wrong order or a
     * service line marked on the wrong side of the net shows up as metres,
     * and a homography built on it puts the player metres from where they
     * stand while every downstream count looks healthy.
     */
    val courtFitResidualM: Double? = measuredHomography?.let { keypoints.maxResidualM(it) }

    /** False when the marks cannot be trusted; see [courtFitResidualM]. */
    val courtUsable: Boolean =
        courtFitResidualM != null && courtFitResidualM <= MAX_COURT_RESIDUAL_M

    val usable: Boolean get() = courtUsable && netLineUsable

    internal val trackingMarks = keypoints.trackingCourt(frameWidth, frameHeight, courtFitResidualM)
    private val homography: Matrix3x3? =
        if (trackingMarks === keypoints) measuredHomography else trackingMarks.homography()

    /** The camera behind the marks, the one the 3D replay uses; null when they do not give one. */
    private val camera = ReplayCamera.calibrate(keypoints, frameWidth.toInt(), frameHeight.toInt())

    /** The near player, which is what every caller wanted before there were two. */
    fun select(frame: PoseFrame): Result = select(frame, CourtSide.NEAR)

    /**
     * The best candidate on [side], or the furthest gate anyone on that side
     * reached.
     *
     * Every gate is the same for both sides. Only the side test changed, from
     * a rejection of the far half to a partition between the two, so a track
     * taken for NEAR here is the same track this returned before FAR existed.
     */
    fun select(frame: PoseFrame, side: CourtSide): Result {
        val found = candidates(frame, side)
        // The most confident, the first on a tie: the strict `>` this pick
        // has always made. Non-finite box confidences never win.
        var best: Passed? = null
        for (p in found.passed) {
            if (!p.boxConfidence.isFinite()) continue
            if (best == null || p.boxConfidence > best.boxConfidence) best = p
        }
        val bestPerson = best?.let { frame.people.getOrNull(it.personIndex) }
        return Result(best?.sample, found.rejection, bestPerson, best?.personIndex ?: -1)
    }

    /**
     * Everyone on [side] who passes every gate, in detection order, or the
     * furthest gate anyone on that side reached.
     *
     * [select] keeps the most confident of them for one frame; selectPlayers
     * hands them all to the per-side path (SidePath.kt), which decides over
     * the whole run which of them is the side's player.
     */
    fun candidates(frame: PoseFrame, side: CourtSide): Candidates {
        if (homography == null || !usable) return Candidates(emptyList(), RejectionReason.BAD_COURT)
        if (frame.people.isEmpty()) return Candidates(emptyList(), RejectionReason.NO_PEOPLE)

        val passed = ArrayList<Passed>()
        var reason = RejectionReason.NO_GROUND_POINT

        for ((index, person) in frame.people.withIndex()) {
            val ankles = ankleMidpoint(person) ?: continue
            // Null for ankles on the horizon line, where the projection has no answer.
            val shoes = shoesOf(ankles)
            if (sideOf(shoes?.pixel ?: ankles) != side) {
                reason = worse(reason, RejectionReason.WRONG_SIDE)
                continue
            }
            val court = shoes?.court
            if (court == null || !onCourt(court)) {
                reason = worse(reason, RejectionReason.OFF_COURT)
                continue
            }
            if (!plausibleScale(person, ankles)) {
                reason = worse(reason, RejectionReason.WRONG_SCALE)
                continue
            }
            passed.add(Passed(PlayerSample(frame.frame, court), person.boxConfidence, index))
        }
        return Candidates(passed, if (passed.isEmpty()) reason else null)
    }

    /** One person who passed every gate: where they stand, their box confidence, and which detection they are. */
    data class Passed(val sample: PlayerSample, val boxConfidence: Float, val personIndex: Int)

    /** Everyone who passed on one side of one frame, or, when nobody did, why. */
    data class Candidates(val passed: List<Passed>, val rejection: RejectionReason?)

    /**
     * Midway between this person's ankles, in pixels, or nothing.
     *
     * [shoesOf] knows how high an ankle is, and no other joint stays at one
     * height. The hips used to stand in when the ankles were not
     * confident, on the belief that they sit "about a metre" above the court
     * and project a little long. Measured against confident ankles on the two
     * corpus videos with the deployed nano model (2026-09-07, 150 frames each,
     * near player, court centimetres):
     *
     * | fallback                    | median   | p90      |
     * |-----------------------------|----------|----------|
     * | hip midpoint                | 173-291  | 343-346  |
     * | box bottom centre           | 53-81    | 92-107   |
     * | hip + 1.3 x torso vector    | 24-37    | 58-102   |
     *
     * against an ankle precision of about 9cm. The hip is not a metre off, it
     * is two to three, and 22% of on-court detections had no confident ankles,
     * so a fifth of the map was being drawn three metres from the player. The
     * two better estimates are still an order of magnitude worse than an
     * ankle, and they were measured on frames where the ankles were visible,
     * which are exactly not the lunges and net-dives where a fallback would
     * be used. A missing sample costs coverage, which the summary reports; a
     * wrong one costs the map its meaning.
     *
     * A NaN ankle does not count either, however confident: NaN is what
     * an ankle becomes when the camera's inverse sends it to the horizon line
     * on the way into the marking frame.
     */
    private fun ankleMidpoint(person: PosePerson): Point? {
        if (person.keypoints.size < Coco.COUNT || person.keypointConfidence.size < Coco.COUNT) return null
        if (!(person.keypointConfidence[Coco.LEFT_ANKLE] >= minKeypointConfidence)) return null
        if (!(person.keypointConfidence[Coco.RIGHT_ANKLE] >= minKeypointConfidence)) return null
        val p = person.keypoints[Coco.LEFT_ANKLE]
        val q = person.keypoints[Coco.RIGHT_ANKLE]
        if (!p.x.isFinite() || !p.y.isFinite() || !q.x.isFinite() || !q.y.isFinite()) return null
        return Point((p.x + q.x) / 2.0, (p.y + q.y) / 2.0)
    }

    /**
     * Where somebody stands whose ankle midpoint is at [ankles], a pixel of
     * the marking frame; null when the ray never meets the court.
     *
     * An ankle is [ANKLE_HEIGHT_M] above the floor, so the ray through it
     * passes over the shoe and lands behind it: 0.9 m at the far baseline and
     * 0.4 m at near mid court for a camera 1.8 m up and 10 m from the net. The
     * position is where the ray is at ankle height, straight down.
     *
     * Marks that do not give a camera leave only the floor homography, which
     * says nothing about height. The position is then where the ray lands.
     */
    private fun shoesOf(ankles: Point): Shoes? {
        val view = camera ?: return homography?.apply(ankles.x, ankles.y)?.let { Shoes(ankles, it) }
        val floor = view.onFloor(ankles, ANKLE_HEIGHT_M)?.copy(y = 0.0) ?: return null
        val pixel = view.project(floor) ?: return null
        return Shoes(pixel, Point(floor.x + Court.WIDTH_DOUBLES / 2, floor.z + Court.LENGTH / 2))
    }

    /**
     * Where somebody stands whose ankles, read as if they were on the floor,
     * are at [floorHit] on the court. The corpus references hold such
     * positions (`tools/models/players_reference.py`); this puts them where
     * [select] puts the same ankles, so the two can be compared.
     */
    fun standingFor(floorHit: Point): Point? =
        measuredHomography?.let(::invert3x3)?.apply(floorHit.x, floorHit.y)?.let(::shoesOf)?.court

    /** Where somebody's shoes meet the floor, in the picture and on the court. */
    private class Shoes(val pixel: Point, val court: Point)

    /**
     * Whether the person is the size a person standing there would be.
     *
     * The torso (shoulder midpoint to hip midpoint) in pixels, times the
     * court's metres per pixel at the ankles' own pixel. Measured on the two corpus
     * videos (2026-09-07): no real frame exceeded 0.8m; broadcast close-ups
     * from another camera, which the marks do not describe, read 0.8 to
     * 1.4m and were being drawn onto the heatmap as on-court positions. A
     * torso is only ever foreshortened by lean or camera tilt, so a single
     * upper bound is the whole test. Shoulders or hips below the confidence
     * threshold, a scale the homography cannot give, or a joint the camera's
     * inverse sent to the horizon line (a NaN length), pass: an unmeasurable
     * torso is not evidence.
     *
     * What it does not catch, said plainly, because the bound sits above the
     * bottom of the close-up range rather than below it:
     *
     *  - A close-up reading between 0.8 and 0.9m passes. 2eabfc01's intro
     *    animation reads 0.8 to 0.95m across its frames, so some of them get
     *    through. The bound is set where a real player never reaches, not
     *    where every close-up starts, because rejecting real frames costs the
     *    map coverage it cannot get back.
     *  - A cut to a different wide camera, where the figure is at a plausible
     *    scale. Nothing about the size gives it away; only the marks would,
     *    and they describe one camera.
     *  - A close-up whose shoulders or hips are below the confidence
     *    threshold. It is unmeasurable, so it passes by the rule above.
     *
     * And what it rejects that is real: a jump. Metres per pixel grows with
     * distance from the camera, so ankles off the floor project further up the
     * court than the player stands, at a larger scale, and the same torso
     * measures longer. An airborne frame can therefore fail the gate. The
     * heatmap does not mind, because that frame's position was wrong for
     * exactly the same reason.
     */
    private fun plausibleScale(person: PosePerson, ankles: Point): Boolean {
        val c = person.keypointConfidence
        val needed = listOf(Coco.LEFT_SHOULDER, Coco.RIGHT_SHOULDER, Coco.LEFT_HIP, Coco.RIGHT_HIP)
        if (needed.any { !(c[it] >= minKeypointConfidence) }) return true
        val h = homography ?: return true
        val metresPerPixel = h.metresPerPixelAt(ankles) ?: return true
        val k = person.keypoints
        if (needed.any { !k[it].x.isFinite() || !k[it].y.isFinite() }) return true
        val sx = (k[Coco.LEFT_SHOULDER].x + k[Coco.RIGHT_SHOULDER].x) / 2.0
        val sy = (k[Coco.LEFT_SHOULDER].y + k[Coco.RIGHT_SHOULDER].y) / 2.0
        val hx = (k[Coco.LEFT_HIP].x + k[Coco.RIGHT_HIP].x) / 2.0
        val hy = (k[Coco.LEFT_HIP].y + k[Coco.RIGHT_HIP].y) / 2.0
        val torsoM = sqrt((sx - hx) * (sx - hx) + (sy - hy) * (sy - hy)) * metresPerPixel
        if (!torsoM.isFinite()) return true
        return torsoM <= MAX_TORSO_M
    }

    /**
     * Side of the net, by the net's y interpolated at this x.
     *
     * Not a pixel midline: on an angled camera a midline misclassifies play near
     * the net, and the net line is already marked by hand. That line is on the
     * floor, so ask it about the shoes: the ankles of a near player at the net
     * can already show above it.
     */
    private fun isFarSide(point: Point): Boolean {
        val left = trackingMarks.netLeft
        val right = trackingMarks.netRight
        val span = right.x - left.x
        if (span == 0.0) return point.y < (left.y + right.y) / 2.0
        val t = (point.x - left.x) / span
        return point.y < left.y + t * (right.y - left.y)
    }

    private fun sideOf(point: Point): CourtSide =
        if (isFarSide(point)) CourtSide.FAR else CourtSide.NEAR

    private fun onCourt(court: Point): Boolean =
        court.x >= -OUT_OF_SIDELINE_MARGIN_M &&
            court.x <= Court.WIDTH_DOUBLES + OUT_OF_SIDELINE_MARGIN_M &&
            court.y >= -OUT_OF_COURT_MARGIN_M &&
            court.y <= Court.LENGTH + OUT_OF_COURT_MARGIN_M

    /** Report the gate the person got furthest through, which is the informative one. */
    private fun worse(current: RejectionReason, candidate: RejectionReason): RejectionReason =
        if (candidate.ordinal > current.ordinal) candidate else current

    /**
     * [person] is the detection [sample] was taken from, so a caller that
     * wants the joints as well as the court position gets the same person
     * the heatmap got, by construction rather than by a second pass.
     * [personIndex] is its position in the frame's people, -1 when there is
     * no [person]: a caller that handed the selector transformed copies (the
     * camera-followed pass) finds the original by position, since equal
     * copies of two people would make a lookup by value ambiguous.
     */
    data class Result(
        val sample: PlayerSample?,
        val rejection: RejectionReason?,
        val person: PosePerson? = null,
        val personIndex: Int = -1,
    )

    companion object {
        /** Ultralytics' own keypoint visibility threshold. */
        const val MIN_KEYPOINT_CONFIDENCE = 0.5f

        /**
         * How far behind a baseline a player may legitimately be, in metres.
         *
         * The near player was never more than 1.0 m behind it in the
         * recordings. The far player's ankles, lifted in a jump, project
         * further back than that.
         */
        const val OUT_OF_COURT_MARGIN_M = 2.0

        /**
         * How far beyond a sideline a player may legitimately be, in metres.
         *
         * Closer than behind a baseline, because people sit and work beside a
         * court. In seven recordings no player got more than 0.8 m outside the
         * doubles line; a spectator sat 1.75 m out and an umpire 2.0 m.
         */
        const val OUT_OF_SIDELINE_MARGIN_M = 1.5

        /**
         * The worst reprojection residual a set of court marks may have and
         * still be used, in metres.
         *
         * Well-placed marks fit to 0.37m at worst on the corpus; a swapped
         * pair or a mis-ordered corner fits to 3.5m. One metre sits between
         * the two with room on both sides, and is also the scale at which a
         * heatmap stops meaning anything: a coach reads it at a stride.
         */
        const val MAX_COURT_RESIDUAL_M = 1.0

        /**
         * The longest a torso can measure on the court scale and still be a
         * player at that depth, metres.
         *
         * Above the 0.8m no real corpus frame reached, so it never rejects a
         * player standing on the court, and below the bulk of the close-up
         * range. It is not a clean separator: a close-up reading 0.8 to 0.9m
         * passes, and a jump can measure past it. See [plausibleScale].
         */
        const val MAX_TORSO_M = 0.9
    }
}
