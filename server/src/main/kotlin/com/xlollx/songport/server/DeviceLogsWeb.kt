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
    val title = tx("web_device_logs")
    val self = "/tools/devicelogs"
    if (r.method == "POST") {
        val device = r.form["device"].orEmpty()
        val back = when (r.form["action"]) {
            "retention" -> {
                val d = r.form["days"]?.trim()?.toIntOrNull()?.takeIf { it in 1..DeviceLogs.MAX_DAYS } ?: return redirect(r.ex, "$self?err=${q(tx("web_days_to_keep_a_number_from", DeviceLogs.MAX_DAYS))}")
                env.store.updateSettings { it.copy(deviceLogDays = d) }
                val gone = DeviceLogs.prune(env)
                "$self?ok=${q(tx("web_saved_logs_are_kept_days", d) + if (gone > 0) " ${tx("web_older_ones_deleted", gone)}" else "")}"
            }
            "rename" -> if (DeviceLogs.rename(env, device, r.form["name"].orEmpty())) "$self?ok=${q(tx("web_renamed"))}" else "$self?err=${q(tx("web_no_logs_from_that_device"))}"
            "delete" -> {
                val n = DeviceLogs.delete(env, device, r.form["at"]?.toLongOrNull())
                if (n == 0) "$self?err=${q(tx("web_nothing_to_delete"))}" else "$self?ok=${q(tp("web_logs_deleted", n, n))}"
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
            body.append(ToolLook.head("${viewing.name} · ${stamp(at)}", "${e.trigger.replace('-', ' ')} · ${kb(e.size)}", """<a class="button secondary" href="$self?device=${q(viewing.id)}&amp;at=$at&amp;download=1">${th("bell_update_download")}</a>"""))
            body.append("""<div class="card"><pre style="margin:0;white-space:pre-wrap;overflow-x:auto;overflow-wrap:anywhere">${h(text)}</pre></div>""")
            return send(r.ex, 200, page(title, ToolLook.look(body.toString()), back = self))
        }
    }
    val devices = DeviceLogs.devices(env)
    if (devices.isEmpty()) body.append(ToolLook.none("history", tx("web_no_device_has_sent_its_log")))
    for (d in devices) {
        val all = Html.postButton(self, tx("web_delete_all_of_this_devices_logs"), "bad", fields = mapOf("action" to "delete", "device" to d.id))
        body.append(ToolLook.head(d.name, "${tx("web_last", stamp(d.last))} · ${tp("web_logs", d.entries.size, d.entries.size)} · ${kb(d.bytes)}${if (d.name == d.id) "" else " · ${d.id}"}",
            """<details class="mo"><summary aria-label="${th("more_actions")}: ${h(d.name)}">${PhoneLook.icon("more")}</summary><div class="menu"><b class="t">${h(d.name)}</b>$all</div></details>"""))
        body.append("""<div class="card wt-l">""")
        d.entries.forEach { e ->
            val at1 = "$self?device=${q(d.id)}&amp;at=${e.at}"
            body.append("""<div class="wt-r"><a class="wt-c" href="$at1"><span><b>${stamp(e.at)}</b><small>${h(e.trigger.replace('-', ' '))} · ${kb(e.size)}</small></span></a><a class="wt-dl" href="$at1&amp;download=1" download aria-label="${th("bell_update_download")}: ${stamp(e.at)}">${ToolLook.DOWNLOAD}</a></div>""")
        }
        body.append("""<details><summary class="wt-s wt-e"><span><b>${th("manage_rename")}</b></span></summary><form method="post" action="$self" class="wt-in"><input type="hidden" name="device" value="${h(d.id)}"><input type="text" name="name" value="${h(d.name)}" aria-label="${th("editor_name")}" maxlength="60"><p class="wt-do"><button class="secondary" name="action" value="rename">${th("manage_rename")}</button></p></form></details></div>""")
    }
    body.append("""<div class="wt-gap"></div>""")
    body.append(ToolLook.fold("keep", "schedule", tx("web_keep_for"), "${DeviceLogs.days(env)} ${tx("web_days")}",
        """<form method="post" action="$self" class="card wt-form"><input type="hidden" name="action" value="retention"><label for="days">${th("web_keep_for")} (${th("web_days")})</label><input type="number" id="days" name="days" min="1" max="${DeviceLogs.MAX_DAYS}" value="${DeviceLogs.days(env)}"><p class="wt-do"><button class="secondary">${th("web_lidarr_save")}</button></p></form>"""))
    body.append(ToolLook.about(th("web_the_logs_your_trackhop_app_sent_2", DeviceLogs.KEEP_PER_DEVICE)))
    send(r.ex, 200, page(title, ToolLook.look(body.toString())))
}
