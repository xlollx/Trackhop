package com.xlollx.songport.community

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** With "Hide playlist names" on: no name leaves, however short or written, and a name that is an ordinary word takes no word of the report with it (review of 23/12/2026, F-6 and F-7). */
class ReportHiddenNamesTest {
    private val now = 1_766_400_000_000L
    init { Providers.install(Providers.engineFactories(), singletons = listOf(LocalFilesProvider)) }
    @After fun tearDown() = Providers.install(emptyList())

    /** One sync for each of [names], in this order; [errors]: what the last run of a sync said. */
    private fun build(names: List<String>, log: List<String>, errors: Map<String, String> = emptyMap(), hide: Boolean = true): ReportText.Built {
        val env = ContractEnv().apply {
            store.update { d ->
                d.copy(
                    jobs = names.mapIndexed { i, n -> SyncJob("j$i", n, PlaylistRef("spotify", "5AbCdEfGhIjKlMnOp$i", n), PlaylistRef("deezer", "tgt$i-987654", n)) },
                    reports = errors.entries.map { (n, e) -> SyncReport("r$n", "j${names.indexOf(n)}", n, now - 3_600_000, 1000, sourceCount = 2, error = e) },
                )
            }
        }
        val source = ReportText.Source("2.4.7", "Trackhop 2.4.7 (247)", "play", "Android 15 · samsung SM-S918B", { log.map { if (it.startsWith("2026-")) it else "2026-12-22 09:00:00 [engine] $it" } })
        return ReportText.build(env, source, ReportText.Choice(hideNames = hide), now)
    }
    private fun lines(names: List<String>, vararg log: String) = build(names, log.toList()).text.substringAfter("\nLog:\n").lines().map { it.removePrefix("2026-12-22 09:00:00 [engine] ") }
    private fun line(name: String, log: String) = lines(listOf(name), log).single()

    @Test fun aShortNameIsHiddenWhereTheLogWritesNames() {
        assertEquals(listOf("[sync 1]: 3 songs added; [sync 2]: done", "waiting for \"[sync 1]\"", "[sync 3] (ntfy): no", "preview of [sync 1]: waiting"),
            lines(listOf("Yo", "音乐", "R&B"), "Yo: 3 songs added; 音乐: done", "waiting for \"Yo\"", "R&B (ntfy): no", "preview of Yo: waiting"))
        // Two characters that are not ASCII are a name anywhere, when they are a word of their own.
        assertEquals("not read [sync 1], again", line("音乐", "not read 音乐, again"))
        assertEquals("[sync 1]: 1", line("歌", "歌: 1"))
    }

    @Test fun aNameWrittenInAnotherWayIsTheSameName() {
        val decomposed = "Cafe\u0301 del Mar"
        for (w in listOf("Café del Mar", decomposed, "CAFÉ DEL MAR", "Cafe del Mar", "Café  del   Mar", "Café_del_Mar", "cafe-del-mar", "Café\u00A0del Mar", "CafeDelMar", "Café%20del%20Mar"))
            assertEquals(w, "could not read [sync 1] now", line("Café del Mar", "could not read $w now"))
        assertEquals("[sync 1]: done", line(decomposed, "Café del Mar: done"))
        assertEquals("x [sync 1].m3u", line("Compleanno di Marta", "x Compleanno_di_Marta.m3u"))
        assertEquals("[sync 1] on", line("★ Per Giulia ❤", "★ Per Giulia ❤ on"))
        assertEquals("[sync 1] on", line("❤❤", "❤❤ on"))
        assertEquals("[sync 1] on", line("قائمة أمي", "قائمة أمي on"))
        assertEquals("a name of three characters or more, inside a text without spaces", "播放[sync 1]时出错", line("周杰伦的歌", "播放周杰伦的歌时出错"))
        assertEquals("part of another word is another word", "Martapolis: done", line("Marta", "Martapolis: done"))
    }

