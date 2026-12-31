package com.xlollx.songport.server

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The MCP tools of the app's features brought to Desktop and Docker in 2.2, each a command of the
 * command line ([CliParity]) as the other tools are ([Mcp]).
 */
internal object McpParity {
    private fun JsonObject.opt(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    private fun JsonObject.need(key: String): String = opt(key) ?: throw Cli.Failure(2, "missing \"$key\"")

    private val SERVICE = Mcp.Param("service", "string", "The service's name or id, as list_services shows them (for example \"Spotify\" or \"spotify\").")
    private val PLAYLIST = Mcp.Param("playlist", "string", "The playlist's name or id, as list_playlists shows them.")
    private val VERSION = Mcp.Param("version", "string", "The version's id, as list_playlist_versions shows it.")

    val tools: List<Mcp.Tool> get() = BASE + McpProfiles.tools + diyTools

    private val BASE: List<Mcp.Tool> = listOf(
        Mcp.Tool("list_to_fix", "List the songs to fix", "Every song the last run of every sync that is on could not find or matched loosely, once per pair of services, each with its key and the suggestion when there is one. Nothing is changed.",
            emptyList(), readOnly = true) { Mcp.Call("tofix") },
        Mcp.Tool("fix_songs", "Fix songs of To fix", "Applies a choice to songs of list_to_fix, for every sync between the same two services and in their playlists at once: use (the suggestion), ignore (not on that service, not searched for again) or later (until its sync runs again).",
            listOf(Mcp.Param("action", "string", "use, ignore or later."), Mcp.Param("keys", "array", "The songs' \"key\" from list_to_fix, as they are there, or [\"all\"].")), readOnly = false) { a ->
            // "rows", a text, is the name it had, and a row's number is still taken in both; keys are what is recommended.
            val keys = (a["keys"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { k -> k.isNotEmpty() } }
                ?: (a.opt("keys") ?: a.opt("rows"))?.split(' ', ',')?.filter { it.isNotBlank() }.orEmpty()
            if (keys.isEmpty()) throw Cli.Failure(2, "missing \"keys\": the songs' \"key\" from list_to_fix, or [\"all\"]")
            Mcp.Call("tofix", listOf(a.need("action")) + keys)
        },
        Mcp.Tool("export_saved_matches", "Export the saved matches as CSV", "Every song Trackhop remembers across the syncs, one row per song and target service, as CSV: kind (chosen, automatic, not_found, ignored), the source and target service, ids, titles and artists, when it was decided. Read only; a very long list is better fetched with the command line (trackhop export-matches FILE) or GET /api/v1/matches/export.",
            listOf(
                Mcp.Param("kind", "string", "all (default), chosen, automatic, not_found or ignored.", required = false),
                Mcp.Param("to", "string", "Only the matches to this target service (its id, e.g. tidal).", required = false),
                Mcp.Param("search", "string", "Only rows with these words in a song's title or artist.", required = false),
            ), readOnly = true) { a -> Mcp.Call("export-matches", values = listOfNotNull(a.opt("kind")?.let { "kind" to it }, a.opt("to")?.let { "to" to it }, a.opt("search")?.let { "search" to it }).toMap()) },
        Mcp.Tool("list_schedules", "List saved schedules", "The saved schedules (a timing kept once for many syncs): name, timing and how many syncs follow each.",
            emptyList(), readOnly = true) { Mcp.Call("schedules") },
        Mcp.Tool("test_service", "Test a service's connection", "Three calls to a connected service, one after the other: who is signed in, the playlist list, one search; each with what the service answered. Nothing is changed.",
            listOf(SERVICE), readOnly = true) { a -> Mcp.Call("test", listOf(a.need("service"))) },
        Mcp.Tool("scan_library", "Scan a service's library", "The songs in more than one of the user's playlists on a service, and the liked songs in none. Read only; it reads every playlist once.",
            listOf(SERVICE), readOnly = true) { a -> Mcp.Call("scan", listOf(a.need("service"))) },
        Mcp.Tool("find_ai_made_songs", "Find AI-made songs", "How many of the user's songs on a service are by artists on a public list of AI-made music, kept by volunteers, and which. It recognises artists, never a song by its sound: the percentage is a minimum and the list can be wrong, so say \"listed as AI-made\", never that somebody is. Songs \"to check\" only share a listed artist's name: say they may be somebody else's. Read only; it reads every playlist once, which takes minutes on a big library, unless last is true: then what the last look found.",
            listOf(SERVICE, PLAYLIST.copy(required = false), Mcp.Param("last", "boolean", "true: only what the last look found, nothing is read.", required = false)), readOnly = true) { a ->
            Mcp.Call("ai-songs", listOfNotNull("show".takeIf { a.opt("last") == "true" }, a.need("service")), values = listOfNotNull(a.opt("playlist")?.let { "playlist" to it }).toMap())
        },
        Mcp.Tool("what_is_playing", "What is playing now", "The song the user is listening to now, as their connected accounts say (Last.fm, Libre.fm, ListenBrainz, or their own Subsonic, Jellyfin, Emby or Plex server); with nothing playing, the song played last.", emptyList(), readOnly = true) { _ -> Mcp.Call("playing", emptyList()) },
        Mcp.Tool("add_playing_song", "Add the song that is playing to a playlist", "Adds the song playing now to one of the user's playlists on any connected service, when it is found there for sure. With nothing playing it says which song was last: add that one (last: true) only if the user says so.",
            listOf(SERVICE, PLAYLIST, Mcp.Param("last", "boolean", "true: with nothing playing, the song played last.", required = false)), readOnly = false) { a ->
            Mcp.Call("playing", listOf("add", a.need("service"), a.need("playlist")), flags = setOfNotNull("last".takeIf { a.opt("last") == "true" }))
        },
        Mcp.Tool("how_much_of_my_music_is_there", "How much of my music another service has", "Before the user moves: looks for the songs of one connected service's playlists and liked songs on another connected one and says the share found, how many are in doubt and which are missing. An estimate as of today: say so. Read only on both services; it can take long with a large library, and one that was stopped goes on where it was.",
            listOf(SERVICE, Mcp.Param("other", "string", "The service to look on."), Mcp.Param("playlist", "string", "Only this playlist, by name or id.", required = false), Mcp.Param("last", "boolean", "true: only the last look's result, nothing is asked of the services.", required = false)), readOnly = true) { a ->
            Mcp.Call("coverage", listOfNotNull("show".takeIf { a.opt("last") == "true" }, a.need("service"), a.need("other")), values = listOfNotNull(a.opt("playlist")?.let { "playlist" to it }).toMap())
        },
        Mcp.Tool("find_songs_lost_with_files", "Find what the lists lost when files moved", "On the user's own server (Navidrome and the like, Jellyfin, Emby, Plex): the songs its playlists and favourites lost because their files were renamed, moved or converted, each with the same song as it is on the server now. Read only. Songs somebody took out are left alone. Before the files are touched, tell the user to make a copy first (Tools, After tidying your files).",
            listOf(SERVICE, Mcp.Param("last", "boolean", "true: only what the last look found, nothing is read.", required = false)), readOnly = true) { a ->
            Mcp.Call("moved", listOfNotNull("show".takeIf { a.opt("last") == "true" }, a.need("service")))
        },
        Mcp.Tool("put_back_songs_lost_with_files", "Put back what the lists lost when files moved", "Puts back songs find_songs_lost_with_files found, by their numbers there, or [\"all\"] for those found for sure. Nothing is removed. Ask the user first.",
            listOf(SERVICE, Mcp.Param("songs", "array", "The numbers find_songs_lost_with_files shows, or [\"all\"].")), readOnly = false) { a ->
            val songs = (a["songs"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.ifEmpty { null } ?: a.need("songs").split(' ', ',').filter { it.isNotBlank() }
            Mcp.Call("moved", listOf("put", a.need("service")) + songs, flags = setOf("yes"))
        },
        Mcp.Tool("vanished_songs", "List vanished songs", "The songs that left the user's playlists, from the backups' dated copies and what mirror syncs removed.",
            emptyList(), readOnly = true) { Mcp.Call("vanished") },
        Mcp.Tool("list_playlist_news", "List the news about the playlists", "What changed in the user's playlists without them: songs that came or went in the ones they keep an eye on, songs a service put another version in the place of (was: the user's, now: the one there today; why \"unsure\": perhaps the user changed it), songs that no longer play, and songs the user kept or removed as they did not play and that play again (again). Each notice has its id, each song its id.",
            emptyList(), readOnly = true) { Mcp.Call("news") },
        Mcp.Tool("answer_playlist_news", "Answer about a song swapped, gone or playing again", "Ask the user first. mine: the version the user had goes back in the place of the one the service put there, if the service still has it. fine: the song stays as it is today and is not brought up again; it changes nothing in the playlist. For a song that plays again (kind again): yes puts one the user removed back in its place, or the version that plays in the place of one they kept; no changes nothing and it is never asked again.",
            listOf(Mcp.Param("answer", "string", "mine or fine; yes or no for a song that plays again."), Mcp.Param("notice", "string", "The notice's id, as list_playlist_news shows it."), Mcp.Param("song", "string", "The id of the song that was: swapped[].was.id, went[].id or again[].was.id.")), readOnly = false) { a ->
            Mcp.Call("news", listOf(a.need("answer").also { if (it !in setOf("mine", "fine", "yes", "no")) throw Cli.Failure(2, "\"answer\" is mine, fine, yes or no") }, a.need("notice"), a.need("song")))
        },
        Mcp.Tool("list_playlist_versions", "List a playlist's versions", "How playlists were at earlier dates (the playlist time machine): without arguments, the playlists that have versions; with service and playlist, that one's versions with their ids, newest first.",
            listOf(SERVICE.copy(required = false), PLAYLIST.copy(required = false)), readOnly = true) { a -> if (a.opt("playlist") == null) Mcp.Call("timemachine") else Mcp.Call("timemachine", listOf("show", a.need("service"), a.need("playlist"))) },
        Mcp.Tool("compare_playlist_version", "Compare a playlist with an earlier version", "The songs that left and came between an earlier version of a playlist and now, or another version.",
            listOf(SERVICE, PLAYLIST, VERSION, Mcp.Param("with", "string", "now (default) or another version's id.", required = false)), readOnly = true) { a ->
            Mcp.Call("timemachine", listOf("show", a.need("service"), a.need("playlist"), a.need("version")), values = mapOf("compare" to (a.opt("with") ?: "now")))
        },
        Mcp.Tool("restore_playlist_version", "Go back to an earlier version of a playlist", "missing: adds again the songs that left, removes nothing; copy: a new private playlist as it was; exact: the playlist itself as it was, removing the songs that came since. Ask the user first. exact needs seen: without it nothing is changed and the answer lists the songs that would go back and come out; show them to the user, then call it again with the seen it gives.",
            listOf(SERVICE, PLAYLIST, VERSION, Mcp.Param("how", "string", "missing, copy or exact."), Mcp.Param("seen", "string", "For exact: as the call without it gave it, once the user has seen the songs and agrees.", required = false), Mcp.Param("pause", "boolean", "true turns off first the scheduled syncs that would undo it (nextRuns of compare_playlist_version); it needs the permission to manage syncs too. Ask the user.", required = false)), readOnly = false) { a ->
            Mcp.Call("timemachine", listOf("restore", a.need("service"), a.need("playlist"), a.need("version"), a.need("how")), values = listOfNotNull(a.opt("seen")?.let { "seen" to it }).toMap(), flags = if (a.opt("pause") == "true") setOf("pause") else emptySet())
        },
        Mcp.Tool("list_playlist_rules", "List the playlists by rules", "The playlists made by rules from the user's own lists (put together, less others, by artist, year, genre, date added). Each is the source of a sync, on the service \"rules\".",
            emptyList(), readOnly = true) { Mcp.Call("rules") },
        Mcp.Tool("preview_playlist_rules", "What a playlist by rules gives now", "The songs a playlist by rules gives now, and those that could not be judged because their service does not say enough. Changes nothing.",
            listOf(Mcp.Param("rules", "string", "Its name or id, as list_playlist_rules shows them.")), readOnly = true) { a -> Mcp.Call("rules", listOf("show", a.need("rules"))) },
        Mcp.Tool("save_playlist_rules", "Make or change a playlist by rules", "Makes a playlist by rules, or changes the one with that name (only what is given). It writes nothing on a service: create_sync with the source service \"rules\" keeps a playlist filled with it.",
            listOf(
                Mcp.Param("name", "string", "Its name."),
                Mcp.Param("from", "array", "The lists to take the songs of, each \"service:playlist\" (names or ids). Needed for a new one.", required = false),
                Mcp.Param("minus", "array", "The lists whose songs are left out, the same way.", required = false),
                Mcp.Param("in", "string", "any (default) or all: in any of the from lists, or in every one.", required = false),
                Mcp.Param("artists", "array", "Only these artists.", required = false),
                Mcp.Param("not_artists", "array", "None of these artists.", required = false),
                Mcp.Param("genres", "array", "Only these genres.", required = false),
                Mcp.Param("year", "string", "1994, 1990-1999, 1990- or -1999.", required = false),
                Mcp.Param("added_days", "integer", "Added in the last N days.", required = false),
                Mcp.Param("explicit", "string", "only, none or any.", required = false),
                Mcp.Param("unjudged", "string", "Songs whose service says too little for a rule: leave (default) or keep.", required = false),
                Mcp.Param("order", "string", "listed, added_new, added_old, year_new, year_old, artist or title.", required = false),
                Mcp.Param("limit", "integer", "At most this many songs.", required = false),
            ), readOnly = false) { a ->
            fun all(k: String) = (a[k] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: listOfNotNull(a.opt(k))
            Mcp.Call("rules", listOf("set", a.need("name")),
                values = listOf("in" to "in", "year" to "year", "added_days" to "added-days", "explicit" to "explicit", "unjudged" to "unjudged", "order" to "order", "limit" to "limit").mapNotNull { (k, v) -> a.opt(k)?.let { v to it } }.toMap(),
                multi = mapOf("from" to all("from"), "minus" to all("minus"), "artist" to all("artists"), "not-artist" to all("not_artists"), "genre" to all("genres")).filterValues { it.isNotEmpty() })
        },
        Mcp.Tool("list_music_chats", "List the Telegram chats used for music", "The user's own Telegram chats whose songs go to their playlists (service \"chat\" as the source of a sync), with the playlists whose new songs their bot writes there, and what is wrong with one, if something is.",
            emptyList(), readOnly = true) { Mcp.Call("chats") },
        Mcp.Tool("set_music_chat", "Change a Telegram chat used for music", "Whether the songs written there are taken, whether /sync and /last answer there, and the playlists whose new songs the bot writes there. A new chat is set up by the user on Trackhop's page, Tools, Telegram chat.",
            listOf(
                Mcp.Param("chat", "string", "Its name or id, as list_music_chats shows them."),
                Mcp.Param("listen", "string", "on or off: take the songs written there.", required = false),
                Mcp.Param("commands", "string", "on or off: /sync and /last.", required = false),
                Mcp.Param("diary", "array", "The playlists whose new songs are written there, each \"service:playlist\": all of them, the ones left out go; empty for none.", required = false),
            ), readOnly = false) { a ->
            val diary = (a["diary"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            Mcp.Call("chats", listOf("set", a.need("chat")), values = listOf("listen", "commands").mapNotNull { k -> a.opt(k)?.let { k to it } }.toMap(),
                flags = setOfNotNull("no-diary".takeIf { diary != null && diary.isEmpty() }), multi = if (diary.isNullOrEmpty()) emptyMap() else mapOf("diary" to diary))
        },
        Mcp.Tool("list_playlist_recipes", "List the ready-made playlists by rules", "Playlists that make themselves, for the services connected now: Discover Weekly without what the user has, several playlists in one, the likes of the last months, all the likes of every service by date (all_likes), a playlist without some artists or without explicit songs. Each with its id and what playlists it asks for; one that cannot be used says why.",
            emptyList(), readOnly = true) { Mcp.Call("rules", listOf("recipes")) },
        Mcp.Tool("make_playlist_from_recipe", "Make a ready-made playlist by rules", "Fills in one of list_playlist_recipes with the user's playlists and saves the rules. It writes nothing on a service: preview_playlist_rules shows what it gives, create_sync with the source service \"rules\" keeps a playlist filled with it.",
            listOf(
                Mcp.Param("recipe", "string", "Its id from list_playlist_recipes."),
                Mcp.Param("lists", "array", "The playlists it asks for, each \"service:playlist\" (names or ids).", required = false),
                Mcp.Param("name", "string", "A name for it.", required = false),
            ), readOnly = false) { a ->
            Mcp.Call("rules", listOf("make", a.need("recipe")) + (a["lists"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(), values = listOfNotNull(a.opt("name")?.let { "name" to it }).toMap())
        },
        Mcp.Tool("where_is_song", "Where is this song?", "In which of the user's playlists a song is, on every connected service, with its place in each, other versions told apart, and the matching playlists that lack it. It looks in what Trackhop has read already (each place says when) and asks no service.",
            listOf(Mcp.Param("song", "string", "Title and artist, or some of their words.")), readOnly = true) { a -> Mcp.Call("where", listOf(a.need("song"))) },
        Mcp.Tool("remove_song_from_playlist", "Take a song out of one playlist", "Takes the first song where_is_song finds out of one playlist, read again first. Without confirm nothing changes and it says what would happen, with the syncs that may put it back or take it out elsewhere: tell the user, then call it again with confirm.",
            listOf(Mcp.Param("song", "string", "Title and artist."), Mcp.Param("from", "string", "\"service:playlist\", names or ids."), Mcp.Param("confirm", "boolean", "true: do it.", required = false)), readOnly = false, destructive = true) { a ->
            Mcp.Call("where", listOf(a.need("song")), flags = if (a.opt("confirm") == "true") setOf("yes") else emptySet(), values = mapOf("take-from" to a.need("from")))
        },
        Mcp.Tool("add_song_where_missing", "Add a song to a playlist that lacks it", "Adds the first song where_is_song finds to a playlist of any service, looked for there. Without confirm nothing changes and it says which song it would be.",
            listOf(Mcp.Param("song", "string", "Title and artist."), Mcp.Param("to", "string", "\"service:playlist\", names or ids."), Mcp.Param("confirm", "boolean", "true: do it.", required = false)), readOnly = false) { a ->
            Mcp.Call("where", listOf(a.need("song")), flags = if (a.opt("confirm") == "true") setOf("yes") else emptySet(), values = mapOf("add-to" to a.need("to")))
        },
        Mcp.Tool("list_watched_playlists", "List the playlists kept an eye on", "The playlists, the user's or anybody's, whose changes Trackhop tells once a day, with the last look at each and why one cannot be read.",
            emptyList(), readOnly = true) { Mcp.Call("watch") },
        Mcp.Tool("watch_playlist", "Keep an eye on a playlist", "From now on what comes and goes in this playlist is told once a day. A link, or a service and playlist. Lists that renew themselves are refused.",
            listOf(Mcp.Param("link", "string", "A link to the playlist.", required = false), SERVICE.copy(required = false), PLAYLIST.copy(required = false)), readOnly = false) { a ->
            Mcp.Call("watch", listOf("add") + (a.opt("link")?.let { listOf(it) } ?: listOf(a.need("service"), a.need("playlist"))))
        },
        Mcp.Tool("stop_watching_playlist", "Stop keeping an eye on a playlist", "Its changes are not told any more.",
            listOf(Mcp.Param("playlist", "string", "Its name or id, as list_watched_playlists shows it.")), readOnly = false) { a -> Mcp.Call("watch", listOf("rm", a.need("playlist"))) },
        Mcp.Tool("list_kept_folders", "List the folders kept in sync", "The folders of playlists, and the public profiles followed (kind), whose new playlists get a sync by themselves: to which service, the last look at each, why one cannot be read, and the new playlists that wait for the user's answer.",
            emptyList(), readOnly = true) { Mcp.Call("folders") },
        Mcp.Tool("keep_folder_in_sync", "Keep a folder of playlists in sync", "Makes and starts a sync to another service for each playlist of the folder that has none there, and from then on, once a day, for the playlists added to it or to a folder inside it. Each goes to a new playlist. Nothing is removed when a playlist leaves the folder.",
            listOf(
                SERVICE, Mcp.Param("folder", "string", "Its name (\"Rock / 90s\" for one inside another) or id, as list_playlists with folders shows it."), Mcp.Param("to", "string", "The service to copy to."),
                Mcp.Param("schedule", "string", "manual, hourly, every_6h, daily (default) or weekly.", required = false),
                Mcp.Param("placing", "string", "folder: in folders of the same names, where the service can make them (the default there); prefix: the folder is written before the name; none.", required = false),
            ), readOnly = false) { a ->
            Mcp.Call("folders", listOf("add", a.need("service"), a.need("folder")), values = listOfNotNull("to" to a.need("to"), a.opt("schedule")?.let { "schedule" to it }, a.opt("placing")?.let { "placing" to it }).toMap())
        },
        Mcp.Tool("show_profile", "Show a public profile's playlists", "The playlists that the profile a link belongs to made and lets anyone see: ${com.xlollx.songport.sync.PublicProfiles.SERVICES}. Nothing is copied.",
            listOf(Mcp.Param("link", "string", "The link of the profile.")), readOnly = true) { a -> Mcp.Call("folders", listOf("show", a.need("link"))) },
        Mcp.Tool("follow_profile", "Follow a public profile", "Makes and starts a sync to another service for each public playlist of somebody's profile, and from then on, once a day, for the playlists made later. Each goes to a new playlist of the user's. More than ${com.xlollx.songport.sync.FolderSyncs.ASK_OVER} at once wait for answer_folder_playlists. Nothing is removed when one leaves the profile.",
            listOf(
                Mcp.Param("link", "string", "The link of the profile."), Mcp.Param("to", "string", "The service to copy to."),
                Mcp.Param("schedule", "string", "manual, hourly, every_6h, daily (default) or weekly.", required = false),
                Mcp.Param("placing", "string", "folder: in a folder with the profile's name, where the service can make one (the default there); prefix: its name is written before the playlist's; none.", required = false),
            ), readOnly = false) { a ->
            Mcp.Call("folders", listOf("add", a.need("link")), values = listOfNotNull("to" to a.need("to"), a.opt("schedule")?.let { "schedule" to it }, a.opt("placing")?.let { "placing" to it }).toMap())
        },
        Mcp.Tool("answer_folder_playlists", "Answer for a folder's new playlists", "Many playlists came at once to a folder kept in sync, so none was started. yes gives each its sync, no leaves them alone for good: ask the user first.",
            listOf(Mcp.Param("folder", "string", "Its name or id, as list_kept_folders shows it."), Mcp.Param("answer", "string", "yes or no.")), readOnly = false) { a ->
            Mcp.Call("folders", listOf(a.need("answer").lowercase().takeIf { it == "yes" || it == "no" } ?: throw Cli.Failure(2, "\"answer\" is yes or no"), a.need("folder")))
        },
        Mcp.Tool("stop_keeping_folder", "Stop keeping a folder in sync", "Playlists added to it later get no sync any more; the syncs it has made stay.",
            listOf(Mcp.Param("folder", "string", "Its name or id, as list_kept_folders shows it.")), readOnly = false) { a -> Mcp.Call("folders", listOf("rm", a.need("folder"))) },
        Mcp.Tool("merge_playlists", "Merge playlists and keep the result up to date", "Merges two or more playlists of one service into a new one there, and makes it again by itself, every day unless told otherwise: for lists that change by themselves (Release Radar, Discover Weekly, daily mixes). The playlists merged are not touched. Makes a playlist by rules and a sync, changed later with save_playlist_rules and edit_sync.",
            listOf(
                SERVICE, Mcp.Param("playlists", "array", "The playlists to merge, as list_playlists shows them: two or more, in the order their songs go."),
                Mcp.Param("name", "string", "The new playlist's name.", required = false),
                Mcp.Param("songs", "string", "now (default): only the songs the playlists have at each run; all: every song stays and the new ones go at the end.", required = false),
                Mcp.Param("schedule", "string", "hourly, every_6h, daily (default) or weekly.", required = false),
                Mcp.Param("at", "string", "For daily and weekly: the time, HH:MM.", required = false),
                Mcp.Param("days", "string", "Days of the week, e.g. \"mon,fri\".", required = false),
            ), readOnly = false) { a ->
            val lists = (a["playlists"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
            if (lists.size < 2) throw Cli.Failure(2, "\"playlists\" needs two or more")
            Mcp.Call("newfrom", listOf(a.need("service"), lists.first(), "merge"),
                values = mapOf("keep" to (a.opt("songs") ?: "now")) + listOf("name", "schedule", "at", "days").mapNotNull { k -> a.opt(k)?.let { k to it } },
                multi = mapOf("with" to lists.drop(1)))
        },
        Mcp.Tool("playlist_link", "A playlist as a universal link", "The playlist as links (trackhop.org/open) that open it on any service; the songs travel in the link itself. With \"with\" it also opens the whole playlist on the services where the user's syncs keep the same one. With \"song\": the links of that one song, its album and its artist instead.",
            listOf(SERVICE, PLAYLIST, Mcp.Param("with", "string", "all, or services (spotify,tidal). A private playlist is left out and said.", required = false), Mcp.Param("song", "string", "One song of the playlist, by its title or id.", required = false)), readOnly = true) { a ->
            Mcp.Call("link", listOf(a.need("service"), a.need("playlist")), values = listOf("with", "song").mapNotNull { k -> a.opt(k)?.let { k to it } }.toMap()) },
        Mcp.Tool("playlist_updates", "Tell people a playlist changed", "For a playlist whose link the user sent to people: turns on links that a later one can update, and gives the message to send now, with what changed since the last one. Trackhop sends nothing: the user does. Call it with sent once the user says it went out.",
            listOf(SERVICE, PLAYLIST, Mcp.Param("sent", "boolean", "The user sent the message.", required = false)), readOnly = false) { a ->
            Mcp.Call("link", listOf(a.need("service"), a.need("playlist")), flags = setOfNotNull("updates", "sent".takeIf { a.flag("sent") == true })) },
        Mcp.Tool("open_playlist_link", "Open a playlist's link", "The link (or message) of a playlist that is sent again when it changes. Without more: only what it would do. With service: makes the user's own copy there. With update: brings the copy they have up to date; ask them first, with what would be added and removed.",
            listOf(Mcp.Param("link", "string", "The link, or the whole message."), Mcp.Param("service", "string", "Where to make the copy.", required = false), Mcp.Param("update", "boolean", "Update the copy that is there.", required = false)), readOnly = false, destructive = true) { a ->
            Mcp.Call("open-link", listOf(a.need("link")), flags = setOfNotNull("yes".takeIf { a.flag("update") == true }), values = listOfNotNull(a.opt("service")?.let { "to" to it }).toMap()) },
        Mcp.Tool("add_song_from_link", "Add a song from a link", "A song's link from any music app, found on one of the user's services and added to one of their playlists there (without playlist: only what was found).",
            listOf(Mcp.Param("link", "string", "The song's link."), SERVICE, Mcp.Param("playlist", "string", "The playlist to add it to, as list_playlists shows it.", required = false)), readOnly = false) { a ->
            Mcp.Call("add-link", listOfNotNull(a.need("link"), a.need("service"), a.opt("playlist")))
        },
        Mcp.Tool("wishlist_link", "Share the wantlist as a link", "The user's Discogs wantlist, or some of its records, as a link to a page (trackhop.org/wishlist) that lists them with where to look for each, for whoever wants to give them one. Whoever has the link can read the list; it travels in the link itself, about 100 records in each.",
            listOf(Mcp.Param("releases", "array", "Only these records of the wantlist, by release number.", required = false), Mcp.Param("name", "string", "The list's name.", required = false)), readOnly = true) { a ->
            Mcp.Call("my-records", listOf("link") + (a["releases"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(), values = a.opt("name")?.let { mapOf("name" to it) } ?: emptyMap()) },
        Mcp.Tool("open_link_on", "Open a music link on the user's service", "The address where a song's or a playlist's link opens on the service the user picked for music links (or the one named). Only answers the address.",
            listOf(Mcp.Param("link", "string", "The song's or playlist's link."), Mcp.Param("service", "string", "spotify, apple, ytm, deezer, tidal, amazon, qobuz…; without it the setting openOn.", required = false)), readOnly = true) { a ->
            Mcp.Call("open-on", listOfNotNull(a.need("link"), a.opt("service")))
        },
    )
}
