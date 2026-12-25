package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.SequenceInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Exported chats, all invented: Telegram Desktop's result.json and WhatsApp's text, and what of them is kept. */
class ChatExportTest {
    private val spotify = "https://open.spotify.com/track/InventedSongNumber0001"

    private fun audio(id: Int, performer: String?, title: String?, file: String? = null, seconds: Int = 200, media: String? = "audio_file") = buildString {
        append("""{"id": $id, "type": "message", "date": "2023-12-24T10:00:00", "date_unixtime": "${1_703_000_000 + id * 60}", "from": "Zelda Invented", "from_id": "user111222333", "file": "(File not included. Change data exporting settings to download.)", """)
        if (file != null) append(""""file_name": "$file", """)
        if (media != null) append(""""media_type": "$media", """)
        if (performer != null) append(""""performer": "$performer", """)
        if (title != null) append(""""title": "$title", """)
        append(""""mime_type": "audio/mpeg", "duration_seconds": $seconds, "text": "", "text_entities": []}""")
    }

    private fun said(id: Int, text: String) = """{"id": $id, "type": "message", "date": "2023-12-24T10:00:00", "date_unixtime": "${1_703_000_000 + id * 60}", "from": "Zelda Invented", "text": $text, "text_entities": [{"type": "plain", "text": "SECRET - Words"}]}"""

    private fun chat(vararg messages: String) = """{"name": "Zelda - Private Things", "type": "private_supergroup", "id": 99, "messages": [${messages.joinToString(",\n")}]}"""

    private fun read(s: String) = ChatExport.read(s.byteInputStream())
    private fun lines(r: ChatExport.Read) = r.found.map { "${it.track.artistLine} - ${it.track.title}" + (it.link?.let { l -> " <$l>" } ?: "") }

