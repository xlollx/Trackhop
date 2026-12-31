package com.xlollx.songport.ai

import com.xlollx.songport.model.TargetSearch
import com.xlollx.songport.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AskAiTest {
    private fun hit(id: String) = TargetSearch.Hit(Track(id, "Song $id", listOf("Someone")), 0.5, TargetSearch.Kind.SONG)
    private val seen = TargetSearch(listOf(hit("a"), hit("b")), album = "Kept")

    @Test fun itsChoiceIsFirstAndItsSearchesLast() = runBlocking {
        val asked = ArrayList<String>()
        val r = AskAi.over(seen, { assertEquals(listOf("a", "b"), it.map { t -> t.id }); AiClient.Suggestion(2, listOf("one", "broken", "two"), "This one.") }) { q ->
            asked += q
            if (q == "broken") error("no answer")
            TargetSearch(listOf(hit("a"), hit(q)))
        }
        assertEquals(listOf("b", "a", "one", "two"), r.found.hits.map { it.track.id })
        assertEquals(listOf("one", "broken", "two"), asked)
        assertEquals("b", r.pick); assertEquals("Kept", r.found.album); assertEquals(false, r.nothing)
    }

    @Test fun aLinkIsNotFollowed() = runBlocking {
        val r = AskAi.over(seen, { AiClient.Suggestion(null, listOf("https://music.example/album/1"), "") }) { error("searched") }
        assertEquals(seen, r.found); assertNull(r.pick); assertTrue(r.nothing)
    }
}
