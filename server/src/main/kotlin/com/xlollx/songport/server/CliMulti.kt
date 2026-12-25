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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.net.URLEncoder

/**
 * `trackhop multi`: the multi syncs (one playlist on several services, ApiMulti.kt), as
 * the other commands ([CliCommands]): calls to the API, plain text for people, the API's JSON with --json.
 */
internal class CliMulti(private val c: CliCommands) {
    companion object {
        val command = Cli.Cmd("multi", "Syncs", listOf(
            "multi [list]",
            "multi show <multi>",
            "multi run <multi> [--wait]",
            "multi pause|resume|stop <multi>",
            "multi add-target <multi> <service> [<playlist>] [--way exact|keep|two_way] [--yes]",
            "multi remove-target <multi> <target>",
            "multi way <multi> <target> exact|keep|two_way [--yes]",
            "multi delete <multi>",
        ), "multi syncs: one playlist on several services, copied from one or all kept equal",
            "A <multi> is its name or id; a <target> any of its playlists but the first, by its service (or the id of its sync, from show).\n" +
                "add-target without <playlist> makes a new playlist named after the multi sync; --way says what happens when you change something in it: exact (it goes back like the others),\n" +
                "keep (it stays only there, the default) or two_way (it reaches all the others: they are kept equal).\n" +
                "exact on a playlist that exists: the songs only it has stay until you confirm, in the page's preview or with --yes, which says they may go.\n" +
                "run runs it whole, its playlists up to three at once, as one run (--wait: until it ends, with the result).\n" +
                "pause holds the whole run where it is, resume lets it go on.\n" +
                "stop ends the whole run: the playlists at work, and the ones that wait do not start; the next run goes on as usual.\n" +
                "delete wants the whole name, or the id: the multi sync and its syncs go, every playlist stays as it is.",
            listOf("list", "show", "run", "pause", "resume", "stop", "add-target", "remove-target", "way", "delete"))

        private val pretty = Json { prettyPrint = true }
    }

    private val api get() = c.api
    private val out get() = c.out
    private fun print(e: JsonElement) = out.println(pretty.encodeToString(JsonElement.serializer(), e))
    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
    private fun JsonElement?.str() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject.s(k: String) = this[k].str().orEmpty()
    private fun JsonObject.n(k: String) = (this[k] as? JsonPrimitive)?.intOrNull ?: 0
    private fun JsonObject.b(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull == true
    private fun JsonObject.list(k: String) = (this[k] as? JsonArray).orEmpty().map { it.jsonObject }

    private fun all() = api.get("multi").jsonArray.map { it.jsonObject }

    /** The multi sync named [ask]: its id, its exact name, or the only one whose name starts with or holds it. */
    private fun multi(ask: String): JsonObject {
        val list = all()
        list.firstOrNull { it.s("id") == ask }?.let { return it }
        val found = list.filter { it.s("name").equals(ask, ignoreCase = true) }
            .ifEmpty { list.filter { it.s("name").startsWith(ask, ignoreCase = true) } }
            .ifEmpty { list.filter { it.s("name").contains(ask, ignoreCase = true) } }
        return when (found.size) {
            1 -> found[0]
            0 -> throw Cli.Failure(1, "no multi sync called \"$ask\". See: trackhop multi")
            else -> throw Cli.Failure(1, "\"$ask\" could be ${found.joinToString(", ") { "\"${it.s("name")}\" (${it.s("id")})" }}: say which, by its name or id")
        }
    }

    /** The target named [ask] of [m]: the id of its sync, its service's id or name. */
    private fun target(m: JsonObject, ask: String): JsonObject {
        val targets = m.list("targets")
        return targets.firstOrNull { it.s("syncId") == ask }
            ?: targets.filter { it.s("service").equals(ask, ignoreCase = true) || it.s("serviceName").equals(ask, ignoreCase = true) }.let {
                if (it.size > 1) throw Cli.Failure(1, "more than one target is on \"$ask\": use its id (trackhop multi show \"${m.s("name")}\")") else it.firstOrNull()
            }
            ?: throw Cli.Failure(1, "no target \"$ask\" in ${m.s("name")}. See: trackhop multi show \"${m.s("name")}\"")
    }

