package com.badmintontracker.shared.local

import com.badmintontracker.analysis.geometry.Point
import com.badmintontracker.analysis.player.*
import com.badmintontracker.shared.exercises.*
import com.russhwolf.settings.MapSettings
import kotlin.test.*

class CourtSummaryTest {
    @Test fun unusableClockDoesNotOfferPlayEditsOrCrashTheHeatmap() {
        val book = RallyReviews(MapSettings()) { "coach" }.forVideo("video", false)!!
        val track = PlayerTrack(listOf(PlayerSample(0,Point(3.0,9.5))),1,emptyMap())
        for (fps in listOf(0.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            val study = CourtAnalysis(track,null,fps,null,emptyList(),false,"")
            assertTrue(PlayReview(study,book,null,true).choices.isEmpty())
        }
    }

    @Test fun playEditorPreservesExactBoundsAndRejectsStalePreviews() {
        val repo = RallyReviews(MapSettings()) { "coach" }
        val book = repo.forVideo("video", false)!!
        val windows = listOf(RallyWindow(1, 1.00047, 3.00048))
        val near = PlayerTrack((0..120).map { PlayerSample(it,Point(3.0,9.5)) },121,emptyMap())
        fun study() = CourtAnalysis(near,null,25.0,null,windows,false,"",book.playEdits())
        val editor = PlayReview(study(),book,null,true)
        val row = editor.choices.last()
        val preview = assertNotNull(editor.preview(row.index,row.start,"3,6",false))
        assertTrue(playPreviewText(preview).contains("Near +"))
        assertEquals("",book.playEdits())
        assertTrue(editor.applyPreview(preview))
        assertFalse(editor.applyPreview(preview))
        assertEquals(RallyWindow(1,1.00047,3.6),study().windows.single())
        assertEquals("",repo.forVideo("video",true)!!.playEdits())
        assertNull(PlayReview(study(),book,null,false).preview(1,"1","3.2",false))
        val reset = PlayReview(study(),book,null,true)
        assertTrue(reset.applyPreview(assertNotNull(reset.preview(1,"","",true))))
        assertEquals(windows,study().windows)
    }

    @Test fun aLongUnknownIntervalWarnsEvenWithAllAvailableFramesTracked() {
        val study = CourtAnalysis(null, null, 25.0, null, emptyList(), false, "")
        val map = PositionMap(emptyList(), .0, 1.0, 1.0, .0, 3.0, .0, 1.0, .0, false)
        assertTrue(courtQuality(study, map, true).contains("Low coverage"))
        assertFalse(courtQuality(study, map.copy(unknownSeconds = .1), true).contains("Low coverage"))
    }

    @Test fun aSingleReturnIsAnObservationAndSeveralHaveAMedian() {
        assertEquals("One measured recovery · 1.2 s", recoverySummary(listOf(1.2)))
        assertEquals("Median recovery · 0.7 s across 3 returns", recoverySummary(listOf(0.7, 1.1, 0.2)))
    }

    @Test fun sparseMarkersAreLabelled() {
        assertTrue(describeRally(RallyBase(3,Point(3.0,9.0),25,.12),CourtSide.NEAR).contains("Low confidence"))
    }

    @Test fun fourHalfRalliesMissingTheirFinalThirdCannotTriggerPersonalisedAdvice() {
        val windows=(0..3).map { RallyWindow(it+1,4.0*it,4.0*it+3.0) }
        val samples=(0..3).flatMap { n -> (0..42).map { PlayerSample(100*n+it,Point(3.3,12.0)) } }
        val track=PlayerTrack(samples,400,emptyMap())
        assertEquals(ExerciseReportStatus.INSUFFICIENT_DATA,
            adviseExercisesForTrack(track,25.0,windows,CourtSide.NEAR,null).status)
    }

    @Test fun endChangesBelongToOneVideoAccountAndSource() {
        var owner="one"
        val repo=RallyReviews(MapSettings()) { owner }
        val local=repo.forVideo("video",false)!!
        local.saveChanges("4200,9600")
        assertEquals("4200,9600",repo.forVideo("video",false)!!.endChanges())
        assertEquals("",repo.forVideo("video",true)!!.endChanges())
        owner="two"
        local.saveChanges("")
        assertEquals("",local.endChanges())
        owner="one"
        assertEquals("4200,9600",local.endChanges())
        repo.discard("video")
        assertEquals("",local.endChanges())
    }
}
