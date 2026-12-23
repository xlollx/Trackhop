package com.xlollx.songport.contract

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.str
import com.xlollx.songport.providers.JellyfinProvider
import com.xlollx.songport.providers.KodiProvider
import com.xlollx.songport.providers.LyrionProvider
import com.xlollx.songport.providers.MopidyProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SubsonicProvider
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Collections

/** All a home server has by one artist (#220), as each server's own calls give it, and how many calls that takes. Plex: PlexArtistSongsTest. */
class ArtistSongsContractTest : ContractTest() {
    private val names = listOf("Destiny's Child")

    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun connect(id: String) =
        env.tokens.set(id, Tokens(accessToken = "server-token", userId = "u1", userName = "me", extra = mapOf("url" to "https://music.example")))

    private fun subsonic(body: String) = json("""{"subsonic-response":{"status":"ok","version":"1.16.1",$body}}""")

    /** Navidrome searches a song's artist too: one call, others' songs left out. */
    @Test fun navidromeGivesThemInOneSearch() = runBlocking {
        connect("subsonic")
        subsonic(""""searchResult3":{"artist":[{"id":"a1","name":"Destiny’s Child"}],"song":[
            {"id":"1","title":"Survivor","artist":"Destiny’s Child"},{"id":"2","title":"Emotion","artist":"Destiny’s Child feat. Someone"},{"id":"3","title":"Destiny","artist":"Other Child"}]}""")
        assertEquals(listOf("1", "2"), SubsonicProvider().artistSongs(env, names).map { it.id })
        assertEquals("Destiny's Child", next().query("query"))
        noMoreRequests()
    }

    /** A server that searches titles alone and takes the apostrophe as written: the artist by a plain word, then the albums. Gonic (which reads both apostrophes) lists the compilations too: the others' songs there are left out. */
    @Test fun aServerThatSearchesTitlesOnlyIsReadByItsAlbums() = runBlocking {
        connect("subsonic")
        subsonic(""""searchResult3":{}""")
        subsonic(""""searchResult3":{"artist":[{"id":"a1","name":"Destiny’s Child"},{"id":"a2","name":"Destiny"}]}""")
        subsonic(""""artist":{"id":"a1","album":[{"id":"al1"},{"id":"al2"}]}""")
        subsonic(""""album":{"id":"al1","song":[{"id":"1","title":"Survivor","artist":"Destiny’s Child"}]}""")
        subsonic(""""album":{"id":"al2","song":[{"id":"2","title":"Bills, Bills, Bills","artist":"Destiny’s Child"},{"id":"3","title":"Show Me Love","artist":"Robyn"}]}""")
        assertEquals(listOf("1", "2"), SubsonicProvider().artistSongs(env, names).map { it.id })
        next()
        assertEquals("Destiny", next().query("query"))
        assertEquals("a1", next().also { assertEquals("/rest/getArtist", it.pathOnly()) }.query("id"))
        assertEquals(listOf("al1", "al2"), listOf(next(), next()).map { it.query("id") })
        noMoreRequests()
    }

    /** As Gonic 0.23 answers: 60 songs with the word come first, and it lists no artist who is only on a compilation. */
    @Test fun aSongOnACompilationBehindManyOfItsNameIsFound() = runBlocking {
        val many = (1..60).map { """{"id":"o$it","title":"Everybody Dance $it","artist":"Band $it","duration":200}""" }
        val wanted = Track(id = "s", title = "Everybody", artists = listOf("Ann's Choir"), durationMs = 200_000)
        env.tokens.set("subsonic", Tokens(accessToken = "p", userName = "me", extra = mapOf("url" to "https://music.example", "type" to "gonic")))
        subsonic(""""searchResult3":{}""")
        subsonic(""""searchResult3":{"song":[${many.take(20).joinToString(",")}]}""")
        subsonic(""""searchResult3":{"song":[${many.joinToString(",")},{"id":"va","title":"Everybody","artist":"Ann’s Choir","duration":200}]}""")
        assertEquals("va", SubsonicProvider().search(env, wanted).first().id)
        assertEquals(listOf("anns choir everybody 5", "everybody 20", "everybody 500"), List(3) { next().let { it.query("query") + " " + it.query("songCount") } })
        noMoreRequests()
        // Navidrome searches the artist too: what its first answer does not have, a longer list of titles does not either.
        env.tokens.set("subsonic", Tokens(accessToken = "p", userName = "me", extra = mapOf("url" to "https://music.example", "type" to "navidrome")))
        subsonic(""""searchResult3":{}""")
        subsonic(""""searchResult3":{"song":[${many.take(20).joinToString(",")}]}""")
        SubsonicProvider().search(env, wanted)
        next(); next(); noMoreRequests()
    }

