package com.xlollx.songport.server

import com.xlollx.songport.sync.DecisionKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** What a row of a sync's Matches can do, as in the app: change the match, forget it, never add the song or its artist. */
class MatchRowWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var f: PhoneFixture
    private val key = "spotify:spotify1>deezer"

    @Before fun start() {
        f = PhoneFixture(tmp.newFolder("data"))
        // Blue Kettle, matched to another song by a run, and to review.
        f.env.store.update { d -> d.copy(matchCache = d.matchCache + (key to "deezer2")) }
    }
    @After fun stop() = f.close()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun page(path: String = "") = f.get("/syncs/road/matches$path").body()
    /** A row, without the address a phone's tap on it opens (looked at in [aTapOnARowOpensTheMatch]). */
    private fun row(html: String, title: String) = html.substringBefore("</tbody>").replace(Regex("<a class=\"ph over-row\"[^>]*></a>"), "").split("<tr>").single { Regex("<td class=\"main\">(<a [^>]*>)?" + Regex.escape(title)).containsMatchIn(it) }
    private fun act(form: String) = f.post("/syncs/road/matches", form)
    private fun data() = f.env.store.data

    @Test fun eachRowHasTheAppsMenu() {
        val menu = row(page(), "Blue Kettle").substringAfter("class=\"menu\"")
        for (s in listOf("Change match…", "Forget match", "Blacklist this song", "Blacklist this artist")) assertTrue("$s\n$menu", ">$s</span>" in menu)
        // Nothing remembered: nothing to forget.
        assertFalse(">Forget match</span>" in row(page(), "A Very Long Song Title"))
    }

    @Test fun forgetComesBackToTheListAsItWas() {
        val r = act("action=forget&track=spotify1&filter=to_review&q=kettle")
        assertTrue(r.headers().firstValue("Location").get().startsWith("/syncs/road/matches?filter=to_review&q=kettle&ok="))
        assertFalse(key in data().matchCache)
        assertTrue(act("action=forget&track=spotify4").headers().firstValue("Location").get().contains("err="))
    }

    @Test fun neverAddThisSongOrThisArtist() {
        act("action=block&track=spotify1")
        act("action=block&track=spotify1")
        assertEquals(listOf("Mira Holt - Blue Kettle"), data().settings.blocklist.map { it.toString() })
        val r = act("action=block&track=spotify4&artist=1")
        assertEquals("The Unreasonably Long Band Name Orchestra", data().settings.blocklist.last().toString())
        assertTrue(f.get(r.headers().firstValue("Location").get()).body().contains("The Unreasonably Long Band Name Orchestra: added to the blacklist"))
    }

    @Test fun anotherSongIsChosenFromASearch() {
        val menu = row(page("?filter=to_review"), "Blue Kettle")
        val at = Regex("href=\"(/syncs/road/matches/change[^\"]*)\"").find(menu)!!.groupValues[1].replace("&amp;", "&")
        val search = f.get(at).body()
        assertTrue("the song, and what it is matched to now", "<b>Blue Kettle</b> · Mira Holt" in search)
        assertTrue("the song to match, and what was found, open on their services", ">Open in Spotify</a>" in search && ">Open in Deezer</a>" in search)
        val chosen = Regex("name=\"chosen\" value=\"([^\"]*)\"").find(search)!!.groupValues[1].replace("&quot;", "\"").replace("&amp;", "&")
        val r = act("action=choose&track=spotify1&filter=to_review&chosen=${enc(chosen)}")
        assertTrue(r.headers().firstValue("Location").get().startsWith("/syncs/road/matches?filter=to_review&ok="))
        assertEquals("deezer1", data().matchCache[key])
        assertEquals(DecisionKind.MATCH, data().reviewDecisions[key]!!.kind)
        assertTrue("it leaves the songs to review", data().reports.single { it.id == "r1" }.reviewTracks.isEmpty())
        assertTrue(">By you</span>" in row(page(), "Blue Kettle"))
    }

    @Test fun onlyWhatIsThereIsChanged() {
        val before = data()
        for (form in listOf("action=forget&track=nobody", "action=choose&track=spotify1", "action=choose&track=spotify1&chosen=%7B", "action=nothing&track=spotify1", "action=choose&track=spotify1&chosen=" + enc("""{"id":"","title":"x"}"""))) act(form)
        assertEquals("deezer2", data().matchCache[key]); assertEquals(before.settings.blocklist, data().settings.blocklist)
        // Another site's form is refused, and reading an address changes nothing.
        val other = HttpRequest.newBuilder(URI(f.base + "/syncs/road/matches")).header("Origin", "https://other.invalid").header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString("action=forget&track=spotify1")).build()
        assertEquals(403, HttpClient.newHttpClient().send(other, HttpResponse.BodyHandlers.ofString()).statusCode())
        f.get("/syncs/road/matches?action=forget&track=spotify1")
        assertTrue(key in data().matchCache)
        assertEquals(303, f.get("/syncs/road/matches/change?track=nobody").statusCode())
    }

    /** On a phone the app's chips, with their counts and the search kept. */
    @Test fun theChipsOfAPhone() {
        val chips = Regex("<a class=\"chip( on)?\" href=\"([^\"]*)\"[^>]*>([^<]*)</a>").findAll(page("?q=kettle").substringAfter("chips ph")).map { it.groupValues[3] to it.groupValues[2] }.toList()
        assertEquals(listOf("All  2", "Not found  1", "To review  1", "Low confidence  1"), chips.take(4).map { it.first })
        assertEquals("/syncs/road/matches?filter=not_found&amp;q=kettle", chips[1].second)
    }

    /** The whole row opens the match on a phone, as in the app, with the list to come back to. */
    @Test fun aTapOnARowOpensTheMatch() {
        val html = page("?filter=to_review&q=kettle")
        val link = Regex("<a class=\"ph over-row\" href=\"([^\"]*)\" aria-label=\"([^\"]*)\"></a>(?:<a [^>]*>)?Blue Kettle").find(html)!!.groupValues
        assertEquals("/syncs/road/matches/change?track=spotify1&amp;filter=to_review&amp;find=kettle", link[1])
        assertEquals("Change match… Blue Kettle", link[2])
        assertEquals(200, f.get(link[1].replace("&amp;", "&")).statusCode())
    }
}
