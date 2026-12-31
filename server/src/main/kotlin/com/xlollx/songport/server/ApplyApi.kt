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
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File

/** The whole set-up in one file ([Apply], [SetupExport]): POST /apply, GET /export-config, the commands and the assistants' tools. */

private fun stepJson(s: Apply.Step) = buildJsonObject {
    put("kind", s.kind); put("name", s.name); put("action", s.action.name.lowercase())
    if (s.line > 0) put("line", s.line)
    if (s.changes.isNotEmpty()) put("changes", JsonArray(s.changes.map { c -> buildJsonObject { put("field", c.field); put("from", c.from ?: JsonNull); put("to", c.to ?: JsonNull) } }))
    if (s.notes.isNotEmpty()) put("notes", JsonArray(s.notes.map { JsonPrimitive(it) }))
    if (s.madeByFile) put("madeByFile", true)
}

internal fun Web.apiApply(method: String, rest: List<String>, query: Map<String, String>, body: () -> JsonObject?, send: (String) -> Unit, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest == listOf("export-config")) {
        if (method != "GET") return true.also { error(405, "GET.") }
        val only = query["only"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        (only - SetupWords.SECTIONS.drop(1).toSet()).firstOrNull()?.let { return true.also { _ -> error(400, "\"only\" has no $it: it is some of ${SetupWords.SECTIONS.drop(1).joinToString(", ")}, split by commas.") } }
        send(SetupExport.text(this, only))
        return true
    }
    if (rest != listOf("apply")) return false
    if (method != "POST") return true.also { error(405, "POST.") }
    val b = body() ?: return true.also { error(400, "Send JSON: {\"file\": \"<the file's text>\", \"dryRun\"?: true, \"prune\"?: true, \"yes\"?: true}.") }
    val text = (b["file"] as? JsonPrimitive)?.contentOrNull ?: return true.also { error(400, "\"file\" is needed: the text of the file, YAML or JSON.") }
    val secrets = (b["secrets"] as? JsonObject).orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }.toMap()
    val dry = b.flag("dryRun") == true
    val prune = b.flag("prune") == true
    fun answer(code: Int, plan: List<Apply.Step>, applied: Boolean, why: String? = null, done: List<Apply.Step> = emptyList()) = json(code, buildJsonObject {
        why?.let { put("error", it) }
        put("applied", applied)
        Apply.Action.entries.forEach { a -> put(a.name.lowercase(), plan.count { it.action == a }) }
        put("items", JsonArray(plan.map(::stepJson)))
        if (code == 502) put("done", JsonArray(done.map(::stepJson)))
    })
    try {
        Apply.with(this, text, secrets, prune) { a, plan ->
            val deletes = plan.filter { it.action == Apply.Action.DELETE }
            when {
                dry -> answer(200, plan, false)
                deletes.isNotEmpty() && b.flag("yes") != true ->
                    answer(409, plan, false, "Nothing was changed: this would delete ${deletes.size} (${deletes.joinToString(", ") { "${it.kind} ${it.name}" }}). Send \"yes\": true once the person has said yes.")
                else -> { a.run(plan, removals = true); answer(200, plan, true) }
            }
        }
    } catch (e: Apply.Problems) {
        json(400, buildJsonObject {
            put("error", "${e.message}\nNothing was applied.")
            put("problems", JsonArray(e.all.map { w -> buildJsonObject { put("line", w.line); put("text", w.why) } }))
        })
    } catch (e: Apply.Stopped) {
        env.log("apply", "stopped at ${e.step.kind} ${e.step.name}: ${e.message}")
        answer(502, listOf(e.step), false, "Stopped at ${e.step.kind} \"${e.step.name}\"${if (e.step.line > 0) " (line ${e.step.line})" else ""}: ${e.message} " +
            (if (e.done.isEmpty()) "Nothing was changed before it." else "What was done before it stays: ${e.done.joinToString(", ") { "${it.kind} ${it.name}" }}.") + " Apply the file again to go on from here.", e.done)
    }
    return true
}