    private fun way(w: String?): String {
        val k = w?.trim()?.lowercase()?.replace('-', '_')
        if (k !in setOf("exact", "keep", "two_way")) throw Cli.Failure(2, "a way is exact, keep or two_way")
        return k!!
    }

    /** What an exact copy asked for without --yes still wants, for [t] of [m]; nothing for any other. */
    private fun toConfirm(t: JsonObject?, m: JsonObject): String = if (t == null || !t.b("unconfirmed")) "" else
        "\nSongs that only this playlist has are kept until you confirm: trackhop multi way \"${m.s("name")}\" ${t.s("syncId")} exact --yes"

    private fun result(r: JsonObject?): String = when {
        r == null -> "no runs yet"
        !r.b("ok") -> "failed: ${r.s("error")}"
        r.b("stopped") -> "stopped, +${r.n("added")} -${r.n("removed")}"
        else -> "+${r.n("added")} -${r.n("removed")}" + (r.n("notFound").takeIf { it > 0 }?.let { ", $it not found" } ?: "") + ", ${r.n("sourceCount")} in source"
    }

    private fun describe(m: JsonObject, full: Boolean) {
        val src = m["source"] as? JsonObject
        out.println("${m.s("name")}  [multi sync${if (m.b("running")) ", running" else if (!m.b("enabled")) ", paused" else ", " + m.s("timing")}]${if (full) "  (${m.s("id")})" else ""}")
        out.println("  ${src?.let { "${it.s("serviceName")}: ${it.s("playlist")}" } ?: "(no source left: delete it, trackhop multi delete ${m.s("id")})"} -> ${m.list("targets").joinToString(", ") { it.s("serviceName") }}")
        out.println("  last: ${result(m["lastResult"] as? JsonObject)}")
        if (!full) return
        for (t in m.list("targets")) {
            val count = (t["count"] as? JsonPrimitive)?.intOrNull?.let { ", $it songs" }.orEmpty()
            val phase = t.s("phase").takeIf { it.isNotEmpty() }?.let { ", $it" }.orEmpty()
            out.println("  ${t.s("serviceName")}: ${t.s("playlist")}  [${t.s("way")}${if (t.b("unconfirmed")) ", to confirm" else ""}$count$phase]${(t["lastResult"] as? JsonObject)?.takeIf { it.n("added") + it.n("removed") > 0 }?.let { "  last +${it.n("added")} -${it.n("removed")}" }.orEmpty()}  ${t.s("syncId")}")
        }
    }

