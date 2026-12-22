package com.badmintontracker.android.localanalysis

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.CourtSide
import com.badmintontracker.analysis.player.PlayerSample
import com.badmintontracker.analysis.player.PlayerSelection
import com.badmintontracker.analysis.player.PlayerTrack
import java.io.File
import java.util.UUID

/**
 * Which analysis produced an artifact: this phone's, or the cloud's.
 *
 * Separate directories rather than a field inside one file. skeletonAction
 * holds that "a completed run is the new truth for its entry", which is right
 * for a device run and wrong across the two sources: a rally-only run would
 * otherwise delete a cloud skeleton the coach waited on a GPU for. Two
 * subtrees make that impossible rather than merely discouraged.
 *
 * LOCAL's directories are the ones already on every phone, unchanged, because
 * moving them would orphan every artifact a device run has ever written.
 */
enum class TrackSource(val trackDir: String, val skeletonDir: String) {
    LOCAL("player-tracks", "skeletons"),
    CLOUD("cloud-tracks", "cloud-skeletons"),
}

/**
 * The player track, kept on disk so a heatmap outlives the process that made it.
 *
 * An on-device run with pose costs half an hour. Holding its only copy in a
 * StateFlow means an app swipe, a reinstall or an out-of-memory kill throws that
 * away and the user is asked to spend the half hour again, which is not a
 * reasonable thing to ask twice.
 *
 * A plain text table rather than a serialization framework: the shape is four
 * primitives and it has to be readable by a person debugging a bad heatmap. The
 * whole file for a 30-minute match is under a megabyte.
 */
class PlayerTrackStore(private val root: File) {

    /**
     * One near-player track, in the v2 format.
     *
     * Still what a device run writes, and deliberately. Only the cloud has two
     * usable players, so a multi-track local file is a file nobody writes and
     * every other build would refuse.
     */
    fun save(entryId: String, track: PlayerTrack, fps: Double) {
        // Atomically, like every other store here: this is the product of a run
        // that took the better part of an hour.
        fileFor(entryId).writeTextAtomically(
            buildString {
                append(VERSION).append(' ').append(fps).append(' ')
                    .append(track.framesWithPose).append('\n')
                track.samples.forEach {
                    append(it.frame).append(',')
                        .append(it.courtPosition.x).append(',')
                        .append(it.courtPosition.y).append('\n')
                }
            },
        )
    }

    /**
     * Every track from one analysis, in the v3 format.
     *
     * v3 is a SECOND format the readers accept, not a replacement for v2. See
     * [has] for what changing VERSION would have cost.
     *
     *   v3 <fps> <trackCount>
     *   <side> <framesWithPose> <sampleCount>
     *   <frame>,<x>,<y>   x sampleCount
     *   ...repeated per track
     */
    fun saveAll(
        entryId: String,
        source: TrackSource,
        selections: List<PlayerSelection>,
        fps: Double,
        replayData: String? = null,
    ) {
        requireSafeEntryId(entryId)
        // Nothing to draw is nothing to offer, matching save(): no file, so
        // has() stays false rather than answering true for an empty court.
        if (selections.none { it.track.samples.isNotEmpty() }) return
        val file = fileFor(entryId, source).apply { parentFile?.mkdirs() }
        val text = buildString {
            append(VERSION_V3).append(' ').append(fps).append(' ').append(selections.size).append('\n')
            selections.forEach { selection ->
                append(selection.side.name).append(' ')
                    .append(selection.track.framesWithPose).append(' ')
                    .append(selection.track.samples.size).append('\n')
                selection.track.samples.forEach {
                    append(it.frame).append(',')
                        .append(it.courtPosition.x).append(',')
                        .append(it.courtPosition.y).append('\n')
                }
            }
            // Optional single line after the counted tracks. Existing v3 readers
            // ignore the tail. Atomic replacement binds the replay to this run.
            replayData?.let { append("replay1 ").append(it).append('\n') }
        }
        file.writeTextAtomically(text)
    }

    /**
     * Whether a track this version of the app can draw exists for [entryId],
     * without reading it.
     *
     * [load] is the wrong way to ask: it reads every line of a file that runs to
     * roughly a megabyte for a 30-minute match and turns each one into a
     * [PlayerSample], so a list asking the question once per video pays for a
     * full parse of every analysed video on the phone. Reading the header line
     * costs one small read and answers the question that matters: is this a
     * track the current format can load. A file from an older format is not,
     * and must not be offered - the v1 tracks were built on a homography that
     * could be metres off and on hip positions two to three metres off, and a
     * row offering one would offer a heatmap that is wrong rather than merely
     * unloadable. Recovery is through the match list, whose Analyze
     * button is gated on the stage rather than on the track.
     *
     * A header is enough because every save goes through writeAtomically: a
     * file that exists under this name was written whole.
     */
    fun has(entryId: String, source: TrackSource = TrackSource.LOCAL): Boolean {
        val file = fileFor(entryId, source)
        if (!file.isFile) return false
        return runCatching {
            file.bufferedReader().use { it.readLine() }?.split(' ')?.firstOrNull() in READABLE_VERSIONS
        }.getOrDefault(false)
    }

