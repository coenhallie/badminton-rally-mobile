package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.replay.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.*

class CourtAnalysisTest {
    private val clock = DoubleArray(201) { it / 25.0 }
    private val old = listOf(RallyWindow(42,0.0,7.0))
    private val detector = DetectorBounds(1.0,3.0,0.0,4.0)
    private fun action(a: Double, b: Double) = ReplayRally(a,b,a,RallyAction(a,b))
    private fun track(xs: IntRange = 1..201, point: (Int) -> Point? = { Point(3.0,10.0) }) =
        PlayerTrack(xs.mapNotNull { i -> point(i)?.let { PlayerSample(i,it) } }, xs.count(), emptyMap())
    private fun study(
        near: PlayerTrack = track(), far: PlayerTrack? = null, times: DoubleArray = clock,
        reviews: List<ReplayRally> = listOf(action(.8,3.2)),
        timing: CourtTiming? = CourtTiming("test",listOf(detector)),
        cloud: Boolean = false, changes: String = "", edits: String = "", flights: List<Flight> = emptyList(),
    ): CourtAnalysis {
        val data = ReplayData(1,times,flights,reviews,timing = timing)
        val replay = assertNotNull(CourtReplay.fromTracks(near,far,25.0,Json.encodeToString(data)))
        return CourtAnalysis(near,far,25.0,replay,old,cloud,changes,edits)
    }

    @Test fun editingPlayPreviewsTheMeasuredChangeAndLeavesTheSourceAndWholeMatchAlone() {
        val source = study()
        val preview = assertNotNull(source.previewPlay(1, .4, 3.6))
        assertEquals(.8, assertNotNull(preview.nearDelta), .0001)
        assertNull(preview.farDelta)
        assertEquals(.8, source.windows.single().startSeconds)
        val edited = study(edits = preview.encoded)
        assertEquals(listOf(RallyWindow(1,.4,3.6)), edited.windows)
        assertEquals(1, edited.editedCount)
        assertEquals(source.heat(CourtSide.NEAR,false,false), edited.heat(CourtSide.NEAR,false,false))
        assertEquals(source.heat(CourtSide.NEAR,true,false).observedSeconds + .8,
            edited.heat(CourtSide.NEAR,true,false).observedSeconds, .0001)
        assertEquals("", assertNotNull(edited.resetPlay(1)).encoded)
        assertEquals(0, study(edits = preview.encoded, reviews = listOf(action(1.0,3.1))).editedCount)
    }

    @Test fun missedPlayCanBeAddedAndRemovedWithoutCrossingOtherRalliesOrTheRecording() {
        val s = study()
        assertNull(s.previewPlay(0, 1.0, 3.2))
        assertNull(s.previewPlay(1, -.1, 3.2))
        assertNull(s.previewPlay(1, 1.0, Double.NaN))
        assertNull(s.previewPlay(1, 4.0, 6.0))
        assertNull(s.previewPlay(0, 5.0, 8.1))
        val added = study(edits = assertNotNull(s.previewPlay(0, 5.0, 6.0)).encoded)
        assertEquals(listOf(1,2), added.windows.map { it.index })
        assertNull(added.previewPlay(1, .8, 5.1))
        assertEquals("", assertNotNull(added.resetPlay(2)).encoded)
        val empty = study(timing = CourtTiming("new",emptyList()), reviews = emptyList())
        assertNotNull(empty.previewPlay(0, 1.0, 2.0))
    }

    @Test fun cameraGapsAndPlayerChangesStayOnTheSourceClock() {
        val data = CourtTiming("test",listOf(detector),listOf(25,26))
        val s = study(timing=data, far=track(), reviews=listOf(action(.8,3.2), action(5.0,6.2)), changes="5000")
        assertEquals(2, s.cameraGapFrames(true))
        assertTrue(s.switchedBefore(2))
        assertNull(s.previewPlay(2, 4.0, 6.2))
        assertNotNull(s.previewPlay(2, 5.2, 6.4))
    }

