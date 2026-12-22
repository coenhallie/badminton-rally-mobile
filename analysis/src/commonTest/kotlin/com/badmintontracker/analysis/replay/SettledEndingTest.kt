package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.raw.*
import kotlin.math.sin
import kotlin.test.*

class SettledEndingTest {
    private val view = COURT_KEYPOINT_POSITIONS.map {
        val z = it.y - 6.7
        val d = 13 - 12 * z / 13
        Point(960 + 1200 * (it.x - 3.05) / d, 540 + 1200 * 5 * z / (13 * d))
    }.let { ReplayCamera.calibrate(CourtKeypoints(it[0],it[1],it[2],it[3],it[4],it[5],
        it[6],it[7],it[8],it[9],it[10],it[11]),1920,1080)!! }
    private val clock = DoubleArray(201) { it / 25.0 }
    private val fitted = ReplayRally(1.0,2.0,1.0)
    private fun players(moving: Boolean = true) = CourtSide.entries.map { side ->
        val samples = clock.mapIndexed { i,t ->
            val x = if (moving) sin(t*3) else 0.0
            PlayerSample(i+1,Point(3.05+x,if (side == CourtSide.NEAR) 10.2 else 3.2))
        }
        PlayerSelection(side,PlayerTrack(samples,samples.size,emptyMap()),emptyList())
    }

    private fun input(
        missing: IntRange = IntRange.EMPTY, broken: Int = -1, stop: Boolean = true, wrongBox: Boolean = false,
    ): RawInference {
        val frames = clock.mapIndexed { i,t ->
            val y = when {
                i < 50 -> 600 - (50-i)*8
                i < 60 -> 600 - (i-50)*14
                i < 90 -> 460 + (i-60)*10
                !stop -> 760 + (i-90)*10
                else -> 760 + (i%2)*2
            }.toFloat()
            val x = 910f + (i.coerceAtMost(90)-60)*2
            val bx = if (wrongBox) x + 160 else x
            val box = RawBox(2,.72f,bx-4,y-4,bx+4,y+4)
            val shuttle = RawShuttle(x,y,1f,true).takeUnless { i in missing }
            RawFrame(i+1,t,shuttle,listOf(box),emptyList())
        }
        val motion = CameraMotion(0.0, clock.mapIndexed { i,t ->
            CameraSample(t,listOf(listOf(1.0,0.0,0.0),listOf(0.0,if (i == broken) 0.0 else 1.0,0.0),
                listOf(0.0,0.0,1.0)))
        })
        return RawInference(RawHeader(2,25.0,frames.size,1920,1080,"settling"),frames,motion)
    }

    @Test fun aMeasuredDescentCanContinuePastTheLastFitWithoutAFaultOrInventedMarker() {
        val raw = input(missing = 54..58)
        val review = raw.reviewSettledEndings(listOf(fitted),players(),view).single()
        assertEquals(3.6, review.end, .12)
        assertEquals(review.end-1.75,review.review,.001)
        assertEquals(review.end,review.action?.end)
        assertNull(review.action?.cue)
        assertTrue(review.contacts.isEmpty())
        assertTrue(raw.videoShuttles(listOf(review)).any { it.index in 70..85 })
        assertTrue(raw.videoShuttles(listOf(review)).none { it.index in 54..58 })
    }

    @Test fun neitherTheAbsenceOfEvidenceNorAVisibleCameraCutCanExtendTheEnding() {
        fun unchanged(raw: RawInference, both: List<PlayerSelection> = players()) {
            assertEquals(fitted,raw.reviewSettledEndings(listOf(fitted),both,view).single())
        }
        unchanged(input(wrongBox = true))
        unchanged(input(missing = 51..74))
        unchanged(input(stop = false))
        unchanged(input(broken = 66))
        unchanged(input(),players(false))
        unchanged(input(),players().take(1))
        unchanged(input(), players().map { p ->
            if (p.side == CourtSide.NEAR) p else p.copy(track = p.track.copy(
                samples = p.track.samples.map { it.copy(courtPosition = Point(3.0, 9.0)) }))
        })
        val raw = input()
        unchanged(raw.copy(frames = raw.frames.map { it.copy(boxes = emptyList()) }))
    }

    @Test fun preserveEarlierEvidenceAndDoNotBorrowObservationsFromAnotherReview() {
        val raw = input()
        val checked = fitted.copy(action = RallyAction(1.0,2.0,cue = EndingCue(EndingKind.SIDELINE,2.0)))
        assertEquals(checked,raw.reviewSettledEndings(listOf(checked),players(),view).single())
        val returned = fitted.copy(action = RallyAction(1.0,2.0,returnTime = 1.55))
        assertEquals(returned,raw.reviewSettledEndings(listOf(returned),players(),view).single())
        val later = ReplayRally(3.4,4.0,3.4)
        assertEquals(fitted,raw.reviewSettledEndings(listOf(fitted,later),players(),view).first())
    }

    private fun withPixels(path: (Int) -> Point?): RawInference {
        val raw = input()
        return raw.copy(frames = raw.frames.mapIndexed { i,f ->
            val p = path(i)
            if (p == null) f.copy(shuttle = null, boxes = emptyList()) else {
                val x = p.x.toFloat()
                val y = p.y.toFloat()
                f.copy(shuttle = RawShuttle(x,y,1f,true),boxes = listOf(RawBox(2,.75f,x-4,y-4,x+4,y+4)))
            }
        })
    }

