package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.Phase1Output
import com.badmintontracker.analysis.rally.*
import com.badmintontracker.analysis.raw.*
import kotlinx.serialization.json.Json
import kotlin.test.*

/** Rallies cut from the solved flights, where the detectors found none. */
class FlightRalliesTest {
    private val empty = Phase1Output(emptyList(), emptyList(), emptyMap())
    private val video = RawInference(RawHeader(2, 25.0, 1000, 1920, 1080, "test"),
        List(1000) { RawFrame(it+1, it/25.0, null, emptyList(), emptyList()) })

    private fun flight(from: Double, to: Double, end: FlightEnd = FlightEnd.PLAYER) = Flight(
        listOf(TimedPoint(from, ReplayPoint(0.0, 1.0, 4.0)), TimedPoint(to, ReplayPoint(0.0, 1.0, -4.0))), 1.0, .2, end = end)
    private fun rallies(vararg flights: Flight) =
        video.flightRallies(flights.toList()).map { it.startTimestamp to it.endTimestamp }

    @Test fun twoFlightsMakeARallyAndOneDoesNot() {
        assertEquals(listOf(4.0 to 6.2), rallies(flight(4.0, 5.0), flight(5.2, 6.2)))
        assertEquals(emptyList(), rallies(flight(4.0, 5.0)))
    }

    @Test fun aRallyGoesOnWhereOneFlightWasMissed() {
        assertEquals(listOf(4.0 to 8.0), rallies(flight(4.0, 5.0), flight(7.0, 8.0)))
        assertEquals(emptyList(), rallies(flight(4.0, 5.0), flight(7.04, 8.0)))
        // Every pause counts from the flight before it.
        assertEquals(listOf(4.0 to 11.0, 20.0 to 22.0), rallies(
            flight(4.0, 5.0), flight(7.0, 8.0), flight(10.0, 11.0), flight(20.0, 21.0), flight(21.0, 22.0)))
    }

    @Test fun aReturnIntoTheNetIsASecondShotAndTheRallyIsOver() {
        assertEquals(listOf(4.0 to 6.0), rallies(flight(4.0, 5.0), flight(5.0, 6.0, FlightEnd.NET)))
        assertEquals(listOf(4.0 to 6.0, 7.0 to 9.0), rallies(
            flight(4.0, 5.0), flight(5.0, 6.0, FlightEnd.FLOOR), flight(7.0, 8.0), flight(8.0, 9.0)))
    }

    private val serve = rally(ReplayPoint(.5, 1.1, 2.2) to 1.6, ReplayPoint(-1.4, 2.5, -5.4) to 1.2, ReplayPoint(1.2, .8, 4.0) to 0.0)

    /** The clip that these flights add to a video without any. */
    private fun added(solved: SolvedFlights): ClipWindow {
        val result = empty.includeFlightRallies(solved, solved.raw.frames.last().timestamp)
        assertEquals(result.storedRallies, result.clipWindows.map { it.rally })
        return result.clipWindows.single()
    }

    @Test fun theClipRunsFromTheServeToTheLastHitWithTheUsualPadding() {
        val s = scene(serve, quiet = 3.0)
        val clip = added(solveFlights(s.raw, simulatedMarks, s.players))
        assertEquals(serve.first().start, clip.rally.startTimestamp, .05)
        assertEquals(serve.last().end, clip.rally.endTimestamp, .05)
        assertEquals(0.0, clip.clipStart)
        assertEquals(clip.rally.endTimestamp+CLIP_POST_ROLL_S, clip.clipEnd)
    }

    @Test fun withRepeatedPicturesTheClipIsStillCutFromTheVideoItself() {
        // 25 pictures a second in a 30 fps file: every sixth frame repeats the fifth.
        // The pictures were taken a second later than the file says.
        fun content(i: Int): Double { val k = i - i/6; return 1 + (if (i%6 == 5) k-1 else k)/25.0 }
        val shots = serve.map { Shot(it.from, it.to, it.start+21, it.seconds) }
        val s = scene(shots, content = ::content)
        val solved = solveFlights(s.raw, simulatedMarks, s.players)
        val clip = added(solved)
        val rally = clip.rally
        assertEquals(s.raw.frames[rally.startFrame].timestamp, rally.startTimestamp)
        assertEquals(s.raw.frames[rally.endFrame].timestamp, rally.endTimestamp)
        assertEquals(serve.first().start+20, rally.startTimestamp, .07)
        assertEquals(serve.last().end+20, rally.endTimestamp, .07)
        // The replay finds the clip where these flights are. Without a clip a review has no action.
        val action = Json.decodeFromString<ReplayData>(assertNotNull(solved.replay(listOf(clip)))).rallies.single().action
        assertEquals(rally.startTimestamp to rally.endTimestamp, action?.let { it.start to it.end })
    }

    @Test fun aPauseLongerThanAMissedFlightLeavesTwoClipsHoweverShortItIs() {
        // Less than the 3.1 s that an added rally keeps from a clip that was there.
        val found = video.flightRallies(listOf(flight(5.0, 6.0), flight(6.0, 7.0), flight(9.52, 10.52), flight(10.52, 11.52)))
        val clips = empty.withAdditionalRallies(found, 40.0).clipWindows
        assertEquals(listOf(5.0 to 7.0, 9.52 to 11.52), clips.map { it.rally.startTimestamp to it.rally.endTimestamp })
        assertTrue(clips[0].clipEnd > clips[1].clipStart, "only the padding overlaps")
    }

    @Test fun aClipThatIsThereStaysAsItIs() {
        fun clips(start: Double, end: Double) = Rally(1, (start*25).toInt(), (end*25).toInt(), start, end, end-start).let {
            Phase1Output(listOf(it), padRallyWindows(listOf(it), 40.0), emptyMap())
        }
        fun with(clips: Phase1Output) = clips.withAdditionalRallies(video.flightRallies(listOf(flight(10.0, 11.0), flight(11.0, 12.0))), 40.0)
        for (near in listOf(clips(10.4, 11.0), clips(15.0, 20.0), clips(1.0, 7.0))) assertSame(near, with(near))
        val far = clips(15.2, 20.0)
        val both = with(far)
        assertEquals(listOf(10.0, 15.2), both.clipWindows.map { it.rally.startTimestamp })
        assertEquals(listOf(8.0 to 13.5, far.clipWindows.single().let { it.clipStart to it.clipEnd }), both.clipWindows.map { it.clipStart to it.clipEnd })
    }
}
