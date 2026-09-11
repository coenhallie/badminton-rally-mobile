package com.badmintontracker.shared.local

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.Test

class NotePartitionTest {

    private fun clip(index: Int, start: Double, end: Double) =
        LocalClipFile(index, start, end, end - start, "file:///x/rally-$index.mp4")

    /** Two rallies with a gap between them: 10-20 and 30-40. */
    private val clips = listOf(clip(1, 10.0, 20.0), clip(2, 30.0, 40.0))

    private fun videoNote(id: String, at: Double) =
        AnchoredNote(id = id, key = "e1", timestampSeconds = at, videoTimestampSeconds = at)

    private fun clipNote(id: String, index: Int, at: Double, video: Double) =
        AnchoredNote(
            id = id, key = localClipId("e1", index),
            timestampSeconds = at, videoTimestampSeconds = video,
        )

    @Test
    fun a_note_inside_a_rally_moves_onto_it_rebased_to_the_clip() {
        val moves = planNotePartition("e1", listOf(videoNote("a", 14.0)), clips)
        moves.single().let {
            it.noteId shouldBe "a"
            it.fromKey shouldBe "e1"
            it.toKey shouldBe "local:e1:1"
            it.timestampSeconds shouldBe 4.0
            it.videoTimestampSeconds shouldBe 14.0
        }
    }

    @Test
    fun a_note_in_dead_air_stays_on_the_video() {
        // 25.0 is between the two rallies. Coercing it to a clip edge would put a
        // coach's note on footage it was not about, and it would be
        // indistinguishable from one deliberately placed there.
        planNotePartition("e1", listOf(videoNote("a", 25.0)), clips) shouldBe emptyList()
    }

    @Test
    fun a_note_whose_rally_is_gone_falls_back_to_video_time() {
        // The note was on rally 2 at 3.0s in, i.e. 33.0s into the video. A re-run
        // produced only one rally, and nothing contains 33.0 any more.
        val moves = planNotePartition("e1", listOf(clipNote("a", 2, 3.0, 33.0)), listOf(clips[0]))
        moves.single().let {
            it.fromKey shouldBe "local:e1:2"
            it.toKey shouldBe "e1"
            it.timestampSeconds shouldBe 33.0
        }
    }

    @Test
    fun a_note_moves_to_the_rally_that_now_contains_it() {
        // Re-analysis shifted the boundary: what was rally 1 at 14.0s in video
        // time is now inside rally 2. The note follows the footage, not the index.
        val after = listOf(clip(1, 0.0, 8.0), clip(2, 12.0, 22.0))
        val moves = planNotePartition("e1", listOf(clipNote("a", 1, 4.0, 14.0)), after)
        moves.single().let {
            it.toKey shouldBe "local:e1:2"
            it.timestampSeconds shouldBe 2.0
        }
    }

    @Test
    fun running_it_twice_changes_nothing() {
        // The idempotence the design rests on: the second pass is what runs on
        // every app start for the life of the entry.
        val first = planNotePartition("e1", listOf(videoNote("a", 14.0)), clips)
        val settled = AnchoredNote(
            id = "a", key = first.single().toKey,
            timestampSeconds = first.single().timestampSeconds,
            videoTimestampSeconds = first.single().videoTimestampSeconds,
        )
        planNotePartition("e1", listOf(settled), clips) shouldBe emptyList()
    }

    @Test
    fun a_sub_epsilon_difference_is_not_a_move() {
        // A boundary that wobbled by a rounding error must not rewrite the blob,
        // or repeated re-analysis accumulates float noise instead of settling.
        val nudged = listOf(clip(1, 10.02, 20.0), clips[1])
        planNotePartition("e1", listOf(clipNote("a", 1, 4.0, 14.0)), nudged) shouldBe emptyList()
    }

    @Test
    fun overlapping_rallies_take_the_note_it_sits_furthest_inside() {
        // padRallyWindows preserves overlap because refineRallies produces
        // overlapping rallies (ClipWindows.kt:28), so containment is genuinely
        // ambiguous here. The metric is distance to the NEARER boundary, and
        // this case is built so it disagrees with the index tie-break: at 19.0,
        // rally 1 scores min(9, 1) = 1 and rally 2 scores min(7, 21) = 7, so the
        // note goes to rally 2 despite rally 1 coming first. A test where the
        // two rules agree would pass against either one.
        val overlapping = listOf(clip(1, 10.0, 20.0), clip(2, 12.0, 40.0))
        val moves = planNotePartition("e1", listOf(videoNote("a", 19.0)), overlapping)
        moves.single().toKey shouldBe "local:e1:2"
        moves.single().timestampSeconds shouldBe 7.0
    }

    @Test
    fun an_exact_tie_in_an_overlap_goes_to_the_lower_rally() {
        // At 19.0, rally 1 scores min(9, 1) = 1 and rally 2 scores min(1, 9) = 1.
        // A genuine tie, and anything that resolves it by list order moves a
        // coach's note between two runs that found the same rallies.
        val tied = listOf(clip(1, 10.0, 20.0), clip(2, 18.0, 28.0))
        planNotePartition("e1", listOf(videoNote("a", 19.0)), tied)
            .single().toKey shouldBe "local:e1:1"
        planNotePartition("e1", listOf(videoNote("a", 19.0)), tied.reversed())
            .single().toKey shouldBe "local:e1:1"
    }

    @Test
    fun an_entry_whose_clips_have_no_bounds_is_left_alone() {
        // scanClips recovery: the files are there, their place in the video is
        // not. Guessing would relocate notes into rallies they are not about.
        val recovered = listOf(
            LocalClipFile(1, 0.0, 0.0, 7.5, "file:///x/rally-1.mp4"),
            LocalClipFile(2, 0.0, 0.0, 9.0, "file:///x/rally-2.mp4"),
        )
        planNotePartition("e1", listOf(videoNote("a", 14.0)), recovered) shouldBe emptyList()
    }

    @Test
    fun containment_picks_nothing_outside_every_clip() {
        containingClip(clips, 25.0).shouldBeNull()
        containingClip(clips, 14.0)?.index shouldBe 1
        // Boundaries are inclusive at the start and the end: a note made on the
        // very last frame of a rally belongs to that rally.
        containingClip(clips, 10.0)?.index shouldBe 1
        containingClip(clips, 20.0)?.index shouldBe 1
    }

    // --- what the player tells the coach after a note moves ---

    @Test
    fun the_notice_names_the_rally_a_note_was_filed_against() {
        // 1-based, as localClipId writes it: the rally number is used as it
        // stands, with no +1 anywhere between here and the screen.
        noteMovedNotice(
            NoteMove(
                noteId = "n1", fromKey = "e1", toKey = localClipId("e1", 7),
                timestampSeconds = 3.0, videoTimestampSeconds = 247.0,
            ),
        ) shouldBe "Added to Rally #7"
    }

    @Test
    fun a_note_moved_back_to_the_whole_video_has_no_notice() {
        // It is still in the list the coach is looking at, so there is nothing
        // to reassure them about.
        noteMovedNotice(
            NoteMove(
                noteId = "n1", fromKey = localClipId("e1", 7), toKey = "e1",
                timestampSeconds = 247.0, videoTimestampSeconds = 247.0,
            ),
        ) shouldBe null
    }
}
