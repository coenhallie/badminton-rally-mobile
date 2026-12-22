package com.badmintontracker.shared.exercises

import com.badmintontracker.analysis.geometry.Court
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.floats.shouldBeBetween
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlin.math.hypot
import kotlin.math.min
import kotlin.test.Test

class ExerciseVisualsTest {

    @Test
    fun every_catalog_exercise_has_a_matching_visual() {
        ExerciseCatalog.all.forEach { exercise ->
            val visual = visualFor(exercise.id)
            visual.exerciseId shouldBe exercise.id
            visual.pose.keyframes.size shouldBeGreaterThanOrEqual 2
            if (exercise.category == ExerciseCategory.ON_COURT) {
                val path = visual.courtPath.shouldNotBeNull()
                path.waypoints.size shouldBeGreaterThanOrEqual 3
            } else {
                visual.courtPath.shouldBeNull()
            }
        }
    }

    @Test
    fun all_joints_and_court_points_stay_within_valid_bounds_across_full_cycle() {
        val halfLength = (Court.LENGTH / 2.0).toFloat()
        val width = Court.WIDTH_DOUBLES.toFloat()

        ExerciseCatalog.all.forEach { exercise ->
            val visual = visualFor(exercise.id)
            visual.pose.keyframes.forEach { kf ->
                kf.label.isNotBlank() shouldBe true
                kf.figure.allBodyPoints().forEach { pt ->
                    pt.x.shouldBeBetween(0f, 1f, 1e-4f)
                    pt.y.shouldBeBetween(0f, 1f, 1e-4f)
                }
                val tip = kf.figure.racketTip
                if (exercise.category == ExerciseCategory.ON_COURT) {
                    val t = tip.shouldNotBeNull()
                    t.x.shouldBeBetween(0f, 1f, 1e-4f)
                    t.y.shouldBeBetween(0f, 1f, 1e-4f)
                    val len = hypot(t.x - kf.figure.wristR.x, t.y - kf.figure.wristR.y)
                    len.shouldBeBetween(0.12f, 0.28f, 1e-3f)
                } else if (tip != null) {
                    tip.x.shouldBeBetween(0f, 1f, 1e-4f)
                    tip.y.shouldBeBetween(0f, 1f, 1e-4f)
                    val len = hypot(tip.x - kf.figure.wristR.x, tip.y - kf.figure.wristR.y)
                    len.shouldBeBetween(0.12f, 0.28f, 1e-3f)
                }
            }

            // Include transitions, even on long multi-corner sequences.
            val count = (visual.pose.cycleSeconds * 60).toInt()
            for (step in 0 until count) {
                val p = step.toFloat() / count
                val sampled = samplePose(visual.pose, phase01 = p, mirrorX = false)
                sampled.figure.allBodyPoints().forEach { pt ->
                    pt.x.shouldBeBetween(0f, 1f, 1e-4f)
                    pt.y.shouldBeBetween(0f, 1f, 1e-4f)
                }
                sampled.equipment.forEach { stroke ->
                    for (pt in listOf(stroke.start, stroke.end)) {
                        pt.x.shouldBeBetween(0f, 1f, 1e-4f)
                        pt.y.shouldBeBetween(0f, 1f, 1e-4f)
                    }
                }
                sampled.figure.racketTip?.let { t ->
                    t.x.shouldBeBetween(0f, 1f, 1e-4f)
                    t.y.shouldBeBetween(0f, 1f, 1e-4f)
                }
            }

            visual.courtPath?.let { path ->
                path.baseMarker.x.shouldBeBetween(0f, width, 1e-3f)
                path.baseMarker.y.shouldBeBetween(0f, halfLength, 1e-3f)
                path.waypoints.forEach { pt ->
                    pt.x.shouldBeBetween(0f, width, 1e-3f)
                    pt.y.shouldBeBetween(0f, halfLength, 1e-3f)
                }
                path.shuttleStart?.let { s ->
                    s.x.shouldBeBetween(0f, width, 1e-3f)
                    s.y.shouldBeBetween(0f, halfLength, 1e-3f)
                }
                path.shuttleEnd?.let { e ->
                    e.x.shouldBeBetween(0f, width, 1e-3f)
                    e.y.shouldBeBetween(0f, halfLength, 1e-3f)
                }
                val courtState = sampleCourtState(path, phase01 = 0.37f, mirrorX = false)
                courtState.playerPosition.x.shouldBeBetween(0f, width, 1e-3f)
                courtState.playerPosition.y.shouldBeBetween(0f, halfLength, 1e-3f)
                courtState.smoothRoute.forEach { rp ->
                    rp.x.shouldBeBetween(0f, width, 1e-3f)
                    rp.y.shouldBeBetween(0f, halfLength, 1e-3f)
                }
            }
        }
    }

