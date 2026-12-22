package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.Phase1Output
import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.rally.*
import com.badmintontracker.analysis.raw.*
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.*

class ObservedExchangeTest {
    private fun court(scale: Double) = COURT_KEYPOINT_POSITIONS.map {
        val z = it.y - 6.7
        val d = 13 - 12 * z / 13
        Point(scale * (960 + 1200 * (it.x - 3.05) / d), scale * (540 + 1200 * 5 * z / (13 * d)))
    }.let { CourtKeypoints(it[0],it[1],it[2],it[3],it[4],it[5],it[6],it[7],it[8],it[9],it[10],it[11]) }
    private val marks = court(1.0)
    private val view = ReplayCamera.calibrate(marks, 1920, 1080)!!
    private val empty = Phase1Output(emptyList(), emptyList(), emptyMap())
    private val times = DoubleArray(401) { it / 25.0 }
    private fun clip(first: Int, last: Int) = Rally(1, first, last, times[first], times[last], times[last]-times[first])

    // One-based pose IDs, two sharp returns and a short gap in the shuttle observations.
    // Both players move. The far player is only visible on alternate frames.
    private fun players(moving: Boolean = true, missing: IntRange = IntRange.EMPTY) =
        CourtSide.entries.map { side ->
            val near = side == CourtSide.NEAR
            val samples = times.indices.filter { near || (it % 2 == 0 && it !in missing) }.map { i ->
                val x = if (moving) .85 * sin(times[i]*3.0) else 0.0
                PlayerSample(i+1, Point(3.05 + x, if (near) 10.2 else 3.2))
            }
            PlayerSelection(side, PlayerTrack(samples, samples.size, emptyMap()), emptyList())
        }

    private fun input(second: Int? = null, toss: Boolean = false, offset: Double = 0.0, broken: Int = -1,
                      missing: IntRange = IntRange.EMPTY): RawInference {
        val frames = times.mapIndexed { i,t ->
            val origin = when {
                i in 50..100 -> 50
                second != null && i in second..second+44 -> second
                else -> null
            }
            val shuttle = origin?.takeIf { i !in missing }?.let {
                val dt = (i - it - 24) / 25.0
                val h = if (toss) 3.7 - 2.6 * abs(dt) else 1.45 + 2.6 * abs(dt)
                val p = view.project(ReplayPoint(offset + .25 * dt, h, 3.5))!!
                RawShuttle(p.x.toFloat(), p.y.toFloat(), 1f, true)
            }
            RawFrame(i+1, t, shuttle, emptyList(), emptyList())
        }
        val motion = if (broken < 0) null else CameraMotion(0.0, times.mapIndexed { i,t ->
            CameraSample(t, listOf(listOf(1.0,0.0,0.0), listOf(0.0,if (i == broken) 0.0 else 1.0,0.0),
                listOf(0.0,0.0,1.0)))
        })
        return RawInference(RawHeader(2,25.0,frames.size,1920,1080,"test"), frames, motion)
    }

    @Test fun aMeasuredReturnCanRestoreAMissedLocalClipOnTheSourceClock() {
        val result = empty.includeObservedExchanges(input(), marks, players(), times.last())
        assertEquals(clip(50,100), result.storedRallies.single())
        assertEquals(clip(50,100), result.clipWindows.single().rally)
        assertEquals(0.0, result.clipWindows.single().clipStart)
        assertEquals(5.5, result.clipWindows.single().clipEnd)
        assertSame(result, result.includeObservedExchanges(input(), marks, players(), times.last()))
    }

    @Test fun aHalfMetreStepKeepsAPlayerActiveAndSwayingDoesNot() {
        val raw = input()
        fun active(step: Double): Boolean {
            val samples = times.indices.map { i ->
                PlayerSample(i+1, Point(3.05 + if ((times[i] / 1.5).toInt() % 2 == 0) 0.0 else step, 10.2))
            }
            val near = PlayerSelection(CourtSide.NEAR, PlayerTrack(samples, samples.size, emptyMap()), emptyList())
            return raw.activePlayer(near, 0, times.lastIndex)
        }
        assertTrue(active(.53))
        assertFalse(active(.48))
    }

