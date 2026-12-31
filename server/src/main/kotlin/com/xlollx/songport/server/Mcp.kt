package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.PrintStream

/**
 * Trackhop as an MCP server (Model Context Protocol), so an AI assistant (Claude Desktop, Claude
 * Code, any MCP client) can list the syncs, run them, read and edit playlists, on the user's word.
 *
 * Two ways in, one set of tools:
 * - `trackhop mcp`: over stdin/stdout, started by the assistant on the same computer; it reaches the
 *   running Trackhop as the command line does (the local key, or --url and --token);
 * - `POST /mcp` on the server (Docker, Desktop): the Streamable HTTP transport, with the API's token
 *   (Tools › API) as `Authorization: Bearer …`, answered in plain JSON.
 *
 * Every tool is a command of the command line ([CliCommands]) run with JSON output: the same names
 * accepted, the same checks, the same errors. Nothing here reaches a service the API does not.
 */
object Mcp {
    /** The protocol versions this server speaks, newest first. */
    val VERSIONS = listOf("2025-06-18", "2025-03-26", "2024-11-05")

    /** Tool output beyond this is cut, with a note: an assistant's context is not a file. */
    private const val MAX_TEXT = 200_000

    internal class Tool(
        val name: String,
        val title: String,
        val description: String,
        val params: List<Param>,
        val readOnly: Boolean,
        val destructive: Boolean = false,
        /** The command line's words for a call with these arguments. */
        val command: (JsonObject) -> Call,
    )

    internal data class Param(val name: String, val type: String, val description: String, val required: Boolean = true)

    /** A command of the command line: its name, its words, its switches (--wait, --all…) and its options (--name…). */
    class Call(
        val command: String,
        val params: List<String> = emptyList(),
        val wait: Boolean = false,
        val all: Boolean = false,
        val flags: Set<String> = emptySet(),
        val values: Map<String, String> = emptyMap(),
        /** Options given more than once (--pattern P --pattern Q). */
        val multi: Map<String, List<String>> = emptyMap(),
    ) {
        val opts: Cli.Opts get() = Cli.Opts(flags + setOfNotNull("wait".takeIf { wait }, "all".takeIf { all }), values.mapValues { listOf(it.value) } + multi)
    }

    private val SYNC = Param("sync", "string", "The sync's name (or the start of it) or its id, as list_syncs shows them.")
    private val SERVICE = Param("service", "string", "The service's name or id, as list_services shows them (for example \"Spotify\" or \"spotify\").")
    private val PLAYLIST = Param("playlist", "string", "The playlist's name or id, as list_playlists shows them.")
    private val TRACKS = Param("tracks", "array", "Each track as \"Artist - Title\", a link to it on any service, or its id on this service.")
    private val RUN = Param("run", "string", "A run's id (list_runs); left out, the newest run with something to review.", required = false)
    private val WAIT = Param("wait", "boolean", "Wait until it ends and answer with the result (it can take minutes). Default false: answer at once.", required = false)

