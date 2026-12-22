package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.raw.*
import kotlin.test.*

class RisingLiftTest {
    // Rounded, stabilized observations of the club lift. The single box in
    // the missing interval is too weak for the standard flight estimator.
    private val camera = assertNotNull(ReplayCamera.calibrate(CourtKeypoints(
        Point(616.0,581.0), Point(1009.85,579.8), Point(1873.3,897.26), Point(303.16,1041.81),
        Point(563.37,658.48), Point(1191.82,646.71), Point(585.0,626.62), Point(1119.33,620.06),
        Point(531.19,705.89), Point(1294.22,684.35), Point(867.64,623.15), Point(944.68,694.22),
    ), 1920, 1080))
    private val box = RawBox(2,.30f,957.75f,291.75f,957.75f,291.75f)
    private val pixels = ("1006,574 1008,585 1006,599 1007,608 990,491 976,415 966,364 - - - " +
        "946,232 941,213 939,195 937,182 932,169 - 930,156 928,150 925,146 922,141 922,141 " +
        "918,135 919,139 920,140 918,139 917,139 916,144 915,145 915,149 914,152 915,157 " +
        "916,165 915,171 915,178 915,186 915,194 915,204 915,212 1450,515").split(' ')
    private val raw = RawInference(RawHeader(2,30.0,pixels.size,1920,1080,"test"),pixels.mapIndexed { i,p ->
        val shuttle = if (p == "-") null else RawShuttle(p.substringBefore(',').toFloat(),
            p.substringAfter(',').toFloat(),1f,true)
        RawFrame(i + 101, i / 30.0, shuttle, if (i == 8) listOf(box) else emptyList(), emptyList())
    })
    private val players = CourtSide.entries.map { side ->
        val near = side == CourtSide.NEAR
        val feet = if (near) Point(3.0,9.5) else Point(4.7,-.7)
        val wrist = if (near) Point(1010.0,590.0) else Point(910.0,506.0)
        PlayerSelection(side, PlayerTrack(raw.frames.map { PlayerSample(it.frame,feet) },pixels.size,emptyMap()),
            raw.frames.map { PlayerPose(it.frame,it.timestamp,List(17){wrist},List(17){.9f}) })
    }
    private val later = Flight(listOf(TimedPoint(1.8,ReplayPoint(.5,1.8,-3.2)),
        TimedPoint(2.4,ReplayPoint(.5,1.7,2.0))), 2.0,.4)
    private val review = ReplayRally(.0,2.4,1.8,RallyAction(.0,2.4,returnTime = 2.4))

    private fun recover(input: RawInference = raw, tracks: List<PlayerSelection> = players,
                        original: List<Flight> = listOf(later)) =
        camera.recoverReviewFlights(input,tracks,original,listOf(review))

    @Test fun oneHeldOutDetectionCanConfirmAnOpeningArcForPlayback() {
        val flights = recover()
        assertEquals(2, flights.size)
        val visible = flights.first()
        assertTrue(visible.recovered)
        assertEquals(.1, visible.path.first().time)
        assertEquals(37 / 30.0, visible.path.last().time)
        assertTrue(visible.path.maxOf { it.point.y } in 5.5..6.7)
        assertTrue(visible.path.zipWithNext().all { (a,b) -> b.time - a.time <= MAX_GAP })
        assertNull(raw.pixel(8))
        assertNull(raw.observation(raw.frames[8], null, players))
        assertEquals(listOf(later), flights.filterNot { it.recovered })
        assertEquals(flights, recover(original = flights))
    }

    @Test fun noEstimateWithAmbiguousOrUnsupportedEvidence() {
        fun change(i: Int, f: RawFrame) = raw.copy(frames = raw.frames.mapIndexed { j,p -> if (j == i) f else p })
        for (boxes in listOf(emptyList(), listOf(box, box.copy(x1 = 959f)), listOf(box.copy(classId = 1)),
                listOf(box.copy(y1 = 450f,y2 = 453f)), listOf(box.copy(confidence = .1f)))) {
            assertEquals(listOf(later), recover(change(8,raw.frames[8].copy(boxes = boxes))))
        }
        val motion = CameraMotion(.0, raw.frames.mapIndexed { i,f ->
            CameraSample(f.timestamp, listOf(listOf(1.0,.0,.0),listOf(.0,if (i == 9) .0 else 1.0,.0),listOf(.0,.0,1.0)))
        })
        assertEquals(listOf(later), recover(raw.copy(camera = motion)))
        assertEquals(listOf(later), recover(tracks = players.map { it.copy(poses = emptyList()) }))
        assertEquals(listOf(later), recover(change(2, raw.frames[2].copy(shuttle = null))))
        assertEquals(listOf(later), recover(raw.copy(frames = raw.frames.take(22))))
    }

