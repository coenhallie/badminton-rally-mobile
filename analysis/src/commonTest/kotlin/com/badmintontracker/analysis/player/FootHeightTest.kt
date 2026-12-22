package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import com.badmintontracker.analysis.geometry.COURT_KEYPOINT_POSITIONS
import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.CourtKeypoints
import com.badmintontracker.analysis.geometry.Matrix3x3
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.apply
import com.badmintontracker.analysis.geometry.calculateHomography
import com.badmintontracker.analysis.geometry.homography
import com.badmintontracker.analysis.raw.RawBox
import com.badmintontracker.analysis.raw.RawFrame
import com.badmintontracker.analysis.raw.RawHeader
import com.badmintontracker.analysis.raw.RawInference
import com.badmintontracker.analysis.raw.RawKeypoint
import com.badmintontracker.analysis.raw.RawPerson
import com.badmintontracker.analysis.replay.ReplayCamera
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Players stand on their soles, and the pose model sees their ankles, 9 cm
 * higher. The pictures here come from a pinhole camera of this test's own, so
 * nothing in the code under test decides where an ankle appears.
 */
class FootHeightTest {

    /**
     * A camera [height] metres up and [back] metres from the net, over the
     * centre line, looking down by [tilt] radians and [pan] to the right.
     */
    private class Pinhole(val height: Double, val back: Double, val focal: Double, val tilt: Double, val pan: Double = 0.0) {
        /** The pixel of a point over court position [court], [up] metres above the floor. */
        fun see(court: Point, up: Double = 0.0): Point {
            val x = court.x - Court.WIDTH_DOUBLES / 2
            val away = back - (court.y - Court.LENGTH / 2)
            val right = x * cos(pan) - away * sin(pan)
            val ahead = x * sin(pan) + away * cos(pan)
            val down = height - up
            val depth = ahead * cos(tilt) + down * sin(tilt)
            return Point(960 + focal * right / depth, 540 + focal * (down * cos(tilt) - ahead * sin(tilt)) / depth)
        }

        val marks: CourtKeypoints = marksOf(COURT_KEYPOINT_POSITIONS.map { see(it) })
    }

    /** Someone standing upright on [court], as [camera] sees them. */
    private fun standing(camera: Pinhole, court: Point): RawPerson {
        fun joint(k: Int): RawKeypoint {
            val side = if (k % 2 == 1) -.12 else .12
            val up = when (k) {
                Coco.LEFT_ANKLE, Coco.RIGHT_ANKLE -> .09
                Coco.LEFT_KNEE, Coco.RIGHT_KNEE -> .5
                Coco.LEFT_HIP, Coco.RIGHT_HIP -> .95
                Coco.LEFT_SHOULDER, Coco.RIGHT_SHOULDER -> 1.45
                else -> 1.3
            }
            val p = camera.see(Point(court.x + side, court.y), up)
            return RawKeypoint(p.x.toFloat(), p.y.toFloat(), .9f)
        }
        return RawPerson(RawBox(0, .9f, 0f, 0f, 0f, 0f), List(Coco.COUNT, ::joint))
    }

    private fun recording(motion: CameraMotion?, vararg people: RawPerson) = RawInference(
        header = RawHeader(1, 30.0, 1, 1920, 1080, "test"),
        frames = listOf(RawFrame(0, 0.0, null, emptyList(), people.toList())),
        camera = motion,
    )

    private fun positions(raw: RawInference, marks: CourtKeypoints): Map<CourtSide, Point?> =
        selectPlayers(raw, marks).associate { it.side to it.track.samples.singleOrNull()?.courtPosition }

    private fun assertStandsOn(expected: Point, actual: Point?) {
        assertNotNull(actual, "nobody found standing on $expected")
        assertTrue(actual.distance(expected) < .03, "stands on $expected, found at $actual")
    }

    @Test
    fun a_low_camera_finds_both_players_where_their_shoes_are() {
        for (far in listOf(Point(3.0, .2), Point(1.0, 2.5), Point(4.8, 5.4))) {
            for (near in listOf(Point(2.0, 8.4), Point(4.6, 10.4), Point(3.4, 12.6))) {
                val found = positions(recording(null, standing(LOW, near), standing(LOW, far)), LOW.marks)
                assertStandsOn(near, found[CourtSide.NEAR])
                assertStandsOn(far, found[CourtSide.FAR])
            }
        }
    }

    @Test
    fun a_camera_that_moved_since_marking_finds_them_there_too() {
        val near = Point(4.0, 9.0)
        val far = Point(2.0, 1.0)
        val motion = CameraMotion.of(-1.0, listOf(CameraSample(0.0, betweenViews(LOW, MOVED))))
        val found = positions(recording(motion, standing(MOVED, near), standing(MOVED, far)), LOW.marks)
        assertStandsOn(near, found[CourtSide.NEAR])
        assertStandsOn(far, found[CourtSide.FAR])
    }

