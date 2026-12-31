package com.xlollx.songport.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The wish list of records as a link: what the page trackhop.org/wishlist reads (its own test reads the same file of examples). */
class WishlistLinkTest {
    private val fixtures by lazy {
        val f = listOf("../../docs", "../docs", "docs").map { File("$it/assets/tools/wishlist.fixtures.json") }.first { it.isFile }
        Json.parseToJsonElement(f.readText()).jsonArray.map { it.jsonObject }
    }
    private fun JsonObject.s(k: String) = getValue(k).jsonPrimitive.content
    private fun entries(f: JsonObject) = f.getValue("records").jsonArray.map { it.jsonObject }.map { WishlistLink.Entry(it.s("title"), it.s("artist"), it.s("format"), it.s("year").toIntOrNull(), it.s("release").toLongOrNull(), it.s("note")) }
    private fun text(url: String) = java.util.zip.InflaterInputStream(java.util.Base64.getUrlDecoder().decode(url.substringAfter('#')).inputStream(), java.util.zip.Inflater(true)).readBytes().toString(Charsets.UTF_8)

    @Test fun theLinkIsTheOneThePageReads() {
        val f = fixtures[0]
        val b = WishlistLink.build(f.s("name"), entries(f)).single()
        assertEquals("${WishlistLink.BASE}#${f.s("fragment")}", b.url)
        assertEquals(3 to 3, b.included to b.total)
    }

    @Test fun aLongListTakesAsFewLinksAsFitAndLosesNothing() {
        val many = (1..400).map { WishlistLink.Entry("Record $it ${it * 7919 % 9973}", "Band ${it * 104729 % 99991}", "Vinyl, LP", 1950 + it % 70, 1_000_000L + it * 7919L) }
        val links = WishlistLink.build("Many", many)
        assertTrue(links.size > 1)
        assertTrue(links.all { it.url.substringAfter('#').length <= WishlistLink.MAX_FRAGMENT })
        assertEquals((1..400).toList(), links.flatMap { it.first..it.last })
        assertEquals("1\tW:2:${links.size}:${links[1].first}\t400\tMany", text(links[1].url).lines().first())
        assertEquals(many.map { it.title }, links.flatMap { l -> text(l.url).lines().drop(1).map { it.substringBefore('\t') } })
        // One more record would not have gone in the first link.
        assertTrue(WishlistLink.build("Many", many.take(links[0].included + 3)).size > 1)
    }

    @Test fun ofADiscogsRecordOnlyWhatTheListShows() {
        val item = Discogs.Item(42, "Harbour\tLights\n", "North Pier", 1984, thumb = "https://img.example/x.jpg", formats = listOf("Vinyl", "LP", "Album"), instance = 9, folder = 3)
        val t = text(WishlistLink.build("L", listOf(WishlistLink.of(item))).single().url)
        assertEquals("1\tW\t1\tL\nHarbour Lights\tNorth Pier\tVinyl, LP\t1984\t42", t)
        assertFalse("img.example" in t)
    }

    @Test fun nothingToShareNoLink() {
        assertTrue(WishlistLink.build("L", emptyList()).isEmpty())
        assertTrue(WishlistLink.build("L", listOf(WishlistLink.Entry(" \t"))).isEmpty())
    }
}
