package com.xlollx.songport.diy

import com.xlollx.songport.net.parseJson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Only what reads is ever repeated: a GET, or a GraphQL query. In the search, in a recipe, and when a recipe runs. */
class ReadsOnlyTest {
    private val api = "https://api.musicablu.example"
    private fun lists() = """{"items": [{"id": "pl-1001", "title": "Summer", "trackCount": 6}, {"id": "pl-1002", "title": "Winter", "trackCount": 7}, {"id": "pl-1003", "title": "Rain", "trackCount": 9}], "total": 3}"""
    private fun songs(n: Int) = "{\"items\": [" + (0 until n).joinToString(",") { """{"id": "s$it", "title": "Song number $it", "artists": [{"name": "Band ${it % 3}"}], "duration": ${200_000 + it}}""" } + "], \"total\": $n}"

    private fun found(vararg calls: Captured): Finding {
        val f = ListFinder()
        f.add(GuideStep.PLAYLISTS, Captured("GET", "$api/v2/playlists?limit=50&offset=0", emptySet(), null, 200, "application/json", lists(), "https://www.musicablu.example/library"))
        for (c in calls) f.add(GuideStep.PLAYLIST, c)
        return f.tracks()
    }
    private fun call(method: String, path: String, answer: String, body: String? = null) = Captured(method, api + path, setOf("authorization"), body, 200, "application/json", answer, "https://www.musicablu.example/playlist/pl-1001")
    private fun lists(f: Finding) = when (f) { is Finding.Sure -> listOf(f.list); is Finding.Ask -> f.lists; is Finding.None -> emptyList() }
    private fun graph(op: String, query: String?) = """{"operationName": "$op", ${if (query == null) "" else "\"query\": \"$query\", "}"variables": {"id": "pl-1001"}${if (query == null) """, "extensions": {"persistedQuery": {"sha256Hash": "9f2c"}}""" else ""}}"""

    private val read = call("GET", "/v2/playlists/pl-1001/tracks", songs(6))
    private val adds = call("POST", "/v2/playlists/pl-1001/tracks/add", songs(7), """{"trackId": "s77"}""")
    private val mutation = call("POST", "/graphql", """{"data": {"addToPlaylist": {"playlist": ${songs(7)}}}}""", graph("AddToPlaylist", "mutation AddToPlaylist(\$id: ID!) { addToPlaylist(id: \$id) { playlist { items { id title } } } }"))
    private val query = call("POST", "/graphql", """{"data": {"playlist": ${songs(6)}}}""", graph("PlaylistTracks", "query PlaylistTracks(\$id: ID!) { playlist(id: \$id) { items { id title } } }"))
    private val named = call("POST", "/graphql", """{"data": {"playlist": ${songs(6)}}}""", graph("PlaylistTracks", null))

    @Test fun theSearchTakesNoOtherCall() {
        for ((name, c) in listOf("a write" to adds, "a mutation" to mutation, "a mutation by its name" to call("POST", "/graphql", """{"data": {"playlist": ${songs(7)}}}""", graph("AddToPlaylist", null)),
            "a plain POST" to call("POST", "/v2/playlists/pl-1001/tracks", songs(6), """{"limit": 50}"""), "a GET that acts" to call("GET", "/v2/playlist/delete?id=pl-1001", songs(6)))) {
            val f = found(c)
            assertEquals(name, "WRITES", (f as? Finding.None)?.why?.name)
            assertEquals(name, listOf("GET"), lists(found(read, c)).mapNotNull { it.call?.request?.method?.name }.distinct())
        }
    }

    @Test fun aQueryIsARead() {
        for (c in listOf(query, named)) assertTrue(lists(found(c)).single().call!!.request.method == CallTemplate.Method.POST)
        // The same songs both ways: the plain one.
        for (order in listOf(arrayOf(read, query), arrayOf(query, read))) assertEquals("GET", lists(found(*order)).first().call!!.request.method.name)
    }

    /** Words of a read that look like an action's: a playlist's name, a list of what is followed or liked. */
    @Test fun aGetIsNotTakenForAWriteByItsWords() {
        for (path in listOf("/v2/playlists/pl-1001/move-your-body/tracks", "/v2/me/likes/pl-1001", "/v2/me/following/pl-1001/tracks", "/v2/pl-1001/recently-added", "/addons/pl-1001"))
            assertTrue(path, lists(found(call("GET", path, songs(6)))).isNotEmpty())
    }

    private fun recipe(json: String) = RecipeFormat.read(FakeSite.RECIPE.replace(Regex(""""json": \{"operationName".*\}\}\}\}"""), Regex.escapeReplacement("\"json\": $json}")))
    private fun refused(json: String) = (runCatching { recipe(json) }.exceptionOrNull() as? RecipeFormat.Refused)?.reason?.name

    @Test fun aRecipeHoldsNoOtherCall() {
        fun q(text: String, op: String = "X") = """{"operationName": "$op", "query": "$text", "variables": {"id": "{playlist.id}", "after": "{cursor}"}}"""
        for (good in listOf(q("query X { a }"), q("{ a }"), q("fragment F on T { id } query X(\$i: In = {a: 1}) { a(text: \\\"mutation\\\") { ...F } }"), q("# mutation\\nquery X { mutation }"))) assertNull(good, runCatching { recipe(good) }.exceptionOrNull())
        for (bad in listOf(q("mutation X { a }"), q("query A { a } mutation X { b }"), q("subscription X { a }"), q("# a\\n  mutation { a }"), q("a"), q("query X { a"), """{"id": "{playlist.id}", "after": "{cursor}"}""",
            """{"operationName": "DeletePlaylist", "variables": {"id": "{playlist.id}", "after": "{cursor}"}, "extensions": {"persistedQuery": {"sha256Hash": "9f2c"}}}""",
            """{"variables": {"id": "{playlist.id}", "after": "{cursor}"}, "extensions": {"persistedQuery": {"sha256Hash": "9f2c"}}}""",
            "[" + q("query X { a }") + "," + q("mutation X { a }") + "]")) assertEquals(bad, "WRITES", refused(bad))
        val get = FakeSite.RECIPE.replace("/v2/playlists?user", "/v2/playlists/delete?user")
        assertEquals("WRITES", (runCatching { RecipeFormat.read(get) }.exceptionOrNull() as? RecipeFormat.Refused)?.reason?.name)
        val form = FakeSite.recipe.let { r -> r.copy(tracks = r.tracks.copy(request = CallTemplate(CallTemplate.Method.POST, "$api/tracks", form = mapOf("id" to "{playlist.id}", "after" to "{cursor}")))) }
        assertEquals("WRITES", RecipeFormat.refusal(form)?.reason?.name)
    }

    /** What a site calls its playlist goes into the text of the query: it cannot make another call of it. */
    @Test fun aValueMakesNoOtherCall() = runBlocking {
        val r = FakeSite.recipe.let { r -> r.copy(tracks = r.tracks.copy(request = CallTemplate(CallTemplate.Method.POST, "$api/graphql", parseJson("""{"query": "query X { playlist(id: {playlist.id}, after: \"{cursor}\") { a } }"}""")))) }
        val site = FakeSite(); val time = FakeTime()
        val runner = RecipeRunner(DiyServices.TRIAL, r, site, RecipePace(DiyServices.TRIAL, time.kv, { time.now }, time.pause), {}, FakeSite.DNS)
        val e = runCatching { runner.tracks(mapOf(RowField.ID to "1) { a } } mutation Y { b(id: 2")) }.exceptionOrNull()
        assertTrue("$e", e is RecipeException)
        assertEquals(0, site.calls.size)
    }
}
