package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.PlayerSample
import com.badmintontracker.analysis.player.PlayerTrack
import com.badmintontracker.analysis.rally.ClipWindow
import com.badmintontracker.analysis.rally.Rally
import com.badmintontracker.analysis.raw.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.*

class EndingCueTest {
    private val marks = COURT_KEYPOINT_POSITIONS.map {
        val z = it.y - 6.7
        val d = 13 - 12 * z / 13
        Point(960 + 1200 * (it.x - 3.05) / d, 540 + 1200 * 5 * z / (13 * d))
    }.let { CourtKeypoints(it[0],it[1],it[2],it[3],it[4],it[5],it[6],it[7],it[8],it[9],it[10],it[11]) }
    private val camera = ReplayCamera.calibrate(marks, 1920, 1080)!!
    private val times = DoubleArray(51) { 2.0 + it * .04 + (it % 2) * .003 }
    private val action = RallyAction(2.0, 4.0)

    private fun raw(points: List<TimedPoint>, pan: Boolean = false): RawInference {
        val samples = points.mapIndexed { i, p ->
            val pixel = camera.project(p.point)!!
            val dx = if (pan) i * 3 else 0
            RawFrame(i + 1, p.time, RawShuttle((pixel.x + dx).toFloat(), pixel.y.toFloat(), 1f, true),
                emptyList(), emptyList())
        }
        val motion = if (!pan) null else CameraMotion(0.0, samples.mapIndexed { i, f ->
            CameraSample(f.timestamp, listOf(listOf(1.0, 0.0, i * 3.0),listOf(0.0,1.0,0.0),listOf(0.0,0.0,1.0)))
        })
        return RawInference(RawHeader(2, 25.0, samples.size, 1920, 1080, "cue"), samples, camera = motion)
    }

    private fun path(x: Double, z: Double, height: Double = .04) = (25..50).map { i ->
        val u = (times[i] - 3.0)
        TimedPoint(times[i], ReplayPoint(x * u, height + (1 - u) * (1 + 5 * u), -3 + (3 + z) * u))
    }

    @Test fun fallingFitSeparatesCloseCallsFromLargeMissesOnBothLines() {
        fun cue(x: Double, z: Double, h: Double = .04): EndingKind? {
            val points = path(x, z, h)
            return raw(points).endingCue(camera, action, Flight(points, 2.0, .3))?.kind
        }
        assertEquals(EndingKind.SIDELINE, cue(2.7, 5.4))
        assertEquals(EndingKind.WIDE, cue(-3.0, 5.4))
        assertEquals(EndingKind.BASELINE, cue(.3, 6.62))
        assertEquals(EndingKind.LONG, cue(-.2, 7.14))
        assertNull(cue(1.2, 5.0))
        assertNull(cue(1.2, 7.14, 1.6))
        val points = path(-.2, 7.14)
        val fit = Flight(points, 2.0, .3)
        assertNull(raw(points.dropLast(1)).endingCue(camera, action, fit))
        assertNull(raw(path(.8, 7.14)).endingCue(camera, action, fit))
    }

    @Test fun sustainedDescentBeyondSinglesAtBothDepthsSurvivesPanAndHorizontalJitter() {
        val points = (44..50).map { i ->
            TimedPoint(times[i], ReplayPoint(3.3 + (i % 2) * .005, .7 + (50 - i) * .18, 6.5))
        }
        val falling = raw(points, pan = true)
        assertEquals(EndingKind.WIDE, falling.endingCue(camera, action, null)?.kind)
        assertNull(falling.copy(camera = CameraMotion(0.0, emptyList())).endingCue(camera, action, null))
        assertNull(raw(points.takeLast(2)).endingCue(camera, action, null))
        assertNull(raw(points.map { it.copy(point = it.point.copy(z = 1.1)) }).endingCue(camera, action, null))
        assertNull(raw(points.map { it.copy(point = it.point.copy(y = it.point.y + 2)) })
            .endingCue(camera, action, null))
    }

