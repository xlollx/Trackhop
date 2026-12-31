package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.ConfigBackup
import com.xlollx.songport.data.EncryptedBackup
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.FunkwhaleProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.SubsonicProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/** The dated copies of a personal server's play counts: when one is due, what is kept, and what was played between two. */
class PlayHistoryTest {
    /** A server that answers [plays], or nothing at all while [down]. */
    private class Counts(slot: String = "") : SubsonicProvider(slot) {
        var plays = listOf(play("a", 5), play("b", 2))
        var all = true
        var down = false
        var asked = 0
        override suspend fun topPlays(ctx: Env, n: Int, onProgress: (Int) -> Unit): Listening.Counted {
            asked++
            if (down) throw ProviderException("no route to host")
            return Listening.Counted(plays.take(n), all && plays.size <= n)
        }
    }

    private val env = ContractEnv()
    private val home = Counts()
    private val second = Counts("2")
    private val dir get() = File(env.dataDir, PlayHistory.DIR)
    private fun day(s: String) = LocalDate.parse(s)
    private fun look(s: String) = runBlocking { PlayHistory.look(env, day(s)) }
    private fun signIn(p: MusicProvider, url: String = "https://music.example.org", user: String = "anna", on: Env = env) =
        on.tokens.set(p.id, Tokens(accessToken = "t", userName = user, extra = mapOf("url" to url)))
    private fun names() = dir.list().orEmpty().sorted()
    private fun days(p: MusicProvider = home) = PlayHistory.copies(env, p).map { it.day }

    @Before fun setUp() {
        Providers.install(emptyList(), singletons = listOf(home, second))
        Providers.configure(emptyMap(), emptyMap(), listOf(home.id, second.id))
        signIn(home)
    }

    @After fun tearDown() {
        Providers.configure(emptyMap(), emptyMap(), emptyList())
        Providers.install(emptyList())
    }

    // ------------------------------------------------------------------ when

    @Test fun oneAtOnceThenOneAMonthFromTheFirst() {
        assertEquals(1, look("2026-12-24"))
        assertEquals(0, look("2026-12-24"))
        assertEquals(0, look("2026-12-31"))
        assertEquals(1, look("2027-01-01"))
        assertEquals(0, look("2027-01-31"))
        // Off for a while: the first run after the 1st.
        assertEquals(1, look("2027-03-09"))
        assertEquals(listOf("2026-12-24", "2027-01-01", "2027-03-09"), days())
        assertEquals(day("2026-12-24"), PlayHistory.since(env, home))
        assertEquals("nothing is asked when none is due", 3, home.asked)
    }

    @Test fun offNothingIsReadAndTheCopiesStay() {
        look("2026-12-24")
        env.store.updateSettings { it.copy(playHistory = false) }
        assertFalse(PlayHistory.wanted(env))
        assertEquals(0, look("2027-01-01"))
        assertEquals(1, home.asked)
        assertEquals(1, PlayHistory.count(env))
        assertEquals(1, PlayHistory.deleteAll(env))
        assertEquals(emptyList<String>(), names())
    }

    @Test fun aServerOutOfReachIsAskedThreeTimesADayAndSaidOnce() {
        home.down = true
        repeat(5) { assertEquals(0, look("2027-01-01")) }
        assertEquals("three times a day", 3, home.asked)
        assertEquals(emptyList<MusicProvider>(), PlayHistory.toTry(env, day("2027-01-01")))
        for (d in listOf("2027-01-02", "2027-01-03")) assertEquals(0, look(d))
        assertEquals("and the next days", 5, home.asked)
        assertEquals(1, env.logs.count { "no copy" in it })
        home.down = false
        assertEquals(1, look("2027-01-04"))
        assertEquals(listOf("2027-01-04"), days())
    }

