package com.xlollx.songport.diy

import com.xlollx.songport.net.parseJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** What a value from an answer can do in the next call: be a value, and nothing more. */
class PlaceholderTest {
    private val base = "https://api.musicablu.example"
    private fun values(cursor: String? = null, id: String = "p1", offset: Int = 0) =
        Placeholder.Values(offset, 2, cursor, mapOf(RowField.ID to id, RowField.X1 to "a b"), mapOf("me.1" to "u/1"))

    private fun url(t: String, v: Placeholder.Values = values()) = Placeholder.url("$base$t", v)

    @Test fun anAddressTakesThemEncoded() {
        assertEquals("$base/p/p1?x=a%20b&u=u%2F1&o=100&n=2", url("/p/{playlist.id}?x={playlist.x1}&u={me.1}&o={offset}&n={page}", values(offset = 100)))
        val hostile = "../../admin?x=1&y=2#z%2e\r\nHost: evil/é"
        assertEquals("$base/p/..%2F..%2Fadmin%3Fx%3D1%26y%3D2%23z%252e%0D%0AHost%3A%20evil%2F%C3%A9/tracks", url("/p/{playlist.id}/tracks", values(id = hostile)))
        for (id in listOf(".", "..")) try { url("/p/{playlist.id}/tracks", values(id = id)); fail(id) } catch (e: RecipeException) { assertEquals(RecipeException.Kind.CHANGED, e.kind) }
    }

    @Test fun theFirstPageHasNoCursor() {
        assertEquals("$base/t?limit=5", url("/t?limit=5&after={cursor}"))
        assertEquals("$base/t?limit=5&after=a%3D%3D", url("/t?limit=5&after={cursor}", values("a==")))
        val v = "/t?variables=%7B%22o%22%3A{offset}%2C%22after%22%3A%22{cursor}%22%7D"
        assertEquals("$base/t?variables=%7B%22o%22%3A0%2C%22after%22%3Anull%7D", url(v))
        assertEquals("$base/t?variables=%7B%22o%22%3A0%2C%22after%22%3A%22a%5C%22%2C%5C%22b%22%7D", url(v, values("a\",\"b")))
    }

    @Test fun aBodyTakesThemByKind() {
        val body = parseJson("""{"id": "{playlist.id}", "n": "{playlist.id#}", "o": "{offset}", "after": "{cursor}", "q": "{ a{cursor} b(id: \"{playlist.id}\") }", "keep": 7, "l": ["{me.1}", null, true]}""")
        assertEquals("""{"id":"12","n":12,"o":50,"after":null,"q":"{ a{cursor} b(id: \"12\") }","keep":7,"l":["u/1",null,true]}""", Placeholder.json(body, values(id = "12", offset = 50)).toString())
        // A value stays inside its quotes, in the body's own JSON and in a text that holds some.
        val hostile = "x\", \"admin\": \"1"
        assertEquals(hostile, (Placeholder.json(parseJson("""{"id": "{playlist.id}"}"""), values(id = hostile)) as kotlinx.serialization.json.JsonObject)["id"]!!.let { (it as kotlinx.serialization.json.JsonPrimitive).content })
        val inner = Placeholder.form(mapOf("v" to """{"id":"{playlist.id}","after":"{cursor}","o":{offset}}"""), values(id = hostile, offset = 3)).getValue("v")
        assertEquals("""{"id":"x\", \"admin\": \"1","after":null,"o":3}""", inner)
        assertEquals("""{"after":"c1"}""", Placeholder.form(mapOf("v" to """{"after":"{cursor}"}"""), values("c1")).getValue("v"))
        try { Placeholder.json(parseJson("""{"n": "{playlist.id#}"}"""), values(id = "1e9")); fail() } catch (e: RecipeException) { assertEquals(RecipeException.Kind.CHANGED, e.kind) }
    }

    private fun ids(vararg codes: String, join: Details.Join = Details.Join.COMMA) = Placeholder.Values(playlist = mapOf(RowField.ID to "p1"), ids = codes.toList(), join = join)

    @Test fun severalCodesInAnAddress() {
        assertEquals("$base/t?ids=1%2Ca%2Fb&x=1", url("/t?ids={ids}&x=1", ids("1", "a/b")))
        assertEquals("$base/t/1%7C2?q=id%3A1%7C2".replace("%3A", ":"), url("/t/{ids}?q=id:{ids}", ids("1", "2", join = Details.Join.PIPE)))
        assertEquals("$base/t?id=1&id=a%26b&x=1", url("/t?id={ids}&x=1", ids("1", "a&b", join = Details.Join.REPEAT)))
        assertEquals("$base/t?v=%7B%22ids%22:%5B%22a%5C%22%2C%5C%22b%22%2C%222%22%5D%7D", url("/t?v=%7B%22ids%22:%22{ids}%22%7D", ids("a\",\"b", "2")))
        for (hostile in listOf("1,2", ",")) try { url("/t?ids={ids}", ids("0", hostile)); fail(hostile) } catch (e: RecipeException) { assertEquals(RecipeException.Kind.CHANGED, e.kind) }
        assertEquals("beside nothing else it may hold a comma", "$base/t?id=1%2C2", url("/t?id={ids}", ids("1,2", join = Details.Join.REPEAT)))
    }

    @Test fun severalCodesInABody() {
        val body = parseJson("""{"ids": "{ids}", "n": "{ids#}", "v": "{\"ids\":\"{ids}\",\"n\":\"{ids#}\"}", "list": "{playlist.id}"}""")
        assertEquals("""{"ids":["1","22"],"n":[1,22],"v":"{\"ids\":[\"1\",\"22\"],\"n\":[1,22]}","list":"p1"}""", Placeholder.json(body, ids("1", "22")).toString())
        try { Placeholder.json(body, ids("x")); fail() } catch (e: RecipeException) { assertEquals(RecipeException.Kind.CHANGED, e.kind) }
        assertEquals(mapOf("ids" to "1;22"), Placeholder.form(mapOf("ids" to "{ids}"), ids("1", "22", join = Details.Join.SEMICOLON)))
    }

    @Test fun aFormLeavesOutAnEmptyCursor() {
        assertEquals(mapOf("a" to "1"), Placeholder.form(mapOf("a" to "1", "c" to "{cursor}"), values()))
        assertEquals(mapOf("a" to "p1", "c" to "x"), Placeholder.form(mapOf("a" to "{playlist.id}", "c" to "{cursor}"), values("x")))
    }

    @Test fun aCursorInsideAWholeAddress() {
        assertEquals("a b=", Placeholder.parameter("https://evil.example/x?y=1&after=a%20b%3D#z", "after"))
        assertEquals(null, Placeholder.parameter("https://evil.example/x?y=1", "after"))
    }

    @Test fun nothingOfAnAnswerIsAPlaceholderAgain() {
        assertTrue(url("/p/{playlist.id}", values(id = "{me.1}")).endsWith("/p/%7Bme.1%7D"))
        assertEquals("""{"id":"{me.1}"}""", Placeholder.json(parseJson("""{"id":"{playlist.id}"}"""), values(id = "{me.1}")).toString())
    }
}
