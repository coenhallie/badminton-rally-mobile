package com.badmintontracker.shared.local

import com.badmintontracker.shared.localvideo.LocalAnnotation
import com.badmintontracker.shared.localvideo.LocalAnnotationsRepository
import com.badmintontracker.shared.model.AnnotationLabel
import com.badmintontracker.shared.model.RallyAnnotation
import com.badmintontracker.shared.model.RallyClip
import com.badmintontracker.shared.repo.AnnotationsRepository
import com.badmintontracker.shared.repo.ClipsRepository
import com.badmintontracker.shared.repo.MediaRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.datetime.Instant

/**
 * Cloud rallies and on-phone rallies, as one list.
 *
 * Everything that draws a rally reads this: the drawer's match rows, the match
 * page, the rally page, the label summary. None of them knows which half a clip
 * came from, which is the point - see the design's §2.
 */
class CompositeClipsRepository(
    private val cloud: ClipsRepository,
    private val local: LocalClipsSource,
    private val titles: LocalClipTitles,
) : ClipsRepository {

    override suspend fun listClips(): List<RallyClip> = merge(cloud.listClips(), local.clips.value)

    override fun observeClips(): Flow<List<RallyClip>> =
        combine(cloud.observeClips(), local.clips) { c, l -> merge(c, l) }

    /**
     * Refreshes the cloud half only.
     *
     * Not an oversight and not a shortcut: the local half has nothing to fetch,
     * and [ClipsRepository.refresh] on the cloud implementation is a whole-list
     * replace. Routing this through both would empty the rally list under an
     * open match page every time a pull-to-refresh landed.
     */
    override suspend fun refresh() = cloud.refresh()

    override suspend fun updateTitle(clipId: String, title: String?): Result<Unit> =
        if (isLocalClipId(clipId)) runCatching { titles.put(clipId, title) }
        else cloud.updateTitle(clipId, title)

    /** Cloud only: the single caller is `AnalyzeCoordinator`, on the cloud path. */
    override suspend fun countClipsForVideo(videoId: String): Result<Int> =
        cloud.countClipsForVideo(videoId)

    /** Cloud only: a local video's clips go when its entry does, not from here. */
    override fun pruneVideo(videoId: String) = cloud.pruneVideo(videoId)

    /**
     * Cloud clips win for a video that has both.
     *
     * `LocalVideoEntry.id` becomes `videos.id`, so a video analysed on the phone
     * and later in the cloud produces two sets of rallies under one videoId.
     * Showing both would draw every rally of that match twice. The consequence -
     * notes made on the device rallies stop being visible on that match - is
     * stated in the design's §7.3 and is not solved here.
     */
    private fun merge(cloudClips: List<RallyClip>, localClips: List<RallyClip>): List<RallyClip> {
        if (localClips.isEmpty()) return cloudClips
        val cloudVideoIds = cloudClips.mapTo(mutableSetOf()) { it.videoId }
        return cloudClips + localClips.filterNot { it.videoId in cloudVideoIds }
    }
}

/**
 * Notes on a cloud rally go to postgres; notes on an on-phone rally go to the
 * Settings-backed store, with the video-time anchor the partition needs.
 */
