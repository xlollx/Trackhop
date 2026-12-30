package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.Inflater

/** The same playlist on other services in a universal link (#268): what is written, what is read back, which playlists, who can open them. */
class LinkTwinsTest {
    private companion object {
        const val SPOTIFY = "0invented0Playlist0id0"
        const val YOUTUBE = "PLinventedPlaylist0000000000000001"
        const val TIDAL = "00000000-aaaa-4bbb-8ccc-0123456789ab"
        const val DEEZER = "1234567890"
        val FOUR = listOf(LinkTwins.Twin("spotify", SPOTIFY), LinkTwins.Twin("ytm", YOUTUBE), LinkTwins.Twin("tidal", TIDAL), LinkTwins.Twin("deezer", DEEZER))
        val SONGS = listOf(Track("1", "Tall Grass", listOf("Paper Owls"), isrc = "ZZINV0000001"), Track("2", "Perché no", listOf("Distracted Owls")))
    }

    /** A service that says who can open its playlists. */
    private class Service(id: String, val states: MutableMap<String, String> = HashMap(), override val canSetVisibility: Boolean = true, override val canOpenByLink: Boolean = false) : MemoryService(id) {
        val asked = ArrayList<String>()
        var down = false
        override suspend fun playlists(ctx: Env): List<Playlist> {
            if (down) throw java.io.IOException("down")
            return super.playlists(ctx).map { p -> states[p.id].let { s -> p.copy(isPublic = s?.let { it == "public" }, byLink = s == "link") } }
        }
        override suspend fun setPlaylistVisibility(ctx: Env, playlistId: String, public: Boolean) { asked += "$playlistId public=$public" }
        override suspend fun openPlaylistByLink(ctx: Env, playlistId: String) { asked += "$playlistId link" }
    }

    private val env = ContractEnv()
    private fun service(id: String, list: String, state: String? = null, byLink: Boolean = false) =
        Service(id, canOpenByLink = byLink).also { it.lists[list] = ArrayList(); it.names[list] = "Mix on $id"; if (state != null) it.states[list] = state }
    private fun ref(p: String, id: String) = PlaylistRef(p, id, id)
    private fun sync(id: String, from: PlaylistRef, to: PlaylistRef, ran: Boolean = true) = SyncJob(id, id, from, to, lastRunEpoch = if (ran) 1 else 0)
    private fun same(p: String, id: String) = LinkTwins.sameAs(env.store.data, p, id).map { it.provider }

    @Before fun setUp() { Features.build = true }
    @After fun tearDown() { Features.build = false; Providers.testDoubles = emptyList() }

    // ------------------------------------------------------------------ the link

    private fun text(fragment: String): String {
        val inflater = Inflater(true).apply { setInput(Base64.getUrlDecoder().decode(fragment)) }
        val out = ByteArrayOutputStream(); val buf = ByteArray(4096)
        while (!inflater.finished()) { val n = inflater.inflate(buf); if (n == 0) break; out.write(buf, 0, n) }
        return out.toString("UTF-8")
    }

    private val fixtures by lazy {
        val f = listOf("../../docs", "../docs", "docs").map { File("$it/assets/tools/open.fixtures.json") }.first { it.isFile }
        Json.parseToJsonElement(f.readText()).jsonObject
    }
    private fun JsonElement.s(k: String) = jsonObject.getValue(k).jsonPrimitive.content
    private fun JsonElement.n(k: String) = jsonObject.getValue(k).jsonPrimitive.int
    private fun JsonElement.twins() = jsonObject.getValue("twins").jsonArray.map { LinkTwins.Twin(it.jsonArray[0].jsonPrimitive.content, it.jsonArray[1].jsonPrimitive.content) }

    /** The links open.test.mjs reads, read here: written by released versions, with twins, and with a stranger's fields. */
    @Test fun theLinksThePageReads() {
        for (f in fixtures.getValue("released").jsonArray + fixtures.getValue("twins").jsonArray) {
            val s = UniversalLink.parse(UniversalLink.BASE + "#" + f.s("fragment"))!!
            assertEquals(f.s("name"), s.name)
            assertEquals(f.jsonObject.getValue("single").jsonPrimitive.boolean, s.single)
            assertEquals(listOf(f.n("total"), f.n("part"), f.n("parts"), f.n("first")), listOf(s.total, s.part, s.parts, s.first))
            (f.jsonObject["titles"] as? JsonArray)?.let { t -> assertEquals(t.map { it.jsonPrimitive.content }, s.items.map { it.title }) }
            assertEquals(f.twins(), s.twins)
            f.jsonObject["urls"]?.takeIf { it !is JsonNull }?.let { u -> assertEquals(u.jsonArray.map { it.jsonPrimitive.content }, s.twins.map { it.url }) }
            // Written again it is the same text, but for the fields that were ignored.
            if (f.jsonObject["written"]?.jsonPrimitive?.boolean != false) assertEquals(text(f.s("fragment")), text(UniversalLink.encode(s)))
        }
    }

