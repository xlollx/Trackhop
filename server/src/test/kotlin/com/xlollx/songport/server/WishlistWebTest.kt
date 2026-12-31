package com.xlollx.songport.server

import com.xlollx.songport.sync.Discogs
import com.xlollx.songport.sync.Records
import com.xlollx.songport.sync.WishlistLink
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream

/** The wantlist as a link to trackhop.org/wishlist: the My records page, the API, the command line, the assistants. */
class WishlistWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var data: File
    private lateinit var f: PhoneFixture

    @Before fun start() {
        data = tmp.newFolder("data"); f = PhoneFixture(data).settled(); LocalKey.write(data, f.base.substringAfterLast(':').toInt())
        Records.saveToken(f.env, "TOKEN")
        keep(Discogs.Item(42, "Harbour Lights", "North Pier", 1984, formats = listOf("Vinyl", "LP", "Album")), Discogs.Item(7, "Blue \"Kettle\"", "Mira Holt"))
    }
    @After fun stop() { f.close(); LocalKey.reset() }

    private fun keep(vararg items: Discogs.Item) = Discogs.keep(f.env, Discogs.Wantlist("tester", items.toList(), at = System.currentTimeMillis()))
    private fun cli(vararg args: String): Pair<Int, String> {
        val out = ByteArrayOutputStream()
        val code = PrintStream(out, true, "UTF-8").let { Cli.run(args.toList(), emptyMap(), it, it) { data } }
        return code to out.toString("UTF-8").trim()
    }
    private fun link(name: String, vararg e: WishlistLink.Entry) = WishlistLink.build(name, e.toList()).single().url
    private val lights = WishlistLink.Entry("Harbour Lights", "North Pier", "Vinyl, LP", 1984, 42)
    private val kettle = WishlistLink.Entry("Blue \"Kettle\"", "Mira Holt", release = 7)

    @Test fun thePageGivesTheLinkWithTheNameTyped() {
        assertTrue(link("Records I'd like", lights, kettle) in f.get("/tools/myrecords?kind=wantlist").body())
        assertTrue(link("For <Mira>", lights, kettle) in f.get("/tools/myrecords?kind=wantlist&share=1&name=For+%3CMira%3E").body())
        assertFalse("<Mira>" in f.get("/tools/myrecords?kind=wantlist&share=1&name=For+%3CMira%3E").body())
        keep()
        assertFalse(WishlistLink.BASE in f.get("/tools/myrecords?kind=wantlist").body())
    }

    @Test fun theCommandLineTheApiAndTheAssistants() {
        assertEquals(0 to link("Records I'd like", lights, kettle), cli("my-records", "link"))
        assertEquals(0 to link("Mine", kettle), cli("my-records", "link", "7", "--name", "Mine"))
        assertEquals("not on the wantlist", 1, cli("my-records", "link", "8").first)
        assertEquals(1, cli("my-records", "link", "seven").first)
        val r = Json.parseToJsonElement(cli("my-records", "link", "--json").second).jsonObject
        assertEquals("2", r["links"]!!.jsonArray.single().jsonObject["records"]!!.jsonPrimitive.content)
        val args = buildJsonObject { put("releases", buildJsonArray { add("42") }); put("name", "Mine") }
        val (ok, said) = Mcp.run(Cli.Client(f.base, Api.newToken(f.env)), Mcp.callFor("wishlist_link", args))
        assertTrue(said, ok && link("Mine", lights) in said)
        assertFalse("no drawing for who only reads", "<svg" in said)
    }
}
