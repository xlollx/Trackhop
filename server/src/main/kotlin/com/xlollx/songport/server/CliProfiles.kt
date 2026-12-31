package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.net.URLEncoder

/** trackhop sync-profiles: sets of a sync's options kept under a name (ProfilesApi.kt). */
internal class CliProfiles(private val c: CliCommands) {
    companion object {
        /** Why syncs keep their own for an option (keepOwnWhy of the API), in words. */
        private val WHY = mapOf(
            "multi" to "part of a multi sync or a shared playlist", "radio" to "radio syncs have rules of their own", "two_way" to "two-way syncs have their own switch",
            "archive" to "archives never remove or reorder", "no_mirror" to "it only counts with mirrored removals", "order" to "the destination cannot be put in order",
            "cover" to "the destination takes no cover", "stars" to "not a playlist file going to a server that takes stars",
        )
        private const val OPTIONS = "[--every MINUTES] [--at HH:MM] [--days mon,fri] [--use-schedule NAME] [--changes add|mirror|archive] [--follows|--no-follows]\n" +
            "                [--keep-order|--no-keep-order] [--strictness loose|normal|strict] [--explicit either|explicit|clean] [--explicit-only|--no-explicit-only]\n" +
            "                [--same-album|--no-same-album] [--studio-only|--no-studio-only] [--artist-names-differ|--no-artist-names-differ]\n" +
            "                [--blocklist follow|always|never] [--ai-filter follow|always|never] [--copy-cover|--no-copy-cover] [--ratings off|own|all]"
        val command = Cli.Cmd("sync-profiles", "Syncs", listOf(
            "sync-profiles",
            "sync-profiles show <profile>",
            "sync-profiles add <name> [--from-sync SYNC] $OPTIONS",
            "sync-profiles edit <profile> [--name NAME] [--leave OPTION,OPTION] [the options of add]",
            "sync-profiles rm <profile>",
            "sync-profiles apply <profile> <sync>... [--dry-run] [--allow-removals]",
        ), "profiles for syncs: sets of options kept under a name, to give to any sync",
            "A profile holds only the options you give it: a sync that takes it keeps its own for the rest. Never a playlist, a service or an account.\n" +
                "apply makes a copy: a profile changed or deleted later changes no sync. It says what changes and on how many syncs (--dry-run: only says it).\n" +
                "What would let a sync remove songs is named and left out, unless you add --allow-removals. --leave takes options out of a profile, by\n" +
                "their API names: timing, changes, follows, keepOrder, strictness, explicit, sameAlbum, studioOnly, artistsDiffer, blocklist, aiFilter, copyCover, ratings.\n" +
                "A new sync starts from one with trackhop new … --profile NAME (and --allow-removals).",
            listOf("show", "add", "edit", "rm", "apply"))
        val valued = setOf("from-sync", "leave", "profile")
        val flags = setOf("allow-removals")
        private val pretty = Json { prettyPrint = true }
        private val SWITCHES = listOf("follows" to "follows", "keep-order" to "keepOrder", "explicit-only" to "explicitOnly", "same-album" to "sameAlbum", "studio-only" to "studioOnly", "artist-names-differ" to "artistsDiffer", "copy-cover" to "copyCover")
    }

    private val api get() = c.api
    private val out get() = c.out
    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.n(k: String) = (this[k] as? JsonPrimitive)?.intOrNull ?: 0
    private fun JsonObject.list(k: String) = (this[k] as? JsonArray).orEmpty().map { it.jsonObject }
    private fun usage(line: String): Nothing = throw Cli.Failure(2, "usage: trackhop sync-profiles $line")

    private fun fields(o: Cli.Opts, name: String?) = buildJsonObject {
        // First what is taken out, so that an option given too wins.
        o.value("leave")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.forEach { put(if (it == "timing") "every" else it, JsonNull) }
        (name ?: o.value("name"))?.let { put("name", it) }
        o.value("from-sync")?.let { put("sync", c.sync(it).s("id")) }
        o.value("every")?.let { put("every", it.toIntOrNull() ?: throw Cli.Failure(2, "--every takes minutes, e.g. 1440")) }
        o.value("at")?.let { put("at", it) }
        o.value("days")?.let { d -> put("days", JsonArray(d.split(',').filter { it.isNotBlank() }.map { JsonPrimitive(c.day(it)) })) }
        o.value("use-schedule")?.let { put("savedSchedule", it) }
        for ((flag, key) in SWITCHES) {
            if (o.has(flag) && o.has("no-$flag")) throw Cli.Failure(2, "--$flag and --no-$flag together: pick one")
            if (o.has(flag)) put(key, true) else if (o.has("no-$flag")) put(key, false)
        }
        for ((option, key) in listOf("changes" to "changes", "strictness" to "strictness", "explicit" to "explicit", "blocklist" to "blocklist", "ai-filter" to "aiFilter", "ratings" to "ratings")) o.value(option)?.let { put(key, it) }
    }

