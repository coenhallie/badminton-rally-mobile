package com.badmintontracker.android.localanalysis

/**
 * Milliseconds this process was running, for a loop that asks every few of them.
 *
 * Android freezes an app that works in the background without a service, and thaws
 * it when it is opened again. To a monotonic clock that is time the decoder did not
 * answer in, and a watchdog on one ends a healthy run on the first look after the
 * thaw. A step longer than [maxStepMs] is the process standing still, not the loop
 * waiting, so no more than that is counted for it.
 */
internal class RunningClock(
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val maxStepMs: Long = 1_000,
) : () -> Long {
    private var last = clockMs()
    private var running = 0L

    override fun invoke(): Long {
        val now = clockMs()
        running += minOf(now - last, maxStepMs)
        last = now
        return running
    }
}