    @Test fun aSlowApexCannotEndPlayBeforeTheDescent() {
        val raw = withPixels { i ->
            val offset = (i-80).toDouble()
            // The two ends of this arc are close in space. The shuttle
            // is still travelling, and the recording cuts off before rest.
            Point(960.0,460.0 + .4*offset*offset)
        }
        assertEquals(fitted,raw.reviewSettledEndings(listOf(fitted),players(),view).single())
    }

    @Test fun reviewStopsNearArrivalEvenIfTheShuttleSlidesBeforeItSettles() {
        val raw = withPixels { i ->
            Point(950.0 + (i-88).coerceIn(0,22)*2.0, 700.0 + 10*(i-88).coerceAtMost(0))
        }
        val review = raw.reviewSettledEndings(listOf(fitted),players(),view).single()
        assertEquals(3.52,review.end,.12)
    }

    @Test fun aLateRushToTheNetIsReviewedToItsEndLikeAnyOtherPlay() {
        fun review(depth: Double): ReplayRally {
            val selections = players().map { p ->
                if (p.side == CourtSide.FAR) p else {
                    val samples = p.track.samples.mapIndexed { i, sample ->
                        val y = if (i >= 84) depth else minOf(10.2, 7.0 + .16*(83-i))
                        sample.copy(courtPosition = Point(sample.courtPosition.x,y))
                    }
                    p.copy(track = p.track.copy(samples = samples))
                }
            }
            return input().reviewSettledEndings(listOf(fitted),selections,view).single()
        }
        // The shoes came no closer than 0.26 m in the recordings.
        val late = review(6.7 + .26)
        assertEquals(3.6,late.end,.12)
        assertEquals(late.end,late.action?.end)
        // On the net itself, or beyond it, is not a place to play from.
        assertEquals(fitted,review(6.74))
        assertEquals(fitted,review(6.2))
    }

    @Test fun aShallowApproachStillTravellingUpTheImageIsNotASlide() {
        val raw = withPixels { i ->
            val t = (i-96).coerceAtMost(0)
            Point(980.0 - 6*t, 488.0 - t)
        }
        val review = raw.reviewSettledEndings(listOf(fitted),players(),view).single()
        assertEquals(3.84,review.end,.16)
    }

    @Test fun aClearLeavingTheTopOfTheImageNeedsAConsistentReentryAndDescent() {
        fun clear(entryX: Double = 840.0, entryY: Double = 12.0, broken: Int = -1,
                  boxes: IntRange = 0..200, shift: Double = 0.0): ReplayRally {
            val raw = withPixels { i ->
                when (i) {
                    in 97..101 -> Point(960.0-6*(i-97), listOf(410.0,270.0,158.0,68.0,14.0)[i-97])
                    in 102..139 -> null
                    in 140..200 -> {
                        val j = minOf(i-140,36)
                        Point(entryX-j, entryY+21*j)
                    }
                    else -> Point(945.0,530.0 + 115*sin((i-50)*.15))
                }?.let { Point(it.x, it.y + shift) }
            }
            val motion = if (shift == 0.0) input(broken = broken).camera else
                CameraMotion(0.0, clock.map { t -> CameraSample(t, listOf(
                    listOf(1.0,0.0,0.0), listOf(0.0,1.0,shift), listOf(0.0,0.0,1.0))) })
            val observed = raw.copy(camera = motion,
                frames = raw.frames.mapIndexed { i,f -> if (i in boxes) f else f.copy(boxes = emptyList()) })
            val result = observed.reviewSettledEndings(listOf(fitted),players(),view).single()
            assertTrue(observed.videoShuttles(listOf(result)).none { it.index in 102..139 })
            return result
        }
        val result = clear()
        assertEquals(7.04,result.end,.12)
        assertNull(result.action?.cue)
        assertEquals(fitted,clear(entryX = 1500.0))
        assertEquals(fitted,clear(entryX = 1080.0))
        assertEquals(fitted,clear(entryY = 200.0))
        // The shuttle must actually leave the image. Camera stabilization
        // can put an interior detection on the reference frame's top edge.
        assertEquals(fitted,clear(shift = 150.0))
        assertEquals(fitted,clear(broken = 118))
        assertEquals(fitted,clear(boxes = 0..101))
        assertEquals(fitted,clear(boxes = 140..200))
    }

    @Test fun aSingleFastDownwardStepNeedsConfirmedMotionOnBothSides() {
        fun drive(boxes: IntRange): ReplayRally {
            val raw = withPixels { i ->
                val y = when {
                    i < 65 -> 320 - (65-i)*12
                    i < 73 -> 450 + (i-65)*38
                    else -> 754
                }
                Point(960.0, y.toDouble())
            }
            return raw.copy(frames = raw.frames.mapIndexed { i,f ->
                if (i in boxes) f else f.copy(boxes = emptyList())
            }).reviewSettledEndings(listOf(fitted),players(),view).single()
        }
        assertEquals(2.92,drive(0..200).end,.12)
        assertEquals(fitted,drive(65..200))
        assertEquals(fitted,drive(0..64))
    }
}