    /** Null when there is nothing stored, or when what is stored cannot be read. */
    fun load(entryId: String, source: TrackSource = TrackSource.LOCAL): Stored? {
        val file = fileFor(entryId, source)
        if (!file.isFile) return null
        return runCatching {
            val lines = file.readLines()
            val header = lines.firstOrNull()?.split(' ') ?: return null
            // The source is stamped here rather than inside each reader: it is
            // a property of WHERE the file was found, not of the format in it,
            // and both formats can appear under either source.
            when (header.getOrNull(0)) {
                VERSION -> loadV2(header, lines)
                VERSION_V3 -> loadV3(header, lines)
                else -> null
            }?.copy(source = source)
        }.getOrNull()
    }

    /** The single-track format: one header line, then every sample. */
    private fun loadV2(header: List<String>, lines: List<String>): Stored {
        val fps = header[1].toDouble()
        val framesWithPose = header[2].toInt()
        val samples = lines.drop(1).mapNotNull(::parseSample)
        // Rejections are not stored: they explain a thin track while it is
        // being produced, and the count that matters afterwards, coverage, is
        // recoverable from the samples.
        return Stored(
            listOf(SideTrack(CourtSide.NEAR, PlayerTrack(samples, framesWithPose, emptyMap()))),
            fps,
        )
    }

    /** The multi-track format: a header line, then a section per track. */
    private fun loadV3(header: List<String>, lines: List<String>): Stored? {
        val fps = header[1].toDouble()
        val trackCount = header[2].toInt()
        // Rejected before the ArrayList below can allocate on it: a negative
        // or implausibly large count is corruption, not a file this store
        // wrote, and there are never more tracks than CourtSide has sides.
        if (trackCount < 0 || trackCount > CourtSide.entries.size) return null
        val tracks = ArrayList<SideTrack>(trackCount)
        var at = 1
        repeat(trackCount) {
            val section = lines.getOrNull(at)?.split(' ') ?: return null
            val side = CourtSide.entries.firstOrNull { it.name == section.getOrNull(0) } ?: return null
            val framesWithPose = section[1].toInt()
            val sampleCount = section[2].toInt()
            // Bounds-checked against the file's own length without integer
            // overflow before the slice, so a corrupted or truncated file
            // returns null cleanly rather than throwing out of subList.
            if (sampleCount < 0 || sampleCount > lines.size - (at + 1)) return null
            val samples = lines.subList(at + 1, at + 1 + sampleCount).mapNotNull(::parseSample)
            tracks.add(SideTrack(side, PlayerTrack(samples, framesWithPose, emptyMap())))
            at += 1 + sampleCount
        }
        val replay = lines.getOrNull(at)?.takeIf { it.startsWith("replay1 ") }?.removePrefix("replay1 ")
        return Stored(tracks, fps, replayData = replay)
    }

    private fun parseSample(line: String): PlayerSample? {
        if (line.isBlank()) return null
        val f = line.split(',')
        return PlayerSample(f[0].toInt(), Point(f[1].toDouble(), f[2].toDouble()))
    }

    // Keep the current generation playable until its replacement index commits.
    // A failed rename or encode cannot overwrite even the first old clip.
    internal fun replaceClips(entryId: String, cut: (File) -> List<ClipCutter.Clip>): List<ClipCutter.Clip> {
        val dir = clipsDirFor(entryId)
        val generation = UUID.randomUUID()
        val stage = File(dir, ".cut-$generation")
        check(stage.mkdirs()) { "Could not stage clips" }
        val moved = mutableListOf<File>()
        try {
            val clips = cut(stage).map { clip ->
                val file = File(dir, "rally-${clip.index}-$generation.mp4")
                check(clip.file.parentFile == stage && clip.file.isFile && clip.file.renameTo(file))
                moved.add(file)
                clip.copy(file = file)
            }
            saveClips(entryId, clips)
            moved.clear()
            return clips
        } finally {
            moved.forEach { it.delete() }
            stage.listFiles()?.forEach { it.delete() }
            stage.delete()
        }
    }

    /**
     * The clips a run produced, so they outlive it too.
     *
     * Same reason as the track: cutting re-encodes and the files are tens of
     * megabytes, and they were reachable only from the in-memory banner of the
     * run that made them. A process death left them on disk with nothing in the
     * app able to open them.
     */
    fun saveClips(entryId: String, clips: List<ClipCutter.Clip>) {
        requireSafeEntryId(entryId)
        clipIndexFor(entryId).writeTextAtomically(
            buildString {
                append(VERSION).append('\n')
                clips.forEach {
                    append(it.index).append(',')
                        .append(it.startSeconds).append(',')
                        .append(it.endSeconds).append(',')
                        .append(it.file.name).append('\n')
                }
            },
        )
        // A header-only index records an explicitly requested, empty run.
        val kept = clips.mapTo(mutableSetOf()) { it.file.name }
        clipsDirFor(entryId).listFiles()?.forEach {
            if (it.name !in kept && it.name.startsWith("rally-") && it.extension == "mp4" && it.isFile) it.delete()
        }
    }

