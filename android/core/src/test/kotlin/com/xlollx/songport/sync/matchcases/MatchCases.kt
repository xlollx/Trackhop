package com.xlollx.songport.sync.matchcases

import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.Matcher

/**
 * The eight matching cases of 25/12/2026 with invented songs of the same shape: the same kind of
 * title, the same differences between the two sides, lengths in the same relation. No name here is
 * a real artist's or song's. [MatchCasesToday] measures today's [Matcher] on them; [MatchCasesTest]
 * says what the matcher must do with them.
 */
object MatchCases {

    /** What a person expects of a pair. */
    enum class Want {
        /** Taken without asking. */
        SURE,
        /** Never taken by itself: at most kept for the person to check, or offered first in the card. */
        NOT_SURE,
        /** Never taken: not even as a match to check. It may be offered in the card, with its reason. */
        NOT_TAKEN,
    }

    /**
     * One source song and what a search of the target brings for it. [right]: the index of the
     * candidate a person would pick, null when none is the song. [server]: the target is a personal
     * server (its policy: [Matcher.SERVER_POLICY]). [numbers]: disc and track number by track id,
     * where the services give them.
     */
    class Case(
        val id: String, val case: Int, val shape: String,
        source: Track, candidates: List<Track>, val right: Int?, val want: Want,
        val server: Boolean = true,
        val numbers: Map<String, Pair<Int, Int>> = emptyMap(),
        /** The album's artist by track id, where it is not the track's (a compilation). */
        val albumArtists: Map<String, String> = emptyMap(),
    ) {
        private fun placed(t: Track): Track {
            val (disc, no) = numbers[t.id] ?: (0 to 0)
            return t.copy(trackNo = no, discNo = disc, albumArtist = albumArtists[t.id].orEmpty())
        }
        val source: Track = placed(source)
        val candidates: List<Track> = candidates.map(::placed)
        val policy: MatchPolicy get() = if (server) Matcher.SERVER_POLICY else MatchPolicy()
    }

    private var n = 0

    /** A track; [length] as "m:ss". */
    fun song(title: String, artists: List<String>, album: String, length: String, id: String = "t${++n}"): Track {
        val (m, s) = length.split(':').map { it.toInt() }
        return Track(id = id, title = title, artists = artists, album = album, durationMs = (m * 60 + s) * 1000L)
    }

    fun song(title: String, artist: String, album: String, length: String, id: String = "t${++n}") = song(title, listOf(artist), album, length, id)

    // ------------------------------------------------------------------ 1, 2: one song, several tracks

    /** One song on the streaming service, two tracks of one album on the server: 3:52 + 4:20 = 8:12 against 8:13. */
    val medley = song("Harbour Lights / Avenue of Paper Lanterns", "Tin Sparrow Parade", "Northern Idiom", "8:13", "medley")
    val partA = song("Harbour Lights", "Tin Sparrow Parade", "Northern Idiom", "3:52", "part-a")
    val partB = song("Avenue Of Paper Lanterns", "Tin Sparrow Parade", "Northern Idiom", "4:20", "part-b")

    // ------------------------------------------------------------------ 6: spaced letters

    private const val SPACED_ARTIST = "LUMENFALL"
    private const val SPACED_ALBUM = "h 0 r 1 z 0 n s"
    val spacedSource = song("c 0 n s t 3 l l a t 1 0 n", SPACED_ARTIST, "c 0 n s t 3 l l a t 1 0 n", "4:02", "spaced")
    /** What the server holds by that artist: seven other songs of the album, and the song in its extended version. */
    val spacedAlbum = listOf(
        song("m 0 n 0 l 1 t h", SPACED_ARTIST, SPACED_ALBUM, "4:00"),
        song("p a p e r l a n t e r n", SPACED_ARTIST, SPACED_ALBUM, "3:38"),
        song("h a l f s h a d 0 w", SPACED_ARTIST, SPACED_ALBUM, "4:21"),
        song("s 1 g n a l f 1 r e", SPACED_ARTIST, SPACED_ALBUM, "3:50"),
        song("t 1 d e l 0 c k", SPACED_ARTIST, SPACED_ALBUM, "4:05"),
        song("u n d e r t 0 w", SPACED_ARTIST, SPACED_ALBUM, "3:15"),
        song("v 3 r t 1 g 0", SPACED_ARTIST, SPACED_ALBUM, "4:10"),
        song("c 0 n s t 3 l l a t 1 0 n (Extended Version)", SPACED_ARTIST, SPACED_ALBUM, "5:14", "spaced-extended"),
    )

