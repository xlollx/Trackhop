package com.xlollx.songport.diy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A recipe is about one site, and what one site is comes from the public list of suffixes. */
class OneSiteTest {
    @Test fun whatIsOneSite() {
        for ((host, site) in listOf(
            "api.musicablu.example" to "musicablu.example", "musicablu.example" to "musicablu.example", "one.github.io" to "one.github.io", "a.two.pages.dev" to "two.pages.dev",
            "music.blue.co.uk" to "blue.co.uk", "www.abc.ru" to "abc.ru", "api.abc.ru" to "abc.ru", "abc.co" to "abc.co", "m.ab.fm" to "ab.fm",
        )) assertEquals(host, site, DiyNames.site(host))
        assertFalse(DiyGuide.ofSite("two.github.io", "https://one.github.io/music"))
        assertFalse(DiyGuide.ofSite("github.io", "https://one.github.io/music"))
        assertTrue(DiyGuide.ofSite("api.abc.ru", "https://www.abc.ru/"))
    }

    @Test fun aRecipeHasOneSite() {
        fun read(vararg hosts: String) = runCatching { RecipeFormat.read(FakeSite.RECIPE.replace("""["www.musicablu.example", "api.musicablu.example"]""", hosts.joinToString(", ", "[", "]") { "\"$it\"" })) }
        assertNull(read("www.musicablu.example", "api.musicablu.example", "a.b.musicablu.example").exceptionOrNull())
        for (other in listOf("api.altroblu.example", "musicablu-files.example", "musicablu.example.com"))
            assertEquals(other, RecipeFormat.Reason.HOST, (read("www.musicablu.example", "api.musicablu.example", other).exceptionOrNull() as? RecipeFormat.Refused)?.reason)
    }

    /** The lists come from another site than the page: said, not offered. */
    @Test fun aListFromAnotherSiteIsNotRead() {
        val rows = (1..6).joinToString(",") { """{"id":"pl77$it","name":"List number $it","trackCount":${10 + it}}""" }
        fun found(host: String): Finding {
            val f = ListFinder()
            f.add(GuideStep.PLAYLISTS, Captured("GET", "https://$host/me/playlists?limit=50&offset=0", emptySet(), null, 200, "application/json", """{"items":[$rows],"total":6}""", "https://www.musicablu.example/library"))
            return f.playlists()
        }
        assertTrue(found("api.musicablu.example") is Finding.Sure)
        assertEquals("OTHER_SITE", (found("api.altroblu.example") as? Finding.None)?.why?.name)
    }
}