    private fun show(p: JsonObject) {
        out.println("${p.s("name")}  (${p.s("id")})${if ((p["canRemove"] as? JsonPrimitive)?.booleanOrNull == true) "  can remove songs" else ""}")
        out.println("  " + p.filterKeys { it !in setOf("id", "name", "canRemove") }.entries.joinToString(", ") { (k, v) -> "$k: " + ((v as? JsonPrimitive)?.contentOrNull ?: (v as JsonArray).joinToString(" ") { it.toString() }) })
    }

    fun run(p: List<String>, o: Cli.Opts): Int {
        val name = p.drop(1).joinToString(" ")
        val r: JsonElement = when (p.firstOrNull()) {
            null -> api.get("profiles").also { l ->
                if (!c.asJson) { val all = (l as JsonArray).map { it.jsonObject }; if (all.isEmpty()) out.println("No profile yet: trackhop sync-profiles add <name> --from-sync <sync>"); all.forEach(::show); return 0 }
            }
            "show" -> api.get("profiles/${enc(name.ifBlank { usage("show <profile>") })}")
            "add" -> api.post("profiles", fields(o, name.ifBlank { usage("add <name> [--from-sync SYNC] [options]") }))
            "edit" -> api.send("PATCH", "profiles/${enc(name.ifBlank { usage("edit <profile> [options]") })}", fields(o, null))
            "rm", "delete" -> api.send("DELETE", "profiles/${enc(name.ifBlank { usage("rm <profile>") })}").also { if (!c.asJson) { out.println("Deleted. The syncs it was given to keep their options."); return 0 } }
            "apply" -> return apply(p.drop(1), o)
            else -> usage("[show|add|edit|rm|apply]")
        }
        if (c.asJson) out.println(pretty.encodeToString(JsonElement.serializer(), r)) else show(r.jsonObject)
        return 0
    }

    private fun apply(p: List<String>, o: Cli.Opts): Int {
        if (p.size < 2) usage("apply <profile> <sync>... [--dry-run] [--allow-removals]")
        val r = api.post("profiles/${enc(p[0])}/apply", buildJsonObject {
            put("syncs", JsonArray(p.drop(1).map { JsonPrimitive(c.sync(it).s("id")) }))
            if (o.has("allow-removals")) put("removals", true)
            if (o.has("dry-run")) put("dryRun", true)
        }).jsonObject
        if (c.asJson) { out.println(pretty.encodeToString(JsonElement.serializer(), r)); return 0 }
        val n = (r["changed"] as? JsonArray).orEmpty().size
        out.println(if ((r["applied"] as? JsonPrimitive)?.booleanOrNull == true) "$n of ${r.n("syncs")} syncs changed." else "$n of ${r.n("syncs")} syncs would change. Nothing was saved.")
        r.list("options").forEach { x ->
            out.println("  ${x.s("option")}: " + listOf("changes" to "change", "waits" to "wait for your yes", "same" to "already so", "keepOwn" to "keep their own").filter { x.n(it.first) > 0 }.joinToString(", ") { "${x.n(it.first)} ${it.second}" } +
                ((x["keepOwnWhy"] as? JsonObject)?.keys.orEmpty().joinToString("; ") { WHY[it] ?: it }.ifEmpty { null }?.let { " ($it)" } ?: ""))
        }
        val yes = o.has("allow-removals")
        fun names(k: String) = r.list(k).joinToString(", ") { it.s("name") }
        if (r.list("startRemoving").isNotEmpty()) out.println("${if (yes) "Remove songs from now on" else "Would start to remove songs"}: ${names("startRemoving")}")
        if (r.list("removeWithoutAsking").isNotEmpty()) out.println("${if (yes) "Make big removals without asking from now on" else "Would make big removals without asking"}: ${names("removeWithoutAsking")}")
        if (r.s("note").isNotEmpty()) out.println("Their removals were left out: add --allow-removals to let them.")
        return 0
    }
}