    // ------------------------------------------------------------------ 7: same song, another length

    val hiddenSource = song("Kestrels", "Ash Of A Crown", "Salinity", "3:55", "hidden")
    /** The album's last track, with the hidden track after it. */
    val hiddenTrack = song("Kestrels", "Ash Of A Crown", "Salinity", "6:11", "hidden-long")
    private val hiddenOthers = listOf(song("Salt Road", "Ash Of A Crown", "Salinity", "3:30"), song("Brine", "Ash Of A Crown", "Salinity", "2:58"))

    // ------------------------------------------------------------------ the cases, one by one

    private const val RAP_ALBUM = "Il sarto che cuciva la nebbia"
    private const val TAPE = "Forbice Mixtape, Vol. 3"

    val cases: List<Case> = listOf(
        // 1 and 2: each half of a medley against the whole, as today's matcher meets them.
        Case("1-medley-first-part", 1, "one song here, two tracks there: the first part alone", medley, listOf(partA, partB), null, Want.NOT_SURE),
        Case("2-part-against-medley", 2, "two songs here, one track there: one of them against the whole", partA, listOf(medley), null, Want.NOT_SURE),

        // 4: results that are another version, or the same title by someone else.
        Case(
            "4-edition-same-length", 4, "\"Title: Some Edition\" against the plain title, lengths alike, another album",
            song("Nightjar: Synthwave Edition", listOf("Hollow Meridian", "Vax Corliss"), "Nightjar: Synthwave Edition", "3:41"),
            listOf(song("Nightjar", "Hollow Meridian", "Glass Orchard", "3:41")), null, Want.NOT_SURE, server = true,
        ),
        Case(
            "4-edition-6s", 4, "the same, lengths 6 s apart",
            song("Nightjar: Synthwave Edition", listOf("Hollow Meridian", "Vax Corliss"), "Nightjar: Synthwave Edition", "3:41"),
            listOf(song("Nightjar", "Hollow Meridian", "Glass Orchard", "3:47")), null, Want.NOT_SURE,
        ),
        Case(
            "4-revisited", 4, "the plain title against \"Title (Revisited)\", another album, 12 s apart",
            song("Slow Antidote", "Marrowbrook", "Thin Weather", "3:20"),
            listOf(song("Slow-Antidote (Revisited)", "Marrowbrook", "Thin Weather Revisited", "3:32")), null, Want.NOT_TAKEN,
        ),
        Case(
            "4-other-artist", 4, "the same title by another artist, another album, lengths alike",
            song("Faultless", "Not For Hire Yet", "Low Tide Letters", "3:28"),
            listOf(song("Faultless", "North Fort", "Carbon Summer", "3:29")), null, Want.NOT_TAKEN,
        ),

        // 6: the title in spaced letters; the server has it in another version only.
        Case("6-spaced-letters", 6, "spaced letters; only the extended version is there, among seven other songs of the album", spacedSource, spacedAlbum, 7, Want.NOT_SURE),

        // 7: same title, artist and album, the album's track is 2:16 longer.
        Case("7-hidden-track-server", 7, "same title, artist, album; 2:16 longer; a personal server", hiddenSource, listOf(hiddenTrack) + hiddenOthers, 0, Want.SURE),
        Case("7-hidden-track-streaming", 7, "the same on a streaming service", hiddenSource, listOf(hiddenTrack) + hiddenOthers, 0, Want.NOT_SURE, server = false),
        Case(
            "7-two-takes", 7, "the album holds two tracks of that title, neither of the source's length",
            hiddenSource, listOf(hiddenTrack, song("Kestrels", "Ash Of A Crown", "Salinity", "4:40")) + hiddenOthers, null, Want.NOT_SURE,
        ),

        // 8: right matches a person would not doubt.
        run {
            val s = song("L'ancora inabissata di Re Tolomeo", "Capoverso", RAP_ALBUM, "3:13", "word-s")
            val c = song("L'ancora perduta di Re Tolomeo", "Capoverso", "$RAP_ALBUM (E altre storie di polvere e ruggine)", "3:13", "word-c")
            Case("8-one-word", 8, "one word of the title differs; artist, album (a subtitle in brackets on one side), length and track number agree", s, listOf(c), 0, Want.SURE,
                numbers = mapOf(s.id to (1 to 7), c.id to (1 to 7)))
        },
        Case(
            "8-one-word-no-numbers", 8, "the same where a side gives no track number: one word of the title differs, the rest agrees",
            song("L'ancora inabissata di Re Tolomeo", "Capoverso", RAP_ALBUM, "3:13"),
            listOf(song("L'ancora perduta di Re Tolomeo", "Capoverso", "$RAP_ALBUM (E altre storie di polvere e ruggine)", "3:13")), 0, Want.NOT_SURE,
        ),
        Case(
            "8-sign-in-name", 8, "a sign in the artist's name, written as a letter in the file's tag; album and length agree",
            song("Il sarto contro la nebbia", "Qu?nto", "Forbice Mixtape (Gold Edition)", "2:58"),
            listOf(song("Il sarto contro la nebbia", "Quinto", "Forbice Mixtape", "2:58")), 0, Want.SURE,
        ),
        Case(
            "8-sign-dropped", 8, "the sign left out of the artist's name in the tag; album agrees, lengths 12 s apart",
            song("Il sarto contro la nebbia", "Qu?nto", "Forbice Mixtape (Gold Edition)", "2:58"),
            listOf(song("Il sarto contro la nebbia", "Qunto", "Forbice Mixtape", "3:10")), 0, Want.SURE,
        ),
        run {
            val s = song("Bugie & Cortesia", "Veltro", TAPE, "3:44", "crew-s"); val c = song("Bugie & Cortesia", "Forbice Crew", TAPE, "3:44", "crew-c")
            Case("8-album-artist", 8, "a compilation: the file names the album's artist, not the track's; title, album, length agree",
                s, listOf(c), 0, Want.SURE, albumArtists = mapOf(s.id to "Forbice Crew", c.id to "Forbice Crew"))
        },
        Case(
            "8-various-artists", 8, "a compilation tagged \"Various Artists\"; title, album, length agree",
            song("Bugie & Cortesia", "Veltro", TAPE, "3:44"), listOf(song("Bugie & Cortesia", "Various Artists", TAPE, "3:44")), 0, Want.SURE,
        ),
        Case(
            "8-artists-in-one-field", 8, "three artists, one field in the tag; album named otherwise; lengths 12 s apart",
            song("Barca Di Fumo", listOf("Qu?nto", "Lama Storta", "Veltro"), "Forbice Mixtape, Vol. 2", "4:05"),
            listOf(song("Barca Di Fumo", "Qu?nto, Lama Storta, Veltro", "Forbice Mixtape II", "4:17")), 0, Want.NOT_SURE,
        ),
        Case(
            "8-renamed-artist", 8, "\"feat.\" in the title on one side, artists on the other; the artist's name shortened since",
            song("n!d! (feat. Brina & Sgomento)", "thazen", "34 gradi", "3:05"),
            listOf(song("n!d!", listOf("tha Zenith", "Brina", "Sgomento"), "34 gradi", "3:05")), 0, Want.SURE,
        ),
        Case(
            "8-feat-only", 8, "\"feat.\" in the title on one side, artists on the other; signs in the title",
            song("n!d! (feat. Brina & Sgomento)", "tha Zenith", "34 gradi", "3:05"),
            listOf(song("n!d!", listOf("tha Zenith", "Brina", "Sgomento"), "34 gradi", "3:05")), 0, Want.SURE,
        ),
        Case(
            "8-ampersand", 8, "\"&\" on one side, \"e\" on the other, other capitals",
            song("Bugie & Cortesia", "Veltro", TAPE, "3:44"), listOf(song("Bugie e cortesia", "Veltro", TAPE, "3:44")), 0, Want.SURE,
        ),
        Case(
            "8-length-only", 8, "title, artist and album agree; the file is 14 s longer (a mixtape's cut)",
            song("Inverno E Resto Qua", "Teschio Ramingo", "COME IL RE PAVONE", "3:20"),
            listOf(song("Inverno e resto qua", "Teschio Ramingo", "Come il re pavone", "3:34")), 0, Want.SURE,
        ),

        // 8, the look-alikes: none of these is the song. What a rule that forgives must still refuse.
        Case(
            "w-revisited-same-album", 8, "WRONG: \"(Revisited)\" on the same album, the same length",
            song("Slow Antidote", "Marrowbrook", "Thin Weather", "3:20"),
            listOf(song("Slow Antidote (Revisited)", "Marrowbrook", "Thin Weather", "3:21")), null, Want.NOT_TAKEN,
        ),
        Case(
            "w-piano-version", 8, "WRONG: \"(Piano Version)\" on the same album, the same length",
            song("Bugie & Cortesia", "Veltro", TAPE, "3:44"), listOf(song("Bugie & Cortesia (Piano Version)", "Veltro", TAPE, "3:45")), null, Want.NOT_TAKEN,
        ),
        Case(
            "w-other-artist-same-title", 8, "WRONG: another artist, the same title, another album, lengths 1 s apart",
            song("Faultless", "Not For Hire Yet", "Low Tide Letters", "3:28"),
            listOf(song("Faultless", "North Fort", "Carbon Summer", "3:29")), null, Want.NOT_TAKEN,
        ),
        Case(
            "w-cover-same-album-name", 8, "WRONG: a cover by another artist on an album of the same name, lengths 1 s apart",
            song("Stella Di Latta", "Coro Delle Grondaie", "Natale In Cortile", "2:51"),
            listOf(song("Stella Di Latta", "Banda Sottoscala", "Natale In Cortile", "2:52")), null, Want.NOT_SURE,
        ),
        Case(
            "w-live-take", 8, "WRONG: a live take on a live album, 9 s longer",
            song("Inverno E Resto Qua", "Teschio Ramingo", "Come il re pavone", "3:20"),
            listOf(song("Inverno E Resto Qua (Live)", "Teschio Ramingo", "Live at Teatro Grondaia", "3:29")), null, Want.NOT_TAKEN,
        ),
        run {
            val s = song("Prima Lettera Dal Fronte", "Capoverso", RAP_ALBUM, "3:13", "sib-s")
            val c = song("Ultima Lettera Dal Fronte", "Capoverso", RAP_ALBUM, "3:14", "sib-c")
            Case("w-sibling-title", 8, "WRONG: another song of the same album, one word of the title differs, lengths 1 s apart; the right one is not there", s, listOf(c), null, Want.NOT_SURE,
                numbers = mapOf(s.id to (1 to 2), c.id to (1 to 11)))
        },
        Case(
            "w-sibling-title-no-numbers", 8, "WRONG: the same, on services that give no track numbers",
            song("Prima Lettera Dal Fronte", "Capoverso", RAP_ALBUM, "3:13"), listOf(song("Ultima Lettera Dal Fronte", "Capoverso", RAP_ALBUM, "3:14")), null, Want.NOT_SURE,
        ),
        Case(
            "w-other-part", 8, "WRONG: another numbered piece of the same album, the same length",
            song("Intermezzo 2", "Capoverso", RAP_ALBUM, "1:10"), listOf(song("Intermezzo 3", "Capoverso", RAP_ALBUM, "1:10")), null, Want.NOT_TAKEN,
        ),
        Case(
            "w-other-length-streaming", 8, "WRONG for a streaming service: same title, artist, album name; another length; nothing says it is the only one",
            hiddenSource, listOf(song("Kestrels", "Ash Of A Crown", "Salinity (Deluxe)", "5:02")), null, Want.NOT_SURE, server = false,
        ),
        // A remaster on another album: the same recording by today's rules (sure today, and after). Kept to show it is not touched.
        Case(
            "r-remaster-other-album", 8, "a remaster on a collection, 3 s longer: the same recording by today's rules",
            song("Kestrels", "Ash Of A Crown", "Salinity", "3:55"), listOf(song("Kestrels - 2019 Remaster", "Ash Of A Crown", "The Brackish Years", "3:58")), 0, Want.SURE,
        ),
    )
}