    /** Away all day, then home: a sync with the server, or Hopback opened, takes the copy whatever was tried before. */
    @Test fun aServerThatEvidentlyAnswersIsAskedAtOnce() {
        signIn(second, url = "https://other.example.org")
        home.down = true
        repeat(3) { look("2027-01-01") }
        fun seen(d: String, vararg only: String) = runBlocking { PlayHistory.look(env, day(d), seen = true, only = only.toList().ifEmpty { null }) }
        val before = second.asked
        assertEquals("a sync with another service", 0, seen("2027-01-01", "spotify"))
        home.down = false
        assertEquals(1, seen("2027-01-01", "spotify", home.id))
        assertEquals("only the servers of that sync", before, second.asked)
        assertEquals("once a month all the same", 0, seen("2027-01-02", home.id))
        // It too gives up for the day, should it fail.
        home.down = true
        val asked = home.asked
        repeat(5) { seen("2027-02-01", home.id) }
        assertEquals(asked + 3, home.asked)
    }

    @Test fun anEmptyAnswerIsNoCopy() {
        home.plays = emptyList()
        assertEquals(0, look("2027-01-01"))
        home.plays = listOf(play("a", 1))
        assertEquals(1, look("2027-01-02"))
    }

    @Test fun aClockSetBack() {
        look("2027-02-10")
        look("2027-03-01")
        assertEquals("a month that has its copy", 0, look("2027-02-20"))
        assertEquals("a clock never set", 0, look("1970-01-01"))
        // Years ahead for a day, then right again: the months go on, and nothing kept is lost.
        look("2040-05-01")
        assertEquals(1, look("2027-04-01"))
        assertEquals(listOf("2027-02-10", "2027-03-01", "2027-04-01", "2040-05-01"), days())
    }

    @Test fun twoServersEachWithItsOwn() {
        signIn(second, url = "https://other.example.org")
        second.plays = listOf(play("z", 9))
        assertEquals(2, look("2027-01-01"))
        assertEquals(listOf("a", "b"), PlayHistory.copies(env, home).single().songs.map { it.id })
        assertEquals(listOf("z"), PlayHistory.copies(env, second).single().songs.map { it.id })
        // One out of reach does not hold the other.
        home.down = true
        assertEquals(1, look("2027-02-01"))
        assertEquals(2, days(second).size)
    }

    @Test fun aServiceThatTellsNoCountsIsLeftOut() {
        val funkwhale = FunkwhaleProvider()
        Providers.install(emptyList(), singletons = listOf(funkwhale))
        Providers.configure(emptyMap(), emptyMap(), listOf(funkwhale.id))
        signIn(funkwhale)
        assertTrue(funkwhale.isConnected(env))
        assertFalse(PlayHistory.wanted(env))
    }

    @Test fun signedOutAndInAgain() {
        look("2027-01-01")
        env.tokens.clear(home.id)
        assertEquals(0, look("2027-02-01"))
        assertNull(PlayHistory.since(env, home))
        signIn(home, url = "https://music.example.org/")
        assertEquals(0, look("2027-01-20"))
        assertEquals(day("2027-01-01"), PlayHistory.since(env, home))
        // Another person's account is another history.
        signIn(home, user = "bruno")
        assertEquals(1, look("2027-01-20"))
        assertEquals(listOf("2027-01-20"), days())
    }

    // ------------------------------------------------------------------ the library at another address

    /** A library of [n] songs, each played ([more] times since) as its number says; [first]: its first id's number. */
    private fun library(name: String, n: Int = 300, more: Int = 0, first: Int = 0) = (0 until n).map { play("${first + it}", n - it + more, "$name $it", "Band ${it % 9}") }

    @Test fun theSameLibraryAtANewAddressGoesOn() {
        home.plays = library("Song")
        look("2027-01-01")
        // A domain and https in place of the address at home, and some songs gone; within the month no second copy is taken.
        signIn(home, url = "https://home.example.net")
        assertNull("not known before it is asked", PlayHistory.since(env, home))
        home.plays = library("Song", more = 2).drop(60)
        assertEquals(0, look("2027-01-20"))
        assertEquals(day("2027-01-01"), PlayHistory.since(env, home))
        assertEquals(1, look("2027-02-01"))
        assertEquals(listOf("2027-01-01", "2027-02-01"), days())
        val asked = home.asked
        assertEquals("found once, not asked again", 0, look("2027-02-02"))
        assertEquals(asked, home.asked)
        assertEquals("2027-01-01", report(Listening.Period.MONTH, "2027-02-10").since)
        // Moved, and its songs numbered anew.
        signIn(home, url = "http://10.0.0.7:4533")
        home.plays = library("Song", more = 3, first = 1000)
        assertEquals(1, look("2027-03-01"))
        assertEquals(3, days().size)
        // Back at the first address: the same copies.
        signIn(home)
        assertEquals(3, days().size)
    }

