package com.xlollx.songport.ui

import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full pages over the tabs: which is on top, and what waits for Back when a link leads away from them. */
class OpenPagesTest {
    private val job = SyncJob("a", "A", PlaylistRef("spotify", "p", "P"), PlaylistRef("deezer", "q", "Q"))

    @Test fun thePageOpenedLastIsOnTop() {
        var order = PageOrder.next(emptyList(), OpenPages(nwayEdit = "g").kinds)
        // A multi sync's page asked for while its editor is open (a notice): over it, not hidden under it.
        order = PageOrder.next(order, OpenPages(nwayEdit = "g", nwayOpen = "h").kinds)
        assertEquals(listOf(Page.GROUP_EDIT, Page.GROUP), order)
        // The one on top closed: the one below again.
        assertEquals(listOf(Page.GROUP_EDIT), PageOrder.next(order, OpenPages(nwayEdit = "g").kinds))
        // And asked again with nothing changed, the same.
        assertEquals(order, PageOrder.next(order, OpenPages(nwayEdit = "g", nwayOpen = "h").kinds))
    }

    @Test fun pagesThatComeTogetherLieAsTheyAlwaysDid() {
        assertEquals(Page.REVIEW, PageOrder.next(emptyList(), OpenPages(review = "r", nwayOpen = "g", editing = job).kinds).last())
        assertEquals(emptyList<Page>(), PageOrder.next(listOf(Page.LOG), OpenPages().kinds))
    }

    @Test fun everyPageHasItsKindAndItsName() {
        val all = OpenPages(job, job, job, "w", "r", true, true, true, "m", "s", "u", "l", true, true, true, true, true, "e", "at", "g", true, job)
        assertEquals(Page.entries, all.kinds)
        assertEquals(Page.entries.size, Page.entries.map { all.key(it) }.toSet().size)
        assertEquals(setOf(Page.WIZARD, Page.GROUP_EDIT, Page.EDITOR), all.typedIn().kinds.toSet())
    }

    @Test fun theWayBackSurvivesTheSavedState() {
        val w = Way(0, 3, OpenPages(review = "r", nwayOpen = "g", editing = job), listOf(Page.EDITOR, Page.GROUP, Page.REVIEW))
        assertEquals("unmatched:r", w.top)
        assertEquals(listOf(w), Way.decode(Way.encode(listOf(w))))
        assertTrue(Way.decode("not this").isEmpty())
        assertEquals(w.order, PageOrder.decode(PageOrder.encode(w.order)))
        assertTrue(PageOrder.decode("").isEmpty())
    }
}
