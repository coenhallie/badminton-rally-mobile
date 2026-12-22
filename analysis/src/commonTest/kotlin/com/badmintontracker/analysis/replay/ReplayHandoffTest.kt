package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.CourtAnalysis
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.player.PlayerSample
import com.badmintontracker.analysis.player.PlayerTrack
import com.badmintontracker.analysis.player.RallyWindow
import kotlinx.serialization.json.Json
import kotlin.test.*

class ReplayHandoffTest {
    private val times = DoubleArray(401) { it / 25.0 }
    private val first = ReplayRally(.08, 2.12, .4, RallyAction(.08, 2.12))
    private val play = ReplayRally(6.8, 15.0, 13.4, RallyAction(6.8, 15.0, returnTime = 10.0))
    private val timing = CourtTiming("fixture", listOf(DetectorBounds(.4, 15.0, .0, 16.0)))
    private fun flight(from: Int, to: Int, a: Double, b: Double) = Flight(
        (from..to).map { i ->
            val t = (i-from).toDouble() / (to-from)
            TimedPoint(times[i], ReplayPoint(1.0-2*t, .9 + 8*t*(1-t), a + (b-a)*t))
        }, 2.0, 1.0,
    )
    private val feed = flight(10, 40, -7.2, 2.0)
    private val rally = listOf(flight(200, 225, 2.0, -4.0), flight(225, 250, -4.0, 2.0))
    private val marks = (34..50).map { i ->
        val d = i - 40
        VideoShuttle(i, .38 + .002 * kotlin.math.abs(d),
            .51 + if (d < 0) .016*d else .001*d*(d-12))
    }
    private val data = ReplayData(101, times, listOf(feed) + rally, listOf(first, play), marks, timing)
    private fun track(z: Double, moving: Boolean = false) = PlayerTrack(times.indices.map { i ->
        PlayerSample(101 + i, Point(3.05 + (if (z > 0) -.4 else 1.4) +
            (if (moving && i in 16..36) .85 else .0), 6.7 + z))
    }, times.size, emptyMap())
    private val near = track(2.0)
    private val far = track(-7.1)
    private fun replay(record: ReplayData, receiver: PlayerTrack? = near, sender: PlayerTrack? = far) =
        assertNotNull(CourtReplay.fromTracks(receiver, sender, 25.0, Json.encodeToString(record)))

    @Test fun setupIsStillSeekableButDoesNotCountAsPlay() {
        val rep = replay(data)
        assertEquals(1, rep.rallyCount)
        assertEquals(play.start, rep.rallyTime(0, false))
        assertEquals(play.start, rep.openingTime)
        assertEquals(3, rep.shotCount)
        assertEquals(.4, rep.shotTime(0))
        assertNotNull(rep.frameAt(1.2).shuttle)
        assertNotNull(rep.videoShuttle(1.8))
        val study = CourtAnalysis(near, far, 25.0, rep, emptyList(), false, "6800")
        assertEquals(listOf(RallyWindow(2, play.start, play.end)), study.windows)
        assertTrue(study.reversedAt(7.0))
        assertEquals(study.windows, study.switchWindows)
        assertEquals("", study.toggled(2))
        val cleared = CourtAnalysis(near, far, 25.0, rep, emptyList(), false, "")
        assertTrue(cleared.switchWindows.isEmpty())
        assertEquals("", cleared.toggled(2))
        assertTrue(cleared.heat(CourtSide.NEAR, true, false).observedSeconds in 8.1..8.4)
        assertTrue(cleared.heat(CourtSide.NEAR, false, false).observedSeconds >= 15.9)
        val cloud = listOf(RallyWindow(7, .0, 15.0))
        assertEquals(cloud, CourtAnalysis(near, far, 25.0, rep, cloud, true, "").windows)
    }

    @Test fun separateClipsAndOneVideoOnlyTouchAtReceiptAreSupported() {
        val bounds = listOf(DetectorBounds(.4, 1.6, .0, 3.1), DetectorBounds(7.0, 14.0, 5.0, 15.5))
        val received = first.copy(videoContacts = listOf(VideoContactWindow(1.52, 1.6, 1.68, true)))
        val rep = replay(data.copy(rallies = listOf(received, play), timing = timing.copy(bounds = bounds)))
        assertEquals(1, rep.rallyCount)
        assertEquals(listOf(RallyWindow(2, play.start, play.end)),
            CourtAnalysis(near, far, 25.0, rep, emptyList(), false, "").windows)
    }

    @Test fun aShotIntoTheNetOrTheFloorAfterTheFeedMakesItAPoint() {
        for (end in listOf(FlightEnd.NET, FlightEnd.FLOOR)) {
            val missed = flight(41, 53, 2.0, if (end == FlightEnd.NET) .1 else 4.0).copy(end = end)
            val rep = replay(data.copy(flights = listOf(feed, missed) + rally))
            assertEquals(2, rep.rallyCount, "$end")
            assertEquals(feed.path.first().time, rep.openingTime, "$end")
        }
    }

    @Test fun retainPossiblePointsAndUncertainTracking() {
        val contact = RacketContact(1.6, feed.path.last().point, null, ContactReach.UNCLEAR)
        for (opening in listOf(
            first.copy(contacts = listOf(contact)),
            first.copy(videoContacts = listOf(VideoContactWindow(.4, .48, .52, false))),
            first.copy(action = first.action!!.copy(possibleWide = true)),
            first.copy(action = first.action!!.copy(returnTime = 1.6)),
        )) assertEquals(2, replay(data.copy(rallies = listOf(opening, play))).rallyCount)
        for (record in listOf(
            data.copy(flights = listOf(flight(10, 40, -4.0, 2.0)) + rally),
            data.copy(flights = listOf(feed.copy(recovered = true)) + rally),
            data.copy(flights = listOf(feed, flight(40, 49, 2.0, -2.0)) + rally),
            data.copy(flights = listOf(feed, rally.first())),
            data.copy(marks = marks.take(7)),
            data.copy(marks = marks.map { it.copy(x = .4) }),
            data.copy(marks = marks.map { it.copy(y = .6 - .01*(it.index-40)) }),
            data.copy(timing = null),
            data.copy(timing = timing.copy(cameraBreaks = listOf(131))),
            data.copy(timing = timing.copy(bounds = listOf(DetectorBounds(.4, 15.0, .0, 14.5)))),
            data.copy(rallies = listOf(first, play.copy(start = 4.0))),
        )) assertEquals(2, replay(record).rallyCount)
        assertEquals(2, replay(data, track(2.0, moving = true)).rallyCount)
        assertEquals(2, replay(data, sender = track(-4.0)).rallyCount)
        assertEquals(2, replay(data, receiver = null).rallyCount)
        assertEquals(1, replay(data.copy(rallies = listOf(first), flights = listOf(feed))).rallyCount)
    }
}
