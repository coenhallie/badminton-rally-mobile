package com.badmintontracker.analysis.compare

import kotlinx.serialization.json.*
import kotlin.test.*

class MotionReplayTest {
    private val marks = """
        {"top_left":[100,90],"top_right":[300,90],"bottom_left":[20,320],"bottom_right":[380,320],
        "net_left":[71,172],"net_right":[329,172],"service_line_near_left":[80,140],
        "service_line_near_right":[320,140],"service_line_far_left":[60,210],
        "service_line_far_right":[340,210],"center_near":[200,140],"center_far":[200,210]}
    """
    private fun input(shuttle: String = "[null,null]") = """
        {"width":400,"height":350,"fps":30.0,"marks":$marks,"times":[0.0,0.041],
        "players":[{},{"FAR":[2.7,4.1]}],"shuttle":[[110,120],[125,150]],"stabilizedShuttle":$shuttle}
    """

    @Test fun preserveGapsAndVariableTimestampsWithoutInferringJoints() {
        val (raw, _, players) = MotionReplay.read(input())
        assertNull(raw.frames[1].shuttle)
        assertEquals(.041, raw.frames[1].timestamp)
        assertTrue(players.all { it.poses.isEmpty() })
        assertEquals(1, players.flatMap { it.track.samples }.single().frame)
    }

    @Test fun useAlignedPixelsAndRejectLengthMismatch() {
        val (raw) = MotionReplay.read(input("[[41.0,11.0],null]"))
        assertEquals(41f, raw.frames.first().shuttle?.x)
        assertFailsWith<IllegalArgumentException> { MotionReplay.read(input("[null]")) }
    }
}
