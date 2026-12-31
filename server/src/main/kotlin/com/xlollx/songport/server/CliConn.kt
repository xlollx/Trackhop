package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.net.URLEncoder

/**
 * 2.2's connector commands: `address` (a personal server's second address), `why` (why a track was
 * not matched) and `plex` (sounds like, sonic adventure, copy to a user). Calls to the API, as the others.
 */
internal class CliConn(private val c: CliCommands) {
    companion object {
        val commands: List<Cli.Cmd> = listOf(
            Cli.Cmd("address", "Services and playlists", listOf("address <service> [<url> | none]"), "a personal server's second address, for away from home",
                "Tried when the first one does not answer; the one that worked last is tried first next time. Without <url> it shows both."),
            Cli.Cmd("headers", "Services and playlists", listOf("headers <service> [\"Name: value\" ... | none]"), "a personal server's extra HTTP headers, for a server behind an authenticating proxy",
                "Sent with every request to the server (Cloudflare Access, Pangolin, Authelia…). One header per argument; they replace the ones before. Without any it shows their names, never their values."),
            Cli.Cmd("certificate", "Services and playlists", listOf("certificate <service> [trust <fingerprint> | forget]"), "a personal server's own certificate: what is trusted, and the one it shows",
                "For a server at home whose certificate no known authority vouches for. Compare the fingerprint with the one on the server, then trust it: it holds for that address and that certificate only."),
            Cli.Cmd("why", "Syncs", listOf("why <sync> \"Artist - Title\""), "why a track was not matched: the closest candidates, their score and its parts"),
            Cli.Cmd("plex", "Discover", listOf(
                "plex signin [--pick \"<server>\"] [--service plex@2] [--header \"Name: value\"]",
                "plex sounds-like \"<song>\" [--service plex@2] [--limit 25]",
                "plex adventure \"<from song>\" \"<to song>\" [--service plex@2]",
                "plex users [--service plex@2]",
                "plex copy \"<playlist>\" --to <user> [--service plex@2]",
            ), "Plex: sign in; songs that sound alike, a sonic adventure, a playlist copied to a user of the server",
                "signin prints a link to open on any device and waits until you approve Trackhop there. With several servers it asks which one, or takes the one named by --pick.\nSounds like and Sonic adventure need a Plex Pass server that analysed its music.", listOf("signin", "sounds-like", "adventure", "users", "copy")),
        )
        val valued: Set<String> = setOf("to", "pick", "header")
        private val pretty = Json { prettyPrint = true }
    }

    private val api get() = c.api
    private val out get() = c.out
    private fun print(e: JsonElement) = out.println(pretty.encodeToString(JsonElement.serializer(), e))
    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
    private fun JsonElement?.str() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject.s(k: String) = this[k].str().orEmpty()
    private fun JsonObject.d(k: String) = (this[k] as? JsonPrimitive)?.doubleOrNull
    private fun pct(v: Double?) = v?.let { "${Math.round(it * 100)}%" } ?: "-"

    /** The exit code, or null for a command that is not one of these. */
    fun run(command: String, p: List<String>, o: Cli.Opts): Int? = when (command) {
        "address" -> address(p)
        "headers" -> headers(p)
        "certificate" -> certificate(p)
        "why" -> why(p)
        "plex" -> plex(p, o)
        else -> null
    }

    private fun address(p: List<String>): Int {
        if (p.isEmpty()) throw Cli.Failure(2, "usage: trackhop address <service> [<url> | none]")
        val s = c.service(p[0])
        val r = if (p.size > 1) api.send("PUT", "services/${enc(s.s("id"))}/address", buildJsonObject { put("away", if (p[1] == "none") "" else p[1]) }).jsonObject
            else api.get("services/${enc(s.s("id"))}").jsonObject
        if (c.asJson) return print(r).let { 0 }
        if (!r.containsKey("addressInUse")) throw Cli.Failure(1, "${s.s("name")} is not a connected personal server reached at an address")
        out.println("Second address: ${r["awayAddress"].str() ?: "none"}")
        out.println("Now via: ${r["addressInUse"].str() ?: "-"}")
        return 0
    }

