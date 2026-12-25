package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.ReportNames
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The playlists kept an eye on: which can be, what a day's look tells, and that a bad reading tells nothing. */
class WatchedPlaylistsTest {
    private lateinit var env: ContractEnv
    private lateinit var one: Service
    private val now = 1_800_000_000_000L
    private val day = 24 * 60 * 60_000L

    /** [link]: a service read by links only, that lists nothing of its own. */
    class Service(id: String, private val link: Boolean = false) : MemoryService(id) {
        val others = HashSet<String>()
        var connected = true
        var lost = 0
        override val requiresAuth get() = !link
        override val linkOnly get() = link
        override fun isConnected(ctx: Env) = connected
        override fun leftOut(playlistId: String) = lost
        override suspend fun playlists(ctx: Env): List<Playlist> = if (link) emptyList() else super.playlists(ctx).map { it.copy(ownedByMe = it.id !in others) }
    }

    private fun t(n: Int) = Track(id = "s$n", title = "Song number $n", artists = listOf("Band $n"))

    @Before fun setUp() {
        env = ContractEnv(); FileStore.install(env.store); shrinkRereadMs = 0
        one = Service("one"); connected(env, one)
        one.lists["indie"] = (1..10).map(::t).toMutableList(); one.names["indie"] = "Marta's Indie"; one.others += "indie"
    }
    @After fun tearDown() { Providers.testDoubles = emptyList(); Providers.install(emptyList()) }

    private fun why(provider: String, id: String, name: String = "X", own: Boolean? = false) = WatchedPlaylists.problem(env, provider, id, name, own)
    private fun add(id: String = "indie", at: Long = now) = runBlocking { WatchedPlaylists.add(env, "one", id, now = at) }
    private fun look(at: Long, all: Boolean = false) = runBlocking { WatchedPlaylists.look(env, at, all) }

    @Test fun whatChangedSinceIsNewsOnceADay() {
        assertEquals("the name comes from the service", "Marta's Indie", add().name)
        assertFalse("read now: not again today", WatchedPlaylists.due(env, now + 60_000))
        one.lists["indie"]!!.removeAt(0); one.lists["indie"]!! += listOf(t(11), t(12), t(13))
        assertEquals(0, look(now + 60_000))
        assertTrue(WatchedPlaylists.due(env, now + day))
        assertEquals(1, look(now + day))
        val e = PlaylistNotices.entries(env, now + day).single()
        assertEquals(PlaylistNotices.Kind.WATCHED, e.kind)
        assertEquals(listOf("s11", "s12", "s13") to listOf("s1"), e.came.map { it.id } to e.went.map { it.id })
        assertEquals("Marta's Indie" to "notices_new(3), notices_went(1)", PlaylistNotices.notice(env, now + day)!!.let { it.title to it.text })
        assertEquals("nothing new the day after", 0, look(now + 2 * day))
        assertEquals(1, PlaylistNotices.entries(env, now + 2 * day).size)
    }

    @Test fun listsThatRenewThemselvesAreRefusedWithTheReason() {
        val sp = Service("spotify_bridge"); connected(env, sp, Service("ytm"))
        assertEquals("watch_renews(daylist • chill)", why("spotify_bridge", "p", "daylist • chill"))
        assertEquals("watch_renews(X)", why("spotify_bridge", "37i9dQZF1DX"))
        assertEquals("watch_renews(Discover Mix)", why("ytm", "p", "Discover Mix", own = true))
        assertNull("the user's own list with such a name is theirs", why("spotify_bridge", "p", "Chill Mix", own = true))
        // By its link it has no name until the service says it.
        sp.lists["d"] = mutableListOf(t(1)); sp.names["d"] = "Release Radar"; sp.others += "d"
        assertEquals("watch_renews(Release Radar)", runCatching { runBlocking { WatchedPlaylists.add(env, "spotify_bridge", "d", now = now) } }.exceptionOrNull()?.message)
        assertTrue(WatchedPlaylists.list(env).isEmpty())
    }

    /** Spotify's rule for a personal key: said before the playlist is chosen, not when it fails. */
    @Test fun aSpotifyKeyThatReadsOnlyOnesOwnSaysSoFirst() = runBlocking {
        val sp = Service("spotify"); connected(env, sp)
        assertEquals("watch_spotify_key", WatchedPlaylists.limit(env, "spotify"))
        assertEquals("watch_spotify_key", why("spotify", "theirs"))
        assertNull(why("spotify", "mine", own = true))
        // A link to one of the user's own.
        sp.lists["mine"] = mutableListOf(t(1))
        assertEquals("mine", WatchedPlaylists.add(env, "spotify", "mine", now = now).playlistId)
        // With another route that reads them there is nothing to say.
        val web = Service("spotify_bridge"); connected(env, sp, web)
        assertEquals("spotify_bridge", WatchedPlaylists.reader(env, "spotify", "theirs")?.id)
        web.connected = false
        assertEquals("spotify", WatchedPlaylists.reader(env, "spotify", "theirs")?.id)
        assertNull(WatchedPlaylists.reader(env, "deezer", "1"))
    }

