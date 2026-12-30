package com.xlollx.songport.sync

/**
 * A link pasted where another service's was meant (#163): a SoundCloud set in "Playlist file (link)",
 * a Spotify playlist while the source is YouTube Music. Which service the link belongs to and what to
 * call it, so the page can say what to do ("pick SoundCloud as the source", or "this version can't read
 * SoundCloud links") instead of failing as "not a link to a playlist on X". The sentence is each page's
 * own: the server's web page and the app's translated strings are built from [hint].
 * Pure Kotlin: covered by tests.
 */
object WrongSource {

    /**
     * What a pasted link says: [serviceId] is the service it belongs to (the id [PlaylistLinks] gives
     * its links), [name] what to call that service, [available] whether this build has a connector for it.
     */
    data class Hint(val serviceId: String, val name: String, val available: Boolean)

    /** A SoundCloud short link (on.soundcloud.com/…, snd.sc/…): it leads to a set but names none until it is followed. */
    private val SOUNDCLOUD_SHORT = Regex("""https?://(?:on\.soundcloud\.com|snd\.sc)/""")

    /** The service the link in [text] belongs to, or null when [text] holds no playlist link of a known service. */
    fun serviceIn(text: String): String? =
        PlaylistLinks.parse(text)?.providerId ?: (if (SOUNDCLOUD_SHORT.containsMatchIn(text)) SoundCloudPublic.SERVICE else null)

    /**
     * The services' own names, by the id [PlaylistLinks] gives their links: every one it reads has one
     * (WrongSourceTest checks it), so a link is never said to be "a Youtube" or "a Tidal" one.
     */
    internal val NAMES: Map<String, String> = mapOf(
        "spotify" to "Spotify",
        "apple" to "Apple Music",
        "youtube" to "YouTube",
        "deezer" to "Deezer",
        "tidal" to "TIDAL",
        "soundcloud" to "SoundCloud",
        "netease" to "NetEase Cloud Music",
        "qqmusic" to "QQ Music",
        "anghami" to "Anghami",
        "jiosaavn" to "JioSaavn",
        "gaana" to "Gaana",
        "kkbox" to "KKBOX",
        "linemusic" to "LINE MUSIC",
        "awa" to "AWA",
        "migu" to "Migu Music",
        "tunefind" to "Tunefind",
        "playlisturl" to "Playlist file",
    )

    /** What to call [serviceId] where this build has no connector to name it: its own name ([NAMES]); the id itself only for one it does not know. */
    fun fallbackName(serviceId: String): String = NAMES[serviceId] ?: serviceId.replaceFirstChar { it.uppercase() }

    /**
     * The id [PlaylistLinks] gives the links of the service connector [serviceId] reads: a connector with
     * another route to the same service (Spotify's web sign-in "spotify_bridge", YouTube Music's "ytm", Anghami's
     * "anghami_web") answers to its link's id, without an account's "@2". For [hint]'s [current], where a link of the
     * very service listed is no news.
     */
    fun linkId(serviceId: String): String {
        val id = serviceId.substringBefore('@')
        return if (id == "ytm") "youtube" else id.removeSuffix("_bridge").removeSuffix("_web")
    }

    /**
     * What the link in [text], pasted for a source of service [current] (null: no service chosen), says: null
     * when [text] holds no link of a known service or the link is [current]'s own. [offered] gives the name
     * this build has for a connector of a service (null: it has none, so it cannot read such links).
     */
    fun hint(text: String, current: String?, offered: (serviceId: String) -> String?): Hint? {
        val other = serviceIn(text) ?: return null
        if (other == current) return null
        val there = offered(other)
        return Hint(other, there ?: fallbackName(other), available = there != null)
    }
}