    @Test fun anotherLibraryIsNeverTakenForIt() {
        home.plays = library("Song")
        look("2027-01-01")
        val kept = names()
        signIn(home, url = "https://other.example.org")
        for ((what, plays) in listOf(
            "the same numbers, other songs" to library("Tune", more = 500),
            "the same songs, played less" to library("Song").map { it.copy(plays = 1) },
            "one song in two" to library("Song", more = 9).filterIndexed { i, _ -> i % 2 == 0 },
        )) {
            home.plays = plays
            assertEquals(what, 1, look("2027-01-20"))
            assertEquals(what, listOf("2027-01-20"), days())
            assertTrue("$what: the old copies stay", names().containsAll(kept))
            (names() - kept.toSet()).forEach { File(dir, it).delete() }
        }
        // The same library through another person's account: another history.
        home.plays = library("Song", more = 9)
        signIn(home, url = "https://other.example.org", user = "bruno")
        assertEquals(1, look("2027-01-20"))
        assertEquals(listOf("2027-01-20"), days())
    }

    @Test fun aHandfulOfSongsSaysNothing() {
        look("2027-01-01")
        signIn(home, url = "https://home.example.net")
        assertEquals(1, look("2027-01-20"))
        assertEquals(listOf("2027-01-20"), days())
    }

    /** Two servers with the same music, both connected: neither takes the other's copies. */
    @Test fun aServerInUseKeepsItsCopies() {
        home.plays = library("Song")
        look("2027-01-01")
        second.plays = library("Song", more = 5)
        signIn(second, url = "https://copy.example.org")
        assertEquals(1, look("2027-01-02"))
        assertEquals(listOf(listOf("2027-01-01"), listOf("2027-01-02")), listOf(days(home), days(second)))
    }

    @Test fun aBackupRestoredWhereTheServerHasAnotherAddress() {
        home.plays = library("Song")
        for (d in listOf("2027-01-01", "2027-02-01", "2027-03-01")) look(d)
        val there = ContractEnv()
        ConfigBackup.import(there, ConfigBackup.read(ConfigBackup.export(env, "Trackhop test")))
        Providers.configure(emptyMap(), emptyMap(), listOf(home.id))
        signIn(home, url = "http://navidrome:4533", on = there)
        home.plays = library("Song", more = 1)
        assertEquals(1, runBlocking { PlayHistory.look(there, day("2027-04-01")) })
        assertEquals(listOf("2027-01-01", "2027-03-01", "2027-04-01"), PlayHistory.copies(there, home).map { it.day })
        assertEquals("a backup of this one has them all as one", 2, PlayHistory.forBackup(there).size)
    }

    // ------------------------------------------------------------------ what is kept

    @Test fun fortyMonthsLater() {
        dir.mkdirs()
        val others = listOf("notes.txt", "2027-01-01_subsonic.json.gz", "copy.json.gz")
        others.forEach { File(dir, it).writeText("not ours") }
        var m = YearMonth.of(2027, 1)
        repeat(40) {
            assertEquals(1, look("$m-01"))
            // A second one in the month (a backup brought it): only the first stays.
            if (it == 20) PlayHistory.copies(env, home).last().let { c -> File(dir, names().first { n -> c.day in n }.replace("-01_", "-15_")).writeBytes(PlayHistory.write(c.copy(day = "$m-15"))) }
            m = m.plusMonths(1)
        }
        // 2027-01 to 2030-04: the last 26 are 2028-03 to 2030-04, and before them the first of 2027 and of 2028.
        val last = generateSequence(YearMonth.of(2028, 3)) { it.plusMonths(1) }.take(26).map { "$it-01" }.toList()
        assertEquals("2030-04-01", last.last())
        assertEquals(listOf("2027-01-01", "2028-01-01") + last, days())
        assertTrue(names().containsAll(others))
    }