    @Test fun aCameraPanAndUnevenTimestampsPreserveTheSameMovingReturn() {
        for (fps in listOf(24, 25, 30, 60)) {
            val clock = List(fps*4) { i -> 1.25 + i.toDouble()/fps + .002*(i%2) }
            val motion = CameraMotion(clock.first(), clock.map { t ->
                CameraSample(t, listOf(listOf(1.0,0.0,0.0), listOf(0.0,1.0,-180 * abs(t-3.25)),listOf(0.0,0.0,1.0)))
            })
            fun capture(moving: Boolean): RawInference {
                val frames = clock.mapIndexed { i,t ->
                    val dt = abs(t-3.25)
                    val height = if (moving) 1.35 + 2.4 * dt else 1.35
                    val p = view.project(ReplayPoint(0.0, height, 3.5))!!
                    val s = RawShuttle(p.x.toFloat(), (p.y - 180 * dt).toFloat(), 1f, true)
                    RawFrame(i, t, s.takeIf { i in fps..3*fps }, emptyList(), emptyList())
                }
                return RawInference(RawHeader(2, fps.toDouble(), frames.size,1920,1080,"mobile"), frames, motion)
            }
            val both = CourtSide.entries.map { side ->
                val samples = clock.mapIndexed { i,t ->
                    PlayerSample(i, Point(3.05 + .9 * sin(t*3), if (side == CourtSide.NEAR) 10.2 else 3.2))
                }
                PlayerSelection(side, PlayerTrack(samples,samples.size,emptyMap()), emptyList())
            }
            val result = empty.includeObservedExchanges(capture(true), marks, both, clock.last())
            val core = result.clipWindows.single().rally
            assertEquals(clock[fps], core.startTimestamp)
            assertEquals(clock[3*fps], core.endTimestamp)
            assertSame(empty, empty.includeObservedExchanges(capture(false), marks, both, clock.last()))
        }
    }

    @Test fun diagonalReturnCountsOnlyWithATurnAndRealVerticalTravel() {
        val raw = input()
        val at = view.project(ReplayPoint(0.0, 1.4, 3.5))!!
        fun detected(dy: Double, turn: Boolean): Int {
            val frames = raw.frames.mapIndexed { i, f ->
                val t = (i-74)/25.0
                f.copy(shuttle = f.shuttle?.copy(x = (at.x + 215 * if (turn) abs(t) else t).toFloat(),
                    y = (at.y - dy * abs(t)).toFloat()))
            }
            return empty.includeObservedExchanges(raw.copy(frames = frames), marks, players(), times.last())
                .clipWindows.size
        }
        assertEquals(1, detected(120.0, true))
        assertEquals(0, detected(120.0, false))
        assertEquals(0, detected(30.0, true))
    }

    @Test fun oneFastStepNeedsAConfirmedIncomingAndOutgoingTrack() {
        val source = input()
        val at = view.project(ReplayPoint(.0, 1.5, 3.5))!!
        fun detect(
            boxes: IntRange = 50..100, category: Int = 2, offset: Double = 0.0,
            missing: Int = -1, reverse: Boolean = false, jump: Double = 132.0,
        ): Phase1Output {
            val frames = source.frames.mapIndexed { i,frame ->
                if (i !in 50..100 || i == missing) return@mapIndexed frame.copy(shuttle = null)
                val step = i - 74
                val travel = if (step < 1) step * 2.0 else jump + 70 * kotlin.math.ln(step.toDouble())
                val x = at.x + travel * if (reverse && step > 1) -1 else 1
                val y = at.y - 15 * abs(step)
                val px = (x+offset).toFloat()
                val py = y.toFloat()
                val detector = RawBox(category,.72f,px-4,py-4,px+4,py+4)
                frame.copy(shuttle = RawShuttle(x.toFloat(),py,1f,true),
                    boxes = if (i in boxes) listOf(detector) else emptyList())
            }
            return empty.includeObservedExchanges(source.copy(frames = frames),marks,players(),times.last())
        }
        assertEquals(clip(50,100), detect().clipWindows.single().rally)
        assertSame(empty, detect(boxes = 50..74))
        assertSame(empty, detect(boxes = 74..100))
        assertSame(empty, detect(category = 0))
        assertSame(empty, detect(offset = 75.0))
        assertSame(empty, detect(missing = 75))
        assertSame(empty, detect(reverse = true))
        assertSame(empty, detect(jump = 310.0))
    }

