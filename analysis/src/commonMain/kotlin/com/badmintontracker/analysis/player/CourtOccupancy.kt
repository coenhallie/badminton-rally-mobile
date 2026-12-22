package com.badmintontracker.analysis.player

import com.badmintontracker.analysis.geometry.Court
import com.badmintontracker.analysis.geometry.Point
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Where the player spent their time, in court metres.
 *
 * Accumulates **seconds**, not sample counts. Occupancy is a question about
 * time, so a map built from counts changes meaning whenever the sample spacing
 * changes: dropped frames, a different frame rate, or filtering to rallies would
 * each silently reweight it. Carrying each sample's own `dt` makes the map
 * invariant to all three, and is what lets whole-match and rallies-only be two
 * views of one computation.
 *
 * The grid is in metres rather than video pixels, which is not only about being
 * comparable between matches. Under perspective a pixel near the camera covers
 * far less court than a pixel at the far baseline, so the fixed pixel-space
 * blur the web app applies is a spatially varying blur in the real world: it
 * over-smooths the far court and under-smooths the near. On a metre grid the
 * kernel is the same physical size everywhere.
 */
class CourtOccupancy(
    val cellSizeM: Double = DEFAULT_CELL_SIZE_M,
    val marginM: Double = NearPlayerSelector.OUT_OF_COURT_MARGIN_M,
) {
    val columns: Int
    val rows: Int
    private val cells: DoubleArray

    init {
        require(cellSizeM.isFinite() && cellSizeM >= MIN_CELL_SIZE_M) {
            "cellSizeM must be finite and >= $MIN_CELL_SIZE_M: $cellSizeM"
        }
        require(marginM.isFinite() && marginM >= 0.0) {
            "marginM must be finite and >= 0: $marginM"
        }
        val cols = ((Court.WIDTH_DOUBLES + 2 * marginM) / cellSizeM).roundToInt()
        val rws = ((Court.LENGTH + 2 * marginM) / cellSizeM).roundToInt()
        require(cols > 0 && rws > 0 && cols.toLong() * rws.toLong() <= MAX_CELLS) {
            "invalid occupancy grid dimensions: ${cols}x$rws"
        }
        columns = cols
        rows = rws
        cells = DoubleArray(columns * rows)
    }

    private var total = 0.0

    /** Seconds accumulated, before any smoothing. */
    val totalSeconds: Double get() = total

    fun add(position: Point, seconds: Double) {
        if (!seconds.isFinite() || seconds <= 0 || !position.inGrid(marginM)) return
        // The bitmap spans the exact court extents. Rounding the number of
        // pixels must not discard a valid position in the outermost strip.
        val col = ((position.x + marginM) * columns / (Court.WIDTH_DOUBLES + 2*marginM)).toInt().coerceIn(0, columns - 1)
        val row = ((position.y + marginM) * rows / (Court.LENGTH + 2*marginM)).toInt().coerceIn(0, rows - 1)
        cells[row * columns + col] += seconds
        total += seconds
    }

    /** Compatibility entry point for tracks without source timestamps. */
    fun addAll(samples: List<PlayerSample>, fps: Double, within: RallyFrames? = null) {
        if (fps <= 0 || !fps.isFinite()) return
        dwell(samples.orderedUnique(), CourtClock(fps), within, true) { p, seconds, _ -> add(p, seconds) }
    }

    /** Raw seconds per cell, row-major from the far baseline. */
    fun grid(): List<List<Double>> =
        (0 until rows).map { r -> (0 until columns).map { c -> cells[r * columns + c] } }

    /**
     * Smoothed with a Gaussian whose width is given in metres.
     *
     * Separable, so the cost is linear in the radius rather than quadratic. The
     * radius is where the kernel has fallen far enough to stop mattering, at
     * three sigma.
     */
    fun smoothed(sigmaM: Double = DEFAULT_SIGMA_M): List<List<Double>> {
        if (!sigmaM.isFinite() || sigmaM <= 0.0 || total == 0.0) return grid()
        val sigma = sigmaM / cellSizeM
        if (!sigma.isFinite()) return grid()
        val maxRadius = max(columns, rows) * 2
        val radius = max(1, (3 * sigma).coerceAtMost(maxRadius.toDouble()).roundToInt())
        val kernel = DoubleArray(2 * radius + 1) { i ->
            val d = (i - radius).toDouble()
            exp(-(d * d) / (2 * sigma * sigma))
        }
        val sum = kernel.sum()
        if (!sum.isFinite() || !(sum > 0.0)) return grid()
        for (i in kernel.indices) kernel[i] /= sum

        // Reflect about each cell boundary. Clamping repeats a corner
        // observation many times and underweights its neighbours. Reflection
        // preserves both total time and a uniform field, even on a tiny grid.
        fun reflected(size: Int) = IntArray(size + 2 * radius) { i ->
            val j = (i - radius).mod(2 * size)
            if (j < size) j else 2 * size - 1 - j
        }
        val horizontalIndex = reflected(columns)
        val verticalIndex = reflected(rows)
        val horizontal = DoubleArray(cells.size)
        for (r in 0 until rows) {
            for (c in 0 until columns) {
                var acc = 0.0
                for (k in kernel.indices) {
                    val cc = horizontalIndex[c + k]
                    acc += cells[r * columns + cc] * kernel[k]
                }
                horizontal[r * columns + c] = acc
            }
        }
        val out = DoubleArray(cells.size)
        for (r in 0 until rows) {
            for (c in 0 until columns) {
                var acc = 0.0
                for (k in kernel.indices) {
                    val rr = verticalIndex[r + k]
                    acc += horizontal[rr * columns + c] * kernel[k]
                }
                out[r * columns + c] = acc
            }
        }
        return (0 until rows).map { r -> (0 until columns).map { c -> out[r * columns + c] } }
    }

    companion object {
        /**
         * Finer than the measured position error, so the grid is not what limits
         * the map: nano at 960 disagrees with the largest model by about 9cm.
         */
        const val DEFAULT_CELL_SIZE_M = 0.25

        private const val MIN_CELL_SIZE_M = 0.05
        private const val MAX_CELLS = 1_000_000L

        /** Roughly a stride, which is the scale a coach reads a heatmap at. */
        const val DEFAULT_SIGMA_M = 0.5

        /** Maximum gap for legacy movement runs. Dwell estimates use a stricter bound. */
        const val MAX_GAP_S = 0.5
    }
}
