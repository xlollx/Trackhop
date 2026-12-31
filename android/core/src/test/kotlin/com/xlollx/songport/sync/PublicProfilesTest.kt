package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.DeezerProfiles
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Somebody's public profile: which links are one, what is read of it, and how it is followed. */
class PublicProfilesTest {
    private lateinit var env: ContractEnv
    private lateinit var one: Site
    private lateinit var two: MemoryService
    private val now = 1_800_000_000_000L
    private val day = 24 * 60 * 60_000L

    /** A service that needs no account to show a profile. */
    class Site : MemoryService("one") {
        val shown = LinkedHashMap<String, String>()
        var who = "Anna"
        var down = false
        override fun isConnected(ctx: Env) = false
        override fun readsProfiles(ctx: Env) = true
        override suspend fun publicProfile(ctx: Env, id: String): PublicProfile {
            if (down) throw ProviderException("no")
            return PublicProfile("7", who, shown.map { (id, name) -> Playlist(id, name, 3) })
        }
    }

    @Before fun setUp() {
        env = ContractEnv(); FileStore.install(env.store)
        one = Site(); two = MemoryService("two"); connected(env, one, two)
        one.shown["a"] = "Mix"; one.shown["b"] = "Rain"
    }
    @After fun tearDown() { Providers.testDoubles = emptyList(); Providers.install(emptyList()) }

    private fun follow(handled: List<String> = listOf("a", "b"), placing: FolderPlacing = FolderPlacing.NONE) = runBlocking {
        val of = PublicProfiles.read(env, one, "7")
        FolderSyncs.keep(env, "one", of.shelf, "two", Schedule.DAILY, placing, handled, now, KeptKind.PROFILE)!!
    }
    private fun look(at: Long, only: String? = null): List<SyncJob> = runBlocking { FolderSyncs.look(env, at, only = only) }

    // ---------------------------------------------------------------- links

    @Test fun theLinksOfProfiles() {
        val of = mapOf(
            "https://open.spotify.com/user/some.one_1?si=abc" to ("spotify" to "some.one_1"),
            "https://open.spotify.com/intl-it/user/31xyz" to ("spotify" to "31xyz"),
            "spotify:user:31xyz" to ("spotify" to "31xyz"),
            "Look: https://www.deezer.com/en/profile/123456 nice" to ("deezer" to "123456"),
            "https://www.deezer.com/profile/123456" to ("deezer" to "123456"),
            "https://tidal.com/browse/user/123456789" to ("tidal" to "123456789"),
            "https://listen.tidal.com/user/123456789/playlists" to ("tidal" to "123456789"),
            "https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa/playlists" to ("youtube" to "UCaaaaaaaaaaaaaaaaaaaaaa"),
            "https://music.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa" to ("youtube" to "UCaaaaaaaaaaaaaaaaaaaaaa"),
            "https://youtube.com/@some-name/playlists" to ("youtube" to "@some-name"),
            "https://www.youtube.com/@caf%C3%A9" to ("youtube" to "@café"),
            "https://soundcloud.com/some-name" to ("soundcloud" to "some-name"),
            "https://m.soundcloud.com/some-name/sets?x=1" to ("soundcloud" to "some-name"),
            "https://audius.co/some_name" to ("audius" to "some_name"),
            "https://listenbrainz.org/user/some%20one/playlists/" to ("listenbrainz" to "some one"),
        )
        of.forEach { (link, want) -> assertEquals(link, PublicProfiles.Ref(want.first, want.second), PublicProfiles.parse(link)) }
    }

    /** The link of a playlist, a song or a page of the site is none: it goes where it went. */
    @Test fun theOtherLinksAreNone() {
        for (link in listOf(
            "https://open.spotify.com/playlist/37i9dQabc", "https://open.spotify.com/user/someone/playlist/37i9dQabc", "https://open.spotify.com/artist/37i9dQabc",
            "https://www.deezer.com/it/playlist/123", "https://www.deezer.com/en/artist/123", "https://tidal.com/browse/artist/123",
            "https://soundcloud.com/some-name/sets/a-set", "https://soundcloud.com/some-name/a-song", "https://soundcloud.com/some-name/likes", "https://soundcloud.com/discover", "https://soundcloud.com/you/sets",
            "https://on.soundcloud.com/abc", "https://audius.co/trending", "https://audius.co/some_name/a-song", "https://music.youtube.com/watch?v=abcdefghijk&list=PLabc",
            "https://www.youtube.com/watch?v=abcdefghijk", "https://notsoundcloud.com/some-name", "https://example.org/user/some-name", "just words", "",
        )) assertNull(link, PublicProfiles.parse(link))
    }