    private fun certificate(p: List<String>): Int {
        val usage = "usage: trackhop certificate <service> [trust <fingerprint> | forget]"
        if (p.isEmpty()) throw Cli.Failure(2, usage)
        val at = "services/${enc(c.service(p[0]).s("id"))}/certificate"
        val r = when (p.getOrNull(1)) {
            null -> api.get(at)
            "trust" -> api.send("PUT", at, buildJsonObject { put("fingerprint", p.drop(2).joinToString("").ifEmpty { throw Cli.Failure(2, usage) }) })
            "forget" -> api.send("DELETE", at, null)
            else -> throw Cli.Failure(2, usage)
        }.jsonObject
        if (c.asJson) return print(r).let { 0 }
        val trusted = (r["trusted"] as? JsonArray).orEmpty().map { it.jsonObject }
        out.println("Trusted: " + if (trusted.isEmpty()) "none" else "")
        trusted.forEach { out.println("  ${it.s("address")}  ${it.s("name")}, valid until ${it.s("validUntil").take(10)}\n  ${it.s("fingerprint")}") }
        (r["asks"] as? JsonObject)?.let { a ->
            out.println(when (a.s("kind")) { "changed" -> "Not the certificate you trusted: ${a.s("address")} now shows"; "now_good" -> "Recognised by itself now: ${a.s("address")} shows"; else -> "Not trusted: ${a.s("address")} shows" })
            out.println("  ${a.s("name")}, issued by ${a["issuer"].str() ?: "the server itself"}, valid ${a.s("validFrom").take(10)} to ${a.s("validUntil").take(10)}\n  ${a.s("fingerprint")}")
            if (a.s("matchesAddress") == "false") out.println("  It is made for another name.")
            out.println("Compare the fingerprint with the one on the server, then: trackhop certificate ${p[0]} trust ${a.s("fingerprint")}")
        }
        return 0
    }

    private fun headers(p: List<String>): Int {
        if (p.isEmpty()) throw Cli.Failure(2, "usage: trackhop headers <service> [\"Name: value\" ... | none]")
        val s = c.service(p[0])
        val r = if (p.size > 1) api.send("PUT", "services/${enc(s.s("id"))}/headers", buildJsonObject { put("headers", if (p.drop(1) == listOf("none")) "" else p.drop(1).joinToString("\n")) }).jsonObject
            else api.get("services/${enc(s.s("id"))}").jsonObject
        if (c.asJson) return print(r).let { 0 }
        val names = (r["extraHeaders"] as? JsonArray ?: throw Cli.Failure(1, "${s.s("name")} is not a connected personal server reached at an address")).mapNotNull { it.str() }
        out.println("Extra headers: ${if (names.isEmpty()) "none" else names.joinToString(", ")}")
        return 0
    }

    private fun why(p: List<String>): Int {
        if (p.size < 2) throw Cli.Failure(2, "usage: trackhop why <sync> \"Artist - Title\"")
        val job = c.sync(p[0])
        val r = api.get("syncs/${enc(job.s("id"))}/why?q=${enc(p.drop(1).joinToString(" "))}").jsonObject
        if (c.asJson) return print(r).let { 0 }
        val cands = (r["candidates"] as? JsonArray).orEmpty().map { it.jsonObject }
        out.println("A match needs ${pct(r.d("threshold"))}.")
        if (cands.isEmpty()) out.println("The search found nothing to compare.")
        for (e in cands) {
            val t = e["track"]!!.jsonObject
            out.println("${pct(e.d("score"))}  ${t.s("artist")} - ${t.s("title")}${if (e.s("matched") == "true") "  (would match)" else ""}")
            out.println("      title ${pct(e.d("title"))}, artist ${pct(e.d("artist"))}, length x${"%.2f".format(e.d("length") ?: 1.0)}, version x${"%.2f".format(e.d("version") ?: 1.0)}, album x${"%.2f".format(e.d("album") ?: 1.0)}" +
                (e["reasons"] as? JsonArray).orEmpty().mapNotNull { it.str() }.takeIf { it.isNotEmpty() }?.joinToString(", ", "; ") { it.replace('_', ' ') }.orEmpty())
            e.s("why")?.takeIf { it.isNotEmpty() }?.let { out.println("      $it") }
        }
        return 0
    }

    private fun plexAccount(o: Cli.Opts): String {
        o.value("service")?.let { return c.service(it).s("id") }
        val list = api.get("services").jsonArray.map { it.jsonObject }.filter { it.s("serviceId") == "plex" && it.s("connected") == "true" }
        return list.firstOrNull()?.s("id") ?: throw Cli.Failure(1, "no Plex server connected. See: trackhop services")
    }

    private fun song(account: String, ask: String): JsonObject =
        api.get("plex/${enc(account)}/search?q=${enc(ask)}").jsonArray.firstOrNull()?.jsonObject ?: throw Cli.Failure(1, "no song \"$ask\" on Plex")