    // ------------------------------------------------------------------ the file

    @Test fun readBackEqual() {
        home.plays = listOf(play("1", 7, "Énergie\t\"live\"", "Björk", "中島みゆき"), play("2", 1))
        home.all = false
        look("2027-01-01")
        val c = PlayHistory.copies(env, home).single()
        assertEquals(listOf(PlayHistory.Song("1", 7, listOf("Björk", "中島みゆき"), "Énergie\t\"live\""), PlayHistory.Song("2", 1, listOf("Artist"), "2")), c.songs)
        assertFalse(c.all)
        assertEquals(c, PlayHistory.read(PlayHistory.write(c).inputStream()))
        // Neither the name of the file nor the log says whose it is, or which songs.
        assertFalse("anna" in names().single() || "example" in names().single())
        assertTrue(env.logs.none { "anna" in it || "Björk" in it || "nergie" in it })
    }

    @Test fun aDamagedFileIsLeftAloneAndIsNoCopy() {
        look("2027-01-01")
        val f = File(dir, names().single())
        val whole = f.readBytes()
        for (bad in listOf(whole.copyOf(whole.size / 2), whole.copyOf().also { it[whole.size / 2] = (it[whole.size / 2] + 1).toByte() }, ByteArray(0))) {
            f.writeBytes(bad)
            assertEquals(emptyList<String>(), days())
            assertNull(PlayHistory.since(env, home))
            assertTrue(bad.contentEquals(f.readBytes()))
        }
        // The month still wants its copy, and the damaged one is not deleted for it.
        assertEquals(1, look("2027-01-02"))
        assertEquals(2, names().size)
    }

    @Test fun twentyThousandSongsWeighUnderOneMegabyteAndAHalf() {
        val r = java.util.Random(1)
        fun word(n: Int) = String(CharArray(n) { 'a' + r.nextInt(26) })
        // As Navidrome numbers them (22 letters and digits), with titles that repeat nothing: the worst there is.
        home.plays = (0 until 21_000).map { play(word(22), 21_000 - it, "${word(6)} ${word(8)}", "${word(5)} ${word(7)}") }
        look("2027-01-01")
        val c = PlayHistory.copies(env, home).single()
        assertEquals(PlayHistory.MAX_SONGS, c.songs.size)
        assertEquals(21_000, c.songs.first().plays)
        assertFalse("cut: not all of them", c.all)
        val size = File(dir, names().single()).length()
        assertTrue("$size bytes", size < 1_500_000)
    }

    // ------------------------------------------------------------------ the difference

    private fun copy(vararg s: PlayHistory.Song, all: Boolean = true) = PlayHistory.Copy("2027-01-01", "subsonic", "0", all, s.toList())
    private fun song(id: String, plays: Int, title: String = id, artist: String = "Artist") = PlayHistory.Song(id, plays, listOf(artist), title)
    private fun played(now: List<Listening.Play>, c: PlayHistory.Copy, all: Boolean = true) = PlayHistory.played(Listening.Counted(now, all), c)
    private fun Listening.Counted.pairs() = plays.map { it.track.id to it.plays }

    @Test fun theDifferenceById() {
        val r = played(listOf(play("a", 9), play("b", 2), play("c", 7), play("d", 1)), copy(song("a", 5), song("b", 2), song("d", 4)))
        assertEquals("b: none since; c: new; d: counted anew", listOf("c" to 7, "a" to 4), r.pairs())
        assertTrue(r.all)
        assertFalse(played(listOf(play("a", 9)), copy(song("a", 5)), all = false).all)
    }

