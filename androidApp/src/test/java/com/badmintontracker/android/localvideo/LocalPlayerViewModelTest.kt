package com.badmintontracker.android.localvideo

import app.cash.turbine.test
import com.badmintontracker.android.testing.FakeAnnotationLabelsRepository
import com.badmintontracker.shared.local.LocalClipFile
import com.badmintontracker.shared.local.LocalClipTitles
import com.badmintontracker.shared.local.LocalClipsRepository
import com.badmintontracker.shared.localvideo.LocalAnnotation
import com.badmintontracker.shared.localvideo.LocalAnnotationsRepository
import com.badmintontracker.shared.localvideo.LocalVideoEntry
import com.badmintontracker.shared.localvideo.LocalVideoRepository
import com.badmintontracker.shared.model.AnnotationLabel
import com.badmintontracker.shared.model.LabelUsage
import com.russhwolf.settings.MapSettings
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.Instant
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LocalPlayerViewModelTest {

    private val repo = LocalAnnotationsRepository(MapSettings())

    private val netKill = AnnotationLabel(
        id = "l4", name = "Net kill", colorKey = "teal",
        createdAt = Instant.parse("2026-08-24T12:00:00Z"),
    )

    @BeforeTest fun setup() { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    @AfterTest fun teardown() { Dispatchers.resetMain() }

    /**
     * An empty-by-default clips repository: most of these tests don't touch
     * the whole-video-to-rally re-filing, only that `addAnnotation` still adds
     * the note when there is nothing to re-file it against.
     */
    private fun TestScope.emptyLocalClips(): LocalClipsRepository = LocalClipsRepository(
        source = { emptyList() },
        localVideos = LocalVideoRepository(MapSettings()) {},
        localAnnotations = LocalAnnotationsRepository(MapSettings()),
        titles = LocalClipTitles(MapSettings()),
        scope = backgroundScope,
    )

    private fun TestScope.vm(
        labels: FakeAnnotationLabelsRepository = FakeAnnotationLabelsRepository(emptyList()),
        localClips: LocalClipsRepository = emptyLocalClips(),
    ) = LocalPlayerViewModel("v1", repo, labels, localClips)

    @Test
    fun add_label_only_and_note_only_and_both() = runTest {
        val vm = vm()
        vm.addAnnotation(1f, "", netKill)             // label only
        vm.addAnnotation(2f, "just a note", null)     // note only
        vm.addAnnotation(3f, "both", netKill)
        vm.state.value.map { it.timestampSeconds } shouldBe listOf(1f, 2f, 3f)
    }

    @Test
    fun add_ignored_when_blank_body_and_no_label() = runTest {
        val vm = vm()
        vm.addAnnotation(1f, "   ", null)
        vm.state.value shouldBe emptyList()
    }

    @Test
    fun add_trims_body_and_coerces_negative_timestamp() = runTest {
        val vm = vm()
        vm.addAnnotation(-5f, "  hi  ", null)
        val a = vm.state.value.single()
        a.body shouldBe "hi"
        a.timestampSeconds shouldBe 0f
    }

    @Test
    fun delete_removes_annotation() = runTest {
        val vm = vm()
        vm.addAnnotation(1f, "a", null)
        val id = vm.state.value.single().id
        vm.deleteAnnotation(id)
        vm.state.value shouldBe emptyList()
    }

    @Test
    fun state_is_sorted_by_timestamp() = runTest {
        val vm = vm()
        vm.addAnnotation(30f, "late", null)
        vm.addAnnotation(5f, "early", null)
        vm.state.value.map { it.body } shouldBe listOf("early", "late")
    }

    @Test
    fun onAnnotationTap_emits_milliseconds() = runTest {
        val vm = vm()
        vm.seekTo.test {
            vm.onAnnotationTap(
                LocalAnnotation(id = "x", timestampSeconds = 2.5f, body = "b", createdAtEpochMs = 0),
            )
            awaitItem() shouldBe 2500L
        }
    }

    @Test
    fun labelOptions_reflects_the_label_repository() = runTest {
        val vm = vm(FakeAnnotationLabelsRepository(listOf(netKill)))
        vm.labelOptions.value shouldBe listOf(netKill)
    }

    @Test
    fun labelOptions_excludes_a_label_scoped_only_to_the_scoreboard() = runTest {
        val boardOnly = AnnotationLabel(
            id = "l9", name = "Serve", colorKey = "blue",
            createdAt = Instant.parse("2026-08-24T12:00:00Z"),
            usage = LabelUsage.SCOREBOARD.key,
        )
        val vm = vm(FakeAnnotationLabelsRepository(listOf(netKill, boardOnly)))
        vm.labelOptions.value shouldBe listOf(netKill)
    }

    @Test
    fun errorMessage_is_set_when_label_refresh_fails() = runTest {
        val labels = FakeAnnotationLabelsRepository(emptyList()).apply {
            refreshError = RuntimeException("labels down")
        }
        val vm = vm(labels)
        vm.errorMessage.value shouldBe "labels down"

        vm.errorShown()
        vm.errorMessage.value shouldBe null
    }

    @Test
    fun addAnnotation_repartitions_so_the_note_lands_on_its_rally_at_once() = runTest {
        val entry = LocalVideoEntry(
            id = "v1", uri = "file:///v/v1.mp4", displayName = "v1.mp4",
            durationMs = 60_000, sizeBytes = 1, addedAtEpochMs = 0,
        )
        val videos = LocalVideoRepository(MapSettings()) {}
        videos.add(entry)
        val notes = LocalAnnotationsRepository(MapSettings())
        val localClips = LocalClipsRepository(
            source = { listOf(LocalClipFile(index = 1, startSeconds = 10.0, endSeconds = 20.0, durationSeconds = 10.0, url = "file:///c/1.mp4")) },
            localVideos = videos,
            localAnnotations = notes,
            titles = LocalClipTitles(MapSettings()),
            scope = backgroundScope,
        )
        runCurrent()

        // Not the vm() helper's own `repo`: the note must land in the same
        // annotations store `localClips` was built against, or repartition has
        // nothing of this note's to move.
        val vm = LocalPlayerViewModel("v1", notes, FakeAnnotationLabelsRepository(emptyList()), localClips)
        vm.addAnnotation(13f, "made while watching the whole video", null)
        runCurrent()

        // Without repartition this note would sit under the whole-video key
        // ("v1") and nowhere else until the next cold start; §5.1/§5.3 of the
        // 2026-09-11 design say it belongs to the rally whose window contains it.
        localClips.clips.value.single { it.id == "local:v1:1" }.annotationCount shouldBe 1
    }

    @Test
    fun addAnnotation_says_which_rally_a_moved_note_went_to() = runTest {
        // The move above is also a disappearance: this screen's list reads the
        // entry key alone, so the note the coach just wrote leaves the list they
        // are looking at. Silence there is indistinguishable from a failed add,
        // and the obvious response is to write it again.
        val (vm, _) = analysedVm()

        vm.addAnnotation(13f, "made while watching the whole video", null)
        runCurrent()

        // 1-based, like every other rally number here.
        vm.notice.value shouldBe "Added to Rally #1"

        vm.noticeShown()
        vm.notice.value shouldBe null
    }

    @Test
    fun addAnnotation_in_dead_air_says_nothing() = runTest {
        // The note is still in the list in front of the coach, so there is
        // nothing to account for.
        val (vm, _) = analysedVm()

        vm.addAnnotation(25f, "between rallies", null)
        runCurrent()

        vm.notice.value shouldBe null
    }

    /** A view model over one analysed entry whose single rally spans 10s-20s. */
    private fun TestScope.analysedVm(): Pair<LocalPlayerViewModel, LocalAnnotationsRepository> {
        val entry = LocalVideoEntry(
            id = "v1", uri = "file:///v/v1.mp4", displayName = "v1.mp4",
            durationMs = 60_000, sizeBytes = 1, addedAtEpochMs = 0,
        )
        val videos = LocalVideoRepository(MapSettings()) {}
        videos.add(entry)
        val notes = LocalAnnotationsRepository(MapSettings())
        val localClips = LocalClipsRepository(
            source = { listOf(LocalClipFile(index = 1, startSeconds = 10.0, endSeconds = 20.0, durationSeconds = 10.0, url = "file:///c/1.mp4")) },
            localVideos = videos,
            localAnnotations = notes,
            titles = LocalClipTitles(MapSettings()),
            scope = backgroundScope,
        )
        runCurrent()
        return LocalPlayerViewModel(
            "v1", notes, FakeAnnotationLabelsRepository(emptyList()), localClips,
        ) to notes
    }
}
