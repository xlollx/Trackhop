package com.xlollx.songport.server

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** The MCP tools of the profiles for syncs, each a command of [CliProfiles]. */
internal object McpProfiles {
    private fun JsonObject.opt(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    private fun JsonObject.need(key: String): String = opt(key) ?: throw Cli.Failure(2, "missing \"$key\"")
    private fun JsonObject.flag(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

    private val PROFILE = Mcp.Param("profile", "string", "The profile's name or id, as list_sync_profiles shows them.")
    private val VALUES = listOf(
        Mcp.Param("every", "integer", "Minutes between runs: 0 (only by hand) or 60 to 10080 (1440 daily).", required = false),
        Mcp.Param("at", "string", "For daily and weekly: the time, HH:MM.", required = false),
        Mcp.Param("days", "string", "Days of the week, e.g. \"mon,fri\".", required = false),
        Mcp.Param("use_schedule", "string", "Instead of every: a saved schedule's name or id (list_schedules).", required = false),
        Mcp.Param("changes", "string", "add (only add), mirror (also remove what leaves the source) or archive (keep every track ever seen).", required = false),
        Mcp.Param("strictness", "string", "loose, normal or strict.", required = false),
        Mcp.Param("explicit", "string", "either, explicit or clean.", required = false),
        Mcp.Param("blocklist", "string", "follow (as the settings say), always or never.", required = false),
        Mcp.Param("ai_filter", "string", "Known AI artists: follow (as the settings say), always or never.", required = false),
        Mcp.Param("ratings", "string", "Star ratings of a playlist file: off, own (set by hand) or all (and those derived from the album).", required = false),
    )
    private val SWITCHES = listOf(
        Mcp.Param("follows", "boolean", "The source renews itself: big removals need no confirmation.", required = false),
        Mcp.Param("keep_order", "boolean", "The destination keeps the source's order.", required = false),
        Mcp.Param("explicit_only", "boolean", "With explicit: only that version, never the other.", required = false),
        Mcp.Param("same_album", "boolean", "Only a match from the same album.", required = false),
        Mcp.Param("studio_only", "boolean", "Only studio versions.", required = false),
        Mcp.Param("artist_names_differ", "boolean", "The artists' names can be written differently.", required = false),
        Mcp.Param("copy_cover", "boolean", "The source's cover goes to the destination.", required = false),
    )

    val tools: List<Mcp.Tool> = listOf(
        Mcp.Tool("list_sync_profiles", "List the profiles for syncs", "The profiles: sets of a sync's options kept under a name, each with only the options it holds. can remove songs: it would let a sync remove songs.",
            emptyList(), readOnly = true) { Mcp.Call("sync-profiles") },
        Mcp.Tool("save_sync_profile", "Save a profile for syncs", "Makes a profile, from the options given or from a sync's (from_sync), or changes the one named in profile. What is not given is not part of it: each sync keeps its own. No sync changes. A profile never holds a playlist, a service or an account.",
            listOf(Mcp.Param("name", "string", "The profile's name (for one there is already: its new name).", required = false), Mcp.Param("profile", "string", "The profile to change, by its name or id; left out: a new one.", required = false),
                Mcp.Param("from_sync", "string", "A new one from this sync's options (its name or id).", required = false)) + VALUES + SWITCHES +
                Mcp.Param("leave", "string", "Options to take out of the profile, by commas: timing, changes, follows, keepOrder, strictness, explicit, sameAlbum, studioOnly, artistsDiffer, blocklist, aiFilter, copyCover, ratings.", required = false), readOnly = false) { a ->
            val values = (VALUES.map { it.name } + "leave").mapNotNull { k -> a.opt(k)?.let { k.replace('_', '-') to it } }.toMap() + listOfNotNull(a.opt("from_sync")?.let { "from-sync" to it })
            val flags = SWITCHES.mapNotNull { s -> a.flag(s.name)?.let { on -> (if (on) "" else "no-") + s.name.replace('_', '-') } }.toSet()
            val old = a.opt("profile")
            if (old == null) Mcp.Call("sync-profiles", listOf("add", a.need("name")), values = values, flags = flags)
            else Mcp.Call("sync-profiles", listOf("edit", old), values = values + listOfNotNull(a.opt("name")?.let { "name" to it }), flags = flags)
        },
        Mcp.Tool("delete_sync_profile", "Delete a profile for syncs", "Deletes a profile; the syncs it was given to keep their options. Ask the user first.", listOf(PROFILE), readOnly = false, destructive = true) { a -> Mcp.Call("sync-profiles", listOf("rm", a.need("profile"))) },
        Mcp.Tool("apply_sync_profile", "Give a profile to syncs", "Copies a profile's options onto some syncs. First call it with dry_run, and tell the user what changes and on how many syncs. startRemoving and removeWithoutAsking name the syncs it would let remove songs: that part is left out unless allow_removals is true, which needs the user's own yes to those names.",
            listOf(PROFILE, Mcp.Param("syncs", "array", "The syncs' names or ids."), Mcp.Param("dry_run", "boolean", "true: only say what would change.", required = false),
                Mcp.Param("allow_removals", "boolean", "true, only after the user said yes: let the named syncs remove songs.", required = false)), readOnly = false, destructive = true) { a ->
            val syncs = (a["syncs"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty().ifEmpty { throw Cli.Failure(2, "missing \"syncs\"") }
            Mcp.Call("sync-profiles", listOf("apply", a.need("profile")) + syncs, flags = setOfNotNull("dry-run".takeIf { a.flag("dry_run") == true }, "allow-removals".takeIf { a.flag("allow_removals") == true }))
        },
    )
}
