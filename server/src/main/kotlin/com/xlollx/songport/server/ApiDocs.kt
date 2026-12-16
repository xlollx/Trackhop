package com.xlollx.songport.server

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * GET /api/v1/openapi.json: every call of the API, as an OpenAPI 3 description, for the tools that
 * read one (Home Assistant's RESTful integrations, n8n, Postman, a generated client). Written by hand
 * from [CALLS], one line per call, so a new call is one more line here; the guide lists the same.
 */
internal object ApiDocs {
    /** [deprecated]: an old name kept for the clients written for it, marked so in openapi.json and the guide; it goes in a later release. */
    class Call(val method: String, val path: String, val tag: String, val summary: String, val query: List<String> = emptyList(), val body: String? = null, val deprecated: Boolean = false)

    /** Every call: these, and the next release's (Features.v2, DiscoverV2.kt). */
    val CALLS: List<Call> get() = BASE_CALLS.filterNot { Features.hidesDoc(it.path) } + V2_CALLS + PARITY_CALLS.filterNot { Features.hidesDoc(it.path) } + BLOCKLIST_CALLS + UPDATER_CALLS

    private val BASE_CALLS = listOf(
        Call("GET", "/status", "General", "Version, how many syncs, which are running, the last run."),
        Call("GET", "/metrics", "General", "The syncs as Prometheus metrics (text)."),
        Call("GET", "/stats", "General", "Your numbers: tracks moved, time saved, busiest route, top artists."),
        Call("GET", "/statistics", "General", "Tools › Statistics' numbers, from the run history this server keeps (up to a year): each day's runs (each week's beyond 92 days) that ended well, failed or were skipped (nothing to do), the tracks added and removed, and notFound of sourceTracks (notFoundRate) as of that day's end, from each sync's latest run that read its source; each sync's numbers, the syncs that fail most (failing), the last backup (backup) and how much is kept (kept). The numbers of a run are those of /metrics. days=30 (1 to 366), sync=<id>.", listOf("days", "sync")),
        Call("GET", "/statistics/runs", "General", "The run history itself, newest first: one line per run (skipped runs of a sync in a row on one day share a line, runs) with id, sync, name, started, ended, ok, added, removed, notFound, toReview, sourceTracks, skipped, error, network. sync=<id>, since=7d (or a date, or epoch ms), limit=100 (up to 1000), offset.", listOf("sync", "since", "limit", "offset")),
        Call("GET", "/tasks", "General", "The background tasks (backups, duplicates, lyrics), running or ended in the last hour."),
        Call("GET", "/tasks/{task}", "General", "One background task: its progress, whether it is done, its error."),
        Call("GET", "/log", "General", "The server's last log lines (admin only).", listOf("lines")),
        Call("GET", "/diagnostics", "General", "A report for asking for help (admin only): version, system, services, syncs, the last runs and the log since a time (since=24h; 90m, 7d, 2w), without tokens, cookies, e-mails, your servers' addresses or your user name in paths; names of syncs, playlists and tracks only with names=true. With the last error and its signature.", listOf("since", "names")),
        Call("POST", "/report", "General", "A GitHub issue made ready, never sent (admin only): title, body with the diagnostics and the error's signature, newIssueUrl prefilled. GitHub is searched for the signature first: suggestion is new, comment (an open issue has it: comment and commentUrl), update (fixed in a newer version, latest) or comment_closed (closed, but it still happens here).", body = "{\"since\"?: \"24h\", \"names\"?: false, \"title\"?, \"description\"?}"),
        Call("POST", "/device-logs", "General", "The Trackhop app sends its own log here (Log › Send to my server, or after a failed sync when that is on): the technical report, already cleaned of tokens, e-mails and addresses, kept per device for the days chosen on Tools › Device logs (14 by default), the last 20 of each device. At most 1 MB (413 beyond).", body = "{\"device\": \"a1b2c3d4\", \"name\"?, \"trigger\"?: \"manual\" | \"failed-sync\", \"log\": \"…\"}"),
        Call("GET", "/device-logs", "General", "The devices that sent logs: id, name, last time (epoch ms), how many logs, bytes; and how many days they are kept."),
        Call("GET", "/device-logs/{device}", "General", "One device's logs (time, trigger, size); at=<time> gives that log as text.", listOf("at")),
        Call("DELETE", "/device-logs/{device}", "General", "Delete a device's logs, or one of them with at=<time>.", listOf("at")),
        Call("GET", "/syncs", "Syncs", "Every sync with its source, target, timing, label, tags and last result; tag=genre:metal (a key alone, or several split by commas), label= and favorite=true narrow the list.", listOf("tag", "label", "favorite")),
        Call("POST", "/syncs", "Syncs", "Make a sync; twoWay=true also makes the reverse sync (marked ↔) between two existing playlists of yours, twoWayRemovals=true lets removals travel too. An id of your own (letters, digits, - and _) makes the call safe to repeat: a sync with that id already there is answered as it is.", body = "{\"source\": {\"service\", \"playlist\" | \"link\"}, \"target\": {\"service\", \"playlist\"?}, \"id\"?, \"name\"?, \"schedule\"? | \"every\"?, \"at\"?, \"days\"?, \"changes\"? (add, mirror, archive), \"follows\"?, \"copyCover\"?, \"copyRatings\"?, \"copyComputedRatings\"?, \"policy\"?: {\"strictness\"?, \"explicit\"?, \"explicitOnly\"?, \"sameAlbum\"?, \"studioOnly\"?}, \"keepOrder\"?, \"color\"?, \"label\"?, \"tags\"?: {key: value}, \"favorite\"?, \"twoWay\"?, \"twoWayRemovals\"?}"),
        Call("POST", "/syncs/run-all", "Syncs", "Start every sync that is turned on."),
        Call("POST", "/syncs/run", "Syncs", "Start a group of syncs: those with a tag (tag=genre:metal), wearing a label (label=) or starred (favorite=true), turned on.", listOf("tag", "label", "favorite")),
        Call("GET", "/syncs/crowded", "Syncs", "Whether many syncs reach one service at about the same time (it can turn some away): the service, the time, the syncs, whether the page's card was dismissed and whether they can be spread."),
        Call("POST", "/syncs/spread", "Syncs", "New times for the crowded syncs, each a little after the one before (days and frequency stay): only shown, saved with apply=true.", listOf("apply"), body = "{\"apply\"?: true}"),
        Call("GET", "/tags", "Syncs", "The tag keys the syncs use, each with its values."),
        Call("GET", "/labels", "Syncs", "The labels: the ready colours and your own, each with its name and how many syncs wear it."),
        Call("POST", "/labels", "Syncs", "Name a ready colour, or save a colour of your own as a label.", body = "{\"color\": \"teal\" | \"#RRGGBB\", \"name\"}"),
        Call("PATCH", "/labels/{label}", "Syncs", "Rename a label or give it another colour: its syncs follow.", body = "{\"name\"?, \"color\"?: \"#RRGGBB\"}"),
        Call("DELETE", "/labels/{label}", "Syncs", "Delete a label: its syncs keep their colour, without the name."),
        Call("GET", "/syncs/{sync}", "Syncs", "One sync and its last runs. fresh says whether its source is as it was at the last run (current, changed, unknown; null until checked): fresh=check looks it up now.", listOf("fresh")),
        Call("PATCH", "/syncs/{sync}", "Syncs", "Change a sync: any of name, enabled, schedule, every, at, days, changes, follows, copyCover (the source's cover goes to the target, default true), copyRatings (copy the source's star ratings to the target), copyComputedRatings (with copyRatings: a song nobody rated takes the stars iTunes derived from its album), savedSchedule (a saved schedule's id or name, which it then follows; null: its own timing again), policy (matching: {strictness: lenient|normal|strict, explicit: clean|either|explicit, explicitOnly (only that version, never the other), sameAlbum, studioOnly}), keepOrder (the destination keeps the source's order), color, label, tags, favorite; twoWay makes the reverse sync (true) or deletes it (false), twoWayRemovals lets a pair's removals travel too (a track removed on one side is removed on the other). The reverse sync follows this one's timing, colour, label, tags and star.", body = "{\"name\"?, \"enabled\"?, \"schedule\"?, \"every\"?, \"at\"?, \"days\"?, \"changes\"?, \"follows\"?, \"copyCover\"?, \"copyRatings\"?, \"color\"?, \"label\"?, \"tags\"?: {key: value}, \"favorite\"?, \"twoWay\"?, \"twoWayRemovals\"?}"),
        Call("DELETE", "/syncs/{sync}", "Syncs", "Delete a sync (the playlists stay as they are); the other half of a two-way pair goes with it."),
        Call("POST", "/syncs/{sync}/run", "Syncs", "Start a sync now; anyway=true after a run held back by the target's size check; retryNotFound=true first forgets that its last run's not-found tracks were searched, so they are searched again (after the server's library was rescanned). confirmRemovals lets this one run make the removals a run holds back (heldRemovals in its result): true for what the preview shows now, or the preview's toRemove ids to remove nothing else. Scheduled runs never make them.", listOf("anyway", "retryNotFound"), body = "{\"confirmRemovals\"?: true | [track ids], \"retryNotFound\"?: true}"),
        Call("POST", "/syncs/{sync}/stop", "Syncs", "Stop a running sync."),
        Call("POST", "/syncs/{sync}/pause", "Syncs", "Pause a running sync."),
        Call("POST", "/syncs/{sync}/resume", "Syncs", "Resume a paused sync."),
        Call("POST", "/syncs/{sync}/enable", "Syncs", "Turn a sync's schedule on (both halves of a two-way pair)."),
        Call("POST", "/syncs/{sync}/disable", "Syncs", "Turn a sync's schedule off (both halves of a two-way pair)."),
        Call("POST", "/syncs/{sync}/move", "Syncs", "Move a sync in the list: a position from 1, or up, down, top, bottom.", body = "{\"to\": 3 | \"up\" | \"down\" | \"top\" | \"bottom\"}"),
        Call("GET", "/syncs/{sync}/preview", "Syncs", "What a run would do now, without changing anything."),
        Call("GET", "/syncs/{sync}/decisions", "Syncs", "The review's choices between the sync's two services (ignored, matched by hand, kept), each with when it was made (epoch ms)."),
        Call("POST", "/syncs/{sync}/decisions", "Syncs", "Bring in review choices made elsewhere (the app's): for each track the newest choice wins and is done here as the review would; answers every choice, as GET does. A time ahead of the server's clock counts as now.", body = "{\"decisions\": [{\"source\": \"<source track id>\", \"kind\": \"ignore\" | \"match\" | \"keep\", \"track\"?: \"<target track id>\", \"at\": 1731234567890}]}"),
        Call("GET", "/multi", "Multi syncs", "The multi syncs (one source playlist kept on several targets): each with its source, its targets (syncId, service, playlist, way: exact, keep or two_way, count after the last run), timing, whether it runs (and each target's phase: waiting, now, done, failed) and its last run added up (the targets' playlists only)."),
        Call("POST", "/multi", "Multi syncs", "Make a multi sync, as the app's \"Several targets\": a target without playlist gets a new one named after the multi sync; way is exact (an exact copy of the source), keep (keeps what you add there, the default) or two_way (its changes reach the source and the others). An id of your own (16 characters, 0-9 a-f: a phone's hand-over sends its own) makes the call safe to repeat. run=true starts the first sync.", body = "{\"source\": {\"service\", \"playlist\"}, \"targets\": [{\"service\", \"playlist\"?, \"way\"?}], \"name\"?, \"id\"?, \"every\"?, \"at\"?, \"days\"?, \"enabled\"?, \"run\"?}"),
        Call("GET", "/multi/{multi}", "Multi syncs", "One multi sync, as in the list."),
        Call("DELETE", "/multi/{multi}", "Multi syncs", "Delete a multi sync and its syncs (every playlist stays as it is)."),
        Call("POST", "/multi/{multi}/run", "Multi syncs", "Sync now: its syncs one after the other in the group's order (every two-way playlist's changes first, then every target), as one run."),
        Call("POST", "/multi/{multi}/targets", "Multi syncs", "Add a target: a playlist of yours, or a new one named after the multi sync without playlist.", body = "{\"service\", \"playlist\"?, \"way\"?}"),
        Call("PATCH", "/multi/{multi}/targets/{target}", "Multi syncs", "Change how a target follows (its syncId as {target}), or make it the source (the old source stays as a two-way target).", body = "{\"way\": \"exact\" | \"keep\" | \"two_way\"} | {\"source\": true}"),
        Call("DELETE", "/multi/{multi}/targets/{target}", "Multi syncs", "Remove a target (its syncId as {target}); its playlist stays as it is."),
        Call("GET", "/syncs/{sync}/runs", "Runs", "A sync's runs, newest first.", listOf("limit", "offset")),
        Call("GET", "/runs", "Runs", "Every run, newest first; sync= for one sync's.", listOf("sync", "limit", "offset")),
        Call("GET", "/runs/{run}", "Runs", "One run with its tracks (added, removed, not found, to check) and its notes."),
        Call("GET", "/runs/{run}/review", "Runs", "A run's review: not found, to check, removed. Among the not found, rejectedTracks are the songs the target found and refused when they were added, each with the service's answer (reason); rejectedBy names that service."),
        Call("POST", "/runs/{run}/review", "Runs", "Review a run: ignore, keep, discard, pick, replace or restore.", body = "{\"action\", \"tracks\": [source ids] | \"all\", \"choice\"?: track}"),
        Call("GET", "/services", "Services", "The services added, and whether each is connected and unofficial (web). q= finds them by name or account, kind= all, official, web or connected (the Services page's chips).", listOf("q", "kind")),
        Call("GET", "/catalog", "Services", "Every service this server can add, as in \"Which service?\": its category (streaming, server, games, radio, podcasts, listening, regional, files), other names, and each way in with the value POST /connectors/add takes. q searches every name, category narrows.", listOf("q", "category")),
        Call("GET", "/services/{service}", "Services", "One service: connected, account, and what it can do. YouTube (official API) adds quota: the day's units and searches this Trackhop used, of unitsDaily and searchesDaily."),
        Call("GET", "/services/{service}/channels", "Services", "YouTube Music (web): the profiles the account can act as (its own channel, brand accounts), with playlists and likedSongs for each (library=false skips those reads), current and suggested (the profile the music seems to be on when the current one is empty).", listOf("library")),
        Call("POST", "/services/{service}/channels", "Services", "YouTube Music (web): read and write as this profile from now on.", body = "{\"id\": \"<profile id>\" | \"\"}"),
        Call("GET", "/syncs/{sync}/why", "Syncs", "Why a track was not matched: the closest candidates on the target with their score, the threshold and the parts of the score.", listOf("track", "q")),
        Call("GET", "/plex/{account}/search", "Plex", "Songs of the Plex library by title, to pick one for the calls below.", listOf("q")),
        Call("GET", "/plex/{account}/sounds-like", "Plex", "Songs that sound like one (Plex's sonic analysis, Plex Pass).", listOf("track", "limit")),
        Call("GET", "/plex/{account}/sonic-adventure", "Plex", "A journey from one song to another through songs that sound alike.", listOf("from", "to")),
        Call("GET", "/plex/{account}/home-users", "Plex", "The users the Plex server is shared with (Plex Home), for a copy."),
        Call("POST", "/plex/{account}/playlists/{playlist}/copy", "Plex", "Copy a playlist into a user's library on the same server.", body = "{\"user\"}"),
        Call("GET", "/radio/stations", "Services", "Radio stations by name (the radio directory), to add one as a service: name, stream, homepage, country.", listOf("q")),
        Call("POST", "/services/radio", "Services", "A radio station as a service of its own (one per station; the same stream again is the same one). A sync from it: POST /syncs with \"source\": {\"service\": \"radio@2\"} and \"radio\": {\"days\", \"start\", \"end\"}.", body = "{\"station\": \"Radio 105\", \"stream\": \"https://…\", \"homepage\"?, \"name\"?, \"color\"?}"),
        Call("POST", "/services/shazam", "Services", "Shazam as a service (one): a sync from it (\"source\": {\"service\": \"shazam\"}) brings every song you Shazam, from My Shazam Tracks on Spotify."),
        Call("DELETE", "/services/{service}", "Services", "Takes a radio station or Shazam away; refused (409) while a sync comes through it."),
        Call("PUT", "/services/{service}/address", "Services", "A personal server's second address (away from home): tried when the first does not answer.", body = "{\"away\": \"https://…\" | null}"),
        Call("PUT", "/services/{service}/headers", "Services", "A personal server's extra HTTP headers, for a server behind an authenticating proxy (Cloudflare Access, Pangolin, Authelia…): sent with every request to it, kept with its sign-in. The answer lists their names (extraHeaders), never their values.", body = "{\"headers\": \"Name: value\\nName: value\" | null}"),
        Call("GET", "/services/{service}/search", "Services", "Look for a track: q is \"Artist - Title\" or a link.", listOf("q", "limit")),
        Call("POST", "/services/{service}/reconnect", "Services", "Reconnect: the account's session renewed now (renewed: true); when it cannot be, the account is signed out (signedOut: true) and signIn is the page to sign in again; neither: the service could not be reached, nothing changed. message says it in words."),
        Call("GET", "/services/{service}/profile", "Services", "Deezer (web) on a Family account: its profiles, the one the account acts as marked."),
        Call("PUT", "/services/{service}/profile", "Services", "Deezer (web) on a Family account: act as another profile, checked with Deezer.", body = "{\"profile\": \"id or name\"}"),
        Call("GET", "/services/{service}/playlists", "Playlists", "A service's playlists and library entries."),
        Call("POST", "/services/{service}/playlists", "Playlists", "Make a playlist.", body = "{\"name\", \"description\"?}"),
        Call("PATCH", "/services/{service}/playlists/{playlist}", "Playlists", "Rename a playlist.", body = "{\"name\"}"),
        Call("DELETE", "/services/{service}/playlists/{playlist}", "Playlists", "Delete a playlist."),
        Call("GET", "/services/{service}/playlists/{playlist}/tracks", "Playlists", "A playlist's tracks."),
        Call("POST", "/services/{service}/playlists/{playlist}/tracks", "Playlists", "Add tracks (by title and artist, link or id).", body = "{\"tracks\": [\"Artist - Title\" | link | {\"title\", \"artist\"} | {\"id\"}], \"allowDuplicates\"?}"),
        Call("DELETE", "/services/{service}/playlists/{playlist}/tracks", "Playlists", "Remove tracks.", body = "{\"tracks\": […]}"),
        Call("POST", "/services/{service}/playlists/{playlist}/tracks/remove", "Playlists", "Remove tracks (for tools that cannot send a body with DELETE).", body = "{\"tracks\": […]}"),
        Call("GET", "/services/{service}/playlists/{playlist}/duplicates", "Playlists", "The tracks a playlist holds more than once."),
        Call("POST", "/services/{service}/playlists/{playlist}/duplicates/remove", "Playlists", "Remove the extra copies (a background task)."),
        Call("GET", "/services/{service}/playlists/{playlist}/export", "Playlists", "A playlist as a file: csv, m3u, xspf, jspf, wpl, zpl, txt or json for Soundiiz (opml for followed podcasts).", listOf("format")),
        Call("GET", "/tools/mbtags", "Services", "The songs on a Navidrome, Jellyfin, Emby or Plex server without MusicBrainz tags (read only; it can take a while on a large library). service= its id, not needed when only one is connected.", listOf("service")),
        Call("GET", "/wanted", "Services", "Missing on my server: the tracks of your streaming playlists that your own server (Navidrome and other Subsonic servers, Jellyfin, Emby, Plex, Lyrion, Mopidy) does not have, each once, from your syncs' last runs to it: artist, title, album, durationMs, ISRC, musicBrainzId (the recording, when your syncs' MusicBrainz lookups found it), the syncs that miss it, firstSeen, got. format=json (default), csv, simple (artist,title,album,length: the length in seconds, one row per track), m3u, text, or lidarr (Lidarr's Custom List: [{\"MusicBrainzId\": artist MBID}], the artists known by the tracks' ISRCs, else found on MusicBrainz by their exact name; the X-Artists-Left-Out header counts those left out); group=album groups the JSON by album; all=true lists the ticked ones too; sync= (id or name), service= (a source or target service) and since= (24h, 7d, 2026-11-01 or epoch ms) narrow it. scope=all lists instead the tracks not found by every sync, on any service (no ticks), and on= (a target service, e.g. spotify) keeps those missing there. Besides the token, key= (shown on the page, Tools › Missing on my server) opens this call alone, for Lidarr, without scope=all.", listOf("format", "group", "all", "sync", "service", "since", "scope", "on", "key")),
        Call("POST", "/wanted/file-playlist", "Services", "Save the list GET /wanted gives (same scope, on, sync, service, since) as a new File playlist, to sync on to any service. A name already taken gets \" (2)\". Answers the playlist and how many tracks it holds.", body = "{\"name\", \"scope\"?: \"all\", \"on\"?, \"sync\"?, \"service\"?, \"since\"?}"),
        Call("GET", "/releases", "Services", "New releases: the albums, EPs and singles the artists of a playlist released in the last days (Deezer and MusicBrainz, no account; each artist cached a day, a first search takes about a second per artist). service= and playlist= (or playlist=<service>:<id>), days= 1 to 365 (default 30), upcoming=true adds what is announced, artists= how many of the playlist's most frequent artists (default 50, up to 100), tracks=true adds the releases' tracks. The answer's source is the source of a weekly \"New releases\" sync: POST /syncs with it, \"schedule\": \"weekly\" and \"changes\": \"archive\".", listOf("service", "playlist", "days", "upcoming", "artists", "tracks")),
        Call("GET", "/concerts", "Services", "Concerts of a playlist's artists: the upcoming dates (date, time, city, venue, country, url, source) of the artists the playlist holds most, in one country, from Ticketmaster (the server's own key, Settings, or TICKETMASTER_API_KEY; none = MusicBrainz only) and MusicBrainz events; a date both know comes once. Artists with no date get search links (ticket sites of the country, the official site). Asked only on this call, answers cached a day per artist and country; quotaReached says Ticketmaster's day is over. service= (id), playlist= (id or exact name), country= (two letters; default the last used on the page, or the server's language's). Show the attribution with the dates. artists= (names separated by commas) looks up only those, all of them (the playlist's spelling where it has them; others added by name).", listOf("service", "playlist", "country", "artists")),
        Call("GET", "/setlists", "Services", "Setlists of a playlist's artists: the latest setlist.fm setlists (up to 5 each, concerts with songs) of the artists the playlist holds most: id, date, venue, city, country, tour, url (the setlist's page on setlist.fm, to link to), songs (title, coverOf, tape, encore) and tracks (what a playlist gets: the songs played, tapes left out, as \"Artist - Title\", ready for POST /api/v1/playlists or add_tracks). Needs a setlist.fm key (the server's own, Settings, or SETLISTFM_API_KEY): key=false without one. Asked only on this call, answers cached a week per artist; 2 calls a second and 1440 a day per key, quotaReached says the day's calls are gone. service= (id), playlist= (id or exact name); or link= a setlist.fm link, for that concert alone (setlist and tracks). Show the attribution (setlist.fm, with its link) with the setlists: their API terms ask for it. artists= (names separated by commas) looks up only those, all of them (the playlist's spelling where it has them; others added by name).", listOf("service", "playlist", "link", "artists")),
        Call("GET", "/records", "Services", "Records and merch of a playlist's artists: for each artist their CDs, vinyl and cassettes on Discogs (title, year, formats, url; with the server's Discogs token, forSale, lowestPrice, currency and sellUrl for the first ones), the official pages MusicBrainz links them to (official site, shop, Bandcamp, download stores, social), shopRecords and merch: the items on sale in the artist's own shops (their Shopify shop's and Bandcamp's public product lists; title, type, format (Vinyl, CD, Cassette; null for merch), source \"Official shop\" or \"Bandcamp\", image, price, currency or null when the shop does not say, url; robots.txt honoured, kept a day): the records (vinyl, CD, cassette) in shopRecords, the other goods in merch, at most 12 of each; and searches on shops (Bandcamp, Discogs, eBay, the web). Plain links, no affiliate tags. Discogs answers are kept six hours, MusicBrainz's links a week; records is null for an artist Discogs could not be asked about (slowedDown: Discogs' per-minute limit) or with kind=merch (shopRecords too), merch is null with kind=records. service= (id), playlist= (id or exact name), currency= (USD, EUR, GBP, JPY...; default the server's language's), kind= all (default), records (Discogs and the shops' records) or merch (the shops' other goods, no Discogs). Show the attribution with the records. artists= (names separated by commas) looks up only those, all of them (the playlist's spelling where it has them; others added by name).", listOf("service", "playlist", "currency", "kind", "artists")),
        Call("POST", "/wanted/import", "Services", "The Trackhop app sends its own missing list here (Missing on my server › Send to my Trackhop server): the entries join this server's list, once each (same ISRC, or the same artist and title), tagged with the origin \"app\", and the folder chosen on the page is rewritten. Each send replaces the app's previous one. Answers kept (the entries held of this sender) and folder (whether a folder is chosen here to write them to). At most 5000 tracks and 2 MB; more is refused (413).", body = "{\"tracks\": [{\"title\", \"artists\": [], \"album\"?, \"durationMs\"?, \"isrc\"?}]}"),
        Call("POST", "/wanted/got", "Services", "Tick entries of Missing on my server as got (hidden from then on), or got=false to put them back.", body = "{\"ids\": [entry ids], \"got\"?: true}"),
        Call("POST", "/wanted/lidarr/send", "Services", "Preview: send to Lidarr (your own, set up with lidarrUrl and lidarrApiKey in PATCH /settings; off until then): each song of the list GET /wanted gives (sync= by id or name) is looked up on MusicBrainz and Lidarr is told to look for the single or album that holds it, nothing else. An artist Lidarr does not have is added with none of its albums; an artist it has is left as it is; only that album is monitored and searched, once (a song already sent is not sent again). dryRun=true lists what would be sent and changes nothing (Lidarr is not called, so it works before Lidarr is set up); research=true searches again the albums Lidarr already has monitored and the songs sent before. Songs only found in Spotify playlists are left out (counts.leftOut, and a note says how many). Answers the counts, one entry per song (status planned, monitored, already, unavailable, unmatched, deferred or failed, with the album chosen), the artists added, the errors and some notes. A call asks MusicBrainz for about 45 s at most and waits for Lidarr to set up a new artist: what is left undone says so (deferred), and the same call again goes on. Songs that become missing later can also be sent after each sync (lidarrAutoSend). 409 when Lidarr is not set up.", body = "{\"dryRun\"?: true, \"research\"?: true, \"sync\"?: \"name or id\"}"),
        Call("POST", "/wanted/lidarr/test", "Services", "Preview: test the connection to Lidarr: the saved address and API key, or \"url\" and \"apiKey\" given here without saving them (a saved key is only ever sent to the address it was saved with, so another address needs its own apiKey). Answers ok with Lidarr's version, the quality profile, the metadata profile (and metadataAllowsSingles: whether it includes Singles and EPs) and the root folder a new artist would get, or ok false with what is wrong (wrong key, not reachable, not Lidarr). 400 for an address that is not http:// or https://, 409 when nothing is set up.", body = "{\"url\"?, \"apiKey\"?}"),
        Call("GET", "/convert", "Services", "A track on another service: track is \"Artist - Title\" or a link, to the service's id.", listOf("track", "to")),
        Call("POST", "/convert", "Services", "Several tracks on another service.", body = "{\"tracks\": […], \"to\"}"),
        Call("GET", "/matches/export", "Services", "The saved matches as a CSV file, written row by row (a list of twenty thousand is no problem). Columns: kind, source_service, source_id, source_title, source_artist, target_service, target_id, target_title, target_artist, decided_at. kind= all (default), chosen, automatic, not_found or ignored; to= a target service (its id, e.g. tidal) and q= words of a song or artist narrow it as the Saved matches page's filters do. The songs' names are those the runs and your choices kept; a song with no name keeps its id.", listOf("kind", "to", "q")),
        Call("DELETE", "/matches", "Services", "Forget every saved match to one service (to= its id, e.g. subsonic; every account and kind of target of that service): after its library is scanned anew or imported again they point to songs it no longer has. The next syncs search those songs again; the songs not found there are searched again too, the ones ignored there stay ignored. Answers how many matches went. Tools › Saved matches does the same, with To: chosen.", listOf("to")),
        Call("GET", "/files", "Files", "The File playlists."),
        Call("GET", "/files/{file}", "Files", "A File playlist, in a format: csv, m3u, xspf, jspf, wpl, zpl, txt, json (Soundiiz) or opml.", listOf("format")),
        Call("PUT", "/files/{file}", "Files", "Bring in a playlist file (CSV, M3U, PLS, XSPF, JSPF, WPL/ZPL, iTunes XML, rekordbox XML, JSON, text) as the body, of any size: it is read a piece at a time. From an Apple Music/iTunes library or a rekordbox collection each of your playlists becomes a file; ?playlists=A,B picks them by name, ?whole=true adds the whole library as one file. The answer lists the files made, and leftOut what of a library was not taken, by why (internet radio, songs only in the cloud, podcasts, videos). From a library, filters make one playlist of the songs that pass (#92), given alone they add only that one: genre=A,B (any), year=1990-1999, rating=4 (stars at least; songs nobody rated count with the stars of their album), mostPlayed=100, playedAtLeast=10, addedMonths=12, artist= (the artist or composer contains), bpm=120-130; all of them must hold. name= names the playlist; preview=true adds nothing and answers matches, name and examples.", listOf("playlists", "whole", "genre", "year", "rating", "mostPlayed", "playedAtLeast", "addedMonths", "artist", "bpm", "name", "preview")),
        Call("POST", "/files/{file}", "Files", "The same as PUT, for tools that only POST."),
        Call("DELETE", "/files/{file}", "Files", "Delete a File playlist."),
        Call("POST", "/files/zip", "Files", "Several File playlists in one .zip, in a format.", body = "{\"files\"?: [names], \"format\"?}"),
        Call("GET", "/files/settings", "Files", "How names in imported files are read: the layout and your own patterns."),
        Call("PUT", "/files/settings", "Files", "Set the layout (AUTO, ARTIST_TITLE, ARTIST_ALBUM_TITLE, CUSTOM) and the patterns. A pattern reads {artist}, {album}, {title} (needed), {albumartist}, {composer}, {genre} and {year}; any other {name} is matched and left out.", body = "{\"layout\"?, \"patterns\"?: [lines]}"),
        Call("POST", "/files/try", "Files", "Try patterns on a line from a file, without saving them. The answer: matched, artist, album, title, and composer, genre, year when the pattern reads them.", body = "{\"sample\", \"patterns\"?: [lines]}"),
        Call("GET", "/backup", "Backups", "The full backup: running, last run, schedule."),
        Call("POST", "/backup", "Backups", "Back up every playlist now (a background task)."),
        Call("POST", "/reset", "Backups", "Start from scratch: deletes everything in Trackhop's data folder (syncs, settings, sign-ins, files, log) and stops Trackhop. Only from the same computer (127.0.0.1, not through a proxy), on a Trackhop for one person. Save GET /config first.", body = "{\"confirm\": \"RESET\"}"),
        Call("GET", "/config", "Backups", "The whole set-up as a .trackhop file; history=true with the runs.", listOf("history")),
        Call("POST", "/config", "Backups", "Bring a .trackhop file back in (the body); dryRun=true only says what it holds. Scheduled syncs written by another device arrive turned off (\"paused\" counts them), so they do not run on both.", listOf("dryRun")),
        Call("POST", "/config/encrypted", "Backups", "The whole set-up with its sign-ins (tokens, client secrets, pasted web cookies) as an encrypted .trackhop file, locked with the password (at least 10 characters; lost, nobody can open the file). Brought back in with POST /config and the password in the X-Backup-Password header (or its Base64 in X-Backup-Password-Base64, for characters outside ASCII); replacesDevice=true keeps its scheduled syncs on, replaceSignIns=true replaces the sign-ins already here.", body = "{\"password\", \"history\"?}"),
        Call("GET", "/settings", "Settings", "The settings the page offers. Send to Lidarr's lidarrUrl, quality profile, metadata profile, root folder and automatic send are there too, and lidarrApiKeySet (whether its API key is saved: the key itself is never shown)."),
        Call("PATCH", "/settings", "Settings", "Change settings: theme, backupSchedule, backupFolder, wantedFolder, wantedFolderFormats, wantedFolderPerSync, gamesFolder (where osu! and Beat Saber write their playlists), updatesCheck, isrcLookup (every sync looks up missing ISRCs, albums and lengths in Deezer's catalogue, and MusicBrainz ids; on by default). Send to Lidarr (Missing on my server): lidarrUrl (http:// or https://, no user name or password in it), lidarrApiKey (write only; an empty value removes it, and changing lidarrUrl without a new key removes the saved one: it is only sent to the address it was saved with), lidarrQualityProfile, lidarrMetadataProfile and lidarrRootFolder (a name or path of Lidarr; empty: Lidarr's first), lidarrAutoSend (after each sync that adds new missing songs, send those; needs the address and the key; off by default).", body = "{\"theme\"?, \"backupSchedule\"?, \"backupFolder\"?, \"wantedFolder\"?, \"wantedFolderFormats\"?, \"wantedFolderPerSync\"?, \"gamesFolder\"?, \"updatesCheck\"?, \"isrcLookup\"?, \"lidarrUrl\"?, \"lidarrApiKey\"?, \"lidarrQualityProfile\"?, \"lidarrMetadataProfile\"?, \"lidarrRootFolder\"?, \"lidarrAutoSend\"?}"),
        Call("GET", "/webhook", "Notifications", "The webhook: address, whether a secret is set, its events."),
        Call("PUT", "/webhook", "Notifications", "Set the webhook.", body = "{\"url\", \"secret\"?, \"events\"?: [sync.started, sync.finished, sync.failed, backup.finished, wanted.added, multi.finished]}"),
        Call("DELETE", "/webhook", "Notifications", "Turn the webhook off."),
        Call("GET", "/notifications", "Notifications", "The notification channels, their tokens masked."),
        Call("GET", "/notifications/kinds", "Notifications", "The kinds of channel, their settings and the events."),
        Call("POST", "/notifications", "Notifications", "Add a channel.", body = "{\"kind\", \"name\"?, \"enabled\"?, \"events\"?, \"settings\": {…}}"),
        Call("PATCH", "/notifications/{channel}", "Notifications", "Change a channel (a secret left out keeps its value).", body = "{\"name\"?, \"enabled\"?, \"events\"?, \"settings\"?}"),
        Call("DELETE", "/notifications/{channel}", "Notifications", "Remove a channel."),
        Call("POST", "/notifications/{channel}/test", "Notifications", "Send a test message."),
        Call("GET", "/notifications/history", "Notifications", "What was sent to the channels, newest first: each entry's title, text, channels (with why one failed), read or not, and the page it leads to (url)."),
        Call("POST", "/notifications/history/read", "Notifications", "Mark one entry as read, or all of them.", body = "{\"id\"?}"),
        Call("DELETE", "/notifications/history", "Notifications", "Clear the history."),
        Call("POST", "/locks", "Locks", "Reserve a playlist before writing to it, for ttl seconds (default 600, from 30 to 3600; renew it while you write): 200 with the reservation's id and until (epoch ms), 409 with who holds it and until when. This server's syncs skip a playlist reserved by someone else, and a playlist one of them writes to is refused. target is the service and the playlist's id: \"spotify|37i9dQZF1DX…\" (the service, not the account: spotify, youtube, deezer, tidal…).", body = "{\"target\": \"service|playlist\", \"holder\": \"Pixel 8\", \"ttl\"?: 600}"),
        Call("PUT", "/locks/{lock}", "Locks", "Renew a reservation for ttl seconds from now; 404 once it ended (given back or expired): reserve it again.", body = "{\"ttl\"?: 600}"),
        Call("DELETE", "/locks/{lock}", "Locks", "Give a reservation back."),
        Call("GET", "/groups", "Shared playlists", "The mailboxes of shared playlists kept here: id, name, items, bytes, cursor, created, lastWrite."),
        Call("POST", "/groups", "Shared playlists", "Make a shared playlist's mailbox (the app does it): answers the group's key (thg_…), shown once, only its hash kept. The key opens GET and POST /groups/{group}/items of that group and nothing else on this server.", body = "{\"group\": \"<16 hex>\", \"creator\": \"<the creator's public key>\", \"name\"?}"),
        Call("GET", "/groups/{group}", "Shared playlists", "One mailbox: its name, items, bytes, cursor, created, lastWrite."),
        Call("DELETE", "/groups/{group}", "Shared playlists", "Delete a mailbox and everything in it: its key stops working."),
        Call("POST", "/groups/{group}/key", "Shared playlists", "A new key for the group (answered once): the old one stops working at once."),
        Call("GET", "/groups/{group}/items", "Shared playlists", "The group's signed items stored after since (a cursor; 0 for all), oldest first, about 2 MB at most: {cursor, more, cards, rosters, events}. With the group's key or the API token.", listOf("since")),
        Call("POST", "/groups/{group}/items", "Shared playlists", "Store a member's signed items (the ones the mailbox lacks; each once): answers added and cursor. With the group's key or the API token.", body = "{\"cards\"?: […], \"rosters\"?: […], \"events\"?: […]}"),
        Call("GET", "/lyrics", "Lyrics", "Lyrics for the music folder (Docker, admin): state and last run."),
        Call("POST", "/lyrics", "Lyrics", "Look for lyrics now: folder, synced=true, retry=true.", listOf("folder", "synced", "retry")),
    )

    fun openApi(version: String, baseUrl: String): JsonObject = buildJsonObject {
        put("openapi", "3.0.3")
        putJsonObject("info") {
            put("title", "Trackhop API")
            put("version", version)
            put("description", "Trackhop's JSON API. Make a token on Trackhop's page, Tools › API, and send it as Authorization: Bearer <token>. Guide: https://trackhop.org/guide/docker#api")
        }
        putJsonArray("servers") { add(buildJsonObject { put("url", "${baseUrl.trimEnd('/')}/api/v1") }) }
        putJsonObject("components") {
            putJsonObject("securitySchemes") { putJsonObject("token") { put("type", "http"); put("scheme", "bearer") } }
        }
        putJsonArray("security") { add(buildJsonObject { putJsonArray("token") {} }) }
        putJsonObject("paths") {
            CALLS.groupBy { it.path }.forEach { (path, calls) ->
                putJsonObject(path) {
                    calls.forEach { c ->
                        putJsonObject(c.method.lowercase()) {
                            put("summary", c.summary)
                            if (c.deprecated) put("deprecated", true)
                            putJsonArray("tags") { add(c.tag) }
                            put("operationId", operationId(c))
                            putJsonArray("parameters") {
                                Regex("""\{(\w+)\}""").findAll(c.path).forEach { m ->
                                    add(buildJsonObject { put("name", m.groupValues[1]); put("in", "path"); put("required", true); putJsonObject("schema") { put("type", "string") } })
                                }
                                c.query.forEach { q ->
                                    add(buildJsonObject { put("name", q); put("in", "query"); put("required", false); putJsonObject("schema") { put("type", "string") } })
                                }
                            }
                            c.body?.let { b ->
                                putJsonObject("requestBody") {
                                    put("description", b)
                                    putJsonObject("content") { putJsonObject("application/json") { putJsonObject("schema") { put("type", "object") } } }
                                }
                            }
                            putJsonObject("responses") {
                                putJsonObject("200") { put("description", "Done.") }
                                putJsonObject("4XX") { put("description", "Refused: {\"error\": \"why\"}.") }
                            }
                        }
                    }
                }
            }
        }
    }

    /** "GET /syncs/{sync}/runs" → "getSyncsSyncRuns". */
    private fun operationId(c: Call): String =
        c.method.lowercase() + c.path.split('/', '-', '.').filter { it.isNotEmpty() }
            .joinToString("") { part -> part.trim('{', '}').replaceFirstChar { it.uppercase() } }
}