    @Test
    fun both_views_use_one_clock_and_six_corner_drills_visit_all_six() {
        ExerciseCatalog.all.forEach { drill ->
            val visual = visualFor(drill.id)
            val path = visual.courtPath ?: return@forEach
            path.cycleSeconds shouldBe visual.pose.cycleSeconds
            if ("6-corner" in drill.id) {
                (path.waypoints.toSet() - path.baseMarker).size shouldBe 6
            }
        }
    }

    @Test
    fun weight_bearing_feet_do_not_skate_and_torsos_do_not_flip_between_sides() {
        for (id in listOf("split-squat-endurance", "bulgarian-split-squat", "spanish-squat-patellar-hold",
            "towel-wringers-pinch-grip", "rotational-core-chop", "copenhagen-adductor-hold")) {
            val sequence = visualFor(id).pose
            val start = sequence.keyframes.first().figure
            repeat(100) {
                val pose = samplePose(sequence, it / 100f, false).figure
                pose.ankleR shouldBe start.ankleR
                pose.ankleL shouldBe start.ankleL
                (pose.shoulderR.x - pose.shoulderL.x) shouldBeGreaterThan 0.04f
            }
        }
    }

    @Test
    fun fk_interpolation_preserves_racket_and_arm_length_mid_swing() {
        val visual = visualFor("clear-to-base-multi-shuttle")
        val contact = visual.pose.keyframes.indexOfFirst { it.shot == ShuttleArc.OVERHEAD_CLEAR }
        val load = visual.pose.keyframes[contact - 1].figure
        val strike = visual.pose.keyframes[contact].figure
        val minRacketLen = min(
            hypot(load.racketTip!!.x - load.wristR.x, load.racketTip.y - load.wristR.y),
            hypot(strike.racketTip!!.x - strike.wristR.x, strike.racketTip.y - strike.wristR.y),
        )
        val halfSwing = visual.pose.keyframes[contact].travelMs * 0.5f / visual.pose.durationMs
        val midSwing = samplePose(visual.pose, visual.pose.phaseAt(contact) - halfSwing, false)
        val midRacketLen = hypot(
            midSwing.figure.racketTip!!.x - midSwing.figure.wristR.x,
            midSwing.figure.racketTip.y - midSwing.figure.wristR.y,
        )
        midRacketLen shouldBeGreaterThan (minRacketLen * 0.95f)
        midSwing.racketTrail.isNotEmpty() shouldBe true
    }

    @Test
    fun shuttle_flight_and_airborne_shadow_factor_fire_for_appropriate_drills() {
        val jumpSmash = visualFor("jump-smash-and-follow")
        val hits = jumpSmash.pose.keyframes.indices.filter { jumpSmash.pose.keyframes[it].shot != ShuttleArc.NONE }
        hits shouldHaveSize 2
        val smash = hits.first()
        fun step(i: Int) = samplePose(jumpSmash.pose, jumpSmash.pose.phaseAt(i), false)
        step(0).airborneFactor shouldBe 0f
        val tuck = step(smash - 1)
        tuck.airborneFactor shouldBeGreaterThan 0.5f

        val impact = step(smash)
        impact.airborneFactor shouldBeGreaterThan 0.5f
        step(smash + 1).airborneFactor shouldBe 0f
        step(smash + 1).floorRipple.shouldNotBeNull()
        val shuttle = impact.shuttle.shouldNotBeNull()
        shuttle.alpha shouldBeGreaterThan 0.5f
        shuttle.impactFlash shouldBeGreaterThan 0.2f

        // Off-court exercise has no shuttle and is firmly grounded at keyframe 0.
        val squat = visualFor("split-squat-endurance")
        val squatTop = samplePose(squat.pose, phase01 = 0.02f, mirrorX = false)
        squatTop.shuttle.shouldBeNull()
        squatTop.airborneFactor shouldBe 0f
    }

