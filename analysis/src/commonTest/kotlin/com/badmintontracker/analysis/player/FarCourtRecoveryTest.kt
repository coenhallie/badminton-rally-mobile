package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.camera.*
import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.raw.*
import kotlin.test.*

class FarCourtRecoveryTest {
    private val marks = COURT_KEYPOINT_POSITIONS.map { Point(200+100*it.x, 100+55*it.y) }.let {
        CourtKeypoints(it[0],it[1],it[2],it[3],it[4],it[5],it[6],it[7],it[8],it[9],it[10],it[11])
    }
    private fun person(x: Float, y: Float) = RawPerson(
        RawBox(0,.9f,x-15,y-100,x+15,y),
        List(17){ RawKeypoint(x,if(it>=15)y else y-50,.92f) }
    )
    private val near = person(480f,665f)
    private val far = person(450f,274f)
    private val input = RawInference(RawHeader(2,25.0,10,1200,960,"test"),
        List(10) { i -> RawFrame(i, i*.04, null,emptyList(),if(i in 2..7)listOf(near) else listOf(near,far)) })
    private fun candidate(x: Double, y: Double) = PosePerson(.96f,
        List(17){ Point(x,if(it>=15)y else y-50) }, List(17){.95f})

    @Test fun zoomOnlyMissingTimesAndKeepTheOriginalNearPlayer() {
        val recovery = FarCourtRecovery(input,marks)
        assertTrue(recovery.needed)
        assertNull(recovery.cropFor(0,0.0))
        assertNull(recovery.cropFor(3,.16))
        for (i in 2..7) {
            val crop = assertNotNull(recovery.cropFor(i,i*.04))
            assertTrue(crop.left < 200 && crop.left+crop.width>810)
            assertEquals(0,crop.top)
            assertTrue(crop.height in 470..550)
            recovery.accept(i,i*.04,listOf(
                candidate(450.0-crop.left,274.0-crop.top),
                candidate(480.0-crop.left,484.0-crop.top),
                candidate(1120.0-crop.left,270.0-crop.top)))
        }
        val out = recovery.result()
        assertEquals(2,out.frames[3].persons.size)
        val tracks = selectPlayers(out,marks)
        assertEquals(selectPlayers(input,marks)[0],tracks[0])
        assertEquals(10,tracks[1].poses.size)
        assertEquals(450.0, tracks[1].poses[3].keypoints[15].x)
        assertFalse(FarCourtRecovery(out,marks).needed)
    }

    private fun stationary(sideX: Float, count: Int = 110, depth: Float = 408f): RawInference {
        return input.copy(
            header = input.header.copy(totalFrames = count),
            frames = List(count) { i ->
                RawFrame(i, i / 25.0, null, emptyList(), listOf(near, person(sideX, depth)))
            },
        )
    }

    @Test fun persistentPersonBeyondEitherPostCannotMaskTheFarPlayer() {
        for (x in listOf(58f, 960f)) {
            val raw = stationary(x)
            val initial = selectPlayers(raw, marks)
            assertEquals(raw.frames.size, initial.first().poses.size)
            assertTrue(initial.last().poses.isEmpty())
            assertEquals(raw.frames.size, initial.last().track.rejections[RejectionReason.NOT_ON_PATH])
            val recovery = FarCourtRecovery(raw, marks)
            assertTrue(recovery.needed)
            for ((i, frame) in raw.frames.withIndex()) {
                val crop = assertNotNull(recovery.cropFor(i, frame.timestamp))
                recovery.accept(i, frame.timestamp, listOf(candidate(450.0 - crop.left, 274.0 - crop.top)))
            }
            val tracked = selectPlayers(recovery.result(), marks)
            assertEquals(initial.first(), tracked.first())
            assertEquals(raw.frames.size, tracked.last().poses.size)
            assertTrue(tracked.last().poses.all { it.keypoints[15].x == 450.0 })
        }
    }

    @Test fun preserveBriefSidelineVisitsAndPositionsAwayFromTheNet() {
        for (raw in listOf(stationary(960f, 20), stationary(960f, depth = 205f), stationary(840f))) {
            assertEquals(raw.frames.size, selectPlayers(raw, marks).last().poses.size)
        }
    }

    @Test fun useDistinctTimesAndPreserveMovementBesideThePost() {
        val raw = stationary(960f)
        val longVisit = raw.copy(frames = raw.frames.mapIndexed { i, f ->
            f.copy(persons = listOf(near, person(960f, if ((i / 10) % 2 == 0) 368f else 460f)))
        })
        assertTrue(selectPlayers(longVisit, marks).last().poses.size > 60)
        val repeated = raw.copy(frames = raw.frames.map { it.copy(timestamp = 1.0) })
        assertEquals(raw.frames.size, selectPlayers(repeated, marks).last().poses.size)
    }

