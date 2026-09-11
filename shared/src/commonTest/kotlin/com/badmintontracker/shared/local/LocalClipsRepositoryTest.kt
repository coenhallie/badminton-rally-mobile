package com.badmintontracker.shared.local

import com.badmintontracker.shared.localvideo.LocalAnnotationsRepository
import com.badmintontracker.shared.localvideo.LocalVideoEntry
import com.badmintontracker.shared.localvideo.LocalVideoRepository
import com.russhwolf.settings.MapSettings
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

class LocalClipsRepositoryTest {

    private fun entry(id: String, title: String? = null) = LocalVideoEntry(
        id = id, uri = "file:///v/$id.mp4", displayName = "$id.mp4",
        durationMs = 600_000, sizeBytes = 1, addedAtEpochMs = 1_700_000_000_000,
        title = title,
    )

    private fun file(index: Int, start: Double, end: Double) =
        LocalClipFile(index, start, end, end - start, "file:///c/$index.mp4")

    private fun TestScope.fixture(
        entries: List<LocalVideoEntry>,
        clips: Map<String, List<LocalClipFile>>,
    ): Triple<LocalClipsRepository, LocalAnnotationsRepository, LocalVideoRepository> {
        val settings = MapSettings()
        val videos = LocalVideoRepository(settings) {}
        entries.forEach(videos::add)
        val notes = LocalAnnotationsRepository(settings)
        val titles = LocalClipTitles(settings)
        val repo = LocalClipsRepository(
            source = { id -> clips[id].orEmpty() },
            localVideos = videos,
            localAnnotations = notes,
            titles = titles,
            scope = backgroundScope,
        )
        // The recompute collector is launched in init; let it run before asserting.
        runCurrent()
        return Triple(repo, notes, videos)
    }

    @Test
    fun a_cut_rally_becomes_a_clip_the_cloud_screens_can_draw() = runTest {
        val (repo, _, _) = fixture(
            entries = listOf(entry("e1", title = "Tuesday league")),
            clips = mapOf("e1" to listOf(file(1, 10.0, 20.0))),
        )
        val clip = repo.clips.value.single()
        clip.id shouldBe "local:e1:1"
        clip.videoId shouldBe "e1"
        clip.ownerId shouldBe LOCAL_CLIP_OWNER
        clip.rallyIndex shouldBe 1
        clip.startTimestamp shouldBe 10f
        clip.endTimestamp shouldBe 20f
        clip.durationSeconds shouldBe 10f
        clip.clipStoragePath shouldBe "file:///c/1.mp4"
        // The thumbnail is the clip itself: both platforms decode a frame from
        // the file rather than storing a JPEG beside it. See the design, §3.8.
        clip.thumbnailStoragePath shouldBe "file:///c/1.mp4"
        // The match name is stamped on every clip, the way the web app does it,
        // so matchTitle() and clipRowTitle() work with no special case.
        clip.title shouldBe "Tuesday league"
        clip.annotationCount shouldBe 0
    }

    @Test
    fun the_note_count_follows_the_store() = runTest {
        val (repo, notes, _) = fixture(
            entries = listOf(entry("e1")),
            clips = mapOf("e1" to listOf(file(1, 10.0, 20.0))),
        )
        repo.clips.value.single().annotationCount shouldBe 0
        notes.add("local:e1:1", 3f, "net kill", null, videoTimestampSeconds = 13f)
        runCurrent()
        // A snapshot taken once would pass a test that read it before the add and
        // show a stale "0 notes" in the app forever after.
        repo.clips.value.single().annotationCount shouldBe 1
    }

    @Test
    fun notes_made_before_the_analysis_land_on_their_rallies() = runTest {
        val settings = MapSettings()
        val videos = LocalVideoRepository(settings) {}
        videos.add(entry("e1"))
        val notes = LocalAnnotationsRepository(settings)
        notes.add("e1", 14f, "made while watching the whole video", null)

        LocalClipsRepository(
            source = { listOf(file(1, 10.0, 20.0)) },
            localVideos = videos,
            localAnnotations = notes,
            titles = LocalClipTitles(settings),
            scope = backgroundScope,
        )
        runCurrent()

        notes.annotationsFor("e1") shouldBe emptyList()
        notes.annotationsFor("local:e1:1").single().timestampSeconds shouldBe 4f
    }

    @Test
    fun a_rename_overrides_the_match_name_for_one_rally() = runTest {
        val settings = MapSettings()
        val videos = LocalVideoRepository(settings) {}
        videos.add(entry("e1", title = "Tuesday league"))
        val titles = LocalClipTitles(settings)
        titles.put("local:e1:2", "The long one")
        val repo = LocalClipsRepository(
            source = { listOf(file(1, 10.0, 20.0), file(2, 30.0, 40.0)) },
            localVideos = videos,
            localAnnotations = LocalAnnotationsRepository(settings),
            titles = titles,
            scope = backgroundScope,
        )
        runCurrent()
        repo.clips.value.map { it.title } shouldContainExactly
            listOf("Tuesday league", "The long one")
    }

