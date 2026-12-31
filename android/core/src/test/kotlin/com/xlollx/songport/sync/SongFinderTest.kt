package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.data.QuotaDay
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.SyncJob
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

/** "Where is this song?": what is found in the copies, how old they are, and what taking a song out or adding it really does. */
class SongFinderTest {
    private lateinit var env: ContractEnv
    private lateinit var one: Service
    private lateinit var two: Service
    private val now = 1_800_000_000_000L
    private val day = 24 * 60 * 60_000L

    /** A service with an account: [others]: playlists that are not the user's; [single]: takes out one entry of several. */
    class Service(id: String, private val single: Boolean = false) : MemoryService(id) {
        val others = HashSet<String>()
        val liked = ArrayList<Track>()
        var reads = 0
        var searches = 0
        var removed = ArrayList<List<Track>>()
        var refuses: Exception? = null
        override val requiresAuth = true
        override val removesSingleEntry get() = single
        override suspend fun playlists(ctx: Env): List<Playlist> = super.playlists(ctx).map { it.copy(ownedByMe = it.id !in others) }
        override suspend fun tracks(ctx: Env, playlistId: String): List<Track> { reads++; refuses?.let { throw it }; return if (playlistId == MusicProvider.LIKED_ID) liked.toList() else super.tracks(ctx, playlistId) }
        override suspend fun search(ctx: Env, track: Track): List<Track> { searches++; return super.search(ctx, track) }
        override suspend fun removeTracks(ctx: Env, playlistId: String, tracks: List<Track>) {
            removed += tracks
            val list = lists[playlistId]!!
            if (single) tracks.forEach { t -> list.removeAt(list.indexOfFirst { it.itemId == t.itemId }) } else { val ids = tracks.map { it.id }.toSet(); list.removeAll { it.id in ids } }
        }
    }

    private fun t(id: String, title: String, artist: String = "Linkin Park", album: String = "", isrc: String? = null) =
        Track(id = id, title = title, artists = listOf(artist), album = album, durationMs = 216_000, isrc = isrc)

