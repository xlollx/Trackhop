package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.server.Html.h
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The app's logs on the server: POST /api/v1/device-logs (the phone sends its cleaned report),
 * GET and DELETE to read and clear them, and Tools › Device logs (per device: its name, the last
 * time, view, download, delete, and how many days they are kept). See [DeviceLogs].
 */
private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
private fun stamp(at: Long) = STAMP.format(Instant.ofEpochMilli(at))
private fun kb(bytes: Long) = if (bytes < 1024) "$bytes B" else "${(bytes + 512) / 1024} KB"

private fun DeviceLogs.Device.json() = buildJsonObject {
    put("device", id); put("name", name); put("last", last); put("count", entries.size); put("bytes", bytes)
}

/** The request body of a send: at most the log's limit and its JSON around it; null when it is more than that. */
private fun readLimited(ex: HttpExchange): ByteArray? {
    val bytes = ex.requestBody.readNBytes(DeviceLogs.MAX_BYTES + 20_000 + 1)
    return bytes.takeIf { it.size <= DeviceLogs.MAX_BYTES + 20_000 }
}

internal fun Web.apiDeviceLogs(ex: HttpExchange, method: String, rest: List<String>, query: Map<String, String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "device-logs" || rest.size > 2) return false
    when {
        rest.size == 1 && method == "POST" -> {
            val bytes = readLimited(ex) ?: return true.also { error(413, "Too big: a log is at most ${DeviceLogs.MAX_BYTES / 1000} KB.") }
            val b = runCatching { Json.parseToJsonElement(String(bytes, Charsets.UTF_8)).jsonObject }.getOrNull()
                ?: return true.also { error(400, "Send JSON: {\"device\": \"a1b2c3d4\", \"name\"?: \"Pixel 8\", \"trigger\"?: \"manual\" | \"failed-sync\", \"log\": \"…\"}.") }
            val device = DeviceLogs.clean(b.text("device")) ?: return true.also { error(400, "\"device\" is the phone's id (letters, digits, dashes).") }
            val log = (b["log"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return true.also { error(400, "\"log\" is the report's text.") }
            if (log.toByteArray(Charsets.UTF_8).size > DeviceLogs.MAX_BYTES) return true.also { error(413, "Too big: a log is at most ${DeviceLogs.MAX_BYTES / 1000} KB.") }
            val e = DeviceLogs.save(env, device, b.text("name"), b.text("trigger"), log)
            json(200, buildJsonObject { put("device", device); put("at", e.at); put("size", e.size); put("days", DeviceLogs.days(env)) })
        }
        rest.size == 1 && method == "GET" -> {
            DeviceLogs.prune(env)
            json(200, buildJsonObject {
                put("days", DeviceLogs.days(env))
                put("devices", JsonArray(DeviceLogs.devices(env).map { it.json() }))
            })
        }
        rest.size == 2 && method == "GET" -> {
            DeviceLogs.prune(env)
            val d = DeviceLogs.device(env, rest[1]) ?: return true.also { error(404, "No logs from that device.") }
            val at = query["at"]
            if (at != null) {
                val text = at.toLongOrNull()?.let { DeviceLogs.read(env, d.id, it) } ?: return true.also { error(404, "No such log: \"at\" is a time from the list.") }
                return true.also { send(ex, 200, text, "text/plain; charset=utf-8") }
            }
            json(200, buildJsonObject {
                put("device", d.id); put("name", d.name)
                put("logs", JsonArray(d.entries.map { e -> buildJsonObject { put("at", e.at); put("trigger", e.trigger); put("size", e.size) } }))
            })
        }
        rest.size == 2 && method == "DELETE" -> {
            val n = DeviceLogs.delete(env, rest[1], query["at"]?.let { it.toLongOrNull() ?: return true.also { error(400, "\"at\" is a time from the list.") } })
            if (n == 0) return true.also { error(404, "No logs from that device.") }
            json(200, buildJsonObject { put("deleted", n) })
        }
        else -> return false
    }
    return true
}

/** Tools › Device logs. */
internal fun Web.deviceLogsPage(r: Web.Req) {
    val title = "Device logs"
    val self = "/tools/devicelogs"
    if (r.method == "POST") {
        val device = r.form["device"].orEmpty()
        val back = when (r.form["action"]) {
            "retention" -> {
                val d = r.form["days"]?.trim()?.toIntOrNull()?.takeIf { it in 1..DeviceLogs.MAX_DAYS } ?: return redirect(r.ex, "$self?err=${q("Days to keep: a number from 1 to ${DeviceLogs.MAX_DAYS}.")}")
                env.store.updateSettings { it.copy(deviceLogDays = d) }
                val gone = DeviceLogs.prune(env)
                "$self?ok=${q("Saved: logs are kept $d days." + if (gone > 0) " $gone older ones deleted." else "")}"
            }
            "rename" -> if (DeviceLogs.rename(env, device, r.form["name"].orEmpty())) "$self?ok=${q("Renamed.")}" else "$self?err=${q("No logs from that device.")}"
            "delete" -> {
                val n = DeviceLogs.delete(env, device, r.form["at"]?.toLongOrNull())
                if (n == 0) "$self?err=${q("Nothing to delete.")}" else "$self?ok=${q("$n log${if (n == 1) "" else "s"} deleted.")}"
            }
            else -> self
        }
        return redirect(r.ex, back)
    }
    DeviceLogs.prune(env)
    val body = StringBuilder(notice(r))
    val viewing = r.query["device"]?.let { DeviceLogs.device(env, it) }
    val at = r.query["at"]?.toLongOrNull()
    if (viewing != null && at != null) {
        val e = viewing.entries.firstOrNull { it.at == at }
        val text = e?.file?.readText()
        if (text != null) {
            if (r.query["download"] != null) return attachment(r, "trackhop-log-${viewing.id}-${at}.txt", text, "text/plain; charset=utf-8")
            body.append("""<div class="card"><h3>${h(viewing.name)} · ${stamp(at)}</h3><p class="muted">${h(e.trigger.replace('-', ' '))} · ${kb(e.size)} · <a href="$self?device=${q(viewing.id)}&amp;at=$at&amp;download=1">Download</a> · <a href="$self">Back</a></p><pre style="white-space:pre-wrap;overflow-x:auto">${h(text)}</pre></div>""")
            return send(r.ex, 200, page(title, body.toString()))
        }
    }
    body.append("""<div class="card"><p class="muted">The logs your Trackhop app sent here (Log › Send to my server, or after a failed sync when that is on), without the tokens, e-mails and addresses the app recognizes; names of playlists and songs are in them. They stay on this server and are never sent anywhere else. Each phone keeps its last ${DeviceLogs.KEEP_PER_DEVICE}.</p>""")
    body.append("""<form method="post" action="$self" class="row"><input type="hidden" name="action" value="retention"><label>Keep for <input type="number" name="days" min="1" max="${DeviceLogs.MAX_DAYS}" value="${DeviceLogs.days(env)}" style="width:5em"> days</label> <button class="secondary">Save</button></form></div>""")
    val devices = DeviceLogs.devices(env)
    if (devices.isEmpty()) body.append("""<div class="card"><p>No device has sent its log yet. On the phone: Coordinate with my server on, then Log › Send to my server.</p></div>""")
    for (d in devices) {
        body.append("""<div class="card"><h3>${h(d.name)} <span class="muted">${h(d.id)}</span></h3>""")
        body.append("""<p class="muted">Last: ${stamp(d.last)} · ${d.entries.size} log${if (d.entries.size == 1) "" else "s"} · ${kb(d.bytes)}</p>""")
        body.append("<ul>")
        d.entries.forEach { e ->
            body.append("""<li><a href="$self?device=${q(d.id)}&amp;at=${e.at}">${stamp(e.at)}</a> <span class="muted">${h(e.trigger.replace('-', ' '))} · ${kb(e.size)}</span> · <a href="$self?device=${q(d.id)}&amp;at=${e.at}&amp;download=1" download>Download</a></li>""")
        }
        body.append("</ul>")
        body.append("""<form method="post" action="$self" class="row"><input type="hidden" name="device" value="${h(d.id)}"><input type="text" name="name" value="${h(d.name)}" aria-label="Name" maxlength="60"> <button class="secondary" name="action" value="rename">Rename</button> <button class="secondary" name="action" value="delete">Delete all of this device's logs</button></form></div>""")
    }
    send(r.ex, 200, page(title, body.toString()))
}
