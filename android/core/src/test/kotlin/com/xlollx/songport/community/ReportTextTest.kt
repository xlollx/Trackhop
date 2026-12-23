package com.xlollx.songport.community

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.data.whole
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.notify.Notify
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.Providers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Release conditions 1 to 3 (docs-dev/community-plugin.md): what a report may hold, and that its bytes are those shown. */
class ReportTextTest {
    private val now = 1_766_400_000_000L // 22/12/2025: the time only matters against the runs below.
    init { Providers.install(Providers.engineFactories(), singletons = listOf(LocalFilesProvider)) }
    @After fun tearDown() = Providers.install(emptyList())

    private val env = ContractEnv().apply {
        tokens.set("jellyfin", Tokens("0123456789abcdef0123456789abcdef", userName = "Giulia Bianchi", extra = mapOf("url" to "https://jf.rossi-casa.example.org/jellyfin")))
        tokens.set("subsonic", Tokens("pw-Navidrome-1", userName = "mario", extra = mapOf("url" to "http://music.rossi-casa.example.org:4533", "headers" to "CF-Access-Client-Secret: cf-access-9f8e7d6c5b4a")))
        Notify.put(this, Notify.Channel("n1", Notify.Kind.NTFY, "Telefono di Paolo", true, setOf(Notify.Event.FAILED), mapOf("server" to "https://ntfy.sh", "topic" to "famiglia-rossi-musica-9x7q")))
        store.update { d ->
            d.copy(
                settings = d.settings.copy(connectors = listOf("jellyfin", "subsonic", "spotify", "deezer", "tidal"), connectorsInit = true),
                jobs = listOf(job("j1", "Compleanno di Marta", "spotify", "youtube"), job("j2", "Per Giulia ❤", "deezer", "koel"), job("j3", "Silenziosa", "tidal", "deezer")),
                reports = listOf(
                    SyncReport("r1", "j1", "Compleanno di Marta", now - 3_600_000, 1000, sourceCount = 214, error = "Deezer API 403: {\"error\":\"forbidden\",\"user\":{\"name\":\"Mario Rossi\"}}"),
                    SyncReport("r2", "j2", "Per Giulia ❤", now - 7_200_000, 1000, sourceCount = 10),
                    SyncReport("r3", "j3", "Silenziosa", now - 90_000_000, 1000, sourceCount = 5),
                ),
                groups = listOf(SharedGroup("g1", "Funerale nonno Aldo", "c", "m", "", "Famiglia Rossi", "Marta R.")),
            )
        }
    }

    private fun job(id: String, name: String, from: String, to: String) = SyncJob(id, name, PlaylistRef(from, "5AbCdEfGhIjKlMnOp$id", name), PlaylistRef(to, "tgt$id-987654", name))

    private fun source(log: List<String>, system: String = "Android 15 · samsung SM-S918B") = ReportText.Source("2.4.7", "Trackhop 2.4.7 (247)", "play", system, { log })
    private fun build(vararg log: String, choice: ReportText.Choice = ReportText.Choice()) = ReportText.build(env, source(log.toList()), choice, now).text
    private fun line(said: String) = build("2026-12-22 09:00:00 [engine] $said").substringAfter("\nLog:\n").removePrefix("2026-12-22 09:00:00 [engine] ")

    // ------------------------------------------------------------------ 1: the 74 lines

    private class Row(val what: String, val marked: List<String>, val line: String)
    private val corpus = javaClass.getResource("/community/corpus.tsv")!!.readText().whole().lines().filter { it.isNotBlank() && !it.startsWith("#") }
        .map { l -> l.split('\t').let { Row(it[0], it[1].split("||"), it[2]) } }

    /** What may stay, and the page says so: a song's title, the phone's model, and a file name of Trackhop's own. Nothing is added here without changing that text. */
    private val stays = setOf("Il mio canto libero", "SM-S918B", "store.json.unreadable")

    /** The gate: while this is red, no version goes out with "Include the log" on. */
    @Test fun nothingMarkedInTheReviewsLinesIsInAReport() {
        assertEquals(74, corpus.size)
        val leaks = corpus.flatMap { r ->
            // One at a time, as the log of a phone would have it, and with the model in its own field.
            val out = if (r.line.startsWith("Android")) ReportText.build(env, source(emptyList(), r.line), now = now).text else build(r.line)
            r.marked.filter { it !in stays && out.contains(it, ignoreCase = true) }.map { "${r.what}: $it in\n   ${out.substringAfter("\nLog:\n")}" }
        }
        assertEquals("", leaks.joinToString("\n"))
    }

