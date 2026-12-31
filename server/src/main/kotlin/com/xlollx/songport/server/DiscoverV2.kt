package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import kotlinx.serialization.json.JsonElement

/*
 * Where the features of the next release (Features.v2) join the server: their pages under Tools,
 * their API calls and their description. Each hook in Web, Api, Runner, ApiDocs, Cli and Mcp is
 * one line that asks [Features.v2] first, so with it off nothing here is reachable.
 */

/** Tools › Hopback, Poster and Followed artists; false when [rest] is none of them (or the features are off). */
internal fun Web.v2Tool(r: Web.Req, rest: List<String>): Boolean {
    if (!Features.v2) return false
    when (rest.firstOrNull()) {
        "hopback" -> wrappedPage(r, rest.drop(1))
        // Hopback's old address (Tools › Wrapped), in people's bookmarks: moved for good.
        "wrapped" -> redirect(r.ex, hopbackAddress(r.ex.requestURI.rawPath, rest.size - 1, r.ex.requestURI.rawQuery), 301)
        "poster" -> if (rest.size == 1) posterPage(r) else return false
        "alerts" -> if (rest.size == 1) alertsPage(r) else return false
        "nolyrics" -> if (rest.size == 1) syncedLyricsPage(r) else return false
        "matches" -> if (rest.size == 1) savedMatchesPage(r) else return false
        else -> return false
    }
    return true
}

/**
 * Where /tools/wrapped/... moved: /tools/hopback and the [below] last pieces of the address as sent ([rawPath],
 * never decoded: "a%20b%2Fc" stays one piece, written as it came), and its query as sent. The pieces are the
 * ones [Web] split the address in before decoding each, so a sub-path in front (SONGPORT_URL) is left out:
 * [Web.redirect] puts it back.
 */
internal fun hopbackAddress(rawPath: String, below: Int, rawQuery: String?): String {
    val pieces = rawPath.trim('/').split('/').filter { it.isNotEmpty() }.takeLast(below.coerceAtLeast(0))
    return "/tools/hopback" + pieces.joinToString("") { "/$it" } + (rawQuery?.let { "?$it" } ?: "")
}

/** The Tools page's tiles for them; none when off: Saved matches (under Clean up), then Discover's. */
internal fun v2DiscoverTools(): List<Tool> = if (!Features.v2) emptyList() else listOf(
    Tool("/tools/hopback", "Hopback", tx("web_your_top_artists_and_songs_from"),
        tx("web_your_top_artists_and_songs_your"), "gift"),
    Tool("/tools/poster", tx("tools_poster_title"), tx("discover_poster_desc"),
        tx("web_a_poster_of_a_playlist_its"), "poster"),
    Tool("/tools/alerts", tx("alerts_followed_title"), tx("alerts_followed_desc"),
        tx("web_follow_artists_and_be_told_of"), "bell"),
)

/** The API calls; false when [rest] is none of them (or the features are off). */
internal fun Web.apiV2(ex: HttpExchange, method: String, rest: List<String>, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (!Features.v2) return false
    val body = { apiJson(ex) }
    return apiWrapped(method, rest, body, json, error) { bytes, type -> sendBytes(ex, 200, bytes, type) } ||
        apiPoster(method, rest, query, json, error) ||
        apiFollowed(method, rest, body, json, error) ||
        apiSyncedLyrics(method, rest, query, json, error)
}

