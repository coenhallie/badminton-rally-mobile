package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import com.badmintontracker.analysis.geometry.*
import com.badmintontracker.analysis.player.*
import com.badmintontracker.analysis.rally.ClipWindow
import com.badmintontracker.analysis.rally.Rally
import com.badmintontracker.analysis.raw.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.test.*

class RacketContactTest {
    private val marks = COURT_KEYPOINT_POSITIONS.map {
        val z = it.y - 6.7
        val d = 13 - 12 * z / 13
        Point(960 + 1200 * (it.x - 3.05) / d, 540 + 1200 * 5 * z / (13 * d))
    }.let { CourtKeypoints(it[0],it[1],it[2],it[3],it[4],it[5],it[6],it[7],it[8],it[9],it[10],it[11]) }
    private val camera = ReplayCamera.calibrate(marks, 1920, 1080)!!
    private val times = DoubleArray(25) { 1.0 + it * .04 + .003 * (it % 2) }
    private val rally = ReplayRally(times.first(), times.last(), times.first())

    // One-based frame IDs. The player can hit across their body while standing on the right.
    private inner class Scene(val raw: RawInference, val player: PlayerSelection, val flights: List<Flight>) {
        fun contacts() = raw.racketContacts(camera, listOf(player), flights, rally)

        fun gaps(opponent: PlayerSelection? = otherPlayer(), fits: List<Flight> = emptyList(), seen: List<RacketContact> = emptyList()) =
            raw.recoverContacts(camera, listOfNotNull(player, opponent), fits, rally, seen)

        // The other player is well outside reaching distance.
        private fun otherPlayer(): PlayerSelection {
            val near = player.side == CourtSide.FAR
            val samples = times.indices.map { PlayerSample(it+1, Point(.2, if (near) 10.7 else 2.7)) }
            return player.copy(side = if (near) CourtSide.NEAR else CourtSide.FAR, track = PlayerTrack(samples,samples.size,emptyMap()))
        }
    }

    private fun scene(
        far: Boolean = false, leftHand: Boolean = false, cross: Boolean = false, overhead: Boolean = false,
        missing: IntRange = IntRange.EMPTY, missingCamera: Boolean = false, lostWrist: IntRange = IntRange.EMPTY,
        onlyMiddle: Boolean = false, through: Boolean = false, joined: Boolean = false, badJoin: Boolean = false,
        reach: Double = 1.0, footOffset: Double = 0.0, height: Double = if (overhead) 2.7 else 1.15,
        playerX: Double = 0.0, pan: Boolean = false, hideHips: Boolean = false,
        distractor: Set<Int> = emptySet(), stationary: Boolean = false,
    ): Scene {
        val side = if (far) -1 else 1
        val hand = if (leftHand) -1 else 1
        val sign = if (cross) -hand else hand
        val z = side * 3.0
        val target = ReplayPoint(playerX + reach * side * sign, height, z)
        fun offset(i: Int) = if (pan) (i-12) * 24.0 else 0.0
        fun point(i: Int, p: ReplayPoint): Point {
            val v = camera.project(p)!!
            return Point(v.x + offset(i), v.y)
        }
        val frames = times.mapIndexed { i, t ->
            val b = point(i, target)
            val h = if (through) i - 12 else -abs(i - 12)
            val shuttle = when {
                i in distractor -> RawShuttle((b.x + 280).toFloat(), b.y.toFloat(), 1f, true)
                stationary -> RawShuttle(b.x.toFloat(), b.y.toFloat(), 1f, true)
                else -> RawShuttle((b.x + (i-12)*3).toFloat(), (b.y + h * 20).toFloat(), 1f, true)
            }
            RawFrame(i + 1, t, shuttle.takeUnless { i in missing }, emptyList(), emptyList())
        }
        val motion = if (pan || missingCamera) CameraMotion(0.0, if (missingCamera) emptyList() else
            times.mapIndexed { i,t -> CameraSample(t, listOf(listOf(1.0,0.0,offset(i)),listOf(0.0,1.0,0.0),listOf(0.0,0.0,1.0))) })
            else null
        val raw = RawInference(RawHeader(2,25.0,25,1920,1080,"contacts"), frames, camera = motion)
        val poses = times.mapIndexed { i,t ->
            val joints = List(17) { k ->
                val arm = if (k % 2 == 1) -1 else 1
                val hit = arm == hand
                val x = when (k) {
                    9,10 -> if (hit) .47 * sign else -.28 * sign
                    7,8 -> if (hit) .25 * sign else .3 * arm
                    else -> .16 * arm
                }
                val y = when (k) {
                    9,10 -> if (hit && overhead) 2.12 else 1.04
                    7,8 -> if (hit && overhead) 1.79 else 1.22
                    11,12 -> .91
                    else -> 1.45
                }
                point(i,ReplayPoint(playerX + side * x, y, z))
            }
            PlayerPose(i+1,t,joints,List(17) { k ->
                if ((k in 9..10 && (i in lostWrist || (onlyMiddle && i != 12))) || (k in 11..12 && hideHips)) .1f else .95f
            })
        }
        val samples = times.indices.map { PlayerSample(it+1,Point(3.05 + playerX + footOffset, 6.7 + z)) }
        val player = PlayerSelection(if (far) CourtSide.FAR else CourtSide.NEAR,
            PlayerTrack(samples,samples.size,emptyMap()), poses)
        val first = TimedPoint(times.first(), target.copy(z = -z))
        val middle = TimedPoint(times[12], target)
        val incoming = Flight(listOf(first,middle),2.0,.18)
        val other = if (badJoin) middle.copy(point = target.copy(x = target.x+1)) else middle
        val outgoing = Flight(listOf(other,first.copy(time = times.last())),2.0,.32)
        val flights = if (joined) listOf(incoming,outgoing) else listOf(incoming)
        return Scene(raw, player, flights)
    }

