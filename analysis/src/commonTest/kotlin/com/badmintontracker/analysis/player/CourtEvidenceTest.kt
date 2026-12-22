package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.Point
import kotlin.test.*

class CourtEvidenceTest {
    @Test fun duplicateIdsDoNotIncreaseRallyCoverageOrQualifyAShortTrackForCoaching() {
        val samples = (0 until 12).flatMap { i -> List(4) { PlayerSample(i, Point(3.0, 10.0)) } }
        val track = PlayerTrack(samples.reversed(), 26, emptyMap())
        val windows = listOf(RallyWindow(1, .0, 1.0))
        assertEquals(12.0 / 26, RallyFrames.of(windows, 25.0).coverage(track), 1e-9)
        val profile = movementProfile(track, 25.0, windows, CourtSide.NEAR)
        assertEquals(12.0 / 26, profile.rallyCoverage, 1e-9)
        assertEquals(0, profile.countedRallies)
    }

    @Test fun smoothingPreservesSecondsAtTheEdgesAndCornersOfTheMap() {
        for (p in listOf(Point(-2.0, -2.0), Point(8.1, 15.4), Point(-1.7, 7.2), Point(3.1, 15.2))) {
            val cells = CourtOccupancy()
            cells.add(p, 1.0)
            assertEquals(1.0, cells.smoothed().sumOf { it.sum() }, 1e-9, "At $p")
        }
    }

    @Test fun distanceIncludesTheLastPartialStepAtAnyRecordingRate() {
        for (fps in listOf(20, 25, 30, 60)) {
            val samples = (0..(fps * 1.2).toInt()).map { i ->
                PlayerSample(i, Point(3.05, 9.0 + 2.0 * i / fps))
            }
            val profile = movementProfile(PlayerTrack(samples, samples.size, emptyMap()), fps.toDouble(),
                listOf(RallyWindow(1, .0, 1.2)), CourtSide.NEAR)
            assertEquals(2.4, assertNotNull(profile.medianRallyPathM), 1e-8, "At $fps fps")
        }
    }

    @Test fun aTurnAtAQuarterSecondIsMeasuredOnTheSourceClockWithoutCrossingCuts() {
        val times = DoubleArray(41) { it / 25.0 }
        val samples = times.mapIndexed { i, t ->
            val y = if (i <= 25) 8.0 + 3 * minOf(t, 1.0 - t) else 10.0 + t - 1.04
            PlayerSample(i, Point(3.0, y))
        }
        val m = timedProfile(PlayerTrack(samples, samples.size, emptyMap()),
            CourtClock(25.0, 0, times, breaks = setOf(26)),
            listOf(RallyWindow(1, .0, 1.6)), CourtSide.NEAR)
        // At .50 s the nearest measured positions on either side are both 9.44 m deep.
        assertEquals(2 * 1.44 + .56, assertNotNull(m.medianRallyPathM), 1e-8)
    }

    @Test fun shortBurstsHaveTheSameHalfSecondPeakAcrossRecordingRates() {
        for (fps in listOf(20, 25, 30, 60)) {
            val samples = (0..fps).map { i ->
                val time = i.toDouble() / fps
                PlayerSample(i, Point(2.0, 8.0 + 5.0 * minOf(.4, time)))
            }
            val m = movementProfile(PlayerTrack(samples, samples.size, emptyMap()), fps.toDouble(),
                listOf(RallyWindow(1, .0, 1.0)), CourtSide.NEAR)
            assertEquals(4.0, assertNotNull(m.medianPeakSpeedMps), 1e-8, "At $fps fps")
        }
    }

    @Test fun aPeakCanEndOnTheLastObservationBetweenIrregularStartTimes() {
        val times = doubleArrayOf(.0, .09, .18, .27, .36, .45, .54, .63, .72, .81, .90, 1.01)
        val samples = times.mapIndexed { i, t -> PlayerSample(i, Point(3.0, 9.0 + 2 * t * t)) }
        val m = timedProfile(PlayerTrack(samples, samples.size, emptyMap()), CourtClock(10.0, 0, times),
            listOf(RallyWindow(1, .0, 1.01)), CourtSide.NEAR)
        val start = (2 * .45 * .45 + 4 * .54 * .54) / 3
        assertEquals((2 * 1.01 * 1.01 - start) / .5, assertNotNull(m.medianPeakSpeedMps), 1e-8)
    }

    @Test fun nestedAndTouchingWindowsDoNotPermitEstimatesAcrossTwoDifferentRallies() {
        val scope = RallyFrames.of(listOf(RallyWindow(1, .0, 2.0), RallyWindow(2, .3, .5),
            RallyWindow(3, 2.0, 4.0)), 10.0)
        assertTrue(scope.sameRally(4, 19))
        assertTrue(scope.sameRally(20, 21))
        assertFalse(scope.sameRally(19, 21))
    }

    @Test fun sharedFramesDoNotOutvoteTheRestOfTheMatch() {
        val samples = (0..9).map { PlayerSample(it, Point(if (it in 3..6) 1.0 else 4.0, 10.0)) }
        val bases = basePositions(PlayerTrack(samples,10,emptyMap()),5.0,
            listOf(RallyWindow(1,0.0,1.2), RallyWindow(2,.6,1.8)))
        assertEquals(listOf(7,7), bases.rallies.map { it.samples })
        assertEquals(4.0, bases.overall?.x)
    }

    @Test fun bothAcceptedCourtEdgesAreCountedButPositionsOutsideAreDiscarded() {
        val map = CourtOccupancy()
        for (x in listOf(-2.0,8.08,8.1,8.101)) map.add(Point(x,4.0), 1.0)
        assertEquals(3.0,map.totalSeconds)
    }

    @Test fun shortLossMovesThroughTheMiddleCell() {
        val map = CourtOccupancy()
        map.addAll(listOf(PlayerSample(0,Point(2.0,10.0)),PlayerSample(2,Point(3.0,10.0))),10.0)
        assertEquals(3,map.grid().flatten().count { it>0 })
    }
}
