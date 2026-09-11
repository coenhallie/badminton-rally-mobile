package com.badmintontracker.shared.local

import com.badmintontracker.shared.model.RallyClip
import com.badmintontracker.shared.repo.MediaRepository
import com.badmintontracker.shared.testing.FakeClipsRepository
import com.russhwolf.settings.MapSettings
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import kotlin.test.Test

class CompositeRepositoriesTest {

    private fun cloudClip(id: String, videoId: String, index: Int) = RallyClip(
        id = id, videoId = videoId, ownerId = "owner", rallyIndex = index,
        startTimestamp = 0f, endTimestamp = 5f, durationSeconds = 5f,
        clipStoragePath = "clips/$id.mp4", annotationCount = 0,
        createdAt = Instant.fromEpochMilliseconds(1_700_000_000_000),
    )

    @Test
    fun the_list_holds_both_kinds() = runTest {
        val cloud = FakeClipsRepository()
        cloud.clips.value = listOf(cloudClip("c1", "v1", 1))
        val composite = compositeFor(cloud, local = listOf(localClip("e1", 1)))
        composite.observeClips().first().map { it.id } shouldContainExactly listOf("c1", "local:e1:1")
    }

    @Test
    fun a_refresh_does_not_wipe_the_local_half() = runTest {
        // ClipsRepositoryImpl.refresh() is a whole-list replace. Routed straight
        // through, it empties the rally list under an open match page.
        val cloud = FakeClipsRepository()
        val composite = compositeFor(cloud, local = listOf(localClip("e1", 1)))
        composite.refresh()
        cloud.refreshCalls.size shouldBe 1
        composite.observeClips().first().map { it.id } shouldContainExactly listOf("local:e1:1")
    }

    @Test
    fun cloud_clips_win_when_one_video_has_both() = runTest {
        // A device run and a later cloud run of the same video share a videoId,
        // because the entry id becomes videos.id. Showing both would render one
        // match with every rally twice.
        val cloud = FakeClipsRepository()
        cloud.clips.value = listOf(cloudClip("c1", "e1", 1))
        val composite = compositeFor(cloud, local = listOf(localClip("e1", 1)))
        composite.observeClips().first().map { it.id } shouldContainExactly listOf("c1")
    }

    @Test
    fun a_rename_routes_on_the_id() = runTest {
        val cloud = FakeClipsRepository()
        val titles = LocalClipTitles(com.russhwolf.settings.MapSettings())
        val composite = compositeFor(cloud, local = listOf(localClip("e1", 1)), titles = titles)

        composite.updateTitle("local:e1:1", "The long one").isSuccess shouldBe true
        titles.byClipId.value["local:e1:1"] shouldBe "The long one"

        composite.updateTitle("c1", "Something").isSuccess shouldBe true
    }

    @Test
    fun counting_a_video_server_side_never_sees_a_local_id() = runTest {
        // AnalyzeCoordinator is the only caller and it is on the cloud path.
        val cloud = FakeClipsRepository()
        val composite = compositeFor(cloud, local = listOf(localClip("e1", 1)))
        composite.countClipsForVideo("v1")
        cloud.countCalls shouldContainExactly listOf("v1")
    }

    @Test
    fun a_local_clip_is_played_from_its_file() = runTest {
        val media = CompositeMediaRepository(cloud = ThrowingMedia)
        val clip = localClip("e1", 1)
        media.signedClipUrl(clip) shouldBe clip.clipStoragePath
        media.signedThumbnailUrl(clip) shouldBe clip.clipStoragePath
    }

    private fun localClip(entryId: String, index: Int) = RallyClip(
        id = localClipId(entryId, index), videoId = entryId, ownerId = LOCAL_CLIP_OWNER,
        rallyIndex = index, startTimestamp = 10f, endTimestamp = 20f, durationSeconds = 10f,
        clipStoragePath = "file:///c/$entryId/rally-$index.mp4",
        thumbnailStoragePath = "file:///c/$entryId/rally-$index.mp4",
        annotationCount = 0, createdAt = Instant.fromEpochMilliseconds(1_700_000_000_000),
    )

    /**
     * A composite over a stub local half. The real [LocalClipsRepository] needs a
     * filesystem and a scope; what these tests check is the routing in front of
     * it, so the clips are handed in directly.
     */
    private fun compositeFor(
        cloud: FakeClipsRepository,
        local: List<RallyClip>,
        titles: LocalClipTitles = LocalClipTitles(MapSettings()),
    ): CompositeClipsRepository = CompositeClipsRepository(
        cloud = cloud,
        local = StubLocalClips(local),
        titles = titles,
    )

    private object ThrowingMedia : MediaRepository {
        override suspend fun signedClipUrl(clip: RallyClip): String =
            error("cloud media must not be reached for a local clip")
        override suspend fun signedThumbnailUrl(clip: RallyClip): String? =
            error("cloud media must not be reached for a local clip")
    }

    private class StubLocalClips(clips: List<RallyClip>) : LocalClipsSource {
        override val clips = MutableStateFlow(clips)
    }
}
