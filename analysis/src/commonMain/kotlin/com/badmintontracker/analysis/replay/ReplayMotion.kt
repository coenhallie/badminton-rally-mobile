package com.badmintontracker.analysis.replay

/**
 * Shape-preserving cubic Hermite interpolation in source time. Adjacent
 * intervals share a tangent, including zero at a reversal. A missing
 * neighbour uses the interval's own slope so two points stay linear.
 */
internal fun motionCoordinate(
    a: Double, b: Double, fraction: Double, dt: Double,
    previous: Double?, before: Double, next: Double?, after: Double,
): Double {
    if (a == b) return a
    val slope = (b - a) / dt
    fun tangent(neighbour: Double, span: Double): Double {
        if (neighbour * slope <= 0) return 0.0
        // Weighted harmonic mean for unequal frame durations.
        return 3 * (dt + span) / ((2 * dt + span) / neighbour + (dt + 2 * span) / slope)
    }
    val start = if (previous == null || before <= 0) slope else tangent((a - previous) / before, before)
    val end = if (next == null || after <= 0) slope else tangent((next - b) / after, after)
    val u = fraction.coerceIn(0.0, 1.0)
    return a + u * (b - a) + dt * u * (1 - u) * ((1 - u) * (start - slope) - u * (end - slope))
}
