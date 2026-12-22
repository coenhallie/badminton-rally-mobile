package com.badmintontracker.analysis.geometry

import kotlin.math.hypot
import kotlin.math.sqrt

/** The frame width [markingErrorPx] is given at, so that one limit serves videos of every size. */
private const val MARKING_ERROR_WIDTH = 1920.0

/** Two coordinates of twelve marks, less the eight parameters the fit takes from them. */
private const val MARKING_FREEDOM = 24 - 8

/**
 * How far off these marks are, in pixels on a frame 1920 wide, judged by how
 * badly they fit a court. Null when no court can be fitted to them.
 *
 * Twelve marks give the fit 24 equations for 8 parameters, so what it leaves
 * over measures the marks themselves. Noise of 2, 5, 7, 10 and 15 px on good
 * marks reads 2, 5, 7, 10 and 15 px here. It is the error of a typical mark:
 * one wrong mark among eleven good ones reads at most a quarter of its
 * distance. [maxResidualM] is the worst mark in metres instead, which makes
 * the far end of the court count for more.
 */
fun CourtKeypoints.markingErrorPx(frameWidth: Int): Double? {
    // Marks on one line still take a fit from metres to pixels, one that folds
    // the court onto that line. The analysis fits pixels to metres, and has no
    // court for them.
    if (homography() == null) return null
    val fits = MarkFits(pixels(), courtPositions())
    val h = fits.excluding() ?: return null
    val error = sqrt(fits.squaredError(h) / MARKING_FREEDOM) * MARKING_ERROR_WIDTH / frameWidth
    return error.takeIf { it.isFinite() }
}

/**
 * The index in [pixels] of the mark that is furthest off, or null when no
 * court can be fitted: the one whose removal leaves the other eleven fitting a
 * court best.
 *
 * Not the mark with the largest residual. A fit to all twelve is pulled
 * towards a wrong mark, and the mark opposite then misses by more: with one
 * mark of the corpus courts displaced, that named another in 6% of cases.
 *
 * The near/far pairs are tried both ways round ([PAIR_READINGS]) instead of
 * taken from [courtPositions]. That reads them off the marked net, and the
 * wrong mark may be a net mark, or one on the wrong side of the net.
 */
fun CourtKeypoints.furthestOffMark(): Int? {
    val pixels = pixels()
    var furthest: Int? = null
    var least = Double.POSITIVE_INFINITY
    for (court in PAIR_READINGS) {
        val fits = MarkFits(pixels, court)
        for (mark in pixels.indices) {
            val h = fits.excluding(mark) ?: continue
            val rest = fits.squaredError(h, except = mark)
            if (rest < least) {
                least = rest
                furthest = mark
            }
        }
    }
    return furthest
}

/** The table with each of the three near/far pairs as labelled and turned round: eight tables. */
private val PAIR_READINGS: List<List<Point>> =
    NEAR_FAR_PAIRS.fold(listOf(COURT_KEYPOINT_POSITIONS)) { tables, (near, far) ->
        tables + tables.map { table ->
            table.toMutableList().also {
                it[near] = table[far]
                it[far] = table[near]
            }
        }
    }

/**
 * Fits of the [court] positions to the marked [pixels], with up to two of the
 * marks left out. The solver and its input arrays are shared by all the fits,
 * so checking every mark against the others costs little. Not thread-safe.
 */
internal class MarkFits(pixels: List<Point>, court: List<Point>) {
    private val x = DoubleArray(court.size) { court[it].x }
    private val y = DoubleArray(court.size) { court[it].y }
    private val u = DoubleArray(court.size) { pixels[it].x }
    private val v = DoubleArray(court.size) { pixels[it].y }
    private val solver = HomographySolver(court.size)
    private val indices = IntArray(court.size)
    private val result = DoubleArray(9)

    /** Court metres to pixels, fitted to every mark but [first] and [second]; null when they fix no court. */
    fun excluding(first: Int = -1, second: Int = -1): Matrix3x3? {
        var count = 0
        for (i in x.indices) if (i != first && i != second) indices[count++] = i
        if (!solver.fit(x, y, u, v, indices, count, result)) return null
        return result.toMatrix3x3()
    }

    /** How far mark [i] is from where [h] puts it, in pixels; infinite when that is nowhere. */
    fun error(h: Matrix3x3, i: Int): Double {
        val projected = h.apply(x[i], y[i]) ?: return Double.POSITIVE_INFINITY
        return hypot(projected.x - u[i], projected.y - v[i])
    }

    /** The sum of [error] squared over every mark but [except]. */
    fun squaredError(h: Matrix3x3, except: Int = -1): Double {
        var sum = 0.0
        for (i in x.indices) if (i != except) sum += error(h, i).let { it * it }
        return sum
    }
}