    private fun JsonObject.text(key: String): String {
        val v = this[key]
        if (v is JsonArray || v is JsonObject) throw Cli.Failure(2, "\"$key\" is one text, not a list or an object")
        return (v as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: throw Cli.Failure(2, "missing \"$key\"")
    }

    private fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull == true

    /** An optional argument as text (a number or a flag given as JSON too), or null. */
    private fun JsonObject.opt(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    /** The options of a call that the command line takes as --name value, from the same-named arguments. */
    private fun JsonObject.values(vararg keys: String): Map<String, String> = keys.mapNotNull { k -> opt(k)?.let { k to it } }.toMap()

    private fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }.orEmpty()

    private fun JsonObject.list(key: String): List<String> =
        (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
            ?.takeIf { it.isNotEmpty() } ?: throw Cli.Failure(2, "\"$key\" needs at least one track")

    private val SYNC_OPTIONS = listOf(
        Param("name", "string", "The sync's name.", required = false),
        Param("schedule", "string", "manual, hourly, every_6h, daily or weekly.", required = false),
        Param("every", "integer", "Instead of schedule: minutes between runs (60 to 10080).", required = false),
        Param("at", "string", "For daily and weekly: the time, HH:MM.", required = false),
        Param("days", "string", "Days of the week, e.g. \"mon,fri\".", required = false),
        Param("changes", "string", "add (only add), mirror (also remove what leaves the source) or archive (keep every track ever seen).", required = false),
        Param("follows", "boolean", "With mirror: the source changes by itself (a daylist), its big removals need no confirmation; false turns it off. Leave out when making a sync: the playlists known to change by themselves are recognized.", required = false),
        Param("color", "string", "A colour: red, orange, yellow, green, teal, blue, purple, pink, #RRGGBB, or none.", required = false),
        Param("label", "string", "The sync's label: a label's name or id (the card takes its colour), or none.", required = false),
        Param("tags", "string", "Tags to add or change, as \"genre=metal, mood=gym\"; a key alone (\"kids\") is a tag too.", required = false),
        Param("untag", "string", "Tag keys to take off, e.g. \"genre, mood\" (edit_sync).", required = false),
        Param("favorite", "boolean", "true to star the sync (shown first), false to take the star off.", required = false),
        Param("use_schedule", "string", "A saved schedule's name or id (list_schedules) for the sync to follow, instead of schedule or every; none: its own timing again.", required = false),
        Param("strictness", "string", "How close a match must be: lenient, normal or strict.", required = false),
        Param("explicit", "string", "Which version is preferred: clean, either or explicit.", required = false),
        Param("explicit_only", "boolean", "true: only the version explicit names, never the other.", required = false),
        Param("same_album", "boolean", "true: only a match from the same album.", required = false),
        Param("studio_only", "boolean", "true: only studio versions.", required = false),
        Param("artist_names_differ", "boolean", "true: the artists' names can be written differently.", required = false),
        Param("edition", "string", "Among tracks that are the very same recording, which edition of the album a new song is taken from: any, original (album), deluxe (or remaster), or settings (as the user's settings say, the default).", required = false),
        Param("media", "string", "Towards YouTube, the record's audio or the video of the same song: any, song, video, or settings (the default).", required = false),
        Param("follow_description", "boolean", "true: when the source's description changes, the destination's changes too; one the user wrote there is never replaced (false: the default).", required = false),
        Param("keep_order", "boolean", "true: the destination keeps the source's order.", required = false),
        Param("copy_cover", "boolean", "false: the source's cover does not go to the destination.", required = false),
        Param("own_files", "boolean", "true: the user's own audio files in a Spotify playlist (local files) are looked for on the other service too, by title, artist and album (false, the default: left out).", required = false),
        Param("copy_ratings", "boolean", "true: copy the source's star ratings, to a destination that takes them.", required = false),
        Param("copy_computed_ratings", "boolean", "true: also the stars iTunes derived from the album.", required = false),
        Param("blocklist", "string", "This sync and the blocklist: follow (as the settings say), always or never.", required = false),
        Param("ai_filter", "string", "This sync and known AI artists: follow (as the settings say), always or never.", required = false),
        Param("two_way", "boolean", "true: also make the reverse sync (marked ↔) between two existing playlists of the user's, so what is added on either side reaches the other; false (edit_sync): delete the reverse sync.", required = false),
        Param("two_way_removals", "boolean", "With two_way: a track removed on one side is removed on the other too (false: a pair only adds).", required = false),
    )

    private val GROUP = listOf(
        Param("tag", "string", "Only the syncs with these tags: \"genre=metal\", a key alone (\"gym\"), or several split by commas (all wanted).", required = false),
        Param("label", "string", "Only the syncs wearing this label: its name, its id or a colour.", required = false),
        Param("favorite", "boolean", "true: only the starred syncs.", required = false),
    )

    private val DIAG = listOf(
        Param("since", "string", "How far back: 90m, 24h (default), 7d, 2w.", required = false),
        Param("names", "boolean", "true: keep the names of syncs, playlists and tracks (only if the user agrees).", required = false),
    )

    private fun String.parts(): List<String> = split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** The group a call names (tag, label, favorite), as the command line's options. */
    private fun JsonObject.group(wait: Boolean = false, command: String): Call {
        val tags = opt("tag")?.parts().orEmpty()
        return Call(command, wait = wait, flags = setOfNotNull("favorite".takeIf { flag("favorite") }), values = values("label"), multi = if (tags.isEmpty()) emptyMap() else mapOf("tag" to tags))
    }

    /** Every tool: these, and the next release's (Features.v2, McpV2.kt). */
    private val TOOLS: List<Tool> get() = BASE_TOOLS.filter { Features.v2 || it.name !in Features.V2_MCP_TOOLS } + McpV2.tools + McpParity.tools

    private val BASE_TOOLS = listOf(
        Tool("status", "Trackhop status", "Trackhop's version, how many syncs it has, which are running now and when the last one ran.",
            emptyList(), readOnly = true) { Call("status") },
        Tool("list_syncs", "List syncs", "Every sync with its source and target playlists, its schedule, whether it is on, its label, tags and star, and its last result (added, removed, not found, to check). With tag, label or favorite: only those syncs.",
            GROUP, readOnly = true) { a -> a.group(command = "syncs") },
        Tool("get_sync", "Show a sync", "One sync's details and its last runs.",
            listOf(SYNC), readOnly = true) { a -> Call("show", listOf(a.text("sync"))) },
        Tool("run_sync", "Run a sync", "Starts a sync now. With wait, answers when it ends, with what it added, removed and could not find. A result with heldRemovals kept that many removals back: show them to the user with preview_sync, and only if they say so run again with confirm_removals.",
            listOf(SYNC, WAIT, Param("confirm_removals", "boolean", "true: this run makes the removals a run holds back (a quarter or more of the destination). Ask the user first, after preview_sync.", required = false)), readOnly = false) { a ->
            Call("run", listOf(a.text("sync")), wait = a.flag("wait"), flags = setOfNotNull("confirm-removals".takeIf { a.flag("confirm_removals") }))
        },
        Tool("run_syncs_by_tag", "Run a group of syncs", "Starts the syncs with a tag (\"the playlists tagged gym\"), wearing a label, or starred; only those turned on. Give at least one of tag, label, favorite.",
            GROUP + WAIT, readOnly = false) { a ->
            if (a.opt("tag") == null && a.opt("label") == null && !a.flag("favorite")) throw Cli.Failure(2, "say which syncs: \"tag\", \"label\" or \"favorite\"")
            a.group(wait = a.flag("wait"), command = "run")
        },
        Tool("run_all_syncs", "Run all syncs", "Starts every sync that is turned on.",
            listOf(WAIT), readOnly = false) { a -> Call("run", wait = a.flag("wait"), all = true) },
        Tool("set_sync_enabled", "Turn a sync on or off", "Turns a sync's schedule on or off (the sync itself is kept).",
            listOf(SYNC, Param("enabled", "boolean", "true to turn it on, false to turn it off.")), readOnly = false) { a ->
            val on = (a["enabled"] as? JsonPrimitive)?.booleanOrNull ?: throw Cli.Failure(2, "missing \"enabled\"")
            Call(if (on) "enable" else "disable", listOf(a.text("sync")))
        },
        Tool("set_sync_continues", "Continue after a daily limit", "Whether a sync stopped by a service's daily limit (its \"continues\") goes on by itself once the limit renews.",
            listOf(SYNC, Param("on", "boolean", "true to go on by itself, false to wait for the person.")), readOnly = false) { a ->
            val on = (a["on"] as? JsonPrimitive)?.booleanOrNull ?: throw Cli.Failure(2, "missing \"on\"")
            Call("continue", listOf(a.text("sync"), if (on) "on" else "off"))
        },
        Tool("list_services", "List services", "The music services added to Trackhop and whether each is connected.",
            emptyList(), readOnly = true) { Call("services") },
        Tool("list_playlists", "List playlists", "A service's playlists (and its liked songs), with their ids and sizes; with folders, the folders each is in too, where Trackhop can read them.",
            listOf(SERVICE, Param("folders", "boolean", "true: say the folders each playlist is in.", required = false)), readOnly = true) { a -> Call("playlists", listOf(a.text("service")), flags = if (a.opt("folders") == "true") setOf("folders") else emptySet()) },
        Tool("get_playlist_tracks", "Read a playlist", "A playlist's tracks: title, artists, album, duration and ISRC where known.",
            listOf(SERVICE, PLAYLIST), readOnly = true) { a -> Call("tracks", listOf(a.text("service"), a.text("playlist"))) },
        Tool("create_playlist", "Create a playlist", "A new, empty playlist on a service.",
            listOf(SERVICE, Param("name", "string", "The new playlist's name.")), readOnly = false) { a ->
            Call("create", listOf(a.text("service"), a.text("name")))
        },
        Tool("add_tracks", "Add tracks", "Finds tracks on the service and adds them to a playlist; says which were already there or not found.",
            listOf(SERVICE, PLAYLIST, TRACKS), readOnly = false) { a ->
            Call("add", listOf(a.text("service"), a.text("playlist")) + a.list("tracks"))
        },
        Tool("remove_tracks", "Remove tracks", "Removes tracks from a playlist on the service. Ask the user first: this changes their playlist.",
            listOf(SERVICE, PLAYLIST, TRACKS), readOnly = false, destructive = true) { a ->
            Call("remove", listOf(a.text("service"), a.text("playlist")) + a.list("tracks"))
        },
        Tool("backup_playlists", "Back up playlists", "Backs up every playlist of every connected service now, as files in Trackhop.",
            listOf(WAIT), readOnly = false) { a -> Call("backup", wait = a.flag("wait")) },
        Tool("create_sync", "Make a sync", "Makes a sync from a playlist (or a link to a public one) to a playlist; without target_playlist, a new playlist is made at the first run.",
            listOf(
                Param("source_service", "string", "The source's service, as list_services shows it."),
                Param("source_playlist", "string", "The source playlist's name or id (list_playlists), or a link to it."),
                Param("target_service", "string", "The destination's service."),
                Param("target_playlist", "string", "The destination playlist's name or id; leave out for a new playlist.", required = false),
                Param("profile", "string", "Start from this profile's options (list_sync_profiles), under those given here.", required = false),
                Param("allow_removals", "boolean", "With profile: true, only after the user said yes, lets the sync remove songs as the profile says.", required = false),
            ) + SYNC_OPTIONS, readOnly = false) { a ->
            Call("new", listOfNotNull(a.text("source_service"), a.text("source_playlist"), a.text("target_service"), a.opt("target_playlist")), values = a.syncValues() + a.values("profile"),
                flags = a.syncFlags() + setOfNotNull("allow-removals".takeIf { a.flag("allow_removals") && a.opt("profile") != null }), multi = a.syncMulti())
        },
        Tool("edit_sync", "Change a sync", "Changes a sync's name, timing, what it does with removals, matching rules, order, ratings, colour, label, tags or star, and whether it is two-way. Only what is given changes.",
            listOf(SYNC) + SYNC_OPTIONS, readOnly = false) { a -> Call("edit", listOf(a.text("sync")), values = a.syncValues(), flags = a.syncFlags(), multi = a.syncMulti()) },
        Tool("delete_sync", "Delete a sync", "Deletes a sync (its playlists stay as they are), by its whole name or its id: a part of a name is refused. Ask the user first. A sync that is part of a multi sync (\"multi\" in list_syncs) is refused: delete_multi_sync deletes the whole of it.",
            listOf(Param("sync", "string", "The sync's whole name or its id, as list_syncs shows them.")), readOnly = false, destructive = true) { a -> Call("delete", listOf(a.text("sync"))) },
        Tool("delete_multi_sync", "Delete a multi sync", "Deletes a multi sync (one playlist on several services) and all its syncs; every playlist stays as it is. Ask the user first.",
            listOf(Param("multi", "string", "The multi sync's id or whole name, as \"multi\" gives them in list_syncs.")), readOnly = false, destructive = true) { a -> Call("multi", listOf("delete", a.text("multi"))) },
        Tool("move_sync", "Move a sync in the list", "Moves a sync in the list (the order of Run all and of the widgets).",
            listOf(SYNC, Param("to", "string", "A position from 1, or up, down, top, bottom.")), readOnly = false) { a -> Call("move", listOf(a.text("sync"), a.text("to"))) },
        Tool("stop_sync", "Stop a running sync", "Stops a sync that is running now.", listOf(SYNC), readOnly = false) { a -> Call("stop", listOf(a.text("sync"))) },
        Tool("stop_all_syncs", "Stop all syncs", "Stops every sync that is running now; the ones that wait for their place do not start. What is written stays, and the next run goes on as usual.",
            emptyList(), readOnly = false) { Call("stop", all = true) },
        Tool("stop_multi_sync", "Stop a running multi sync", "Stops the whole run of a multi sync: the playlists at work stop, the ones that wait do not start. What is written stays, and the next run goes on as usual.",
            listOf(Param("multi", "string", "The multi sync's id or whole name, as \"multi\" gives them in list_syncs.")), readOnly = false) { a -> Call("multi", listOf("stop", a.text("multi"))) },
        Tool("pause_sync", "Pause a running sync", "Pauses a sync that is running now.", listOf(SYNC), readOnly = false) { a -> Call("pause", listOf(a.text("sync"))) },
        Tool("resume_sync", "Resume a paused sync", "Resumes a paused sync.", listOf(SYNC), readOnly = false) { a -> Call("resume", listOf(a.text("sync"))) },
        Tool("pause_multi_sync", "Pause a running multi sync", "Pauses the whole run of a multi sync: the playlists at work wait at their next step, and the ones that come after start paused.",
            listOf(Param("multi", "string", "The multi sync's id or whole name, as \"multi\" gives them in list_syncs.")), readOnly = false) { a -> Call("multi", listOf("pause", a.text("multi"))) },
        Tool("resume_multi_sync", "Resume a paused multi sync", "Lets a paused multi sync go on, whole.",
            listOf(Param("multi", "string", "The multi sync's id or whole name, as \"multi\" gives them in list_syncs.")), readOnly = false) { a -> Call("multi", listOf("resume", a.text("multi"))) },
        Tool("pause_all_syncs", "Pause all syncs", "Pauses every sync that is running or waiting for its place. A sync its schedule starts later is not held.", emptyList(), readOnly = false) { Call("pause", all = true) },
        Tool("resume_all_syncs", "Resume all syncs", "Lets every paused sync go on.", emptyList(), readOnly = false) { Call("resume", all = true) },
        Tool("preview_sync", "Preview a sync", "What a run of the sync would add, remove, not find and want checked now, without changing anything.",
            listOf(SYNC), readOnly = true) { a -> Call("preview", listOf(a.text("sync"))) },
        Tool("list_runs", "List runs", "The runs, newest first: every sync's, or one's.",
            listOf(SYNC.copy(required = false), Param("limit", "integer", "How many (default 50).", required = false), Param("offset", "integer", "From which (default 0).", required = false)), readOnly = true) { a ->
            Call("runs", listOfNotNull(a.opt("sync")), values = a.values("limit", "offset"))
        },
        Tool("get_run", "Read a run", "One run: the tracks it added, removed, could not find, wants checked, and its notes.",
            listOf(Param("run", "string", "The run's id, as list_runs shows it.")), readOnly = true) { a -> Call("report", listOf(a.text("run"))) },
        Tool("get_review", "Read a run's review", "The tracks a sync's run could not find, the matches to check and the tracks it removed, with their ids.",
            listOf(SYNC, RUN), readOnly = true) { a -> Call("review", listOf(a.text("sync")), values = a.values("run")) },
        Tool("review_tracks", "Review tracks", "Acts on a run's review: ignore tracks not found, keep or discard matches to check, pick the track for one not found, replace a match, or restore what the run removed. Ask the user first.",
            listOf(
                SYNC,
                Param("action", "string", "ignore, keep, discard, pick, replace, restore, together (take one of the review's proposals of one song that is several tracks) or not-together (never propose it again)."),
                Param("tracks", "array", "The songs: their ids from get_review, or [\"all\"]. One for pick and replace; for together and not-together the proposal's key; none for restore.", required = false),
                Param("choice", "string", "For pick and replace: the right track, as \"Artist - Title\", a link, or its id on the destination.", required = false),
                RUN,
            ), readOnly = false, destructive = true) { a ->
            val action = a.text("action")
            val rows = a.strings("tracks")
            val words = when (action) {
                "pick", "replace" -> rows.take(1) + listOfNotNull(a.opt("choice") ?: throw Cli.Failure(2, "missing \"choice\""))
                else -> rows
            }
            Call("review", listOf(a.text("sync"), action) + words, values = a.values("run"))
        },
        Tool("search_tracks", "Search a service", "Looks for a track on a service: the candidates with their ids and how well each matches.",
            listOf(SERVICE, Param("query", "string", "\"Artist - Title\", or a link from any service."), Param("limit", "integer", "How many (default 20).", required = false)), readOnly = true) { a ->
            Call("search", listOf(a.text("service"), a.text("query")), values = a.values("limit"))
        },
        Tool("convert_tracks", "Find tracks on another service", "The same tracks on another service, as a sync would match them: their ids there and how sure each match is.",
            listOf(SERVICE, TRACKS), readOnly = true) { a -> Call("convert", listOf(a.text("service")) + a.list("tracks")) },
        Tool("find_duplicates", "Find duplicates", "The tracks a playlist holds more than once.",
            listOf(SERVICE, PLAYLIST), readOnly = true) { a -> Call("duplicates", listOf(a.text("service"), a.text("playlist"))) },
        Tool("find_untagged_songs", "Songs without MusicBrainz tags", "The songs on the user's Navidrome, Jellyfin, Emby or Plex server whose files carry no MusicBrainz tags (a sync finds those by title only). Reads the whole library: it can take a while. Nothing is changed.",
            listOf(SERVICE.copy(required = false, description = "The server's name or id (list_services); left out when only one such server is connected.")), readOnly = true) { a -> Call("mbtags", listOfNotNull(a.opt("service"))) },
        Tool("find_new_releases", "New releases from a playlist's artists", "The albums, EPs and singles the artists of a playlist released lately (Deezer and MusicBrainz, cached a day per artist): artist, title, type, date and a link. A first search takes about a second per artist. Nothing is changed.",
            listOf(
                SERVICE, PLAYLIST,
                Param("days", "integer", "Released in the last 7, 30 (default) or 90 days.", required = false),
                Param("upcoming", "boolean", "Also what is announced for later.", required = false),
            ), readOnly = true) { a ->
            Call("releases", listOf(a.text("service"), a.text("playlist")), values = a.values("days"), flags = setOfNotNull("upcoming".takeIf { a.flag("upcoming") }))
        },
        Tool("list_missing_on_server", "Tracks missing on my server", "The tracks of the user's streaming playlists that their own server (Navidrome, Jellyfin, Emby, Plex, Lyrion, Mopidy) does not have, each once: artist, title, album, length, ISRC, MusicBrainz id where known, the syncs that miss each and when it was first seen. Made from the syncs' last runs: nothing is searched, downloaded or bought.",
            listOf(
                SYNC.copy(required = false, description = "Only what this sync misses (its name or id)."),
                SERVICE.copy(required = false, description = "Only tracks of syncs from or to this service (its id, e.g. spotify or jellyfin)."),
                Param("since", "string", "Only entries first seen since: 24h, 7d, 2w or a date like 2026-11-01.", required = false),
                Param("format", "string", "json (default), csv, simple (artist,title,album,length in seconds), m3u, text or lidarr (Lidarr's Custom List: artists with a MusicBrainz id, by ISRC or by exact name).", required = false),
                Param("albums", "boolean", "Grouped by album.", required = false),
                Param("everywhere", "boolean", "The tracks not found by every sync, on any service, not only the user's own server.", required = false),
                Param("on", "string", "Only the tracks missing on this target service (its id, e.g. spotify or tidal).", required = false),
            ), readOnly = true) { a -> Call("wanted", values = a.values("sync", "service", "since", "format") + listOfNotNull(a.opt("on")?.let { "missing-on" to it }), flags = setOfNotNull("albums".takeIf { a.flag("albums") }, "everywhere".takeIf { a.flag("everywhere") })) },
        Tool("send_missing_to_lidarr", "Send missing songs to Lidarr (preview)", "Preview, new: tell the user to check the result in Lidarr and to report any problem. Tells the user's OWN Lidarr to look for the single or album that holds each song missing on their server (list_missing_on_server), and nothing else: never an artist's whole discography. Each song is looked up on MusicBrainz; an artist Lidarr does not have is added with none of its albums, an artist it has is left as it is, and only that album is monitored and searched, once. Trackhop only passes the request on to the user's own Lidarr; what it does next is set up in Lidarr. It works only after the user saved Lidarr's address and API key on the Trackhop page (Tools > Missing on my server > Send to Lidarr). It changes the user's Lidarr: call it first with dryRun true, show the user what would be sent (artist, song and the album or single chosen), and send for real only if they agree. A call asks MusicBrainz for about 45 seconds at most and waits for Lidarr to set up new artists: songs left undone say so (deferred), and the same call again goes on. A song already sent is not sent again unless research is true. Answers the counts, one entry per song with its status (planned, monitored, already, unavailable, unmatched, deferred, failed) and the problems.",
            listOf(
                Param("dryRun", "boolean", "true: only list what would be sent; nothing changes and Lidarr is not asked. Default false: sends.", required = false),
                Param("research", "boolean", "true: search again the albums Lidarr already has monitored and the songs sent before.", required = false),
                SYNC.copy(required = false, description = "Only the songs this sync misses (its name or id)."),
            ), readOnly = false) { a ->
            Call("wanted", listOf("lidarr-send"), values = a.values("sync"), flags = setOfNotNull("dry-run".takeIf { a.flag("dryRun") || a.flag("dry_run") }, "research".takeIf { a.flag("research") }))
        },
        Tool("rescan_my_server", "Read my server's library again", "For the songs the user ticked as got in Missing on my server: their own server (Navidrome and the other Subsonic servers, Jellyfin, Emby, Plex) is asked to read its files again, then the syncs that missed those songs run and complete their playlists. Runs in the background; nothing is downloaded.",
            emptyList(), readOnly = false) { _ -> Call("wanted", listOf("rescan")) },
        Tool("find_concerts", "Concerts of a playlist's artists", "The upcoming concerts of the artists of a playlist in one country: date, city, venue and a link, from Ticketmaster and MusicBrainz, plus search links for the artists with no date found. Looked up only now (cached a day); can take a minute. Show the attribution line with the dates.",
            listOf(SERVICE, PLAYLIST, Param("country", "string", "Two-letter country code, e.g. IT or US (default: the server's).", required = false)), readOnly = true) { a ->
            Call("concerts", listOf(a.text("service"), a.text("playlist")), values = a.values("country"))
        },
        Tool("find_setlists", "Setlists of a playlist's artists", "The latest setlist.fm setlists of the artists of a playlist (up to 5 each): date, venue, city, the songs in order with encores, tapes and covers marked, and tracks ready for create_playlist/add_tracks to make one a playlist on any service. Looked up only now (cached a week); needs a setlist.fm key on the server. Show the attribution line (setlist.fm, with its link) with the setlists.",
            listOf(SERVICE, PLAYLIST), readOnly = true) { a ->
            Call("setlists", listOf(a.text("service"), a.text("playlist")))
        },
        Tool("find_records", "Records and merch of a playlist's artists", "For each artist of a playlist: their CDs, vinyl and cassettes on Discogs (with the server's Discogs token, copies for sale and the lowest price), the records (shopRecords, with their format) and the other merch on sale in their own shops (official Shopify shop, Bandcamp: title, type, price, picture, link), their official site, shop, Bandcamp and social pages from MusicBrainz, and search links on shops. Plain links only. Looked up only now (cached); can take a few minutes. Show the attribution line with the records.",
            listOf(SERVICE, PLAYLIST, Param("currency", "string", "Currency for prices: USD, EUR, GBP, JPY... (default: the server's).", required = false),
                Param("kind", "string", "What to look up: all (default), records (Discogs and the records in their shops) or merch (the shops' other goods only, no Discogs).", required = false)), readOnly = true) { a ->
            Call("records", listOf(a.text("service"), a.text("playlist")), values = a.values("currency", "kind"))
        },
        Tool("remove_duplicates", "Remove duplicates", "Removes a playlist's extra copies (the first of each stays). Ask the user first.",
            listOf(SERVICE, PLAYLIST, WAIT), readOnly = false, destructive = true) { a ->
            Call("duplicates", listOf(a.text("service"), a.text("playlist")), wait = a.flag("wait"), flags = setOf("remove"))
        },
        Tool("export_playlist", "Export a playlist", "A playlist as a file's text: csv, m3u, xspf, jspf, wpl, zpl, txt or json for Soundiiz (opml for followed podcasts).",
            listOf(SERVICE, PLAYLIST, Param("format", "string", "csv (default), m3u, xspf, jspf, txt, or opml for followed podcasts.", required = false)), readOnly = true) { a ->
            Call("export", listOf(a.text("service"), a.text("playlist")), values = a.values("format"))
        },
        Tool("list_files", "List playlist files", "The File playlists kept in Trackhop (imported files and backups).", emptyList(), readOnly = true) { Call("files") },
        Tool("delete_files", "Delete playlist files", "Deletes File playlists. Ask the user first.",
            listOf(Param("files", "array", "The files' names, as list_files shows them.")), readOnly = false, destructive = true) { a ->
            Call("files", listOf("rm") + a.list("files"))
        },
        Tool("get_file_patterns", "Read the name patterns", "How track names in imported files are read: the layout and the user's own patterns.", emptyList(), readOnly = true) { Call("patterns") },
        Tool("set_file_patterns", "Set the name patterns", "Sets the user's own patterns for names in imported files, e.g. {artist}/{album}/{track} {title}; they are tried in order.",
            listOf(Param("patterns", "array", "The patterns, one per entry.")), readOnly = false) { a -> Call("patterns", listOf("set") + a.list("patterns")) },
        Tool("try_file_patterns", "Try name patterns", "Reads a line or a path from a playlist file with the saved patterns, or with the ones given; saves nothing.",
            listOf(Param("sample", "string", "A line or a path from a playlist file."), Param("patterns", "array", "Patterns to try instead of the saved ones.", required = false)), readOnly = true) { a ->
            Call("patterns", listOf("try", a.text("sample")), multi = mapOf("pattern" to a.strings("patterns")).filterValues { it.isNotEmpty() })
        },
        Tool("get_stats", "Read the numbers", "What the syncs did: tracks moved, time saved, busiest route, biggest playlist, top artists.", emptyList(), readOnly = true) { Call("stats") },
        Tool("get_sync_statistics", "Read the sync statistics", "The syncs over time, from the run history this server keeps (up to a year): each day's runs (each week's beyond 92 days) that ended well, failed or had nothing to do, the tracks added and removed, the share of tracks not found as of each day; each sync's runs, failures, last error and what it does not find now; the syncs that fail most (failing) and the last backup. For \"which of my syncs failed most this month?\" or \"is the not-found rate going down?\".",
            listOf(
                Param("days", "integer", "How many days back: 7, 30 (the default), 90, 365, or any up to 366.", required = false),
                SYNC.copy(required = false, description = "Only this sync (its name or id)."),
            ), readOnly = true) { a -> Call("statistics", values = a.values("days", "sync")) },
        Tool("get_settings", "Read the settings", "The settings Trackhop's page offers.", emptyList(), readOnly = true) { Call("settings") },
        Tool("change_setting", "Change a setting", "Changes one setting: theme (system, light, dark), hopbackNotice (true: a notice once a month that last month's Hopback can be made; off by default), backupSchedule (manual, daily, weekly), backupFolder, backupKeepDays (days the copies there are kept; 0 for ever), wantedFolder (a folder of the server where the missing-on-my-server list is kept up to date; empty stops it), wantedFolderFormats (csv, m3u, text, json, lidarr, split by commas), wantedFolderPerSync (true, false), gamesFolder (a folder of the server for the osu! and Beat Saber playlists; empty stops it), watchedFolder (a folder of the server whose playlist files become File playlists and update them when they change; only read), updatesCheck (true, false), edition (any, original, deluxe: which edition of an album a sync takes among tracks that are the same recording), media (any, song, video: the same on YouTube), openOn (the service music links open on: spotify, tidal…; off for none), siteNotices (true, false: notices from Trackhop about a service that changed, from a small file on GitHub), replaceStars (service ids of Plex accounts, split by commas, whose own star ratings a sync that copies stars may change; empty: none; ask the user first), lidarrQualityProfile, lidarrMetadataProfile and lidarrRootFolder (names or a path of Lidarr; empty: Lidarr's first), lidarrAutoSend (true, false: send new missing songs to Lidarr after each sync; needs the address and the API key, which the user saves on the page). backupFolder, wantedFolder, gamesFolder and watchedFolder: only inside foldersBase of get_settings, and not at all without one (the user chooses them on the page); empty always stops.",
            listOf(Param("key", "string", "The setting's name."), Param("value", "string", "Its new value.")), readOnly = false) { a ->
            // Lidarr's API key is a secret the user types on the page (or the command line): it never goes through an assistant.
            if (a.text("key").equals("lidarrApiKey", ignoreCase = true)) throw Cli.Failure(2, "The Lidarr API key is not set through an assistant: the user saves it on the Trackhop page (Tools > Missing on my server > Send to Lidarr) or with \"trackhop settings set lidarrApiKey ...\".")
            // Nor its address: where the list of missing songs goes is the user's choice.
            if (a.text("key").equals("lidarrUrl", ignoreCase = true)) throw Cli.Failure(2, "The address of Lidarr is not set through an assistant: the user saves it on the Trackhop page (Tools > Missing on my server > Send to Lidarr).")
            // Empty is a value here: it stops what the setting does.
            Call("settings", listOf("set", a.text("key"), (a["value"] as? JsonPrimitive)?.contentOrNull?.trim() ?: a.text("value")))
        },
        Tool("list_notification_channels", "List notification channels", "The channels Trackhop tells about syncs (their tokens masked).", emptyList(), readOnly = true) { Call("notify") },
        Tool("test_notification", "Send a test notification", "Sends a test message through a channel.",
            listOf(Param("channel", "string", "The channel's name or id.")), readOnly = false) { a -> Call("notify", listOf("test", a.text("channel"))) },
        Tool("get_crowded_syncs", "Find crowded schedules", "Whether many syncs reach one service at about the same time (the service can take it for unusual traffic and turn some away): the service, the time and the syncs.",
            emptyList(), readOnly = true) { Call("crowded") },
        Tool("spread_syncs", "Spread crowded syncs", "New times for the crowded syncs: the first keeps its time, each next one starts a little later; days and frequency stay. Without apply only shows them: show the user, and only if they agree call again with apply.",
            listOf(Param("apply", "boolean", "true: save the new times. Default false: only show them.", required = false)), readOnly = false) { a ->
            Call("spread", flags = setOfNotNull("apply".takeIf { a.flag("apply") }))
        },
        Tool("get_diagnostics", "Read the diagnostics", "Trackhop's technical report: version, system, services, syncs, the last runs and the log since a time, without the keys, addresses and account names it recognizes. Read it to explain an error to the user. Names of syncs, playlists and tracks are left out unless names is true.",
            DIAG, readOnly = true) { a -> Call("diagnostics", values = a.values("since"), flags = setOfNotNull("names".takeIf { a.flag("names") })) },
        Tool("prepare_issue", "Prepare a GitHub issue", "A GitHub issue made ready for the user, never sent: its title, its text with the diagnostics, and a link that opens it prefilled. When the same error is already reported, suggestion says what to do instead: comment (open issue), update (fixed in a newer version) or comment_closed. Show the user the text and the link; they send it. With a GitHub tool of the user's own, create it only after they confirm.",
            DIAG + listOf(
                Param("title", "string", "The issue's title; left out, one from the version and the error.", required = false),
                Param("description", "string", "What happened and what the user expected, in their words.", required = false),
            ), readOnly = true) { a -> Call("report", values = a.values("since", "title", "description"), flags = setOfNotNull("names".takeIf { a.flag("names") })) },
        Tool("list_tasks", "List background tasks", "Backups and other long tasks, running or ended in the last hour.", emptyList(), readOnly = true) { Call("tasks") },
        Tool("get_task", "Read a background task", "One background task: its progress, whether it is done, its error.",
            listOf(Param("task", "string", "The task's id.")), readOnly = true) { a -> Call("task", listOf(a.text("task"))) },
    )

    private fun JsonObject.syncValues() = values("name", "schedule", "every", "at", "days", "changes", "color", "label", "strictness", "explicit", "edition", "media", "blocklist") +
        listOfNotNull(opt("use_schedule")?.let { "use-schedule" to it }, opt("ai_filter")?.let { "ai-filter" to it })
    private fun JsonObject.syncFlags() = setOfNotNull(
        (this["favorite"] as? JsonPrimitive)?.booleanOrNull?.let { if (it) "favorite" else "unfavorite" },
        (this["two_way"] as? JsonPrimitive)?.booleanOrNull?.let { if (it) "two-way" else "one-way" },
        (this["two_way_removals"] as? JsonPrimitive)?.booleanOrNull?.let { if (it) "two-way-removals" else "no-two-way-removals" },
    ) + SWITCHES.mapNotNull { k -> (this[k] as? JsonPrimitive)?.booleanOrNull?.let { on -> (if (on) "" else "no-") + k.replace('_', '-') } }

    /** The yes/no arguments of a sync that the command line has as --name and --no-name. */
    private val SWITCHES = listOf("follows", "explicit_only", "same_album", "studio_only", "artist_names_differ", "keep_order", "copy_cover", "own_files", "follow_description", "copy_ratings", "copy_computed_ratings")

    private fun JsonObject.syncMulti() = listOfNotNull(
        opt("tags")?.parts()?.takeIf { it.isNotEmpty() }?.let { "tag" to it },
        opt("untag")?.parts()?.takeIf { it.isNotEmpty() }?.let { "untag" to it },
    ).toMap()

    private fun schema(t: Tool) = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            t.params.forEach { p ->
                putJsonObject(p.name) {
                    put("type", p.type)
                    put("description", p.description)
                    if (p.type == "array") putJsonObject("items") { put("type", "string") }
                }
            }
        }
        putJsonArray("required") { t.params.filter { it.required }.forEach { add(it.name) } }
        put("additionalProperties", false)
    }

