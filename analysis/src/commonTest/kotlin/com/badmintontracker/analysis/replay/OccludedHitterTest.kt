package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import com.badmintontracker.analysis.geometry.CourtKeypoints
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.raw.*
import kotlin.test.*

class OccludedHitterTest {
    private val camera = assertNotNull(ReplayCamera.calibrate(CourtKeypoints(
        Point(616.0,581.0), Point(1009.9,579.8), Point(1873.3,897.3), Point(303.2,1041.8),
        Point(563.4,658.5), Point(1191.8,646.7), Point(585.0,626.6), Point(1119.3,620.1),
        Point(531.2,705.9), Point(1294.2,684.4), Point(867.6,623.1), Point(944.7,694.2),
    ), 1920, 1080))
    // Stabilized image points, rounded to a tenth of a pixel. No images or identities.
    private val exchange = """
        651.9,611.4 651.1,551.8 656.0,484.7 659.0,456.2 660.0,424.6 659.9,397.9 660.3,369.2
        662.3,353.0 663.2,340.3 663.7,328.8 665.6,318.6 666.7,310.0 668.3,302.1 667.4,297.3
        668.8,293.4 669.0,291.0 669.4,289.3 671.1,288.8 671.9,288.7 672.5,288.9 673.9,292.1
        675.2,294.8 676.2,296.6 676.9,300.9 677.8,306.4 680.1,311.5 680.3,317.2 681.9,324.1
        684.3,332.2 684.4,339.5 684.6,348.3 687.5,355.6 688.0,363.9 689.6,373.8 691.7,384.5
        691.8,395.6 692.4,406.3 694.6,416.0 695.1,428.7 695.4,438.1 696.1,448.6 698.7,460.0
        727.9,458.5 760.8,448.6 789.0,442.7 816.0,439.2 842.0,435.2 870.5,432.1 889.0,431.4
        911.0,431.2 935.6,431.1 954.4,432.8 977.3,434.9 996.8,437.4 1014.0,441.6 1032.3,447.0
        1048.5,453.0 1064.6,459.0 1081.2,466.4 1097.6,476.4 1112.6,484.0 1126.7,494.7 1141.6,507.8
        1157.4,521.1 1172.0,534.8 1186.1,550.3 1197.9,565.2 1211.5,581.3 1221.4,596.1 1231.7,614.9
        1239.7,624.5
    """
    private val serve = """
        1008.9,609.7 992.1,493.0 981.7,434.7 971.8,373.8 963.9,328.8 957.9,292.8 951.8,263.8
        947.2,234.7 942.9,215.5 941.0,198.6 937.3,184.3 933.5,170.5 932.3,165.0 931.6,157.4
        929.7,151.8 927.8,148.1 923.3,142.1 923.4,140.9 917.8,136.8 919.6,140.6 924.1,140.6
        920.3,141.5 919.3,141.1 918.0,144.6 916.7,148.0 916.7,150.7 916.7,154.6 917.1,159.8
        917.4,166.8 917.0,173.0 917.6,180.6 916.4,187.9 916.6,195.8 916.6,205.8 917.1,213.5
        920.4,219.3 917.6,232.0 918.2,241.7 919.8,252.1 920.4,267.9 921.1,276.7 920.5,286.1
        920.5,298.0 920.5,308.4 920.5,322.3 921.5,333.6 921.1,345.0 920.6,358.4 921.1,370.3
        921.4,381.7 921.2,393.4 922.1,405.3 923.7,418.0 931.9,431.1 947.7,431.8 966.1,435.0
        980.5,437.6 992.8,442.4 1005.2,446.3 1016.7,451.6 1029.2,459.0 1040.4,466.8 1050.1,475.3
        1061.3,483.8 1071.6,494.0 1081.8,506.2 1090.3,518.4 1100.1,532.7 1108.6,547.1 1118.7,563.5
        1126.9,579.5
    """
    private fun time(i: Int) = 1.0 + i / 30.0
    private class Sample(val raw: RawInference, val players: List<PlayerSelection>,
                         val flights: List<Flight>, val rally: ReplayRally)
    private fun sample(opening: Boolean = false, hidden: IntRange = if (opening) 47..53 else 41..42,
                       footOffset: Double = .0, hideWrists: Boolean = false): Sample {
        val text = if (opening) serve else exchange
        val frames = text.trim().split(Regex("""\s+""")).mapIndexed { i, pair ->
            val (x,y) = pair.split(",").map { it.toFloat() }
            RawFrame(i+8, time(i), RawShuttle(x, y, .85f, true), emptyList(), emptyList())
        }
        val raw = RawInference(RawHeader(2, 30.0, frames.size, 1920, 1080, "test"), frames)
        val players = CourtSide.entries.map { side ->
            val near = side == CourtSide.NEAR
            val samples = frames.mapIndexedNotNull { i, f ->
                if (!near && i in hidden) return@mapIndexedNotNull null
                val foot = when {
                    !near && opening -> Point(4.86 + footOffset, -1.74)
                    !near -> Point(2.26 + footOffset, -.31)
                    opening && i == 0 -> Point(2.96,9.68)
                    opening -> Point(3.65,10.10)
                    i == 0 -> Point(1.89,8.71)
                    else -> Point(4.44,9.25)
                }
                PlayerSample(f.frame,foot)
            }
            val poses = samples.map {
                val i = it.frame - 8
                val wrist = when {
                    !near && opening -> Point(960.0,481.0)
                    !near -> Point(737.0,493.0)
                    opening && i == 0 -> Point(980.0,548.0)
                    opening -> Point(1088.0,530.0)
                    i == 0 -> Point(707.0,580.0)
                    else -> Point(1170.0,589.0)
                }
                PlayerPose(it.frame, time(i), List(17) { wrist }, List(17) { if (hideWrists && !near) .0f else .91f })
            }
            PlayerSelection(side, PlayerTrack(samples, frames.size, emptyMap()), poses)
        }
        val left = TimedPoint(time(0), ReplayPoint(-2.217,.619,1.903))
        val right = TimedPoint(time(70), if (opening) ReplayPoint(1.186,.914,2.84) else ReplayPoint(2.035,.655,2.919))
        val far = ReplayPoint(.0,1.8,-4.0)
        val flights = listOfNotNull(
            if (opening) null else Flight(listOf(TimedPoint(time(-20),far),left),1.5,.23),
            Flight(listOf(right,TimedPoint(time(90),far)),2.3,.4)
        )
        return Sample(raw,players,flights, ReplayRally(time(0),time(90),time(0),RallyAction(time(0),time(90))))
    }
    private fun recover(s: Sample, raw: RawInference = s.raw, flights: List<Flight> = s.flights,
                        rally: ReplayRally = s.rally) = camera.recoverReviewFlights(raw,s.players,flights,listOf(rally))

