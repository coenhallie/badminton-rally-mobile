package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.rally.*
import com.badmintontracker.analysis.raw.*
import com.badmintontracker.analysis.replay.*
import kotlinx.serialization.json.*
import kotlin.test.*

class AnalysisTimingTest {
    @Test fun detectorBoundsTravelWithTheTrackEvenWithoutExportingVideo() {
        val p = COURT_KEYPOINT_POSITIONS.map { Point(150 + 40*it.x, 20 + 40*it.y) }
        val marks = CourtKeypoints(p[0],p[1],p[2],p[3],p[4],p[5],p[6],p[7],p[8],p[9],p[10],p[11])
        val raw = RawInference(RawHeader(2,25.0,101,640,720,"clock"),
            (0..100).map { RawFrame(it+1,it/25.0,null,emptyList(),emptyList()) })
        val track = PlayerTrack((45..60).map { PlayerSample(it, Point(3.05,10.0)) },101,emptyMap())
        val selection = PlayerSelection(CourtSide.NEAR,track,emptyList())
        val clip = ClipWindow(Rally(1,25,75,1.0,3.0,2.0),0.0,4.0)
        val encoded = assertNotNull(reconstructReplay(raw,marks,listOf(selection),listOf(clip)))
        val data = Json.parseToJsonElement(encoded).jsonObject
        val timing = assertNotNull(data["timing"]).jsonObject
        val core = timing.getValue("bounds").jsonArray.single().jsonObject
        assertEquals(1.0, core.getValue("start").jsonPrimitive.double)
        assertEquals(3.0, core.getValue("end").jsonPrimitive.double)
        assertEquals(4.0, core.getValue("clipEnd").jsonPrimitive.double)
        assertTrue(timing.getValue("run").jsonPrimitive.content.isNotBlank())
        assertTrue(assertNotNull(CourtReplay.fromTracks(track,null,25.0,encoded)).hasSourceTimes)

        // A handheld archive repeats its first timestamp. Keep the new detector
        // intervals, never the stale clip file, and use the one-based frame origin.
        val repeated = raw.copy(frames = raw.frames.mapIndexed { i, f ->
            if (i == 1) f.copy(timestamp = 0.0) else f
        })
        val fallback = assertNotNull(reconstructReplay(repeated, marks, listOf(selection), listOf(clip)))
        val replay = assertNotNull(CourtReplay.fromTracks(track, null, 25.0, fallback))
        val study = CourtAnalysis(track, null, 25.0, replay, listOf(RallyWindow(5, 7.0, 8.0)), false, "")
        assertFalse(study.hasSourceTimes)
        assertEquals(listOf(RallyWindow(1, 0.0, 4.0)), study.windows)
        assertTrue(study.uncertain(1))
        assertEquals(44.0/25, replay.start, 1e-6)
        assertEquals(1..101, CourtClock(25.0, 1).frames(study.windows.single()))
    }
}