    private fun toolList(scopes: Set<String>?) = buildJsonObject {
        putJsonArray("tools") {
            TOOLS.filter { Scopes.allowsTool(scopes, it.name) }.forEach { t ->
                add(buildJsonObject {
                    put("name", t.name)
                    put("title", t.title)
                    put("description", t.description)
                    put("inputSchema", schema(t))
                    putJsonObject("annotations") {
                        put("title", t.title)
                        put("readOnlyHint", t.readOnly)
                        if (!t.readOnly) put("destructiveHint", t.destructive)
                        put("openWorldHint", true)
                    }
                })
            }
        }
    }

    /** The settings that are a folder of the server. */
    internal val FOLDERS = listOf("backupFolder", "wantedFolder", "gamesFolder", "watchedFolder")

    /**
     * [call] when it points Trackhop at a folder of the server, or null for every other. What an assistant reads may tell it what to
     * do: it chooses only in the place whoever runs the server set for that (the API checks that it is in there), else nothing.
     */
    private fun folder(api: Cli.Client, call: Call): Pair<Boolean, String>? {
        if (call.command != "settings" || call.params.firstOrNull() != "set") return null
        val key = FOLDERS.firstOrNull { it.equals(call.params.getOrNull(1), ignoreCase = true) } ?: return null
        val folder = call.params.drop(2).joinToString(" ").trim()
        // Empty: to stop, which points nowhere.
        if (folder.isEmpty()) return null
        if ((api.get("settings") as? JsonObject)?.get("foldersBase") == null)
            return false to "Folders of the server are not chosen through an assistant: the user chooses them on the Trackhop page. With ${WatchedFolderServer.BASE} set on the server, a folder in there can be chosen here too."
        return true to api.send("PATCH", "settings?inBase=true", buildJsonObject { put(key, folder) }).toString()
    }

