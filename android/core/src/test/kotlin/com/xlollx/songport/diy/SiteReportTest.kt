package com.xlollx.songport.diy

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.net.parseJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URLDecoder

/** The text a user sends to a public page: whatever a site or a user puts wherever it can be put, none of it is there. */
class SiteReportTest {
    /** What must never leave, of every sort. None of it is a word of the report's own. */
    private val secrets = listOf(
        "anna.ferri@mail.example", "anna", "Ferri", "AnnaFerri", "anna_ferri", "u-4711", "4711", "39", "1987", "+393331234567", "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiI0NzExIn0.x7Qk2",
        "a1b2c3d4e5f60718293a4b5c6d7e8f90", "deadbeefcafe", "Bearer blu-1", "Summer at Anna's", "Notte d'estate", "Харбин", "max", "toby", "sessionxyz", "playlist-anna", "me.anna", "AbCdEfGhIjKlMnOpQrSt",
    )

    /** Quoted or not, whole or in a piece: what a reader could find. Figures as a whole number only: 39 is in no other. */
    private fun holds(text: String, secret: String): Boolean =
        if (secret.all { it.isDigit() }) Regex("(?<![0-9])$secret(?![0-9])").containsMatchIn(text) else text.contains(secret, ignoreCase = true) || secret.split(Regex("[^\\p{L}\\p{N}]+")).any { it.length > 3 && it.lowercase() !in setOf("playlist", "summer", "mail", "example", "bearer") && text.contains(it, ignoreCase = true) }

    private val api = "https://api.musicablu.example"
    private fun path(s: String) = JsonPath.parse(s)!!
    private fun get(url: String) = CallTemplate(CallTemplate.Method.GET, url)
    private fun post(json: String) = CallTemplate(CallTemplate.Method.POST, "$api/graphql", parseJson(json))

    // ------------------------------------------------------------------ a site that works

    @Test fun howTheMadeUpSiteIsMade() {
        val r = SiteReport.of(FakeSite.recipe, "2.5.0")
        assertEquals(File("src/test/resources/diy/site-report.txt").readText().trimEnd(), r.text)
        for (of in listOf("Musica Blu", "4711", "9f2c", "IT\"")) assertFalse(of, of in r.text)
        assertEquals("musicablu.example", r.site)
        assertEquals("trackhop-musicablu.example.txt", r.fileName)
        // The form opens with the very text that was shown.
        val url = r.issueUrl!!
        assertTrue(url.startsWith("https://github.com/xlollx/Trackhop/issues/new?template=site_report.yml&title=How+musicablu.example+is+made&report="))
        assertEquals(r.text, URLDecoder.decode(url.substringAfter("&report="), "UTF-8"))
        assertFalse("report=" in r.emptyIssueUrl)
        // GitHub shows a form of .github to everybody who opens an issue: this one waits in docs-dev while the feature is off, and goes there with the switch.
        val shown = File("../../.github/ISSUE_TEMPLATE/${SiteReport.TEMPLATE}")
        val waiting = File("../../docs-dev/site_report.issue-template.yml")
        assertEquals("the form is in everybody's list only with the switch on: git mv", listOf(DiySwitch.ON, !DiySwitch.ON), listOf(shown.exists(), waiting.exists()))
        assertTrue("the form has the field the text goes in", (if (DiySwitch.ON) shown else waiting).readText().let { "id: report" in it })
    }