    fun loadClips(entryId: String): List<ClipCutter.Clip> {
        val dir = clipsDirFor(entryId)
        val file = resolveContainedChild(dir, "clips.index")
        // No index: recover whatever is on disk anyway. The clips are the
        // expensive artifact - tens of megabytes and minutes of re-encoding -
        // and refusing to list them because a small sidecar is missing would
        // throw away the thing worth keeping to protect the bookkeeping.
        if (!file.isFile) return scanClips(dir)
        return runCatching {
            val lines = file.readLines()
            if (lines.firstOrNull() != VERSION) return emptyList()
            lines.drop(1).mapNotNull { line ->
                if (line.isBlank()) return@mapNotNull null
                val f = line.split(',')
                if (f.size < 4) return@mapNotNull null
                val name = f[3]
                if (!isSafeClipFileName(name)) return@mapNotNull null
                val clip = resolveContainedChild(dir, name)
                // A clip whose file has gone is not a clip; listing it would
                // offer a player that opens on nothing.
                if (!clip.isFile) return@mapNotNull null
                ClipCutter.Clip(
                    index = f[0].toInt(),
                    startSeconds = f[1].toDouble(),
                    endSeconds = f[2].toDouble(),
                    file = clip,
                )
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Clips found by filename, for runs made before the index existed.
     *
     * Their bounds are not recoverable from the file, so they are left at zero
     * and the caller shows the rally number alone rather than a fabricated
     * "0.0s - 0.0s".
     */
    private fun scanClips(dir: File): List<ClipCutter.Clip> =
        dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("rally-") && it.extension == "mp4" }
            ?.mapNotNull { f ->
                val index = f.nameWithoutExtension.removePrefix("rally-").toIntOrNull()
                    ?: return@mapNotNull null
                ClipCutter.Clip(index = index, file = f, startSeconds = 0.0, endSeconds = 0.0)
            }
            ?.sortedBy { it.index }
            .orEmpty()

    private fun isSafeClipFileName(name: String): Boolean =
        name.isNotBlank() &&
            !name.contains('/') &&
            !name.contains('\\') &&
            !name.contains("..") &&
            name != "."

    private fun clipsDirFor(entryId: String): File {
        requireSafeEntryId(entryId)
        return resolveContainedChild(File(root, "local-clips"), entryId)
    }

    private fun clipIndexFor(entryId: String): File =
        resolveContainedChild(clipsDirFor(entryId), "clips.index")

    private fun fileFor(entryId: String, source: TrackSource = TrackSource.LOCAL): File {
        requireSafeEntryId(entryId)
        return resolveContainedChild(File(root, source.trackDir), "$entryId.track")
    }

    /** One player's path, and which half of the court they were on. */
    data class SideTrack(val side: CourtSide, val track: PlayerTrack)

    data class Stored(
        val tracks: List<SideTrack>,
        val fps: Double,
        /**
         * Which run produced this, so a reader can rank it against another.
         *
         * Carried rather than inferred from the shape: a cloud file usually has
         * two tracks and a local one always has a single near track, so "two
         * tracks means cloud" nearly works and is wrong exactly when the far
         * player was never found. Defaults to LOCAL so every existing
         * construction site, and every test, keeps meaning what it meant.
         */
        val source: TrackSource = TrackSource.LOCAL,
        val replayData: String? = null,
    ) {
        /**
         * The near player, or null when the file holds only a far one.
         *
         * Every caller that predates the far player wants this, and reading
         * `tracks[0]` at each of them would break silently the first time a
         * file arrived far-first.
         */
        val near: PlayerTrack? get() = tracks.firstOrNull { it.side == CourtSide.NEAR }?.track
    }

    private companion object {
        /** Bumped if the columns change, so an old file is ignored rather than misread. */
        /**
         * v2 dropped the per-sample ankle flag: every sample is an ankle
         * sample now. v1 files are refused rather than migrated, on purpose -
         * see [has].
         */
        const val VERSION = "v2"

        /**
         * The multi-track format, ADDED alongside v2 rather than replacing it.
         *
         * Both [has] and [load] compared the header against VERSION for exact
         * equality, so changing that constant would have refused every file
         * already written by every previous build. v1 stays refused for its
         * own reason (see [has]); v2 is correct, merely single-track.
         */
        const val VERSION_V3 = "v3"
        val READABLE_VERSIONS = setOf(VERSION, VERSION_V3)
    }
}