    @Test fun aFreshRunOwnsItsIntervalsWhileCloudAndLegacyKeepTheirSources() {
        val s = study(reviews=listOf(action(.8,3.2),action(5.0,6.5),action(7.0,7.6)))
        assertEquals(listOf(RallyWindow(1,.8,3.2),RallyWindow(2,5.0,6.5)),s.windows)
        assertEquals(old,study(cloud=true).windows)
        assertEquals(old,study(timing=null).windows)
        assertTrue(study(reviews=emptyList(),timing=CourtTiming("new",emptyList())).windows.isEmpty())
    }

    @Test fun sparseAndAmbiguousReviewsCannotReplaceSavedClips() {
        val fallback = listOf(RallyWindow(1,0.0,4.0))
        assertEquals(fallback,study(reviews=listOf(action(.2,1.3))).windows)
        assertEquals(fallback,study(reviews=listOf(action(.2,1.5),action(1.8,3.4))).windows)
        assertEquals(fallback,study(reviews=listOf(ReplayRally(1.0,3.0,1.0))).windows)
        assertTrue(study(reviews=emptyList()).uncertain(1))
    }

    private fun flight(start: Double, end: Double) = Flight(listOf(
        TimedPoint(start, ReplayPoint(.0,1.5,2.0)), TimedPoint(end, ReplayPoint(.0,2.0,-2.0)),
    ), 2.0, .2)

    @Test fun twoFittedExchangesInOneLongClipExcludeThePauseOnlyInRallyMode() {
        val timing = CourtTiming("two",listOf(DetectorBounds(.2,7.8,.0,8.0)))
        val reviews = listOf(action(.08,2.16),action(5.88,7.92))
        val fits = listOf(flight(.4,1.4),flight(6.0,7.0))
        val near = track { Point(if (it in 56..147) 5.8 else 3.0,10.0) }
        fun run(flights: List<Flight>, actions: List<ReplayRally> = reviews) =
            study(near, reviews=actions, timing=timing, flights=flights)
        val split = run(fits)
        assertEquals(listOf(RallyWindow(1,.08,2.16),RallyWindow(2,5.88,7.92)),split.windows)
        assertEquals(0,split.fallbackCount)
        assertEquals(4.20,split.heat(CourtSide.NEAR,true,false).observedSeconds,.00001)
        assertEquals(8.04,split.heat(CourtSide.NEAR,false,false).observedSeconds,.00001)
        assertEquals(2,split.player(CourtSide.NEAR)?.bases?.rallies?.size)
        assertEquals(1,run(fits.take(1)).fallbackCount)
        assertEquals(1,run(listOf(fits[0], fits[1].copy(recovered=true))).fallbackCount)
        assertEquals(1,run(fits + flight(3.0,4.0)).fallbackCount)
        assertEquals(1,run(fits,listOf(reviews.first(),action(4.0,7.92))).fallbackCount)
        assertEquals(1,run(fits,listOf(action(.2,1.5),action(5.92,7.4))).fallbackCount)
    }

    @Test fun separatingPlayPreservesThePreviousEndChangeAndLeavesOtherClipIdsAlone() {
        val times = DoubleArray(401) { it / 25.0 }
        val timing = CourtTiming("two",listOf(detector, DetectorBounds(5.0,13.0,4.5,13.5)))
        val s = study(track(1..401),track(1..401) { Point(3.0,2.0) },times,
            reviews=listOf(action(1.0,3.0),action(4.8,7.2),action(10.8,13.0),action(14.0,15.8)),
            timing=timing,changes="4500",flights=listOf(flight(5.2,6.0),flight(11.2,12.0)))
        assertEquals(listOf(1,2,4,3),s.windows.map { it.index })
        assertTrue(s.switchedBefore(2))
        assertTrue(s.reversedAt(5.2))
        assertEquals("",s.toggled(2))
        assertEquals("4800,10800",s.toggled(4))
    }