    @Before fun setUp() {
        env = ContractEnv()
        one = Service("one"); two = Service("two", single = true)
        connected(env, one, two)
        shrinkRereadMs = 0
        FileStore.install(env.store)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); Providers.install(emptyList()) }

    private fun note(p: MusicProvider, id: String, vararg tracks: Track, name: String = id, own: Boolean? = true, at: Long = now) = SongFinder.note(env, p.id, id, name, tracks.toList(), own, at)
    private fun search(q: String) = SongFinder.search(env, q, now)
    private fun places(q: String) = search(q).songs.first().places.map { it.list.playlistId }

    // ------------------------------------------------------------------ finding it

    @Test fun aSongIsFoundInEveryPlaylistThatHasItWithItsPlace() {
        note(one, "Car", t("a", "Numb"), t("b", "In the End", isrc = "USWB10002399"))
        note(two, "Rock 2000", t("x", "In The End", isrc = "USWB10002399"), t("y", "Heavy"))
        note(one, "Jazz", t("c", "Naima", "John Coltrane"))
        val a = search("in the end linkin park")
        assertEquals(3, a.lists)
        val s = a.songs.single()
        assertEquals(listOf("Car" to 2, "Rock 2000" to 1), s.places.map { it.list.playlistId to it.position })
        assertEquals(listOf("", ""), s.places.map { it.other })
        assertEquals(now, a.oldest)
    }

    /** The words in any order, without capitals, accents, apostrophes; a name with a sign in it both ways. */
    @Test fun wordsAreFoundAsPeopleTypeThem() {
        note(one, "p", t("1", "Don't Stop Me Now", "Queen"), t("2", "Déjà Vu", "Beyoncé"), t("3", "Back in Black", "AC/DC"), t("4", "夜に駆ける", "YOASOBI"), t("5", "So What", "P!nk", album = "Funhouse"))
        for ((typed, id) in listOf("dont stop queen" to "1", "queen don’t" to "1", "deja beyonce" to "2", "BEYONCÉ déjà" to "2", "acdc black" to "3", "ac dc" to "3", "夜に" to "4", "yoasobi" to "4", "funhouse" to "5", "so wha" to "5"))
            assertEquals(typed, listOf(id), search(typed).songs.flatMap { it.places }.map { it.track.id })
        // Letters that no accent makes: found as they are typed without their key, here as in every other search (SearchText).
        note(one, "letters", t("6", "Straße", "Søren Łuk"), t("7", "Işık", "Çağ"), t("8", "ﾛﾏﾝｽ", "Đura"))
        for ((typed, id) in listOf("strasse" to "6", "STRASSE luk" to "6", "soren" to "6", "isik" to "7", "ışık çağ" to "7", "ロマンス" to "8", "ろまんす" to "8", "dura" to "8"))
            assertEquals(typed, listOf(id), search(typed).songs.flatMap { it.places }.map { it.track.id })
        assertTrue("the middle of a word is another word", search("ueen").songs.isEmpty())
        assertTrue("one letter would be the whole library", search("s").songs.isEmpty())
        assertTrue(search("  ").songs.isEmpty())
        assertEquals("still says where it would look", 2, search("").lists)
    }

    @Test fun aLetterWrongStillFindsItButOnlyWhenNothingElseDoes() {
        note(one, "p", t("1", "Numb"), t("2", "Yellow", "Coldplay"))
        assertEquals("1", search("numb linken").songs.single().track.id)
        assertEquals("2", search("yelow coldpley").songs.single().track.id)
        note(one, "q", t("3", "Linken Lawn", "Someone"))
        assertEquals("asked for as written", listOf("3"), search("linken").songs.map { it.track.id })
    }

    @Test fun otherVersionsAreToldApartAndARemasterIsNot() {
        note(one, "a", t("1", "In the End")); note(one, "b", t("2", "In the End (Remastered 2020)")); note(two, "c", t("3", "In the End - Live at Milton Keynes")); note(two, "d", t("4", "In the End", album = "Live in Texas"))
        val s = search("in the end").songs.single()
        assertEquals("1", s.track.id)
        assertEquals(mapOf("a" to "", "b" to "", "c" to "In the End - Live at Milton Keynes", "d" to "In the End (Live in Texas)"), s.places.associate { it.list.playlistId to it.other })
        assertEquals("the same one first", listOf("a", "b"), s.places.take(2).map { it.list.playlistId })
    }

    /** Whatever order the disk gives the copies in, a song has its plain name. */
    @Test fun aSongIsCalledByItsPlainName() {
        listOf("e", "f", "g", "h").forEach { note(one, it, t("r$it", "Numb (Remastered 2020)")) }
        note(two, "z", t("9", "Numb"))
        assertEquals("9", search("numb").songs.single().track.id)
    }

    /** A song shared from another app: that song first, whatever else has its words. */
    @Test fun aSharedSongIsTheFirstAnswer() {
        note(one, "a", t("1", "Hello", "Adele"), t("2", "Hello Again", "Adele"), t("3", "Hello", "Lionel Richie"))
        note(one, "b", t("2", "Hello Again", "Adele"))
        val s = SongFinder.where(env, t("zz", "Hello - Live", "Adele"), now).songs
        assertEquals("1", s.first().places.single().track.id)
        assertEquals("the one shared is live: the studio take is the other version", "Hello", s.first().places.single().other)
        assertTrue(s.none { it.track.id == "3" })
    }

    @Test fun whereItIsMissingAreTheListsThatGoTogether() {
        note(one, "car1", t("1", "Numb"), name = "Car"); note(two, "car2", t("9", "Heavy"), name = "car "); note(two, "other", t("9", "Heavy"), name = "Gym")
        note(two, "copy", t("9", "Heavy"), name = "Best of"); note(one, "theirs", t("9", "Heavy"), name = "Car", own = false)
        env.store.upsertJob(SyncJob(id = "j", name = "J", source = PlaylistRef("one", "car1", "Car"), target = PlaylistRef("two", "copy", "Best of")))
        assertEquals(setOf("car2", "copy"), search("numb").songs.single().missing.mapTo(HashSet()) { it.playlistId })
        // One added to the copy by hand is not missing from the list it is made from.
        note(two, "copy", t("9", "Heavy"), t("8", "Only There"), name = "Best of")
        assertEquals(emptyList<String>(), search("only there").songs.single().missing.map { it.playlistId })
    }

    @Test fun somebodyElsesListsAndServicesNoLongerConnectedAreNotLookedIn() {
        note(one, "mine", t("1", "Numb")); note(one, "theirs", t("1", "Numb"), own = false); SongFinder.note(env, "gone", "x", "X", listOf(t("1", "Numb")), true, now)
        assertEquals(listOf("mine"), places("numb"))
        assertEquals(1, search("numb").lists)
    }

    // ------------------------------------------------------------------ the copies

    @Test fun whatASyncReadsIsThereToSearchAndSaysWhenItWasRead() {
        PlaylistHistory.record(env, one, "p", "Car", listOf(t("1", "Numb")), now - 3 * day)
        PlaylistHistory.settle()
        assertEquals(now - 3 * day, search("numb").songs.single().places.single().list.readAt)
        // Read again and the same: today's reading, though nothing was written.
        PlaylistHistory.record(env, one, "p", "Car", listOf(t("1", "Numb")), now)
        PlaylistHistory.settle()
        assertEquals(now, search("numb").songs.single().places.single().list.readAt)
        PlaylistHistory.setDays(env, 0)
        assertEquals("the time machine turned off: nothing read stays", 0, search("numb").lists)
        PlaylistHistory.record(env, one, "p", "Car", listOf(t("1", "Numb")), now); PlaylistHistory.settle()
        assertEquals(0, search("numb").lists)
    }

    /** The first time after the update: what the time machine already has is there at once. */
    @Test fun theTimeMachinesPlaylistsAreThereTheFirstTime() {
        PlaylistHistory.record(env, one, "p", "Car", listOf(t("1", "Numb")), now - 2 * day); PlaylistHistory.settle()
        SongFinder.clear(env)
        SongFinder.seed(env)
        assertEquals(listOf("p"), places("numb"))
        note(one, "p", t("2", "Heavy"), at = now)
        SongFinder.seed(env)
        assertTrue("a copy that is there is left alone", search("numb").songs.isEmpty())
    }

    @Test fun aSongsOddCharactersComeBackAsTheyWere() {
        val odd = Track(id = "sp|1", title = "A\tB\nC", artists = listOf("X, Y", "Z"), album = "É ''", durationMs = 1, isrc = "ITAAA0000001", uri = "u:1", explicit = false)
        note(one, "p", odd, t("2", "Heavy"))
        val back = search("heavy").songs.single().places.single().track
        assertEquals("2", back.id)
        val first = search("ab c").songs.ifEmpty { search("a b c").songs }.single().track
        assertEquals(odd.copy(title = "A B C"), first)
    }

    @Test fun readingAgainTakesTheUsersOwnAndForgetsWhatIsGone() = runBlocking {
        one.lists["a"] = mutableListOf(t("1", "Numb")); one.lists["b"] = mutableListOf(t("1", "Numb")); one.others += "b"
        note(one, "deleted", t("1", "Numb"), at = now - 9 * day)
        val r = SongFinder.refresh(env, now = now)
        assertEquals(1, r.read)
        assertEquals(listOf("a"), places("numb"))
        val before = one.reads
        SongFinder.refresh(env, now = now + 60_000)
        assertEquals("just read: not again", before, one.reads)
    }

    @Test fun aServiceThatSaysSlowDownIsLeftAlone() = runBlocking {
        (1..6).forEach { one.lists["p$it"] = mutableListOf(t("1", "Numb")) }
        two.lists["q"] = mutableListOf(t("1", "Numb"))
        one.refuses = ProviderException("slow down", code = 429)
        val r = SongFinder.refresh(env, now = now)
        assertEquals("one question, not six", 1, one.reads)
        assertEquals(6, r.failed.size)
        assertEquals("the other service goes on", 1, r.read)
    }

    /** YouTube's day is for the syncs: a reading takes a fifth of it at most, and nothing once half is gone. */
    @Test fun youtubesQuotaIsSpared() = runBlocking {
        val yt = Service("youtube")
        connected(env, yt)
        (1..30).forEach { n -> yt.lists["p$n"] = (1..5_000).map { t("$n-$it", "Song $it") }.toMutableList() }
        assertEquals("100 units each, 2,000 in all: the service of the test counts none", 0, SongFinder.refresh(env, now = now).later)
        SongFinder.clear(env)
        env.store.update { it.copy(quota = mapOf("youtube" to QuotaDay(QuotaMeter.dayKey(), 4_950))) }
        val r = SongFinder.refresh(env, now = now)
        assertEquals(0 to 30, r.read to r.later)
    }

    // ------------------------------------------------------------------ taking it out

    @Test fun takingItOutReadsThePlaylistAgainAndTakesThatOneOnly() = runBlocking {
        two.lists["p"] = mutableListOf(t("1", "Numb").copy(itemId = "e1"), t("2", "Heavy").copy(itemId = "e2"), t("1", "Numb").copy(itemId = "e3"))
        note(two, "p", t("1", "Numb"), t("2", "Heavy"), t("1", "Numb"), at = now - 5 * day)
        val place = search("numb").songs.single().places[1]
        assertEquals(3, place.position)
        val ask = SongFinder.removal(env, "two", "p", place.track, place.position)
        assertEquals(3, ask.position); assertEquals(2, ask.copies); assertFalse(ask.all)
        assertTrue(SongFinder.remove(env, "two", "p", place.track, ask.position))
        assertEquals(listOf("e1", "e2"), two.lists["p"]!!.map { it.itemId })
        assertEquals("the copy knows", listOf(1), search("numb").songs.single().places.map { it.position })
    }

    /** Where a removal is by song, every copy of it goes: said before. */
    @Test fun whereAllTheCopiesGoItIsSaidFirst() = runBlocking {
        one.lists["p"] = mutableListOf(t("1", "Numb"), t("2", "Heavy"), t("1", "Numb"))
        val ask = SongFinder.removal(env, "one", "p", t("1", "Numb"), 1)
        assertTrue(ask.all); assertEquals(2, ask.copies)
        SongFinder.remove(env, "one", "p", t("1", "Numb"), 1)
        assertEquals(listOf("2"), one.lists["p"]!!.map { it.id })
    }

    @Test fun aSongNoLongerThereIsSaidAndNothingIsTouched() = runBlocking {
        one.lists["p"] = mutableListOf(t("2", "Heavy"))
        note(one, "p", t("1", "Numb"), t("2", "Heavy"), at = now - 5 * day)
        val ask = SongFinder.removal(env, "one", "p", t("1", "Numb"), 1)
        assertNull(ask.entry); assertNull(ask.problem)
        assertFalse(SongFinder.remove(env, "one", "p", t("1", "Numb"), 1))
        assertTrue(one.removed.isEmpty())
        assertTrue("and the search knows it now", search("numb").songs.isEmpty())
    }

    /** Between the question and the answer a sync moved the songs: the song goes, not whatever stands there now. */
    @Test fun aSongThatMovedIsStillTheOneTakenOut() = runBlocking {
        two.lists["p"] = mutableListOf(t("1", "Numb").copy(itemId = "e1"), t("2", "Heavy").copy(itemId = "e2"))
        val ask = SongFinder.removal(env, "two", "p", t("1", "Numb"), 1)
        two.lists["p"]!!.add(0, t("7", "New").copy(itemId = "e7"))
        SongFinder.remove(env, "two", "p", ask.entry!!, ask.position)
        assertEquals(listOf("e7", "e2"), two.lists["p"]!!.map { it.itemId })
    }

    @Test fun somebodyElsesPlaylistIsNotTheUsersToChange() = runBlocking {
        one.lists["p"] = mutableListOf(t("1", "Numb")); one.others += "p"
        assertEquals("finder_not_yours(p)", SongFinder.removal(env, "one", "p", t("1", "Numb"), 1).problem)
        assertTrue(runCatching { SongFinder.remove(env, "one", "p", t("1", "Numb"), 1) }.isFailure)
        assertEquals(1, one.lists["p"]!!.size)
    }

    @Test fun theSyncsThatWouldUndoItOrCarryItAreNamed() = runBlocking {
        one.lists["p"] = mutableListOf(t("1", "Numb")); two.lists["q"] = mutableListOf(t("1", "Numb"))
        fun job(id: String, from: PlaylistRef, to: PlaylistRef, change: (SyncJob) -> SyncJob = { it }) = env.store.upsertJob(change(SyncJob(id = id, name = id, source = from, target = to)))
        val p = PlaylistRef("one", "p", "p"); val q = PlaylistRef("two", "q", "q")
        job("copies in", q, p)
        job("copies out", p, q) { it.copy(mirrorRemovals = true) }
        job("only adds out", p, PlaylistRef("two", "r", "r"))
        job("archive", p, PlaylistRef("two", "s", "s")) { it.copy(mirrorRemovals = true, archive = true) }
        job("off", q, p) { it.copy(enabled = false) }
        job("both ways", q, p) { it.copy(twoWayRemovals = true, linkedJobId = "x") }
        val r = SongFinder.removal(env, "one", "p", t("1", "Numb"), 1)
        assertEquals(listOf("copies in"), r.putBack)
        assertEquals(setOf("copies out", "both ways"), r.reach.toSet())
    }

    // ------------------------------------------------------------------ adding it

    /** Another playlist of that service has it: no search, YouTube has a hundred a day. */
    @Test fun aSongTheServiceAlreadyHasSomewhereIsNotSearched() = runBlocking {
        two.lists["q"] = mutableListOf(t("9", "Heavy")); two.lists["r"] = mutableListOf(t("x", "Numb"))
        note(two, "r", t("x", "Numb")); note(one, "p", t("1", "Numb"))
        val a = SongFinder.adding(env, "two", "q", t("1", "Numb"), "one")
        assertEquals("x", a.track?.id); assertFalse(a.already); assertEquals(0, two.searches)
        assertTrue(SongFinder.add(env, "two", "q", a.track!!))
        assertEquals(listOf("9", "x"), two.lists["q"]!!.map { it.id })
        assertFalse("once is enough", SongFinder.add(env, "two", "q", a.track!!))
        assertTrue(SongFinder.adding(env, "two", "q", t("1", "Numb"), "one").already)
        two.catalogue += t("z", "Faint")
        assertEquals("z", SongFinder.adding(env, "two", "q", t("5", "Faint"), "one").track?.id)
        assertNull(SongFinder.adding(env, "two", "q", t("6", "Nobody Knows It", "Nobody"), "one").track)
    }

    // ------------------------------------------------------------------ large libraries

    /** Playlists of songs made up of a few words; one song in fifty has a word near "river", another one near "number". */
    private fun library(lists: Int, songs: Int): ContractEnv {
        val e = ContractEnv()
        connected(e, one, two)
        fun near(n: Int, word: String) = if (n % 50 == 0) " " + word.replace('*', 'a' + n / 50 % 24) else ""
        for (l in 0 until lists) SongFinder.note(e, if (l % 2 == 0) "one" else "two", "p$l", "Playlist $l", (0 until songs).map {
            val n = (l * 7_919 + it * 61) % 60_000 + 1
            Track(id = "id$n", title = "Song of ${WORDS[n % WORDS.size]} number $n", artists = listOf("Band ${WORDS[n % 7]} ${n % 900}"), album = "Album ${n % 3_000}${near(n, "riv*r")}${near(n + 7, "numb*r")}", durationMs = 200_000, isrc = "ITAAA%07d".format(n))
        }, true, now)
        return e
    }

    private val asked = listOf("one song" to "river number 4321", "common words" to "song band", "a letter wrong" to "rivwr number 4321", "two wrong" to "riv1r numb1r 4321", "nothing" to "qwertyuiop")

    /**
     * 200 playlists of 1,000 songs: how many times a search goes through them, counted and not timed. As typed once, and
     * once more for a letter wrong, however many of the library's words are near it (some twenty here); the lines that
     * have the longest word are looked at again for each word. The phone's own time is in SongFinderSpeedTest's log.
     */
    @Test fun aLargeLibraryIsGoneThroughOnceOrTwice() {
        val e = library(200, 1_000)
        val size = SongFinder.dir(e).listFiles()!!.sumOf { SongFile.head(it)!!.words.toLong() }
        val times = asked.associate { (what, q) ->
            val before = SongFile.looked.get(); val t = System.nanoTime()
            val a = SongFinder.search(e, q, now)
            println("SongFinder: 200 x 1,000 songs, $what: ${a.songs.size} songs in ${(System.nanoTime() - t) / 1_000_000} ms")
            assertEquals(200, a.lists)
            what to (SongFile.looked.get() - before).toDouble() / size
        }
        println("SongFinder: the library gone through so many times: $times")
        assertTrue("$times", times.getValue("nothing") <= 2 && times.values.all { it <= 6 })
    }

    /**
     * Eight times the playlists, or playlists eight times as long, are some eight times the work, and sixty-four where a
     * search goes through them all again for each. The processor's time of this thread alone, the least of several goes:
     * another program can only add to it, so a busy machine is asked again and a search gone wrong never passes.
     */
    @Test fun theWorkGrowsWithTheLibraryAndNoFaster() {
        val cpu = java.lang.management.ManagementFactory.getThreadMXBean()
        val large = library(200, 1_000)
        for ((what, small) in listOf("playlists" to library(25, 1_000), "songs in each" to library(200, 125))) for ((which, q) in asked) {
            fun time(e: ContractEnv): Long { val s = cpu.currentThreadCpuTime; repeat(3) { SongFinder.search(e, q, now) }; return cpu.currentThreadCpuTime - s }
            var few = Long.MAX_VALUE; var many = Long.MAX_VALUE; var goes = 0
            do { few = minOf(few, time(small)); many = minOf(many, time(large)) } while (++goes < 15 && (goes < 3 || many > 24 * few))
            println("SongFinder: 8 times the $what, $which: ${"%.1f".format(many.toDouble() / few)} times the work ($goes goes)")
            assertTrue("8 times the $what, $which: $few ns, then $many", many <= 24 * few)
        }
    }

    /** Every song with a word near the one typed, not those of the first twenty words found. */
    @Test fun howeverManyWordsAreNearAllTheirSongsAreFound() {
        note(one, "p", *('a'..'z').filter { it != 'x' }.map { t("$it", "Riv${it}r Song", "Band $it") }.toTypedArray())
        assertEquals(25, search("rivxr song").songs.size)
        // Of three long words one may be wrong; of two, both.
        note(one, "q", t("1", "Yellow Morning Letters", "Someone"))
        assertEquals("1", search("yelow morning letters").songs.single().track.id)
        assertTrue(search("yelow mornimg letters").songs.isEmpty())
        assertEquals("1", search("yelow mornimg").songs.single().track.id)
    }

    private companion object { val WORDS = listOf("river", "night", "summer", "heart", "city", "rain", "fire", "ocean", "train", "winter", "light", "dream") }
}

/** The connected services of a test, the only ones there are: known by id, and listed among the connectors as the user's are. */
internal fun connected(env: com.xlollx.songport.contract.ContractEnv, vararg services: MusicProvider) {
    Providers.testDoubles = services.toList()
    Providers.install(emptyList(), singletons = services.toList())
    env.store.updateSettings { it.copy(connectors = services.map { p -> p.id }) }
    Providers.configure(emptyMap(), emptyMap(), services.map { it.id })
}