    /** Each secret in each place a recipe has, one at a time: the format itself would refuse many of these, and the report does not count on it. */
    @Test fun nothingComesOutOfAnyPlaceOfARecipe() {
        val r = FakeSite.recipe
        fun name(s: String) = JsonPath.of(listOf(JsonPath.Name("data"), JsonPath.Name(s), JsonPath.Name("items")), true)
        fun inRow(s: String) = JsonPath.of(listOf(JsonPath.Name(s), JsonPath.Name("title")), false)
        fun tracks(q: CallTemplate) = r.copy(tracks = r.tracks.copy(request = q))
        fun map(change: (ListMap) -> ListMap) = r.copy(tracks = r.tracks.copy(map = change(r.tracks.map)))
        fun paging(p: Paging) = map { it.copy(paging = p) }
        val cursor = r.tracks.map.paging as Paging.Cursor
        var tried = 0
        // The recipe's own text does hold what is the user's: it is not what is sent.
        assertTrue(holds(RecipeFormat.write(r), "u-4711"))
        for (s in secrets) {
            val q = JsonPrimitive(s).toString()
            val e = Placeholder.encoded(s)
            val places: Map<String, Recipe?> = mapOf(
                "name" to r.copy(name = s), "country" to r.copy(country = s), "local" to r.copy(local = mapOf("me.1" to s)),
                "start path" to r.copy(site = r.site.copy(start = "https://www.musicablu.example/$e/library")), "start query" to r.copy(site = r.site.copy(start = "https://www.musicablu.example/library?user=$e")),
                "start fragment" to r.copy(site = r.site.copy(start = "https://www.musicablu.example/library#/$e")),
                "host" to s.lowercase().takeIf { RecipeFormat.isHost("$it.musicablu.example") }?.let { r.copy(site = r.site.copy(hosts = r.site.hosts + "$it.musicablu.example")) },
                "call's host" to s.lowercase().takeIf { RecipeFormat.isHost("$it.musicablu.example") }?.let { tracks(get("https://$it.musicablu.example/tracks")) },
                "header" to r.copy(session = Recipe.Session(true, listOf("x-$s-token", s))),
                "path" to tracks(get("$api/v2/users/$e/tracks")), "path beside a placeholder" to tracks(get("$api/v2/$e{playlist.id}$e")), "path as it is" to tracks(get("$api/v2/$s")),
                "parameter" to tracks(get("$api/v2/tracks?$e=1")), "value" to tracks(get("$api/v2/tracks?q=$e")), "value of a size" to tracks(get("$api/v2/tracks?limit=${e}0000")), "value of an id" to tracks(get("$api/v2/tracks?id=$e")),
                "value of a kind" to tracks(get("$api/v2/tracks?type=$e")), "value among kinds" to tracks(get("$api/v2/tracks?fields=title,$e")), "value beside a placeholder" to tracks(get("$api/v2/tracks?id=$e:{playlist.id}")),
                "value without a name" to tracks(get("$api/v2/tracks?$e")), "JSON in a value" to tracks(get("$api/v2/tracks?variables=" + Placeholder.encoded("""{"id": $q, "offset": {offset}, $q: [$q]}"""))),
                "field of a body" to tracks(post("""{"variables": {$q: 1}}""")), "value of a body" to tracks(post("""{"variables": {"name": $q, "list": [$q, {"title": $q}]}}""")),
                "operation" to tracks(post("""{"operationName": $q}""")), "query" to tracks(post("""{"query": ${JsonPrimitive("query { user(id: $q) { name } }")}}""")), "hash" to tracks(post("""{"extensions": {"persistedQuery": {"sha256Hash": $q}}}""")),
                "JSON in a body" to tracks(post("""{"variables": ${JsonPrimitive("""{"user": $q, "page": {page}}""")}}""")), "number of a body" to s.toIntOrNull()?.let { tracks(post("""{"user": $it, "age": $it}""")) },
                "form's field" to tracks(CallTemplate(CallTemplate.Method.POST, "$api/tracks", form = mapOf(s to "1"))), "form's value" to tracks(CallTemplate(CallTemplate.Method.POST, "$api/tracks", form = mapOf("user" to s, "comment" to s))),
                "list" to name(s)?.let { p -> map { it.copy(list = p) } }, "field" to inRow(s)?.let { p -> map { it.copy(fields = it.fields + (RowField.TITLE to p)) } },
                "next" to name(s)?.let { paging(cursor.copy(next = it)) }, "more" to name(s)?.let { paging(cursor.copy(more = it)) }, "total" to name(s)?.let { paging(cursor.copy(total = it)) },
                "cursor's parameter" to paging(cursor.copy(param = s)), "first cursor" to paging(cursor.copy(first = s)),
                "liked" to r.copy(liked = ReadCall(get("$api/$e/liked?user=$e"), r.playlists.map)),
                "details" to r.copy(tracks = r.tracks.copy(details = Details(path("$.songs"), mapOf(RowField.ID to (inRow(s) ?: path("id"))), get("$api/$e/songs?key=$e&ids={ids}")))),
            )
            for ((where, one) in places) {
                val text = SiteReport.of(one ?: continue, "2.5.0").text
                assertFalse("\"$s\" as $where is in\n$text", holds(text, s))
                tried++
            }
            assertFalse("as the version", holds(SiteReport.of(r, s).text, s))
        }
        assertTrue("$tried", tried > 700)
    }

