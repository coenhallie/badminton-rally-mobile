package com.badmintontracker.shared.localvideo.court

import com.badmintontracker.analysis.court.COURT_LINE_SEGMENTS
import com.badmintontracker.analysis.geometry.COURT_KEYPOINT_POSITIONS
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.apply
import com.badmintontracker.analysis.geometry.calculateHomography
import com.badmintontracker.analysis.geometry.markingErrorPx
import com.badmintontracker.analysis.player.RejectionReason
import com.badmintontracker.analysis.player.selectPlayers
import com.badmintontracker.analysis.raw.RawFrame
import com.badmintontracker.analysis.raw.RawHeader
import com.badmintontracker.analysis.raw.RawInference
import com.badmintontracker.shared.model.CourtKeypoints
import com.badmintontracker.shared.model.toAnalysis
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.doubles.shouldBeGreaterThan
import io.kotest.matchers.doubles.shouldBeLessThan
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test

class CourtMarkingModelTest {

    @Test
    fun spec_matches_desktop_order_labels_colors() {
        CourtMarkingSpec.shortLabels shouldBe listOf(
            "TL", "TR", "BR", "BL", "NL", "NR", "SNL", "SNR", "SFL", "SFR", "CTN", "CTF",
        )
        CourtMarkingSpec.fullLabels.first() shouldBe "Top-Left Corner"
        CourtMarkingSpec.fullLabels.last() shouldBe "Center-Far"
        CourtMarkingSpec.colors shouldBe listOf(
            0xFFFF4444, 0xFF44FF44, 0xFF4444FF, 0xFFFFFF44,
            0xFFFF00FF, 0xFF00FFFF,
            0xFFFF8800, 0xFF88FF00,
            0xFF0088FF, 0xFFFF0088,
            0xFFFFFFFF, 0xFF888888,
        )
    }

    @Test
    fun place_maps_display_to_source_pixels_like_desktop_handleCanvasClick() {
        // video 1920x1080 shown at 960x540 (scale 2x): tap (100, 50) -> source (200, 100)
        val s = CourtMarkingState(1920, 1080)
            .place(displayX = 100f, displayY = 50f, displayWidth = 960f, displayHeight = 540f)
        s.points.single().x shouldBe (200f plusOrMinus 0.001f)
        s.points.single().y shouldBe (100f plusOrMinus 0.001f)
    }

    @Test
    fun place_ignores_taps_beyond_12_points() {
        var s = CourtMarkingState(100, 100)
        repeat(13) { s = s.place(1f, 1f, 100f, 100f) }
        s.points.size shouldBe 12
        s.isComplete shouldBe true
    }

    @Test
    fun undo_and_clear() {
        var s = CourtMarkingState(100, 100).place(1f, 1f, 100f, 100f).place(2f, 2f, 100f, 100f)
        s.nextIndex shouldBe 2
        s = s.undo()
        s.points.size shouldBe 1
        s.clear().points shouldBe emptyList()
        CourtMarkingState(100, 100).undo().points shouldBe emptyList()
    }

    @Test
    fun toCourtKeypoints_maps_points_in_desktop_order() {
        var s = CourtMarkingState(100, 100)
        repeat(12) { i -> s = s.place(i.toFloat(), (i * 2).toFloat(), 100f, 100f) }
        val kp = s.toCourtKeypoints()
        kp.topLeft shouldBe listOf(0f, 0f)
        kp.netLeft shouldBe listOf(4f, 8f)          // 5th point (index 4)
        kp.centerFar shouldBe listOf(11f, 22f)      // 12th point
    }

    @Test
    fun toCourtKeypoints_requires_completion() {
        shouldThrow<IllegalStateException> { CourtMarkingState(100, 100).toCourtKeypoints() }
    }

    @Test
    fun restored_round_trips_a_saved_marking_in_the_same_order() {
        var s = CourtMarkingState(1920, 1080)
        repeat(12) { i -> s = s.place(i.toFloat(), (i * 2).toFloat(), 1920f, 1080f) }

        val restored = CourtMarkingState.restored(1920, 1080, s.toCourtKeypoints(), frameSeconds = 0.1)

        restored.points shouldBe s.points
        restored.isComplete shouldBe true
        restored.nextIndex shouldBe 12
        restored.toCourtKeypoints() shouldBe s.toCourtKeypoints()
    }

