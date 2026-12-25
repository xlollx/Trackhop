package com.xlollx.songport.diy

import com.xlollx.songport.platform.KeyValues
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.xlollx.songport.net.parseJson
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.InetAddress

/** A music site that does not exist, with playlists and songs: what a recipe reads in the tests, without a server or a network. */
class FakeSite : RecipeTransport {
    class Song(val id: String, val title: String = "Song $id", val artist: String = "Band", val ms: Long = 200_000, val isrc: String? = null)
    class Playlist(val id: String, val name: String, val songs: MutableList<Song> = mutableListOf())

    val playlists = mutableListOf<Playlist>()
    val signedIn = mutableSetOf(DiyServices.TRIAL)
    /** Every call, in order. */
    val calls = mutableListOf<RecipeCall>()
    /** Looked at first: null lets the site answer as it does. */
    var answers: (HttpUrl, RecipeCall) -> RecipeAnswer? = { _, _ -> null }
    var pageSize = 50

    fun playlist(id: String, name: String, vararg songs: String) = Playlist(id, name, songs.map { Song(it) }.toMutableList()).also { playlists += it }

    override fun signedIn(service: String) = service in signedIn
    override fun move(from: String, to: String) { if (signedIn.remove(from)) signedIn += to }
    override fun forget(service: String) { signedIn -= service }

    override suspend fun send(call: RecipeCall): RecipeAnswer {
        calls += call
        val u = call.url.toHttpUrl()
        answers(u, call)?.let { return it }
        if (!signedIn(call.service)) return json(call, """{"error": "Unauthorized"}""", 401)
        val path = u.encodedPath
        return when {
            path == "/v2/playlists" -> {
                val from = u.queryParameter("offset")!!.toInt()
                val page = playlists.drop(from).take(pageSize)
                json(call, """{"items": [${page.joinToString(",") { """{"id": ${q(it.id)}, "title": ${q(it.name)}, "trackCount": ${it.songs.size}}""" }}], "total": ${playlists.size}}""")
            }
            path == "/graphql" -> {
                val v = (parseJson(call.body!!) as JsonObject)["variables"]!!.jsonObject
                val list = playlists.firstOrNull { it.id == v["id"]!!.jsonPrimitive.content } ?: return json(call, """{"errors": [{"message": "No such playlist"}], "data": {"playlist": null}}""")
                val from = v["after"]!!.jsonPrimitive.let { if (it.isString) it.content.removePrefix("c").toInt() else 0 }
                val page = list.songs.drop(from).take(pageSize)
                val next = from + page.size
                json(call, """{"data": {"playlist": {"tracks": {"totalCount": ${list.songs.size}, "pageInfo": {"endCursor": "c$next", "hasNextPage": ${next < list.songs.size}},
                    "edges": [${page.mapIndexed { i, s -> """{"cursor": "e${from + i}", "node": ${node(s)}}""" }.joinToString(",")}]}}}}""")
            }
            else -> json(call, """{"error": "not found"}""", 404)
        }
    }

    fun node(s: Song) = """{"id": ${q(s.id)}, "title": ${q(s.title)}, "artists": [{"name": ${q(s.artist)}}], "album": {"title": "Album"}, "duration": ${s.ms}${s.isrc?.let { """, "isrc": "$it"""" } ?: ""}}"""

    companion object {
        fun q(s: String) = com.xlollx.songport.contract.q(s)
        fun json(call: RecipeCall, text: String, code: Int = 200) = RecipeAnswer(code, text, call.url)

        /** The design's own example, its site renamed: playlists by offset with a total, songs by cursor over GraphQL. */
        val RECIPE = """
            {"format": 1, "name": "Musica Blu", "country": "IT",
             "site": {"start": "https://www.musicablu.example/library", "hosts": ["www.musicablu.example", "api.musicablu.example"], "desktop": true},
             "session": {"cookies": true, "headers": ["authorization", "x-csrf-token"]},
             "pace": {"everyMs": 1200, "maxCallsPerRun": 400},
             "read": {
               "playlists": {
                 "request": {"method": "GET", "url": "https://api.musicablu.example/v2/playlists?user={me.1}&limit=50&offset={offset}"},
                 "list": "${'$'}.items", "fields": {"id": "id", "name": "title", "count": "trackCount"},
                 "paging": {"kind": "offset", "size": 50, "total": "${'$'}.total"}},
               "tracks": {
                 "request": {"method": "POST", "url": "https://api.musicablu.example/graphql",
                   "json": {"operationName": "PlaylistTracks", "variables": {"id": "{playlist.id}", "after": "{cursor}"}, "extensions": {"persistedQuery": {"sha256Hash": "9f2c"}}}},
                 "list": "${'$'}.data.playlist.tracks.edges",
                 "fields": {"id": "node.id", "title": "node.title", "artists": "node.artists[*].name", "album": "node.album.title", "durationMs": "node.duration", "isrc": "node.isrc", "entry": "cursor"},
                 "paging": {"kind": "cursor", "next": "${'$'}.data.playlist.tracks.pageInfo.endCursor", "more": "${'$'}.data.playlist.tracks.pageInfo.hasNextPage", "total": "${'$'}.data.playlist.tracks.totalCount"}}},
             "write": {}, "local": {"me.1": "u-4711"}}""".trimIndent()

        val recipe: Recipe get() = RecipeFormat.read(RECIPE)

        /** Every name leads to an address on the internet; nobody is asked. */
        val DNS = object : Dns { override fun lookup(hostname: String) = listOf(InetAddress.getByAddress(hostname, byteArrayOf(93, 184.toByte(), 216.toByte(), 34))) }
    }
}

/** A clock that only waits move, and the kept values of a device, for the pace's tests. */
class FakeTime(var now: Long = 1_000_000_000L) {
    val waits = mutableListOf<Long>()
    val pause: suspend (Long) -> Unit = { waits += it; now += it }
    val kv = object : KeyValues {
        val m = HashMap<String, String>()
        override fun get(key: String) = m[key]
        override fun set(key: String, value: String) { m[key] = value }
        override val size get() = m.size
        override fun clear() = m.clear()
    }
}
