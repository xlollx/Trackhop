package com.xlollx.songport.diy

import com.xlollx.songport.diy.RecipeFormat.Reason
import com.xlollx.songport.diy.RecipeFormat.Reason.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A recipe comes from a guide, a backup, a file somebody was sent: whatever is not exactly format 1 is refused, whole, with the reason. */
class RecipeFormatTest {
    private val good = FakeSite.RECIPE
    private val api = "https://api.musicablu.example"

    /** [good] with [from], which it must have, as [to]. */
    private fun with(from: String, to: String): String { assertTrue("the recipe has no $from", from in good); return good.replaceFirst(from, to) }

    private fun refused(reason: Reason, text: String, where: String? = null) {
        try { RecipeFormat.read(text) } catch (e: RecipeFormat.Refused) {
            assertEquals(text.take(300), reason, e.reason)
            if (where != null) assertEquals(where, e.where)
            return
        }
        fail("not refused ($reason): ${text.take(300)}")
    }

    @Test fun theDesignsExampleIsReadAndWrittenBackTheSame() {
        val r = RecipeFormat.read(good)
        assertEquals("Musica Blu", r.name)
        assertEquals(listOf("api.musicablu.example", "www.musicablu.example"), r.site.hosts)
        assertEquals(Paging.Offset(50, JsonPath.parse("$.total")), r.playlists.map.paging)
        assertEquals(listOf(RowField.ID, RowField.TITLE, RowField.ARTISTS, RowField.ALBUM, RowField.DURATION_MS, RowField.ISRC, RowField.ENTRY), r.tracks.map.fields.keys.toList())
        assertEquals(mapOf("me.1" to "u-4711"), r.local)
        assertNull(r.liked)
        val text = RecipeFormat.write(r)
        assertEquals(r, RecipeFormat.read(text))
        assertEquals("one text for one recipe", text, RecipeFormat.write(RecipeFormat.read(text)))
    }

    @Test fun theOrderOfTheFieldsAndTheSpacesDoNotMatter() {
        val other = with("""["www.musicablu.example", "api.musicablu.example"]""", """["api.musicablu.example",   "www.musicablu.example"]""")
            .replace("""["authorization", "x-csrf-token"]""", """["x-csrf-token", "authorization"]""")
        assertEquals(RecipeFormat.write(RecipeFormat.read(good)), RecipeFormat.write(RecipeFormat.read(other)))
    }

    // ------------------------------------------------------------------ songs that come as codes

    /** [good] with its songs as codes, and [details] for the rest. */
    private fun codes(details: String, fields: String = """{"id": "."}""") = good.replace(Regex(""""fields": \{"id": "node.id".*?\},""")) { """"fields": $fields, "details": $details,""" }.also { assertTrue(details in it) }
    private val more = """{"request": {"method": "GET", "url": "$api/songs?ids={ids}&list={playlist.id}&u={me.1}"}, "batch": 50, "list": "$.songs", "fields": {"id": "id", "title": "t", "artists": "by"}}"""
    private fun path(p: String) = JsonPath.parse(p)!!