    @Test fun noAdditionsForATossUnreachableTurnMissingPlayersOrCameraLoss() {
        fun rejected(raw: RawInference, both: List<PlayerSelection> = players()) {
            assertSame(empty, empty.includeObservedExchanges(raw, marks, both, times.last()))
        }
        rejected(input(toss = true))
        rejected(input(offset = 3.3))
        rejected(input(), players(moving = false))
        rejected(input(), players().take(1))
        rejected(input(), players(missing = 53..96))
        rejected(input(broken = 75))
        rejected(input(missing = 72..76))
    }

    @Test fun preserveExistingCoresAndNeverCountTheSamePointTwice() {
        val old = clip(215,250)
        val phase = empty.copy(storedRallies = listOf(old), clipWindows = padRallyWindows(listOf(old), times.last()))
        val result = phase.includeObservedExchanges(input(), marks, players(), times.last())
        assertEquals(listOf(clip(50,100), old.copy(id = 2)), result.clipWindows.map { it.rally })
        assertEquals(result.storedRallies, result.clipWindows.map { it.rally })
        val nearby = empty.copy(clipWindows = padRallyWindows(listOf(clip(114,140)), times.last()))
        assertSame(nearby, nearby.includeObservedExchanges(input(), marks, players(), times.last()))
    }

    @Test fun aSecondMeasuredReturnKeepsTheEndOfPlayWithoutFillingTheGap() {
        val raw = input(second = 115)
        val windows = padRallyWindows(listOf(clip(50,159)), times.last())
        val review = reviewRallies(times, emptyList(), windows, players(), 1, raw, view).single()
        assertEquals(times[50], review.start)
        assertEquals(times[159], review.end)
        assertNull(review.action?.cue)
        assertTrue(review.contacts.isEmpty())
        assertTrue(raw.videoShuttles(listOf(review)).none { it.index in 101..114 })
    }

    @Test fun anOcclusionBetweenStrongRunsStillNeedsPlayerPositionsOnBothSides() {
        fun withLoss(hole: IntRange): List<PlayerSelection> = players(missing = hole).map { p ->
            if (p.side == CourtSide.NEAR) p else p.copy(track = p.track.copy(
                samples = p.track.samples.filter { (it.frame - 1) % 12 != 0 }))
        }
        val windows = padRallyWindows(listOf(clip(50,159)), times.last())
        fun last(hole: IntRange) =
            reviewRallies(times, emptyList(), windows, withLoss(hole), 1, input(115), view).single().end
        assertEquals(times[159], last(101..114))
        assertEquals(times[100], last(89..130))
    }

    @Test fun ignorePersistentSmallJitterAfterTheLastDescentButKeepABriefPause() {
        val raw = input()
        fun result(through: Int): ReplayRally {
            val bottom = view.project(ReplayPoint(.25, 1.2, 3.5))!!
            val observations = raw.frames.mapIndexed { i,f ->
                val px = bottom.x.toFloat()
                val py = bottom.y.toFloat()
                val shuttle = when (i) {
                    in 101..125 -> RawShuttle(px, py - 12f * (125-i), 1f, true)
                    in 126..through -> RawShuttle(px + 5f * (i % 2), py, 1f, true)
                    else -> f.shuttle
                }
                f.copy(shuttle = shuttle)
            }
            val windows = padRallyWindows(listOf(clip(50,through)), times.last())
            return reviewRallies(times, emptyList(), windows, players(), 1,
                raw.copy(frames = observations), view).single()
        }
        assertEquals(times[125], result(150).end, .08)
        assertEquals(times[132], result(132).end)
    }

    @Test fun aLongPauseACameraBreakOrSeparateCoresStillStopTheReview() {
        fun reviews(raw: RawInference, cores: List<Rally>) =
            reviewRallies(times, emptyList(), padRallyWindows(cores,times.last()), players(), 1, raw, view)
        assertEquals(times[100], reviews(input(115, broken = 108), listOf(clip(50,159))).single().end)
        assertEquals(times[100], reviews(input(149), listOf(clip(50,193))).single().end)
        assertEquals(2, reviews(input(115), listOf(clip(50,100),clip(115,159))).size)
    }