    @Test fun norWhenTheyComeTogether() {
        val log = corpus.filter { !it.line.startsWith("Android") }.map { it.line }
        val out = build(*log.toTypedArray())
        val leaks = corpus.flatMap { it.marked }.filter { it !in stays && out.contains(it, ignoreCase = true) }
        assertEquals("", leaks.flatMap { l -> out.lines().filter { it.contains(l, ignoreCase = true) } }.joinToString("\n"))
        assertEquals(log.size, out.substringAfter("\nLog:\n").lines().size)
    }

    /** Every line of the review reaches the report: a gate that passes because a tag is not known proves nothing. */
    @Test fun theReviewsLinesAreReallyRead() {
        val log = corpus.map { it.line }.filter { !it.startsWith("Android") }
        assertEquals(log, ReportText.allowed(log))
    }

    // ------------------------------------------------------------------ the pieces

    @Test fun theShapeOfTheText() {
        val t = ReportText.build(env, source(listOf("2026-12-22 09:00:00 [engine] Compleanno di Marta: 3 songs added")), ReportText.Choice(about = "K7QM2XFD"), now, java.time.ZoneId.of("Europe/Rome")).text
        assertTrue(t, t.startsWith("Trackhop 2.4.7 (247) · play\nAndroid 15 · samsung SM-S918B · ") && "· UTC+01:00\nAbout report: K7QM-2XFD\n" in t)
        assertTrue(t, "\nServices:\n" in t && "  subsonic: connected\n" in t && "  jellyfin: connected\n" in t && "  spotify: not connected\n" in t)
        assertTrue(t, "\n  Sync 1: spotify -> youtube, " in t && ", 214 songs, last run failed\n" in t && "\n  Sync 2: deezer -> koel, " in t)
        assertFalse("not of the last 24 hours\n$t", "Sync 3" in t)
        assertTrue(t, "Sync 1: +0 -0, not found 0 ERROR: Deezer API 403: {error: \"forbidden\"}" in t)
        assertTrue(t, t.endsWith("\n\nLog:\n2026-12-22 09:00:00 [engine] [sync 1]: 3 songs added"))
        for (p in listOf("Marta", "Giulia", "Silenziosa", "Mario", "Aldo", "5AbCdEfGhIjKlMnOp")) assertFalse("$p in\n$t", p in t)
    }

    /** A sync's time comes from a file: a configuration somebody gave, too. */
    @Test fun theTimeOfASyncIsATimeOrNothing() {
        fun t(at: String) = env.store.update { d -> d.copy(jobs = d.jobs.map { it.copy(at = at, days = listOf(1)) }) }.let { build() }
        assertTrue(t("07:30"), " at 07:30," in t("07:30"))
        val bad = t("09:00 Mario Verdi\u202E evil@example.org")
        assertFalse(bad, "Verdi" in bad || "evil" in bad || '\u202E' in bad)
    }

    @Test fun theSyncItWasOpenedFromIsThereWhateverItsLastRun() {
        val t = build(choice = ReportText.Choice(job = "j3"))
        assertTrue(t, "\n  Sync 3: tidal -> deezer, " in t && ", 5 songs, last run ok" in t)
    }

    @Test fun namesOnlyWhenAsked() {
        val t = build("2026-12-22 09:00:00 [engine] Compleanno di Marta: done", choice = ReportText.Choice(hideNames = false))
        assertTrue(t, "Sync 1 is Compleanno di Marta: " in t && "[engine] Compleanno di Marta: done" in t)
        // The accounts and the servers stay out all the same.
        assertFalse("Giulia Bianchi" in build("2026-12-22 09:00:00 [engine] hello Giulia Bianchi", choice = ReportText.Choice(hideNames = false)))
    }

    @Test fun withoutTheLogThereIsNoLog() {
        val t = build("2026-12-22 09:00:00 [engine] x", choice = ReportText.Choice(includeLog = false))
        assertFalse(t, "Log:" in t || "[engine]" in t)
    }