/** Their lines in the API's description (ApiDocs). */
internal val APPLY_CALLS = listOf(
    ApiDocs.Call("POST", "/apply", "General", "Bring this Trackhop to what a set-up file says (docs: trackhop.org/guide/setup-file): syncs, multi syncs, playlists by rules, profiles, saved schedules, labels, notification channels, webhook, blocklist and settings. file: its text (YAML or JSON). dryRun=true only says what it would do: items, each with kind, name, action (make, change, same, left, delete), line, changes (field, from, to) and notes; the counts by action beside it. The whole file is checked first: one bad line and nothing is applied (400, problems with line and text). What the file does not say stays. prune=true also deletes what an earlier apply made and the file no longer has: without yes=true it is refused with what it would delete (409). Never a secret in the file: secrets gives the values of the environment variables it names (TRACKHOP_SECRET_…), else the server's own are read. Needs every permission.", body = "{\"file\", \"dryRun\"?, \"prune\"?, \"yes\"?, \"secrets\"?: {\"TRACKHOP_SECRET_PHONE_TOKEN\": \"…\"}}"),
    ApiDocs.Call("GET", "/export-config", "General", "The set-up as a file POST /apply takes (YAML text): what is at its default is left out, accounts are named by their id and secrets by an environment variable's name. only=syncs,rules gives those sections.", listOf("only")),
)

/** `trackhop apply` and `trackhop export-config`. */
internal class CliApply(private val c: CliCommands) {
    companion object {
        val commands = listOf(
            Cli.Cmd("apply", "General", listOf("apply <file.yaml | -> [--dry-run] [--prune [--yes]]"),
                "set everything up from one file: syncs, multi syncs, rules, profiles, schedules, notifications, settings",
                "--dry-run says what would be made, changed and left, and does nothing: start with it. One bad line, said with its number, and nothing is applied.\n" +
                    "What the file does not say stays as it is. --prune also deletes what an earlier apply made and the file no longer has: without --yes it only\n" +
                    "says what that is. Accounts are signed in on Trackhop's page; a token is the name of an environment variable (TRACKHOP_SECRET_…), read here\n" +
                    "first and then where Trackhop runs. The whole file, explained: https://trackhop.org/guide/setup-file"),
            Cli.Cmd("export-config", "General", listOf("export-config [<file.yaml>] [--only syncs,rules]"),
                "write what is set up here as a file for apply, without any secret",
                "Without a file it is printed. --only: some of ${SetupWords.SECTIONS.drop(1).joinToString(", ")}."),
        )
        val valued = setOf("only", "file-text")
        val flags = setOf("prune")
        private val pretty = Json { prettyPrint = true }
        private val KINDS = mapOf("sync" to "sync", "multi" to "multi sync", "rules" to "playlist by rules", "profile" to "profile", "schedule" to "saved schedule", "label" to "label", "channel" to "notification channel", "target" to "target of")
    }

    private val out get() = c.out
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.list(k: String) = (this[k] as? JsonArray).orEmpty().map { it.jsonObject }

    fun export(p: List<String>, o: Cli.Opts): Int {
        val text = c.api.raw("GET", "export-config" + (o.value("only")?.let { "?only=" + java.net.URLEncoder.encode(it, Charsets.UTF_8) } ?: ""), null)
        val file = p.firstOrNull() ?: return out.print(text).let { 0 }
        CliFiles.save(file, text)
        out.println("Saved the set-up to $file")
        return 0
    }

    fun apply(p: List<String>, o: Cli.Opts): Int {
        val text = o.value("file-text") ?: when (val file = p.singleOrNull() ?: throw Cli.Failure(2, "usage: trackhop apply <file.yaml | -> [--dry-run] [--prune [--yes]]")) {
            "-" -> String(System.`in`.readNBytes(YamlDoc.MAX + 1), Charsets.UTF_8)
            else -> File(file).takeIf { it.isFile }?.also { if (it.length() > YamlDoc.MAX) throw Cli.Failure(2, "$file is too large: at most ${YamlDoc.MAX / 1000} KB") }?.readText() ?: throw Cli.Failure(2, "no such file: $file")
        }
        val dry = o.has("dry-run")
        val sure = o.has("yes")
        fun send(dryRun: Boolean) = c.api.post("apply", buildJsonObject {
            put("file", text); put("dryRun", dryRun)
            if (o.has("prune")) { put("prune", true); if (sure) put("yes", true) }
            // Only the variables this file names, from where the command runs.
            val mine = SetupWords.SECRET_IN_TEXT.findAll(text).map { it.value }.distinct().mapNotNull { n -> c.environment(n)?.takeIf { it.isNotEmpty() }?.let { n to JsonPrimitive(it) } }.toMap()
            if (mine.isNotEmpty()) put("secrets", JsonObject(mine))
        }).jsonObject
        // Asked to delete without the yes: said first, as with --dry-run.
        val first = if (!dry && o.has("prune") && !sure) send(true) else null
        val waits = first != null && first.list("items").any { it.s("action") == "delete" }
        val r = if (waits) first!! else send(dry)
        if (c.asJson) out.println(pretty.encodeToString(JsonElement.serializer(), r)) else show(r)
        if (waits) throw Cli.Failure(1, "Nothing was changed: add --yes to delete what is marked with -, or take --prune away.")
        return 0
    }

