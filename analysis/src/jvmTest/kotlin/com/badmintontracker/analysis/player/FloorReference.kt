package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.CourtKeypoints
import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.geometry.apply
import com.badmintontracker.analysis.geometry.homography
import com.badmintontracker.analysis.geometry.invert3x3
import com.badmintontracker.analysis.geometry.multiply3x3

/**
 * Corpus reference positions, by frame, where a track has the same feet. The
 * references hold ankles read as if they were on the floor
 * (`tools/models/players_reference.py`).
 *
 * The fit that converts them is the one that places the track, so comparing
 * the two cannot show a fit that corrects nothing or the wrong way. That is
 * checked here: every position comes towards the camera, the median by more
 * than 0.1 m. On the corpus it is 0.29 to 0.91 m, by camera height and side.
 */
internal fun Map<Int, Point>.standing(marks: CourtKeypoints, frameWidth: Int, frameHeight: Int): Map<Int, Point> {
    if (isEmpty()) return this
    val ankles = checkNotNull(NearPlayerSelector(marks, frameWidth.toDouble(), frameHeight.toDouble()).ankleFit)
    val floor = checkNotNull(marks.homography()?.let(::invert3x3))
    val conversion = multiply3x3(ankles, floor)
    val standing = mapValues { (_, hit) -> checkNotNull(conversion.apply(hit.x, hit.y)) }
    val moves = entries.map { (frame, hit) -> standing.getValue(frame).distance(hit) }.sorted()
    println("reference moved to the feet by %.2f m (median)".format(moves[moves.size / 2]))
    check(entries.all { (frame, hit) -> standing.getValue(frame).y > hit.y }) { "a reference moved away from the camera" }
    check(moves[moves.size / 2] > .1) { "the references hardly moved: median ${moves[moves.size / 2]} m" }
    return standing
}
