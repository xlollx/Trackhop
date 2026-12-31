package com.xlollx.songport

import com.xlollx.songport.shared.Identity
import com.xlollx.songport.shared.Invite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the app takes from an address that opens it (an ACTION_VIEW's data): the invite of a shared
 * playlist as trackhop.org/join (the verified App Link) or songport://join, and nothing else of
 * trackhop.org. Plain strings, no android.net.Uri (its unit-test stub answers null to everything).
 */
class AppLinksTest {
    private val gid = "0123456789abcdef"
    private val creator = Identity.create().id
    private val invite = Invite(gid, "Road trip & co. 🚗", creator, "Trackhop group")
    private val link = invite.link()

    private fun joined(data: String?) = (AppLinks.of(data) as? AppLinks.Link.Join)?.text

    /** The button of trackhop.org/open for a playlist that is sent again when it changes: read as that page's address. */
    @Test fun theButtonOfThePageOfAPlaylistSentAgain() {
        val link = com.xlollx.songport.sync.UniversalLink.build("Road trip", listOf(com.xlollx.songport.model.Track(id = "1", title = "Night Lanterns", artists = listOf("Paper Owls")))).url
        val fragment = link.substringAfter('#')
        assertEquals(AppLinks.Link.Open(link), AppLinks.of("songport://open#$fragment"))
        for (d in listOf("songport://open#", "songport://open#abc", "songport://open#${fragment.dropLast(12)}!", "songport://open#" + "x".repeat(9000))) assertEquals(d, AppLinks.Link.Damaged, AppLinks.of(d))
        // Line "3 A 1 Night Lanterns": a version of the link that does not exist yet (docs/assets/tools/open.fixtures.json).
        val newer = "\u0033\tA\t1\tNight Lanterns\nNight Lanterns\tPaper Owls\t".toByteArray().let { b ->
            val d = java.util.zip.Deflater(9, true).apply { setInput(b); finish() }; val o = ByteArray(200); val n = d.deflate(o)
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(o.copyOf(n))
        }
        assertEquals(AppLinks.Link.Newer, AppLinks.of("songport://open#$newer"))
    }

    @Test fun theInvitesAddressOpensTheJoinForm() {
        assertTrue(link, link.startsWith("https://trackhop.org/join#"))
        assertEquals(link, joined(link))
        // The page's button and the older links: the app's own scheme, the invite after "#" or "?".
        val custom = link.replace("https://trackhop.org/join#", "songport://join#")
        assertEquals(custom, joined(custom))
        val query = link.replace("https://trackhop.org/join#", "songport://join?")
        assertEquals(query, joined(query))
        // What the join form reads back is the invite that was sent.
        assertEquals(invite, Invite.parse(joined(link)!!))
    }

    @Test fun anAddressOfOursWithNoReadableInviteIsDamagedNotSomethingElse() {
        val damaged = listOf(
            "https://trackhop.org/join",
            "https://trackhop.org/join#",
            "https://trackhop.org/join?",
            "https://trackhop.org/join#g=zz&k=$creator&n=x",
            "https://trackhop.org/join#g=$gid&k=short&n=x",
            "https://trackhop.org/join#g=$gid&k=$creator",
            // Cut on its way (a chat app that shortens long addresses).
            link.take(link.indexOf("&k=") + 10),
            // A music link inside the fragment is no invite, and no music link for this reader.
            "https://trackhop.org/join#https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M",
            "songport://join",
            "songport://join#nonsense",
        )
        for (d in damaged) assertEquals(d, AppLinks.Link.Damaged, AppLinks.of(d))
    }

    /** Made by a later Trackhop: said as "update", as the page hands it over whole. */
    @Test fun anInviteOfALaterVersionSaysToUpdate() {
        for (d in listOf("https://trackhop.org/join#g=$gid&k=$creator&n=x&t=relay", "songport://join#v=2&p=$gid&k=$creator&n=x&t=ntfy", "songport://join#v=1&p=$gid&k=$creator&n=x&t=store")) assertEquals(d, AppLinks.Link.Newer, AppLinks.of(d))
    }

    @Test fun anInviteMuchLongerThanAnyRealOneIsDamaged() {
        // A real invite is well under 2 KB; these would not even fit the form's saved state.
        assertTrue(link.length < 2048)
        val padded = "$link&pad=" + "a".repeat(AppLinks.MAX_LENGTH)
        assertNotNull(Invite.parse(padded))
        assertEquals(AppLinks.Link.Damaged, AppLinks.of(padded))
        assertEquals(AppLinks.Link.Damaged, AppLinks.of("https://trackhop.org/join#" + "x".repeat(1_000_000)))
        assertEquals(AppLinks.Link.Join(link), AppLinks.of(link))
    }

    @Test fun otherAddressesAreNotOursAndAreLeftToTheOtherReaders() {
        val others = listOf(
            // Look-alikes of the host and of the path.
            "https://trackhop.org.example.com/join#g=$gid&k=$creator&n=x",
            "https://example.com/trackhop.org/join#g=$gid&k=$creator&n=x",
            "https://example.com/?u=https://trackhop.org/join#g=$gid&k=$creator&n=x",
            "https://trackhop.org@example.com/join#g=$gid&k=$creator&n=x",
            "https://www.trackhop.org/join#g=$gid&k=$creator&n=x",
            "https://nottrackhop.org/join#g=$gid&k=$creator&n=x",
            "https://trackhop.org:8443/join#g=$gid&k=$creator&n=x",
            "https://trackhop.org/joined#g=$gid&k=$creator&n=x",
            "https://trackhop.org/join/#g=$gid&k=$creator&n=x",
            "https://trackhop.org/join/x#g=$gid&k=$creator&n=x",
            "https://trackhop.org/Join#g=$gid&k=$creator&n=x",
            "https://trackhop.org//join#g=$gid&k=$creator&n=x",
            // Not https, or not the invite's page.
            "http://trackhop.org/join#g=$gid&k=$creator&n=x",
            "ftp://trackhop.org/join#g=$gid&k=$creator&n=x",
            "javascript:alert(1)//trackhop.org/join",
            "https://trackhop.org/",
            "https://trackhop.org/open#abc",
            "https://trackhop.org/privacy-policy",
            "https://trackhop.org/audius-redirect.html",
            // The OAuth redirect is the auth activity's, never this reader's.
            "songport://callback#access_token=abc",
            "songport://callback?code=abc",
            "songport://joined#g=$gid&k=$creator&n=x",
            // The page of the shared songs, without a link in it.
            "songport://open", "songport://open?x=1", "songport://opened#abcdefgh",
            // Music links, for the other readers of a VIEW.
            "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M",
            "https://music.apple.com/it/album/x/1?i=2",
            // Not addresses at all.
            "", " ", "trackhop.org/join#g=$gid&k=$creator&n=x", "join", "%", "\u0000", "https://", "\n",
        )
        for (o in others) assertNull(o, AppLinks.of(o))
        assertNull(AppLinks.of(null))
    }

    @Test fun garbageNeverThrows() {
        val rnd = java.util.Random(7)
        val alphabet = "https:/tracko.rgjin#?&=%-_ \n\t\u0000é🚗gk"
        repeat(2000) {
            val body = (1..rnd.nextInt(80)).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("")
            for (prefix in listOf("", "https://trackhop.org/join", "https://trackhop.org/join#", "songport://join?")) AppLinks.of(prefix + body)
        }
    }
}