    @Test fun sourceTimesChooseTheActualFramesAndBoundUnknownTime() {
        val t=DoubleArray(201) { 1.0 + it*.04 }
        val x=track { Point(if(it<=51) 2.0 else 5.0,10.0) }
        val s=study(x,times=t,reviews=listOf(action(1.0,3.0)))
        val p=assertNotNull(s.player(CourtSide.NEAR))
        assertEquals(2.0,p.bases.overall?.x)
        assertEquals(51,p.bases.rallies.single().samples)
        assertEquals(2.04,s.heat(CourtSide.NEAR,true,true).observedSeconds,.0001)
        assertEquals(1.0,p.profile.rallyCoverage)
    }

    @Test fun estimatesAreOptionalShareTheSameScaleAndNeverCrossACameraBreak() {
        val near=track { if(it in 30..33 || it in 50..53)null else Point(3.0,10.0) }
        val far=track { Point(3.2,3.0) }
        val s=study(near,far,timing=CourtTiming("t",listOf(detector),listOf(51)))
        val a=s.heat(CourtSide.NEAR,true,true)
        val b=s.heat(CourtSide.NEAR,true,false)
        assertEquals(.16,a.estimatedSeconds,.0001)
        assertEquals(.16,assertNotNull(a.unknownSeconds),.0001)
        assertEquals(0.0,b.estimatedSeconds)
        assertEquals(a.observedSeconds,b.observedSeconds)
        assertEquals(a.peak,s.heat(CourtSide.FAR,true,true).peak)
        assertEquals(1.0,a.midShare,.00001)
        assertEquals(53.0/61,a.coverage,.00001)
        assertEquals(193.0/201,s.heat(CourtSide.NEAR,false,true).coverage,.00001)
        assertEquals(a.observedSeconds+a.estimatedSeconds,s.player(CourtSide.NEAR)!!.profile.totalRallySeconds,.0001)
    }

    @Test fun aClusterOfGoodFramesCanShowAMarkerButCannotTriggerCoaching() {
        val p=study(track(21..52)).player(CourtSide.NEAR)!!
        assertFalse(p.bases.rallies.single().reliable)
        assertEquals(0,p.profile.countedRallies)
    }

    @Test fun aSavedPositionDuringCameraLossDoesNotBecomeObservedOrEstimatedTime() {
        val far = track { Point(2.0, 2.0) }
        val study = study(far = far, timing = CourtTiming("cuts", listOf(detector), listOf(40, 41)))
        for (side in CourtSide.entries) {
            val player = assertNotNull(study.player(side))
            assertEquals(59, player.bases.rallies.single().samples)
            assertEquals(59.0 / 61, player.profile.rallyCoverage, 1e-9)
            assertEquals(59 * .04, player.profile.totalRallySeconds, 1e-9)
            for (rallies in listOf(true, false)) {
                val map = study.heat(side, rallies, true)
                assertEquals((if (rallies) 59 else 199) * .04, map.observedSeconds, 1e-9)
                assertEquals(.0, map.estimatedSeconds)
                assertEquals(.08, assertNotNull(map.unknownSeconds), 1e-9)
            }
        }
    }

    @Test fun timingOnlyClipPaddingCannotAddFramesBeyondTheRecording() {
        val t = CourtTiming("fallback", listOf(DetectorBounds(1.0, 7.9, .0, 9.5)), frameCount = 201)
        val study = study(times = doubleArrayOf(), reviews = emptyList(), timing = t)
        val map = study.heat(CourtSide.NEAR, true, false)
        assertEquals(1.0, map.coverage)
        assertEquals(.0, assertNotNull(map.unknownSeconds), 1e-9)
        assertEquals(1.0, study.player(CourtSide.NEAR)!!.bases.rallies.single().coverage)
    }