    private fun separatedFits(
        raw: RawInference, clips: List<Rally> = listOf(clip(50, 216)),
        both: List<PlayerSelection> = players(),
    ): List<ReplayRally> {
        fun flight(i: Int, j: Int) = Flight(listOf(TimedPoint(times[i], ReplayPoint(.2,1.2,3.0)),
            TimedPoint(times[j], ReplayPoint(.1,1.0,-3.0))), 1.0, .2)
        val clock = DoubleArray(raw.frames.size) { raw.frames[it].timestamp }
        return reviewRallies(clock, listOf(flight(50,59),flight(205,216)),
            padRallyWindows(clips,times.last()), both, 1, raw, view)
    }

    // Two visible returns with a clear between them. The fitted flights cover
    // only the first and last fractions of the rally.
    private fun clear(broken: Int = -1): RawInference {
        val source = input(broken = broken)
        return source.copy(frames = source.frames.mapIndexed { i,f ->
            if (i !in 50..216) f else {
                val delta = abs(i-133)
                val x = 960 + (133-i)*2
                val y = if (delta <= 4) 3 + delta*delta/2 else 11 + 11*(53 - abs(57-delta))
                f.copy(shuttle = RawShuttle(x.toFloat(), y.toFloat(), 1f, true))
            }
        })
    }

    @Test fun aSlowVisibleApexInsideOneClipDoesNotSplitTwoFittedFlights() {
        val raw = clear()
        val review = separatedFits(raw).single()
        assertEquals(2.0, review.start)
        assertEquals(8.64, review.end)
        val held = raw.copy(frames = raw.frames.mapIndexed { i,f ->
            if (i in 129..137) f.copy(shuttle = raw.frames[133].shuttle) else f
        })
        assertEquals(2, separatedFits(held).size)
        assertEquals(2, separatedFits(clear(broken = 133)).size)
    }

    @Test fun twoMeasuredReturnsCanSupportABriefShuttleLossBetweenFitsInOneClip() {
        fun lost(range: IntRange, source: RawInference = clear()) = source.copy(
            frames = source.frames.mapIndexed { i,f -> if (i in range) f.copy(shuttle = null) else f })
        val raw = lost(125..140)
        val review = separatedFits(raw).single()
        assertEquals(2.0, review.start)
        assertEquals(8.64, review.end)
        assertTrue(raw.videoShuttles(listOf(review)).none { it.index in 125..140 })
        assertEquals(2, separatedFits(lost(122..144)).size)
        assertEquals(2, separatedFits(lost(125..140, clear(132))).size)
        assertEquals(2, separatedFits(raw, both = players(moving = false)).size)
        assertEquals(2, separatedFits(raw, both = players(missing = 112..152)).size)
        assertEquals(2, separatedFits(raw, listOf(clip(50,124),clip(141,216))).size)
        assertEquals(2, separatedFits(raw, emptyList()).size)
    }

    @Test fun aBreakInSourceTimestampsDuringTheLossStillSeparatesTheReviews() {
        val source = clear()
        val frames = source.frames.mapIndexed { i,f ->
            if (i !in 125..140) f else f.copy(shuttle = null,
                timestamp = if (i in 128..132) 5.28 + (i-128)*.005 else f.timestamp)
        }
        val raw = source.copy(frames = frames)
        val clock = DoubleArray(frames.size) { frames[it].timestamp }
        assertTrue((1..frames.lastIndex).all { clock[it] > clock[it-1] })
        assertEquals(2, separatedFits(raw).size)
    }

    @Test fun aNewTossTouchingOnlyTheFinalFrameCannotExtendTheReview() {
        val source = clear()
        val raw = source.copy(frames = source.frames.mapIndexed { i,f ->
            when (i) {
                in 211..215 -> f.copy(shuttle = null)
                in 216..233 -> f.copy(shuttle = RawShuttle(811f, 280f + 10*abs(i-224), 1f, true))
                else -> f
            }
        })
        assertEquals(8.64, separatedFits(raw, listOf(clip(50,233))).single().end)
    }

