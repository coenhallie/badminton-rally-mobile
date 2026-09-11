package com.badmintontracker.shared.local

import com.badmintontracker.shared.localvideo.LocalAnnotationsRepository
import com.badmintontracker.shared.model.RallyAnnotation
import com.badmintontracker.shared.model.RallyClip
import com.badmintontracker.shared.repo.MediaRepository
import com.badmintontracker.shared.testing.FakeAnnotationsRepository
import com.badmintontracker.shared.testing.FakeClipsRepository
import com.russhwolf.settings.MapSettings
import io.kotest.matchers.collections.shouldBeEmpty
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

    private fun cloudAnnotation(id: String, clipId: String) = RallyAnnotation(
        id = id, clipId = clipId, timestampSeconds = 1f, body = "cloud note",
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

    @Test
    fun list_for_a_local_clip_id_returns_the_local_notes_mapped() = runTest {
        val cloud = FakeAnnotationsRepository()
        val localAnnotations = LocalAnnotationsRepository(MapSettings())
        val clipId = localClipId("e1", 1)
        val added = localAnnotations.add(clipId, timestampSeconds = 2f, body = "note", label = null)
        val composite = annotationsCompositeFor(cloud, localAnnotations, listOf(localClip("e1", 1)))

        val result = composite.list(clipId)

        result.map { it.id } shouldContainExactly listOf(added.id)
        result.single().clipId shouldBe clipId
        result.single().body shouldBe "note"
        cloud.listCalls.shouldBeEmpty()
    }

    @Test
    fun list_for_a_cloud_clip_id_delegates_to_cloud() = runTest {
        val cloud = FakeAnnotationsRepository()
        cloud.annotations = listOf(cloudAnnotation("a1", "c1"))
        val localAnnotations = LocalAnnotationsRepository(MapSettings())
        val composite = annotationsCompositeFor(cloud, localAnnotations, emptyList())

        composite.list("c1").map { it.id } shouldContainExactly listOf("a1")
        cloud.listCalls shouldContainExactly listOf("c1")
    }

    @Test
    fun add_on_a_local_clip_id_anchors_to_the_clips_own_start() = runTest {
        // The stubbed clip's startTimestamp is 10f (see localClip below); an
        // implementation that forgot to add it in would store 5f, not 15f.
        val cloud = FakeAnnotationsRepository()
        val localAnnotations = LocalAnnotationsRepository(MapSettings())
        val clip = localClip("e1", 1)
        val composite = annotationsCompositeFor(cloud, localAnnotations, listOf(clip))

        val result = composite.add(clip.id, timestampSeconds = 5f, body = "note", label = null)

        result.isSuccess shouldBe true
        localAnnotations.annotationsFor(clip.id).single().videoTimestampSeconds shouldBe 15f
        cloud.addCalls.shouldBeEmpty()
    }

    @Test
    fun add_on_a_local_clip_id_missing_from_the_source_writes_no_anchor() = runTest {
        // No clip, no bounds, no anchor. Writing the clip-relative time under
        // video time's name is the one thing this must not do - the design's
        // §5.1 calls inventing an anchor relocating a coach's note.
        val cloud = FakeAnnotationsRepository()
        val localAnnotations = LocalAnnotationsRepository(MapSettings())
        val clipId = localClipId("e1", 1)
        val composite = annotationsCompositeFor(cloud, localAnnotations, emptyList())

        val result = composite.add(clipId, timestampSeconds = 5f, body = "note", label = null)

        result.isSuccess shouldBe true
        localAnnotations.annotationsFor(clipId).single().videoTimestampSeconds shouldBe null
    }

    @Test
    fun add_on_a_clip_with_unknown_bounds_writes_no_anchor() = runTest {
        // A run recovered by PlayerTrackStore.scanClips has real files and
        // start == end == 0. That is every run cut before the sidecar existed.
        val cloud = FakeAnnotationsRepository()
        val localAnnotations = LocalAnnotationsRepository(MapSettings())
        val clip = boundlessLocalClip("e1", 1)
        val composite = annotationsCompositeFor(cloud, localAnnotations, listOf(clip))

        composite.add(clip.id, timestampSeconds = 3f, body = "note", label = null).isSuccess shouldBe true

        localAnnotations.annotationsFor(clip.id).single().videoTimestampSeconds shouldBe null
    }

    @Test
    fun a_note_on_a_boundless_clip_does_not_move_when_a_re_run_produces_real_windows() = runTest {
        // The whole point of the null: the coach writes a note 3s into rally 7
        // of a recovered run, then uses the match page's Analyze. The re-run
        // writes real bounds, so the partition finally has windows to file
        // against - and a fabricated 3f anchor would file this note at 00:00:03,
        // onto rally 1. With no anchor, anchoredNotesFor omits it and it stays
        // on the rally the coach put it on.
        val cloud = FakeAnnotationsRepository()
        val localAnnotations = LocalAnnotationsRepository(MapSettings())
        val clip = boundlessLocalClip("e1", 7)
        val composite = annotationsCompositeFor(cloud, localAnnotations, listOf(clip))
        composite.add(clip.id, timestampSeconds = 3f, body = "note", label = null)

        val moves = planNotePartition(
            entryId = "e1",
            notes = localAnnotations.anchoredNotesFor("e1"),
            clips = listOf(
                LocalClipFile(index = 1, startSeconds = 0.0, endSeconds = 20.0, durationSeconds = 20.0, url = "file:///c/e1/rally-1.mp4"),
                LocalClipFile(index = 7, startSeconds = 247.0, endSeconds = 262.0, durationSeconds = 15.0, url = "file:///c/e1/rally-7.mp4"),
            ),
        )

        moves.shouldBeEmpty()
        localAnnotations.annotationsFor(clip.id).single().timestampSeconds shouldBe 3f
    }

    @Test
    fun delete_a_cloud_annotation_id_goes_to_the_cloud() = runTest {
        val cloud = FakeAnnotationsRepository()
        val localAnnotations = LocalAnnotationsRepository(MapSettings())
        val composite = annotationsCompositeFor(cloud, localAnnotations, emptyList())

        composite.delete("a1").isSuccess shouldBe true
        cloud.deleteCalls shouldContainExactly listOf("a1")
    }

    @Test
    fun delete_a_note_filed_under_a_local_clip_key_deletes_it_locally() = runTest {
        val cloud = FakeAnnotationsRepository()
        val localAnnotations = LocalAnnotationsRepository(MapSettings())
        val clipId = localClipId("e1", 1)
        val note = localAnnotations.add(clipId, timestampSeconds = 1f, body = "note", label = null)
        val composite = annotationsCompositeFor(cloud, localAnnotations, listOf(localClip("e1", 1)))

        composite.delete(note.id).isSuccess shouldBe true

        localAnnotations.annotationsFor(clipId).shouldBeEmpty()
        cloud.deleteCalls.shouldBeEmpty()
    }

    @Test
    fun delete_a_note_in_dead_air_filed_under_the_entry_id_deletes_it_locally() = runTest {
        // A note in dead air is filed under the bare entry id, not a clip id -
        // this is the case the presence-based routing rule exists for.
        val cloud = FakeAnnotationsRepository()
        val localAnnotations = LocalAnnotationsRepository(MapSettings())
        val entryId = "e1"
        val note = localAnnotations.add(entryId, timestampSeconds = 1f, body = "note", label = null)
        val composite = annotationsCompositeFor(cloud, localAnnotations, emptyList())

        composite.delete(note.id).isSuccess shouldBe true

        localAnnotations.annotationsFor(entryId).shouldBeEmpty()
        cloud.deleteCalls.shouldBeEmpty()
    }

    @Test
    fun listForClips_with_a_mixed_list_returns_both_halves() = runTest {
        val cloud = FakeAnnotationsRepository()
        cloud.annotations = listOf(cloudAnnotation("a1", "c1"))
        val localAnnotations = LocalAnnotationsRepository(MapSettings())
        val localId = localClipId("e1", 1)
        val localNote = localAnnotations.add(localId, timestampSeconds = 1f, body = "note", label = null)
        val composite = annotationsCompositeFor(cloud, localAnnotations, listOf(localClip("e1", 1)))

        val result = composite.listForClips(listOf("c1", localId)).getOrThrow()

        result.map { it.id }.toSet() shouldBe setOf("a1", localNote.id)
        cloud.listForClipsCalls shouldContainExactly listOf(listOf("c1"))
    }

    @Test
    fun listForClips_fails_the_whole_call_when_the_cloud_half_fails() = runTest {
        // A transient cloud failure must not silently downgrade to a partial
        // (local-only) rollup - see CompositeAnnotationsRepository.listForClips.
        val cloud = FakeAnnotationsRepository()
        cloud.nextListForClipsResult = Result.failure(RuntimeException("boom"))
        val localAnnotations = LocalAnnotationsRepository(MapSettings())
        val localId = localClipId("e1", 1)
        localAnnotations.add(localId, timestampSeconds = 1f, body = "note", label = null)
        val composite = annotationsCompositeFor(cloud, localAnnotations, listOf(localClip("e1", 1)))

        val result = composite.listForClips(listOf("c1", localId))

        result.isFailure shouldBe true
    }

    private fun annotationsCompositeFor(
        cloud: FakeAnnotationsRepository,
        localAnnotations: LocalAnnotationsRepository,
        localClips: List<RallyClip>,
    ): CompositeAnnotationsRepository = CompositeAnnotationsRepository(
        cloud = cloud,
        localAnnotations = localAnnotations,
        localClips = StubLocalClips(localClips),
    )

    private fun localClip(entryId: String, index: Int) = RallyClip(
        id = localClipId(entryId, index), videoId = entryId, ownerId = LOCAL_CLIP_OWNER,
        rallyIndex = index, startTimestamp = 10f, endTimestamp = 20f, durationSeconds = 10f,
        clipStoragePath = "file:///c/$entryId/rally-$index.mp4",
        thumbnailStoragePath = "file:///c/$entryId/rally-$index.mp4",
        annotationCount = 0, createdAt = Instant.fromEpochMilliseconds(1_700_000_000_000),
    )

    /**
     * A clip whose place in the source video is unknown: start == end == 0, which
     * is what `PlayerTrackStore.scanClips` produces for a run cut before the
     * sidecar existed.
     */
    private fun boundlessLocalClip(entryId: String, index: Int) =
        localClip(entryId, index).copy(startTimestamp = 0f, endTimestamp = 0f)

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
