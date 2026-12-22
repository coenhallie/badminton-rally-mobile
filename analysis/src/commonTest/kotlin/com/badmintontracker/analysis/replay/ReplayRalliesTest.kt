package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.rally.*
import com.badmintontracker.analysis.raw.*
import kotlin.test.*

class ReplayRalliesTest {
    @Test fun twoShortFlatExchangesSplitEvenWhenTheOriginalClipWasMerged() {
        val clock = DoubleArray(250) { it / 30.0 }
        val clip = ClipWindow(Rally(1, 0, 249, 0.0, 8.3, 8.3), 0.0, 8.3)
        fun groups(cut: Boolean, clutter: Boolean = false): List<ReplayRally> {
            val frames = clock.indices.map { i ->
                val k = i % 150 - 15
                val offset = when {
                    k <= 8 -> 24 * k
                    k <= 16 -> 192 - 27 * (k - 8)
                    else -> -24 + 24 * (k - 16)
                }
                val shuttle = if (k in 0..24 && !(cut && i == 177))
                    RawShuttle(600f + offset, 300f + k, 1f, true)
                else if (clutter && i in 40..164) RawShuttle(1400f, 460f, 1f, true) else null
                RawFrame(i+1, clock[i], shuttle, emptyList(), emptyList())
            }
            val raw = RawInference(RawHeader(2, 30.0, frames.size, 1920, 1080, "flat"), frames)
            return reviewRallies(clock, emptyList(), listOf(clip), emptyList(), 1, raw)
        }
        val rallies = groups(false)
        assertEquals(listOf(.5, 5.5), rallies.map { it.start })
        assertEquals(listOf(1.3, 6.3), rallies.map { it.end })
        assertEquals(1, groups(true).size)
        assertEquals(rallies, groups(false, clutter = true))
    }
    private fun flight(a: Double, b: Double) = Flight(listOf(
        TimedPoint(a,ReplayPoint(-1.2,1.5,5.2)),TimedPoint(b,ReplayPoint(.3,.4,-1.0))),2.0,.16)
    private fun window(a: Double, b: Double) = ClipWindow(
        Rally(1,(a*10).toInt(),(b*10).toInt(),a,b,b-a),a-1,b+1)
    private val times = DoubleArray(401){it/10.0}

    @Test fun neverGlueSeparateRalliesWhenTheClipperMergedALongIdleGap() {
        val segments = reviewRallies(times,listOf(flight(1.0,2.0),flight(2.0,3.0),flight(9.0,10.0)),
            listOf(window(1.0,11.0)), emptyList())
        assertEquals(2,segments.size)
        assertEquals(3.0,segments.first().end)
        assertEquals(9.0,segments.last().start)
    }

    @Test fun theRallyLastsUntilTheLastShotIsDown() {
        val landing = flight(3.0,3.8).copy(clearance = null, end = FlightEnd.FLOOR)
        val rally = reviewRallies(times,listOf(flight(1.0,2.0),flight(2.0,3.0),landing),
            listOf(window(1.0,3.0)), emptyList()).single()
        assertEquals(3.8,rally.end)
    }

    @Test fun theNextRallyDoesNotJoinOneWhoseLastShotIsDown() {
        // From the last return to the next serve is long enough for two rallies. From the landing it is not.
        val landing = flight(3.0,3.8).copy(clearance = null, end = FlightEnd.FLOOR)
        val rallies = reviewRallies(times,listOf(flight(1.0,2.0),flight(2.0,3.0),landing,flight(6.3,7.3)),
            listOf(window(1.0,8.0)), emptyList())
        assertEquals(listOf(1.0,6.3),rallies.map { it.start })
    }

    @Test fun separateCoresSurviveShortGapAndPaddingOverlap() {
        val segments = reviewRallies(times,listOf(flight(1.0,2.0),flight(3.0,4.0)),
            listOf(window(1.0,2.0),window(3.0,4.0)), emptyList())
        assertEquals(2,segments.size)
    }

    @Test fun useMovementToReviewALongUnverifiedTailWithoutClaimingACall() {
        val samples = (0..400).map { i -> PlayerSample(i,Point(1.0+(i-226).coerceIn(0,4)*.4,10.2)) }
        val p = PlayerSelection(CourtSide.NEAR,PlayerTrack(samples,samples.size,emptyMap()),emptyList())
        val segment = reviewRallies(times,emptyList(),listOf(window(20.0,33.0)),listOf(p)).single()
        assertTrue(segment.review in 21.0..23.0)
        assertEquals(33.0,segment.end)
    }