    @Test
    fun samplePose_interpolates_wraps_and_mirrors_for_left_hand() {
        val visual = visualFor("forecourt-lunge-net-kill")
        val phase = visual.pose.phaseAt(visual.pose.keyframes.indexOfFirst { it.shot == ShuttleArc.SMASH }) - 0.02f
        val right = samplePose(visual.pose, phase01 = phase, mirrorX = false)
        val left = samplePose(visual.pose, phase01 = phase, mirrorX = true)

        right.label.isNotBlank() shouldBe true
        left.label shouldBe right.label
        left.keyframeIndex shouldBe right.keyframeIndex
        left.keyframeCount shouldBe right.keyframeCount
        left.figure.head.x.shouldBeBetween(1f - right.figure.head.x - 1e-4f, 1f - right.figure.head.x + 1e-4f, 1e-5f)
        left.figure.head.y.shouldBeBetween(right.figure.head.y - 1e-4f, right.figure.head.y + 1e-4f, 1e-5f)
        val rightTip = right.figure.racketTip.shouldNotBeNull()
        val leftTip = left.figure.racketTip.shouldNotBeNull()
        leftTip.x.shouldBeBetween(1f - rightTip.x - 1e-4f, 1f - rightTip.x + 1e-4f, 1e-5f)
        val rightShuttle = right.shuttle.shouldNotBeNull()
        val leftShuttle = left.shuttle.shouldNotBeNull()
        leftShuttle.position.x.shouldBeBetween(
            1f - rightShuttle.position.x - 1e-4f,
            1f - rightShuttle.position.x + 1e-4f,
            1e-5f,
        )

        // Phase outside [0, 1] wraps cleanly without throwing or NaN.
        val wrapped = samplePose(visual.pose, phase01 = phase + 1f, mirrorX = false)
        wrapped.figure.head.x.shouldBeBetween(right.figure.head.x - 1e-4f, right.figure.head.x + 1e-4f, 1e-5f)
        val negative = samplePose(visual.pose, phase01 = phase - 1f, mirrorX = false)
        negative.figure.head.x.shouldBeBetween(right.figure.head.x - 1e-4f, right.figure.head.x + 1e-4f, 1e-5f)
    }

    @Test
    fun sampleCourtState_traces_curved_waypoints_shuttle_and_mirrors_across_centre_line() {
        val path = visualFor("drop-and-follow-net-attack").courtPath.shouldNotBeNull()
        val rightState = sampleCourtState(path, phase01 = 0.25f, mirrorX = false)
        val leftState = sampleCourtState(path, phase01 = 0.25f, mirrorX = true)

        val width = Court.WIDTH_DOUBLES.toFloat()
        leftState.playerPosition.x.shouldBeBetween(
            width - rightState.playerPosition.x - 1e-3f,
            width - rightState.playerPosition.x + 1e-3f,
            1e-4f,
        )
        leftState.playerPosition.y.shouldBeBetween(
            rightState.playerPosition.y - 1e-3f,
            rightState.playerPosition.y + 1e-3f,
            1e-4f,
        )
        rightState.playerTrail shouldHaveSize 6
        rightState.shuttlePosition.shouldNotBeNull()
        leftState.shuttlePosition.shouldNotBeNull()

        val mirroredPath = mirroredCourtPoints(path.waypoints, mirrorX = true)
        mirroredPath shouldHaveSize path.waypoints.size
    }

