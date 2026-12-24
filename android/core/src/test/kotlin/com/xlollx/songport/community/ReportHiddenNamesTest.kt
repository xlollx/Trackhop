package com.xlollx.songport.community

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.plugins.Capability
import com.xlollx.songport.plugins.PluginInstaller
import com.xlollx.songport.plugins.PluginManifests
import com.xlollx.songport.plugins.PluginStore
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** With "Hide playlist names" on: no name leaves, however short or written, and a name that is an ordinary word takes no word of the report with it (review of 23/12/2026, F-6 and F-7). */
class ReportHiddenNamesTest {
    private val now = 1_766_400_000_000L
    init { Providers.install(Providers.engineFactories(), singletons = listOf(LocalFilesProvider)) }
    @After fun tearDown() = Providers.install(emptyList())

    /** One sync for each of [names], in this order; [errors]: what the last run of a sync said. */
    private fun build(names: List<String>, log: List<String>, errors: Map<String, String> = emptyMap(), hide: Boolean = true, vault: ContractEnv.() -> Unit = {}): ReportText.Built {
        val env = ContractEnv().apply {
            vault()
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

    /** What an account and a server are called holds a sync's name: the whole of it goes, not the name out of its middle (N-2 of the check of the fixes). */
    @Test fun aNameDoesNotCutAnAddressOrAnAccountInTwo() {
        fun said(names: List<String>, vararg log: String): List<String> = build(names, log.toList()) {
            tokens.set("navidrome", Tokens("a-password-9!", userName = "luca_verdi88", extra = mapOf("url" to "https://music.rossi.it")))
            tokens.set("spotify", Tokens("BQDspotifyAccessTokenValue1234567890abcdefXYZ", userName = "Mario Rossi"))
            tokens.set("deezer", Tokens("0123456789abcdef0123456789abcdef", userName = "Marta"))
        }.text.substringAfter("\nLog:\n").lines().map { it.removePrefix("2026-12-22 09:00:00 [engine] ") }
        // The three of the report.
        assertEquals(listOf("GET [server]/rest/ping failed"), said(listOf("Rossi"), "GET https://music.rossi.it/rest/ping failed"))
        assertEquals(listOf("signed in as [user]", "[user] is back"), said(listOf("Luca"), "signed in as luca_verdi88", "luca_verdi88 is back"))
        assertEquals(listOf("[email] wrote"), said(listOf("example"), "luca.verdi@example.com wrote"))
        assertEquals(listOf("[email] wrote", "[email], too"), said(listOf("Luca Verdi", "Gmail"), "luca.verdi@example.com wrote", "x@gmail.com, too"))
        assertEquals(listOf("[user] is back, [sync 1]: done", "music [sync 1] on"), said(listOf("Rossi"), "Mario Rossi is back, Rossi: done", "music Rossi on"))
        for (p in listOf("{\"password\": \"Rossi!verdi-99\"}", "password=Rossi!verdi-99", "password: Rossi!verdi-99", "{\"password\": \"Rossi verdi-99\"}"))
            said(listOf("Rossi"), p).single().let { assertFalse("$p -> $it", "verdi" in it || "99" in it) }
        // The other way round: an account's name inside a sync's name leaves nothing of the sync's.
        assertEquals(listOf("[sync 1]: done", "[sync 1].m3u read", "[sync 1].m3u read", "[sync 1] read"),
            said(listOf("Compleanno di Marta"), "Compleanno di Marta: done", "Compleanno_di_Marta.m3u read", "Compleanno%20di%20Marta.m3u read", "\u202ECompleanno di Marta read").map { it.removeSuffix(" [hidden characters]") })
        // What was put in place of something is not a name.
        assertEquals(listOf("[email] and Sync 2 at [server]"), said(listOf("email", "Sync 2", "server"), "a@b.it and Sync 2 at https://music.rossi.it"))
    }

    /** A name made of the log's own words is hidden where the log writes names, and as its owner wrote it (N-4). */
    @Test fun aNameOfSeveralOrdinaryWordsTakesNoWordOfTheReport() {
        assertEquals(listOf("[sync 1]: 3 songs added", "[sync 2]: Subsonic error 40: wrong user", "[sync 3]: sync failed"),
            lines(listOf("Songs added", "error 40", "Sync failed"), "Songs added: 3 songs added", "error 40: Subsonic error 40: wrong user", "Sync failed: sync failed"))
        assertEquals(listOf("copying [sync 1] to Deezer, my songs", "copying [sync 2]"), lines(listOf("My Songs", "Summer Hits"), "copying My Songs to Deezer, my songs", "copying Summer Hits"))
        val b = build(listOf("Top 50"), listOf("reading Top 50 now"))
        assertEquals(listOf("Top 50"), b.points.map { b.text.substring(it) })
    }

    @Test fun aNameCutShortOrWithOtherLettersIsTheSameName() {
        for ((name, said) in listOf("Compleanno di Marta" to "Compleanno di Mar…", "Compleanno di Marta" to "Compleanno di…", "Compleanno di Marta" to "compleanno di mar...",
            "Işık" to "IŞIK", "Işık" to "ISIK", "Straße 7b" to "STRASSE 7B", "ABC mix" to "ＡＢＣ mix", "ＡＢＣ mix" to "ABC mix", "Łódź nocą" to "Lodz noca"))
            assertEquals("$name as $said", "copying [sync 1] now", line(name, "copying $said now"))
        assertEquals("Compleanni di Mar… left", line("Compleanno di Marta", "Compleanni di Mar… left"))
    }

    /** A web plugin says who wrote it and whose server it is: `Services:` calls it "web plugin", and no line of the log says more. */
    @Test fun thePluginsNamesAreHidden() {
        fun manifest(id: String, name: String) = """{"manifest":1,"id":"$id","kind":"web","name":"$name","version":"1.0.0","description":"d","author":"a","license":"MIT","source":"https://example.org/x","official":false,"play":false,"notice":"n","minAppVersion":{"android":"1.0.0","desktop":"1.0.0","docker":"1.0.0"},"capabilities":{"playlists":true},"auth":{"type":"none"},"web":{"base":"https://plugin.example.org/v1"}}"""
        fun installed(vararg p: Pair<String, String>): ContractEnv.() -> Unit = {
            val store = PluginStore(File(dataDir, "plugins"), tokens)
            for ((id, name) in p) {
                val m = (PluginManifests.parse(manifest(id, name)) as PluginManifests.Parsed.Ok).manifest
                store.install(PluginInstaller.Candidate(m, m.web.base, false), setOf(Capability.PLAYLISTS))
            }
        }
        val b = build(listOf("Yo"), listOf(
            "2026-12-22 09:00:00 [Plugins] plugin it.mariorossi.tunes playlists ok 12 ms",
            "2026-12-22 09:00:00 [Plugins] plugin music.playlist search failed (NETWORK) 12 ms",
            "2026-12-22 09:00:00 [Plugins] it.mariorossi.tunes: changed by the plugin list",
            "2026-12-22 09:00:00 [Plugins] plugin org.removed.since tracks HTTP 404 3 ms",
            "2026-12-22 09:00:00 [Plugins] org.removed.since: changed by the plugin list",
            "2026-12-22 09:00:00 [Plugins] org.trackhop.community: changed by the plugin list",
            "2026-12-22 09:00:00 [link] web plugin: Tunes by Mario: HTTP 500",
            "2026-12-22 09:00:00 [link] web plugin: Mixes: HTTP 500",
            "2026-12-22 09:00:00 [engine] Yo: Tunes by Mario is turned off or was removed",
            "2026-12-22 09:00:00 [engine] no mixes, no music playlist",
        ), errors = mapOf("Yo" to "Mixes: HTTP 500"), vault = installed("it.mariorossi.tunes" to "Tunes by Mario", "music.playlist" to "Mixes"))
        assertEquals(listOf("plugin [a plugin] playlists ok 12 ms", "plugin [a plugin] search failed (NETWORK) 12 ms", "[a plugin]: changed by the plugin list",
            "plugin [a plugin] tracks HTTP 404 3 ms", "[a plugin]: changed by the plugin list", "org.trackhop.community: changed by the plugin list",
            "web plugin: [a plugin]: HTTP 500", "web plugin: [a plugin]: HTTP 500", "[sync 1]: [a plugin] is turned off or was removed", "no mixes, no music playlist"),
            b.text.substringAfter("\nLog:\n").lines().map { it.substringAfter("] ") })
        assertTrue(b.text, "ERROR: [a plugin]: HTTP 500" in b.text)
        assertTrue("what was put in place of a name is not a place to look at", b.points.none { "a plugin" in b.text.substring(it) })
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