    @Test
    fun restored_without_saved_keypoints_is_an_empty_marking() {
        val restored = CourtMarkingState.restored(1920, 1080, null, frameSeconds = 0.1)
        restored.points shouldBe emptyList()
        restored.videoWidth shouldBe 1920
        restored.videoHeight shouldBe 1080
    }

    @Test
    fun restored_drops_a_malformed_marking_rather_than_placing_part_of_it() {
        // A pair short of its y: taking the eleven good ones would relabel
        // every point after the gap as its neighbour.
        val truncated = CourtKeypoints(
            topLeft = listOf(1f, 2f), topRight = listOf(3f, 4f),
            bottomRight = listOf(5f, 6f), bottomLeft = listOf(7f, 8f),
            netLeft = listOf(9f, 10f), netRight = listOf(11f, 12f),
            serviceLineNearLeft = listOf(13f, 14f), serviceLineNearRight = listOf(15f, 16f),
            serviceLineFarLeft = listOf(17f, 18f), serviceLineFarRight = listOf(19f, 20f),
            centerNear = listOf(21f), centerFar = listOf(23f, 24f),
        )

        CourtMarkingState.restored(1920, 1080, truncated, frameSeconds = 0.1).points shouldBe emptyList()
    }

    /**
     * Twelve points placed by [CourtMarkingState.place] on a 1920x1080 display
     * of a 1920x1080 video (source = display), point i at
     * (100 + 140i, 100 + 70i): point 0 at (100, 100), every two more than
     * 150 px apart, and nothing near (1500, 50).
     */
    private fun complete(state: CourtMarkingState = CourtMarkingState(1920, 1080)): CourtMarkingState {
        var s = state
        repeat(12) { i -> s = s.place(100f + 140f * i, 100f + 70f * i, 1920f, 1080f) }
        return s
    }

    @Test
    fun marks_carry_the_time_of_the_frame_they_were_drawn_on() {
        complete(CourtMarkingState(1920, 1080, markedAtSeconds = 1.0))
            .toCourtKeypoints().markedAtSeconds shouldBe 1.0
    }

    @Test
    fun restored_marks_keep_their_own_time_not_the_frame_on_screen() {
        val saved = complete(CourtMarkingState(1920, 1080, markedAtSeconds = 0.5)).toCourtKeypoints()

        CourtMarkingState.restored(1920, 1080, saved, frameSeconds = 0.1)
            .toCourtKeypoints().markedAtSeconds shouldBe 0.5
    }

    @Test
    fun restored_marks_saved_without_a_time_stay_without_one() {
        // Null means "ask the platform", which on iOS recovers the frame the
        // legacy marks were drawn on. Stamping the frame on screen here would
        // be a guess dressed as a measurement.
        val legacy = complete(CourtMarkingState(1920, 1080, markedAtSeconds = null)).toCourtKeypoints()

        CourtMarkingState.restored(1920, 1080, legacy, frameSeconds = 1.0)
            .toCourtKeypoints().markedAtSeconds shouldBe null
    }

    @Test
    fun marks_drawn_after_clearing_restored_ones_carry_the_frame_on_screen() {
        val saved = complete(CourtMarkingState(1920, 1080, markedAtSeconds = 0.5)).toCourtKeypoints()
        val restored = CourtMarkingState.restored(1920, 1080, saved, frameSeconds = 0.1)

        complete(restored.clear()).toCourtKeypoints().markedAtSeconds shouldBe 0.1

        var undone = restored
        repeat(12) { undone = undone.undo() }
        complete(undone).toCourtKeypoints().markedAtSeconds shouldBe 0.1
    }

    @Test
    fun a_fresh_marking_is_on_the_frame_on_screen() {
        CourtMarkingState.restored(1920, 1080, null, frameSeconds = 1.0).markedAtSeconds shouldBe 1.0
    }

    // --- history, selection, moving, detection, overlay -------------------

    private fun tap(s: CourtMarkingState, x: Float, y: Float) = s.tap(x, y, 1920f, 1080f, 22f, 6f)

    /**
     * The 12 table points seen by a real camera: court metres to pixels
     * through the homography that puts the four corners on a trapezoid
     * narrowing towards the top of a 1920x1080 frame, placed in table order.
     */
    private fun idealMarks(): CourtMarkingState {
        val camera = calculateHomography(
            COURT_KEYPOINT_POSITIONS.take(4),
            listOf(Point(700.0, 300.0), Point(1220.0, 300.0), Point(1500.0, 950.0), Point(420.0, 950.0)),
        )!!
        var s = CourtMarkingState(1920, 1080)
        COURT_KEYPOINT_POSITIONS.forEach { court ->
            val px = camera.apply(court.x, court.y)!!
            s = s.place(px.x.toFloat(), px.y.toFloat(), 1920f, 1080f)
        }
        return s
    }