    /** UniversalLink.parse as released with 2.5.0: the songs, the name and the parts of the new links. */
    @Test fun aReleasedAppStillReadsTheSongs() {
        fun released(fragment: String): List<Any?> {
            val lines = text(fragment).split('\n')
            val head = lines.first().split('\t', limit = 4)
            val items = lines.drop(1).map { l -> l.split('\t').getOrElse(0) { "" } }
            val kind = head[1].split(':')
            val parts = kind.getOrNull(2)?.toIntOrNull()?.takeIf { it > 1 }
            return listOf(head[3], head[2].toInt(), kind[0] == "T", if (parts != null) kind[1].toIntOrNull() ?: 1 else 1, parts ?: 1, if (parts != null) kind.getOrNull(3)?.toIntOrNull() ?: 1 else 1, items)
        }
        for (f in fixtures.getValue("twins").jsonArray) assertEquals(
            listOf(f.s("name"), f.n("total"), false, f.n("part"), f.n("parts"), f.n("first"), listOf("Tall Grass", "Perché no")), released(f.s("fragment")),
        )
    }

    @Test fun withoutTwinsTheLinkIsTheOldOne() {
        assertEquals(UniversalLink.build("Mix", SONGS).url, UniversalLink.buildParts("Mix", SONGS, twins = emptyList()).single().url)
        assertTrue(text(UniversalLink.build("Mix", SONGS).url.substringAfter('#')).startsWith("1\tP\t2\tMix\n"))
        assertTrue(text(UniversalLink.buildParts("Mix", SONGS, twins = FOUR).single().url.substringAfter('#')).startsWith("1\tP:1:1:1:spotify=$SPOTIFY:"))
    }

    @Test fun everyPartOfALongPlaylistCarriesThemWithinItsRoom() {
        val many = (1..900).map { Track("$it", "Song number $it with a fairly long title", listOf("Artist $it", "Guest ${it * 7}"), isrc = "QZ" + "$it".padStart(10, '0')) }
        val parts = UniversalLink.buildParts("Long", many, twins = FOUR)
        assertTrue(parts.size > 1)
        assertEquals(900, parts.sumOf { it.included })
        for (p in parts) {
            assertTrue(p.url.substringAfter('#').length <= UniversalLink.PART_FRAGMENT)
            assertEquals(FOUR, UniversalLink.parse(p.url)!!.twins)
        }
        assertTrue(UniversalLink.build("Long", many, twins = FOUR).url.substringAfter('#').length <= UniversalLink.MAX_FRAGMENT)
    }

    // ------------------------------------------------------------------ what may be a twin

    @Test fun onlyPlaylistsWithAPublicAddress() {
        assertEquals("https://open.spotify.com/playlist/$SPOTIFY", LinkTwins.of("spotify_bridge@2", SPOTIFY)!!.url)
        assertEquals(LinkTwins.Twin("ytm", YOUTUBE), LinkTwins.of("ytm", "VL$YOUTUBE"))
        assertEquals("https://tidal.com/browse/playlist/$TIDAL", LinkTwins.of("tidal", TIDAL.uppercase())!!.url)
        // Likes, library lists, personal servers, files, addresses with an account's name in them, and ids of another shape.
        val none = listOf(
            "spotify" to MusicProvider.LIKED_ID, "spotify" to null, "spotify" to "short", "ytm" to "LM", "youtube" to "LL", "apple" to "p.library00", "amazon" to "u1",
            "subsonic" to "12", "jellyfin" to DEEZER, "plex" to DEEZER, "emby" to DEEZER, "koel" to DEEZER, "csv" to "Mix", "soundcloud" to "someone/sets/mix", "shared" to "0123456789abcdef",
            "deezer" to "1&x=2", "tidal" to "../$TIDAL",
        )
        for ((p, id) in none) assertNull("$p $id", LinkTwins.of(p, id))
        val likes = object : MemoryService("deezer") { override fun isLikes(playlistId: String?) = playlistId == DEEZER }
        Providers.testDoubles = listOf(likes)
        assertNull(LinkTwins.of("deezer", DEEZER))
    }

    @Test fun theSamePlaylistThroughSimpleSyncs() {
        val a = ref("spotify", SPOTIFY); val nav = ref("subsonic", "7"); val t = ref("tidal", TIDAL); val d = ref("deezer", DEEZER); val y = ref("ytm", YOUTUBE)
        env.store.upsertJob(sync("1", a, nav)); env.store.upsertJob(sync("2", nav, t))
        // Never run, turned off, an archive that only grows: not the same playlist.
        env.store.upsertJob(sync("3", a, d, ran = false)); env.store.upsertJob(sync("4", a, ref("qobuz_web", "5")).copy(enabled = false))
        env.store.upsertJob(sync("5", a, y).copy(archive = true))
        assertEquals(listOf("spotify", "subsonic", "tidal"), same("spotify", SPOTIFY))
        assertEquals(listOf("tidal", "subsonic", "spotify"), same("tidal", TIDAL))
        assertEquals(listOf("ytm"), same("ytm", YOUTUBE))
    }