    @Test fun theDifferenceByNameAfterALibraryIsBuiltAgain() {
        val before = copy(song("1", 10, "Battery", "Metallica"), song("2", 3, "Home", "Beyoncé"), song("3", 6, "One", "Metallica"))
        // Every id moved by one: the numbers are given again, to other songs.
        val now = listOf(play("2", 12, "Battery", "Metallica"), play("3", 5, "Home", "Beyoncé"), play("4", 6, "One", "Metallica"), play("1", 1, "Halo", "Beyoncé"))
        assertEquals(listOf("2" to 2, "3" to 2), played(now.filter { it.track.id != "1" }, before).pairs())
        // A song whose title was corrected keeps its id, and its plays.
        assertEquals(listOf("1" to 1), played(listOf(play("1", 11, "Battery (Remastered)", "Metallica")), before).pairs())
    }

    @Test fun theSameSongOnTwoAlbumsIsCountedOnce() {
        val before = copy(song("x1", 8, "Song", "A"), song("x2", 3, "Song", "A"))
        assertEquals(listOf("n1" to 2, "n2" to 1), played(listOf(play("n1", 10, "Song", "A"), play("n2", 4, "Song", "A")), before).pairs())
    }

    @Test fun aSongMissingFromACopyThatWasNotWholeIsLeftOut() =
        assertEquals(listOf("a" to 1), played(listOf(play("a", 6), play("new", 50)), copy(song("a", 5), all = false)).pairs())

    // ------------------------------------------------------------------ a month, half a year, a year

    private val source = Listening.Source.SUBSONIC
    private fun periods(d: String) = PlayHistory.periods(env, source, home, day(d))
    private fun report(p: Listening.Period, d: String) = runBlocking { PlayHistory.report(env, home, p, 50, today = day(d)) }

    @Test fun theMonthAndTheYearAreOfferedOnceACopyIsAMonthOld() {
        val all = listOf(Listening.Period.ALL)
        assertEquals(all, periods("2027-01-01"))
        look("2027-01-01")
        assertEquals(all, periods("2027-01-28"))
        assertEquals(all + listOf(Listening.Period.MONTH, Listening.Period.HALF_YEAR, Listening.Period.YEAR), periods("2027-01-29"))
        // What any other service tells does not change, nor what a server is.
        assertEquals(Listening.Source.LASTFM.periods, PlayHistory.periods(env, Listening.Source.LASTFM, home, day("2027-03-01")))
        assertTrue(source.server)
        // Without a choice it is still all time, as before.
        assertEquals(Listening.Period.ALL, Listening.period(source, null, periods("2027-03-01")))
        assertEquals(Listening.Period.YEAR, Listening.period(source, Listening.Period.YEAR, periods("2027-03-01")))
    }

    @Test fun theCopyNearestToTheStartOfThePeriod() {
        val copies = listOf("2026-12-24", "2027-01-01", "2027-02-01", "2027-06-01", "2027-07-01", "2027-12-01").map { copy().copy(day = it) }
        fun from(p: Listening.Period, d: String) = PlayHistory.baseline(copies, p, day(d))?.day
        assertEquals("2027-12-01", from(Listening.Period.MONTH, "2027-12-31"))
        assertEquals("2027-07-01", from(Listening.Period.HALF_YEAR, "2027-12-31"))
        assertEquals("2027-01-01", from(Listening.Period.YEAR, "2027-12-31"))
        assertEquals("this month's copy tells no month", "2027-07-01", from(Listening.Period.MONTH, "2027-12-05"))
        assertEquals("the oldest there is", "2026-12-24", from(Listening.Period.YEAR, "2027-02-01"))
        assertNull(from(Listening.Period.ALL, "2027-12-31"))
        assertNull(from(Listening.Period.YEAR, "2027-01-02"))
    }

    @Test fun aYearIsWhatWasPlayedBetweenTwoCopies() {
        look("2027-01-01")
        home.plays = listOf(play("a", 6), play("b", 12), play("c", 4))
        val year = report(Listening.Period.YEAR, "2027-12-31")
        assertEquals(listOf("b" to 10, "c" to 4, "a" to 1), year.tracks.map { it.track.id to it.plays })
        assertEquals(listOf(15, 3), listOf(year.totalPlays, year.totalTracks))
        assertEquals("2027-01-01", year.since)
        val w = Wrapped.fromListening(year, Wrapped.Service("subsonic", "Navidrome"), Listening.Period.YEAR, 2027, 1)
        assertEquals(listOf("year", "2027-01-01"), listOf(w.period, w.since))
        val all = report(Listening.Period.ALL, "2027-12-31")
        assertEquals(listOf("b" to 12, "a" to 6, "c" to 4), all.tracks.map { it.track.id to it.plays })
        assertEquals("", all.since)
    }