    @Test
    fun a_near_player_at_the_net_is_near_though_the_ankles_show_beyond_it() {
        val atNet = Point(3.0, 6.95)
        val net = (LOW.marks.netLeft.y + LOW.marks.netRight.y) / 2
        assertTrue(LOW.see(atNet, .09).y < net && LOW.see(atNet).y > net, "the net line must run between ankles and shoes")
        val found = positions(recording(null, standing(LOW, atNet)), LOW.marks)
        assertStandsOn(atNet, found[CourtSide.NEAR])
        assertNull(found[CourtSide.FAR])
    }

    @Test
    fun somebody_sitting_beside_the_court_is_not_the_player() {
        for (court in listOf(Point(Court.WIDTH_DOUBLES + 1.75, 3.0), Point(-1.75, 3.0))) {
            assertNull(positions(recording(null, standing(LOW, court)), LOW.marks)[CourtSide.FAR])
        }
        val lunging = Point(Court.WIDTH_DOUBLES + .8, 3.0)
        assertStandsOn(lunging, positions(recording(null, standing(LOW, lunging)), LOW.marks)[CourtSide.FAR])
    }

    @Test
    fun a_player_well_behind_either_baseline_is_kept() {
        val far = Point(3.0, -1.0)
        val near = Point(3.0, Court.LENGTH + 1.0)
        val found = positions(recording(null, standing(LOW, far), standing(LOW, near)), LOW.marks)
        assertStandsOn(far, found[CourtSide.FAR])
        assertStandsOn(near, found[CourtSide.NEAR])
    }

    /**
     * The Skeleton panel measures a pose and the Base panel reads the track.
     * Both say how far behind the service line the same feet are.
     */
    @Test
    fun the_metrics_read_the_same_feet_where_the_track_has_them() {
        val fit = NearPlayerSelector(LOW.marks, 1920.0, 1080.0).ankleFit
        val moved = CameraMotion.of(-1.0, listOf(CameraSample(0.0, betweenViews(LOW, MOVED))))
        val atNet = listOf(CourtSide.NEAR to Point(3.0, 6.95), CourtSide.FAR to Point(3.0, 6.45))
        val inCourt = listOf(CourtSide.NEAR to Point(4.6, 10.4), CourtSide.FAR to Point(1.0, .4))
        for ((side, court) in atNet + inCourt) for ((camera, motion) in listOf(LOW to null, MOVED to moved)) {
            val player = selectPlayers(recording(motion, standing(camera, court)), LOW.marks).single { it.side == side }
            val found = assertNotNull(player.track.samples.singleOrNull(), "nobody found on $court").courtPosition
            val pose = player.poses.single()
            val metrics = poseMetrics(pose.keypoints, pose.confidence, poseCourtFit(fit, pose), side = side)
            assertEquals(behindServiceLine(found, side), assertNotNull(metrics.behindServiceLineM, "no depth on $court"), .01)
            assertEquals(found.x - Court.WIDTH_DOUBLES / 2, assertNotNull(metrics.fromCentreLineM), .01)
            assertEquals(.24, assertNotNull(metrics.stanceM), .005)
        }
    }

    @Test
    fun marks_that_give_no_camera_leave_the_ankles_projected_on_the_floor() {
        // From straight above, the court has no perspective to find a camera by.
        val marks = marksOf(COURT_KEYPOINT_POSITIONS.map { Point(700 + 60 * it.x, 100 + 60 * it.y) })
        assertNull(ReplayCamera.calibrate(marks, 1920, 1080))
        val ankles = Point(900.0, 700.0)
        val joints = List(Coco.COUNT) { RawKeypoint(ankles.x.toFloat(), ankles.y.toFloat(), .9f) }
        val found = positions(recording(null, RawPerson(RawBox(0, .9f, 0f, 0f, 0f, 0f), joints)), marks)
        assertEquals(marks.homography()!!.apply(ankles.x, ankles.y), found[CourtSide.NEAR])
    }

    private companion object {
        /** A phone on a low stand: 1.8 m up, 10 m from the net. */
        val LOW = Pinhole(height = 1.8, back = 10.0, focal = 1000.0, tilt = .2)

        /** The same phone, turned and tipped a little since the court was marked. */
        val MOVED = Pinhole(height = 1.8, back = 10.0, focal = 1000.0, tilt = .23, pan = .04)

        fun marksOf(p: List<Point>) =
            CourtKeypoints(p[0], p[1], p[2], p[3], p[4], p[5], p[6], p[7], p[8], p[9], p[10], p[11])

        /** Turning a camera on the spot moves every pixel by the one homography that moves the floor's. */
        fun betweenViews(from: Pinhole, to: Pinhole): Matrix3x3 =
            calculateHomography(from.marks.points(), to.marks.points())!!

        fun CourtKeypoints.points() = listOf(topLeft, topRight, bottomRight, bottomLeft)
    }
}