    /** Runs [call] through the command line's commands against [api]: its JSON output, or why it failed. */
    fun run(api: Cli.Client, call: Call): Pair<Boolean, String> {
        val buffer = ByteArrayOutputStream()
        val out = PrintStream(buffer, true, Charsets.UTF_8)
        return try {
            folder(api, call)?.let { return it }
            val code = CliCommands(api, out, asJson = true).run(call.command, call.params, call.opts)
            val text = buffer.toString(Charsets.UTF_8).trim().ifEmpty { "{}" }.let { if ("<svg" in it) withoutDrawings(it) else it }
            (code == 0) to text
        } catch (f: Cli.Failure) {
            false to (f.message ?: "failed")
        }
    }

    /** A link's QR code is a picture for eyes: thousands of characters that say nothing to an assistant. */
    private fun withoutDrawings(json: String): String {
        fun of(e: JsonElement): JsonElement = when (e) {
            is JsonObject -> JsonObject(e.filterKeys { it != "qr" }.mapValues { of(it.value) })
            is JsonArray -> JsonArray(e.map(::of))
            else -> e
        }
        return runCatching { of(Json.parseToJsonElement(json)).toString() }.getOrDefault(json)
    }

    private fun result(ok: Boolean, text: String) = buildJsonObject {
        val shown = if (text.length > MAX_TEXT) text.take(MAX_TEXT) + "\n… (cut: ${text.length} characters in all; ask for less, e.g. one playlist)" else text
        putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", shown) }) }
        put("isError", !ok)
    }