    @Test fun aNameThatIsAnOrdinaryWordTakesNoWordOfTheReport() {
        val names = listOf("error", "Rock", "2024", "songs", "Liked songs", "Compleanno")
        val b = build(names, listOf("error: 3 songs added", "Subsonic error 40: Rock is not a genre of 2024", "Rock: done; error: done", "waiting for \"Rock\"", "3 songs gone from Spotify's Liked songs", "a Compleanno left"),
            errors = mapOf("error" to "Subsonic error 40: Wrong username", "Rock" to "Rock: \"Rock\" had an error"))
        val t = b.text
        assertTrue(t, "Sync 1: +0 -0, not found 0 ERROR: Subsonic error 40: Wrong username" in t)
        assertTrue(t, "Sync 2: +0 -0, not found 0 ERROR: [sync 2]: \"[sync 2]\" had an error" in t)
        assertEquals(listOf("[sync 1]: 3 songs added", "Subsonic error 40: Rock is not a genre of 2024", "[sync 2]: done; [sync 1]: done", "waiting for \"[sync 2]\"", "3 songs gone from Spotify's Liked songs", "a [sync 6] left"),
            t.substringAfter("\nLog:\n").lines().map { it.removePrefix("2026-12-22 09:00:00 [engine] ") })
        assertTrue("the time of a line is no name\n$t", "2026-12-22 09:00:00 [engine] " in t)
        // What cannot be told from an ordinary word is a place to look at; the report's own labels are not.
        val points = b.points.map { t.substring(it) }
        for (w in listOf("error", "Rock", "2024", "songs")) assertTrue("$w in $points", w in points)
        assertTrue("$points", points.any { "Liked" in it })
        assertFalse("$points", "ERROR" in points || "Sync 2" in points)
        assertTrue(points.size <= 20)
        assertEquals("in order, none over another", b.points, b.points.sortedBy { it.first }.also { l -> l.zipWithNext { x, y -> assertTrue(x.last < y.first) } })
    }

    @Test fun whatWasPutInPlaceOfANameIsNotReadAgain() {
        // A sync called "sync", one called "1", one called "a playlist".
        assertEquals(listOf("[sync 1]: done", "[sync 3]: done", "[sync 4]: [sync 1] x"), lines(listOf("Marta mia", "sync", "1", "engine"), "Marta mia: done", "1: done", "engine: Marta mia x"))
        val t = build(listOf("Sync 1", "Log", "Runs", "failed", "connected"), listOf("Runs: x"), errors = mapOf("Log" to "boom")).text
        for (l in listOf("\nServices:\n", "\nSyncs:\n", "\nRuns:\n", "\nLog:\n", "last run failed", "  Sync 2: ")) assertTrue("$l in\n$t", l in t)
    }

    /** An account called "Li": two letters are in many words' company, so it is pointed at; 李四 is hidden. */
    @Test fun anAccountOfTwoLettersIsPointedAt() {
        val env = ContractEnv()
        env.tokens.set("spotify", Tokens("BQDspotifyAccessTokenValue1234567890abcdefXYZ", userName = "Li"))
        env.tokens.set("deezer", Tokens("0123456789abcdef0123456789abcdef", userName = "李四"))
        val b = ReportText.build(env, ReportText.Source("2.4.7", "Trackhop 2.4.7 (247)", "play", "Android 15", { listOf("2026-12-22 09:00:00 [spotify] Li signed in, 李四 too") }), now = now)
        assertTrue(b.text, b.text.endsWith("[spotify] Li signed in, [user] too"))
        assertEquals(listOf("Li"), b.points.map { b.text.substring(it) })
    }

    @Test fun aServicesNameIsNotAName() {
        assertEquals("Spotify: search stopped", line("Spotify", "Spotify: search stopped"))
    }

    @Test fun shownWhenAsked() {
        assertTrue("[engine] Yo: done" in build(listOf("Yo"), listOf("Yo: done"), hide = false).text)
    }

    @Test fun manyNamesAndALongLogAreQuick() {
        val names = List(2000) { "Playlist di prova numero $it con un nome lungo" } + List(300) { "歌单$it" }
        val log = List(300) { "2026-12-22 09:00:00 [engine] ${names[it * 7]}: " + "parole qualsiasi di un errore ".repeat(9) }
        build(names.take(3), log.take(2))
        val at = System.nanoTime()
        val t = build(names, log).text
        val ms = (System.nanoTime() - at) / 1_000_000
        assertFalse("numero" in t || "歌单" in t)
        assertTrue("$ms ms", ms < 4000)
    }
}