    @Test fun nobodyHitsAShuttleThatLandsOrFallsFromTheNet() {
        val s = scene()
        val window = ClipWindow(Rally(1, 0, times.lastIndex, times.first(), times.last(), times.last()-times.first()), times.first(), times.last())
        fun review(end: FlightEnd) = reviewRallies(times, s.flights.map { it.copy(end = end) }, listOf(window), listOf(s.player), 1, s.raw, camera).single()
        assertEquals(times[12], review(FlightEnd.PLAYER).contacts.single().time)
        for (end in listOf(FlightEnd.FLOOR, FlightEnd.NET)) assertTrue(review(end).contacts.isEmpty(), "$end")
    }

    @Test fun playerRelativeReachAndObservedArmAreIndependentOfCourtLaneAndPan() {
        val near = scene(cross = true, playerX = 1.6, pan = true).contacts().single()
        assertEquals(times[12], near.time)
        assertTrue(near.near)
        assertEquals(ContactReach.LEFT, near.reach)
        assertEquals(ContactArm.RIGHT, near.arm)
        assertTrue(near.point.x > 0)
        val far = scene(far = true, leftHand = true).contacts().single()
        assertFalse(far.near)
        assertEquals(ContactReach.LEFT, far.reach)
        assertEquals(ContactArm.LEFT, far.arm)
        assertTrue(far.point.x > 0)
    }

    @Test fun adjacentFlightsShareOneContactAndDisagreeingFitsAbstain() {
        assertEquals(1, scene(joined = true).contacts().size)
        assertTrue(scene(joined = true, badJoin = true).contacts().isEmpty())
    }

    @Test fun noTurnNoReachOrNoShuttleMeansNoContact() {
        assertTrue(scene(through = true).contacts().isEmpty())
        assertTrue(scene(through = true, joined = true, overhead = true, reach = .46).contacts().isEmpty())
        assertTrue(scene(footOffset = -1.6).contacts().isEmpty())
        assertTrue(scene(height = .06).contacts().isEmpty())
        assertTrue(scene(missing = 12..12).contacts().isEmpty())
        assertTrue(scene(missing = 13..16).contacts().isEmpty())
        assertTrue(scene(missingCamera = true).contacts().isEmpty())
        assertTrue(scene(lostWrist = 10..14).contacts().isEmpty())
    }

    @Test fun doNotGuessOnASingleWristOrClassifyAnOverheadAsACrossBodyBackhand() {
        assertTrue(scene(onlyMiddle = true).contacts().isEmpty())
        assertEquals(ContactReach.UNCLEAR, scene(joined = true, onlyMiddle = true).contacts().single().reach)
        assertEquals(ContactReach.RIGHT, scene(lostWrist = 12..12).contacts().single().reach)
        assertEquals(ContactReach.OVERHEAD, scene(overhead = true, cross = true, reach = .46).contacts().single().reach)
        assertEquals(ContactReach.UNCLEAR, scene(hideHips = true).contacts().single().reach)
    }

    @Test fun reachMirrorsAcrossPlayersAndRacketArmsWithoutChangingTheSourceClock() {
        for (far in listOf(false, true)) for (left in listOf(false, true)) for (cross in listOf(false, true)) {
            val contact = scene(far, left, cross, pan = true, joined = true).contacts().single()
            assertEquals(!far, contact.near)
            assertEquals(if (left) ContactArm.LEFT else ContactArm.RIGHT, contact.arm)
            assertEquals(if (left xor cross) ContactReach.LEFT else ContactReach.RIGHT, contact.reach)
            assertEquals(times[12], contact.time)
        }
    }