    @Test fun missingHitterRestoresBothSidesOfTheTurnWithoutMovingEitherNeighbour() {
        val s = sample()
        val result = recover(s)
        assertEquals(4,result.size)
        assertEquals(s.flights.first(),result.first())
        assertEquals(s.flights.last(),result.last())
        assertTrue(result[1].recovered && result[2].recovered)
        assertEquals(result.first().path.last(),result[1].path.first())
        assertEquals(result[1].path.last(),result[2].path.first())
        assertEquals(time(41),result[2].path.first().time)
        assertEquals(result[2].path.last(),result.last().path.first())
        assertEquals(result,recover(s,flights=result))
    }

    @Test fun nothingIsRestoredFromTheFloor() {
        val s = sample()
        for (end in listOf(FlightEnd.FLOOR, FlightEnd.NET)) {
            val flights = listOf(s.flights.first().copy(end = end), s.flights.last())
            assertEquals(flights, recover(s, flights = flights), "$end")
        }
    }

    @Test fun aHighClearWithAnObservedApexCanStartTheExchange() {
        val s = sample(opening=true)
        val result = recover(s)
        assertEquals(3,result.size)
        assertEquals(time(0),result.first().path.first().time)
        assertEquals(result.first().path.last(),result[1].path.first())
        assertEquals(time(53),result[1].path.first().time)
        assertEquals(s.flights.single(),result.last())
    }

    @Test fun subpixelDetectorDifferencesPreserveTheTwoSupportedArcs() {
        val s = sample(opening=true)
        val random = kotlin.random.Random(28)
        repeat(16) {
            val raw = s.raw.copy(frames=s.raw.frames.map { f ->
                val m = assertNotNull(f.shuttle)
                f.copy(shuttle=m.copy(x=m.x+random.nextFloat()*2-1, y=m.y+random.nextFloat()*2-1))
            })
            assertEquals(3,recover(s,raw).size)
        }
    }

    @Test fun aLostApexCanOnlyRestoreTheFullyObservedReply() {
        val s = sample(opening=true)
        val raw = s.raw.copy(frames=s.raw.frames.mapIndexed { i, f ->
            if (i in 10..40) f.copy(shuttle=null) else f
        })
        val first = Flight(listOf(
            TimedPoint(time(0), ReplayPoint(.53,.65,1.92)),
            TimedPoint(time(9), ReplayPoint(1.17,5.21,-3.92)),
        ),4.8,2.0)
        val result = recover(s,raw,listOf(first,s.flights.single()))
        assertEquals(3,result.size)
        assertEquals(first,result.first())
        assertEquals(time(53),result[1].path.first().time)
        assertTrue(result[1].recovered)
        assertEquals(s.flights.single().path.first(),result[1].path.last())
    }

    @Test fun noInventedHitterOrFitAcrossLossAndReviewBoundaries() {
        for (s in listOf(sample(hidden=31..50),sample(footOffset=3.5),sample(hideWrists=true),
                sample(hidden=IntRange.EMPTY))) assertEquals(s.flights,recover(s))
        val s = sample()
        fun changed(range: IntRange, q: RawShuttle?) = s.raw.copy(frames=s.raw.frames.mapIndexed { i,f ->
            if (i in range) f.copy(shuttle=q) else f
        })
        assertEquals(s.flights,recover(s,changed(35..38,null)))
        assertEquals(s.flights,recover(s,changed(28..29,RawShuttle(1550f,330f,1f,true))))
        val bad = CameraMotion(.0,listOf(CameraSample(.0,List(3){List(3){.0}})))
        assertEquals(s.flights,recover(s,s.raw.copy(camera=bad)))
        assertEquals(s.flights,recover(s,rally=s.rally.copy(action=RallyAction(time(24),time(90)))))
        val other = s.flights.map { it.copy(recovered=true) }
        assertEquals(other,recover(s,flights=other))
    }
}
