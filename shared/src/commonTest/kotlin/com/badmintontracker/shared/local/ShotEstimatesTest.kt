package com.badmintontracker.shared.local

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.PlayerSample
import com.badmintontracker.analysis.player.PlayerTrack
import com.badmintontracker.analysis.replay.CourtReplay
import kotlin.test.*

class ShotEstimatesTest {
    // Read the same persisted replay payload the phone opens. The supporting
    // player poses have already been checked by the contact detector.
    private fun rows(
        start: Double, end: Double, from: Double, to: Double, arc: Double, seconds: Double,
        clearance: Double, recovered: Boolean = false, finish: Boolean = true, gap: Boolean = false,
    ): List<ContactRow> {
        val count = (seconds * 30).toInt()
        val times = (0..count).map { it * seconds / count }
        fun point(i: Int): String {
            val u = i.toDouble() / count
            val height = start + (end-start)*u + 4*arc*u*(1-u)
            return """{"x":0,"y":$height,"z":${from+(to-from)*u}}"""
        }
        val path = times.indices.joinToString { """{"time":${times[it]},"point":${point(it)}}""" }
        val contacts = listOf(0, count).take(if (finish) 2 else 1).joinToString {
            """{"time":${times[it]},"point":${point(it)},"arm":"RIGHT","reach":"UNCLEAR"}"""
        }
        val interrupted = if (gap) """{"start":${times[5]},"time":${times[6]},"end":${times[7]},"near":true}""" else ""
        val json = """
            {"firstFrame":0,"times":$times,
             "flights":[{"path":[$path],"pixelError":1,"clearance":$clearance,"recovered":$recovered}],
             "rallies":[{"start":0,"end":${times.last()},"review":0,
                "action":{"start":0,"end":${times.last()}},"contacts":[$contacts],"videoContacts":[$interrupted]}]}
        """.trimIndent()
        val track = PlayerTrack(listOf(PlayerSample(0, Point(3.0, 10.0))), 1, emptyMap())
        val replay = assertNotNull(CourtReplay.fromTracks(track, null, 30.0, json))
        return ContactTimeline(assertNotNull(replay.rallyEnding(0)), null, null).rows
    }

    @Test fun supportedLaunchesSuggestAShotWithoutGuessingTheRacketHand() {
        fun check(label: String, shots: List<ContactRow>) {
            assertTrue(shots.first().detail.contains("Possible $label"), shots.first().detail)
            assertFalse(shots.first().detail.contains("forehand", ignoreCase = true))
            assertFalse(shots.last().detail.contains("Possible $label"))
        }
        check("smash", rows(2.8, .75, 4.0, -4.0, .15, .42, .30))
        check("drive", rows(1.55, 1.35, -3.4, 3.5, .32, .55, .24))
        check("clear", rows(2.5, 1.7, 5.2, -5.4, 2.3, 1.55, 2.9))
        check("lift", rows(.85, 1.9, -1.4, 5.2, 2.3, 1.45, 1.2))
        check("drop", rows(2.45, .72, 4.0, -1.5, .56, .95, .11))
        check("net shot", rows(1.2, 1.0, -1.0, 1.25, .56, .70, .13))
    }

    @Test fun aFastDownwardOverheadCanBeRecognisedBeforeTheReplyIsVisible() {
        val fast = rows(2.8, .75, 4.0, -4.0, .15, .40, .30, finish = false)
        assertTrue(fast.single().detail.contains("Possible smash"))
        val slow = rows(2.8, .75, 4.0, -4.0, .15, .78, .30, finish = false)
        assertFalse(slow.single().detail.contains("smash"))
    }

    @Test fun missingEndpointOrInterveningContactOrDisplayFitCannotClassifyADrive() {
        fun label(recovered: Boolean = false, finish: Boolean = true, gap: Boolean = false) =
            rows(1.55, 1.35, -3.4, 3.5, .32, .55, .24, recovered, finish, gap).first().detail
        assertFalse(label(recovered = true).contains("drive", true))
        assertFalse(label(finish = false).contains("drive", true))
        assertFalse(label(gap = true).contains("drive", true))
    }
}