class CompositeAnnotationsRepository(
    private val cloud: AnnotationsRepository,
    private val localAnnotations: LocalAnnotationsRepository,
    private val localClips: LocalClipsSource,
) : AnnotationsRepository {

    override suspend fun list(clipId: String): List<RallyAnnotation> =
        if (isLocalClipId(clipId)) localAnnotations.annotationsFor(clipId).map { it.toRallyAnnotation(clipId) }
        else cloud.list(clipId)

    override suspend fun listForClips(clipIds: List<String>): Result<List<RallyAnnotation>> {
        val (localIds, cloudIds) = clipIds.partition(::isLocalClipId)
        // Computed first and unconditionally, so this line never reads as if the
        // local half depended on the cloud call succeeding.
        val fromLocal = localIds.flatMap { id ->
            localAnnotations.annotationsFor(id).map { it.toRallyAnnotation(id) }
        }
        // A cloud failure fails the whole call on purpose: a rollup that quietly
        // showed only the local half after a transient network error would
        // misstate a match's label counts, and a partial result read as complete
        // is a wrong number, not a degraded one. A clip list mixing both kinds is
        // not a live path today - CompositeClipsRepository.merge makes cloud
        // clips win for any videoId that has both, so one match's clips are all
        // one kind - so this ordering is defensive rather than something a
        // current caller exercises.
        val fromCloud = if (cloudIds.isEmpty()) emptyList() else
            cloud.listForClips(cloudIds).getOrElse { return Result.failure(it) }
        return Result.success(fromCloud + fromLocal)
    }

    override suspend fun add(
        clipId: String,
        timestampSeconds: Float,
        body: String,
        label: AnnotationLabel?,
    ): Result<RallyAnnotation> {
        if (!isLocalClipId(clipId)) return cloud.add(clipId, timestampSeconds, body, label)
        return runCatching {
            // The anchor is what survives a re-analysis. Computed from the clip's
            // own start rather than stored by the caller, so every writer of a
            // local note gets it right by construction.
            //
            // Null when the clip's place in the video is not known - a run
            // recovered by `PlayerTrackStore.scanClips` has start == end == 0, and
            // so does a clip that has left the list entirely. There is no anchor
            // to compute there, and the clip-relative time is NOT one: writing it
            // under video time's name sits harmless until a re-run gives the
            // partition real windows, and then files a note made 3s into rally 7
            // at 00:00:03, onto rally 1. The design's §5.1 forbids exactly that,
            // and `LocalAnnotationsRepository.anchoredNotesFor` already omits an
            // anchorless note rather than guessing at one.
            val anchor = localClips.clips.value
                .firstOrNull { it.id == clipId }
                ?.takeIf { it.endTimestamp > it.startTimestamp }
                ?.let { it.startTimestamp + timestampSeconds }
            localAnnotations
                .add(clipId, timestampSeconds, body, label, videoTimestampSeconds = anchor)
                .toRallyAnnotation(clipId)
        }
    }

    /**
     * Deletion is by annotation id alone, and the local store is keyed by what a
     * note is filed under, so a local delete has to find that key first. Cloud
     * annotation ids are UUIDs and local ones are too, so there is no prefix to
     * route on: presence in the local store is the whole test, and it holds for a
     * note on a rally and a note in dead air alike.
     */
    override suspend fun delete(id: String): Result<Unit> {
        val key = localAnnotations.byVideoId.value.entries
            .firstOrNull { (_, notes) -> notes.any { it.id == id } }
            ?.key
        // Found in the local store at all means local, whether it is filed under
        // a clip or under the video - a note in dead air lives under the entry id.
        if (key == null) return cloud.delete(id)
        return runCatching { localAnnotations.delete(key, id) }
    }
}

/** A local clip is already a file:// URL; there is nothing to sign. */
class CompositeMediaRepository(private val cloud: MediaRepository) : MediaRepository {
    override suspend fun signedClipUrl(clip: RallyClip): String =
        if (isLocalClipId(clip.id)) clip.clipStoragePath else cloud.signedClipUrl(clip)

    override suspend fun signedThumbnailUrl(clip: RallyClip): String? =
        if (isLocalClipId(clip.id)) clip.thumbnailStoragePath else cloud.signedThumbnailUrl(clip)
}

/**
 * A local note as the screens' own type.
 *
 * [LocalAnnotation.videoTimestampSeconds] deliberately does not cross: it is the
 * partition's anchor, not something a player seeks to, and a second timestamp on
 * the type every rally page reads is one a screen will eventually use by mistake.
 */
private fun LocalAnnotation.toRallyAnnotation(clipId: String) = RallyAnnotation(
    id = id,
    clipId = clipId,
    timestampSeconds = timestampSeconds,
    body = body,
    labelName = labelName,
    labelColor = labelColor,
    createdAt = Instant.fromEpochMilliseconds(createdAtEpochMs),
)
