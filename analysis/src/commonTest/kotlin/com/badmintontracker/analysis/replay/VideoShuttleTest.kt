package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.rally.*
import com.badmintontracker.analysis.raw.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.*

class VideoShuttleTest {
    private val times = DoubleArray(42) { 1.0 + it / 30.0 }
    private fun arc(missing: IntRange = 21..23, top: Int = 0, offset: Int = 0) = RawInference(
        RawHeader(2, 30.0, times.size, 1920, 1080, "test"),
        times.indices.map { i ->
            val px = 600 + 8*i + if (i > missing.last) offset else 0
            val py = top + (i-22)*(i-22)
            RawFrame(i+1, times[i], if (i in missing) null else RawShuttle(px.toFloat(), py.toFloat(), 1f, true),
                emptyList(), emptyList())
        },
    )

    private fun review(raw: RawInference): ReplayRally {
        val window = ClipWindow(Rally(1,0,41,1.0,times.last(),times.last()-1),1.0,times.last())
        return reviewRallies(times, emptyList(), listOf(window), emptyList(), 1, raw).single()
    }

    @Test fun selectedCloudMarkersSurviveSlowClearsAndBoxOnlyFramesWithoutFillingGaps() {
        val original = arc()
        val input = original.copy(
            header = original.header.copy(modelVersion = "cloud:pose:build:shuttle-v1"),
            frames = original.frames.mapIndexed { i, frame ->
                when (i) {
                    10, 11, 12 -> frame.copy(shuttle = RawShuttle(681f, 120f, .81f, true))
                    21 -> frame.copy(boxes = listOf(RawBox(2, .39f, 768f, 10f, 768f, 10f)))
                    23 -> frame.copy(boxes = listOf(RawBox(2, .95f, -8f, 10f, -8f, 10f)))
                    else -> frame
                }
            },
        )
        val clip = ClipWindow(Rally(1, 6, 32, times[6], times[32], times[32]-times[6]), times[0], times.last())
        fun marks(raw: RawInference) = raw.videoShuttles(emptyList(), listOf(clip, clip))
        val decoded = RawInferenceCodec.decode(RawInferenceCodec.encode(input))
        val result = marks(decoded)
        assertEquals((6..32).filter { it != 22 && it != 23 }, result.map { it.index })
        assertEquals(.4, result.single { it.index == 21 }.x, .000001)
        val lostCamera = decoded.copy(camera = CameraMotion(times.first(), emptyList()))
        assertNull(lostCamera.stabilized(Point(768.0, 10.0), times[21]))
        assertEquals(result, marks(lostCamera))
        assertTrue(marks(original).isEmpty())
        assertTrue(marks(input.copy(header = input.header.copy(modelVersion = "device:shuttle-v1"))).isEmpty())
        assertTrue(input.videoShuttles(emptyList()).isEmpty())
    }

    @Test fun aBriefTopExitCanContinueReviewWithoutInventingPositions() {
        val raw = arc()
        val rally = review(raw)
        assertEquals(times.last(), rally.end)
        val marks = raw.videoShuttles(listOf(rally))
        val data = ReplayData(1, times, emptyList(), listOf(rally), marks)
        val track = PlayerTrack(times.indices.map { PlayerSample(it+1, Point(3.05, 9.0)) }, times.size, emptyMap())
        fun load(d: ReplayData) = assertNotNull(CourtReplay.fromTracks(track, null, 30.0, Json.encodeToString(d)))
        val replay = load(data)
        assertEquals(0, replay.shotCount)
        assertNull(replay.rallyEnding(0)?.receiver)
        assertNull(replay.videoShuttle(times[22]))
        assertNull(replay.videoShuttle(times.last() + .5))
        assertNull(load(data.copy(marks = emptyList())).videoShuttle(times[32]))
        val p = assertNotNull(replay.videoShuttle(times[32] - .0005))
        assertEquals((600 + 32*8)/1920.0, p.x, .0001)
        assertEquals(100/1080.0, p.y, .0001)
    }

    @Test fun neverConnectAnInteriorDropoutLongGapOrUnrelatedObject() {
        for (raw in listOf(arc(top = 120), arc(21..26), arc(offset = 400))) {
            assertEquals(times[20], review(raw).end)
        }
    }

