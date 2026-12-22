package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.rally.*
import kotlinx.serialization.json.Json
import kotlin.test.*

/** Clips of a recording that shows some pictures twice. Its frames are numbered from 1, a clip counts them from 0. */
class RepeatedFramesTest {
    private val serve = rally(ReplayPoint(.5, 1.1, 2.2) to 1.6, ReplayPoint(-1.4, 2.5, -5.4) to 1.2, ReplayPoint(1.2, .8, 4.0) to 0.0)
    /** 25 pictures a second in a 30 fps file: every sixth frame repeats the fifth. */
    private val scene = scene(serve, content = { i -> (i - i/6 - if (i%6 == 5) 1 else 0)/25.0 })
    private val times = scene.raw.frames.map { it.timestamp }
    private fun clip(from: Int, to: Int) =
        ClipWindow(Rally(1, from, to, times[from], times[to], times[to]-times[from]), times[from], times[to])

    @Test fun aClipStartsAndEndsAtThePicturesThatWereOnScreen() {
        val pictures = assertNotNull(scene.raw.distinctPictures(scene.players))
        fun taken(picture: Int) = pictures.raw.frames.getOrNull(picture)?.timestamp
        for (i in 0 until times.lastIndex) {
            val rally = pictures.onContentClock(listOf(clip(i, i+1))).single().rally
            assertEquals(scene.content[i] to scene.content[i+1], taken(rally.startFrame) to taken(rally.endFrame), "clip from frame $i")
        }
    }

    @Test fun aClipThatEndsOnARepeatedLastPictureKeepsItsReview() {
        val last = times.indices.last { it%6 == 5 }
        assertEquals(scene.content[last-1], scene.content[last])
        val video = scene.raw.copy(frames = scene.raw.frames.take(last+1), contentTimes = scene.content.take(last+1))
        val data = Json.decodeFromString<ReplayData>(assertNotNull(
            reconstructReplay(video, simulatedMarks, scene.players, listOf(clip(15, last)))))
        // Without a clip a review has no action.
        val action = assertNotNull(data.rallies.single().action)
        assertEquals(serve.first().start, action.start, .07)
        assertEquals(serve.last().end, action.end, .07)
    }
}