    private fun list(r: JsonElement): Int {
        if (c.asJson) return print(r).let { 0 }
        val items = r.jsonArray.map { it.jsonObject }
        if (items.isEmpty()) out.println("Plex gave nothing: the server may not have analysed these songs yet.")
        items.forEachIndexed { i, t -> out.println("${i + 1}. ${t.s("artist")} - ${t.s("title")}  (${t.s("id")})") }
        return 0
    }

    /** "plex signin": the link, the wait for the approval, then the server; everything of the account stays on the server's side. */
    private fun plexSignIn(o: Cli.Opts): Int {
        val account = "plex/${enc(o.value("service") ?: "plex")}/signin"
        val started = api.post(account, buildJsonObject { o.value("header")?.let { put("headers", it) } }).jsonObject
        // With --json too: on stderr, so what is printed stays JSON.
        val say = if (c.asJson) System.err else out
        say.println("Open this link on any device and approve Trackhop:\n${started.s("url")}\nWaiting...")
        val here = "$account/${enc(started.s("signin"))}"
        while (true) {
            var r = api.post(here).jsonObject
            if (r.s("state") == "waiting") { Thread.sleep(2000); continue }
            if (r.s("state") == "pick") {
                val servers = r["servers"]!!.jsonArray.map { it.jsonObject }
                r = api.post(here, buildJsonObject { put("machine", pickServer(servers, o.value("pick"), say).s("machine")) }).jsonObject
            }
            if (c.asJson) print(r) else out.println("Connected: ${r.s("server")}.")
            return 0
        }
    }

    private fun pickServer(servers: List<JsonObject>, asked: String?, say: java.io.PrintStream): JsonObject {
        fun named(n: String) = servers.firstOrNull { it.s("name").equals(n.trim(), ignoreCase = true) || it.s("machine") == n.trim() }
        if (asked != null) return named(asked) ?: throw Cli.Failure(1, "no server \"$asked\" in this Plex account: ${servers.joinToString(", ") { it.s("name") }}")
        servers.forEachIndexed { i, s -> say.println("${i + 1}. ${s.s("name")}${if (s.s("owned") == "true") "" else " (shared with you)"}") }
        say.println("Which one? Its number:")
        val line = readlnOrNull() ?: throw Cli.Failure(1, "this account has several servers: run it again with --pick \"<server>\"")
        return line.trim().toIntOrNull()?.let { servers.getOrNull(it - 1) } ?: named(line) ?: throw Cli.Failure(1, "no server \"${line.trim()}\"")
    }

    private fun plex(p: List<String>, o: Cli.Opts): Int {
        val usage = "usage: trackhop plex signin | sounds-like \"<song>\" | adventure \"<from>\" \"<to>\" | users | copy \"<playlist>\" --to <user>"
        if (p.firstOrNull() == "signin") return plexSignIn(o)
        val account = plexAccount(o)
        return when (p.firstOrNull()) {
            "sounds-like" -> {
                val seed = song(account, p.drop(1).joinToString(" ").ifBlank { throw Cli.Failure(2, usage) })
                list(api.get("plex/${enc(account)}/sounds-like?track=${enc(seed.s("id"))}&limit=${o.value("limit") ?: "25"}"))
            }
            "adventure" -> {
                if (p.size < 3) throw Cli.Failure(2, usage)
                val from = song(account, p[1]); val to = song(account, p[2])
                list(api.get("plex/${enc(account)}/sonic-adventure?from=${enc(from.s("id"))}&to=${enc(to.s("id"))}"))
            }
            "users" -> {
                val r = api.get("plex/${enc(account)}/home-users")
                if (c.asJson) print(r) else r.jsonArray.forEach { u -> out.println("${u.jsonObject.s("name")}  (${u.jsonObject.s("id")})") }
                0
            }
            "copy" -> {
                val ask = p.drop(1).joinToString(" ").ifBlank { throw Cli.Failure(2, usage) }
                val toAsk = o.value("to") ?: throw Cli.Failure(2, usage)
                val users = api.get("plex/${enc(account)}/home-users").jsonArray.map { it.jsonObject }
                val user = users.firstOrNull { it.s("id") == toAsk || it.s("name").equals(toAsk, ignoreCase = true) }
                    ?: throw Cli.Failure(1, "no user \"$toAsk\". See: trackhop plex users")
                val pl = c.playlist(account, ask)
                val r = api.post("plex/${enc(account)}/playlists/${enc(pl.s("id"))}/copy", buildJsonObject { put("user", user.s("id")) }).jsonObject
                if (c.asJson) print(r) else out.println("Copied \"${r.s("name")}\" to ${user.s("name")} (${r.s("tracks")} songs).")
                0
            }
            else -> throw Cli.Failure(2, usage)
        }
    }
}
