package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.COURT_KEYPOINT_POSITIONS
import com.badmintontracker.analysis.geometry.CourtKeypoints
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.PlayerPose
import com.badmintontracker.analysis.player.PlayerSample
import com.badmintontracker.analysis.player.PlayerTrack
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReplayRobustnessTest {

    private fun pixel(x: Double, y: Double, z: Double): Point {
        val d = 13 - (12 * z + 5 * y) / 13
        return Point(960 + 1200 * x / d, 540 + 1200 * (5 * z - 12 * y) / (13 * d))
    }

    private val marks = COURT_KEYPOINT_POSITIONS.map { pixel(it.x - 3.05, 0.0, it.y - 6.7) }.let {
        CourtKeypoints(it[0], it[1], it[2], it[3], it[4], it[5], it[6], it[7], it[8], it[9], it[10], it[11])
    }

    @Test
    fun replay_scene_draw_guards_non_finite_params_collapsed_bounds_and_projective_singularity() {
        val scene = ReplayScene(null, 0, 0, emptyList(), emptyList(), 25.0)
        val normal = ReplayFrame(1.0, null, null, null, emptyList(), 0, null)

        assertTrue(scene.draw(normal, Double.NaN, 20.0, 320.0, 240.0).isEmpty())
        assertTrue(scene.draw(normal, 0.0, Double.POSITIVE_INFINITY, 320.0, 240.0).isEmpty())
        assertTrue(scene.draw(normal, 0.0, 20.0, Double.NaN, 240.0).isEmpty())
        assertTrue(scene.draw(normal, 0.0, 20.0, 320.0, Double.POSITIVE_INFINITY).isEmpty())

        // Collapsed extent (r - l == 0, b - t == 0) must return empty rather than NaN/Inf shapes.
        val collapsed = normal.copy(extent = ReplayPoint(0.0, 0.0, 0.0))
        assertTrue(scene.draw(collapsed, 0.0, 20.0, 320.0, 240.0).isEmpty())

        // Shuttle placed right on projective plane denom == 0 (yaw=0, elevation=0 -> depth = z, denom = 1 - z/30 = 0 at z=30).
        val singular = normal.copy(shuttle = ReplayPoint(0.0, 1.0, 30.0))
        val shapes = scene.draw(singular, 0.0, 0.0, 320.0, 240.0)
        assertTrue(shapes.flatMap { it.points }.all { it.x.isFinite() && it.y.isFinite() })
    }

    @Test
    fun court_replay_validates_deserialized_replay_data_and_prevents_div_by_zero() {
        val near = PlayerTrack(
            listOf(PlayerSample(0, Point(3.05, 9.7)), PlayerSample(1, Point(3.05, 9.8)), PlayerSample(2, Point(3.05, 9.9))),
            3,
            emptyMap(),
        )
        val times = doubleArrayOf(0.0, 0.1, 0.2)

        // Duplicate timestamps inside a flight path -> would divide by zero in frameAt!
        val dupPath = ReplayData(
            0,
            times,
            listOf(Flight(listOf(TimedPoint(0.1, ReplayPoint(0.0, 1.0, 0.0)), TimedPoint(0.1, ReplayPoint(0.5, 1.0, 0.0))), 1.0, 0.5)),
        )
        val fromDup = assertNotNull(CourtReplay.fromTracks(near, null, 10.0, Json.encodeToString(dupPath)))
        assertFalse(fromDup.hasSourceTimes)
        assertEquals(0, fromDup.shotCount)

        // Unsorted flights -> canonicalised into sorted order so binarySearch lookups work accurately.
        val unsortedFlights = ReplayData(
            0,
            times,
            listOf(
                Flight(listOf(TimedPoint(0.1, ReplayPoint(0.5, 1.0, 0.0)), TimedPoint(0.2, ReplayPoint(1.0, 1.0, 0.0))), 1.0, 0.5),
                Flight(listOf(TimedPoint(0.0, ReplayPoint(0.0, 1.0, 0.0)), TimedPoint(0.08, ReplayPoint(0.4, 1.0, 0.0))), 1.0, 0.5),
            ),
        )
        val fromUnsortedFlights = assertNotNull(CourtReplay.fromTracks(near, null, 10.0, Json.encodeToString(unsortedFlights)))
        assertEquals(2, fromUnsortedFlights.shotCount)
        assertEquals(0.0, fromUnsortedFlights.shotTime(0), 1e-9)
        assertEquals(0.1, fromUnsortedFlights.shotTime(1), 1e-9)
        assertNotNull(fromUnsortedFlights.frameAt(0.04).shuttle)

        // Unsorted rallies -> canonicalised into sorted order so rallyIndex binarySearch works.
        val unsortedRallies = ReplayData(
            0,
            times,
            emptyList(),
            listOf(ReplayRally(0.1, 0.2, 0.15), ReplayRally(0.0, 0.09, 0.05)),
        )
        val fromUnsortedRallies = assertNotNull(CourtReplay.fromTracks(near, null, 10.0, Json.encodeToString(unsortedRallies)))
        assertEquals(0, fromUnsortedRallies.rallyIndex(0.05))
        assertEquals(1, fromUnsortedRallies.rallyIndex(0.15))

        // Unsorted marks -> canonicalised so videoShuttle binarySearch finds every mark.
        val unsortedMarks = ReplayData(
            0,
            times,
            emptyList(),
            emptyList(),
            listOf(VideoShuttle(2, 0.7, 0.7), VideoShuttle(1, 0.5, 0.5)),
        )
        val fromUnsortedMarks = assertNotNull(CourtReplay.fromTracks(near, null, 10.0, Json.encodeToString(unsortedMarks)))
        assertEquals(0.5, assertNotNull(fromUnsortedMarks.videoShuttle(0.1)).x, 1e-9)
        assertEquals(0.7, assertNotNull(fromUnsortedMarks.videoShuttle(0.2)).x, 1e-9)

        // Non-finite rally timestamp in raw JSON -> rejected cleanly, falls back to tracks.
        val nanRallyJson =
            """{"firstFrame":0,"times":[0.0,0.1,0.2],"flights":[],"rallies":[{"start":0.0,"end":1e999,"review":0.1}]}"""
        val fromInfRally = assertNotNull(CourtReplay.fromTracks(near, null, 10.0, nanRallyJson))
        assertFalse(fromInfRally.hasSourceTimes)
    }

    @Test
    fun replay_body_rejects_nan_confidence_and_handles_nan_fps() {
        val camera = assertNotNull(ReplayCamera.calibrate(marks, 1920, 1080))
        val p = pixel(0.0, 1.0, 3.0)
        val pose = PlayerPose(
            frame = 0,
            timestamp = 0.0,
            keypoints = List(17) { p },
            confidence = List(17) { Float.NaN },
        )
        val body = ReplayBody(camera, listOf(pose), Double.NaN)
        val sampled = body.sample(0.0, ReplayPoint(0.0, 0.0, 3.0))
        assertTrue(sampled.all { it == null })
    }

    @Test
    fun flat_exchange_handles_non_finite_input_and_invalid_scale() {
        val badScale = FlatExchange(0.0)
        assertEquals(-1, badScale.offer(0, 0.0, Point(100.0, 100.0)))
        assertEquals(-1, badScale.offer(1, 0.03, Point(200.0, 100.0)))

        val fx = FlatExchange(1.0)
        assertEquals(-1, fx.offer(0, 0.0, Point(100.0, Double.NaN)))
        assertEquals(-1, fx.offer(1, 0.03, Point(200.0, 100.0)))
        assertEquals(-1, fx.offer(2, Double.NaN, Point(300.0, 100.0)))
    }

    @Test
    fun replay_camera_project_returns_null_at_horizon_singularity_and_nan() {
        val camera = assertNotNull(ReplayCamera.calibrate(marks, 1920, 1080))
        // Camera sits at (0, 5, 12), where d = 13 - (12*12 + 5*5)/13 == 0 (w == 0).
        assertNull(camera.project(ReplayPoint(0.0, 5.0, 12.0)))
        assertNull(camera.project(ReplayPoint(Double.NaN, 1.0, 0.0)))
        assertNotNull(camera.project(ReplayPoint(0.0, 1.0, 0.0)))
    }

    @Test
    fun court_replay_handles_unsorted_tracks_and_non_finite_queries() {
        val unsorted = PlayerTrack(
            listOf(PlayerSample(2, Point(3.05, 9.9)), PlayerSample(0, Point(3.05, 9.7)), PlayerSample(1, Point(3.05, 9.8))),
            3,
            emptyMap(),
        )
        val replay = assertNotNull(CourtReplay.fromTracks(unsorted, null, 10.0, null))
        assertEquals(0.0, replay.start, 1e-9)
        assertEquals(0.2, replay.end, 1e-9)
        assertNull(replay.frameAt(Double.NaN).near)
        assertNull(replay.frameAt(Double.POSITIVE_INFINITY).near)
    }

    @Test
    fun replay_body_is_stateless_and_repeatable_under_interleaved_seeks() {
        val camera = assertNotNull(ReplayCamera.calibrate(marks, 1920, 1080))
        val poses = List(20) { i ->
            PlayerPose(
                frame = i,
                timestamp = i * 0.04,
                keypoints = List(17) { k -> pixel((k - 8) * 0.03 + i * 0.02, 0.8 + (k % 3) * 0.2, 3.0) },
                confidence = List(17) { 0.9f },
            )
        }
        val body = ReplayBody(camera, poses, 25.0)
        val base = ReplayPoint(0.0, 0.0, 3.0)
        val first = body.sample(0.20, base)
        val second = body.sample(0.60, base)
        assertEquals(first, body.sample(0.20, base))
        assertEquals(second, body.sample(0.60, base))
    }
}
