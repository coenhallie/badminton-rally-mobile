package com.badmintontracker.analysis.geometry

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarkingFitTest {

    /** A real video's marks, in [pixels] order, and the width of that video. */
    private class Marked(val name: String, val width: Int, vararg xy: Double) {
        val marks = marks(xy.toList().chunked(2) { (x, y) -> Point(x, y) })

        /** The same court with no marking error: every mark where the fit to all twelve puts it. */
        val fitted: CourtKeypoints = run {
            val h = assertNotNull(calculateHomography(marks.courtPositions(), marks.pixels()))
            marks(marks.courtPositions().map { assertNotNull(h.apply(it.x, it.y)) })
        }
    }

    // Marks placed by hand. The first video is 1280 x 800, the others 1920 x 1080.
    private val byHand = listOf(
        Marked(
            "0a654e34", 1280,
            381.65, 246.64, 816.48, 250.92, 1252.43, 762.73, 2.70, 760.40, 267.38, 372.05, 934.30, 369.91,
            324.19, 325.69, 888.48, 324.94, 224.07, 448.12, 995.30, 459.02, 613.64, 325.13, 621.09, 450.26,
        ),
        Marked(
            "2eabfc01", 1920,
            510.68, 400.27, 1255.94, 409.28, 1430.98, 950.18, 3.61, 933.96, 332.03, 573.36, 1317.29, 580.57,
            258.05, 656.29, 1337.14, 668.91, 398.80, 515.66, 1293.83, 522.87, 801.20, 665.31, 844.51, 517.46,
        ),
        Marked(
            "743d7fb1", 1920,
            649.51, 484.82, 1277.30, 481.21, 1579.44, 998.59, 360.03, 1004.02, 550.00, 663.92, 1382.24, 665.73,
            504.77, 743.52, 1422.04, 738.09, 587.99, 595.18, 1338.82, 595.18, 966.12, 593.37, 966.12, 736.28,
        ),
        Marked(
            "tuned", 1920,
            660.0, 618.0, 1262.0, 618.0, 1658.0, 1027.0, 268.0, 1027.0, 540.0, 742.0, 1382.0, 742.0,
            497.0, 800.0, 1432.0, 800.0, 590.0, 694.0, 1330.0, 694.0, 961.0, 800.0, 960.0, 694.0,
        ),
    )

    // Marks the court finder placed: they fit exactly.
    private val found = listOf(
        Marked(
            "phoned7", 1920,
            615.9945, 580.96796, 1009.8512, 579.8045, 1873.3046, 897.26373, 303.15527, 1041.8121,
            563.37305, 658.48474, 1191.8235, 646.70886, 585.0017, 626.62354, 1119.3301, 620.0557,
            531.192, 705.8907, 1294.2153, 684.35443, 867.6406, 623.1494, 944.6793, 694.22003,
        ),
        Marked(
            "phone58", 1920,
            727.2123, 566.0148, 1353.1614, 557.1450, 1657.9997, 816.2218, 356.0581, 829.2653,
            606.3133, 651.7654, 1451.7389, 640.9244, 649.9948, 620.7832, 1416.0427, 610.5868,
            552.6005, 689.8626, 1495.7566, 678.3343, 1030.6834, 615.7161, 1020.6380, 684.1417,
        ),
        Marked(
            "bangkok2e", 1920,
            647.8140, 419.4281, 1273.8130, 422.4312, 1447.2367, 1001.0286, 473.2148, 998.8080,
            579.5345, 646.0030, 1341.6953, 648.9086, 553.2690, 733.1608, 1367.7866, 735.9576,
            602.6223, 569.3896, 1318.7508, 572.3582, 961.2489, 734.5617, 961.2440, 570.8762,
        ),
    )

    private val courts = byHand + found

    // --- The marking error ---------------------------------------------------

    @Test
    fun the_marking_error_reads_the_noise_on_the_marks() {
        val random = Random(20261222)
        fun normal() = sqrt(-2 * ln(1 - random.nextDouble())) * cos(2 * PI * random.nextDouble())
        for (noise in listOf(2.0, 5.0, 7.0, 10.0, 15.0)) {
            val errors = courts.flatMap { court ->
                val px = noise * court.width / 1920
                List(200) {
                    val noisy = court.fitted.pixels().map { Point(it.x + px * normal(), it.y + px * normal()) }
                    assertNotNull(marks(noisy).markingErrorPx(court.width))
                }
            }
            val median = errors.sorted()[errors.size / 2]
            assertEquals(noise, median, noise * 0.05, "noise of $noise px reads $median px")
        }
    }

    @Test
    fun hand_placed_marks_read_a_few_pixels_and_found_ones_none() {
        val errors = byHand.associate { it.name to assertNotNull(it.marks.markingErrorPx(it.width)) }
        assertEquals(4.2, errors.getValue("2eabfc01"), 0.1)
        assertEquals(3.4, errors.getValue("743d7fb1"), 0.1)
        assertEquals(3.2, errors.getValue("tuned"), 0.1)
        // 7.4 px in the video's own 1280, so 11.1 px at 1920 wide.
        assertEquals(11.1, errors.getValue("0a654e34"), 0.1)
        for (court in found) {
            assertTrue(assertNotNull(court.marks.markingErrorPx(court.width)) < 0.01, court.name)
        }
    }

    @Test
    fun the_marking_error_does_not_depend_on_the_size_of_the_video() {
        val court = byHand.last()
        val third = marks(court.marks.pixels().map { Point(it.x / 3, it.y / 3) })
        assertEquals(
            assertNotNull(court.marks.markingErrorPx(1920)),
            assertNotNull(third.markingErrorPx(640)),
            1e-6,
        )
    }

    @Test
    fun near_and_far_marked_the_other_way_round_fit_as_well() {
        val court = byHand.first().marks
        val renamed = court.copy(
            serviceLineNearLeft = court.serviceLineFarLeft, serviceLineFarLeft = court.serviceLineNearLeft,
            serviceLineNearRight = court.serviceLineFarRight, serviceLineFarRight = court.serviceLineNearRight,
            centerNear = court.centerFar, centerFar = court.centerNear,
        )
        assertEquals(
            assertNotNull(court.markingErrorPx(1280)),
            assertNotNull(renamed.markingErrorPx(1280)),
            1e-6,
        )
    }

    @Test
    fun marks_that_fix_no_court_have_no_marking_error() {
        assertNull(marks(List(12) { Point(700.0, 400.0) }).markingErrorPx(1920), "all on one spot")
        assertNull(marks(List(12) { Point(100.0 + 50 * it, 300.0 + 20 * it) }).markingErrorPx(1920), "all on one line")
    }

    // --- The mark that is furthest off ---------------------------------------

    /** Each mark in turn, moved [px] (at 1920 wide) in eight directions: the mark moved, and the marks. */
    private fun displaced(court: CourtKeypoints, width: Int, px: Double): List<Pair<Int, CourtKeypoints>> =
        court.pixels().indices.flatMap { mark ->
            List(8) { direction ->
                val by = px * width / 1920
                val moved = court.pixels().toMutableList()
                moved[mark] = Point(
                    moved[mark].x + by * cos(direction * PI / 4),
                    moved[mark].y + by * sin(direction * PI / 4),
                )
                mark to marks(moved)
            }
        }

    private val displacements = listOf(15.0, 20.0, 30.0, 45.0, 60.0)

    @Test
    fun one_displaced_mark_is_the_one_named() {
        val wrong = courts.flatMap { court ->
            displacements.flatMap { px ->
                displaced(court.fitted, court.width, px)
                    .filter { (mark, marks) -> marks.furthestOffMark() != mark }
                    .map { (mark, marks) -> "${court.name}: mark $mark moved $px px, named ${marks.furthestOffMark()}" }
            }
        }
        assertEquals(emptyList(), wrong)
    }

    @Test
    fun one_displaced_mark_is_named_among_hand_placed_ones() {
        // The other eleven carry the coach's own error here, so a small
        // displacement can be a smaller mistake than one of theirs. Where the
        // marks read more than 7 px, which is when a point is named on screen,
        // it must be the displaced one. 0a654e34 reads 11 px before anything
        // is moved, so it has no single wrong mark to name.
        val noted = byHand.filter { it.name != "0a654e34" }.flatMap { court ->
            displacements.flatMap { px ->
                displaced(court.marks, court.width, px)
                    .filter { (_, marks) -> assertNotNull(marks.markingErrorPx(court.width)) > 7.0 }
                    .map { (mark, marks) -> Triple("${court.name}: mark $mark moved $px px", mark, marks.furthestOffMark()) }
            }
        }
        // 726 of the 1440 cases read more than 7 px: none at 15 px, 8 at 20,
        // 185 at 30, 256 at 45 and 277 at 60. An error that reads low leaves
        // fewer cases to check, so the count is held near that.
        assertTrue(noted.size >= 700, "only ${noted.size} cases read more than 7 px")
        assertEquals(emptyList(), noted.filter { (_, moved, named) -> named != moved })
    }

    @Test
    fun a_net_mark_on_the_service_line_is_the_one_named() {
        // The net decides which half each near/far pair belongs to, so a net
        // mark this wrong also turns the left pair round.
        for (court in courts) {
            val fitted = court.fitted
            for (line in listOf(fitted.serviceLineNearLeft, fitted.serviceLineFarLeft)) {
                assertEquals(4, fitted.copy(netLeft = line).furthestOffMark(), court.name)
            }
        }
    }

    @Test
    fun marks_that_fix_no_court_have_no_mark_furthest_off() {
        assertNull(marks(List(12) { Point(700.0, 400.0) }).furthestOffMark())
    }
}

private fun marks(p: List<Point>) =
    CourtKeypoints(p[0], p[1], p[2], p[3], p[4], p[5], p[6], p[7], p[8], p[9], p[10], p[11])
