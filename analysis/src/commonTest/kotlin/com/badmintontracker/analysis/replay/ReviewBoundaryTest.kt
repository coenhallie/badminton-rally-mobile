package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.raw.*
import com.badmintontracker.analysis.rally.ClipWindow
import com.badmintontracker.analysis.rally.Rally
import kotlin.test.*

class ReviewBoundaryTest {
    private val frames = List(30) { i ->
        RawFrame(i+1, i/25.0, RawShuttle(800f+4*i, 510f-8*i, 1f, true), emptyList(), emptyList())
    }
    private val input = RawInference(RawHeader(2,25.0,30,1920,1080,"test"), frames)
    private val players = CourtSide.entries.map { side ->
        val samples = frames.map { PlayerSample(it.frame, Point(2.4, if (side == CourtSide.NEAR) 9.5 else 3.2)) }
        PlayerSelection(side, PlayerTrack(samples, frames.size, emptyMap()), emptyList())
    }

    @Test fun measuredMotionCanCrossAOneFrameBoundary() {
        assertTrue(input.crossesReviewBoundary(.48, .52, players))
        assertFalse(input.crossesReviewBoundary(.48, .56, players))
        assertFalse(input.crossesReviewBoundary(.48, .52, players.take(1)))
        val lost = input.copy(frames = frames.mapIndexed { i, f -> if (i == 11) f.copy(shuttle = null) else f })
        assertFalse(lost.crossesReviewBoundary(.48, .52, players))
        val cut = input.copy(frames = frames.mapIndexed { i, f ->
            if (i < 13) f else f.copy(shuttle = f.shuttle!!.copy(x = 1200f))
        })
        assertFalse(cut.crossesReviewBoundary(.48, .52, players))
        val idle = input.copy(frames = frames.map { it.copy(shuttle = frames.first().shuttle) })
        assertFalse(idle.crossesReviewBoundary(.48, .52, players))
    }

    @Test fun adjacentMeasuredPiecesOnlyJoinWithinTheSameCore() {
        val times = DoubleArray(202) { it / 25.0 }
        val stream = times.mapIndexed { i, t ->
            RawFrame(i + 1, t, RawShuttle(300f + 7 * i, 650f - 2 * i, 1f, true), emptyList(), emptyList())
        }
        val raw = RawInference(RawHeader(2, 25.0, times.size, 1920, 1080, "test"), stream)
        val sides = players.map { p ->
            val samples = stream.map { PlayerSample(it.frame, p.track.samples.first().courtPosition) }
            p.copy(track = p.track.copy(samples = samples, framesWithPose = samples.size))
        }
        fun fit(a: Int, b: Int) = Flight(listOf(TimedPoint(times[a], ReplayPoint(0.0, 1.5, 3.0)),
            TimedPoint(times[b], ReplayPoint(.3, .9, -2.0))), 2.0, .16)
        fun clip(a: Int, b: Int) = ClipWindow(Rally(1, a, b, times[a], times[b], times[b]-times[a]), times[a], times[b])
        val fits = listOf(fit(10, 40), fit(161, 191))
        fun reviews(clips: List<ClipWindow>, tracks: List<PlayerSelection>, flights: List<Flight> = fits) =
            reviewRallies(times, flights, clips, tracks, 1, raw)
        assertEquals(1, reviews(listOf(clip(0, 201)), sides).size)
        assertEquals(2, reviews(listOf(clip(0, 201)), sides.take(1)).size)
        assertEquals(2, reviews(listOf(clip(0, 100), clip(101, 201)), sides).size)
        val down = fits.first().copy(end = FlightEnd.FLOOR)
        assertEquals(2, reviews(listOf(clip(0, 201)), sides, listOf(down, fits.last())).size)
    }
}
