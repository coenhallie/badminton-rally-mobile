package com.badmintontracker.shared.local

import com.badmintontracker.analysis.raw.RawInference
import com.badmintontracker.analysis.raw.RawInferenceCodec
import com.badmintontracker.shared.model.CourtKeypoints
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * The file a [RawCheckpoint] is kept in. Read and written a piece at a time: a match
 * is up to 81 MB, held in memory as frames at the same moment.
 */
interface CheckpointFile {
    /** Calls [block] with the file's size and its bytes. Not called when there is no file. */
    fun read(block: (size: Long, source: (into: ByteArray, offset: Int, count: Int) -> Int) -> Unit)

    /** Replaces the file with what [block] appends, or leaves it as it was when that fails. */
    fun write(block: (append: (bytes: ByteArray, count: Int) -> Unit) -> Unit)

    fun delete()
}

/**
 * What the models found in a video, kept until everything made of it is on disk.
 *
 * Inference takes the better part of a run, an hour and more for a match, and the
 * steps after it are the ones that need memory and free space: solving the 3D
 * flights, storing the results, cutting the clips. A run that ends in one of them
 * is picked up from here instead of from the first frame.
 *
 * Best effort in both directions. It may not cost a run that would have worked
 * without it, so nothing here throws.
 *
 * @param key what the inference was made from, see [rawCheckpointKey]. A file made
 *   from anything else is not used.
 */
class RawCheckpoint(
    private val file: CheckpointFile,
    private val key: String,
    private val log: (String) -> Unit = {},
) {
    /** The inference an earlier run of the same job left, or null. */
    fun load(): RawInference? {
        var found: RawInference? = null
        runCatching {
            file.read { size, source -> found = readIfMadeFromTheSame(size, source) }
        }.onFailure { log("checkpoint: not readable, starting over: $it") }
        return found
    }

    fun save(raw: RawInference) {
        runCatching {
            file.write { append ->
                val name = key.encodeToByteArray()
                append(ByteArray(KEY_LENGTH_BYTES) { i -> (name.size ushr (8 * i)).toByte() }, KEY_LENGTH_BYTES)
                append(name, name.size)
                RawInferenceCodec.write(raw, append)
            }
        }.onFailure { log("checkpoint: not kept: $it") }
    }

    /** The run is done and what it made is stored. */
    fun clear() {
        runCatching { file.delete() }
    }

    private fun readIfMadeFromTheSame(size: Long, source: (ByteArray, Int, Int) -> Int): RawInference? {
        fun next(count: Int): ByteArray? {
            val out = ByteArray(count)
            var at = 0
            while (at < count) {
                val got = source(out, at, count - at)
                if (got <= 0) return null
                at += got
            }
            return out
        }
        val name = key.encodeToByteArray()
        val header = KEY_LENGTH_BYTES + name.size
        if (size < header) return null
        val length = next(KEY_LENGTH_BYTES)?.foldIndexed(0) { i, sum, b -> sum or ((b.toInt() and 0xFF) shl (8 * i)) }
        if (length != name.size || next(name.size)?.contentEquals(name) != true) return null
        return RawInferenceCodec.read(size - header, source)
    }

    private companion object {
        /** The file is the key's length, the key, and the RawInferenceCodec stream. */
        const val KEY_LENGTH_BYTES = 4
    }
}

/**
 * Everything an inference depends on. [keypoints] only when it looked for players:
 * the camera is followed from the moment the marks were drawn, and the far player
 * is looked for where the marks put them. A run for rallies alone can be picked up
 * after the court was marked again.
 */
fun rawCheckpointKey(
    keypoints: CourtKeypoints,
    wantsPose: Boolean,
    videoBytes: Long,
    modelVersion: String,
    appBuild: String,
): String = listOfNotNull(
    "video=$videoBytes",
    "models=$modelVersion",
    // The code around the models changes too: which frames they see, and how.
    "build=$appBuild",
    "players=$wantsPose",
    if (wantsPose) "marks=" + Json.encodeToString(keypoints) else null,
).joinToString("|")