    @Test fun longTimestampGapsCannotProduceAConfidentBaseFromTwoShortBursts() {
        val times = DoubleArray(201) { it / 25.0 + if (it >= 25) 4.0 else .0 }
        val study = study(times = times, reviews = listOf(action(.0, 6.0)))
        val map = study.heat(CourtSide.NEAR, true, true)
        assertEquals(1.0, map.coverage)
        assertTrue(assertNotNull(map.unknownSeconds) > 3.9)
        val player = assertNotNull(study.player(CourtSide.NEAR))
        assertFalse(player.bases.rallies.single().reliable)
        assertEquals(0, player.profile.countedRallies)
    }

    @Test fun heatmapCacheKeepsEachScopeAndEstimateModeSeparate() {
        val near = track { if (it in 28..30) null else Point(3.0, 10.0) }
        val study = study(near, track { Point(3.0, 2.0) })
        val rallies = study.heat(CourtSide.NEAR, true, false)
        val estimated = study.heat(CourtSide.NEAR, true, true)
        val all = study.heat(CourtSide.NEAR, false, false)
        assertTrue(all.observedSeconds > rallies.observedSeconds)
        assertEquals(.0, rallies.estimatedSeconds)
        assertEquals(.12, estimated.estimatedSeconds, 1e-9)
        assertEquals(rallies.peak, study.heat(CourtSide.FAR, true, false).peak)
        assertSame(rallies, study.heat(CourtSide.NEAR, true, false))
        assertSame(estimated, study.heat(CourtSide.NEAR, true, true))
    }

    @Test fun playerFollowsConfirmedChangesAndReturnsToStartingEnd() {
        val near=track { Point(1.0,10.0) }
        val far=track { Point(2.0,2.0) }
        val reviews=listOf(action(.8,3.2), action(4.2,5.5), action(6.0,7.8))
        fun make(changes: String)=study(near,far,reviews=reviews,changes=changes)
        val s=make("")
        val once=make(s.toggled(2))
        assertTrue(once.switchedBefore(2))
        val twice=make(once.toggled(3))
        assertFalse(twice.reversedAt(4.19))
        assertTrue(twice.reversedAt(4.2))
        assertFalse(twice.reversedAt(6.0))
        val points=twice.player(CourtSide.NEAR)!!.bases.rallies.map { it.position }
        assertEquals(listOf(Point(1.0,10.0),Point(4.1,11.4),Point(1.0,10.0)),points)
        assertEquals("",once.toggled(2))
        assertFalse(make("bad").switchedBefore(2))
    }

    @Test fun contactMetricsUseOnlyTheReceivingSideAndAContinuousMeasuredRecovery() {
        val hits=listOf(RacketContact(1.2,ReplayPoint(1.0,1.0,2.0),null,ContactReach.RIGHT),
            RacketContact(2.8,ReplayPoint(1.0,1.0,-2.0),null,ContactReach.LEFT))
        val r=action(.8,3.2).copy(contacts=hits)
        fun athlete(loss:Int) = study(track { i ->
            if (i==loss) null else Point(3.0 + (1.5-.15*kotlin.math.abs(i-31)).coerceAtLeast(0.0),10.0)
        },reviews=listOf(r)).player(CourtSide.NEAR)!!
        val a=athlete(-1)
        assertEquals(1,a.receiving.size)
        assertEquals(2.8,a.receiving.single().time)
        assertEquals(1,a.recoveries.size)
        assertEquals(.2,a.recoveries.single().seconds,.00001)
        assertTrue(athlete(70).receiving.isEmpty())
        assertTrue(athlete(34).recoveries.isEmpty())
    }

    @Test fun adviceCoverageIncludesRalliesWithNoObservations() {
        val windows = (0..8).map { RallyWindow(it+1, 2.0*it, 2.0*it+1.5) }
        val sparse = CourtAnalysis(track(0..188), null, 25.0, null, windows, false, "")
        val p = assertNotNull(sparse.player(CourtSide.NEAR)).profile
        assertEquals(4, p.countedRallies)
        assertTrue(p.rallyCoverage in .43.. .46)
    }
}