    @Test fun onlyLinesWithAKnownTag() {
        val raw = listOf("2026-12-22 09:00:00 [mystery] a", "2026-12-22 09:00:00 (the line above came 3 more times)", "  a stack trace line", "2026-12-22 09:00:00 [ytm] b", "2026-12-22 09:00:01 (the line above came 2 more times)",
            "2026-12-22 09:00:00 [ytm b", "[engine] no time", "2026-12-22 09:00:00 [plugin.org.mario.server] c")
        assertEquals(listOf(raw[3], raw[4]), ReportText.allowed(raw))
    }

    @Test fun errorBodiesBecomeFiveFields() {
        assertEquals("X API 400: {code: 400, message: \"API key not valid.\", reason: \"INVALID\"}", line("""X API 400: {"error":{"code":400,"message":"API key not valid.","details":[{"reason":"INVALID","metadata":{"k":"v"}}],"owner":"someone"}}"""))
        assertEquals("X API 403: {64 characters}", line("""X API 403: {"title":"Forbidden","detail":"Someone (abc) may not delete it"}"""))
        assertEquals("cut short: a JSON body without its end is a body all the same", "X API 500: {error: \"boom\"}", line("""X API 500: {"error":"boom","owner":{"name":"Some"""))
        assertEquals("X API 500: {message: \"no \", status: 500}", line("""X API 500: {"message":"no \"y\" for z","status":500}"""))
        assertEquals("X API 401: [25 characters]", line("X API 401: <html><b>Unauthorized</b></html>".replace("</html>", "")))
        assertEquals("X HTTP 502: [11 characters] @ Net.call:41 < Net.get:3", line("X HTTP 502: Bad Gateway @ Net.call:41 < Net.get:3"))
        assertEquals("X HTTP 502", line("X HTTP 502"))
    }

    @Test fun ofAnAddressOnlyHarmlessParametersStay() {
        assertEquals("GET https://api.spotify.com/v1/search?limit=50&type=track&… -> 429", line("GET https://api.spotify.com/v1/search?q=nonno+aldo&limit=50&type=track -> 429"))
        assertEquals("https://open.spotify.com/x#… end", ReportText.line("https://open.spotify.com/x#access_token=abc end"))
        assertEquals("why? a=b", ReportText.line("why? a=b"))
    }

    @Test fun aLineIsCutAfterItIsCleaned() {
        // The secret straddles the 300th character: cut first, its half would not be known for one.
        val out = line("x".repeat(270) + " 0123456789abcdef0123456789abcdef tail")
        assertFalse(out, "0123456789" in out)
        val cut = build("2026-12-22 09:00:00 [engine] " + "è".repeat(5000)).substringAfter("\nLog:\n")
        assertTrue(cut, cut.length == 300 && cut.endsWith("…"))
        assertTrue(ReportText.line("a" + "🎧".repeat(400)).dropLast(1).last().isLowSurrogate())
    }

    @Test fun theStoresDoNotReadOfTheOtherApp() {
        val t = line("spotify_bridge asked the Bridge for a list")
        assertEquals("spotify_web asked the add-on for a list", t)
    }

    @Test fun aLongLogLosesItsOldestLines() {
        val log = List(2000) { "2026-12-22 09:00:00 [engine] line $it " + "日本語の歌".repeat(80) }
        val b = ReportText.build(env, source(log), now = now)
        assertTrue(b.text.length <= ReportText.MAX_CHARS && b.text.toByteArray().size <= ReportText.MAX_BYTES)
        assertTrue(" line 1999 " in b.text && " older lines left out)" in b.text && " line 1699 " !in b.text)
    }

    // ------------------------------------------------------------------ 3: characters nobody sees

    private val refused: List<Int> = listOf(0x01..0x08, 0x0B..0x1F, 0x7F..0x9F, 0xAD..0xAD, 0x61C..0x61C, 0x180B..0x180F, 0x34F..0x34F, 0x600..0x605, 0x6DD..0x6DD, 0x70F..0x70F, 0x115F..0x1160, 0x17B4..0x17B5, 0x2800..0x2800, 0x3164..0x3164, 0xFFA0..0xFFA0, 0x1BCA0..0x1BCA3, 0x1D173..0x1D17A, 0x13430..0x1343F, 0x200B..0x200F, 0x2028..0x202E, 0x2060..0x206F, 0xFE00..0xFE0E, 0xFEFF..0xFEFF, 0xFFF9..0xFFFC, 0xE0000..0xE01EF, 0xD800..0xDFFF).flatMap { it.toList() } + 0

