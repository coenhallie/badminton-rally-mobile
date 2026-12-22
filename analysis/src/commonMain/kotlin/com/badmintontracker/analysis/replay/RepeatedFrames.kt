package com.badmintontracker.analysis.replay

import com.badmintontracker.analysis.camera.CameraMotion
import com.badmintontracker.analysis.camera.CameraSample
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.rally.ClipWindow
import com.badmintontracker.analysis.raw.RawInference

/**
 * A recording without its repeated pictures, each at the time it was taken.
 *
 * Every reconstruction step measures speed between neighbouring frames. A copy
 * looks like a shuttle that stopped, and the pictures around it are shown up to
 * a frame late. Work on [raw], then put the answer back with [onSourceClock].
 */
internal class DistinctPictures(
    val raw: RawInference,
    val selections: List<PlayerSelection>,
    /** Source index at which each picture is first shown. */
    private val shownAt: IntArray,
    private val sourceTimes: DoubleArray,
) {
    private val content = DoubleArray(shownAt.size) { raw.frames[it].timestamp }
    private val shown = DoubleArray(shownAt.size) { sourceTimes[shownAt[it]] }

    fun onContentClock(windows: List<ClipWindow>): List<ClipWindow> {
        fun t(time: Double) = interpolate(time, shown, content)
        // The picture on screen at a source frame, whether or not it is the first showing.
        // A window counts both from zero, whatever number the first frame has.
        fun picture(frame: Int): Int {
            val i = shownAt.asList().binarySearch(frame.coerceIn(sourceTimes.indices))
            return if (i >= 0) i else -i-2
        }
        return windows.map { w ->
            w.copy(
                rally = w.rally.copy(
                    startFrame = picture(w.rally.startFrame), endFrame = picture(w.rally.endFrame),
                    startTimestamp = t(w.rally.startTimestamp), endTimestamp = t(w.rally.endTimestamp),
                ),
                clipStart = t(w.clipStart), clipEnd = t(w.clipEnd),
            )
        }
    }

    fun onSourceClock(flights: List<Flight>): List<Flight> = flights.map { f ->
        f.copy(path = f.path.map { it.copy(time = interpolate(it.time, content, shown)) })
    }

    fun onSourceClock(replay: ReplayData): ReplayData {
        fun t(time: Double) = interpolate(time, content, shown)
        return replay.copy(
            flights = onSourceClock(replay.flights),
            rallies = replay.rallies.map { r ->
                r.copy(
                    start = t(r.start), end = t(r.end), review = t(r.review),
                    action = r.action?.let { a ->
                        a.copy(start = t(a.start), end = t(a.end), cue = a.cue?.let { it.copy(time = t(it.time)) },
                            returnTime = a.returnTime?.let(::t))
                    },
                    contacts = r.contacts.map { it.copy(time = t(it.time)) },
                    videoContacts = r.videoContacts.map { it.copy(start = t(it.start), time = t(it.time), end = t(it.end)) },
                )
            },
            marks = replay.marks.flatMap { mark ->
                val next = if (mark.index < shownAt.lastIndex) shownAt[mark.index+1] else sourceTimes.size
                (shownAt[mark.index] until next).map { mark.copy(index = it) }
            },
        )
    }
}

/** Linear between knots and at a constant offset outside them. A knot maps exactly. */
private fun interpolate(time: Double, from: DoubleArray, to: DoubleArray): Double {
    val found = from.asList().binarySearch(time)
    if (found >= 0) return to[found]
    val b = -found-1
    if (b == 0) return time - from.first() + to.first()
    if (b == from.size) return time - from.last() + to.last()
    return to[b-1] + (to[b]-to[b-1]) * (time-from[b-1])/(from[b]-from[b-1])
}

/** Null when no picture repeats: the presentation clock is then the only one there is. */
internal fun RawInference.distinctPictures(selections: List<PlayerSelection>): DistinctPictures? {
    val clock = contentTimes ?: return null
    val kept = frames.indices.filter { it == 0 || clock[it] > clock[it-1] }
    if (kept.size == frames.size || kept.size < 2) return null
    val times = DoubleArray(frames.size) { frames[it].timestamp }
    val content = DoubleArray(kept.size) { clock[kept[it]] }
    val shown = DoubleArray(kept.size) { times[kept[it]] }
    val first = frames.first().frame
    val number = HashMap<Int, Int>(kept.size*2)
    for ((k, i) in kept.withIndex()) number[first+i] = first+k
    fun t(time: Double) = interpolate(time, shown, content)
    val motion = camera?.let { c ->
        CameraMotion.of(t(c.referenceTimestamp), kept.withIndex().mapNotNull { (k, i) ->
            c.at(times[i])?.let { CameraSample(content[k], it) }
        })
    }
    return DistinctPictures(
        raw = RawInference(
            header.copy(totalFrames = kept.size),
            kept.mapIndexed { k, i -> frames[i].copy(frame = first+k, timestamp = content[k]) },
            motion,
        ),
        selections = selections.map { s ->
            val samples = s.track.samples.withIndex().mapNotNull { (j, sample) ->
                number[sample.frame]?.let { j to sample.copy(frame = it) }
            }
            s.copy(
                track = s.track.copy(samples = samples.map { it.second }),
                poses = samples.mapNotNull { (j, sample) ->
                    s.poses.getOrNull(j)?.copy(frame = sample.frame, timestamp = content[sample.frame-first])
                },
            )
        },
        shownAt = kept.toIntArray(), sourceTimes = times,
    )
}
