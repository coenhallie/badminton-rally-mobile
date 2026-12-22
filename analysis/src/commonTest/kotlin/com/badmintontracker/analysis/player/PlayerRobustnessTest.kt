package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.CourtKeypoints
import com.badmintontracker.analysis.geometry.Point
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerRobustnessTest {

    private val keypoints = CourtKeypoints(
        topLeft = Point(649.5, 484.8),
        topRight = Point(1277.3, 481.2),
        bottomRight = Point(1579.4, 998.6),
        bottomLeft = Point(360.0, 1004.0),
        netLeft = Point(550.0, 663.9),
        netRight = Point(1382.2, 665.7),
        serviceLineNearLeft = Point(504.8, 743.5),
        serviceLineNearRight = Point(1422.0, 738.1),
        serviceLineFarLeft = Point(588.0, 595.2),
        serviceLineFarRight = Point(1338.8, 595.2),
        centerNear = Point(966.1, 593.4),
        centerFar = Point(966.1, 736.3),
    )

    private fun person(
        x: Double,
        y: Double,
        boxConfidence: Float = 0.9f,
        ankleConfidence: Float = 0.9f,
    ): PosePerson {
        val kps = MutableList(Coco.COUNT) { Point(x, y - 100.0) }
        val conf = MutableList(Coco.COUNT) { 0.9f }
        kps[Coco.LEFT_ANKLE] = Point(x - 10.0, y)
        kps[Coco.RIGHT_ANKLE] = Point(x + 10.0, y)
        kps[Coco.LEFT_HIP] = Point(x - 10.0, y - 90.0)
        kps[Coco.RIGHT_HIP] = Point(x + 10.0, y - 90.0)
        conf[Coco.LEFT_ANKLE] = ankleConfidence
        conf[Coco.RIGHT_ANKLE] = ankleConfidence
        return PosePerson(boxConfidence, kps, conf)
    }

    @Test
    fun near_player_rejects_nan_ankle_confidence_and_infinite_ankles_and_nan_box_confidence() {
        val sel = NearPlayerSelector(keypoints, 1920.0, 1080.0)

        // NaN ankle confidence must NOT bypass `< minKeypointConfidence`.
        val nanAnkleConf = sel.select(PoseFrame(1, listOf(person(966.0, 900.0, ankleConfidence = Float.NaN))))
        assertNull(nanAnkleConf.sample)
        assertEquals(RejectionReason.NO_GROUND_POINT, nanAnkleConf.rejection)

        // Infinite ankle coordinate must be rejected.
        val infAnkle = sel.select(PoseFrame(1, listOf(person(Double.POSITIVE_INFINITY, 900.0))))
        assertNull(infAnkle.sample)
        assertEquals(RejectionReason.NO_GROUND_POINT, infAnkle.rejection)

        // NaN boxConfidence listed FIRST must NOT beat a finite candidate.
        val nanBoxFirst = sel.select(
            PoseFrame(
                1,
                listOf(
                    person(700.0, 900.0, boxConfidence = Float.NaN),
                    person(1200.0, 950.0, boxConfidence = 0.8f),
                ),
            ),
        )
        assertNotNull(nanBoxFirst.sample)
        assertEquals(1, nanBoxFirst.personIndex)

        // NaN boxConfidence alone must not win.
        val nanBoxOnly = sel.select(PoseFrame(1, listOf(person(966.0, 900.0, boxConfidence = Float.NaN))))
        assertNull(nanBoxOnly.sample)

        // Passed retains only sample, boxConfidence, and personIndex (no PosePerson), while select() still returns person.
        val candidate = person(966.0, 900.0, boxConfidence = 0.87f)
        val candidates = sel.candidates(PoseFrame(4, listOf(candidate)), CourtSide.NEAR)
        val passed: NearPlayerSelector.Passed = candidates.passed.single()
        assertEquals(0.87f, passed.boxConfidence)
        assertEquals(0, passed.personIndex)
        val selected = sel.select(PoseFrame(4, listOf(candidate)), CourtSide.NEAR)
        assertEquals(candidate, selected.person)
        assertEquals(0, selected.personIndex)
    }

    @Test
    fun side_path_handles_invalid_fps_and_non_finite_candidates() {
        val frames = listOf(
            listOf(SideCandidate(0, Point(3.0, 10.0), 0.9f, 0.0)),
            listOf(SideCandidate(1, Point(Double.NaN, 10.0), Float.NaN, Double.NaN)),
        )
        for (badFps in listOf(0.0, -30.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            chooseSidePath(frames, badFps).toList() shouldBe listOf(-1, -1)
            crossedFrom(
                listOf(PlayerSample(0, Point(3.0, 10.0))),
                listOf(PlayerSample(1, Point(3.0, 9.5))),
                badFps,
            ) shouldBe emptySet()
        }
        val path = chooseSidePath(frames, 30.0)
        path[0] shouldBe 0
        path[1] shouldBe -1
    }

    @Test
    fun court_occupancy_validates_constructor_and_guards_smoothed_sigma() {
        assertFailsWith<IllegalArgumentException> { CourtOccupancy(cellSizeM = 0.0) }
        assertFailsWith<IllegalArgumentException> { CourtOccupancy(cellSizeM = -0.25) }
        assertFailsWith<IllegalArgumentException> { CourtOccupancy(cellSizeM = Double.NaN) }
        assertFailsWith<IllegalArgumentException> { CourtOccupancy(cellSizeM = Double.POSITIVE_INFINITY) }
        assertFailsWith<IllegalArgumentException> { CourtOccupancy(cellSizeM = 1e-6) }
        assertFailsWith<IllegalArgumentException> { CourtOccupancy(marginM = -1.0) }
        assertFailsWith<IllegalArgumentException> { CourtOccupancy(marginM = Double.NaN) }

        val occ = CourtOccupancy()
        occ.add(Point(3.0, 10.0), 1.0)
        occ.smoothed(Double.POSITIVE_INFINITY) shouldBe occ.grid()
        occ.smoothed(Double.NaN) shouldBe occ.grid()
        val huge = occ.smoothed(1e9)
        assertTrue(huge.flatten().all { it.isFinite() })
    }

    @Test
    fun pose_metrics_returns_null_on_non_finite_coordinates() {
        lineTiltDeg(Point(Double.NaN, 0.0), Point(1.0, 0.0)).shouldBeNull()
        lineTiltDeg(Point(0.0, Double.POSITIVE_INFINITY), Point(1.0, 0.0)).shouldBeNull()
        jointAngleDeg(Point(Double.NaN, 0.0), Point(0.0, 0.0), Point(1.0, 0.0)).shouldBeNull()
        jointAngleDeg(Point(0.0, 0.0), Point(Double.POSITIVE_INFINITY, 0.0), Point(1.0, 0.0)).shouldBeNull()

        val kps = MutableList(Coco.COUNT) { Point(100.0, 100.0) }
        kps[Coco.LEFT_SHOULDER] = Point(Double.NaN, 50.0)
        val conf = List(Coco.COUNT) { 0.9f }
        val m = poseMetrics(kps, conf, homography = null)
        m.trunkLeanDeg.shouldBeNull()
        m.shoulderTiltDeg.shouldBeNull()
        m.elbowLeftDeg.shouldBeNull()
    }

    @Test
    fun skeleton_edge_visible_rejects_negative_and_out_of_bounds_indices() {
        val conf = List(Coco.COUNT) { 0.9f }
        assertFalse(Skeleton.edgeVisible(conf, -1 to 0))
        assertFalse(Skeleton.edgeVisible(conf, 0 to -1))
        assertFalse(Skeleton.edgeVisible(conf, 0 to Coco.COUNT))
    }

    @Test
    fun play_times_ignores_unknown_json_keys() {
        val clock = CourtClock(10.0, frameCount = 100)
        val base = listOf(Interval(RallyWindow(1, 1.0, 4.0), fallback = false))
        val encoded = """[{"id":1,"anchor":"1000-4000","start":1.2,"end":3.8,"futureField":"ignored"}]"""
        val pt = PlayTimes(base, clock, emptyList(), 10.0, encoded)
        assertEquals(1, pt.count)
        assertTrue(pt.edited(1))
    }

    @Test
    fun court_clock_and_court_analysis_handle_non_positive_or_non_finite_fps() {
        for (badFps in listOf(0.0, -30.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            val clock = CourtClock(badFps, frameCount = 100)
            assertTrue(clock.time(10).isFinite())
            assertTrue(clock.duration(10).isFinite())
            assertTrue(clock.frames(RallyWindow(1, 0.0, 2.0)).isEmpty())

            val analysis = CourtAnalysis(
                near = PlayerTrack(listOf(PlayerSample(0, Point(3.0, 10.0))), 1, emptyMap()),
                far = null,
                fps = badFps,
                replay = null,
                storedWindows = listOf(RallyWindow(1, 0.0, 2.0)),
                cloud = false,
                changes = "",
            )
            assertTrue(analysis.lastPlayTime.isFinite())
        }
    }

    @Test
    fun timed_bases_deduplicates_duplicate_frames_on_vfr_clock() {
        val times = DoubleArray(30) { it * 0.1 }
        val clock = CourtClock(10.0, first = 0, times = times)
        // Ten duplicates of frame 5 would double-count observed duration without orderedUnique().
        val samples = List(10) { PlayerSample(5, Point(3.0, 10.0)) }
        val bases = timedBases(
            PlayerTrack(samples, 10, emptyMap()),
            clock,
            listOf(RallyWindow(1, 0.0, 2.0)),
            minSeconds = 0.5,
        )
        assertTrue(bases.rallies.isEmpty())
    }
}