    private fun distance(a: CourtPoint, b: CourtPoint): Double =
        kotlin.math.hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble())

    @Test
    fun undo_reverses_a_move() {
        var s = complete()
        val before = s.points
        s = s.tap(100f, 100f, 1920f, 1080f, 22f, 6f)   // select point 0 at (100,100) in a 1920x1080 display = source
        s.selected shouldBe 0
        s = s.tap(300f, 300f, 1920f, 1080f, 22f, 6f)
        s.points[0] shouldBe CourtPoint(300f, 300f)
        s.selected shouldBe null
        s.undo().points shouldBe before
    }

    @Test
    fun tapping_the_selected_point_again_cancels() {
        var s = complete().tap(100f, 100f, 1920f, 1080f, 22f, 6f)
        s = s.tap(105f, 102f, 1920f, 1080f, 22f, 6f)
        s.selected shouldBe null
        s.points shouldBe complete().points
    }

    @Test
    fun a_selected_point_moves_by_less_than_the_hit_radius() {
        // 10 units from the selected point is well inside its 22-unit reach,
        // and used to put it down where it was: a fine correction was only
        // possible zoomed in. Only a tap within 6 units cancels now.
        var s = complete().tap(100f, 100f, 1920f, 1080f, 22f, 6f)
        s.selected shouldBe 0
        s = s.tap(110f, 100f, 1920f, 1080f, 22f, 6f)
        s.selected shouldBe null
        s.points[0] shouldBe CourtPoint(110f, 100f)
        s.points.drop(1) shouldBe complete().points.drop(1)
    }

    @Test
    fun the_cancel_radius_scales_with_the_display_like_the_hit_radius() {
        // Shown at a tenth of its size, 6 display units are 60 source px.
        val s = complete().tap(10f, 10f, 192f, 108f, 22f, 6f)
        s.selected shouldBe 0
        // 50 source px from the point at (100,100): a cancel.
        val cancelled = s.tap(15f, 10f, 192f, 108f, 22f, 6f)
        cancelled.selected shouldBe null
        cancelled.points shouldBe complete().points
        // 70 source px from it: a move.
        val moved = s.tap(17f, 10f, 192f, 108f, 22f, 6f)
        moved.selected shouldBe null
        moved.points[0].x shouldBe (170f plusOrMinus 0.001f)
        moved.points[0].y shouldBe (100f plusOrMinus 0.001f)
    }

    @Test
    fun selecting_still_reaches_the_hit_radius_not_the_cancel_radius() {
        // 15 units from point 0: outside the cancel radius, inside the reach.
        complete().tap(115f, 100f, 1920f, 1080f, 22f, 6f).selected shouldBe 0
    }

    @Test
    fun a_tap_away_from_every_point_selects_nothing() {
        complete().tap(1500f, 50f, 1920f, 1080f, 22f, 6f).selected shouldBe null
    }

    @Test
    fun a_detection_is_one_undo_step() {
        val empty = CourtMarkingState(1920, 1080, markedAtSeconds = 0.1, frameSeconds = 0.1)
        val s = empty.withDetected(List(12) { CourtPoint(it * 10f, it * 5f) })
        s.isComplete shouldBe true
        s.undo().points shouldBe emptyList()
    }

    @Test
    fun the_fourth_tap_triggers_completion_and_undo_does_not() {
        var s = CourtMarkingState(1920, 1080)
        repeat(3) { s = s.tap(10f + it, 10f, 1920f, 1080f, 22f, 6f) }
        val four = s.tap(50f, 50f, 1920f, 1080f, 22f, 6f)
        four.justReachedFourCorners(s) shouldBe true
        four.undo().justReachedFourCorners(four) shouldBe false
    }

    @Test
    fun court_lines_follow_the_marks() {
        val s = idealMarks()
        s.courtLines().size shouldBe 12
    }

    @Test
    fun selection_takes_the_nearest_point_within_the_radius_in_source_pixels() {
        // Shown at a tenth of its size, the 22 px display radius is 220 source
        // px: points 0 (100,100) and 1 (240,170) are both within it of
        // (190,140), and point 1 is the nearer.
        val s = complete()
        s.tap(19f, 14f, 192f, 108f, 22f, 6f).selected shouldBe 1
        s.tap(11.5f, 11f, 192f, 108f, 22f, 6f).selected shouldBe 0
        // At full size the same source spot is 58 px from point 1: nothing.
        s.tap(190f, 140f, 1920f, 1080f, 22f, 6f).selected shouldBe null
    }

    @Test
    fun a_move_lands_where_place_would_put_it() {
        val s = complete().tap(10f, 10f, 192f, 108f, 22f, 6f)
        s.selected shouldBe 0
        s.tap(50f, 40f, 192f, 108f, 22f, 6f).points[0] shouldBe CourtPoint(500f, 400f)
    }

    @Test
    fun a_selected_point_moves_even_onto_another_point() {
        val s = tap(tap(complete(), 100f, 100f), 240f, 170f)
        s.selected shouldBe null
        s.points[0] shouldBe CourtPoint(240f, 170f)
        s.points[1] shouldBe CourtPoint(240f, 170f)
    }

    @Test
    fun selection_is_not_an_undo_step_and_undo_drops_it() {
        val s = complete()
        val selected = tap(s, 100f, 100f)
        selected.history shouldBe s.history
        val undone = selected.undo()
        undone.selected shouldBe null
        undone.points shouldBe s.points.dropLast(1)
    }

    @Test
    fun an_incomplete_marking_places_on_tap_and_never_selects() {
        val s = tap(CourtMarkingState(1920, 1080), 100f, 100f)
        tap(s, 100f, 100f).points shouldBe listOf(CourtPoint(100f, 100f), CourtPoint(100f, 100f))
        tap(s, 100f, 100f).selected shouldBe null
    }

    @Test
    fun undo_on_restored_marks_still_drops_the_last_point_and_clears_a_selection() {
        // The ring must not be left on a point that no longer exists.
        val restored = CourtMarkingState.restored(1920, 1080, complete().toCourtKeypoints(), frameSeconds = 0.1)
        val selected = tap(restored, 1640f, 870f)
        selected.selected shouldBe 11
        val undone = selected.undo()
        undone.points shouldBe restored.points.dropLast(1)
        undone.selected shouldBe null
    }

    @Test
    fun clear_is_one_undo_step() {
        val s = complete()
        s.clear().undo().points shouldBe s.points
        tap(s, 100f, 100f).clear().selected shouldBe null
    }

    @Test
    fun clearing_an_empty_marking_adds_no_undo_step() {
        val s = CourtMarkingState(1920, 1080)
        s.clear().history shouldBe emptyList()
    }

    @Test
    fun undoing_a_clear_of_legacy_marks_keeps_them_without_a_time() {
        // Undo brings back the marks that were cleared, and with them the
        // frame they were drawn on; for marks saved without one, none.
        val legacy = complete(CourtMarkingState(1920, 1080, markedAtSeconds = null)).toCourtKeypoints()
        val restored = CourtMarkingState.restored(1920, 1080, legacy, frameSeconds = 1.0)

        val cleared = restored.clear()
        cleared.markedAtSeconds shouldBe 1.0
        val undone = cleared.undo()
        undone.points shouldBe restored.points
        undone.markedAtSeconds shouldBe null
    }

    @Test
    fun a_detection_is_on_the_frame_on_screen_and_undo_restores_the_old_time() {
        val legacy = complete(CourtMarkingState(1920, 1080, markedAtSeconds = null)).toCourtKeypoints()
        val restored = CourtMarkingState.restored(1920, 1080, legacy, frameSeconds = 1.0)
        val detected = idealMarks().points

        val s = restored.withDetected(detected)
        s.points shouldBe detected
        s.markedAtSeconds shouldBe 1.0
        s.undo().markedAtSeconds shouldBe null
        s.undo().points shouldBe restored.points
    }

    @Test
    fun a_detection_on_an_empty_marking_is_on_the_frame_on_screen() {
        val empty = CourtMarkingState.restored(1920, 1080, null, frameSeconds = 0.4)
        val s = empty.withDetected(idealMarks().points)
        s.markedAtSeconds shouldBe 0.4
        s.undo().markedAtSeconds shouldBe 0.4
    }

    @Test
    fun a_detection_needs_all_twelve_points() {
        shouldThrow<IllegalArgumentException> {
            CourtMarkingState(1920, 1080).withDetected(List(4) { CourtPoint(0f, 0f) })
        }
    }

    @Test
    fun a_detection_clears_a_selection() {
        tap(complete(), 100f, 100f).withDetected(idealMarks().points).selected shouldBe null
    }

    @Test
    fun only_the_step_from_three_to_four_points_reaches_four_corners() {
        var s = CourtMarkingState(1920, 1080)
        val sizes = mutableListOf<Boolean>()
        repeat(12) {
            val next = s.place(100f + 140f * it, 100f + 70f * it, 1920f, 1080f)
            sizes += next.justReachedFourCorners(s)
            s = next
        }
        sizes shouldBe List(12) { it == 3 }
        // A move on a complete marking never does.
        val selected = tap(s, 100f, 100f)
        tap(selected, 400f, 400f).justReachedFourCorners(selected) shouldBe false
    }

    @Test
    fun court_lines_run_through_the_marks() {
        // court -> pixel: the first across line (the top baseline) runs from
        // TL to TR, the first along line (the left sideline) from TL to BL.
        val s = idealMarks()
        val lines = s.courtLines()
        val tl = s.points[0]
        val tr = s.points[1]
        val bl = s.points[3]
        distance(lines[0].first, tl) shouldBeLessThan 0.01
        distance(lines[0].second, tr) shouldBeLessThan 0.01
        distance(lines[6].first, tl) shouldBeLessThan 0.01
        distance(lines[6].second, bl) shouldBeLessThan 0.01
        lines.size shouldBe COURT_LINE_SEGMENTS.size
    }

    @Test
    fun court_lines_are_empty_until_the_marking_is_complete() {
        CourtMarkingState(1920, 1080).courtLines().shouldBeEmpty()
        idealMarks().undo().courtLines().shouldBeEmpty()
    }

    @Test
    fun court_lines_are_empty_when_the_marks_have_no_homography() {
        // Twelve points on one line fit no court.
        var s = CourtMarkingState(1920, 1080)
        repeat(12) { s = s.place(100f + 10f * it, 100f + 10f * it, 1920f, 1080f) }
        s.courtLines().shouldBeEmpty()
    }

    // --- marks that do not fit a court ------------------------------------

    /** [idealMarks] with one point tapped again [px] to the right of where it belongs. */
    private fun withPointMoved(index: Int, px: Float): CourtMarkingState {
        val s = idealMarks()
        return s.copy(points = s.points.mapIndexed { i, p -> if (i == index) p.copy(x = p.x + px) else p })
    }

    @Test
    fun marks_that_fit_a_court_have_no_misfit_note() {
        idealMarks().misfitNote.shouldBeNull()
    }

    @Test
    fun marks_that_do_not_fit_name_the_point_that_is_furthest_off() {
        withPointMoved(4, 80f).misfitNote shouldBe
            "These points don't fit a court. Net-Left looks furthest off: tap it to move it, or use Find court."
        for (i in 0 until CourtMarkingSpec.TOTAL) {
            withPointMoved(i, 80f).misfitNote shouldBe CourtMarkingSpec.misfitNote(i)
        }
    }

    @Test
    fun marks_that_fix_no_court_are_to_be_cleared() {
        val spot = CourtMarkingState(1920, 1080, points = List(12) { CourtPoint(700f, 400f) })
        val line = CourtMarkingState(1920, 1080, points = List(12) { CourtPoint(100f + 10 * it, 100f + 10 * it) })
        for (s in listOf(spot, line)) {
            s.misfitNote shouldBe
                "These points don't fit a court. Clear them and tap the corners again, or use Find court."
        }
    }

    @Test
    fun an_incomplete_marking_has_no_misfit_note() {
        CourtMarkingState(1920, 1080).misfitNote.shouldBeNull()
        withPointMoved(4, 80f).let { it.copy(points = it.points.take(11)) }.misfitNote.shouldBeNull()
    }

    @Test
    fun the_misfit_note_starts_above_seven_pixels() {
        CourtMarkingSpec.MAX_MARKING_ERROR_PX shouldBe 7.0
        val noted = (0..80).filter { withPointMoved(0, it.toFloat()).misfitNote != null }
        val above = (0..80).filter {
            withPointMoved(0, it.toFloat()).toCourtKeypoints().toAnalysis().markingErrorPx(1920)!! > 7.0
        }
        noted shouldBe above
        // Both sides of the limit are in the range.
        noted.first() shouldBeGreaterThan 0
        noted.last() shouldBe 80
    }

    /** A marking of a 1920 x 1080 video, its points in table order. */
    private fun marked(vararg xy: Double) = CourtMarkingState(
        1920, 1080, points = xy.toList().chunked(2) { (x, y) -> CourtPoint(x.toFloat(), y.toFloat()) },
    )

    // Courts filmed on a phone that stood low, as the court finder marked them:
    // they fit exactly. At the far end a pixel is many centimetres deep.
    private val low = marked(
        615.9945, 580.96796, 1009.8512, 579.8045, 1873.3046, 897.26373, 303.15527, 1041.8121,
        563.37305, 658.48474, 1191.8235, 646.70886, 585.0017, 626.62354, 1119.3301, 620.0557,
        531.192, 705.8907, 1294.2153, 684.35443, 867.6406, 623.1494, 944.6793, 694.22003,
    )
    private val lowToo = marked(
        727.2123, 566.0148, 1353.1614, 557.1450, 1657.9997, 816.2218, 356.0581, 829.2653,
        606.3133, 651.7654, 1451.7389, 640.9244, 649.9948, 620.7832, 1416.0427, 610.5868,
        552.6005, 689.8626, 1495.7566, 678.3343, 1030.6834, 615.7161, 1020.6380, 684.1417,
    )

    private fun CourtMarkingState.moved(index: Int, dx: Double, dy: Double) =
        copy(points = points.mapIndexed { i, p -> if (i == index) CourtPoint(p.x + dx.toFloat(), p.y + dy.toFloat()) else p })

    private fun CourtMarkingState.markingError() = toCourtKeypoints().toAnalysis().markingErrorPx(videoWidth)!!

    /** What the analysis itself says when it is handed these marks. */
    private fun CourtMarkingState.isRefused(): Boolean {
        val raw = RawInference(
            RawHeader(1, 30.0, 1, videoWidth, videoHeight, "test"),
            listOf(RawFrame(0, 0.0, null, emptyList(), emptyList())),
        )
        return selectPlayers(raw, toCourtKeypoints().toAnalysis())
            .all { RejectionReason.BAD_COURT in it.track.rejections }
    }

    @Test
    fun marks_the_analysis_refuses_are_noted_below_seven_pixels_too() {
        low.misfitNote.shouldBeNull()
        lowToo.misfitNote.shouldBeNull()
        for ((court, index, px) in listOf(
            Triple(low, 1, 20.0), Triple(low, 10, 20.0), Triple(lowToo, 10, 25.0), Triple(lowToo, 6, 25.0),
        )) {
            for (dy in listOf(px, -px)) {
                val s = court.moved(index, 0.0, dy)
                s.isRefused() shouldBe true
                s.markingError() shouldBeLessThan CourtMarkingSpec.MAX_MARKING_ERROR_PX
                s.misfitNote shouldBe CourtMarkingSpec.misfitNote(index)
            }
        }
    }

    @Test
    fun the_misfit_note_speaks_for_seven_pixels_or_a_refusal_and_for_nothing_else() {
        var refusedBelow = 0
        for (court in listOf(low, lowToo, idealMarks())) {
            for (index in 0 until CourtMarkingSpec.TOTAL) for (px in listOf(15.0, 20.0, 25.0, 30.0)) for (d in 0 until 16) {
                val s = court.moved(index, px * cos(d * PI / 8), px * sin(d * PI / 8))
                val above = s.markingError() > CourtMarkingSpec.MAX_MARKING_ERROR_PX
                val refused = s.isRefused()
                if (refused && !above) refusedBelow++
                s.misfitNote shouldBe if (above || refused) CourtMarkingSpec.misfitNote(index) else null
            }
        }
        // Without such cases the refusal is not tested.
        refusedBelow shouldBeGreaterThan 200
    }

    @Test
    fun a_net_that_does_not_run_across_the_picture_is_what_the_note_is_about() {
        // Filmed from beside the net post, 2 m up. The marks fit exactly, so no
        // point is off, and the analysis still cannot use them.
        val fromTheSide = marked(
            1444.1, 503.9, 1760.6, 599.7, 159.4, 599.7, 475.9, 503.9, 960.0, 503.9, 960.0, 599.7,
            1103.1, 503.9, 1196.6, 599.7, 816.9, 503.9, 723.4, 599.7, 1138.3, 540.0, 781.7, 540.0,
        )
        fromTheSide.isRefused() shouldBe true
        fromTheSide.markingError() shouldBeLessThan 0.1
        val note = "The net has to run across the picture. " +
            "Check its two points, or use a video filmed from behind the court."
        fromTheSide.misfitNote shouldBe note
        // The net decides which half each near/far pair is on. At 3 px it leans
        // the other way and turns them all round, which is a large error with
        // every point close to where it belongs.
        val leaning = fromTheSide.moved(4, 3.0, 0.0)
        leaning.isRefused() shouldBe true
        leaning.markingError() shouldBeGreaterThan CourtMarkingSpec.MAX_MARKING_ERROR_PX
        leaning.misfitNote shouldBe note
        // Both net points on one post.
        low.copy(points = low.points.toMutableList().also { it[5] = it[4] }).misfitNote shouldBe note
    }

    @Test
    fun the_misfit_is_measured_against_the_width_of_the_video() {
        // The same picture at a third of the size: the same marks, the same note.
        val small = withPointMoved(4, 80f).let { s ->
            CourtMarkingState(640, 360, points = s.points.map { CourtPoint(it.x / 3, it.y / 3) })
        }
        small.misfitNote shouldBe CourtMarkingSpec.misfitNote(4)
    }

    @Test
    fun the_misfit_note_ends_with_the_edit_that_fixes_the_marks() {
        val wrong = withPointMoved(4, 80f)
        val at = wrong.points[4]
        val picked = tap(wrong, at.x, at.y)
        picked.selected shouldBe 4
        picked.misfitNote shouldBe CourtMarkingSpec.misfitNote(4)
        val fixed = tap(picked, at.x - 80f, at.y)
        fixed.misfitNote.shouldBeNull()
        fixed.undo().misfitNote shouldBe CourtMarkingSpec.misfitNote(4)
    }

    @Test
    fun finder_copy_is_verbatim() {
        CourtMarkingSpec.FINDING shouldBe "Finding the court..."
        CourtMarkingSpec.FOUND_NOTE shouldBe
            "Found the court automatically. Check the lines sit on the court's lines; tap a point to move it."
        CourtMarkingSpec.NOT_FOUND_NOTE shouldBe
            "Couldn't find the court. Tap the four corners and the rest will be placed for you."
        CourtMarkingSpec.ALIGNING shouldBe "Lining the points up with the court..."
        CourtMarkingSpec.ALIGNED_NOTE shouldBe "Lined up with the court's lines. Check them; tap a point to move it."
        CourtMarkingSpec.ALIGN_FAILED_NOTE shouldBe "Couldn't line the points up. Tap the rest."
        CourtMarkingSpec.FIND_FAILED_NOTE shouldBe "Couldn't find the court. Your marks are unchanged."
        CourtMarkingSpec.FIND_COURT shouldBe "Find court"
        CourtMarkingSpec.moveInstruction(6) shouldBe "Tap the new spot for Service Near-Left"
    }

    @Test
    fun guide_copy_is_verbatim() {
        CourtMarkingSpec.GUIDE_ORDER shouldBe "Tap each court landmark in the order shown."
        CourtMarkingSpec.GUIDE_WHY shouldBe
            "Twelve points give precise homography for player tracking, speeds and zones. Pinch to zoom for accuracy."
    }

    @Test
    fun the_order_sentence_is_said_only_while_points_remain() {
        CourtMarkingSpec.guideLines(placedCount = 0) shouldBe
            listOf(CourtMarkingSpec.GUIDE_ORDER, CourtMarkingSpec.GUIDE_WHY)
        CourtMarkingSpec.guideLines(placedCount = 11) shouldBe
            listOf(CourtMarkingSpec.GUIDE_ORDER, CourtMarkingSpec.GUIDE_WHY)
        CourtMarkingSpec.guideLines(placedCount = 12) shouldBe listOf(CourtMarkingSpec.GUIDE_WHY)
    }

    @Test
    fun tap_radii_and_line_colour_are_pinned() {
        CourtMarkingSpec.SELECT_RADIUS shouldBe 22f
        CourtMarkingSpec.CANCEL_RADIUS shouldBe 6f
        CourtMarkingSpec.COURT_LINE_COLOR shouldBe 0xFFFF2D95
    }
}