    @Test fun joiningFitsKeepsBothOuterRunsEvenWhenTheStrongestReturnIsEarlier() {
        val source = clear()
        val raw = source.copy(frames = source.frames.mapIndexed { i, f ->
            when (i) {
                in 42..49 -> f.copy(shuttle = RawShuttle(1126f, 286f + 11*(i-50), 1f, true))
                in 144..157 -> f.copy(shuttle = null)
                in 217..225 -> f.copy(shuttle = RawShuttle(794f, 308f + 12*(216-i), 1f, true))
                // An unrelated toss in the detector's post-roll.
                in 236..250 -> f.copy(shuttle = RawShuttle(1017f, 280f + 8*abs(i-243), 1f, true))
                else -> f
            }
        })
        val review = separatedFits(raw, listOf(clip(42,250))).single()
        assertEquals(1.68, review.start)
        assertEquals(9.0, review.end)
        assertEquals(7.25, review.review)
    }

    @Test fun anUnassignedFlightAndAnObservedReturnCanShareOneReviewInEitherOrder() {
        fun reviews(fitFirst: Boolean, raw: RawInference = input(115), both: List<PlayerSelection> = players(),
                    other: Int = 115, end: FlightEnd = FlightEnd.PLAYER): List<ReplayRally> {
            val (fit, measured) = if (fitFirst) clip(50,100) to clip(other,other+44)
                else clip(other,other+44) to clip(50,100)
            val flight = Flight(listOf(TimedPoint(fit.startTimestamp, ReplayPoint(.2,1.2,3.0)),
                TimedPoint(fit.endTimestamp, ReplayPoint(.1,1.0,-3.0))), 1.0, .2, end = end)
            return reviewRallies(times, listOf(flight), padRallyWindows(listOf(measured),times.last()),
                both, 1, raw, view)
        }
        for (first in listOf(true, false)) {
            val review = reviews(first).single()
            assertEquals(times[50], review.start)
            assertEquals(times[159], review.end)
            assertNull(review.action?.cue)
            assertTrue(input(115).videoShuttles(listOf(review)).none { it.index in 101..114 })
            assertEquals(2, reviews(first, input(115, broken = 108)).size)
            assertEquals(2, reviews(first, input(115, toss = true)).size)
            val absent = if (first) 96..100 else 115..119
            assertEquals(2, reviews(first, input(115, missing = absent)).size)
            assertEquals(2, reviews(first, both = players(moving = false)).size)
            assertEquals(2, reviews(first, input(149), other = 149).size)
            // What follows a last shot is another rally. What came before it is the same one.
            assertEquals(if (first) 2 else 1, reviews(first, end = FlightEnd.FLOOR).size)
        }
    }

    @Test fun aFitAtTheEdgeOfAShortReturnStillNeedsReachOnBothSidesOfAMissingPose() {
        val source = clear()
        val raw = source.copy(frames = source.frames.mapIndexed { i,f ->
            if (i in 162..171) f.copy(shuttle = null) else f
        })
        // The lift is at offset 190 (stored pose ID 191). Only 1.32 s of
        // measured motion lies between the loss and the next fitted flight.
        fun without(ids: IntRange) = players().map { p ->
            if (p.side == CourtSide.FAR) p else p.copy(track = p.track.copy(
                samples = p.track.samples.filter { it.frame !in ids }))
        }
        val review = separatedFits(raw, both = without(191..191)).single()
        assertEquals(8.64, review.end)
        assertTrue(review.contacts.none { it.time == 7.6 })
        assertEquals(2, separatedFits(raw, both = without(191..192)).size)
        assertEquals(2, separatedFits(raw, both = without(190..191)).size)
        val noTurn = raw.copy(frames = raw.frames.mapIndexed { i,f ->
            if (i !in 172..205) f else f.copy(shuttle = f.shuttle?.copy(y = 500f - 8*(i-172)))
        })
        assertEquals(2, separatedFits(noTurn).size)
    }