    @Test fun kodiIsAskedOnceByAPlainWord() = runBlocking {
        connect("kodi")
        json("""{"id":1,"jsonrpc":"2.0","result":{"songs":[{"songid":1,"title":"Survivor","artist":["Destiny’s Child"],"file":"/a"},{"songid":2,"title":"X","artist":["Destiny"],"file":"/b"}],"limits":{"start":0,"end":2,"total":2}}}""")
        assertEquals(listOf("1"), KodiProvider().artistSongs(env, names).map { it.id })
        val f = next().jsonBody()["params"]["filter"]
        assertEquals(listOf("artist", "contains", "Destiny"), listOf(f["field"].str, f["operator"].str, f["value"].str))
        noMoreRequests()
    }

    @Test fun mopidyIsAskedByTheNameThenByAPlainWord() = runBlocking {
        connect("mopidy")
        json("""{"jsonrpc":"2.0","id":1,"result":[]}""")
        json("""{"jsonrpc":"2.0","id":1,"result":[{"tracks":[{"uri":"local:1","name":"Survivor","artists":[{"name":"Destiny’s Child"}]},{"uri":"local:2","name":"X","artists":[{"name":"Destiny"}]}]}]}""")
        assertEquals(listOf("Survivor"), MopidyProvider().artistSongs(env, names).map { it.title })
        assertEquals(listOf("Destiny's Child", "Destiny"), listOf(next(), next()).map { it.jsonBody()["params"]["query"]["artist"][0].str })
        noMoreRequests()
    }

    @Test fun lyrionFindsTheArtistThenTheSongs() = runBlocking {
        connect("lyrion")
        json("""{"result":{"count":2,"artists_loop":[{"id":7,"artist":"Destiny’s Child"},{"id":8,"artist":"Destiny"}]}}""")
        json("""{"result":{"count":1,"titles_loop":[{"id":11,"title":"Survivor","artist":"Destiny’s Child","url":"file:///a"}]}}""")
        assertEquals(listOf("11"), LyrionProvider().artistSongs(env, names).map { it.id })
        fun command() = next().jsonBody()["params"][1].arr.map { it.str }
        assertEquals("search:Destiny", command().last())
        assertEquals("artist_id:7", command()[3])
        noMoreRequests()
    }

    /** Jellyfin has looked through the artist's songs since #57, for every song missed: now one read serves the run. */
    @Test fun jellyfinReadsTheArtistOnceInARun() = runBlocking {
        connect("jellyfin")
        val asked = Collections.synchronizedList(ArrayList<String>())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val u = request.requestUrl!!
                val body = when {
                    u.queryParameter("IncludeItemTypes") == "MusicArtist" -> { asked += "artist"; """{"Items":[{"Id":"jmj","Name":"Jean-Michel Jarre"}]}""" }
                    u.queryParameter("ArtistIds") != null -> { asked += "songs"; """{"Items":[{"Id":"c4","Name":"Chronologie, Part 4","Artists":["Jean-Michel Jarre"],"RunTimeTicks":2000000000}]}""" }
                    u.encodedPath == "/ScheduledTasks" -> "[]"
                    u.queryParameter("IncludeItemTypes") == "Playlist" -> """{"Items":[{"Id":"77","Name":"t","MediaType":"Audio"}],"TotalRecordCount":1}"""
                    else -> """{"Items":[],"TotalRecordCount":0}"""
                }
                return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
            }
        }
        val src = MemoryService("msrc")
        Providers.testDoubles = listOf(src, JellyfinProvider())
        fun song(id: String, title: String) = Track(id = id, title = title, artists = listOf("Jean-Michel Jarre"), durationMs = 200_000)
        src.lists["p"] = (listOf(song("s", "Chronology, Pt. 4")) + (1..20).map { song("m$it", "Missing ${'A' + it} piece") }).toMutableList()
        val job = SyncJob(id = "j", name = "j", source = PlaylistRef("msrc", "p", "p"), target = PlaylistRef("jellyfin", "77", "t")).also { env.store.upsertJob(it) }
        val plan = SyncEngine(env).plan(job, createTarget = false, interactive = true)
        assertEquals(listOf("c4"), plan.toAdd.map { it.id })
        assertEquals(20, plan.unmatched.size)
        assertEquals(listOf("artist", "songs"), asked)
    }
}