    @Test fun aSecondCourtCanInterruptTheIncomingFlightWithoutSupplyingAnyOfItsPath() {
        // Rounded source pixels. The other shuttle stays visible to the right
        // for five frames. Only the box detector sees the intended shuttle.
        val points = ("1097,530 1107,545 1116,561 1125,578 1080,561 1043,530 1006,509 " +
            "1881,349 1870,349 1858,350 1847,353 1836,356 889,464 877,462 865,461 " +
            "857,461 846,463 838,465 830,468 822,471 1762,402 808,480 802,486 1742,424 " +
            "792,497 787,504 783,512 778,521 772,519 767,509 764,496").split(' ')
        val check = RawBox(2,.35f,966f,489.75f,966f,489.75f)
        val input = raw.copy(header = raw.header.copy(totalFrames = points.size), frames = points.mapIndexed { i,p ->
            RawFrame(i+101,i/30.0,RawShuttle(p.substringBefore(',').toFloat(),
                p.substringAfter(',').toFloat(),1f,true),if (i == 8) listOf(check) else emptyList(),emptyList())
        })
        val tracked = players.map { player ->
            val near = player.side == CourtSide.NEAR
            val wrist = if (near) Point(1110.0,581.0) else Point(778.0,523.0)
            val feet = if (near) Point(4.2,9.3) else Point(2.2,2.1)
            player.copy(track = PlayerTrack(input.frames.map { PlayerSample(it.frame,feet) },points.size,emptyMap()),
                poses = input.frames.map { PlayerPose(it.frame,it.timestamp,List(17){wrist},List(17){.9f}) })
        }
        val hit = TimedPoint(28/30.0,ReplayPoint(-.88,1.08,-4.56))
        val next = later.copy(path = listOf(hit,later.path.last()))
        val contact = RacketContact(hit.time,hit.point,null,ContactReach.RIGHT)
        val rally = review.copy(contacts = listOf(contact))
        fun retry(boxes: List<RawBox>, region: ReplayRally = rally) = camera.recoverReviewFlights(
            input.copy(frames = input.frames.mapIndexed { i,f -> if (i==8) f.copy(boxes=boxes) else f }),
            tracked, listOf(next), listOf(region))
        val flights = retry(listOf(check))
        assertEquals(2,flights.size)
        val flight = flights.first()
        assertTrue(flight.recovered)
        assertEquals(.1,flight.path.first().time)
        assertEquals(hit,flight.path.last())
        assertTrue(flight.path.all { camera.project(it.point)!!.x < 1200 })
        assertEquals(next,flights.last())
        val earlier = later.copy(path = listOf(TimedPoint(.0,hit.point),TimedPoint(.05,hit.point)))
        assertEquals(listOf(earlier,flight,next),
            camera.recoverReviewFlights(input,tracked,listOf(earlier,next),listOf(rally)))
        val overlapping = earlier.copy(path = listOf(earlier.path.first(),TimedPoint(.3,hit.point)))
        assertEquals(listOf(overlapping,next),
            camera.recoverReviewFlights(input,tracked,listOf(overlapping,next),listOf(rally)))
        assertEquals(flight,retry(listOf(check.copy(x1=960f,y1=488f,x2=964f,y2=492f))).first())
        for (boxes in listOf(emptyList(),listOf(check,check),listOf(check.copy(x1=1200f,x2=1204f)),
            listOf(check.copy(x1=962f)),listOf(check.copy(x1=968f,x2=964f)))) {
            assertEquals(listOf(next),retry(boxes))
        }
        fun replacePixel(i: Int, pixel: RawShuttle?) = input.copy(frames =
            input.frames.mapIndexed { j,f -> if (i == j) f.copy(shuttle = pixel) else f })
        val lost = input.copy(camera = CameraMotion(.0, input.frames.mapIndexed { i,f ->
            CameraSample(f.timestamp, listOf(listOf(1.0,.0,.0),listOf(.0,if (i==9) .0 else 1.0,.0),listOf(.0,.0,1.0)))
        }))
        for (invalid in listOf(lost, replacePixel(9,null), replacePixel(12,input.frames[11].shuttle),
            replacePixel(8,RawShuttle(790f,615f,1f,true)))) {
            assertEquals(listOf(next),camera.recoverReviewFlights(invalid,tracked,listOf(next),listOf(rally)))
        }
        for (side in CourtSide.entries) {
            val partial = tracked.map { if (it.side == side) it.copy(poses = emptyList()) else it }
            assertEquals(listOf(next),camera.recoverReviewFlights(input,partial,listOf(next),listOf(rally)))
        }
        assertEquals(listOf(next),retry(listOf(check),review))
        assertEquals(listOf(next),retry(listOf(check),rally.copy(videoContacts =
            listOf(VideoContactWindow(.4,.5,.6,false)))))
    }
}