    private fun recording(moving: List<IntRange>, width: Int = 1920) = RawInference(
        RawHeader(2, 10.0, times.size, width, 1080, "test"),
        times.indices.map { i ->
            val step = moving.firstOrNull { i in it }?.let { i - it.first }
            val point = step?.let { RawShuttle((100 + 20 * it) * width / 1920f, 240f, 1f, true) }
            RawFrame(i, times[i], point, emptyList(), emptyList())
        },
    )

    @Test fun reviewIncludesTheShuttleAfterTheFinalAcceptedFlight() {
        val data = recording(listOf(40..89))
        val segment = reviewRallies(times, listOf(flight(4.0, 5.0)), listOf(window(3.0, 11.0)),
            emptyList(), raw = data).single()
        assertEquals(7.15, segment.review, 1e-6)
        assertTrue(segment.end >= 8.9)
    }

    @Test fun noFittedShotStillSeeksToMotionAndIgnoresAStaticTail() {
        val data = recording(listOf(211..231), width = 640)
        val frames = data.frames.map { f ->
            if (f.frame < 240) f else f.copy(shuttle = RawShuttle(120f, 125f, 1f, true))
        }
        val segment = reviewRallies(times, emptyList(), listOf(window(20.0, 33.0)), emptyList(),
            raw = data.copy(frames = frames)).single()
        assertEquals(21.35, segment.review, 1e-6)
    }

    @Test fun aFlightTouchingTheWindowDoesNotCreateADuplicateReview() {
        val data = recording(listOf(20..52))
        val segment = reviewRallies(times, listOf(flight(1.1, 2.0)), listOf(window(2.0, 8.0)),
            emptyList(), raw = data).single()
        assertEquals(1.1, segment.start)
        assertEquals(3.45, segment.review, 1e-6)
    }

    @Test fun aFlightEndingAtTheClipStartPrefersTheTouchingRunOverANearbyToss() {
        val clock = DoubleArray(201) { it / 50.0 }
        val raw = RawInference(RawHeader(2,50.0,201,1920,1080,"boundary"), clock.mapIndexed { i,t ->
            val pixel = if (i in 100..109 || i in 119..149) RawShuttle(300f+6*i,400f,1f,true) else null
            RawFrame(i+1,t,pixel,emptyList(),emptyList())
        })
        val clip = ClipWindow(Rally(1,100,160,2.0,3.2,1.2),.0,4.0)
        val result = reviewRallies(clock,listOf(flight(1.1,2.0)),listOf(clip),emptyList(),1,raw)
        assertEquals(2.18, result.single().end)
    }

    @Test fun eachSplitExchangeGetsItsOwnEvidence() {
        val data = recording(listOf(20..39, 91..118))
        val groups = reviewRallies(times, listOf(flight(2.0, 3.0), flight(9.0, 10.0)),
            listOf(window(1.0, 14.0)), emptyList(), raw = data)
        assertEquals(2, groups.size)
        assertEquals(2.15, groups.first().review, 1e-6)
        assertEquals(10.05, groups.last().review, 1e-6)
    }