    private fun show(r: JsonObject) {
        val done = (r["applied"] as? JsonPrimitive)?.booleanOrNull == true
        val items = r.list("items")
        fun of(a: String) = items.filter { it.s("action") == a }
        fun kind(i: JsonObject) = KINDS[i.s("kind")]?.let { "$it \"${i.s("name")}\"" } ?: i.s("name")
        fun value(e: JsonElement?): String = when (e) {
            null, is JsonNull -> "nothing"
            is JsonPrimitive -> e.content.ifEmpty { "nothing" }
            is JsonArray -> if (e.isEmpty()) "nothing" else e.joinToString(", ") { value(it) }
            is JsonObject -> if (e.isEmpty()) "nothing" else e.entries.joinToString(", ") { (k, v) -> "$k ${value(v)}" }
        }
        fun notes(i: JsonObject) = (i["notes"] as? JsonArray).orEmpty().forEach { out.println("      ! ${value(it)}") }
        for ((action, sign) in listOf("make" to "+", "change" to "~", "delete" to "-")) for (i in of(action)) {
            out.println("  $sign ${kind(i)}")
            i.list("changes").forEach { x -> out.println("      ${x.s("field")}: ${value(x["from"])} -> ${value(x["to"])}") }
            notes(i)
        }
        // What stays with something to say about it.
        of("same").filter { it["notes"] != null }.forEach { out.println("  = ${kind(it)}"); notes(it) }
        val ours = of("left").filter { (it["madeByFile"] as? JsonPrimitive)?.booleanOrNull == true }
        if (ours.isNotEmpty()) { out.println("Made by an earlier apply and no longer in the file (--prune deletes them):"); ours.forEach { out.println("  = ${kind(it)}"); notes(it) } }
        val others = of("left").size - ours.size
        if (others > 0) out.println("$others here and not in the file: left as they are.")
        fun n(a: String) = of(a).size
        out.println(if (done) "Done: ${n("make")} made, ${n("change")} changed, ${n("same")} already so${if (n("delete") > 0) ", ${n("delete")} deleted" else ""}."
            else "Would make ${n("make")}, change ${n("change")}${if (n("delete") > 0) ", delete ${n("delete")}" else ""}; ${n("same")} already so. Nothing was changed.")
    }
}

/** The same for assistants, each a command of [CliApply]. */
internal object McpApply {
    private fun JsonObject.opt(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.on(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull == true

    val tools = listOf(
        Mcp.Tool("export_setup", "The set-up as a file", "What is set up here (syncs, multi syncs, playlists by rules, profiles, schedules, notifications, settings) as the YAML text apply_setup takes. No secret is in it.",
            listOf(Mcp.Param("only", "string", "Some sections, split by commas: ${SetupWords.SECTIONS.drop(1).joinToString(", ")}.", required = false)), readOnly = true) { a ->
            Mcp.Call("export-config", values = listOfNotNull(a.opt("only")?.let { "only" to it }).toMap())
        },
        Mcp.Tool("apply_setup", "Apply a set-up file", "Brings this Trackhop to what a set-up file says. First call it with dry_run and tell the user what would be made, changed and left; without dry_run only after their yes. One bad line, said with its number, and nothing is applied. Never write a token or a password in the file: it names an environment variable (TRACKHOP_SECRET_…). prune deletes what an earlier apply made and the file no longer has: only with the user's own yes, given for what the dry run named, and then with yes too.",
            listOf(
                Mcp.Param("file", "string", "The file's text, as export_setup gives it. What it does not say stays as it is."),
                Mcp.Param("dry_run", "boolean", "Only say what would happen.", required = false),
                Mcp.Param("prune", "boolean", "Also delete what an earlier apply made and the file no longer has.", required = false),
                Mcp.Param("yes", "boolean", "The user said yes to what prune deletes.", required = false),
            ), readOnly = false, destructive = true) { a ->
            Mcp.Call("apply", values = mapOf("file-text" to (a.opt("file") ?: throw Cli.Failure(2, "missing \"file\""))),
                flags = setOfNotNull("dry-run".takeIf { a.on("dry_run") }, "prune".takeIf { a.on("prune") }, "yes".takeIf { a.on("yes") }))
        },
    )
}
