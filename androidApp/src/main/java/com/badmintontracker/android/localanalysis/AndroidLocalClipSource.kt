package com.badmintontracker.android.localanalysis

import android.media.MediaMetadataRetriever
import com.badmintontracker.shared.local.LocalClipFile
import java.io.File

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
 */
class AndroidLocalClipSource(private val filesDir: File) {

    private val durations = mutableMapOf<String, Double>()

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
