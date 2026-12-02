package com.xlollx.songport.sync

import com.xlollx.songport.providers.MusicProvider
import java.text.Normalizer

/**
 * New sync › "Listen on Alexa": a playlist copied to a service an Echo can play, under a name that
 * is easy to say. Pure logic, no UI. Alexa has no YouTube Music (or TIDAL, Plex...) skill: the way
 * to an Echo is a service it supports, then "Alexa, play <playlist> on <service>".
 */
object AlexaShortcut {
    /**
     * The services Alexa can play in at least one country (Amazon's list of supported music
     * services): Spotify, Amazon Music, Apple Music, Deezer. Either route of a service counts: both
     * write to the same account, which is the one Alexa is linked to. Which of them an Echo offers
     * depends on its country: the Alexa app (Settings › Music) says.
     */
    private val SERVICES = setOf("spotify", "spotify_bridge", "apple", "apple_bridge", "deezer", "deezer_bridge", "amazon")

    fun supportedByAlexa(serviceId: String): Boolean = serviceId in SERVICES

    /**
     * Where the shortcut can write: among the services already connected, the ones Alexa plays that
     * can make a playlist. Never the source's own account (a copy onto itself is not a way to an Echo).
     */
    fun destinations(connected: List<MusicProvider>, sourceId: String? = null): List<MusicProvider> =
        connected.filter { supportedByAlexa(it.serviceId) && it.canWrite && it.canCreatePlaylists && it.id != sourceId }

    private const val MAX_LENGTH = 40

    /**
     * A name Alexa hears right: letters, digits and single spaces only (no emoji or symbols; "&" is
     * said as [and]), dotted initials joined ("R.E.M." becomes "REM"), at most 40 characters cut at a
     * word, and never one the destination already has ([existing]; compared without case, accents or
     * punctuation): then a number follows ("Road Trip 2"). No "Trackhop" prefix. [fallback] stands in
     * for a name with nothing sayable in it.
     */
    fun voiceName(source: String, existing: Collection<String> = emptyList(), and: String = "and", fallback: String = "My music"): String {
        var s = source.replace("&", " $and ")
        // R.E.M. / U.S.A.: the dots between single letters go, so it is one word.
        s = Regex("(?<=\\b\\p{L})\\.(?=\\p{L}\\b)").replace(s, "").replace(Regex("(?<=\\b\\p{L})\\.(?=\\s|$)"), "")
        s = buildString { s.forEach { c -> append(if (c.isLetterOrDigit() || c == '\'' || c == '’') c else ' ') } }
        s = s.replace('’', '\'').trim('\'', ' ').replace(Regex("\\s+"), " ")
        if (s.length > MAX_LENGTH) s = s.take(MAX_LENGTH).let { cut -> if (s[MAX_LENGTH] == ' ') cut else cut.substringBeforeLast(' ', cut) }.trim()
        if (s.isEmpty()) s = fallback
        val taken = existing.mapTo(HashSet()) { key(it) }
        if (key(s) !in taken) return s
        var n = 2
        while (key("$s $n") in taken) n++
        return "$s $n"
    }

    /** True when the destination already has a playlist [name] would be mistaken for. */
    fun taken(name: String, existing: Collection<String>): Boolean = key(name) in existing.mapTo(HashSet()) { key(it) }

    private fun key(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).filter { it.isLetterOrDigit() }.lowercase()
}