    private val incoming = Flight((0..35).map { i ->
        val u = i / 35.0
        TimedPoint(times[i], ReplayPoint(-1.3 * u, .85 + (1 - u) * (1 + 6 * u), -4 + 6 * u))
    }, 1.0, .35)
    private val drop = incoming.path + (36..50).map { i ->
        val u = ((i - 35) / 7.0).coerceAtMost(1.0)
        val v = ((i - 42) / 8.0).coerceAtLeast(0.0)
        TimedPoint(times[i], ReplayPoint(-1.3 + 1.5 * u, .85 + .52 * u - 1.22 * v * v, 2 - 2 * u))
    }

    @Test fun netCheckNeedsAReturnAndAnAbruptStopAtTheMeshFollowedByADrop() {
        val cue = assertNotNull(raw(drop, pan = true).endingCue(camera, action, incoming))
        assertEquals(EndingKind.NET, cue.kind)
        assertEquals(times[42], cue.time, .045)
        assertNull(raw(drop).endingCue(camera, action, null))
        val lost = raw(drop)
        assertNull(lost.copy(frames = lost.frames.mapIndexed { i, f ->
            if (i == 43) f.copy(shuttle = null) else f
        }).endingCue(camera, action, incoming))
        assertNull(raw(drop.filterIndexed { i, _ -> i !in 43..45 }).endingCue(camera, action, incoming))
        fun changed(edit: (Int, ReplayPoint) -> ReplayPoint) = raw(drop.mapIndexed { i, p ->
            p.copy(point = edit(i, p.point))
        }).endingCue(camera, action, incoming)
        assertNull(changed { i, p -> p.copy(x = p.x + (i - 42).coerceAtLeast(0) * .2) })
        assertNull(changed { i, p -> if (i < 36) p else p.copy(y = p.y + .6) })
        assertNull(changed { i, p -> if (i < 42) p else p.copy(y = 1.2) })
    }

    @Test fun netReviewUsesTheApproachBeforeTheReturnAndPreservesTheVideoClock() {
        val window = ClipWindow(Rally(1, 0, 50, 2.0, 4.0, 2.0), 2.0, 4.0)
        val rally = reviewRallies(times, listOf(incoming), listOf(window), emptyList(), 1, raw(drop), camera).single()
        val cue = assertNotNull(rally.action?.cue)
        assertEquals(EndingKind.NET, cue.kind)
        val data = ReplayData(1, times, listOf(incoming), listOf(rally))
        val feet = times.indices.map { PlayerSample(it + 1, Point(1.8, 8.7)) }
        val track = PlayerTrack(feet, feet.size, emptyMap())
        fun read(input: ReplayData) = CourtReplay.fromTracks(track, null, 25.0,
            Json.encodeToString(input))!!.rallyEnding(0)!!
        val ending = read(data)
        assertEquals(cue, ending.cue)
        assertEquals("2000-4000-2250", ending.key)
        assertEquals(ReturnPressure.PLAYABLE, ending.receiver?.pressure)
        assertEquals(times[35], ending.receiver?.arrival)
        val invalid = rally.copy(action = action.copy(cue = cue.copy(time = 5.0)))
        assertNull(read(data.copy(rallies = listOf(invalid))).cue)
    }

    @Test fun anOutHintCanUseOnlyTheHitterApproachAtAJoinedReturn() {
        val launch = incoming.path.last()
        val finish = TimedPoint(4.0, ReplayPoint(3.3, .03, -4.0))
        val wide = action.copy(possibleWide = true, cue = EndingCue(EndingKind.WIDE, 4.0))
        val near = times.map { TimedPoint(it, ReplayPoint(-1.3, 0.0, 2.0)) }
        fun movement(hit: TimedPoint, end: TimedPoint = finish): ReceiverMovement? {
            val outgoing = Flight(listOf(hit, end), 1.2, .2)
            return receiverMovement(wide, listOf(incoming, outgoing), near, emptyList())
        }
        assertEquals(true, movement(launch)?.near)
        assertEquals(launch.time, movement(launch)?.arrival)
        assertNull(movement(launch.copy(time = launch.time + .04)))
        assertNull(movement(launch.copy(point = launch.point.copy(x = .1))))
        assertNull(movement(launch, finish.copy(time = 3.8)))
        assertNull(movement(launch, finish.copy(point = finish.point.copy(y = 1.2))))
    }
}
