package com.xlollx.songport.sync

import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * A song that came in a chat, as Trackhop writes it down: the same for an exported chat ([ChatExport])
 * and for the user's own bot, so the same chat gives the same playlist either way.
 *
 * Only what names a song leaves here: an audio file's tags, a link to a song, "Artist - Title". Who
 * wrote, and every other word of a message, is dropped where it is read: never kept, shown, logged or
 * sent. A message is one call, in the order of the chat; [once] makes the playlist.
 */
object ChatSongs {
    /** A message can hold a playlist sent as a Trackhop link; a longer one than Trackhop makes is not opened. */
    private val OWN_LINK = Regex("""https?://(?:www\.)?trackhop\.org/open(?:\.html)?/?#([A-Za-z0-9_-]{8,8000})(?![A-Za-z0-9_-])""")
    private val ADDRESS = Regex("""https?://[^\s<>"'\\\])]+""")
    private val AUDIO_END = Regex("""\.(?:mp3|m4a|flac|ogg|oga|opus|wav|aac|wma|aiff?|alac|webm)$""", RegexOption.IGNORE_CASE)

    /** What a phone calls a recording or a file that lost its name: "AUD-20231224-WA0003", "audio_2023-12-24_10-15-30". */
    private val NO_NAME = Regex("""^(?:AUD|PTT|VID|AUDIO|VOICE|REC|RECORDING|TRACK|FILE)?[-_ ]?\d[\d\-_ .:]*(?:WA\d+)?$""", RegexOption.IGNORE_CASE)
    private val UNKNOWN = setOf("<unknown>", "unknown", "unknown artist", "artist", "[unknown]")

    /**
     * An audio file sent as music: [performer] and [title] as the messenger read them from its tags, its
     * length in [seconds], its [fileName] for what the tags lack, and the moment of the message ([at],
     * epoch ms). 0 and null where not known. Null when nothing names it; not sure without an artist.
     */
    fun audio(performer: String?, title: String?, seconds: Long = 0, fileName: String? = null, at: Long = 0): SongsInText.Found? {
        fun plain(s: String?) = SongsInText.tidy(s.orEmpty().replace('\n', ' '), 300).text.trim()
        val who = plain(performer).takeUnless { it.lowercase() in UNKNOWN }.orEmpty()
        val what = plain(title).replace(AUDIO_END, "").trim().takeUnless { NO_NAME.matches(it) }.orEmpty()
        val file = plain(fileName).substringAfterLast('/').takeIf { it.isNotEmpty() && !NO_NAME.matches(it.replace(AUDIO_END, "").trim()) }
            ?.let { PlaylistFiles.fromPath(if (AUDIO_END.containsMatchIn(it)) it else "$it.") }?.takeIf { it.title.isNotBlank() }
        val named = when {
            who.isNotEmpty() && what.isNotEmpty() -> CsvCodec.credited(Track(id = "", title = what, artists = CsvCodec.splitArtists(who)), who)
            // The title may be the file's name whole: "Artist - Title".
            what.isNotEmpty() -> PlaylistFiles.fromPath("$what.").takeIf { it.artists.isNotEmpty() } ?: file?.takeIf { it.artists.isNotEmpty() } ?: Track(id = "", title = what)
            file == null -> return null
            file.artists.isEmpty() && who.isNotEmpty() -> CsvCodec.credited(file.copy(artists = CsvCodec.splitArtists(who)), who)
            else -> file
        }
        if (named.title.none { it.isLetterOrDigit() }) return null
        val t = named.copy(album = "", path = null, durationMs = seconds.coerceIn(0, 86_400) * 1000, addedAt = at)
        return SongsInText.Found(CsvCodec.withStableId(t), sure = t.artists.isNotEmpty())
    }

    /**
     * The songs one message's [text] names, in their order: links to a song (a music app's short ones
     * too: still to be followed and read, by [fill]), Trackhop's own links, "Artist - Title". An address
     * under words is written as `[words](address)`. A line that may be no song is left out, and so is one
     * all in small letters ("mum - buy the bread"): in a chat it is somebody's words.
     */
    fun text(text: String, at: Long = 0): List<SongsInText.Found> {
        if (!mayName(text)) return emptyList()
        val out = ArrayList<SongsInText.Found>()
        val rest = OWN_LINK.replace(text) { m ->
            UniversalLink.parse(m.groupValues[1])?.items?.filter { it.title.isNotBlank() }?.forEach { i ->
                out += SongsInText.Found(CsvCodec.withStableId(CsvCodec.credited(Track(id = "", title = i.title, artists = CsvCodec.splitArtists(i.artist), isrc = i.isrc), i.artist)))
            }
            " "
        }
        out += SongsInText.read(rest).filter { it.sure && (it.link != null || capital(it.track.title) && it.track.artists.all(::capital)) }
        ADDRESS.findAll(rest).mapNotNull { TrackLinks.short(it.value.trimEnd('.', ',', ';')) }.distinct().forEach { out += SongsInText.Found(Track(id = "", title = ""), link = it) }
        return if (at <= 0) out else out.map { it.copy(track = it.track.copy(addedAt = at)) }
    }

    /** Not begun by a small letter; scripts without capitals pass. */
    private fun capital(s: String): Boolean = s.firstOrNull { it.isLetter() }?.isLowerCase() != true

    /** A quick look, for the many messages that name nothing: a link, a dash between spaces, a name in quotes. */
    private fun mayName(s: String): Boolean = "://" in s || "spotify:track:" in s || s.any { it in "-–—―\"“”„«»" }

    /**
     * [once], with the songs known by a link alone read from it: short links followed, then the user's own
     * account or the song's public page. Past the first few hundred the public page alone: an account is not
     * worn out for a chat. A video on YouTube that does not name a song is not sure, nor is the music
     * under a TikTok: a chat has any video.
     */
    suspend fun fill(env: Env, found: List<SongsInText.Found>, progress: (Int, Int) -> Unit = { _, _ -> }): SongsInText.Result {
        val gate = Semaphore(4)
        val long = coroutineScope {
            found.mapNotNull { f -> f.link?.takeIf { !f.named }?.let(TrackLinks::short) }.distinct().take(MAX_LINKS)
                .map { url -> async { url to gate.withPermit { TrackLinks.followShort(url)?.takeIf { TrackLinks.parse(it) != null } } } }.awaitAll()
        }.toMap()
        val listed = once(found.map { f -> long[f.link]?.let { f.copy(track = f.track.copy(id = TrackLinks.parse(it)!!.trackId), link = it) } ?: f })
        val anyVideo = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val many = listed.count { !it.named } > SongsInText.MAX_LINKS
        return SongsInText.fill(listed, progress, MAX_LINKS, sure = { it !in anyVideo }) { ref, link ->
            if (ref.service == TikTokShare.SERVICE) anyVideo += link
            if (ref.service == "youtube" && "music.youtube.com" !in link) TrackLookup.video(ref.trackId)?.let { (t, song) -> if (!song) anyVideo += link; t }
            else if (many) TrackLookup.describe(ref, link) else SongsInText.describe(env, ref, link)
        }
    }

    /** The most links of one chat asked about. */
    private const val MAX_LINKS = 2_000

    /** [found] as a playlist: in the order of the messages (by their dates, where known), each song once, where it came first. */
    fun once(found: List<SongsInText.Found>): List<SongsInText.Found> =
        SongsInText.merge(if (found.all { it.track.addedAt > 0 }) found.sortedBy { it.track.addedAt } else found)
}