    @Test fun overheadNeedsRepeatedRaisedElbowAndWristOnTheRacketSideAtContact() {
        for (far in listOf(false, true)) for (left in listOf(false, true)) {
            fun overhead(cross: Boolean, lost: IntRange = IntRange.EMPTY) =
                scene(far, left, cross, overhead = true, reach = .46, pan = true, lostWrist = lost).contacts().single()
            assertTrue(overhead(false).openOverhead)
            assertFalse(overhead(true).openOverhead)
            assertFalse(overhead(false, 12..12).openOverhead)
        }
    }

    @Test fun aBriefGapCanSuggestATimeButNeverCreatesAFittedContact() {
        for (far in listOf(false, true)) {
            val gap = scene(far, pan = true, missing = 11..13)
            assertTrue(gap.contacts().isEmpty())
            assertEquals(VideoContactWindow(times[10], times[12], times[14], !far), gap.gaps().single())
            assertTrue(gap.gaps(opponent = null).isEmpty())
            assertTrue(gap.gaps(seen = scene(far).contacts()).isEmpty())
            assertTrue(gap.gaps(fits = listOf(Flight(listOf(gap.flights.first().path.first(),
                gap.flights.first().path.last().copy(time = times[17])), 1.0, .3))).isEmpty())
        }
    }

    @Test fun rejectSmoothMotionLongGapsIncompleteEvidenceAndDuplicatePlayers() {
        val missing = 12..12
        assertTrue(scene().gaps().isEmpty())
        assertTrue(scene(missing = missing, through = true).gaps().isEmpty())
        assertTrue(scene(missing = 10..14).gaps().isEmpty())
        assertTrue(scene(missing = missing, onlyMiddle = true).gaps().isEmpty())
        assertTrue(scene(missing = missing, lostWrist = missing).gaps().isEmpty())
        assertTrue(scene(missing = missing, footOffset = -2.0).gaps().isEmpty())
        assertTrue(scene(missing = missing, missingCamera = true).gaps().isEmpty())
        val gap = scene(missing = missing)
        assertTrue(gap.gaps(opponent = gap.player).isEmpty())
    }

    @Test fun abstainsWhenOpponentIsInRangeButOccludedOrCalibrationBreaksInsideTheGap() {
        val gap = scene(missing = 12..12, pan = true, height = 2.45, overhead = true, reach = .8)
        assertEquals(1, gap.gaps().size)
        val opponent = scene(far = true, lostWrist = 0..24, playerX = 1.0).player
        assertTrue(gap.gaps(opponent = opponent).isEmpty())
        assertTrue(gap.gaps(opponent = scene(far = true, playerX = .1).player).isEmpty())
        val simple = scene(missing = 11..13, pan = true)
        val motion = simple.raw.camera!!
        val invalid = motion.samples.mapIndexed { i,sample ->
            if (i == 11) CameraSample(times[i], List(3) { List(3) { 0.0 } }) else sample
        }
        val broken = simple.raw.copy(camera = CameraMotion(0.0, invalid))
        assertTrue(Scene(broken, simple.player, emptyList()).gaps().isEmpty())
    }

    @Test fun repeatedBackgroundLockCannotMasqueradeAsReturningShuttle() {
        val repeated = setOf(12, 14, 16)
        assertEquals(times[12], scene(distractor = repeated, pan = true).gaps().single().time)
        assertTrue(scene(distractor = repeated, through = true).gaps().isEmpty())
        assertTrue(scene(distractor = repeated, stationary = true).gaps().isEmpty())
        assertTrue(scene(distractor = (12..24).toSet()).gaps().isEmpty())
    }

    @Test fun roundTripKeepsSourceTimeAndExcludesStaleContacts() {
        val contact = scene().contacts().single()
        val track = PlayerTrack(listOf(PlayerSample(1,Point(3.05,9.7)),PlayerSample(25,Point(3.05,9.7))),2,emptyMap())
        fun read(entry: ReplayRally): RallyEnding {
            val data = ReplayData(1,times,emptyList(),listOf(entry))
            return CourtReplay.fromTracks(track,null,25.0,Json.encodeToString(data))!!.rallyEnding(0)!!
        }
        val old = read(rally)
        assertTrue(old.contacts.isEmpty())
        assertTrue(old.videoContacts.isEmpty())
        val window = VideoContactWindow(times[9],times[10],times[11],false)
        val windows = listOf(window.copy(start = .9), window.copy(end = times[21]), window.copy(time = 1.401),
            window.copy(start = window.time), window.copy(end = window.time), window)
        val restored = read(rally.copy(action = RallyAction(times.first(), times.last()), videoContacts = windows))
        assertEquals(listOf(window), restored.videoContacts)
        assertTrue(read(rally.copy(action = RallyAction(times.first(), times.last()), contacts = listOf(contact),
            videoContacts = windows)).videoContacts.isEmpty())
        val loaded = read(rally.copy(contacts = listOf(contact.copy(time = .5), contact, contact.copy(time = 1.91))))
        assertEquals(listOf(contact), loaded.contacts)
        assertEquals(old.key, loaded.key)
    }
}
