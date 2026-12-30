package com.xlollx.songport.sync

import java.net.URLEncoder
import java.util.Locale

/**
 * "Search it on…": the public search page of the big services for a track, by artist and title.
 * No API, no account: the service's own site (or app, where it claims the address) does the
 * search. The universal link's page (docs/open.html) builds the same addresses in JavaScript.
 */
object ServiceSearch {
    /** [serviceId] as the logos name it ([com.xlollx.songport.ui.ServiceLogos]). */
    class Site(val serviceId: String, val name: String, private val pattern: String) {
        fun url(query: String): String =
            pattern.replace("{store}", Locale.getDefault().let { WantedBuy.qobuzLocale(it.language, it.country) }).replace("{q}", encode(query))
    }

    private fun encode(q: String) = URLEncoder.encode(q.replace(Regex("""[/\\]+"""), " ").replace(Regex("""\s+"""), " ").trim(), "UTF-8").replace("+", "%20")

    val SITES: List<Site> = listOf(
        Site("spotify", "Spotify", "https://open.spotify.com/search/{q}"),
        Site("apple", "Apple Music", "https://music.apple.com/search?term={q}"),
        Site("ytm", "YouTube Music", "https://music.youtube.com/search?q={q}"),
        Site("deezer", "Deezer", "https://www.deezer.com/search/{q}"),
        Site("tidal", "TIDAL", "https://listen.tidal.com/search?q={q}"),
        Site("amazon", "Amazon Music", "https://music.amazon.com/search/{q}"),
        Site("soundcloud", "SoundCloud", "https://soundcloud.com/search?q={q}"),
        // Its store, in the phone's country: the web player (play.qobuz.com) turns phones away.
        Site("qobuz", "Qobuz", "https://www.qobuz.com/{store}/search?q={q}"),
        Site("bandcamp", "Bandcamp", "https://bandcamp.com/search?q={q}"),
        Site("audiomack", "Audiomack", "https://audiomack.com/search?q={q}"),
        Site("audius", "Audius", "https://audius.co/search/{q}"),
        Site("pandora", "Pandora", "https://www.pandora.com/search/{q}/all"),
        Site("anghami", "Anghami", "https://play.anghami.com/search/{q}"),
        Site("boomplay", "Boomplay", "https://www.boomplay.com/search/default/{q}"),
        Site("jiosaavn", "JioSaavn", "https://www.jiosaavn.com/search/{q}"),
        Site("gaana", "Gaana", "https://gaana.com/search/{q}"),
        Site("netease", "NetEase Cloud Music", "https://music.163.com/#/search/m/?s={q}"),
        Site("qqmusic", "QQ Music", "https://y.qq.com/n/ryqq/search?w={q}"),
        Site("linemusic", "LINE MUSIC", "https://music.line.me/webapp/search?query={q}"),
        Site("migu", "Migu Music", "https://music.migu.cn/v5/#/playlist?search={q}&playlistType=ordinary"),
        Site("yandex", "Yandex Music", "https://music.yandex.com/search?text={q}"),
        Site("jamendo", "Jamendo", "https://www.jamendo.com/search?q={q}"),
        Site("lastfm", "Last.fm", "https://www.last.fm/search?q={q}"),
    )

    /** How many of [SITES] are shown before "More services": the big six. */
    const val MAIN = 6

    /** What to search for a track: its first artist and its title. */
    fun query(title: String, artist: String): String = (artist.split(", ").firstOrNull().orEmpty() + " " + title).trim()
}