/** Their lines in the API's description (ApiDocs), and so in openapi.json and the guide's test. */
internal val V2_CALLS: List<ApiDocs.Call>
    get() = if (!Features.v2) emptyList() else listOf(
        ApiDocs.Call("GET", "/hopback", "Discover", "Hopback from real listening: the listening services connected (source, service, the periods each can tell, whether it counts plays) and every Hopback made (hopback), newest first (top artists and songs with their plays, musical age, decades, covers, period, from, card; unread: the playlists that could not be read, whose songs are missing)."),
        ApiDocs.Call("POST", "/hopback", "Discover", "Make a Hopback from what you played on a listening service (Last.fm, ListenBrainz, a personal server's play counts, Spotify official or web, Deezer, TIDAL, YouTube Music), or from the playlists and liked songs of any other music service connected (source=qobuz, its service or connector id: that service alone), over a period (month, half_year, year; the nearest one the service can tell); the best service connected when source is left out. Kept in your history; can take a minute (the years and covers are looked up).", body = "{\"source\"?: \"lastfm\", \"period\"?: \"month\" | \"half_year\" | \"year\"}"),
        ApiDocs.Call("GET", "/hopback/{hopback}", "Discover", "One Hopback, by its id or latest. change: for a month whose plays the service counts (Last.fm with its API, ListenBrainz), its plays, those of the month before (playsBefore), the difference and the artist played most then (topArtistBefore, or null); null otherwise. covered: what the figures are of, in words (the service, from when to when, plays counted or a ranking)."),
        ApiDocs.Call("GET", "/hopback/left-out", "Discover", "The songs and artists left out of Hopback and of the all-time stats' lists: leftOut, each with id, artist and title (null: the artist, with every song); group christmas: every Christmas song."),
        ApiDocs.Call("POST", "/hopback/left-out", "Discover", "Leaves a song (artist and title) an artist (artist alone) or every Christmas song (group christmas, told by the title, the album or the genre) out of the figures: every Hopback, those already made too, their pictures and the playlists made from them. Changes nothing on any service.", body = "{\"artist\": \"Sleep Sounds\", \"title\"?: \"White Noise\"} | {\"group\": \"christmas\"}"),
        ApiDocs.Call("DELETE", "/hopback/left-out/{entry}", "Discover", "Puts back a song or an artist left out, by its id."),
        ApiDocs.Call("GET", "/hopback/{hopback}/songs", "Discover", "The songs of a Hopback made from plays, the most played first (title, artists, album, isrc) and the name its playlist would have; no songs for one made from playlists or before they were kept."),
        ApiDocs.Call("POST", "/hopback/{hopback}/playlist", "Discover", "Saves a Hopback's songs as a playlist: a new one on the service to (its id), as a one-off transfer (see /transfers), or only the File playlist when it is left out. name: the playlist's, else Hopback, the period and the day it was made. Answers file and transfer (null without a service).", body = "{\"to\"?: \"<service>\", \"name\"?: \"My month\"}"),
        ApiDocs.Call("GET", "/hopback/{hopback}/card", "Discover", "A Hopback's card as a PNG image (a plainer card than the app's, the same figures); a refusal where the system cannot draw it."),
        ApiDocs.Call("GET", "/poster", "Discover", "The playlist poster's data: service= and playlist= (its id or name), layout= classic, minimal or bold. The songs it lists (those you play most first, from the playlist's own server or the first listening service connected; fromPlays marks them), the lineup of its most present artists, the palette from its cover (ground, groundEnd, ink, accent), the header (title, songs, length), a note on where the plays came from and the words for an image AI (coverPrompt). Draw it yourself, or open Tools › Playlist poster.", listOf("service", "playlist", "layout", "fresh")),
        ApiDocs.Call("GET", "/followed", "Discover", "The artists you follow, what each is checked for (releases, concerts, merch, records) and whether muted; whether the look runs on a schedule (enabled, every day or week), the concerts' country, how many notification channels take the news, and the latest news."),
        ApiDocs.Call("PATCH", "/followed", "Discover", "Turn the scheduled look on or off, every day or week.", body = "{\"enabled\"?: true, \"every\"?: \"day\" | \"week\"}"),
        ApiDocs.Call("POST", "/followed", "Discover", "Follow an artist: what it is checked for, your defaults where left out. Answers whether it was new (followed) and the artist.", body = "{\"name\", \"releases\"?, \"concerts\"?, \"merch\"?, \"records\"?}"),
        ApiDocs.Call("PATCH", "/followed/{artist}", "Discover", "Mute an artist (still followed, nothing said) or turn it on again, or change what it is checked for.", body = "{\"muted\"?, \"releases\"?, \"concerts\"?, \"merch\"?, \"records\"?}"),
        ApiDocs.Call("DELETE", "/followed/{artist}", "Discover", "Stop following an artist."),
        ApiDocs.Call("POST", "/followed/check", "Discover", "Look every artist followed up now (a background task): what is new goes to your notification channels that take New releases, and into the latest news."),
        ApiDocs.Call("GET", "/tools/nolyrics", "Services", "Synced lyrics: the songs on a Navidrome (or other Subsonic server), Jellyfin, Emby, Plex or Lyrion server without lyrics, with their file's path where the server reports it (read only; a large library takes a while). support says what the server allows: api (Jellyfin 10.9+, lyrics added through its API), files (Navidrome, Emby, Plex: .lrc/.txt files next to the music, once the admin has set the music folder on the page), report (Lyrion: listed only); canAdd whether lyrics can be added from here. Mopidy has no lyrics. service= its id, not needed when only one is connected.", listOf("service")),
        ApiDocs.Call("POST", "/tools/nolyrics/lookup", "Services", "Looks the songs without lyrics up on LRCLIB (about one song a second), limit= of them (default 25, up to 200) from offset= (next gives the following batch). Each found is synced, plain, none or error (LRCLIB did not answer). Writes nothing; the answer is kept for /save.", listOf("service", "limit", "offset")),
        ApiDocs.Call("POST", "/tools/nolyrics/save", "Services", "Adds the lyrics the last lookup found: through Jellyfin's API, or as new .lrc (synced) and .txt (plain) files next to the music. A song with lyrics by now is left as it is (kept), nothing is replaced or deleted; a song that fails is left untouched (failed, named in the log).", listOf("service")),
    )