    // ------------------------------------------------------------------ in a backup

    @Test fun aBackupCarriesTheFirstOfEachYearAndTheLatest() {
        for (d in listOf("2027-01-01", "2027-02-01", "2028-01-03", "2028-02-01", "2028-03-01")) look(d)
        val file = ConfigBackup.export(env, "Trackhop test")
        val there = ContractEnv()
        signIn(home, on = there)
        repeat(2) { ConfigBackup.import(there, ConfigBackup.read(file)) }
        assertEquals(listOf("2027-01-01", "2028-01-03", "2028-03-01"), PlayHistory.copies(there, home).map { it.day })
        assertEquals(PlayHistory.copies(env, home).first(), PlayHistory.copies(there, home).first())
        // None kept: the file has not even the key.
        assertFalse("playCounts" in ConfigBackup.export(ContractEnv(), "Trackhop test"))
    }

    /** The two files a person really makes, written and read a piece at a time: the plain one and the encrypted one. */
    @Test fun theFilesOfASetUpCarryTheCopies() {
        for (d in listOf("2027-01-01", "2028-01-03", "2028-03-01")) look(d)
        val dir = File(env.dataDir, "files").apply { mkdirs() }
        val password = "ten letters or more"
        val plain = File(dir, "plain").apply { outputStream().use { ConfigBackup.write(env, it, "Trackhop test") } }
        val sealed = File(dir, "sealed").apply { outputStream().use { EncryptedBackup.write(env, it, "Trackhop test", EncryptedBackup.collect(env), password.toCharArray()) } }
        val fromPlain = (EncryptedBackup.read(plain, dir) as EncryptedBackup.Plain).snapshot
        val fromSealed = (EncryptedBackup.read(sealed, dir) as EncryptedBackup.Locked).use { it.contents(password.toCharArray()) }.snapshot
        for (set in listOf(fromPlain, fromSealed)) {
            val there = ContractEnv()
            signIn(home, on = there)
            ConfigBackup.import(there, set)
            assertEquals(PlayHistory.copies(env, home), PlayHistory.copies(there, home))
        }
    }

    @Test fun aBackupNeverCarriesMoreThanItsLimit() {
        val r = java.util.Random(2)
        fun word(n: Int) = String(CharArray(n) { 'a' + r.nextInt(26) })
        home.plays = (0 until 20_000).map { play(word(22), 20_000 - it, word(14), word(12)) }
        for (d in listOf("2027-01-01", "2028-01-01", "2029-01-01", "2029-02-01")) look(d)
        val kept = PlayHistory.forBackup(env)
        assertTrue(kept.values.sumOf { it.length } <= PlayHistory.MAX_BACKUP)
        assertEquals("this year's first comes first", "2029-01-01", kept.keys.first().take(10))
    }

    @Test fun aBackupsWrongEntriesAreLeftOut() {
        look("2027-01-01")
        val (name, text) = PlayHistory.forBackup(env).entries.single()
        val there = ContractEnv()
        val wrong = mapOf("../../store.json" to text, name.replace("2027-01-01", "2027-02-01") to text, "2027-13-01" + name.drop(10) to text, name.replace("subsonic", "plex") to text, name to text.take(40))
        assertEquals(0, PlayHistory.restore(there, wrong))
        assertFalse(File(there.dataDir, PlayHistory.DIR).exists())
        assertEquals(1, PlayHistory.restore(there, mapOf("../../$name" to text)))
        assertEquals("never outside its folder", listOf(name), File(there.dataDir, PlayHistory.DIR).list().orEmpty().toList())
    }

    private companion object {
        fun play(id: String, plays: Int, title: String = id, vararg artists: String = arrayOf("Artist")) = Listening.Play(Track(id, title, artists.toList()), plays)
    }
}