    @Test fun cameraPanAloneDoesNotMakeAReviewCue() {
        val raw = recording(listOf(20..45))
        val pan = CameraMotion(0.0, raw.frames.map { f ->
            val x = (f.frame - 20) * 20.0
            CameraSample(f.timestamp, listOf(listOf(1.0, 0.0, x), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0)))
        })
        for (cam in listOf(pan, CameraMotion(0.0, emptyList()))) {
            val group = reviewRallies(times, emptyList(), listOf(window(1.0, 8.0)), emptyList(),
                raw = raw.copy(camera = cam)).single()
            assertEquals(5.5, group.review)
        }
    }

    @Test fun insufficientMotionDoesNotMoveTheCueOrJoinDistantBursts() {
        val data = recording(listOf(15..19, 23..28, 33..36))
        val segment = reviewRallies(times, listOf(flight(1.0, 2.0)), listOf(window(1.0, 6.0)),
            emptyList(), raw = data).single()
        assertEquals(1.0, segment.review)
        assertEquals(2.0, segment.end)
    }

    @Test fun oneBasedPoseIdsStillUseTheActualSourceClockForReview() {
        val data = recording(listOf(30..59))
        val pts = DoubleArray(times.size) { times[it] * .8 + .02 }
        val shifted = data.copy(frames = data.frames.mapIndexed { i, f -> f.copy(frame = i + 1, timestamp = pts[i]) })
        val result = reviewRallies(pts, emptyList(), listOf(window(2.0, 7.0)), emptyList(), 1, shifted).single()
        assertEquals(pts[59] - 1.75, result.review, 1e-6)
    }

    @Test fun displayZonesFollowTheHitterAndDoNotLabelBackhandFromCourtSide() {
        val track = PlayerTrack(listOf(PlayerSample(0,Point(3.05,9.7)),PlayerSample(400,Point(3.05,9.7))),2,emptyMap())
        val f = flight(1.0,2.0)
        val g = flight(9.0,10.0).let { it.copy(path=it.path.map { point -> point.copy(point=point.point.copy(z=-point.point.z)) }) }
        val data = ReplayData(0,times,listOf(f,g))
        val replay = assertNotNull(CourtReplay.fromTracks(track,null,10.0,kotlinx.serialization.json.Json.encodeToString(ReplayData.serializer(),data)))
        assertEquals("Near · rear court · left",replay.originZone(1))
        assertEquals("Far · rear court · right",replay.originZone(2))
        assertNull(replay.originZone(0))
        assertEquals(2,replay.rallyCount)
        assertEquals(1,replay.rallyIndex(9.2))
        assertEquals(9.0,replay.rallyTime(1,true))
    }

    @Test fun keepSingleFlightsAndAllowReviewWhenNoClipWasCut() {
        val segments = reviewRallies(times,listOf(flight(1.0,2.0),flight(9.0,10.0)),listOf(window(1.0,2.0)),emptyList())
        assertEquals(2,segments.size)
        assertEquals(9.0,segments.last().review)
        assertTrue(reviewRallies(times,emptyList(),emptyList(),emptyList()).isEmpty())
    }

    @Test fun twoSustainedBurstsSplitAWideCoreEvenWithoutAFlight() {
        val input = recording(listOf(21..38, 94..113))
        val raw = input.copy(frames = input.frames.map { f ->
            val bottom = if (f.frame < 94) 29 else 103
            f.copy(shuttle = f.shuttle?.copy(y = 500f - 23f * kotlin.math.abs(f.frame-bottom)))
        })
        val groups = reviewRallies(times, emptyList(), listOf(window(1.0, 13.0)), emptyList(), raw = raw)
        assertEquals(2, groups.size)
        assertEquals(2.1, groups[0].start, .001)
        assertEquals(3.8, groups[0].end, .001)
        assertEquals(9.4, groups[1].start, .001)
        assertEquals(11.3, groups[1].end, .001)
        assertTrue(groups[1].review in groups[1].start..groups[1].end)
    }

    @Test fun aSingleArcAfterPlayDoesNotMakeAnotherRally() {
        val raw = recording(listOf(21..48, 94..110))
        val toss = raw.copy(frames = raw.frames.map { f ->
            if (f.frame < 94) f else f.copy(shuttle = f.shuttle?.copy(y = 180f + 2f*(f.frame-102)*(f.frame-102)))
        })
        val one = reviewRallies(times, emptyList(), listOf(window(1.0, 13.0)), emptyList(), raw = toss).single()
        assertEquals(4.8, one.end, .001)
    }

    @Test fun ignoreBriefFlashAndKeepTheFittedExchangeThroughTrackingLoss() {
        val raw = recording(listOf(21..38, 94..101))
        val groups = reviewRallies(times, listOf(flight(2.0, 4.1)), listOf(window(1.0, 12.0)), emptyList(), raw = raw)
        assertEquals(1, groups.size)
        assertEquals(4.1, groups.single().end)
    }

    @Test fun endingUsesThePlayersPerspectiveAndNeverBorrowsAMissingPosition() {
        val r = ReplayRally(2.0, 4.0, 2.25, RallyAction(2.0, 4.0, true))
        val track = PlayerTrack(listOf(PlayerSample(0,Point(2.05,9.7)),PlayerSample(40,Point(1.05,2.0)),
            PlayerSample(400,Point(3.05,3.0))),3,emptyMap())
        fun load(rally: ReplayRally): CourtReplay {
            val data = ReplayData(0,times,emptyList(),listOf(rally))
            return assertNotNull(CourtReplay.fromTracks(null,track,10.0,
                kotlinx.serialization.json.Json.encodeToString(ReplayData.serializer(), data)))
        }
        val ending = assertNotNull(load(r).rallyEnding(0))
        assertEquals("Far · rear court · right", ending.farZone)
        assertNull(ending.nearZone)
        assertTrue(ending.possibleWide)
        assertNull(load(r).rallyEnding(-1))
        val old = assertNotNull(load(r.copy(action = null, end = 7.0)).rallyEnding(0))
        assertFalse(old.possibleWide)
        assertNull(old.farZone)
        assertNotEquals(ending.key, old.key)
    }

    // A dropout on a clear, away from the top of the image, leaves two matching tangents.
    @Test fun continueTheReviewPastAShortOcclusionWithoutDrawingInsideIt() {
        val clock = DoubleArray(60) { 3.0 + it / 30.0 }
        val raw = RawInference(RawHeader(2,30.0,60,1920,1080,"gap"), clock.mapIndexed { i,t ->
            val s = RawShuttle(500f + 9*i, 320f + .24f*(i-34)*(i-34), 1f, true)
            RawFrame(i+1,t,s.takeUnless { i in 29..31 },emptyList(),emptyList())
        })
        val clip = ClipWindow(Rally(1,0,59,clock.first(),clock.last(),2.0),3.0,5.0)
        fun review(input: RawInference) = reviewRallies(clock,emptyList(),listOf(clip),emptyList(),1,input).single()
        val action = review(raw)
        assertEquals(clock.first(), action.start)
        assertEquals(clock.last(), action.end)
        assertTrue(raw.videoShuttles(listOf(action)).none { it.index in 29..31 })
        val jump = raw.copy(frames = raw.frames.mapIndexed { i,f ->
            if (i >= 32) f.copy(shuttle = f.shuttle?.let { it.copy(x = it.x + 110) }) else f
        })
        assertEquals(clock[28], review(jump).end)
        val reverse = raw.copy(frames = raw.frames.mapIndexed { i,f ->
            if (i >= 32) f.copy(shuttle = f.shuttle?.copy(x = 788f - 9*(i-32))) else f
        })
        assertEquals(clock[28], review(reverse).end)
    }

    @Test fun aSteepLiftSlowsAcrossThreeMissingFramesWithoutInventingShuttleSamples() {
        // Rounded source pixels from a launch. The first two local speeds
        // exceed the constant-velocity tolerance for the missing segment.
        val pixels = listOf(1007 to 608, 990 to 491, 976 to 415, 966 to 364,
            null, null, null, 946 to 232, 941 to 213, 939 to 195, 937 to 182)
        val raw = RawInference(RawHeader(2, 30.0, pixels.size, 1920, 1080, "lift"), pixels.mapIndexed { i, p ->
            RawFrame(i+1, i/30.0, p?.let { RawShuttle(it.first.toFloat(), it.second.toFloat(), 1f, true) },
                emptyList(), emptyList())
        })
        fun connected(input: RawInference) = input.resumesInFlight(3, 7, .0, .4)
        assertTrue(connected(raw))
        assertTrue(raw.frames.slice(4..6).all { it.shuttle == null })
        fun replace(i: Int, x: Float, y: Float) = raw.copy(frames = raw.frames.mapIndexed { j, f ->
            if (j == i) f.copy(shuttle = RawShuttle(x, y, 1f, true)) else f
        })
        assertFalse(connected(replace(8, 941f, 250f))) // reversal
        assertFalse(connected(replace(2, 910f, 415f))) // off-axis detection
        assertFalse(connected(replace(0, 990f, 493f))) // no fast launch before the gap
        assertFalse(connected(raw.copy(frames = raw.frames.mapIndexed { i, f ->
            if (i >= 7) f.copy(shuttle = f.shuttle?.let { it.copy(x = it.x + 80f) }) else f
        })))
        assertFalse(connected(raw.copy(frames = raw.frames.mapIndexed { i, f ->
            if (i >= 7) f.copy(timestamp = f.timestamp + .1) else f
        })))
        val camera = CameraMotion(.0, raw.frames.mapIndexed { i, f ->
            val scale = if (i == 5) .0 else 1.0
            CameraSample(f.timestamp, listOf(listOf(1.0,.0,.0), listOf(.0,scale,.0), listOf(.0,.0,1.0)))
        })
        assertFalse(connected(raw.copy(camera = camera)))
    }

    private fun interrupted(
        pause: Boolean = false, playersMoving: Boolean = true, lostCamera: Boolean = false,
        separate: Boolean = false, includeFar: Boolean = true, overlapping: Boolean = false,
        adjacent: Boolean = false, missingFar: IntRange = IntRange.EMPTY, pauseInShuttle: Boolean = false,
        omitFirstFit: Boolean = false, badFeet: IntRange = IntRange.EMPTY, noClip: Boolean = false,
        farStride: Int = 1, firstEnd: FlightEnd = FlightEnd.PLAYER,
    ): List<ReplayRally> {
        val frames = times.mapIndexed { i, t ->
            val x = 800f + 13f * (i % 40)
            val y = if (pauseInShuttle) 490f else 490f - 22f * kotlin.math.abs(i%16 - 8)
            val visible = i in 10..103 && i !in listOf(31,45,61,74) && !(pause && i in 49..60)
            RawFrame(i + 1,t,if (visible) RawShuttle(x,y,1f,true) else null,emptyList(),emptyList())
        }
        val motion = if (lostCamera) CameraMotion(0.0,times.mapIndexed { i,t ->
            val scale = if (i == 45) 0.0 else 1.0
            CameraSample(t,listOf(listOf(1.0,0.0,0.0),listOf(0.0,scale,0.0),listOf(0.0,0.0,1.0)))
        }) else null
        val raw = RawInference(RawHeader(2,10.0,times.size,1920,1080,"exchange"),frames,camera = motion)
        fun player(near: Boolean): PlayerSelection {
            val samples = times.indices.filter { near || (it !in missingFar && it % farStride == 0) }.map { i ->
                val x = if (playersMoving) .17 * kotlin.math.abs(i%24-12) else 0.0
                PlayerSample(i+1,Point(2.0+x,if (near) 9.0 else if (i in badFeet) -1.0 else 4.0))
            }
            return PlayerSelection(if (near) CourtSide.NEAR else CourtSide.FAR,
                PlayerTrack(samples,samples.size,emptyMap()),emptyList())
        }
        val windows = when {
            noClip -> emptyList()
            separate -> listOf(window(1.0,4.0),window(7.0,10.3))
            overlapping -> listOf(window(1.0,6.0),window(5.0,10.3))
            adjacent -> listOf(window(1.0,5.0),window(5.1,10.3))
            else -> listOf(window(1.0,10.3))
        }
        val players = if (includeFar) listOf(player(true),player(false)) else listOf(player(true))
        val fits = listOf(flight(1.0,2.8).copy(end = firstEnd),flight(8.0,10.0))
        return reviewRallies(times, if (omitFirstFit) fits.drop(1) else fits, windows, players, 1, raw)
    }

    @Test fun missingFitsAloneDoNotEndAContinuingTwoPlayerExchange() {
        for (overlap in listOf(false,true)) {
            val joined = interrupted(overlapping = overlap).single()
            assertEquals(1.0, joined.start)
            assertEquals(10.3, joined.end)
            assertEquals(8.55, joined.review, .001)
            assertEquals(joined.end, joined.action?.end)
        }
    }

    @Test fun playThatGoesOnAfterALastShotIsAnotherRally() {
        for (end in listOf(FlightEnd.FLOOR,FlightEnd.NET)) {
            assertEquals(2, interrupted(firstEnd = end).size, "$end, one clip")
            assertEquals(2, interrupted(firstEnd = end, overlapping = true).size, "$end, two clips")
            assertEquals(2, interrupted(firstEnd = end, noClip = true, missingFar = 42..49).size, "$end, no clip")
        }
    }

    @Test fun breaksBetweenReviewsStillNeedMotionBothTracksAndAContinuousCamera() {
        assertEquals(2, interrupted(pause = true).size)
        assertEquals(2, interrupted(playersMoving = false).size)
        assertEquals(2, interrupted(includeFar = false).size)
        assertEquals(2, interrupted(lostCamera = true).size)
        assertEquals(2, interrupted(separate = true).size)
        assertEquals(2, interrupted(missingFar = 41..57).size)
        assertEquals(2, interrupted(pauseInShuttle = true).size)
    }

    @Test fun aBriefPoseGapAndContiguousDetectorCoresNeedTheSamePlayEvidence() {
        assertEquals(1, interrupted(missingFar = 41..44).size)
        assertEquals(1, interrupted(adjacent = true).size)
        assertEquals(2, interrupted(adjacent = true, pause = true).size)
        assertEquals(1, interrupted(badFeet = 46..47).size)
        assertEquals(2, interrupted(badFeet = 46..62).size)
    }

    @Test fun sustainedShuttleAndNearPlayerCanCoverBriefFarPlayerLoss() {
        assertEquals(1, interrupted(missingFar = 42..49).size)
        assertEquals(1, interrupted(farStride = 2).size)
        assertEquals(2, interrupted(farStride = 3).size)
        assertEquals(2, interrupted(missingFar = 42..49, badFeet = 59..60).size)
        assertEquals(2, interrupted(missingFar = 42..49, pauseInShuttle = true).size)
        assertEquals(2, interrupted(missingFar = 42..49, playersMoving = false).size)
        assertEquals(2, interrupted(missingFar = 42..49, lostCamera = true).size)
        assertEquals(2, interrupted(missingFar = 42..49, separate = true).size)
    }

    @Test fun aDenseObservedExchangeCanJoinTwoFitsOutsideTheDetectorClips() {
        val combined = interrupted(noClip = true, missingFar = 42..49).single()
        assertEquals(1.0, combined.start)
        assertEquals(10.0, combined.end)
        assertNull(combined.action, "An exchange without a detector clip must not add an ending prediction")
        assertEquals(2, interrupted(noClip = true, pause = true).size)
        assertEquals(2, interrupted(noClip = true, pauseInShuttle = true).size)
        assertEquals(2, interrupted(noClip = true, missingFar = 40..55).size)
        assertEquals(2, interrupted(noClip = true, lostCamera = true).size)
    }

    @Test fun aTrackedLiftNeedsOneObservedArcWithNoFurtherReversal() {
        fun raw(change: (Int, RawShuttle) -> RawShuttle?) = RawInference(
            RawHeader(2,10.0,17,1920,1080,"lift"), (0..16).map { i ->
                val p = RawShuttle(500f+15*i, 150f+6f*(i-8)*(i-8), 1f, true)
                RawFrame(i+1,times[i],change(i,p),emptyList(),emptyList())
            })
        assertTrue(raw { _,p -> p }.singleReturnArc(0.0,1.6))
        assertFalse(raw { i,p -> if (i > 12) p.copy(y = 250f - 32f*(i-12)) else p }.singleReturnArc(0.0,1.6))
        assertFalse(raw { i,p -> p.takeUnless { i in 6..9 } }.singleReturnArc(0.0,1.6))
        assertFalse(raw { i,p -> if (i > 10) p.copy(x = 650f - 25f*(i-10)) else p }.singleReturnArc(0.0,1.6))
        assertFalse(raw { i,p -> p.copy(y = 250f + 10f*i) }.singleReturnArc(0.0,1.6))
    }

    @Test fun keepAnEarlierSeriesOfReturnsWhenOnlyTheLastShotHasDepth() {
        val full = interrupted(omitFirstFit = true).single()
        assertEquals(1.0, full.start)
        assertEquals(10.3, full.end)
        val idle = interrupted(omitFirstFit = true, pause = true).single()
        assertTrue(idle.start > 6.0)
    }

    @Test fun aLongerUnrelatedTossCannotPullTheReviewAwayFromTheFittedExchange() {
        val raw = recording(listOf(10..24,80..110))
        val review = reviewRallies(times, listOf(flight(1.0,2.0)),listOf(window(1.0,12.0)),
            emptyList(),raw = raw).single()
        assertEquals(2.4,review.end)
    }

    @Test fun offerAnEarlierFlightOnlyWhenTheEndingReviewMissesMostOfThatFlight() {
        val track = PlayerTrack(listOf(PlayerSample(0,Point(3.05,9.7)),PlayerSample(400,Point(3.05,9.7))),2,emptyMap())
        val data = ReplayData(0,times,listOf(flight(1.0,2.0),flight(2.0,3.0),flight(11.0,12.0)),listOf(
            ReplayRally(1.0,6.0,4.25), ReplayRally(7.0,10.0,8.25),
            ReplayRally(11.0,12.0,11.0)))
        val replay = assertNotNull(CourtReplay.fromTracks(track,null,10.0,
            kotlinx.serialization.json.Json.encodeToString(ReplayData.serializer(),data)))
        assertEquals(2.0, replay.rallyEnding(0)?.earlierFlight)
        assertNull(replay.rallyEnding(1)?.earlierFlight)
        assertNull(replay.rallyEnding(2)?.earlierFlight)
        assertNotNull(replay.frameAt(2.0).shuttle)
    }
}