    @Test fun followsPanAndSuppressesLostCameraOrInvalidMarks() {
        val pan = listOf(listOf(1.0,0.0,90.0),listOf(0.0,1.0,0.0),listOf(0.0,0.0,1.0))
        val shifted = input.copy(camera=CameraMotion(0.0,input.frames.map { CameraSample(it.timestamp,pan) }))
        val recovery = FarCourtRecovery(shifted,marks)
        val crop = assertNotNull(recovery.cropFor(3,.12))
        assertEquals(229,crop.left)
        assertNull(FarCourtRecovery(input.copy(camera=CameraMotion(0.0,emptyList())),marks).cropFor(3,.12))
        assertFalse(FarCourtRecovery(input,marks.copy(netRight=marks.netLeft)).needed)
    }

    private fun calibrationSource(count: Int = 501, feet: Float = 274f): RawInference {
        val original = stationary(450f, count, feet)
        // The full-frame shoulders are 100 px above the feet. Frame 17 needs ordinary recovery.
        val large = person(450f, feet).copy(keypoints = person(450f, feet).keypoints.mapIndexed { i, k ->
            if (i == 5 || i == 6) k.copy(y = feet - 100f) else k
        })
        return original.copy(frames = original.frames.mapIndexed { i, f ->
            f.copy(persons = if (i == 17) listOf(near) else listOf(near,large))
        })
    }

    private fun feedPairs(
        source: RawInference, shift: (Int) -> Double, x: Double = 450.0,
        duplicate: Boolean = false, feet: Double = 274.0,
    ): RawInference {
        val pass = FarCourtRecovery(source, marks)
        for (i in source.frames.indices step 50) {
            val t = source.frames[i].timestamp
            val box = pass.cropFor(i, t) ?: continue
            val pose = candidate(x - box.left, feet + shift(i) - box.top)
            val matched = pose.copy(keypoints = pose.keypoints.mapIndexed { j, p ->
                if (j == 5 || j == 6) p.copy(y = feet - 100 - box.top) else p
            })
            pass.accept(i, t, if (duplicate) listOf(matched, matched) else listOf(matched))
        }
        return pass.result()
    }

    @Test fun sparsePairedCropsCorrectOnlyTheSelectedFarAnkles() {
        val raw = calibrationSource()
        val pass = FarCourtRecovery(raw, marks)
        val checks = raw.frames.indices.filter { pass.cropFor(it, it / 25.0) != null }
        assertEquals((raw.frames.indices step 50).toSet() + 17, checks.toSet())
        assertNull(pass.cropFor(50, 2.04))
        val out = feedPairs(raw, { if (it == 100) -6.0 else 3.0 })
        val person = out.frames[77].persons[1]
        assertEquals(277f, person.keypoints[15].y)
        assertEquals(277f, person.keypoints[16].y)
        assertEquals(274f, raw.frames[77].persons[1].keypoints[15].y)
        assertEquals(raw.frames[77].persons[1].keypoints.take(15), person.keypoints.take(15))
        assertEquals(raw.frames.map { it.persons.first() }, out.frames.map { it.persons.first() })
        assertEquals(raw.frames.map { it.persons.size }, out.frames.map { it.persons.size })
        assertEquals(out, passThrough(out))
    }

    @Test fun correctAFarPlayerAtTheFrontOfTheCourtButNobodyOnTheNet() {
        fun ankleAt(courtY: Double): Float {
            val feet = 100 + 55 * courtY
            val out = feedPairs(calibrationSource(feet = feet.toFloat()), { 3.0 }, feet = feet)
            return out.frames[77].persons[1].keypoints[15].y - feet.toFloat()
        }
        assertEquals(3f, ankleAt(6.1), .001f)
        assertEquals(0f, ankleAt(6.4), .001f)
    }

    private fun passThrough(input: RawInference) = FarCourtRecovery(input, marks).result()

    @Test fun uninterruptedLocalAgreementSurvivesConflictingDistantChecks() {
        val raw = calibrationSource(801)
        val out = feedPairs(raw, { if (it in 250..500) 5.0 else -2.0 })
        fun ankle(i: Int) = out.frames[i].persons[1].keypoints[15].y
        assertEquals(278f, ankle(375))
        assertEquals(274f, ankle(249))
        assertEquals(274f, ankle(501))
        // A sudden change of calibration alone must not look like a step.
        for (i in 250..501) assertTrue(kotlin.math.abs(ankle(i) - ankle(i-1)) <= .33f)
        assertEquals(raw.frames[375].persons[0], out.frames[375].persons[0])
    }

    @Test fun localAgreementNeedsSixConsecutiveChecksInOneView() {
        val raw = calibrationSource(801)
        assertEquals(raw, feedPairs(raw, { if (it in 250..450) 4.0 else -2.0 }))
        // The 20 px offset fails matching, leaving six positives with a hole.
        for (bad in listOf(-2.0, 20.0)) {
            assertEquals(raw, feedPairs(raw, { if (it == 350) bad else if (it in 200..500) 4.0 else -2.0 }))
        }
        val split = raw.copy(frames = raw.frames.mapIndexed { i, f ->
            if (i < 375) f else f.copy(timestamp = f.timestamp + 1)
        })
        assertEquals(split, feedPairs(split, { if (it in 250..500) 4.0 else -2.0 }))
        assertEquals(raw, feedPairs(raw, {
            if (it !in 250..500) -2.0 else if (it % 100 == 0) 1.5 else 9.0
        }))
    }

