package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.sync.PlaylistCheck
import com.xlollx.songport.server.Html.h
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The API calls of the app's features brought to Desktop and Docker in 2.2 (the weekly unplayable
 * check, To fix, saved schedules, recent transfers and the rest): the same engine as the app's
 * screens and as this server's pages. False for any other call.
 */
internal fun Web.apiParity(ex: HttpExchange, method: String, rest: List<String>, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    fun body(): JsonObject? = apiJson(ex)
    if (apiToFix(method, rest, query, ::body, json, error)) return true
    if (apiSchedules(method, rest, ::body, json, error)) return true
    if (apiBlocklist(method, rest, ::body, json, error)) return true
    if (apiPlugins(method, rest, query, ::body, json, error)) return true
    if (apiDiy(ex, method, rest, query, ::body, json, error)) return true
    if (apiCommunity(method, rest, ::body, json, error)) return true
    if (apiTransfers(method, rest, ::body, json, error)) return true
    if (apiCopies(method, rest, ::body, json, error)) return true
    if (apiPlaylistNotices(method, rest, ::body, json, error)) return true
    if (apiWatched(method, rest, ::body, json, error)) return true
    if (apiWhere(method, rest, query, ::body, json, error)) return true
    if (apiTimeMachine(method, rest, query, ::body, json, error)) return true
    if (apiRules(method, rest, ::body, json, error)) return true
    if (apiChats(method, rest, ::body, json, error)) return true
    if (apiAiExtend(method, rest, ::body, json, error)) return true
    if (apiMake(method, rest, ::body, json, error)) return true
    if (apiScan(method, rest, json, error)) return true
    if (apiAiSongs(method, rest, ::body, json, error)) return true
    if (apiTwins(method, rest, ::body, json, error)) return true
    if (apiTrackLink(method, rest, ::body, json, error)) return true
    if (apiOpenLink(method, rest, ::body, json, error)) return true
    if (apiConnectionTest(method, rest, json, error)) return true
    if (apiRoast(method, rest, ::body, json, error)) return true
    if (apiSongsInText(method, rest, ::body, json, error)) return true
    if (apiChat(ex, method, rest, json, error)) return true
    if (apiNewPipe(ex, method, rest, json, error)) return true
    if (apiVanished(method, rest, json)) return true
    if (apiShareLink(method, rest, query, json, error)) return true
    if (apiOverlap(method, rest, ::body, json, error)) return true
    if (apiCompat(method, rest, ::body, json, error)) return true
    if (apiListens(method, rest, ::body, json, error)) return true
    if (apiLifetime(ex, method, rest, json, error)) return true
    if (apiMyRecords(method, rest, query, json, error)) return true
    if (apiWishlistLink(method, rest, query, json, error)) return true
    if (apiMyRecordsWrite(method, rest, query, ::body, json, error)) return true
    if (apiVenues(method, rest, query, ::body, json, error)) return true
    if (apiCover(ex, method, rest, json, error)) return true
    if (apiShared(method, rest, ::body, json, error)) return true
    if (rest == listOf("files", "text") && method == "POST") {
        val b = body() ?: return true.also { error(400, "Send JSON: {\"name\"?, \"text\"}.") }
        val (id, n) = runCatching { importText(b.text("name").orEmpty(), b.text("text").orEmpty()) }.getOrElse { return true.also { _ -> error(400, it.message ?: tx("web_error")) } }
        json(201, buildJsonObject { put("name", "$id.csv"); put("tracks", n) })
        return true
    }
    when {
        rest == listOf("tools", "unplayable", "weekly") && method == "GET" -> json(200, unplayableWeeklyJson())
        rest == listOf("tools", "unplayable", "weekly") && (method == "PATCH" || method == "PUT") -> {
            val b = body() ?: return true.also { error(400, "Send JSON: {\"enabled\": true}.") }
            val on = b.flag("enabled") ?: return true.also { error(400, "Send JSON: {\"enabled\": true}.") }
            PlaylistCheck.set(env, on)
            json(200, unplayableWeeklyJson())
        }
        rest == listOf("tools", "unplayable", "weekly", "run") && method == "POST" -> {
            if (Tasks.running(UnplayableWeekly.TITLE)) return true.also { error(409, "The check is already running.") }
            val t = UnplayableWeekly.start(env, all = true)
            json(202, buildJsonObject { put("task", t.id) })
        }
        else -> return false
    }
    return true
}