    @Test fun whoCannotReadItIsToldInWords() {
        fun why(service: String) = assertThrows(ProviderException::class.java) { PublicProfiles.readerOf(env, PublicProfiles.Ref(service, "1")) }.message
        assertEquals("profile_spotify", why("spotify"))
        assertTrue(why("tidal")!!, why("tidal")!!.startsWith("link_not_connected"))
        assertEquals("one", PublicProfiles.readerOf(env, PublicProfiles.Ref("one", "7")).id)
        one.shown.clear()
        assertTrue(assertThrows(ProviderException::class.java) { runBlocking { PublicProfiles.read(env, one, "7") } }.message!!.startsWith("profile_empty"))
    }

    // ---------------------------------------------------------------- what is read

    @Test fun ofDeezerOnlyWhatTheProfileMade() {
        val page = parseJson("""{"data":[
            {"id":11,"title":"Loved Tracks","is_loved_track":true,"public":true,"nb_tracks":9,"creator":{"id":7,"name":"Anna"}},
            {"id":12,"title":"Mix","public":true,"nb_tracks":3,"creator":{"id":7,"name":"Anna"}},
            {"id":13,"title":"Hidden","public":false,"nb_tracks":3,"creator":{"id":7,"name":"Anna"}},
            {"id":14,"title":"Somebody else's","public":true,"nb_tracks":3,"creator":{"id":8,"name":"Bea"}}],"total":4}""")
        assertEquals(listOf("11" to "Anna · Loved Tracks", "12" to "Mix"), DeezerProfiles.listsOf(page, "7", "Anna").map { it.id to it.name })
    }

    @Test fun ofSoundCloudThePublicSetsByTheirPages() {
        val page = parseJson("""{"collection":[
            {"kind":"playlist","id":1,"title":"Tapes","permalink_url":"https://soundcloud.com/some-name/sets/tapes","sharing":"public","track_count":4,"tracks":[]},
            {"kind":"playlist","id":2,"title":"Mine","permalink_url":"https://soundcloud.com/some-name/sets/mine/s-abc","sharing":"private","track_count":4,"tracks":[]}],"next_href":null}""")
        assertEquals(listOf("some-name/sets/tapes" to "Tapes"), SoundCloudPublic.setsOf(page).map { it.id to it.name })
    }

    // ---------------------------------------------------------------- followed

    @Test fun aPlaylistMadeLaterGetsItsOwnSync() {
        val k = follow(placing = FolderPlacing.PREFIX)
        assertEquals(KeptKind.PROFILE to "Anna", k.kind to k.name)
        assertTrue(look(now + day).isEmpty())
        one.shown["c"] = "New"; one.shown.remove("a")
        val made = look(now + 2 * day).single()
        assertEquals(PlaylistRef("one", "c", "New") to PlaylistRef("two", playlistName = "Anna / New"), made.source to made.target)
        assertEquals("Anna" to listOf("New"), PlaylistNotices.entries(env, now + 2 * day).single().let { it.name to it.came.map { t -> t.title } })
        one.who = "Anna B"
        look(now + 3 * day)
        assertEquals("a new name is followed", "Anna B", FolderSyncs.list(env).single().name)
        one.who = "7"
        look(now + 4 * day)
        assertEquals("not told this time: the one known stays", "Anna B", FolderSyncs.list(env).single().name)
    }

    /** From a link alone nobody has seen the list: a few start at once, many wait. */
    @Test fun followedUnseenManyWait() {
        val k = follow(handled = emptyList())
        assertEquals(listOf("a", "b"), look(now, k.id).map { it.source.playlistId })
        FolderSyncs.stop(env, k.id); env.store.update { it.copy(jobs = emptyList()) }
        (1..FolderSyncs.ASK_OVER).forEach { one.shown["n$it"] = "N$it" }
        val again = follow(handled = emptyList())
        assertTrue(look(now, again.id).isEmpty())
        assertEquals(12, FolderSyncs.look(env, again)!!.waiting.size)
        assertEquals(12, runBlocking { FolderSyncs.answer(env, again.id, true) }.size)
    }

    @Test fun aBadReadingChangesNothing() {
        follow(); val before = FolderSyncs.list(env)
        one.shown.clear(); assertTrue(look(now + day).isEmpty())
        assertEquals("folder_unread", FolderSyncs.look(env, before[0])!!.why.substringBefore('('))
        one.shown["z"] = "Z"; one.down = true; assertTrue(look(now + 2 * day).isEmpty())
        assertEquals(before, FolderSyncs.list(env))
        assertTrue(env.store.data.jobs.isEmpty())
    }

    /** The same account's folder with the same id is another thing kept. */
    @Test fun aFolderAndAProfileAreTwoThings() {
        val k = follow()
        val f = FolderSyncs.keep(env, "one", k.folder, "two", Schedule.DAILY, FolderPlacing.NONE, emptyList(), now)!!
        assertEquals(2, FolderSyncs.list(env).size)
        assertTrue(f.id != k.id)
        assertEquals(k.id, follow().id)
    }
}