    @Test
    fun repartition_reports_the_notes_it_moved() = runTest {
        // The player that calls this reads only the entry key, so a note the
        // partition pulls off that key vanishes from the list the coach is
        // looking at. Reporting the move is what lets that player say where it
        // went instead of going silent.
        val settings = MapSettings()
        val videos = LocalVideoRepository(settings) {}
        videos.add(entry("e1"))
        val notes = LocalAnnotationsRepository(settings)
        val repo = LocalClipsRepository(
            source = { listOf(file(1, 10.0, 20.0)) },
            localVideos = videos,
            localAnnotations = notes,
            titles = LocalClipTitles(settings),
            scope = backgroundScope,
        )
        runCurrent()

        val inside = notes.add("e1", timestampSeconds = 13f, body = "on the rally", label = null)
        val moves = repo.repartition("e1")

        moves.map { it.noteId } shouldContainExactly listOf(inside.id)
        moves.single().toKey shouldBe "local:e1:1"
    }

    @Test
    fun repartition_reports_nothing_for_a_note_in_dead_air() = runTest {
        val settings = MapSettings()
        val videos = LocalVideoRepository(settings) {}
        videos.add(entry("e1"))
        val notes = LocalAnnotationsRepository(settings)
        val repo = LocalClipsRepository(
            source = { listOf(file(1, 10.0, 20.0)) },
            localVideos = videos,
            localAnnotations = notes,
            titles = LocalClipTitles(settings),
            scope = backgroundScope,
        )
        runCurrent()

        notes.add("e1", timestampSeconds = 25f, body = "between rallies", label = null)

        repo.repartition("e1").shouldBeEmpty()
    }

    @Test
    fun an_entry_with_no_clips_contributes_no_match() = runTest {
        val (repo, _, _) = fixture(entries = listOf(entry("e1")), clips = emptyMap())
        repo.clips.value shouldBe emptyList()
        repo.entryIdsWithClips shouldBe emptySet()
    }

    @Test
    fun invalidate_picks_up_what_a_finished_run_just_cut() = runTest {
        val settings = MapSettings()
        val videos = LocalVideoRepository(settings) {}
        videos.add(entry("e1"))
        var cut = emptyList<LocalClipFile>()
        val repo = LocalClipsRepository(
            source = { cut },
            localVideos = videos,
            localAnnotations = LocalAnnotationsRepository(settings),
            titles = LocalClipTitles(settings),
            scope = backgroundScope,
        )
        runCurrent()
        repo.clips.value shouldBe emptyList()

        cut = listOf(file(1, 10.0, 20.0))
        repo.invalidate("e1")
        runCurrent()

        repo.clips.value.single().id shouldBe "local:e1:1"
    }

    @Test
    fun the_first_read_of_the_disk_does_not_happen_on_the_constructing_thread() = runTest {
        val settings = MapSettings()
        val videos = LocalVideoRepository(settings) {}
        videos.add(entry("e1"))
        var reads = 0
        val repo = LocalClipsRepository(
            source = { reads++; listOf(file(1, 10.0, 20.0)) },
            localVideos = videos,
            localAnnotations = LocalAnnotationsRepository(settings),
            titles = LocalClipTitles(settings),
            scope = backgroundScope,
        )

        // Nothing yet: both apps construct this on the main thread before the
        // first frame, and the sweep is a directory read plus a duration probe
        // per clip. Doing it inline was an ANR on Android and a launch watchdog
        // kill on iOS. `backgroundScope` has not been run, so neither has it.
        reads shouldBe 0
        repo.clips.value shouldBe emptyList()

        runCurrent()

        reads shouldBe 1
        repo.clips.value.single().id shouldBe "local:e1:1"
    }

    @Test
    fun an_invalidate_that_beats_the_first_sweep_is_neither_lost_nor_repeated() = runTest {
        val settings = MapSettings()
        val videos = LocalVideoRepository(settings) {}
        videos.add(entry("e1"))
        var reads = 0
        val repo = LocalClipsRepository(
            source = { reads++; listOf(file(1, 10.0, 20.0)) },
            localVideos = videos,
            localAnnotations = LocalAnnotationsRepository(settings),
            titles = LocalClipTitles(settings),
            scope = backgroundScope,
        )

        // A run that finishes before the queued sweep has reached this entry.
        repo.invalidate("e1")
        runCurrent()

        // Once, not twice: the sweep finds the entry already read and leaves it,
        // so a finished run's clips can never be reverted to what the sweep saw
        // before the cut.
        reads shouldBe 1
        repo.clips.value.single().id shouldBe "local:e1:1"
    }

    @Test
    fun removing_an_entry_drops_its_clips() = runTest {
        val (repo, _, videos) = fixture(
            entries = listOf(entry("e1")),
            clips = mapOf("e1" to listOf(file(1, 10.0, 20.0))),
        )
        repo.clips.value.size shouldBe 1
        videos.remove("e1")
        runCurrent()
        repo.clips.value shouldBe emptyList()
    }
}