    @Test fun aPlaylistOthersArePouredIntoIsACopyOfNone() {
        val a = ref("spotify", SPOTIFY); val b = ref("deezer", DEEZER); val all = ref("tidal", TIDAL)
        env.store.upsertJob(sync("1", a, all)); env.store.upsertJob(sync("2", b, all))
        assertEquals(listOf("spotify"), same("spotify", SPOTIFY))
        assertEquals(listOf("tidal"), same("tidal", TIDAL))
        // A two-way pair is one playlist.
        val y = ref("ytm", YOUTUBE)
        env.store.upsertJob(sync("3", a, y)); env.store.upsertJob(sync("4", y, a))
        assertEquals(listOf("spotify", "ytm"), same("spotify", SPOTIFY))
    }

    @Test fun theMembersOfAMultiSync() {
        Providers.testDoubles = listOf(service("spotify", SPOTIFY), service("ytm", YOUTUBE), service("tidal", TIDAL))
        Nway.create(env, "Mix", listOf(ref("tidal", TIDAL) to true, ref("spotify", SPOTIFY) to true, ref("ytm", YOUTUBE) to false))
        assertEquals("not before it ran", listOf("tidal"), same("tidal", TIDAL))
        env.store.update { d -> d.copy(jobs = d.jobs.map { it.copy(lastRunEpoch = 1) }) }
        assertEquals(setOf("tidal", "spotify", "ytm"), same("tidal", TIDAL).toSet())
        assertEquals("tidal", same("tidal", TIDAL).first())
        assertEquals(setOf("tidal", "spotify", "ytm"), same("ytm", YOUTUBE).toSet())
    }

    // ------------------------------------------------------------------ who can open them

    @Test fun aPrivateOneIsLeftOutUntilTheUserOpensIt() = runBlocking {
        val s = service("spotify", SPOTIFY, "private"); val y = service("ytm", YOUTUBE, "private", byLink = true)
        val t = service("tidal", TIDAL, "link", byLink = true); val d = service("deezer", DEEZER)
        val q = service("qobuz", "5", "public").also { it.down = true }
        Providers.testDoubles = listOf(s, y, t, d, q)
        env.store.upsertJob(sync("1", ref("tidal", TIDAL), ref("spotify", SPOTIFY))); env.store.upsertJob(sync("2", ref("tidal", TIDAL), ref("ytm", YOUTUBE)))
        env.store.upsertJob(sync("3", ref("tidal", TIDAL), ref("deezer", DEEZER))); env.store.upsertJob(sync("4", ref("tidal", TIDAL), ref("qobuz", "5")))
        val all = LinkTwins.candidates(env, "tidal", TIDAL).associateBy { it.twin.service }
        assertEquals(listOf("tidal", "spotify", "ytm", "deezer", "qobuz"), all.keys.toList())
        assertEquals(LinkTwins.Reach.LINK, all.getValue("tidal").reach)
        assertEquals(LinkTwins.Reach.NOBODY, all.getValue("spotify").reach)
        // The service does not say, or did not answer: not known, never guessed.
        assertEquals(LinkTwins.Reach.UNKNOWN, all.getValue("deezer").reach)
        assertEquals(LinkTwins.Reach.UNKNOWN, all.getValue("qobuz").reach)
        assertEquals(listOf("tidal", "deezer", "qobuz"), all.values.filter { it.fits }.map { it.twin.service })
        assertFalse(all.getValue("tidal").canOpen)
        // Nothing is changed by looking; on the user's yes, that one alone, by link only where the service has that.
        assertTrue(listOf(s, y, t, d, q).all { it.asked.isEmpty() })
        val opened = LinkTwins.open(env, all.getValue("ytm"))
        assertEquals(LinkTwins.Reach.LINK, opened.reach); assertTrue(opened.fits); assertFalse(opened.canOpen)
        assertEquals(listOf("$YOUTUBE link"), y.asked)
        assertEquals(LinkTwins.Reach.EVERYONE, LinkTwins.open(env, all.getValue("spotify")).reach)
        assertEquals(listOf("$SPOTIFY public=true"), s.asked)
        assertTrue(listOf(t, d, q).all { it.asked.isEmpty() })
    }

    @Test fun someoneElsesPlaylistIsNotOfferedToBeOpened() = runBlocking {
        val s = object : MemoryService("spotify") {
            override val canSetVisibility = true
            override suspend fun playlists(ctx: Env) = super.playlists(ctx).map { it.copy(ownedByMe = false, isPublic = false) }
        }
        s.lists[SPOTIFY] = ArrayList()
        Providers.testDoubles = listOf(s)
        val c = LinkTwins.candidates(env, "spotify", SPOTIFY).single()
        assertEquals(LinkTwins.Reach.NOBODY, c.reach); assertFalse(c.canOpen)
    }
}
