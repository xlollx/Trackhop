package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.UniversalLink
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Base64

/** A playlist's universal link with the same playlist on other services (#268): the playlist page and the API. */
class ShareLinkWebTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private lateinit var base: String
    private lateinit var env: ServerEnv
    private lateinit var runner: Runner
    private val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("any:sekret".toByteArray())
    private val opened = ArrayList<String>()

    /** A service with one playlist, invented; who can open it is said by the service. */
    private inner class Fake(override val serviceId: String, private val list: String, @Volatile var public: Boolean) : MusicProvider {
        override val displayName = serviceId.replaceFirstChar { it.uppercase() }
        override val brandColor = 0xFF888888
        override val noteName = ""
        override val requiresAuth = false
        override val canSetVisibility = true
        override fun isConfigured(ctx: Env) = true
        override fun isConnected(ctx: Env) = true
        override fun accountName(ctx: Env) = "tester"
        override fun startAuth(ctx: Env) {}
        override suspend fun completeAuth(ctx: Env, params: Map<String, String>, verifier: String) {}
        override fun disconnect(ctx: Env) {}
        override suspend fun playlists(ctx: Env) = listOf(Playlist(list, "Mix", 1, ownedByMe = true, isPublic = public))
        override suspend fun playlistInfo(ctx: Env, playlistId: String) = Playlist(list, "Mix", 1)
        override suspend fun tracks(ctx: Env, playlistId: String) = listOf(Track("1", "Tall Grass", listOf("Paper Owls"), album = "Night Lanterns"))
        override suspend fun search(ctx: Env, track: Track) = emptyList<Track>()
        override suspend fun createPlaylist(ctx: Env, name: String, description: String) = error("nothing is made by a link")
        override suspend fun addTracks(ctx: Env, playlistId: String, tracks: List<Track>) = error("nothing is written by a link")
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) = error("nothing is written by a link")
        override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) { opened += "$serviceId $playlistId $public"; this.public = public }
    }

    private val mix = "0invented0Playlist0id0"
    private val other = "1234567890"

    @Before fun start() {
        // The pages list the connectors installed, not the doubles: the two of this test in their place.
        val both = listOf(Fake("spotify", mix, true), Fake("deezer", other, false))
        Providers.install(both.map { p -> Providers.Factory(p.serviceId) { p } })
        env = ServerEnv(tmp.newFolder("data"), Strings.load(null), "http://127.0.0.1")
        env.store.updateSettings { it.copy(connectors = listOf("spotify", "deezer"), connectorsInit = true) }
        env.store.upsertJob(SyncJob("tw", "Mix", PlaylistRef("spotify", mix, "Mix"), PlaylistRef("deezer", other, "Mix"), lastRunEpoch = 1))
        runner = Runner(env)
        server = Web(env, runner, Auth(env), "sekret", "test").start(0)
        base = "http://127.0.0.1:${server.address.port}"
    }

    @After fun stop() {
        server.stop(0)
        runner.stop()
        installServerConnectors()
    }

    private fun get(path: String) = client.send(HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).GET().build(), HttpResponse.BodyHandlers.ofString())
    private fun post(path: String, body: String) = client.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Authorization", auth).header("Origin", base)
            .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.ofString(),
    )
    private val page get() = "/playlists/spotify/$mix"
    /** The services in the link a page or an answer holds. */
    private fun inLink(text: String): List<String> {
        val url = Regex("https://trackhop\\.org/open[^\"<\\s]*#[A-Za-z0-9_-]+").find(text)?.value ?: error("no link in: ${text.take(400)}")
        return UniversalLink.parse(url)!!.twins.map { it.service }
    }

    @Test fun thePageAsksTheServicesOnlyWhenTheLinkIsWanted() {
        val before = get(page).body()
        assertTrue("the button of the card", before.contains("?send=1#send"))
        assertFalse("no link before it is asked for", before.contains("name=\"with_spotify\""))
        val card = get("$page?send=1").body()
        assertTrue(card.contains("name=\"with_spotify\" value=\"1\" checked"))
        assertTrue("a private one cannot be ticked", card.contains("name=\"with_deezer\" value=\"1\" disabled"))
        assertEquals(listOf("spotify"), inLink(card))
    }

    @Test fun theOldLinkStaysPossible() = assertEquals(emptyList<String>(), inLink(get("$page?send=1&chosen=1").body()))

    @Test fun aPrivateOneIsOpenedOnlyByItsOwnButton() {
        get("$page?send=1")
        assertEquals("looking changes nothing", emptyList<String>(), opened)
        val r = post(page, "action=openlink&with=deezer")
        assertEquals(303, r.statusCode())
        assertTrue(r.headers().firstValue("Location").orElse(""), r.headers().firstValue("Location").orElse("").contains("ok="))
        assertEquals(listOf("deezer $other true"), opened)
        assertEquals(listOf("spotify", "deezer"), inLink(get("$page?send=1").body()))
        // Not one of this playlist's: nothing is touched.
        assertTrue(post(page, "action=openlink&with=tidal").headers().firstValue("Location").orElse("").contains("err="))
        assertEquals(1, opened.size)
    }

    @Test fun aSongItsAlbumAndItsArtistGoAsLinksOfTheirOwn() {
        assertTrue(get(page).body().contains("href=\"$page?one=1#one\""))
        val card = get("$page?one=1").body().substringAfter("id=\"one\"").substringBefore("</script>")
        val links = Regex("value=\"(https://trackhop\\.org/open#[A-Za-z0-9_-]+)\"").findAll(card).map { UniversalLink.parse(it.groupValues[1])!! }.toList()
        assertEquals(listOf("" to "Tall Grass", "album" to "Night Lanterns", "artist" to "Paper Owls"), links.map { it.kind to it.items.single().title })
        assertFalse(get("$page?one=none").body().contains("id=\"one\""))
        val key = "Bearer " + Api.newToken(env)
        fun call(song: String) = client.send(HttpRequest.newBuilder(URI("$base/api/v1/services/spotify/playlists/$mix/link?song=$song")).header("Authorization", key).GET().build(), HttpResponse.BodyHandlers.ofString())
        val said = Json.parseToJsonElement(call("tall%20grass").body()).jsonObject.getValue("links").jsonArray.map { it.jsonObject }
        assertEquals(listOf("song", "album", "artist"), said.map { it.getValue("kind").jsonPrimitive.content })
        assertEquals("Paper Owls", said[1].getValue("artist").jsonPrimitive.content)
        assertEquals(404, call("nothing").statusCode())
    }

    @Test fun theApiAddsThemOnlyWhenAsked() {
        val key = "Bearer " + Api.newToken(env)
        fun call(path: String) = client.send(HttpRequest.newBuilder(URI("$base/api/v1/$path")).header("Authorization", key).GET().build(), HttpResponse.BodyHandlers.ofString())
        val at = "services/spotify/playlists/$mix/link"
        val old = call(at).body()
        assertFalse(Json.parseToJsonElement(old).jsonObject.containsKey("playlists"))
        assertEquals(emptyList<String>(), inLink(old))
        val all = Json.parseToJsonElement(call("$at?with=all").body()).jsonObject
        fun JsonObject.s(k: String) = getValue(k).jsonPrimitive.content
        assertEquals(listOf("spotify everyone true", "deezer nobody false"), all.getValue("playlists").jsonArray.map { it.jsonObject }.map { "${it.s("service")} ${it.s("opens")} ${it.s("inLink")}" })
        assertEquals(listOf("spotify"), inLink(all.toString()))
        assertEquals(400, call("$at?with=navidrome").statusCode())
        assertEquals(emptyList<String>(), opened)
        assertTrue("the page's and the API's QR code", "<svg" in old)
        val asked = Json.parseToJsonElement("""{"service":"spotify","playlist":"$mix"}""").jsonObject
        val (ok, said) = Mcp.run(Cli.Client(base, key.removePrefix("Bearer ")), Mcp.callFor("playlist_link", asked))
        assertTrue(said, ok && "trackhop.org/open#" in said)
        assertFalse("no drawing for who only reads", "<svg" in said)
    }

    /** An ntfy server of this test: keeps what is sent and gives it back. */
    private fun ntfy(): HttpServer = HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply {
        val sent = java.util.Collections.synchronizedList(ArrayList<String>())
        createContext("/") { ex ->
            val body = String(ex.requestBody.readBytes())
            val answer = if (ex.requestMethod == "GET") synchronized(sent) { sent.joinToString("") } else {
                val line = Json.encodeToString(JsonObject.serializer(), kotlinx.serialization.json.buildJsonObject {
                    put("id", kotlinx.serialization.json.JsonPrimitive("m${sent.size}")); put("time", kotlinx.serialization.json.JsonPrimitive(System.currentTimeMillis() / 1000))
                    put("event", kotlinx.serialization.json.JsonPrimitive("message")); put("topic", kotlinx.serialization.json.JsonPrimitive(ex.requestURI.path.trim('/')))
                    put("message", kotlinx.serialization.json.JsonPrimitive(body))
                }) + "\n"
                sent += line; line
            }.toByteArray()
            ex.sendResponseHeaders(200, answer.size.toLong().let { if (it == 0L) -1 else it }); if (answer.isNotEmpty()) ex.responseBody.write(answer); ex.close()
        }
        start()
    }

    @Test fun othersFollowItOnlyAfterItIsTurnedOnAndTicked() {
        val v2 = Features.v2; Features.v2 = true
        val relay = ntfy()
        try {
            val before = get("$page?send=1&follow=on").body()
            assertTrue("what it means is said first", before.contains("name=\"action\" value=\"follow\""))
            fun invited(text: String) = UniversalLink.parse(Regex("https://trackhop\\.org/open#[A-Za-z0-9_-]+").find(text)!!.value)!!.follow
            assertEquals("asked for in the address, but not turned on", "", invited(before))
            assertTrue(env.store.data.groups.isEmpty())
            val r = post(page, "action=follow&server=" + java.net.URLEncoder.encode("http://127.0.0.1:${relay.address.port}", "UTF-8"))
            val to = r.headers().firstValue("Location").orElse("")
            assertTrue(to, to.contains("ok=") && to.contains("follow=on"))
            val g = env.store.data.groups.single()
            assertTrue(g.follow && g.createdHere)
            assertEquals("", g.myName)
            assertEquals("off again for the next link", "", invited(get("$page?send=1").body()))
            val invite = com.xlollx.songport.shared.Invite.parse("https://trackhop.org/join#" + invited(get("$page?send=1&follow=on").body()))!!
            assertTrue(invite.follow)
            assertEquals(g.id, invite.groupId)
            // The API: the same playlist, and nothing about the key where it was not asked for.
            val key = "Bearer " + Api.newToken(env)
            fun api(method: String, path: String) = client.send(
                HttpRequest.newBuilder(URI("$base/api/v1/services/spotify/playlists/$mix/$path")).header("Authorization", key).method(method, HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString())
            assertEquals("", invited(api("GET", "link").body()))
            assertEquals(invite.fields, invited(api("GET", "link?follow=1").body()))
            assertFalse(invite.key in get("/tools/shared").body())
            // One choice for the whole card: a switch touched makes the link anew, and there is no button to forget.
            val card = get("$page?send=1&follow=on").body().substringAfter("id=\"send\"").substringBefore("</details></details>")
            assertEquals(1, Regex("name=\"chosen\"").findAll(card).count())
            assertTrue(card.contains("name=\"follow\" onchange=\"this.form.submit()\" checked"))
            // The page of who follows: what came, nobody's name, and their own choice about what they add.
            val first = env.text("follow_first", com.xlollx.songport.shared.SharedGroups.load(env, g.id).events.size.coerceAtLeast(1)).substringBefore(':')
            var left = 200
            while (left-- > 0 && !get("/tools/shared/${g.id}").body().contains(first)) Thread.sleep(50)
            assertTrue(get("/tools/shared/${g.id}").body().contains(first))
            assertFalse("not a choice of who shares", get("/tools/shared/${g.id}").body().contains("value=\"mode\""))
            fun by(who: String) = env.store.update { d -> d.copy(groups = d.groups.map { it.copy(creator = who) }) }
            by("somebody else")
            assertTrue(get("/tools/shared/${g.id}").body().contains("value=\"mode\""))
            post("/tools/shared/${g.id}", "do=mode&mode=keep")
            assertTrue(env.store.data.groups.single().keepMine)
            by(g.creator)
            post(page, "action=unfollow")
            assertTrue(env.store.data.groups.isEmpty())
            assertEquals(409, api("GET", "link?follow=1").statusCode())
            assertEquals(404, api("DELETE", "follow").statusCode())
            // A server that is none is refused, and nothing is left behind.
            assertTrue(post(page, "action=follow&server=nonsense").headers().firstValue("Location").orElse("").contains("err="))
            assertTrue(env.store.data.groups.isEmpty())
        } finally { relay.stop(0); Features.v2 = v2 }
    }
}