    @Test fun twentyAtMostAndNoneTwice() {
        (1..WatchedPlaylists.MAX).forEach { one.lists["p$it"] = mutableListOf(t(it)); add("p$it") }
        assertEquals("watch_full(20)", why("one", "indie"))
        assertEquals("watch_already(X)", why("one", "p3"))
        assertTrue(WatchedPlaylists.remove(env, "one", "p3"))
        assertNull(why("one", "indie"))
        assertFalse(WatchedPlaylists.remove(env, "one", "p3"))
        assertEquals("watch_not_this", WatchedPlaylists.problem(env, "one", MusicProvider.ALBUMS_ID, "Albums"))
    }

    @Test fun aListingInPartOrSuddenlyEmptyIsNoNews() {
        add()
        one.lost = 4
        assertEquals(0, look(now + day))
        assertEquals("watch_short(one,10,14)", WatchedPlaylists.look(env, WatchedPlaylists.list(env)[0])!!.why)
        one.lost = 0
        val songs = one.lists["indie"]!!.toList(); one.lists["indie"]!!.clear()
        assertEquals(0, look(now + 2 * day)); assertTrue(PlaylistNotices.entries(env, now + 2 * day).isEmpty())
        one.lists["indie"]!!.addAll(songs + t(11))
        assertEquals("back the day after, with what is new", 1, look(now + 3 * day))
        assertEquals(1 to 0, PlaylistNotices.entries(env, now + 3 * day).single().let { it.came.size to it.went.size })
        one.lists["indie"]!!.clear()
        assertEquals(0, look(now + 4 * day))
        assertEquals("empty for a day: it is so", 1, look(now + 5 * day))
        assertEquals(11 - 1, PlaylistNotices.entries(env, now + 5 * day).single().went.size)
    }

    /** One that fails does not stop the others, says since when, and its name is in no log. */
    @Test fun oneThatCannotBeReadIsSaidOnThePageAndStopsNoOther() {
        one.lists["a"] = mutableListOf(t(1)); add("a"); add()
        one.lists.remove("a"); one.lists["indie"]!! += t(11)
        env.logs.clear()
        assertEquals(1, look(now + day))
        val l = WatchedPlaylists.look(env, WatchedPlaylists.list(env).first { it.playlistId == "a" })!!
        assertEquals(now to now + day, l.at to l.failing)
        look(now + 2 * day)
        assertEquals("since the first time", now + day, WatchedPlaylists.look(env, WatchedPlaylists.list(env).first { it.playlistId == "a" })!!.failing)
        one.connected = false
        look(now + 3 * day)
        assertTrue(env.logs.filter { it.startsWith("[watch]") }.none { "Marta" in it || "\"a\"" in it })
    }

    @Test fun aSourceReadByLinksOnlyCanBeWatched() = runBlocking {
        val sc = Service("soundcloud", link = true); connected(env, sc)
        sc.lists["dj/sets/x"] = mutableListOf(t(1)); sc.names["dj/sets/x"] = "Set"
        assertEquals("Set", WatchedPlaylists.add(env, "soundcloud", "dj/sets/x", now = now).name)
        sc.lists["dj/sets/x"]!! += t(2)
        assertEquals(1, WatchedPlaylists.look(env, now + day))
    }

    @Test fun nothingIsKeptOfOneThatCannotBeRead() {
        assertTrue(runCatching { add("nowhere") }.exceptionOrNull() is ProviderException)
        // Two apart is how some services count; four are missing.
        one.lost = 4
        assertEquals("watch_short(one,10,14)", runCatching { add() }.exceptionOrNull()?.message)
        assertTrue(WatchedPlaylists.list(env).isEmpty())
    }

    @Test fun stoppingForgetsItsNews() {
        add(); one.lists["indie"]!! += t(11); look(now + day)
        assertEquals(1, PlaylistNotices.entries(env, now + day).size)
        WatchedPlaylists.remove(env, "one", "indie")
        assertTrue(PlaylistNotices.entries(env, now + day).isEmpty())
        assertTrue(WatchedPlaylists.looks(env).isEmpty())
    }

    @Test fun theListGoesWithTheBackupAndJoinsTheOneThere() {
        add()
        val file = ConfigBackup.export(env, "test")
        val other = ContractEnv()
        other.store.updateSettings { it.copy(watched = listOf(WatchedPlaylist("one", "x", "X"))) }
        ConfigBackup.import(other, ConfigBackup.read(file))
        assertEquals(setOf("indie", "x"), WatchedPlaylists.list(other).mapTo(HashSet()) { it.playlistId })
    }

    @Test fun itsNameIsHiddenInAReport() {
        add()
        assertFalse("Marta" in ReportNames(env).hide("reading Marta's Indie: 10 songs"))
    }
}
