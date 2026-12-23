package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Tailscale on this computer, if the person has it: its name in their private network, and whether
 * `tailscale serve` already brings that name to the phones' door. Trackhop only reads its state and
 * shows the command: it never changes Tailscale, and nothing of Trackhop's is on the internet.
 */
internal object Tailnet {
    /** [name]: "desk.tail1234.ts.net". [https]: the tailnet has certificates turned on. [serves]: it brings the name to the door; [funnel]: to everybody on the internet too. */
    class State(val running: Boolean, val name: String?, val https: Boolean, val serves: Boolean, val funnel: Boolean)

    /** Where the program is, by full path: never looked up on the PATH. */
    private val PLACES = listOf(
        "C:\\Program Files\\Tailscale\\tailscale.exe", "/Applications/Tailscale.app/Contents/MacOS/Tailscale",
        "/usr/bin/tailscale", "/usr/local/bin/tailscale", "/usr/sbin/tailscale", "/opt/homebrew/bin/tailscale", "/snap/bin/tailscale",
    )

    /** Runs Tailscale with these words; the tests answer in its place. */
    @Volatile internal var ask: (List<String>) -> String? = { args ->
        PLACES.firstOrNull { File(it).isFile }?.let { PhoneNetwork.run(listOf(it) + args, env = mapOf("TAILSCALE_BE_CLI" to "1")) }
    }

    /** Null when Tailscale is not here, or not readable from here (Flatpak, Snap). */
    fun look(doorPort: Int): State? {
        val status = json(ask(listOf("status", "--json"))) ?: return null
        val name = name((status["Self"] as? JsonObject)?.get("DNSName").text())
        val serve = json(ask(listOf("serve", "status", "--json")))
        val ours = name?.let { n -> serve?.let { bringsTo(it, n, doorPort) } }.orEmpty()
        val open = (serve?.get("AllowFunnel") as? JsonObject)?.filterValues { (it as? JsonPrimitive)?.booleanOrNull == true }?.keys.orEmpty()
        return State(status["BackendState"].text() == "Running", name, (status["CertDomains"] as? kotlinx.serialization.json.JsonArray)?.isNotEmpty() == true, ours.isNotEmpty(), ours.any { it in open })
    }

    /** The "name:port" of the serve set-up whose "/" goes to [port] of this computer. */
    private fun bringsTo(serve: JsonObject, name: String, port: Int): List<String> =
        (serve["Web"] as? JsonObject).orEmpty().filter { (host, web) ->
            val proxy = ((((web as? JsonObject)?.get("Handlers") as? JsonObject)?.get("/")) as? JsonObject)?.get("Proxy").text().orEmpty()
            host.substringBefore(':').equals(name, ignoreCase = true) && Regex("""(^|[/:])$port/?$""").containsMatchIn(proxy)
        }.keys.toList()

    /** A tailnet's name as typed or as Tailscale says it, clean; null when it is no `….ts.net` name. */
    fun name(raw: String?): String? = raw?.trim()?.lowercase()?.removePrefix("https://")?.substringBefore('/')?.substringBefore(':')?.trimEnd('.')
        ?.takeIf { Regex("""[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+\.ts\.net""").matches(it) }

    /** An address of the person's own tailnet: 100.64.0.0/10 or fd7a:115c:a1e0::/48. Written numbers only, nothing is looked up. */
    fun address(text: String?): InetAddress? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty() || !(t.all { it.isDigit() || it == '.' } || ':' in t && t.all { it.isLetterOrDigit() || it in ":." })) return null
        val a = runCatching { InetAddress.getByName(t) }.getOrNull() ?: return null
        val b = a.address.map { it.toInt() and 0xff }
        val ok = if (a is Inet6Address) b.take(6) == listOf(0xfd, 0x7a, 0x11, 0x5c, 0xa1, 0xe0) else b[0] == 100 && b[1] and 0xc0 == 64
        return a.takeIf { ok }
    }

    private fun json(s: String?): JsonObject? = s?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
    private fun kotlinx.serialization.json.JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull
}