    @Test fun aGapUsesOnlyReachableBoxesAndStillSupportsBoxOnlyFootage() {
        fun candidate(x: Float, confidence: Float) = RawBox(2, confidence, x, 2f, x, 2f)
        val raw = arc()
        val remote = candidate(1580f, .97f)
        val close = candidate(776f, .72f)
        fun select(input: RawInference, boxes: List<RawBox>): Point? {
            val frame = input.frames[22].copy(boxes = boxes)
            return input.observation(frame, null, emptyList())?.pixel
        }
        assertNull(select(raw, listOf(remote)))
        assertEquals(776.0, select(raw, listOf(remote, close))?.x)
        assertNull(select(raw, listOf(close.copy(confidence = .55f))))
        assertEquals(1580.0, select(arc(missing = 12..31), listOf(remote))?.x)
        assertEquals(776.0, select(arc(missing = IntRange.EMPTY), listOf(remote))?.x)
    }

    @Test fun aSecondVisibleExchangeInsideOneClipCanShowMarksWithoutMakingAnotherReview() {
        val source = arc()
        val supported = source.copy(frames = source.frames.map { frame ->
            val s = frame.shuttle ?: return@map frame
            frame.copy(boxes = listOf(RawBox(2, .82f, s.x, s.y, s.x, s.y)))
        })
        val window = ClipWindow(Rally(1, 2, 39, times[2], times[39], times[39] - times[2]), times[0], times[41])
        val r = review(source).copy(start = times[28], action = RallyAction(times[28], times.last()))
        val points = supported.videoShuttles(listOf(r), listOf(window))
        assertTrue(points.any { it.index == 10 })
        assertTrue(points.none { it.index < 2 || it.index in 21..23 })
        assertTrue(points.zipWithNext().all { (a, b) -> b.index > a.index })
        assertTrue(source.videoShuttles(listOf(r), listOf(window)).none { it.index < 28 })
        val stationary = supported.copy(frames = List(times.size) { supported.frames[4].copy(timestamp = times[it]) })
        assertTrue(stationary.videoShuttles(listOf(r), listOf(window)).isEmpty())
    }

    @Test fun aLongExchangeShowsItsOpeningEvenWhenReviewSeeksToTheLastSeconds() {
        val raw = arc()
        val r = review(raw).copy(review = times[28])
        val points = raw.videoShuttles(listOf(r))
        assertTrue(points.any { it.index == 7 })
        assertTrue(points.none { it.index in 21..23 })
        assertTrue(points.zipWithNext().all { (a, b) -> b.index > a.index })
    }

    @Test fun aLostCameraBreaksLegacyMarkerPathsEvenWhenTheDetectorsAgree() {
        val original = arc(missing = IntRange.EMPTY)
        val input = original.copy(
            frames = original.frames.map { f ->
                val s = checkNotNull(f.shuttle)
                f.copy(boxes = listOf(RawBox(2, .9f, s.x, s.y, s.x, s.y)))
            },
            camera = CameraMotion(times.first(), times.mapIndexed { i, t ->
                val yScale = if (i in 15..24) 0.0 else 1.0
                CameraSample(t, listOf(listOf(1.0,0.0,0.0), listOf(0.0,yScale,0.0), listOf(0.0,0.0,1.0)))
            }),
        )
        val window = ClipWindow(Rally(1, 0, 41, times[0], times[41], times[41]-times[0]), times[0], times[41])
        val markers = input.videoShuttles(listOf(review(original)), listOf(window))
        assertTrue(markers.any { it.index == 6 } && markers.any { it.index == 36 })
        assertTrue(markers.none { it.index in 15..24 })
    }

    @Test fun theMarkerNeedsActualMotionAndStaysInsideTheMeasuredAction() {
        val raw = arc()
        val r = review(raw).copy(review = times[28], action = RallyAction(times[28], times[38]))
        val changed = raw.copy(frames = raw.frames.mapIndexed { i, frame ->
            if (i == 32) frame.copy(shuttle = RawShuttle(1620f, 900f, 1f, true)) else frame
        })
        val points = changed.videoShuttles(listOf(r))
        assertTrue(points.isNotEmpty())
        assertTrue(points.none { it.index !in 28..38 || it.index == 32 })
        val static = raw.copy(frames = raw.frames.map { it.copy(shuttle = RawShuttle(30f, 70f, 1f, true)) })
        assertTrue(static.videoShuttles(listOf(r)).isEmpty())
        assertTrue(raw.videoShuttles(listOf(r.copy(action = null))).isEmpty())
    }
}
