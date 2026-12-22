package com.badmintontracker.analysis.geometry

import kotlin.math.hypot

/**
 * A misplaced baseline corner can pull the entire floor towards it while
 * leaving only a small residual at the corner itself. Predict each mark from
 * the other eleven and accept a unique, bounded discrepancy. This copy is for
 * tracking and 3D calibration only. The saved taps and their quality checks
 * always refer to the original court.
 */
internal fun CourtKeypoints.trackingCourt(
    width: Double,
    height: Double,
    residualM: Double? = homography()?.let { maxResidualM(it) },
): CourtKeypoints {
    // Skip exact automatic fits and badly marked courts.
    if (residualM == null || residualM !in .01.. .90 ||
        !validNetLine(netLeft, netRight, width, height)) return this
    val pixels = pixels()
    if (pixels.any { it.x !in 0.0..width || it.y !in 0.0..height }) return this
    val court = courtPositions()
    val fits = MarkFits(pixels, court)
    val span = hypot(netRight.x - netLeft.x, netRight.y - netLeft.y)
    val minMiss = .01 * span
    var corrected: CourtKeypoints? = null
    for (missing in pixels.indices) {
        val h = fits.excluding(missing) ?: continue
        val miss = fits.error(h, missing)
        if (miss !in minMiss.. .05 * span) continue
        // Scale the tolerance with the projected court, including cropped video.
        val limit = minOf(.008 * span, miss / 4)
        if (pixels.indices.any { it != missing && fits.error(h, it) !in 0.0..limit }) continue
        // A second wrong corner can still look good in a fit that includes
        // itself. Each of the remaining marks must be predictable from ten.
        if (!pixels.indices.all { i ->
                i == missing || fits.error(fits.excluding(missing, i) ?: return@all false, i) < minMiss
            }) continue
        val inverse = invert3x3(h) ?: continue
        val tap = pixels[missing]
        val measured = inverse.apply(tap.x, tap.y) ?: continue
        val expected = court[missing]
        if (hypot(measured.x - expected.x, measured.y - expected.y) !in .08.. .90) continue
        val prediction = h.apply(expected.x, expected.y) ?: continue
        if (prediction.x !in 0.0..width || prediction.y !in 0.0..height) continue
        if (corrected != null) return this
        val p = pixels.toMutableList()
        p[missing] = prediction
        val candidate = CourtKeypoints(p[0], p[1], p[2], p[3], p[4], p[5], p[6], p[7], p[8], p[9], p[10], p[11])
        if (candidate.courtPositions() != court) return this
        corrected = candidate
    }
    return corrected ?: this
}
