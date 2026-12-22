package com.badmintontracker.shared.exercises

import com.badmintontracker.analysis.geometry.Court
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DrillSceneTest {
    @Test
    fun perspective_keeps_left_right_and_depth_for_every_destination() {
        val front = projectCourt(VisualPoint(0f, 0f))
        val rear = projectCourt(VisualPoint(0f, (Court.LENGTH / 2).toFloat()))
        assertTrue(rear.x < front.x && front.x < 0.5f)
        assertTrue(rear.y > front.y)
        for (exercise in ExerciseCatalog.all) {
            val path = visualFor(exercise.id).courtPath ?: continue
            for (point in path.waypoints) {
                val p = projectCourt(point)
                val mirrored = projectCourt(mirroredCourtPoint(point, true))
                assertEquals(1f - p.x, mirrored.x, 0.00001f)
                assertEquals(p.y, mirrored.y)
                assertTrue(p.x in 0.05f..0.95f && p.y in 0.17f..0.94f)
            }
        }
    }

    @Test
    fun stroke_arrow_holds_its_direction_until_the_caption_advances() {
        for (exercise in ExerciseCatalog.all) {
            val path = visualFor(exercise.id).courtPath ?: continue
            val seq = path.sequence
            for (i in seq.stops) {
                val frame = seq.keyframes[i]
                if (frame.waypoint == path.baseMarker && frame.shot == ShuttleArc.NONE) continue
                val t = (seq.arrivals[i] + frame.holdMs + 20f) / seq.durationMs
                assertEquals(i, samplePoseMeta(seq, t).keyframeIndex)
                for (mirror in listOf(false, true)) {
                    val state = sampleCourtState(path, t, mirror)
                    val target = mirroredCourtPoint(requireNotNull(frame.waypoint), mirror)
                    assertEquals(target, state.activeRoute.last(), exercise.id)
                }
            }
        }
    }

    @Test
    fun serve_setup_keeps_the_shuttle_in_the_free_hand_without_an_outgoing_arrow() {
        val visual = visualFor("low-flick-serve-third-shot")
        val path = requireNotNull(visual.courtPath)
        for (i in visual.pose.hits) {
            val shot = visual.pose.keyframes[i].shot
            if (shot != ShuttleArc.SERVE && shot != ShuttleArc.FLICK_SERVE) continue
            for (mirror in listOf(false, true)) {
                val phase = visual.pose.phaseAt(i - 1)
                val pose = samplePose(visual.pose, phase, mirror)
                val offset = requireNotNull(pose.shuttle).position - pose.figure.wristL
                assertTrue(offset.length() < 0.05f && offset.y > 0f)
                val state = sampleCourtState(path, phase, mirror)
                assertTrue(state.activeRoute.all { (it - state.playerPosition).length() < 0.001f })
            }
        }
    }

    @Test
    fun library_previews_match_the_action_in_the_expanded_guide_for_either_hand() {
        for (mirror in listOf(false, true)) {
            val shadow = visualFor("base-mark-6-corner-shadow")
            val path = requireNotNull(shadow.courtPath)
            val court = drillCourt(path, sampleCourtState(path, 0f, mirror), mirror)
            assertEquals(court.map { it.points }, drillThumbnail(shadow.exerciseId, mirror).map { it.points })
            for ((id, index) in listOf("jump-smash-and-follow" to 3, "split-squat-endurance" to 1)) {
                val pose = visualFor(id).pose
                val action = samplePose(pose, pose.phaseAt(index), mirror)
                val guide = drillAthlete(action)
                val preview = drillThumbnail(id, mirror)
                assertEquals(guide.map { it.points }, preview.map { it.points }, id)
            }
        }
    }

    @Test
    fun all_native_drawing_commands_are_valid_at_every_milestone() {
        fun checkDrawing(shapes: List<DrillShape>) {
            assertTrue(shapes.isNotEmpty())
            for (shape in shapes) {
                assertTrue(shape.alpha in 0f..1f && shape.width >= 0f)
                assertTrue(shape.points.isNotEmpty() && shape.points.all { it.x.isFinite() && it.y.isFinite() })
                if (shape.points.size == 1) assertTrue(shape.radiusX > 0f && shape.radiusY > 0f)
                shape.gradient?.let { assertTrue((it.end - it.start).length() > 0f) }
            }
        }
        for (exercise in ExerciseCatalog.all) {
            val visual = visualFor(exercise.id)
            for (mirror in listOf(false, true)) {
                checkDrawing(drillThumbnail(exercise.id, mirror))
                for (i in visual.pose.keyframes.indices) {
                    val phase = visual.pose.phaseAt(i)
                    checkDrawing(drillAthlete(samplePose(visual.pose, phase, mirror)))
                    visual.courtPath?.let { checkDrawing(drillCourt(it, sampleCourtState(it, phase, mirror), mirror)) }
                }
            }
        }
    }
}