    @Test fun theSongsBehindTheCodesAreReadAndWrittenBack() {
        val r = RecipeFormat.read(codes(more))
        assertEquals(Details(path("$.songs"), mapOf(RowField.ID to path("id"), RowField.TITLE to path("t"), RowField.ARTISTS to path("by")),
            CallTemplate(CallTemplate.Method.GET, "$api/songs?ids={ids}&list={playlist.id}&u={me.1}"), 50), r.tracks.details)
        assertEquals(JsonPath.ROW, r.tracks.map.fields[RowField.ID])
        assertEquals("all three are shown before a recipe from a file is allowed", listOf(r.playlists.request, r.tracks.request, r.tracks.details!!.request), r.calls)
        val beside = """{"list": "$.included", "fields": {"id": "id", "title": "a.t", "durationText": "a.d"}}"""
        for (t in listOf(
            codes(more), codes(beside), codes(more, """{"id": "track_id", "title": "t", "entry": "e"}"""),
            codes(more.replace(""""batch": 50""", """"batch": 1, "join": "repeat"""")), codes(more.replace(""""batch": 50""", """"batch": 200, "join": " """")),
            codes("""{"request": {"method": "POST", "url": "$api/songs", "json": {"query": "query Songs(${'$'}ids: [Int]) { songs(ids: ${'$'}ids) { id } }", "ids": "{ids#}"}}, "batch": 5, "list": "$", "fields": {"id": "id", "title": "t", "durationMs": "d"}}"""),
        )) {
            val one = RecipeFormat.read(t)
            assertEquals(one, RecipeFormat.read(RecipeFormat.write(one)))
        }
        assertEquals("what is at its default is not written", RecipeFormat.write(r), RecipeFormat.write(RecipeFormat.read(codes(more.replace(""""batch": 50""", """"batch": 50, "join": ","""")))))
    }

    @Test fun theCallForTheSongsIsHeldToTheSameRules() {
        val at = "read.tracks.details"
        fun no(reason: Reason, from: String, to: String, where: String? = null) { assertTrue(from, from in more); refused(reason, codes(more.replace(from, to)), where) }
        for (u in listOf("https://evil.example/songs?ids={ids}", "http://api.musicablu.example/songs?ids={ids}", "https://{ids}.musicablu.example/", "https://api.musicablu.example@evil.example/{ids}", "https://192.168.1.1/{ids}"))
            no(ADDRESS, "$api/songs?ids={ids}&list={playlist.id}&u={me.1}", u, "$at.request.url")
        no(PLACEHOLDER, "{ids}", "1", "$at.request")
        for (p in listOf("{me.2}", "{offset}", "{page}", "{cursor}", "{playlist.x1}")) no(PLACEHOLDER, "{me.1}", p, "$at.request")
        for (b in listOf("0", "201", "\"50\"", "-1", "null")) no(VALUE, """"batch": 50""", """"batch": $b""", "$at.batch")
        no(MISSING, """"batch": 50, """, "", "$at.batch")
        no(VALUE, """"batch": 50""", """"batch": 50, "join": "+"""", "$at.join")
        // Written once for each code, a code has to be a whole parameter.
        for (u in listOf("/songs/{ids}", "/songs?q=id:{ids}", "/songs?id={ids}&q=x{ids}", "/songs?v=%22{ids}%22"))
            refused(VALUE, codes(more.replace("/songs?ids={ids}", u + if ('?' in u) "" else "?a=1").replace(""""batch": 50""", """"batch": 50, "join": "repeat"""")), "$at.join")
        no(UNKNOWN_FIELD, """"batch": 50""", """"batch": 50, "script": "x"""", at)
        no(UNKNOWN_FIELD, """"title": "t"""", """"title": "t", "entry": "e"""", "$at.fields")
        no(MISSING, """"id": "id", """, "", "$at.fields.id")
        no(MISSING, """"title": "t", """, "", "$at.fields.title")
        no(MISSING, """, "artists": "by"""", "", "$at.fields.artists")
        no(PATH, """"id": "id"""", """"id": "."""", "$at.fields.id")
        no(PATH, """"list": "$.songs"""", """"list": "$.songs[*]"""", "$at.list")
        // Beside the codes there is no batch; and codes alone, without their songs, are nothing to read.
        refused(UNKNOWN_FIELD, codes("""{"batch": 5, "list": "$.x", "fields": {"id": "id", "title": "t", "artists": "a"}}"""), at)
        refused(PATH, codes(more).replace(""", "details": $more""", "").replace("""{"id": "."}""", """{"id": ".", "title": "t", "artists": "a"}"""), "read.tracks.fields.id")
        refused(MISSING, codes(more).replace(""", "details": $more""", "").replace("""{"id": "."}""", """{"id": "x"}"""), "read.tracks.fields.title")
        refused(PATH, codes(more, """{"id": "x", "title": "."}"""), "read.tracks.fields.title")
        refused(PLACEHOLDER, good.replace("{playlist.id}", "{ids}"), "read.tracks.request")
        refused(UNKNOWN_FIELD, with(""""fields": {"id": "id", "name": "title", "count": "trackCount"},""", """"fields": {"id": "id", "name": "title"}, "details": $more,"""), "read.playlists")
    }

    @Test fun aFieldItDoesNotKnowRefusesTheWholeRecipe() {
        refused(UNKNOWN_FIELD, with(""""country": "IT",""", """"country": "IT", "script": "alert(1)","""), "")
        refused(UNKNOWN_FIELD, with(""""desktop": true""", """"desktop": true, "proxy": "x""""), "site")
        refused(UNKNOWN_FIELD, with(""""cookies": true""", """"cookies": true, "values": {"authorization": "Bearer x"}"""), "session")
        refused(UNKNOWN_FIELD, with(""""maxCallsPerRun": 400""", """"maxCallsPerRun": 400, "parallel": 9"""), "pace")
        refused(UNKNOWN_FIELD, with(""""method": "GET",""", """"method": "GET", "headers": {"cookie": "a=b"},"""), "read.playlists.request")
        refused(UNKNOWN_FIELD, with(""""count": "trackCount"""", """"count": "trackCount", "owner": "o""""), "read.playlists.fields")
        refused(UNKNOWN_FIELD, with(""""size": 50,""", """"size": 50, "until": "x","""), "read.playlists.paging")
        refused(UNKNOWN_FIELD, with(""""me.1": "u-4711"""", """"me.1": "u-4711", "password": "x""""), "local")
        refused(UNKNOWN_FIELD, with(""""name": "title", "count"""", """"title": "title", "name": "title", "count""""), "read.playlists.fields")
    }

    @Test fun whatIsMissingIsSaid() {
        refused(MISSING, with(""""name": "Musica Blu",""", ""), "name")
        refused(MISSING, with(""""list": "$.items",""", ""), "read.playlists.list")
        refused(MISSING, with(""""id": "id", """, ""), "read.playlists.fields.id")
        refused(MISSING, with(""""title": "node.title",""", ""), "read.tracks.fields.title")
        // A title alone finds the wrong song: the artist or the length has to be there.
        refused(MISSING, with(""""artists": "node.artists[*].name",""", "").replace(""""durationMs": "node.duration",""", ""), "read.tracks.fields.artists")
    }

    @Test fun aValueOfAnotherKindIsRefused() {
        refused(VALUE, with(""""size": 50""", """"size": "50""""), "read.playlists.paging.size")
        for (n in listOf("50.0", "5e1", "-1", "0", "050", "99999999999", "true", "null", "[50]"))
            refused(if (n == "050") NOT_JSON else VALUE, with(""""size": 50""", """"size": $n"""))
        refused(VALUE, with(""""desktop": true""", """"desktop": "true""""), "site.desktop")
        refused(VALUE, with(""""cookies": true""", """"cookies": 1"""), "session.cookies")
        refused(VALUE, with(""""name": "Musica Blu"""", """"name": 7"""), "name")
        refused(VALUE, with(""""format": 1""", """"format": "1""""), "format")
        refused(VALUE, with(""""everyMs": 1200""", """"everyMs": 10"""), "pace.everyMs")
        refused(VALUE, with(""""maxCallsPerRun": 400""", """"maxCallsPerRun": 4000"""), "pace.maxCallsPerRun")
        refused(VALUE, with(""""country": "IT"""", """"country": "it""""), "country")
        refused(VALUE, with(""""method": "GET"""", """"method": "PUT""""), "read.playlists.request.method")
        refused(VALUE, with(""""method": "GET"""", """"method": "get""""), "read.playlists.request.method")
        refused(VALUE, with(""""method": "POST"""", """"method": "GET""""), "read.tracks.request")
        refused(VALUE, """["not", "an", "object"]""", "")
        refused(VALUE, with(""""isrc": "node.isrc"""", """"isrc": "node.isrc", "durationSec": "node.duration""""), "read.tracks.fields.durationSec")
    }

    @Test fun namesAreLettersDigitsAndSpaces() {
        for (n in listOf("Musica Blu", "Музыка", "音楽の森", "Radio 24", "نغم")) assertTrue(n, RecipeFormat.isName(n))
        for (n in listOf("", " ", " a", "a ", "a  b", "a\nb", "a\u202Eb", "a\u200Bb", "<b>a</b>", "a/b", "a.b", "a%1\$s", "a{b}", "\uD83C\uDFB7", "a\uD800", "x".repeat(41))) assertFalse(n, RecipeFormat.isName(n))
        refused(VALUE, with("Musica Blu", "Musica\\u202EBlu"), "name")
    }

    @Test fun aHostIsAWholeNameOnTheInternet() {
        for (h in listOf("musicablu.example", "api.musicablu.example", "xn--msica-4ua.example", "a-b.co.uk")) assertTrue(h, RecipeFormat.isHost(h))
        val tricks = listOf(
            "", "example", "localhost", "a.localhost", "nas.local", "router.lan", "x.home.arpa", "x.internal", "x.corp", "fritz.box", "127.0.0.1", "192.168.1.5", "10.0.0.1", "0x7f.1", "2130706433", "127.1",
            "[::1]", "::1", "musicablu.example.", ".musicablu.example", "musicablu..example", "MusicaBlu.example", "müsica.example", "ｍusica.example", "user@musicablu.example", "musicablu.example:8443",
            "musicablu.example/x", "*.musicablu.example", "-a.example", "a-.example", "a_b.example", "musicablu.example\\u0000", " musicablu.example", "${"a".repeat(64)}.example", "x.onion", "x.test\\n",
        )
        for (h in tricks) refused(if (h.isEmpty() || "\\u0000" in h || "\\n" in h) VALUE else HOST, with(""""www.musicablu.example", """, """"www.musicablu.example", "$h", """))
        refused(VALUE, with(""""hosts": ["www.musicablu.example", "api.musicablu.example"]""", """"hosts": []"""), "site.hosts")
        refused(VALUE, with(""""hosts": [""", """"hosts": ["www.musicablu.example", """), "site.hosts")
        refused(VALUE, with(""""hosts": [""", """"hosts": [${(1..12).joinToString("") { "\"h$it.example\", " }}"""), "site.hosts")
    }

    @Test fun anAddressGoesToOneOfTheHostsWhoeverReadsIt() {
        for (u in listOf(
            "http://api.musicablu.example/", "ftp://api.musicablu.example/", "//api.musicablu.example/", "javascript:alert(1)", "https:/api.musicablu.example/", "https:api.musicablu.example",
            "https://evil.example/", "https://api.musicablu.example.evil.example/", "https://user@api.musicablu.example/", "https://api.musicablu.example@evil.example/", "https://user:pw@api.musicablu.example/",
            "https://api.musicablu.example:443/", "https://api.musicablu.example:8443/", "https://api.musicablu.example./", "https://API.musicablu.example/", "https://api.musicablu.example%2eevil.example/",
            "https://api.musicablu.example\\\\@evil.example/", "https://evil.example\\\\.musicablu.example/", "https://evil.example#@api.musicablu.example/", "https://evil.example?@api.musicablu.example/",
            "https://api。musicablu.example/", "https://192.168.1.1/", "https://3232235777/", "https://[::1]/", "https://localhost/", " https://api.musicablu.example/", "https://api.musicablu.example/a b",
            "https://api.musicablu.example/../x", "https://api.musicablu.example/a/%2e%2E/x", "https://api.musicablu.example/./x",
        )) refused(ADDRESS, with("$api/graphql", u), "read.tracks.request.url")
        refused(ADDRESS, with("$api/graphql", "$api/graphql#x"), "read.tracks.request.url")
        refused(ADDRESS, with("https://www.musicablu.example/library", "https://www.evil.example/library"), "site.start")
    }

    @Test fun aPlaceholderNeverStandsInTheNameOfTheSite() {
        for (u in listOf("https://{playlist.id}/graphql", "https://{playlist.id}.musicablu.example/graphql", "https://api.musicablu.example{playlist.id}/graphql", "https://api.musicablu.example:{playlist.id}/x", "{playlist.id}", "https://{playlist.id}@api.musicablu.example/"))
            refused(ADDRESS, with("$api/graphql", u), "read.tracks.request.url")
    }

    @Test fun onlyPlaceholdersThatHaveSomethingToPutThere() {
        for (p in listOf("{query}", "{name}", "{track.id}", "{playlist.title}", "{playlist.x1}", "{me.2}", "{me.0}", "{offset}", "{page}", "{cursor }", "{}", "{{cursor}}", "{offset+1}", "{", "}", "{constructor}"))
            refused(PLACEHOLDER, with("$api/graphql", "$api/graphql?a=$p"))
        for (p in listOf("{query}", "{offset}", "{page#}", "{cursor#}", "{track.id}", "a {playlist.zzz} b", "{me.3}"))
            refused(PLACEHOLDER, with(""""operationName": "PlaylistTracks"""", """"operationName": "$p""""))
        // Nothing in the request changes from a page, or from a playlist, to the next: it would read the same one for ever.
        refused(PLACEHOLDER, with("&offset={offset}", ""), "read.playlists.request")
        refused(PLACEHOLDER, with(""""after": "{cursor}"""", """"after": null"""), "read.tracks.request")
        refused(PLACEHOLDER, with(""""id": "{playlist.id}"""", """"id": "7""""), "read.tracks.request")
        // In the middle of a text the first page has no cursor to give, unless the recipe says one.
        refused(PLACEHOLDER, with(""""after": "{cursor}"""", """"after": null""").replace("$api/graphql", "$api/graphql/{cursor}"), "read.tracks.request")
        RecipeFormat.read(with(""""after": "{cursor}"""", """"after": null""").replace("$api/graphql", "$api/graphql/{cursor}").replace(""""kind": "cursor",""", """"kind": "cursor", "first": "0","""))
    }

    @Test fun aGraphqlQueryKeepsItsBraces() {
        val r = RecipeFormat.read(with(""""operationName": "PlaylistTracks",""", """"query": "query P(${'$'}id: ID!) { playlist(id: ${'$'}id) { tracks { pageInfo{cursor} edges{offset} } } }","""))
        assertTrue(RecipeFormat.write(r), "pageInfo{cursor}" in RecipeFormat.write(r))
    }

    @Test fun headersThatAreTheConnectionsOwnAreNeverNamed() {
        for (h in listOf("cookie", "set-cookie", "host", "content-length", "transfer-encoding", "connection", "proxy-authorization", "sec-fetch-site", "origin", "referer", "user-agent", "x-forwarded-for", "Authorization", "x csrf", "x:y", "x\\r\\ny", "-x", "", "x_y", "ü"))
            refused(if (h.isEmpty() || "\\r" in h) VALUE else HEADER, with(""""x-csrf-token"""", """"$h""""))
        refused(VALUE, with(""""x-csrf-token"""", """"authorization""""), "session.headers")
        refused(VALUE, with(""""x-csrf-token"""", (1..12).joinToString(", ") { "\"x-h$it\"" }), "session.headers")
    }

    @Test fun pathsAreNamesAndIndexesAndNothingElse() {
        for (p in listOf("items", "$..items", "$.items[?(@.x)]", "$.items[-1]", "$.items[0:3]", "$['items']", "$.items[*]", "$.", "$.a b", "$.items()", "$.items[01]", "$.${"a.".repeat(20)}b"))
            refused(PATH, with(""""list": "$.items"""", """"list": "$p""""), "read.playlists.list")
        for (p in listOf("$.id", "[0].id", "id[*]", ".id", "id.", "a..b")) refused(PATH, with(""""fields": {"id": "id"""", """"fields": {"id": "$p""""), "read.playlists.fields.id")
    }

    @Test fun tooLongTooDeepOrTwice() {
        refused(TOO_LONG, good + " ".repeat(RecipeLimits.MAX_CHARS))
        refused(NOT_JSON, with(""""extensions": {""", """"deep": ${"[".repeat(5_000)}${"]".repeat(5_000)}, "extensions": {"""))
        refused(NOT_JSON, with(""""extensions": {""", """"deep": ${"{\"a\":".repeat(100)}1${"}".repeat(100)}, "extensions": {"""))
        refused(NOT_JSON, with(""""name": "Musica Blu",""", """"name": "Musica Blu", "name": "Altra","""))
        refused(NOT_JSON, with(""""format": 1,""", """"format": 1,,"""))
        refused(NOT_JSON, "")
        refused(NOT_JSON, with(""""format": 1,""", """"format": 1, /* a comment */"""))
    }

    @Test fun oneMadeByANewerTrackhopIsToldApart() {
        refused(NEWER, """{"format": 2, "anything": ["goes"]}""", "format")
        refused(NEWER, with(""""kind": "offset"""", """"kind": "scroll""""), "read.playlists.paging.kind")
        refused(NEWER, with(""""list": "$.items",""", """"answer": "html", "list": "$.items","""), "read.playlists.answer")
        refused(NEWER, with(""""write": {}""", """"write": {"add": {}}"""), "write")
    }

    @Test fun aRefusalSaysNothingOfTheRecipe() {
        for (t in listOf(with(""""desktop": true""", """"secret-field-4711": true"""), with("www.musicablu.example/library", "evil-4711.example/x"), with(""""x-csrf-token"""", """"cookie-4711 x""""), with("Musica Blu", "a\\u0001-4711"))) {
            val e = runCatching { RecipeFormat.read(t) }.exceptionOrNull()!!
            assertFalse(e.message, "4711" in e.message!! || "musicablu" in e.message!!)
        }
    }

    @Test fun whatIsBuiltInCodeIsHeldToTheSameRules() {
        val r = FakeSite.recipe
        assertNull(RecipeFormat.refusal(r))
        assertEquals(HOST, RecipeFormat.refusal(r.copy(site = r.site.copy(hosts = r.site.hosts + "192.168.1.1")))!!.reason)
        assertEquals(VALUE, RecipeFormat.refusal(r.copy(name = "a/b"))!!.reason)
        assertEquals(PLACEHOLDER, RecipeFormat.refusal(r.copy(local = emptyMap()))!!.reason)
    }

    @Test fun likedSongsHaveNoPlaylistToAskOf() {
        val liked = """"liked": {"request": {"method": "GET", "url": "$api/likes?page={page}"}, "list": "$.songs", "fields": {"id": "id", "title": "t", "artists": "a"}, "paging": {"kind": "page", "first": 0, "size": 20}},"""
        val r = RecipeFormat.read(with(""""read": {""", """"read": {$liked"""))
        assertEquals(Paging.Page(0, 20), r.liked!!.map.paging)
        assertEquals(r, RecipeFormat.read(RecipeFormat.write(r)))
        refused(PLACEHOLDER, with(""""read": {""", """"read": {$liked""").replace("likes?page", "likes?p={playlist.id}&page"), "read.liked.request")
    }
}
