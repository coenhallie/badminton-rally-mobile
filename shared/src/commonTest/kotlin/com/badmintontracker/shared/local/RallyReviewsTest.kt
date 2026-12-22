package com.badmintontracker.shared.local

import com.russhwolf.settings.MapSettings
import kotlin.test.*

class RallyReviewsTest {
    @Test fun shiftedAndSplitReviewsRequireConfirmationAndNeverOverwriteAnotherCall() {
        var owner = "A"
        val repo = RallyReviews(MapSettings()) { owner }
        val book = repo.forVideo("match",false)!!
        val first = book.blank().choose("Outcome","Net")
        val second = book.blank().choose("Outcome","Out")
        val old = "1000-5000-4500"
        val live = listOf("900-2200-2000", "2500-5000-4500", "9000-11000-10500")
        assertTrue(book.save(old,first))
        assertTrue(book.save(live.last(),second))
        book.saveChanges("900")
        assertTrue(book.savePlayEdits("changes"))
        val missing = book.unmatched(live).single()
        assertEquals(2,missing.candidates.size)
        assertNull(book.read(live.first()))
        assertTrue(repo.forVideo("match",true)!!.unmatched(live).isEmpty())
        assertFalse(book.reattach(old,live.last(),live))
        assertFalse(book.reattach(old,live.first(),live + old))
        owner = "B"
        assertFalse(book.reattach(old,live.first(),live))
        assertTrue(book.unmatched(live).isEmpty())
        assertEquals("",book.playEdits())
        owner = "A"
        assertTrue(book.save(live[1],second))
        assertFalse(book.reattach(old,live[1],live))
        assertTrue(book.reattach(old,live.first(),live))
        assertNull(book.read(old))
        assertEquals(first,book.read(live.first()))
        assertEquals(second,book.read(live[1]))
        assertTrue(book.unmatched(live).isEmpty())
        assertEquals("changes",book.playEdits())
        assertEquals("900",book.endChanges())
        assertEquals(3,book.unmatched(emptyList()).size)
    }

    @Test fun pressureRequiresAnIdentifiedPlayerAndAConfirmedError() {
        val blank = RallyDecision()
        assertFalse(blank.canSave)
        assertEquals(blank, blank.choose("Opportunity", "Playable"))
        val out = blank.choose("Outcome", "Out")
        assertEquals(out, out.choose("Opportunity", "Playable"))
        val near = out.choose("Player", "Near").choose("Stroke", "Backhand")
        val error = near.choose("Opportunity", "Playable").choose("Possible factor", "Late contact")
        assertTrue(error.summary.contains("Unforced error"))
        assertTrue(error.summary.contains("Backhand"))
        assertTrue(error.choose("Opportunity", "Pressured").summary.contains("Forced error"))
        val miss = error.choose("Outcome","Missed return")
        assertFalse(miss.summary.contains("Backhand"))
        assertFalse(miss.summary.contains("Unforced"))
        assertFalse(miss.questions.any { it.title == "Possible factor" || it.title == "Stroke" })
        assertFalse(error.choose("Player","Far").summary.contains("Unforced"))
    }

    @Test fun capturesTheOwnerAndKeepsLocalAndCloudReviewsApart() {
        var user: String? = "a"
        val settings = MapSettings()
        val repo = RallyReviews(settings) { user }
        val first = assertNotNull(repo.forVideo("v", false))
        val call = RallyDecision().choose("Outcome", "Net").choose("Player", "Far")
        assertFalse(first.save("a", RallyDecision()))
        assertTrue(first.save("a", call))
        assertEquals(call, assertNotNull(RallyReviews(settings) { user }.forVideo("v", false)).read("a"))
        assertNull(first.read("b"))
        assertNull(repo.forVideo("v", true)?.read("a"))
        assertNull(repo.forVideo("v2", false)?.read("a"))
        user = "b"
        assertNull(first.read("a"))
        assertFalse(first.save("a", call))
        assertNull(repo.forVideo("v", false)?.read("a"))
        user = null
        assertNull(repo.forVideo("v", false))
        user = "a"
        assertTrue(first.clear("a"))
        assertNull(first.read("a"))
        assertTrue(first.save("a",call))
        repo.discard("v")
        assertNull(first.read("a"))
    }

    @Test fun reservedKeysCannotCollideAndWhitespacePlayEditsReturnsTrue() {
        val settings = MapSettings()
        val repo = RallyReviews(settings) { "owner-1" }
        val book = assertNotNull(repo.forVideo("v1", false))
        val call = RallyDecision().choose("Outcome", "Net")

        book.saveChanges("1200")
        assertTrue(book.savePlayEdits("edit-data"))

        // Reserved metadata keys must never be overwritten or read/cleared as rally decisions.
        assertFalse(book.save("ends", call))
        assertFalse(book.save("play", call))
        assertNull(book.read("ends"))
        assertNull(book.read("play"))
        assertFalse(book.clear("ends"))
        assertFalse(book.clear("play"))
        assertEquals("1200", book.endChanges())
        assertEquals("edit-data", book.playEdits())

        // Clearing play edits with whitespace removes the entry and returns true.
        assertTrue(book.savePlayEdits("   "))
        assertEquals("", book.playEdits())

        // Unknown JSON fields in a stored decision decode cleanly without failing.
        val key = "1000-2000-1500"
        settings.putString(
            "rally_review_v1:7:owner-1:2:v1:device:$key",
            """{"outcome":"Net","futureField":"ignored"}""",
        )
        assertEquals(call, book.read(key))
    }
}