private fun Web.unplayableWeeklyJson() = buildJsonObject {
    val last = PlaylistCheck.last(env)
    put("enabled", PlaylistCheck.on(env))
    put("services", buildJsonArray { PlaylistCheck.services(env).forEach { add(JsonPrimitive(it.id)) } })
    put("channels", PlaylistNews.channels(env).size)
    put("last", last?.let { l ->
        buildJsonObject {
            put("at", l.at); put("unplayable", l.gone); put("swapped", l.swapped); put("playlists", l.playlists); put("services", l.services); put("notRead", l.failed); put("later", l.later)
            put("summary", UnplayableWeekly.summary(l))
        }
    } ?: JsonNull)
    put("next", if (PlaylistCheck.on(env)) JsonPrimitive((last?.at ?: System.currentTimeMillis()) + UnplayableWeekly.EVERY_MS) else JsonNull)
}

/** Their lines in the API's description (ApiDocs), and so in openapi.json and the guide's test. */
internal val PARITY_CALLS: List<ApiDocs.Call> = listOf(
    ApiDocs.Call("GET", "/shared", "Shared playlists", "The shared playlists this Trackhop is in as a member: id, name, transport, syncId (the sync that keeps it here) and the members (name, service, curator, me)."),
    ApiDocs.Call("POST", "/shared", "Shared playlists", "Join a shared playlist from its invite link (one meeting on an encrypted ntfy channel or in a Trackhop server's mailbox), kept on a service here (a new playlist, or playlist: one of yours); the first run starts at once.", body = "{\"link\", \"service\", \"name\"?, \"playlist\"?}"),
    ApiDocs.Call("DELETE", "/shared/{group}", "Shared playlists", "Leave a shared playlist: the others are told; your playlist stays as it is."),
    ApiDocs.Call("PUT", "/services/{service}/playlists/{playlist}/cover", "Playlists", "Put a cover on a playlist of yours, where the service takes one (canSetCover): a drawn one ({\"variant\": N}: from its title and artists, no AI; another number, another cover) or an image of yours sent as the body (Content-Type image/jpeg or image/png).", body = "{\"variant\"?} | (an image)"),
    ApiDocs.Call("GET", "/venues", "Discover", "The venues you follow and your city; nights=true adds the dates of the coming weeks there (date, artist, venue, city, url).", listOf("nights")),
    ApiDocs.Call("GET", "/venues/search", "Discover", "Find a venue to follow: q= its name, country= a two-letter code (Ticketmaster with your key, and MusicBrainz): id, name, city, country.", listOf("q", "country")),
    ApiDocs.Call("POST", "/venues", "Discover", "Follow a venue (as GET /venues/search found it).", body = "{\"id\", \"name\", \"city\"?, \"country\"?}"),
    ApiDocs.Call("DELETE", "/venues/{venue}", "Discover", "Stop following a venue."),
    ApiDocs.Call("GET", "/diary", "Discover", "Your concert diary from setlist.fm (a key needed): user= your setlist.fm user name (kept), refresh=true reads it again. concerts, artists, venues, topArtist and the setlists, the latest first.", listOf("user", "refresh")),
    ApiDocs.Call("POST", "/diary", "Discover", "Add the concerts of a CSV file of yours to the diary, beside setlist.fm's or alone: a column for the date and one for the artist, by the names in the first row; venue, city, country (two letters) and tour where there. A concert setlist.fm lists too is counted once. Answers added, known and skipped (rows with no date or artist).", body = "{\"csv\": \"date,artist,venue,city\\n...\"}"),
    ApiDocs.Call("DELETE", "/diary", "Discover", "Take the concerts that came from files out of the diary; setlist.fm's stay."),
    ApiDocs.Call("GET", "/records/mine", "Discover", "My records, with your Discogs token (Settings): kind=collection (the default: user, items with id, title, artist, year, formats; value: minimum, median, maximum) or wantlist (items and markets: forSale, lowest, currency). As last read; refresh=true reads Discogs again.", listOf("kind", "refresh")),
    ApiDocs.Call("GET", "/records/mine/link", "Discover", "Your Discogs wantlist as a link to a page of trackhop.org that lists the records, with where to look for each; whoever has the link can read it. releases= only those (release numbers, with commas), name= the list's name. The records travel in the link itself, nothing is uploaded; about 100 fit in one, more take several: links with url, part, parts, first, last, records, total and qr (SVG, where the link is short enough).", listOf("releases", "name")),
    ApiDocs.Call("GET", "/tools/lifetime", "Discover", "All-time stats, as last read from your service's export of your listening history: sources, from, to, plays, ms, timed, artists, tracks, clock (per hour of the day), topArtists, topTracks, years; null when none was read."),
    ApiDocs.Call("PUT", "/tools/lifetime", "Discover", "Read an export of your listening history (Spotify's extended streaming history, YouTube's Takeout, Deezer's export: the .zip, a .json or the .xlsx) sent as the body: the sums are kept and answered; the listens are not written anywhere.", body = "(the file)"),
    ApiDocs.Call("DELETE", "/tools/lifetime", "Discover", "Forget the all-time stats."),
    ApiDocs.Call("POST", "/listens", "Discover", "Mark as listened: an album (album: a Deezer album id, with albumTitle and albumArtist), a playlist (service, playlist) or a list (text, \"Artist - Title\" lines) sent to Last.fm and ListenBrainz (lastfm, listenbrainz: both connected ones by default) as listens, one song after the other, ending at at (2026-11-24T21:00 or epoch ms; now by default), or starting then with finished false. Last.fm takes the last 14 days only.", body = "{\"album\"? | \"service\"?, \"playlist\"? | \"text\"?, \"at\"?, \"finished\"?, \"lastfm\"?, \"listenbrainz\"?}"),
    ApiDocs.Call("POST", "/tools/compatibility", "Tools", "Compatibility of two playlists (yours and a friend's: one of yours, or a public link): score (0-100), songsA, songsB, commonPercent, common, sharedArtists, forA (from B, what A would likely enjoy), forB.", body = "{\"a\": {\"service\", \"playlist\"} | {\"link\"}, \"b\": {\"service\", \"playlist\"} | {\"link\"}}"),
    ApiDocs.Call("POST", "/tools/overlap", "Tools", "Two subscriptions: how much of your libraries (liked songs and your own playlists, up to sixty each) on two connected services is on both: songsA, songsB, both, percent, coveredA, coveredB, verdict (same, a_in_b, b_in_a, partial, apart), summary, onlyA and onlyB, and unread, the playlists that could not be read (their songs are missing from all of it). Reads every playlist: it can take minutes.", body = "{\"a\": \"<service>\", \"b\": \"<service>\"}"),
    ApiDocs.Call("GET", "/services/{service}/playlists/{playlist}/link", "Playlists", "The playlist as universal links (trackhop.org/open), which open it on any service: the songs travel in the link itself. A long playlist takes several: url, part, parts, first, last, songs, total; qr is the link as a QR code in SVG where it is short enough for one (else null). with=all, or some services (with=spotify,tidal): the link also opens the whole playlist there, this one and the ones your syncs keep the same as it; playlists then lists them: service, name, url, opens (everyone, link: whoever has its link, nobody, unknown) and inLink. One that nobody else can open is left out; nothing is made public."),
    ApiDocs.Call("GET", "/vanished", "Playlists", "Vanished songs: what left your playlists, from the dated backup copies (Tools › Backup) and what mirror syncs removed, newest first: track, where, lastSeen, sync (for a sync's removals). Not the playlists that renew themselves."),
    ApiDocs.Call("POST", "/tools/roast", "Tools", "Roast a playlist with your own AI (set up in Tools › Playlist generator): level gentle, spicy (the default) or savage; explicit allows swear words. Only the playlist's name and a summary of its songs go to the AI. Answers playlist, level and roast (the text).", body = "{\"service\", \"playlist\": \"<id or name>\", \"level\"?, \"explicit\"?}"),
    ApiDocs.Call("POST", "/services/{service}/test", "Services", "Test the connection: three calls, one after the other (who is signed in, the playlist list, one search), each with ok and what the service answered (detail); ok when all three worked. Read only."),
    ApiDocs.Call("POST", "/tracks/link", "Playlists", "A song's link from any service, on one of yours: source (the song the link is about), exact (the same recording there, where song.link knows it), candidates (a search's best, with their score in %), best. With playlist (one of yours, id or name) the best, or choice (a candidate's id), is added to it: added.", body = "{\"link\", \"service\", \"playlist\"?, \"choice\"?}"),
    ApiDocs.Call("POST", "/tracks/open", "Playlists", "Where a song's or a playlist's link opens on your own service (the setting openOn, or the service named): url, and how: same (it was that service's already), song (the same song there, by song.link or your account), search (the service's search with its artist and title), playlist (the one your syncs keep the same). Nothing is changed.", body = "{\"link\", \"service\"?}"),
    ApiDocs.Call("POST", "/files/text", "Files", "A playlist pasted as text, one song per line (Artist - Title; numbers in front and your own name patterns are understood), saved as a File playlist: its file name and how many songs.", body = "{\"name\"?, \"text\"}"),
    ApiDocs.Call("POST", "/tools/songs", "Tools", "The songs a text names (a discussion, a chat, an article you copied): links to a song, \"Artist - Title\" and \"Title\" by Artist, each once, with sure (false: the line may be no song), times (how often it is named) and its link; unreadLinks. ai true asks your own AI too: the text is sent to its provider, other people's words included, in up to 8 requests of 12,000 characters (aiError when it did not answer). A text too long to be read whole says how much was: readChars, aiReadChars. Nothing is saved, and no page is opened: a page's address alone is refused.", body = "{\"text\", \"ai\"?}"),
    ApiDocs.Call("POST", "/files/songs", "Files", "The same as POST /tools/songs, and the sure songs (all: every one) are saved as a File playlist: name and tracks.", body = "{\"text\", \"name\"?, \"ai\"?, \"all\"?}"),
    ApiDocs.Call("POST", "/tools/chat", "Tools", "The songs of a chat you exported: the request's body is the file, Telegram Desktop's result.json (format JSON, not HTML) or WhatsApp's .txt, also inside a .zip, of any size (it is read as it arrives and not kept). Audio files (performer, title, length), links to a song and lines written as \"Artist - Title\", in the order of the chat, each once, with sure, times and link; unreadLinks; read: how many messages, and how many songs came as audio, links and names, from how many chats; more: true when the chat names more than 10,000 songs. Other messages and people's names are never in the answer, nothing is sent to an AI, nothing is saved."),
    ApiDocs.Call("POST", "/files/chat", "Files", "The same as POST /tools/chat, and the sure songs (all=true: every one) are saved as a File playlist: name and tracks.", query = listOf("name", "all")),
    ApiDocs.Call("POST", "/tools/newpipe", "Tools", "Playlists for NewPipe: the request's body is your own NewPipe backup (the .zip of Export database, up to 20 MB), the address names service and playlist (an id or a name; once for each). The answer has backup (a new .zip in base64, with the playlists added and everything else as it was), added (name, songs) and leftOut (songs not found on YouTube); stopped when YouTube stopped answering. With keep=true the answer has file instead of backup: GET /tools/newpipe/{file} gives the .zip, for an hour. Your file is not changed: keep it, importing it again brings NewPipe back as it was. Not in the Microsoft Store's package.", query = listOf("service", "playlist", "keep")),
    ApiDocs.Call("GET", "/tools/newpipe/{file}", "Tools", "The .zip a POST /tools/newpipe with keep=true made: kept in memory for an hour, only the last one. Not in the Microsoft Store's package."),
    ApiDocs.Call("GET", "/services/{service}/twins", "Playlists", "Playlist twins: the copies of one playlist on the service (same name, or nine songs in ten the same), each group with its copies (id, name, tracks, the syncs that use it, notInKept) and the one proposed to keep. Reads every playlist."),
    ApiDocs.Call("POST", "/services/{service}/twins", "Playlists", "Keep one copy of a group (as GET just read it) and delete the others, each saved in Files first; addMissing (true by default) adds to the one kept the songs only the others have. A copy a sync uses is never deleted.", body = "{\"group\", \"keep\": \"<playlist id>\", \"addMissing\"?}"),
    ApiDocs.Call("GET", "/services/{service}/scan", "Playlists", "Library scan, read only: the songs in more than one of your playlists on the service (repeats: track and the playlists), and the liked songs in no playlist (likedInNoPlaylist); notRead names what could not be read. Reads every playlist once: a large library takes a while."),
    ApiDocs.Call("POST", "/services/{service}/playlists/{playlist}/new", "Playlists", "A new playlist on the same service from this one: op copy, merge (with: other playlists' ids or names; dropDuplicates, true by default), split (size: songs in each part; or parts: 2 to 5 named parts, each {name, artists, albums, songs (ids or titles), positions (from 1)}, a song going in one part only, its song pick first, then its album, then its artist; rest: \"part\" makes the songs in no part one more part, else they stay only in the original), sort (by: artist, title, album, year, added, duration, reverse; then: a second key, ties keep their order), group (by: artist or album: the songs of one brought together where the first is, in their order) or shuffle; name optional. preview: true answers {before, after} (each a list of {name, tracks}) at once and makes nothing. The original never changes. Otherwise a background task.", body = "{\"op\", \"with\"?, \"size\"?, \"parts\"?, \"rest\"?, \"by\"?, \"then\"?, \"dropDuplicates\"?, \"name\"?, \"preview\"?}"),
    ApiDocs.Call("POST", "/tools/ai/extend", "Tools", "Extend a playlist with your own AI (Tools › Playlist generator's): more songs in the spirit of the description, or of the songs already there when left out; only those found on the service are added, at the end (into: end) or into a new playlist (into: new, name). A background task: GET /tasks/{task}.", body = "{\"service\", \"playlist\": \"<id or name>\", \"description\"?, \"count\"?: 10, \"into\"?: \"end\" | \"new\", \"name\"?}"),
    ApiDocs.Call("GET", "/transfers", "Playlists", "Recent transfers: the File playlists sent once to a service (a setlist, a pasted list), newest first, for a week: id, name, created, target, running, result (added, alreadyThere, notFound, rejected: found but refused by the service when added, toReview, runId: its review is GET /runs/{run}/review)."),
    ApiDocs.Call("POST", "/transfers", "Playlists", "Send a File playlist once to a service, as a new playlist there: not a sync, it shows in GET /transfers.", body = "{\"file\": \"<File playlist>\", \"to\": \"<service>\", \"name\"?}"),
    ApiDocs.Call("GET", "/transfers/{transfer}", "Playlists", "One recent transfer."),
    ApiDocs.Call("DELETE", "/transfers/{transfer}", "Playlists", "Take a transfer off the list; the playlist it made stays."),
    ApiDocs.Call("GET", "/copies", "Playlists", "Copies before big syncs: before a sync that adds or removes bigChanges songs or more, the first run of a new multi sync or several syncs made at once, the destination's playlists and library are saved as they were. keep (copies kept for each service; 0: none) and copies, newest first: id, service, serviceName, takenAt, reason (the sync), lists, tracks, unread."),
    ApiDocs.Call("PATCH", "/copies", "Playlists", "How many copies of each service are kept: 0 (no copies), 3, 5 or 10.", body = "{\"keep\": 5}"),
    ApiDocs.Call("GET", "/copies/{copy}", "Playlists", "A copy compared with the service as it is now: what a restore would do, list by list (id, name, action add_missing, recreate, copy or same, tracks, newName for a copy). Reads every list of the copy."),
    ApiDocs.Call("DELETE", "/copies/{copy}", "Playlists", "Delete a copy."),
    ApiDocs.Call("POST", "/copies/{copy}/restore", "Playlists", "Restore a copy (a background task: GET /tasks/{task}): only additions. Songs missing from liked songs, albums and artists are added back; a playlist gone or changed since is made again, private, with the copy's songs in its order. Nothing is removed. lists: the ids to restore (all by default).", body = "{\"lists\"?: [\"<id>\"]}"),
    ApiDocs.Call("GET", "/timemachine", "Playlists", "The playlist time machine: how playlists were at earlier dates, noted as syncs, copies and backups read them (nothing is asked for it). days (how far back it goes; 0: off), bytes (the room it takes) and playlists, the one that changed last first: service, serviceName, playlist (its id), name, versions, tracks, changed, since (the oldest version). room is how many bytes there are in all; when they are full, shortened names the playlists whose older versions were dropped for it and notFollowed those with none."),
    ApiDocs.Call("PATCH", "/timemachine", "Playlists", "How many days back the versions go: 0 (off, and the versions kept are deleted), 30, 90 or 365.", body = "{\"days\": 90}"),
    ApiDocs.Call("GET", "/timemachine/{service}/{playlist}", "Playlists", "A playlist's versions, newest first: id, at, from (seen: read by a sync or a backup; copy: a copy before a big sync; backup: a dated backup file), tracks, how many songs came and left since the version before, and for liked songs the account they were read from."),
    ApiDocs.Call("DELETE", "/timemachine/{service}/{playlist}", "Playlists", "Forget a playlist's versions; copies before big syncs and backup files stay."),
    ApiDocs.Call("GET", "/timemachine/{service}/{playlist}/{version}", "Playlists", "One version: its songs. with=<another version's id> adds what differs between the two (leftSince, cameSince); with=now reads the playlist on its service and adds the same against it, the ways back that make sense (missing, copy, exact), undoneBy (the syncs with removals that write this playlist and would undo it), alsoUsedBy (the other syncs of this playlist, which may bring back what exact takes out or carry the change to other playlists), gone (no longer on the service), seen (says which songs exact would remove: send it with restore) and problem (why it cannot be touched now, as when the service does not give it whole: only a copy is possible).", listOf("with")),
    ApiDocs.Call("POST", "/timemachine/{service}/{playlist}/{version}/restore", "Playlists", "Go back (a background task: GET /tasks/{task}). missing: the songs that left are added again, nothing removed; copy: a new private playlist as it was, this one untouched; exact: the playlist itself as it was, songs that came since removed, unless most of the old ones could not be put back. The playlist is read again right before it is written; not read whole, nothing is. With exact, seen (as with=now gave it) refuses with 409 when other songs than those would be removed.", body = "{\"how\": \"missing\" | \"copy\" | \"exact\", \"seen\": \"…\"}"),
    ApiDocs.Call("GET", "/playlist-notices", "Playlists", "News about your playlists, newest first: id, kind (watched: a playlist you keep an eye on; swapped: songs your service put in the place of yours; gone: songs no longer there), service, playlist, name, at, seen, summary, counts, and the songs (came, went, swapped with was and now). At most ${com.xlollx.songport.sync.PlaylistNotices.MAX_SONGS} songs of each are listed; counts has them all. Kept for ${com.xlollx.songport.sync.PlaylistNotices.KEEP_DAYS} days."),
    ApiDocs.Call("POST", "/playlist-notices/seen", "Playlists", "Mark one as seen, or all of them with an empty body: what is seen is not sent to the channels.", body = "{\"id\"?: \"<notice id>\"}"),
    ApiDocs.Call("DELETE", "/playlist-notices/{notice}", "Playlists", "Take one off the list. Nothing changes in the playlist; songs swapped or gone count as fine as they are, and are not brought up again."),
    ApiDocs.Call("POST", "/playlist-notices/{notice}/answer", "Playlists", "Answer about one song of a notice of songs swapped or gone. song: the id of the song that was (swapped[].was.id, or went[].id). fine: today's version stays and is not brought up again, unless it changes once more. mine (swapped only): the version you had goes back in its place, if the service still has it. outcome: fine; done; added (yours is back, the other one stays, for removing it would remove every copy of it); nothing (it was in order already); not_there (the service no longer has yours, nothing was changed). Tools › Unplayable tracks on the page can undo it.", body = "{\"answer\": \"fine\" | \"mine\", \"song\": \"<song id>\"}"),
    ApiDocs.Call("GET", "/watched", "Playlists", "The playlists you keep an eye on, yours or anybody's: once a day each is read, and what came and went is in GET /playlist-notices (kind watched) and goes to the notification channels that take the playlists' news. service, playlist, name, since, lastLook, and failingSince and why when it could not be read. most: how many there can be."),
    ApiDocs.Call("POST", "/watched", "Playlists", "Keep an eye on one more: a playlist of a connected service, or a link to one. It is read now, so what cannot be read is refused now, with the reason; so is a list that renews itself.", body = "{\"service\", \"playlist\"} | {\"link\"}"),
    ApiDocs.Call("DELETE", "/watched/{service}/{playlist}", "Playlists", "Stop keeping an eye on it; its news go too."),
    ApiDocs.Call("POST", "/watched/look", "Playlists", "Look at all of them now (a background task: GET /tasks/{task})."),
    ApiDocs.Call("GET", "/where", "Playlists", "Where is this song? The songs with these words, and in which of your playlists each is, on every connected service: places (service, playlist, name, position, track, readAt; otherVersion: how it is called there when it is a live, a remix...) and missing (the playlists that go with those, a copy or the other side of a sync, and lack it). It looks in what Trackhop has read already, and asks no service: old says how many playlists were read over a month ago.", listOf("q")),
    ApiDocs.Call("POST", "/where/refresh", "Playlists", "Read your playlists again for GET /where, on every service or one (a background task: GET /tasks/{task}). On YouTube it takes at most a fifth of the day's quota; the rest waits for the next time.", body = "{\"service\"?}"),
    ApiDocs.Call("POST", "/where/remove", "Playlists", "Take a song out of one playlist, as GET /where names it. The playlist is read again first: without confirm it says what would happen (copies: how many go, for a service that takes every copy; putBackBy: syncs that may put it back; reaches: syncs that take it out of other playlists too); with confirm it is done. 409 when the song is no longer there.", body = "{\"service\", \"playlist\", \"track\": \"<id>\", \"position\"?, \"confirm\"?: true}"),
    ApiDocs.Call("POST", "/where/add", "Playlists", "Add a song where it is missing: from names it as GET /where does. Without confirm it says which song it would be on that service; 409 when the playlist has it, or no song there is surely this one.", body = "{\"service\", \"playlist\", \"from\": {\"service\", \"playlist\", \"track\"}, \"confirm\"?: true}"),
    ApiDocs.Call("GET", "/rules/recipes", "Playlists", "Ready-made playlists by rules for the services connected now: id, name, about, usable (false: about says why), lists (what you choose: taken from, left out, or none) and least (how many of them). POST /rules and /rules/preview take the id as recipe."),
    ApiDocs.Call("GET", "/rules", "Playlists", "The playlists by rules: lists put together (from) less others (minus), and what a song must be to stay. Each is a source of syncs: POST /syncs with source {\"service\": \"rules\", \"playlist\": \"<id>\"}. id, name, from and minus (service, playlist, name), in (any or all of the from lists), artists, notArtists, genres, yearFrom, yearTo, addedDays, explicit (true, false, null: either), unjudged, limit (0: all), order (listed, added_new, added_old, year_new, year_old, artist, title), usedBy."),
    ApiDocs.Call("POST", "/rules", "Playlists", "Make a playlist by rules. unjudged says what happens to a song whose service does not say what a rule asks (no year, no genre): leave it out, or keep it; it is named either way in the sync's report. With recipe (an id of GET /rules/recipes) and lists, the rules are filled in; what else is given changes them.", body = "{\"name\", \"recipe\"?, \"lists\"?: [{\"service\", \"playlist\"}], \"from\": [{\"service\", \"playlist\"}], \"in\"?: \"any\" | \"all\", \"minus\"?: [{\"service\", \"playlist\"}], \"artists\"?: [], \"notArtists\"?: [], \"genres\"?: [], \"yearFrom\"?, \"yearTo\"?, \"addedDays\"?, \"explicit\"?, \"unjudged\"?: \"leave\" | \"keep\", \"limit\"?, \"order\"?}"),
    ApiDocs.Call("GET", "/rules/{rules}", "Playlists", "One playlist by rules."),
    ApiDocs.Call("PATCH", "/rules/{rules}", "Playlists", "Change it: only the fields given (lists are replaced whole).", body = "{\"yearFrom\": 1990, \"yearTo\": 1999}"),
    ApiDocs.Call("DELETE", "/rules/{rules}", "Playlists", "Delete it; refused while a sync or another playlist by rules reads it (usedBy). The playlists made from it stay."),
    ApiDocs.Call("GET", "/rules/{rules}/tracks", "Playlists", "What the rules give now, read from the lists behind them: tracks, unjudged (each song that could not be judged, with what was missing: artist, genre, year, added, explicit) lists (tracks read) and notes (the same in words, and from when a list without dates can answer addedDays). An error when one of the lists cannot be read whole: a sync adds and removes nothing then."),
    ApiDocs.Call("POST", "/rules/preview", "Playlists", "The same for rules not saved: the body of POST /rules, or id and the changes to one that is.", body = "{\"id\"?, \"from\"?: [{\"service\", \"playlist\"}], ...}"),
    ApiDocs.Call("POST", "/rules/merge", "Playlists", "Merge playlists of one service into a new one and keep it up to date, in one call: a playlist by rules made of them (rules) and the sync that fills the new playlist from it (sync), every day unless a timing is given. songs: now (the default) holds what the playlists hold at each run, so songs that left them leave it too; all keeps every song and only grows. says tells it in a sentence. The playlist is made by the first run: POST /syncs/{sync}/run, or wait for its time. For lists that change by themselves (Release Radar, Discover Weekly, daily mixes).", body = "{\"service\", \"playlists\": [\"<id or name>\", \"<id or name>\"], \"name\"?, \"songs\"?: \"now\" | \"all\", \"schedule\"? | \"every\"?, \"at\"?, \"days\"?}"),
    ApiDocs.Call("GET", "/chats", "Playlists", "The user's own Telegram chats used for music. id (the notification channel that holds the bot and the chat), name, bot, listen (the songs written there are taken: the chat is the source of syncs, service \"chat\", playlist its id), commands (/sync and /last answer there), songs (how many), syncs (those that read it), diary (the playlists whose new songs the bot writes there, each with error when the last look failed), lastRead, problem (null, or code and says: what is wrong and what to do)."),
    ApiDocs.Call("POST", "/chats/find", "Playlists", "The chats that wrote to a bot in the last two days, to choose one: id, name, type, topic. The bot is given by its token, or by a Telegram notification channel that has it.", body = "{\"token\"} | {\"channel\"}"),
    ApiDocs.Call("POST", "/chats", "Playlists", "Use a chat for music. The answer says what is wrong with it, if something is (a group whose messages the bot is not given, for one). The bot is the user's own; the token is kept with the notification channels' and never given back.", body = "{\"token\" | \"channel\", \"chat\": \"<id>\", \"topic\"?, \"name\"?}"),
    ApiDocs.Call("GET", "/chats/{chat}", "Playlists", "One of them, by its id or name."),
    ApiDocs.Call("PATCH", "/chats/{chat}", "Playlists", "Change it: only what is given. The diary is replaced whole; a playlist new in it starts from what it holds then, nothing of that is written in the chat.", body = "{\"listen\"?: true, \"commands\"?: false, \"diary\"?: [{\"service\", \"playlist\"}]}"),
    ApiDocs.Call("DELETE", "/chats/{chat}", "Playlists", "Stop using a chat and forget its list of songs; refused while a sync reads it. The messages in Telegram and the playlists stay."),
    ApiDocs.Call("GET", "/chats/{chat}/songs", "Playlists", "The songs taken from it, the first written first: id, title, artist, link, at, and results (how each ended, by sync: ok, missing, unsure). Never who wrote."),
    ApiDocs.Call("DELETE", "/chats/{chat}/songs/{song}", "Playlists", "Take a song off the list; the message and the playlists already filled keep it."),
    ApiDocs.Call("GET", "/schedules", "Syncs", "The saved schedules: id, name, timing (in words), every (minutes), at, days, the syncs that follow each, nextRun. A sync follows one with \"savedSchedule\" (PATCH /syncs/{sync})."),
    ApiDocs.Call("POST", "/schedules", "Syncs", "Save a schedule: a timing that runs by itself (every 60 to 10080 minutes; at HH:MM; days 1 = Monday), with a name.", body = "{\"name\"?, \"every\", \"at\"?, \"days\"?}"),
    ApiDocs.Call("GET", "/schedules/{schedule}", "Syncs", "One saved schedule, by its id or name."),
    ApiDocs.Call("PATCH", "/schedules/{schedule}", "Syncs", "Change a saved schedule: every sync that follows it takes the new timing at once.", body = "{\"name\"?, \"every\"?, \"at\"?, \"days\"?}"),
    ApiDocs.Call("DELETE", "/schedules/{schedule}", "Syncs", "Delete a saved schedule: its syncs keep running at the same times, as their own timing."),
    ApiDocs.Call("POST", "/syncs/bulk", "Syncs", "Change several syncs at once, as the page's Select › Edit: schedule (a saved schedule's id or name) or every (minutes) and at, label (a label or colour; null takes it off), changes (add or mirror; two-way syncs and archives keep their own), ratings (off, own or all: no star ratings copied, those set by hand, or those and the ones iTunes derived from the album; for playlist files towards a server that takes them), keepOrder (the source's order, for targets that can move tracks), renews (the source renews itself, for syncs that mirror removals), the matching rules strictness (loose, normal, strict), explicit (either, explicit, clean), sameAlbum, studioOnly and artistsDiffer, enabled. An option a sync does not offer leaves that sync as it is. Both halves of a two-way pair and all of a multi sync follow.", body = "{\"syncs\": [\"<id>\"], \"schedule\"? | \"every\"?, \"at\"?, \"label\"?, \"changes\"?, \"ratings\"?, \"keepOrder\"?, \"renews\"?, \"strictness\"?, \"explicit\"?, \"sameAlbum\"?, \"studioOnly\"?, \"artistsDiffer\"?, \"enabled\"?}"),
    ApiDocs.Call("GET", "/tofix", "Runs", "To fix: every song the last run of every sync that is on left not found or matched loosely (to check), once per pair of services: key, kind (not_found or to_check), track, suggestion with its score (%), on (the service it is missing on), syncs. Grouped by sync, or by service with by=service; later lists those set aside until their sync runs again. q= only the songs with these words in the title, artist or album; why= suggested, nothing, uncertain or refused; sync= a sync's id; on= a service's id.", listOf("by", "q", "why", "sync", "on")),
    ApiDocs.Call("POST", "/tofix", "Runs", "Fix songs of To fix, for every sync between the same two services, in their playlists at once: action use (the suggestion), ignore (not searched for again), later, back (a song set aside returns), pick (one song, choice: a link, \"Artist - Title\" or its id there). keys: the rows' keys, or \"all\". Answers done, syncs (playlists written), failed (written by their next run), left, tracks (the songs it was about).", body = "{\"action\": \"use\" | \"ignore\" | \"later\" | \"back\" | \"pick\", \"keys\": [\"<key>\"] | \"all\", \"choice\"?}"),
    ApiDocs.Call("GET", "/tools/unplayable/weekly", "Tools", "The weekly look at your playlists: whether it is on, the services it asks, how many notification channels take its news (those with \"News about your playlists\"), the last look (unplayable, swapped by the service, playlists, notRead, later: playlists left for the next look, summary) and the next."),
    ApiDocs.Call("PATCH", "/tools/unplayable/weekly", "Tools", "Turn the weekly look at your playlists on or off. Nothing is ever changed by it: what it finds is in GET /playlist-notices, told to your channels once a day at most.", body = "{\"enabled\": true}"),
    ApiDocs.Call("POST", "/tools/unplayable/weekly/run", "Tools", "Look at every playlist now (a background task, as GET /tasks/{task} follows); what is found is told as after the weekly look."),
)