    @Test
    fun seeking_every_step_aligns_caption_athlete_court_and_actual_string_contact() {
        for (exercise in ExerciseCatalog.all) {
            val visual = visualFor(exercise.id)
            val seq = visual.pose
            for ((i, frame) in seq.keyframes.withIndex()) {
                val phase = seq.phaseAt(i)
                samplePoseMeta(seq, phase) shouldBe PosePhaseMeta(i, seq.keyframes.size, frame.label)
                for (mirror in listOf(false, true)) {
                    val pose = samplePose(seq, phase, mirror)
                    pose.keyframeIndex shouldBe i
                    pose.figure shouldBe if (mirror) mirrorFigure(frame.figure) else frame.figure
                    val court = visual.courtPath?.let { sampleCourtState(it, phase, mirror) }
                    frame.waypoint?.let {
                        court.shouldNotBeNull().playerPosition shouldBe mirroredCourtPoint(it, mirror)
                    }
                    if (frame.shot != ShuttleArc.NONE) {
                        val shuttle = pose.shuttle.shouldNotBeNull()
                        val tip = pose.figure.racketTip.shouldNotBeNull()
                        val hand = pose.figure.wristR
                        val x = hand.x + (tip.x - hand.x) * 0.77f
                        val y = hand.y + (tip.y - hand.y) * 0.77f
                        hypot(shuttle.position.x - x, shuttle.position.y - y).shouldBeBetween(0f, 0.0001f, 1e-5f)
                        shuttle.impactFlash shouldBeGreaterThan 0.99f
                        if (court != null) court.shuttlePosition shouldBe court.playerPosition
                    }
                }
            }
        }
    }

    @Test
    fun destination_cues_match_mirrored_corners_and_return_to_base() {
        val path = visualFor("base-mark-6-corner-shadow").courtPath.shouldNotBeNull()
        val sequence = path.sequence
        val firstLunge = sequence.stops[1]
        path.destinationLabel(firstLunge, false) shouldBe "Front right"
        path.destinationLabel(firstLunge, true) shouldBe "Front left"
        path.destinationLabel(firstLunge + 1, true) shouldBe "Base"
        path.destinationLabel(sequence.keyframes.lastIndex, false) shouldBe "Base"
    }

    @Test
    fun scissor_kick_changes_the_leading_foot_and_the_flick_rises_above_the_low_serve() {
        val kick = visualFor("around-the-head-scissor-kick").pose
        val contact = kick.hits.single()
        val before = kick.keyframes[contact - 1].figure
        val after = kick.keyframes[contact + 1].figure
        before.ankleL.x shouldBeGreaterThan before.ankleR.x
        after.ankleR.x shouldBeGreaterThan after.ankleL.x
        val serve = visualFor("low-flick-serve-third-shot").pose
        fun heightAfter(shot: ShuttleArc): Float {
            val hit = serve.keyframes.indexOfFirst { it.shot == shot }
            val phase = serve.phaseAt(hit) + 300f / serve.durationMs
            return 1f - samplePose(serve, phase, false).shuttle.shouldNotBeNull().position.y
        }
        heightAfter(ShuttleArc.FLICK_SERVE) shouldBeGreaterThan heightAfter(ShuttleArc.SERVE)
    }

    @Test
    fun timed_lowers_and_ground_contact_follow_the_exercise_cues() {
        val squat = visualFor("split-squat-endurance").pose
        squat.keyframes[1].travelMs shouldBe 2000
        val calf = visualFor("eccentric-calf-ankle-control").pose
        calf.keyframes[0].travelMs shouldBe 3000
        val high = samplePose(calf, calf.phaseAt(1), false)
        high.airborneFactor shouldBe 0f
        high.heelLift shouldBeGreaterThan 0.05f
        val rope = visualFor("jump-rope-intervals").pose
        val jump = samplePose(rope, rope.phaseAt(1), false)
        jump.equipment.maxOf { it.end.y } shouldBeGreaterThan jump.figure.ankleR.y
    }

    @Test
    fun visual_labels_have_no_em_dashes_or_player_pronouns() {
        val pronounRegex = Regex("""\b(he|she|his|her|they|their)\b""", RegexOption.IGNORE_CASE)
        ExerciseCatalog.all.forEach { exercise ->
            visualFor(exercise.id).pose.keyframes.forEach { kf ->
                kf.label.contains('\u2014') shouldBe false
                pronounRegex.containsMatchIn(kf.label) shouldBe false
            }
        }
    }
}