    fun run(p: List<String>, o: Cli.Opts): Int {
        val sub = p.firstOrNull() ?: "list"
        fun need(n: Int, form: String) { if (p.size < n) throw Cli.Failure(2, "usage: trackhop multi $form") }
        when (sub) {
            "list", "ls" -> {
                val list = all()
                if (c.asJson) return print(JsonArray(list)).let { 0 }
                if (list.isEmpty()) out.println("No multi syncs yet: make one on Trackhop's page (New sync, Multi sync).")
                list.forEach { describe(it, false) }
            }
            "show" -> {
                need(2, "show <multi>")
                val m = multi(p.drop(1).joinToString(" "))
                if (c.asJson) print(m) else describe(m, true)
            }
            "run" -> {
                need(2, "run <multi> [--wait]")
                val m = multi(p.drop(1).joinToString(" "))
                val before = (m["lastResult"] as? JsonObject)?.get("started")?.str()
                api.post("multi/${enc(m.s("id"))}/run")
                if (!o.has("wait")) {
                    if (c.asJson) print(buildJsonObject { put("started", m.s("id")) }) else out.println("Started: ${m.s("name")}")
                    return 0
                }
                if (!c.asJson) out.println("Running ${m.s("name")}...")
                val deadline = System.currentTimeMillis() + 6 * 3600_000L
                while (System.currentTimeMillis() < deadline) {
                    Thread.sleep(2000)
                    val now = api.get("multi/${enc(m.s("id"))}").jsonObject
                    val last = now["lastResult"] as? JsonObject
                    if (!now.b("running") && last != null && last["started"].str() != before) {
                        if (c.asJson) print(now) else out.println("${now.s("name")}: ${result(last)}")
                        return if (last.b("ok") && !last.b("stopped")) 0 else 1
                    }
                }
                throw Cli.Failure(1, "still running after 6 hours: ${m.s("name")}")
            }
            "pause", "resume" -> {
                need(2, "${p[0]} <multi>")
                val m = multi(p.drop(1).joinToString(" "))
                val r = api.post("multi/${enc(m.s("id"))}/${p[0]}").jsonObject
                if (c.asJson) print(r) else out.println(if (p[0] == "pause") "Paused: ${m.s("name")}, all its playlists. trackhop multi resume lets it go on." else "Running again: ${m.s("name")}")
            }
            "stop" -> {
                need(2, "stop <multi>")
                val m = multi(p.drop(1).joinToString(" "))
                val r = api.post("multi/${enc(m.s("id"))}/stop").jsonObject
                if (c.asJson) print(r) else out.println("Stopping: ${m.s("name")}, all its playlists. What is written stays, and the next run goes on as usual.")
            }
            "add-target" -> {
                need(3, "add-target <multi> <service> [<playlist>] [--way exact|keep|two_way] [--yes]")
                val m = multi(p[1])
                val service = c.service(p[2]).s("id")
                val playlist = p.getOrNull(3)?.let { c.playlist(service, p.drop(3).joinToString(" ")).s("id") }
                val body = buildJsonObject {
                    put("service", service)
                    playlist?.let { put("playlist", it) }
                    put("way", way(o.value("way") ?: "keep"))
                    if (o.has("yes")) put("confirm", true)
                }
                val r = api.post("multi/${enc(m.s("id"))}/targets", body).jsonObject
                if (c.asJson) print(r) else out.println("${r.s("name")}: target added. It gets the songs at the next run.${toConfirm(r.list("targets").lastOrNull(), r)}")
            }
            "remove-target" -> {
                need(3, "remove-target <multi> <target>")
                val m = multi(p[1])
                val t = target(m, p.drop(2).joinToString(" "))
                val r = api.send("DELETE", "multi/${enc(m.s("id"))}/targets/${enc(t.s("syncId"))}").jsonObject
                if (c.asJson) print(r) else out.println("${m.s("name")}: ${t.s("serviceName")} removed. Its playlist stays as it is.")
            }
            "way" -> {
                need(4, "way <multi> <target> exact|keep|two_way [--yes]")
                val m = multi(p[1])
                val t = target(m, p[2])
                val r = api.send("PATCH", "multi/${enc(m.s("id"))}/targets/${enc(t.s("syncId"))}", buildJsonObject { put("way", way(p[3])); if (o.has("yes")) put("confirm", true) }).jsonObject
                if (c.asJson) print(r) else out.println("${m.s("name")}: ${t.s("serviceName")} is now ${way(p[3])}.${toConfirm(r.list("targets").firstOrNull { it.s("syncId") == t.s("syncId") }, r)}")
            }
            "delete", "rm" -> {
                need(2, "delete <multi>")
                val ask = p.drop(1).joinToString(" ")
                val m = multi(ask)
                if (ask != m.s("id") && !m.s("name").equals(ask, ignoreCase = true)) throw Cli.Failure(2, "to delete \"${m.s("name")}\", give its whole name or its id (${m.s("id")})")
                val r = api.send("DELETE", "multi/${enc(m.s("id"))}").jsonObject
                if (c.asJson) print(r) else out.println("Deleted ${m.s("name")} and its syncs. Its playlists stay as they are.")
            }
            else -> throw Cli.Failure(2, "unknown: trackhop multi $sub. See: trackhop help multi")
        }
        return 0
    }
}
