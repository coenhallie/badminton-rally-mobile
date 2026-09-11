package com.badmintontracker.android.localanalysis

import android.media.MediaMetadataRetriever
import com.badmintontracker.shared.local.LocalClipFile
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The clip sidecar as shared sees it.
 *
 * Two things happen here that [PlayerTrackStore.loadClips] does not do. The URL
 * becomes a string, because shared cannot hold a `File`. And a clip whose bounds
 * are unknown - a run recovered by filename, which is every run cut before the
 * sidecar existed - gets its own length probed from the file, because otherwise
 * every one of its rallies renders as "0.0s" in a list the coach is scanning.
 *
 * Durations are cached for the life of the process: the probe opens the file,
 * and this is called again on every invalidate.
 *
 * Reached from more than one thread. `LocalClipsRepository` reads its first sweep
 * on the app scope and calls back in here again, from whichever thread a finished
 * analysis run calls `invalidate` on, so two entries can be in `clips` at the
 * same moment. Everything below is therefore either immutable, per-call, or
 * explicitly concurrent.
 */
class AndroidLocalClipSource(private val filesDir: File) {

    /**
     * Concurrent, and that is load-bearing rather than defensive: the clip
     * repository's startup sweep and an `invalidate` from a finished run reach
     * [probe] on different threads for different entries, and a plain `HashMap`
     * written from two threads can lose an entry or corrupt its table outright
     * during a resize. iOS's `IosLocalClipSource` guards the same cache with an
     * `NSLock`.
     *
     * `getOrPut` over it is not atomic, which is deliberate: making it so would
     * hold a bin lock across a file open, and the cost of losing that race is
     * that two threads probe one file and store the same number. Serialising the
     * I/O to avoid a duplicate read would be the worse trade - an `invalidate`
     * has to land before its run reports itself done, and must not queue behind
     * forty probes belonging to the startup sweep.
     */
    private val durations = ConcurrentHashMap<String, Double>()

    fun clips(entryId: String): List<LocalClipFile> =
        PlayerTrackStore(filesDir).loadClips(entryId).map { clip ->
            val known = clip.endSeconds - clip.startSeconds
            LocalClipFile(
                index = clip.index,
                startSeconds = clip.startSeconds,
                endSeconds = clip.endSeconds,
                durationSeconds = if (known > 0.0) known else probe(clip.file),
                url = "file://${clip.file.absolutePath}",
            )
        }

    /**
     * try/finally rather than `use`: `MediaMetadataRetriever` only became
     * `AutoCloseable` at API 29 and this module's minSdk is 26, so `use` would
     * throw `NoSuchMethodError` on the three oldest releases it supports. The
     * same shape `ClipCutterTest` and `VideoIntake` already use.
     *
     * Keyed by path and never invalidated, though `ClipCutter` reuses
     * `rally-N.mp4` within an entry, so the obvious worry is a re-cut serving the
     * previous rally's length. It cannot happen, and the reason is that this is
     * only ever called when the bounds are unknown:
     *
     *  - Bounds are unknown only on `PlayerTrackStore.scanClips`, the path taken
     *    when `clips.index` is absent.
     *  - A re-cut that produced clips writes `clips.index` (with real bounds)
     *    before `LocalAnalysisRunner` calls `invalidate`, so the re-read that
     *    follows a re-cut takes the sidecar path, computes the length from the
     *    bounds, and never consults this cache at all.
     *  - A re-cut that produced no clips writes no files either, so nothing a
     *    cached entry describes has changed.
     *
     * That leaves only a run that wrote clip files and then died before the
     * sidecar, and that is a new process next launch, with this cache empty. So
     * there is nothing here to invalidate, and a path-and-mtime key would be
     * machinery guarding a state the code cannot reach.
     */
    private fun probe(file: File): Double = durations.getOrPut(file.path) {
        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.path)
                (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L) / 1000.0
            } finally {
                retriever.release()
            }
        }.getOrDefault(0.0)
    }
}