    @Test fun aReturnBetweenSourceFramesSurvivesDifferentFrameRatesAndCameraPans() {
        for (fps in listOf(24,25,30,60)) for (width in listOf(1280,1920,3840)) {
            val scale = width / 1920.0
            val height = width * 9 / 16
            val camera = ReplayCamera.calibrate(court(scale), width, height)!!
            val clock = DoubleArray(fps * 8 + 1) { it.toDouble()/fps + .0015*(it%2) }
            fun flight(i: Int, j: Int) = Flight(listOf(TimedPoint(clock[i], ReplayPoint(.2,1.2,3.0)),
                TimedPoint(clock[j], ReplayPoint(.1,1.0,-3.0))),1.0,.2)
            val fits = listOf(flight(0,fps/2), flight(8*fps-fps/2,8*fps))
            val rally = Rally(1,0,8*fps,0.0,8.0,8.0)
            val windows = padRallyWindows(listOf(rally),8.0)
            val both = CourtSide.entries.map { side ->
                val samples = clock.indices.filter { side == CourtSide.NEAR || it%2 == 0 }.map { i ->
                    val x = .85*sin(clock[i]*3.0)
                    PlayerSample(i+1, Point(3.05+x, if (side == CourtSide.NEAR) 10.2 else 3.2))
                }
                PlayerSelection(side, PlayerTrack(samples,samples.size,emptyMap()), emptyList())
            }
            for (pan in listOf(0.0,27.0)) {
                val motion = CameraMotion(.0,clock.map { t ->
                    CameraSample(t,listOf(listOf(1.0,.0,scale*pan*t),listOf(.0,1.0,.0),listOf(.0,.0,1.0)))
                })
                fun reviewCount(loss: Double, speed: Double, drift: Double = 32.0): Int {
                    val frames = clock.mapIndexed { i,t ->
                        // At 24 fps the turns at 1.6 and 6.4 s fall between samples.
                        val x = 960 + drift*(4.0-t) + pan*t
                        val y = 592 - speed*abs(abs(t-4.0)-2.4)
                        val shuttle = if (abs(t-4.0) < loss/2) null
                            else RawShuttle((scale*x).toFloat(),(scale*y).toFloat(),1f,true)
                        RawFrame(i+1,t,shuttle,emptyList(),emptyList())
                    }
                    val raw = RawInference(RawHeader(2,fps.toDouble(),frames.size,width,height,"test"),frames,motion)
                    return reviewRallies(clock,fits,windows,both,1,raw,camera).size
                }
                val label = "fps=$fps width=$width pan=$pan"
                assertEquals(1, reviewCount(.48,200.0), label)
                assertEquals(1, reviewCount(.64,260.0), label)
                assertEquals(2, reviewCount(1.25,200.0), label)
                assertEquals(2, reviewCount(.48,200.0,90.0), label)
            }
        }
    }

    @Test fun threeRecoveredBurstsUseTheMostRecentEndAndPreserveAnExistingExchange() {
        val raw = input(second = 115)
        val third = input(second = 194)
        fun combined(broken: Int = -1): RawInference = input(broken = broken).copy(
            frames = raw.frames.mapIndexed { i,f -> if (i >= 194) third.frames[i] else f })
        val full = combined()
        val restored = empty.includeObservedExchanges(full, marks, players(), times.last())
        assertEquals(clip(50, 238), restored.clipWindows.single().rally)
        assertEquals(restored.clipWindows.map { it.rally }, restored.storedRallies)
        fun flight(i: Int, j: Int) = Flight(listOf(TimedPoint(times[i], ReplayPoint(.2,1.2,3.0)),
            TimedPoint(times[j], ReplayPoint(.1,1.0,-3.0))), 1.0, .2)
        val fits = listOf(flight(55,90),flight(118,155),flight(197,232))
        fun reviews(windows: List<ClipWindow>) = reviewRallies(times, fits, windows, players(), 1, full, view)
        assertEquals(1, reviews(emptyList()).size)
        val kept = reviews(restored.clipWindows).single()
        assertTrue(kept.start <= times[55] && kept.end >= times[232])
        val cut = empty.includeObservedExchanges(combined(175), marks, players(), times.last())
        assertTrue(cut.clipWindows.none { it.rally.startFrame < 175 && it.rally.endFrame > 175 })
    }
}