    private fun error(id: JsonElement?, code: Int, message: String) = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id ?: JsonNull)
        putJsonObject("error") { put("code", code); put("message", message) }
    }

    private fun reply(id: JsonElement?, result: JsonObject) = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id ?: JsonNull)
        put("result", result)
    }

    /**
     * Answers one JSON-RPC message; null for a notification (no id), which gets no answer.
     * [api] is asked for the client to the running Trackhop only when a tool is called. [scopes]: what
     * the caller may do (Scopes.kt), null for everything; the tools beyond it are neither listed nor
     * run (the API refuses their calls too).
     */
    fun handle(message: JsonElement, version: String, scopes: Set<String>? = null, api: () -> Cli.Client): JsonObject? {
        val m = message as? JsonObject ?: return error(null, -32600, "Invalid request")
        val id = m["id"]
        val method = (m["method"] as? JsonPrimitive)?.contentOrNull ?: return if (id == null) null else error(id, -32600, "Invalid request")
        if (id == null || id is JsonNull) return null
        val params = m["params"] as? JsonObject ?: JsonObject(emptyMap())
        return when (method) {
            "initialize" -> {
                val asked = (params["protocolVersion"] as? JsonPrimitive)?.contentOrNull
                reply(id, buildJsonObject {
                    put("protocolVersion", asked?.takeIf { it in VERSIONS } ?: VERSIONS.first())
                    putJsonObject("capabilities") { putJsonObject("tools") { put("listChanged", false) } }
                    putJsonObject("serverInfo") { put("name", "trackhop"); put("title", "Trackhop"); put("version", version) }
                    put("instructions", "Trackhop keeps music playlists in sync between services (Spotify, YouTube Music, Apple Music, TIDAL, Deezer, Jellyfin, Plex and more). " +
                        "Use list_syncs and list_services first to learn the names. Ask the user before remove_tracks or before running many syncs.")
                })
            }
            "ping" -> reply(id, JsonObject(emptyMap()))
            "tools/list" -> reply(id, toolList(scopes))
            "tools/call" -> {
                val name = (params["name"] as? JsonPrimitive)?.contentOrNull ?: return error(id, -32602, "Missing tool name")
                val tool = TOOLS.firstOrNull { it.name == name } ?: return error(id, -32602, "Unknown tool: $name")
                if (!Scopes.allowsTool(scopes, tool.name)) return reply(id, result(false, Scopes.toolRefusal(tool.name)))
                val args = params["arguments"] as? JsonObject ?: JsonObject(emptyMap())
                // Whatever an argument holds, the answer is a result the assistant can read and correct: never the end of the server.
                val call = try { tool.command(args) } catch (f: Cli.Failure) { return reply(id, result(false, f.message ?: "wrong arguments")) }
                    catch (e: Exception) { return reply(id, result(false, "wrong arguments: ${e.message ?: e.javaClass.simpleName}")) }
                val (ok, text) = try { run(api(), call) } catch (f: Cli.Failure) { false to (f.message ?: "failed") }
                    catch (e: Exception) { false to "failed: ${e.message ?: e.javaClass.simpleName}" }
                reply(id, result(ok, text))
            }
            else -> error(id, -32601, "Method not found: $method")
        }
    }

    /** A message, or a batch of them: the answers (one array for a batch), or null when none is due. */
    fun handleAny(text: String, version: String, scopes: Set<String>? = null, api: () -> Cli.Client): JsonElement? {
        val parsed = runCatching { Json.parseToJsonElement(text) }.getOrElse { return error(null, -32700, "Parse error") }
        return if (parsed is JsonArray) {
            parsed.mapNotNull { handle(it, version, scopes, api) }.takeIf { it.isNotEmpty() }?.let { JsonArray(it) }
        } else handle(parsed, version, scopes, api)
    }

    /** `trackhop mcp`: one JSON-RPC message per line on [input], each answer as one line on [output]. */
    fun serveStdio(input: BufferedReader, output: PrintStream, version: String, api: () -> Cli.Client) {
        // Connected once, at the first tool call: an assistant may start the server before Trackhop.
        var client: Cli.Client? = null
        val lazyApi = { client ?: api().also { client = it } }
        while (true) {
            val line = input.readLine() ?: return
            if (line.isBlank()) continue
            val answer = (try { handleAny(line, version, null, lazyApi) } catch (e: Exception) { error(null, -32603, "Internal error: ${e.message ?: e.javaClass.simpleName}") }) ?: continue
            output.println(answer.toString())
            output.flush()
        }
    }

    /** For tests and the docs: the tools' names. */
    val toolNames: List<String> get() = TOOLS.map { it.name }

    /** The arguments a tool call turns into, for tests. */
    internal fun callFor(tool: String, args: JsonObject): Call = TOOLS.first { it.name == tool }.command(args)
}