    private fun zip(vararg files: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> files.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } } }.toByteArray()

    // ---------------------------------------------------------------- Telegram

    @Test fun aTelegramGroupUsedAsAMusicShelf() {
        val r = read(chat(
            """{"id": 1, "type": "service", "date_unixtime": "1703000001", "actor": "Zelda Invented", "action": "create_group", "title": "Zelda - Private Things", "text": ""}""",
            audio(2, "The Invented", "First Light", "01 whatever.mp3", 187),
            audio(3, null, null, "Made Up Band - Second Song.mp3"),
            audio(4, "<unknown>", "Nobody Real - Third Song"),
            said(5, "\"Dinner at eight, call 555 0100\""),
            said(6, """["Listen: ", {"type": "link", "text": "$spotify"}, " and ", {"type": "text_link", "text": "this", "href": "https://www.deezer.com/track/1000000001"}]"""),
            said(7, "\"Paper Owls - Tall Grass\""),
            audio(8, "The Invented", "First Light"),
            audio(9, "Zelda Invented", null, "voice.ogg", 8, media = "voice_message"),
        ))
        assertEquals(
            listOf("The Invented - First Light", "Made Up Band - Second Song", "Nobody Real - Third Song", " -  <$spotify>", " -  <https://www.deezer.com/track/1000000001>", "Paper Owls - Tall Grass"), lines(r),
        )
        assertEquals(listOf(8, 4, 2, 1, 1), listOf(r.messages, r.audio, r.links, r.names, r.chats))
        assertTrue(r.whole)
        val first = r.found[0]
        assertEquals(187_000L, first.track.durationMs); assertEquals(1_703_000_120_000L, first.track.addedAt); assertEquals(2, first.times)
        assertTrue(r.found.all { it.sure })
    }

    @Test fun nothingButTheSongsStays() {
        val r = read(chat(said(1, "\"Mum - buy the bread\""), said(2, "\"Zelda Invented: 555 0100\""), audio(3, "A Band", "A Song"), said(4, "\"I love \\\"Tall Grass\\\" by Paper Owls, tell Bob Fictional\"")))
        assertEquals(listOf("A Band - A Song", "Paper Owls - Tall Grass"), lines(r))
        val all = r.found.toString()
        for (w in listOf("Zelda", "555", "bread", "SECRET", "Bob", "Private", "user111")) assertFalse(w, w in all)
    }

    @Test fun aWholeAccountIsAllItsChatsByDate() {
        val a = chat(audio(5, "B", "Later")); val b = chat(audio(1, "A", "Sooner"))
        val r = read("""{"about": "x", "personal_information": {"user_id": 1, "first_name": "Zelda"}, "contacts": {"list": [{"first_name": "Bob"}]}, "chats": {"about": "y", "list": [$a, $b]}, "left_chats": {"list": [${chat(audio(9, "C", "Last"))}]}}""")
        assertEquals(listOf("A - Sooner", "B - Later", "C - Last"), lines(r)); assertEquals(3, r.chats)
    }

    @Test fun aFileCutShortGivesWhatItHas() {
        val whole = chat(audio(1, "A", "One"), audio(2, "B", "Two"), audio(3, "C", "Three"))
        assertEquals(listOf("A - One", "B - Two"), lines(read(whole.substring(0, whole.indexOf("\"id\": 3") + 30))))
    }

    @Test fun oddJsonIsPassedOver() {
        val deep = "[".repeat(200_000) + "]".repeat(200_000)
        val r = read("""{"name": null, "x": $deep, "type": "saved_messages", "messages": [null, 3, "s", {"id": 1, "type": "message", "text": {"no": 1}, "performer": 5, "title": ["x"], "media_type": "audio_file", "duration_seconds": -4}, ${audio(2, "B\\u00f6lle", "M\\u00f3na \\\"live\\\"")}]}""")
        assertEquals(listOf("Bölle - Móna \"live\""), lines(r))
    }

    @Test fun whatIsNoChatIsRefused() {
        for (s in listOf("", "<!DOCTYPE html><html><body>Exported Data</body></html>", "A Band - A Song\nB - C", """{"tracks": [1]}""", """{"name": "x", "messages": 3}""")) {
            assertTrue(s, runCatching { read(s) }.exceptionOrNull() is ChatExport.NotAChat)
            assertFalse(s, s.isNotEmpty() && "messages" !in s && ChatExport.looksLike(s))
        }
        assertTrue(runCatching { ChatExport.read(zip("a.png" to ByteArray(9), "notes.txt" to "no chat".toByteArray()).inputStream()) }.exceptionOrNull() is ChatExport.NotAChat)
    }

    // ---------------------------------------------------------------- WhatsApp

    @Test fun whatsAppFromAndroidAndIPhoneInManyLanguages() {
        for (head in listOf(
            "24/12/23, 10:15 - Zelda: ", "12/24/23, 10:15 AM - Zelda: ", "12/24/23, 10:15\u202FAM - Zelda: ", "24.12.23, 10:15 - Zelda: ", "2023/12/24 10:15 - Zelda: ", "2023-12-24, 10:15 - Zelda: ",
            "24/12/23, 10:15 a. m. - Zelda: ", "24/12/2023 à 10:15 - Zelda: ", "2023. 12. 24. 오전 10:15 - Zelda: ", "24/12/23, 10.15 - +39 333 000 0000: ", "٢٤/١٢/٢٣، ١٠:١٥ - زيلدا: ",
            "[24/12/23, 10:15:30] Zelda: ", "\u200E[24.12.23, 10:15:30] Zelda: ", "[12/24/23, 10:15:30\u202FPM] ~\u00A0Zelda: ", "[2023/12/24 上午10:15:30] Zelda: ",
        )) {
            val r = read("${head}hello\n${head}Paper Owls - Tall Grass\nPaper Owls - Tin\n$head$spotify\n")
            assertEquals(head, listOf("Paper Owls - Tall Grass", "Paper Owls - Tin", " -  <$spotify>"), lines(r))
            assertEquals(head, 3, r.messages)
            assertFalse("Zelda" in r.found.toString())
        }
    }

    @Test fun whatsAppsOwnLinesAndFiles() {
        val r = read("""
            24/12/23, 10:15 - Messages and calls are end-to-end encrypted. Tap - to learn more.
            24/12/23, 10:16 - Zelda added Bob - Fictional
            24/12/23, 10:17 - Zelda: <Media omitted>
            24/12/23, 10:18 - Zelda: Made Up Band - Second Song.mp3 (file attached)
            24/12/23, 10:19 - Zelda: AUD-20231224-WA0003.mp3 (file attached)
            24/12/23, 10:20 - Zelda: meeting with the bank.m4a (file attached)
            24/12/23, 10:21 - Zelda: ‎<attached: 00000012-The Invented - First Light.mp3>
            24/12/23, 10:22 - Zelda: Paper Owls - Tall Grass <This message was edited>
        """.trimIndent())
        assertEquals(listOf("Made Up Band - Second Song", "The Invented - First Light", "Paper Owls - Tall Grass"), lines(r))
        assertEquals(listOf(6, 2, 0, 1), listOf(r.messages, r.audio, r.links, r.names))
    }

    @Test fun insideAZipBesideItsPictures() {
        val text = "[24/12/23, 10:15:30] Zelda: Paper Owls - Tall Grass".toByteArray()
        assertEquals(listOf("Paper Owls - Tall Grass"), lines(ChatExport.read(zip("IMG-1.jpg" to ByteArray(300_000) { 7 }, "_chat.txt" to text, "z.opus" to ByteArray(10)).inputStream())))
        assertEquals(listOf("A - One"), lines(ChatExport.read(zip("ChatExport_2023-12-24/result.json" to chat(audio(1, "A", "One")).toByteArray()).inputStream())))
    }

    // ---------------------------------------------------------------- one song

    @Test fun anAudioFileByItsTagsThenByItsName() {
        fun a(p: String?, t: String?, f: String? = null) = ChatSongs.audio(p, t, 0, f)?.let { "${it.track.artistLine}|${it.track.title}|${it.sure}" }
        assertEquals("The Invented|First Light|true", a("The Invented", "First Light", "x.mp3"))
        assertEquals("Made Up Band|Second Song|true", a(null, null, "01 - Made Up Band - Second Song.mp3"))
        assertEquals("Made Up Band|Second Song|true", a("", "Made Up Band - Second Song.mp3"))
        assertEquals("Made Up Band|Second_Song|true".replace('_', ' '), a(null, "track", "Made_Up_Band_-_Second_Song.flac"))
        assertEquals("|Only A Title|false", a("<unknown>", "Only A Title"))
        assertEquals("The Invented|Tune|true", a("The Invented", null, "Tune.m4a"))
        for (f in listOf("AUD-20231224-WA0003.mp3", "PTT-20231224-WA0003.opus", "audio_2023-12-24_10-15-30.ogg", "20231224.mp3")) assertNull(f, a(null, null, f))
        assertNull(a(null, null)); assertNull(a("Somebody", null)); assertNull(a(null, "..."))
        assertEquals(listOf("A", "B"), ChatSongs.audio("A & B", "Duet")!!.track.artists)
    }

    @Test fun aMessageOfText() {
        fun t(s: String) = ChatSongs.text(s).map { "${it.track.artistLine}|${it.track.title}|${it.link.orEmpty()}" }
        assertEquals(listOf("||https://link.deezer.com/s/invented1"), t("Listen to this https://link.deezer.com/s/invented1"))
        assertEquals(emptyList<String>(), t("mum - buy the bread"))
        assertEquals(listOf("Paper Owls|Tall Grass|$spotify"), t("[Paper Owls - Tall Grass]($spotify)"))
        assertEquals(emptyList<String>(), t("see https://example.org/a-b - and tell me"))
        val own = UniversalLink.build("Mine", listOf(Track(id = "1", title = "Tall Grass", artists = listOf("Paper Owls"), isrc = "ZZINV0000001"), Track(id = "2", title = "Tin", artists = listOf("Paper Owls"))))
        assertEquals(listOf("Paper Owls|Tall Grass|", "Paper Owls|Tin|"), t("here: ${own.url}"))
        assertEquals("ZZINV0000001", ChatSongs.text(own.url)[0].track.isrc)
    }

    @Test fun messagesPastedFromAChatAreReadWithoutTheirNames() {
        val r = SongsInText.read("[24/12/23, 10:15:30] Zelda - Work: Paper Owls - Tall Grass\n24/12/23, 10:16 - Bob: Paper Owls - Tin\n24/12/2023 10:17 - Made Up Band - Second Song: Live\n24/12/2023 10:18 - The Invented - First Light")
        assertEquals(listOf("Paper Owls - Tall Grass", "Paper Owls - Tin", "Second Song: Live", "First Light"), r.map { if (it.track.artistLine == "Paper Owls") "Paper Owls - ${it.track.title}" else it.track.title.substringAfter(" - ") })
    }

    // ---------------------------------------------------------------- size

    /** [n] copies of [piece] between [first] and [last], made as they are read. */
    private fun long(first: String, piece: String, n: Int, last: String): InputStream {
        val b = piece.toByteArray()
        val middle = object : InputStream() {
            var left = n.toLong() * b.size
            override fun read(): Int = if (left <= 0) -1 else b[((n.toLong() * b.size - left--) % b.size).toInt()].toInt() and 255
            override fun read(to: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                val at = ((n.toLong() * b.size - left) % b.size).toInt(); val k = minOf(len.toLong(), left, (b.size - at).toLong()).toInt()
                System.arraycopy(b, at, to, off, k); left -= k; return k
            }
        }
        return SequenceInputStream(java.util.Collections.enumeration(listOf(first.byteInputStream(), middle, last.byteInputStream())))
    }

    @Test(timeout = 60_000) fun aVeryLongChatIsReadAsItComes() {
        // Some 200 MB each: they would not fit, held whole, beside everything else a phone does.
        val piece = "${said(3, "\"" + "Just words, and more of them. ".repeat(30) + "\"")},\n"
        var told = 0
        val t = ChatExport.read(long("""{"name": "x", "type": "x", "messages": [""", piece, 180_000, audio(1, "A", "One") + "]}")) { told = it }
        assertEquals(listOf("A - One"), lines(t)); assertEquals(180_001, t.messages); assertEquals(180_000, told)
        val line = "24/12/23, 10:15 - Zelda: " + "Just words, and more of them. ".repeat(30) + "\n"
        assertEquals(listOf("A - One"), lines(ChatExport.read(long("", line, 200_000, "24/12/23, 10:15 - Zelda: A - One"))))
        // A line, or a string, that never ends.
        assertEquals(emptyList<String>(), lines(ChatExport.read(long("24/12/23, 10:15 - Zelda: ", "a - b ", 20_000_000, ""))))
        assertEquals(emptyList<String>(), lines(ChatExport.read(long("""{"name": "x", "messages": [{"type": "message", "text": """" + "\"", "a - b ", 20_000_000, ""))))
    }

    @Test fun moreSongsThanAreTakenSaySo() {
        val r = ChatExport.read(((1..ChatExport.MAX_SONGS + 50).joinToString(",", """{"type": "x", "messages": [""", "]}") { audio(it, "Band $it", "Song number $it") }).byteInputStream())
        assertEquals(ChatExport.MAX_SONGS, r.found.size); assertFalse(r.whole)
    }
}