    /** A site that writes its session in its calls' addresses, seen by the guide: no recipe is made of it, and the report on it, or on a recipe that has one all the same, says none. */
    @Test fun aTokenInTheAddressesOfTheSitesOwnCalls() {
        val token = "SECRETTOKEN0123456789abcdef"; val key = "9f8e7d6c5b4a39281706f5e4d3c2b1a0"; val piece = "kQ7zRt2mWx9pLs4v"; val word = "qwertyuiopasdfgh"
        val site = FakeSite()
        site.playlist("pl-1001", "Rain", *Array(60) { "a$it" }); site.playlist("pl-1002", "Wind", "b1", "b2"); site.playlist("pl-1003", "Snow", "c1", "c2")
        val c = GuideCapture()
        fun asks(step: GuideStep, url: String, asShown: String, body: String? = null, sent: String? = body) {
            val a = kotlinx.coroutines.runBlocking { site.send(RecipeCall(DiyServices.TRIAL, setOf("api.musicablu.example"), if (body == null) "GET" else "POST", url, body)) }
            val k = "k${n++}"
            c.left(k, step); c.came(k, Captured(if (body == null) "GET" else "POST", asShown, setOf("authorization", "x-$word"), sent, a.code, "application/json", a.text, "https://www.musicablu.example/library?sid=$token"))
        }
        val tail = "access_token=$token&auth_key=$key&$word=1"
        asks(GuideStep.PLAYLISTS, "$api/v2/playlists?limit=50&offset=0", "$api/v2/s/$piece/playlists?limit=50&offset=0&$tail")
        for (after in listOf("null", "\"c50\"")) {
            fun body(more: String) = """{"operationName":"PlaylistTracks","query":"query PlaylistTracks { playlist }","variables":{"id":"pl-1001","after":$after$more}}"""
            asks(GuideStep.PLAYLIST, "$api/graphql", "$api/graphql?$tail", body(""), body(""","viewerKey":"$key","$word":"$piece","note":"$token""""))
        }
        for (f in listOf(c.playlists(), c.tracks())) assertEquals(NotFound.KEY, (f as Finding.None).why)
        val r = FakeSite.recipe.let { r -> r.copy(
            playlists = r.playlists.copy(request = r.playlists.request.copy(url = "$api/v2/s/$piece/playlists?limit=50&offset={offset}&$tail")),
            tracks = r.tracks.copy(request = r.tracks.request.copy(json = parseJson("""{"operationName":"PlaylistTracks","query":"query PlaylistTracks { playlist }","variables":{"id":"{playlist.id}","after":"{cursor}","viewerKey":"$key","$word":"$piece","note":"$token"}}"""))),
        ) }
        val recipe = RecipeFormat.write(r)
        for (s in listOf(token, key, piece, word)) {
            assertTrue("the recipe itself has \"$s\": it is no text to send", s in recipe)
            for (text in listOf(SiteReport.of(r, "2.5.0").text, c.report("2.5.0", start, GuideStep.PLAYLIST, r)!!.text, c.text(), c.text(GuideStep.PLAYLIST)))
                assertFalse("\"$s\" in\n$text", text.contains(s, ignoreCase = true))
        }
    }

    /** What reads from one site and asks another says so. */
    @Test fun everyHostUnderItsOwnSite() {
        val r = FakeSite.recipe.let { it.copy(site = it.site.copy(hosts = it.site.hosts + "cdn.elsewhere.example"), tracks = it.tracks.copy(request = get("https://api.third.example/c?t={playlist.id}"))) }
        assertEquals(
            """{"musicablu.example":["api.musicablu.example","www.musicablu.example"],"third.example":["api.third.example"],"elsewhere.example":["cdn.elsewhere.example"]}""",
            (parseJson(SiteReport.of(r, "2.5.0").text) as JsonObject)["hosts"].toString(),
        )
    }

    /** The parts of a site's name that are a person's: under a host that many share, and under a site of four letters. */
    @Test fun aHostWithAPersonInIt() {
        fun hosts(vararg h: String) = SiteReport.of(FakeSite.recipe.let { r -> r.copy(site = Recipe.Site("https://${h[0]}/", h.toList() + "api.musicablu.example"), playlists = r.playlists.copy(request = get("https://${h[0]}/p"))) }, "2.5.0").text
        assertFalse("anna" in hosts("anna.blogs.example", "anna.api.blogs.example"))
        assertFalse("anna" in hosts("anna.abc.it"))
        assertTrue("\"www.abc.co.uk\"" in hosts("www.abc.co.uk"))
    }

    @Test fun noWordOfTheListIsAFirstName() {
        val names = """anna maria mario luca marco giulia sara paolo andrea matteo chiara elena laura franco rosa carla dario ivan igor olga elia noemi tommaso max mark art rose grant bill will may june april august
            summer autumn dawn eve ray pat sue rob jack don dean guy miles melody harmony viola aria carol reed piper harper chase skip lance victor angel christian major star trace john jane james emma olivia liam
            noah lucas leo mia ella ava lily grace hope joy faith frank rich drew paul peter tom tim jim kim lee ann amy ben sam dan ken ron tony toby adam eric alan carl kurt hans fritz jan piotr anya katya
            juan jose luis carlos ana sofia lucia pedro diego pablo jean pierre marie claire luc yuki ken hana mei li wei chen ali omar fatima aisha mehmet ayse can deniz""".split(Regex("\\s+")).filter { it != "can" }
        for (n in names) assertNull(n, SiteWords.name(n) ?: SiteWords.name(n.replaceFirstChar { it.uppercase() }))
        assertEquals("trackCount", SiteWords.name("trackCount")); assertEquals("userid", SiteWords.name("userid")); assertEquals("image_#", SiteWords.name("image_300")); assertEquals("v2", SiteWords.name("v2"))
        assertNull(SiteWords.name("user_anna")); assertNull(SiteWords.name("my top songs")); assertNull(SiteWords.name("4711"))
    }

    /** However the text was made, one word that is not listed stops it. */
    @Test fun theLastLookStopsAMistake() {
        val sites = setOf("musicablu.example")
        assertNull(SiteReport.unknown("""{"site": "musicablu.example", "path": "/v2/users/{text}"}""", sites))
        for (bad in secrets - "39" + listOf("other.example", "musicablu", "xmusicablu.example", "1001", "007", "caf\u00e9", "a\tb"))
            assertNotNull(bad, SiteReport.unknown("""{"path": ${JsonPrimitive(bad)}}""", sites))
        assertFalse("nor does the error say it", "anna" in SiteReport.Unsound().toString())
    }

    // ------------------------------------------------------------------ a site that could not be read

    private val start = "https://www.musicablu.example/library?sid=eyJhbGciOiJIUzI1NiJ9"
    private var n = 0
    private fun GuideCapture.saw(url: String, answer: String?, body: String? = null, type: String = "application/json", status: Int = 200, headers: Set<String> = setOf("Authorization", "Accept"), step: GuideStep = GuideStep.PLAYLISTS) {
        val k = "k${n++}"
        left(k, step); came(k, Captured(if (body == null) "GET" else "POST", url, headers, body, status, type, answer, start))
    }
    private fun GuideCapture.text(step: GuideStep = GuideStep.PLAYLISTS) = report("2.5.0", start, step)!!.text

    @Test fun theShapeOfWhatCameAndNoneOfIt() {
        val c = GuideCapture()
        c.saw("$api/v2/users/u-4711/shelves?limit=50&token=eyJhbGciOi", """{"owner": {"email": "anna.ferri@mail.example", "age": 39, "premium": true}, "shelves": [{"items": ["Notte d'estate", "Deadbeef"], "date": "1987-04-12"}, {"items": [], "date": null, "link": "https://anna.example/x"}]}""")
        val r = c.report("2.5.0", start, GuideStep.PLAYLISTS)!!
        val o = parseJson(r.text) as JsonObject
        assertEquals("no list, playlists", (o["result"] as JsonPrimitive).content)
        val seen = (o["seen"] as JsonArray).single() as JsonObject
        assertEquals("""{"owner":{"email":"text","age":"number","premium":"yes, no"},"{text}":[{"items":["text"],"date":"date","link":"link"}]}""", seen["answer"].toString())
        assertEquals("/v2/users/{code}/{text}", (seen["path"] as JsonPrimitive).content)
        assertEquals("""{"limit":50,"token":"{text}"}""", seen["query"].toString())
        assertEquals("""["authorization"]""", seen["headers"].toString())
        assertTrue(r.values > 0 && r.names > 0)
        c.clear()
        assertFalse("nothing of it after the guide", "\"seen\":" in (c.report("2.5.0", start, GuideStep.PLAYLISTS)?.text.orEmpty()))
    }

    @Test fun nothingComesOutOfAnyPlaceOfWhatWasSeen() {
        for (s in secrets) {
            val q = JsonPrimitive(s).toString()
            val e = Placeholder.encoded(s)
            val rows = (1..4).joinToString(",") { """{"id": "$it", $q: $q, "sharedWith": {$q: true}, "title": $q, "tags": [$q, 1]}""" }
            val answers = listOf(
                """{$q: {$q: [$q]}}""", """{"people": {$q: {"role": $q}}, "items": [$rows]}""", """[$q, $q, $q, $q]""", """[$rows]""", """)]}'{"$n": $q}""", s, """{"broken": $q""",
            )
            for ((i, a) in answers.withIndex()) for (type in listOf("application/json", s)) {
                val c = GuideCapture()
                c.saw("$api/$e?$e=$e", a, type = type, headers = setOf(s, "x-$s"))
                c.saw("$api/graphql", a, """{"operationName": $q, "variables": {$q: $q}, "query": $q}""", status = 401)
                c.saw("$api/tracks", null, "$e=$e&user=$e", type)
                c.saw("$api/tracks", a, s + "\u0001")
                c.saw("https://www.musicablu.example/$e", """<html><title>$s</title><script id="$s" type="application/json">{$q: [$rows], "padding": "${"x".repeat(80)}"}</script><script>window.__STATE__ = {$q: [$rows]}</script><div class="$s">$s</div></html>""", type = "text/html")
                if (RecipeFormat.isHost("${s.lowercase()}.example")) c.saw("https://${s.lowercase()}.example/api/list", a)
                val seen = (parseJson(c.text()) as JsonObject)["seen"] as JsonArray
                assertTrue("every call of the site is told of: ${seen.size}", seen.size >= 4 && "\"answer\"" in seen.toString())
                for (step in GuideStep.entries) c.text(step).let { t -> assertFalse("\"$s\" of answer $i is in\n$t", holds(t, s)) }
            }
        }
    }

    /** What another site was asked is not the user's to show nor ours to read: only how many calls there were. */
    @Test fun otherSitesAreOnlyCounted() {
        val c = GuideCapture()
        c.saw("https://count.elsewhere.example/hit", """{"items": [{"id": "1"}, {"id": "2"}, {"id": "3"}]}""")
        c.saw("$api/v2/me", """{"name": "x"}""")
        val t = c.text()
        assertFalse("elsewhere" in t)
        assertTrue("\"callsToOtherSites\": 1" in t)
        // A file does not say which site is meant: the one the lists are on.
        c.saw("$api/v2/shelf", """{"items": [{"label": "1"}, {"label": "2"}, {"label": "3"}]}""")
        assertEquals("musicablu.example", c.report("2.5.0", null, GuideStep.PLAYLISTS)!!.site)
        assertNull("nothing seen, nothing to say", GuideCapture().report("2.5.0", null, GuideStep.PLAYLISTS))
        assertNull("an address at home", c.report("2.5.0", "http://192.168.1.4/", GuideStep.PLAYLISTS))
    }

    @Test fun aLongOneIsCutToAnIssueAndGoesAsAFile() {
        val c = GuideCapture()
        val wide = listOf("track", "album", "artist", "playlist", "cover", "owner").let { l -> l.flatMap { a -> l.flatMap { b -> listOf("id", "name", "url", "count", "type").map { "${a}_${b}_$it" } } } }
        for (i in 'a'..'z') c.saw("$api/v2/${"item/".repeat(i - 'a' + 1)}", """{"items": [${(1..3).joinToString(",") { "{" + wide.joinToString(",") { "\"$it\": {\"first_$it\": 1, \"last_$it\": \"x\"}" } + "}" }}]}""")
        val r = c.report("2.5.0", start, GuideStep.PLAYLISTS)!!
        assertTrue("${r.text.length}", r.text.length in 10_000..SiteReport.MAX_CHARS)
        assertNull(r.issueUrl)
        assertTrue(r.emptyIssueUrl.length < 300)
    }

    // ------------------------------------------------------------------ when it is asked

    @Test fun askedOnceAfterASyncThatWorked() {
        val env = ContractEnv(); val time = FakeTime()
        try {
            val s = DiyServices(File(env.dataDir, "diy"), FakeSite(), env.keyValues("diy_state"), {}, { time.now }, time.pause, FakeSite.DNS)
            val n = s.add(FakeSite.recipe).number
            val job = SyncJob("j", "J", PlaylistRef(DiyServices.id(n), "p", "P"), PlaylistRef("csv", "q", "Q"))
            fun data(vararg r: SyncReport) = StoreData(jobs = listOf(job), reports = r.toList())
            fun run(error: String? = null, partial: Boolean = false, of: String = "j") = SyncReport("r", of, "J", 1, 1, error = error, partial = partial)
            assertFalse(s.askable(n, data()))
            assertFalse(s.askable(n, data(run("no"), run(partial = true), run(of = "other"))))
            assertTrue(s.askable(n, data(run("no"), run())))
            s.answered(n)
            assertFalse("one answer is enough", s.askable(n, data(run())))
            assertNotNull(s.get(n))
            // One that came with a file is never offered to be sent; taught again here, it is this user's.
            val other = FakeSite.recipe.copy(name = "Musica Rossa")
            val m = n + 1
            s.restore(listOf(SavedDiy(m, other.name, other.site.start)))
            val runs = StoreData(jobs = listOf(job.copy(source = PlaylistRef(DiyServices.id(m), "p", "P"))), reports = listOf(run()))
            assertFalse(s.madeHere(m) || s.askable(m, runs))
            s.replace(m, other)
            assertTrue(s.madeHere(m) && s.askable(m, runs))
        } finally { env.dataDir.deleteRecursively() }
    }
}