    @Test fun neitherSingularCameraMotionNorLateProbesCanBridgeTwoShortRuns() {
        val raw = calibrationSource(801)
        val identity = List(3) { r -> List(3) { c -> if (r == c) 1.0 else 0.0 } }
        val singular = identity.map { identity.first() }
        val cut = raw.copy(camera = CameraMotion(0.0, raw.frames.map {
            CameraSample(it.timestamp, if (it.frame == 375) singular else identity)
        }))
        val late = raw.copy(frames = raw.frames.mapIndexed { i, f ->
            f.copy(timestamp = f.timestamp + (i - 350).coerceIn(0, 50) * .02)
        })
        for (clip in listOf(cut, late)) {
            assertEquals(clip, feedPairs(clip, { if (it in 250..500) 3.0 else -2.0 }))
        }
    }

    @Test fun ignoreShortViewsAndConflictingScalesAndLimitCorrection() {
        val raw = calibrationSource()
        val split = raw.copy(frames = raw.frames.mapIndexed { i, f ->
            f.copy(timestamp = f.timestamp + i / 170 * 1.0)
        })
        assertEquals(split, feedPairs(split, { 3.0 }))
        val varying = feedPairs(raw, { if (it % 100 == 0) 1.5 else 9.0 })
        assertEquals(raw, varying)
        val clamped = feedPairs(raw, { 8.0 })
        assertEquals(278f, clamped.frames[95].persons[1].keypoints[15].y)
        val brief = FarCourtRecovery(calibrationSource(201), marks)
        assertNull(brief.cropFor(0, 0.0))
    }

    @Test fun requireRecurringUnambiguousBiasAndPreserveCompleteTracks() {
        val raw = calibrationSource()
        assertEquals(raw, feedPairs(raw, { if (it % 100 == 0) 4.0 else -4.0 }))
        assertEquals(raw, feedPairs(raw, { 3.0 }, x = 510.0))
        assertEquals(raw, feedPairs(raw, { 3.0 }, duplicate = true))
        val short = calibrationSource(201)
        assertEquals(short, feedPairs(short, { 3.0 }))
        val complete = raw.copy(frames = raw.frames.map { it.copy(persons = raw.frames.first().persons) })
        assertFalse(FarCourtRecovery(complete, marks).needed)
        assertEquals(complete, feedPairs(complete, { 3.0 }))
    }

    @Test fun nearlyIdenticalCropsDoNotOutvoteSixClearDisplacements() {
        val raw = calibrationSource(451)
        fun trial(shift: Double, weak: Double) = feedPairs(raw, { i ->
            when (i % 250) {
                150 -> weak
                200 -> -3.0
                else -> shift
            }
        })
        // Six strong, two indistinguishable and two opposing readings.
        val result = trial(3.0, .5)
        assertEquals(277f, result.frames[225].persons[1].keypoints[15].y)
        assertEquals(raw, trial(3.0, -2.5))
        assertEquals(raw, trial(1.5, .5))
    }

    @Test fun recordingEndsCanUseOneMoreConsistentProbeButNeverExtrapolateIndefinitely() {
        val raw = calibrationSource(651)
        fun sparse(first: Double) = feedPairs(raw, { i ->
            if (i == 0) first else if (i <= 500 && i % 100 == 0) 3.0 else 20.0
        })
        val result = sparse(3.0)
        fun ankle(i: Int) = result.frames[i].persons[1].keypoints[15].y
        assertEquals(277f, ankle(25))
        // No evidence past the last paired detection at 20 s.
        assertEquals(274f, ankle(650))
        assertEquals(raw, sparse(20.0))
    }

    @Test fun uninterruptedRunTakesPriorityOverAnEstimateWithNeutralReadings() {
        val raw = calibrationSource(601)
        val shifts = listOf(.5, .5, -1.5, 4.0, 4.0, 4.0, 4.0, 4.0, 4.0, -1.5, 2.5, 2.5, .5)
        val out = feedPairs(raw, { shifts[it / 50] })
        assertEquals(278f, out.frames[300].persons[1].keypoints[15].y)
    }

    @Test fun edgeSupportIsSymmetricAndCannotCrossACutOrAnOpposingCheck() {
        val raw = calibrationSource(501)
        fun probes(input: RawInference, first: Double) = feedPairs(input, { i ->
            if (i == 0) first else if (i % 100 == 0) 3.0 else 20.0
        })
        val consistent = probes(raw, 3.0)
        assertEquals(277f, consistent.frames.last().persons[1].keypoints[15].y)
        assertEquals(274f, probes(raw, -3.0).frames.last().persons[1].keypoints[15].y)
        val cut = raw.copy(frames = raw.frames.mapIndexed { i, f ->
            if (i == 0) f else f.copy(timestamp = f.timestamp + .8)
        })
        assertEquals(cut, probes(cut, 3.0))
    }
}