    @Test fun everyHiddenCharacterIsWrittenOut() {
        for (c in refused) assertTrue("%04X".format(c), ReportText.hidden(c))
        val text = "a" + refused.filter { it !in 0xD800..0xDFFF }.joinToString("") { String(Character.toChars(it)) } + "\uD83Cb\u0300\u0301\u0302\u0303\u0304\u0305"
        val out = ReportText.visible(text)
        assertTrue(out, "\\u{202E}" in out && "\\u{E0041}" in out && "\\u{D83C}" in out && out.endsWith("b\u0300\u0301\u0302\u0303\\u{0304}\\u{0305}"))
        assertTrue(out.codePoints().noneMatch { ReportText.hidden(it) })
        assertEquals("marks of any script, together", "Z\u0488\u20dd\u0591\u0901\\u{FE20}", ReportText.visible("Z\u0488\u20dd\u0591\u0901\ufe20"))
        assertEquals("a\u3000\u00a0\u2003\u3000\\u{3000}b", ReportText.visible("a\u3000\u00a0\u2003\u3000\u3000b"))
        for (plain in listOf("กุ้ง น้ำ", "हिन्दी", "Việt e\u0301e\u0301", "שָׁלוֹם", "a\u3000b")) assertEquals(plain, ReportText.visible(plain))
        for (c in listOf('\n', '\t', 'è', '日')) assertFalse(ReportText.hidden(c.code))
        assertFalse("the heart's colour", ReportText.hidden(0xFE0F))
        // Whatever the log holds.
        val whole = build("2026-12-22 09:00:00 [engine] $text")
        assertTrue(whole, whole.codePoints().noneMatch { ReportText.hidden(it) })
    }

    @Test fun aHiddenCharacterDoesNotSaveANameFromTheCleaning() {
        val out = line("Compleanno\u200B di Mar\u00ADta on music.ros\u200Bsi-casa.example.org")
        assertEquals("[sync 1] on [server] [hidden characters]", out)
    }

    @Test fun theNoteHoldsWhatTheFieldShows() {
        assertEquals("ab\nc", ReportText.note("a\u202Eb\r\nc\u0000"))
        assertEquals("with its label, what the database takes", 1000, ReportText.noteSent("x".repeat(1500))!!.length)
        assertFalse(ReportText.note("x".repeat(ReportText.MAX_NOTE - 1) + "🎧").last().isSurrogate())
        assertEquals("a\u3000\u3000\u3000\u3000b", ReportText.note("a" + "\u3000".repeat(9) + "b\u3164\u2800"))
        // A list, or a formula: the label comes first, so nothing a spreadsheet would run is stored.
        for (typed in listOf("- one\n- two", "=1+1", "+39", "@home", " \t=1")) assertEquals("Note: " + typed.trim(), ReportText.noteSent(typed))
        for (none in listOf(null, "", " \n ", "\u200B")) assertEquals(null, ReportText.noteSent(none))
        assertEquals("Z\u0351\u0346\u034c\u0351", ReportText.note("Z" + "\u0351\u0346\u034c".repeat(17)))
    }

    @Test fun theVersionInTheDatabasesForm() {
        assertEquals("2.4.7", ReportText.app("2.4.7"))
        assertEquals("2.4.7-preview", ReportText.app("2.4.7-preview"))
        assertEquals("1.20", ReportText.app("1.20+build.7 X"))
        assertEquals("0.0", ReportText.app("dev"))
    }

    // ------------------------------------------------------------------ what to look at

    @Test fun whatLooksPrivateIsPointedAt() {
        val b = ReportText.build(env, source(listOf(
            "2026-12-22 09:00:00 [engine] said \"Zio Peppe\" and Anna Verdi, order 123456789, now @anna",
            "2026-12-22 09:00:00 [engine] YouTube Music: 200 in 1500 ms; IllegalStateException: Expected BEGIN_OBJECT")), now = now)
        assertEquals(listOf("Zio Peppe", "Anna Verdi", "123456789", "@anna"), b.points.map { b.text.substring(it.first, it.last + 1) })
    }

    @Test fun theHeadIsNotPointedAt() = assertEquals(emptyList<IntRange>(), ReportText.build(env, source(emptyList(), "Android 15 · Fairphone Fairphone Five 123456789"), ReportText.Choice(includeLog = false), now + 200_000_000).points)
}
