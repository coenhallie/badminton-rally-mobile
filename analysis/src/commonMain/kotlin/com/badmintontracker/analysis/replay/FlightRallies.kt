package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.Phase1Output
import com.badmintontracker.analysis.rally.MIN_SHOTS
import com.badmintontracker.analysis.rally.Rally
import com.badmintontracker.analysis.raw.RawInference

/**
 * The solver can miss one flight inside a rally. Of the 176 it found in five recordings, one took
 * longer than this. The next rally starts later: somebody has to fetch the shuttle first.
 */
private const val LONGEST_PAUSE = 2.0

/**
 * Add the rallies that only the flights show. The detectors count turns in the
 * picture. A short rally has few, and a shuttle that is often lost shows few.
 */
fun Phase1Output.includeFlightRallies(solved: SolvedFlights, duration: Double): Phase1Output =
    withAdditionalRallies(solved.raw.flightRallies(solved.flights), duration)

/**
 * Flights that follow each other soon enough are shots of one rally. A last shot is a shot like any
 * other, hit by the player the shuttle came to. After it the rally is over.
 *
 * Nothing here checks that the players take turns. Within one stretch of play the solver only starts
 * a flight where the last one arrived, unless there was time for one it missed. It does not compare
 * the sides across a break in the tracking. In five recordings a flight from the wrong side never came
 * sooner than .48 s after the last one, and a missed flight fits in that.
 */
internal fun RawInference.flightRallies(flights: List<Flight>): List<Rally> {
    val rallies = mutableListOf<MutableList<Flight>>()
    for (flight in flights) {
        val previous = rallies.lastOrNull()?.last()
        if (previous != null && previous.end == FlightEnd.PLAYER &&
            flight.path.first().time - previous.path.last().time <= LONGEST_PAUSE) rallies.last().add(flight)
        else rallies.add(mutableListOf(flight))
    }
    return rallies.filter { it.size >= MIN_SHOTS }.map { shots ->
        val start = shots.first().path.first().time
        val end = shots.last().path.last().time
        // A path starts and ends at a frame.
        fun frame(time: Double) = frames.binarySearch { it.timestamp.compareTo(time) }
        Rally(0, frame(start), frame(end), start, end, end - start)
    }
}
