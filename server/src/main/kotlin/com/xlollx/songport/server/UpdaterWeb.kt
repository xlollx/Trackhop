package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.server.Html.h
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Updating a Docker server with one click (Settings › Updates), through the updater the user runs
 * beside Trackhop ([Updater]): the Settings card and its forms, `/api/v1/updates` and, through it,
 * `trackhop update`. Only on a Docker server, only for the admin, and only once the admin has given
 * the updater's address and token. The texts are the app's ([Texts]), in the language the server speaks.
 */
internal object UpdaterTexts {
    private fun t(key: String, vararg args: Any) = Texts.t("web_updater_$key", *args)

    // The one call and what came of it: said by the page, the API and the command line.
    val STARTED get() = t("started")
    val NOT_DOCKER get() = t("not_docker")
    val NOT_SET_UP get() = t("not_set_up")
    val NOT_HERE get() = t("not_here")
    val ADMIN_ONLY get() = t("admin_only")
    fun refused(code: Int) = t("refused", code.toString())
    fun noApi(code: Int) = t("no_api", code.toString())
    val TIMEOUT get() = t("timeout")
    val TLS get() = t("tls")
    val CUT get() = t("cut")
    val ADDRESS_UNUSABLE get() = t("address_unusable")
    val TOKEN_UNSENDABLE get() = t("token_unsendable")
    fun unreachable(address: String) = t("unreachable", address)
    fun busy(seconds: Int?) = if (seconds != null) t("busy_seconds", seconds.toString()) else t("busy_minute")
    fun answered(code: Int, reason: String?) = if (reason != null) t("answered_reason", code.toString(), reason) else t("answered", code.toString())

    // The settings form.
    val URL_EMPTY get() = t("url_empty")
    val URL_LONG get() = t("url_long")
    val URL_BAD get() = t("url_bad")
    val URL_USERINFO get() = t("url_userinfo")
    val TOKEN_MISSING get() = t("token_missing")
    val TOKEN_AGAIN get() = t("token_again")
    val TOKEN_LONG get() = t("token_long")
    val TOKEN_BAD get() = t("token_bad")
    val SAVED get() = t("saved")
    val REMOVED get() = t("removed")

    // The Updates card.
    val SUMMARY_NEW get() = t("summary_new")
    val SUMMARY_SET get() = t("summary_set")
    val INTRO get() = t("intro")
    val ADDRESS get() = t("address")
    val TOKEN get() = t("token")
    val TOKEN_KEPT get() = t("token_kept")
    val SAVE get() = t("save")
    val REMOVE get() = t("remove")
    val UPDATE_NOW get() = t("update_now")
    val CONFIRM get() = t("confirm")
    val READY get() = t("ready")
    val BY_HAND get() = t("by_hand")
    val MORE get() = t("more")
    val HOW get() = t("how")
    fun asked(time: String) = t("asked", time)
    fun stillOld(time: String) = t("still_old", time)
}

private const val GUIDE = "https://trackhop.org/guide/docker"

/** True on a Docker server: the only place where the updater is offered. */
internal fun Web.inDocker(): Boolean = edition == Html.Edition.SERVER && WantedFolderServer.dockerCheck()

/**
 * Asks the updater to update, as the admin: the one way in for the page, the API and the command
 * line. The log says that it was asked and how it went, never the address or the token.
 */
internal fun Web.updateNow(): Updater.Outcome {
    if (!inDocker()) return Updater.Outcome(Updater.Kind.NOT_DOCKER, UpdaterTexts.NOT_DOCKER)
    val outcome = Updater.trigger()
    val to = Updates.available()?.let { " ${tx("web_to_2", it.version)}" }.orEmpty()
    env.log("updates", "update ${Updates.version}$to: asked the updater: ${outcome.kind.name.lowercase().replace('_', ' ')}")
    return outcome
}

/** How often the Settings page looks for Trackhop coming back after the updater was asked; null when it is not waiting. */
internal fun Web.updateRefresh(): Int? = if (seesUpdates() && inDocker() && Updater.waiting()) 15 else null

/** What to do for [version] on a Docker server: the button when an updater is set up, else the commands. */
internal fun Web.dockerUpdate(version: String): String = when {
    // Asked a moment ago: the status below says so, and the button stays away.
    Updater.waiting() -> ""
    Updater.state().ready -> """<p>${h(UpdaterTexts.READY)}</p>
<div class="actions">${Html.postButton("/settings", UpdaterTexts.UPDATE_NOW, "", mapOf("action" to "update-now"), confirm = UpdaterTexts.CONFIRM)}</div>
<p class="muted">${h(UpdaterTexts.BY_HAND)} <code>docker compose pull &amp;&amp; docker compose up -d</code>. <a href="$GUIDE#update">${h(UpdaterTexts.MORE)}</a></p>"""
    else -> howToUpdate(version)
}

/** "Asked, waiting" for a few minutes after the request; later, a reminder when Trackhop is still the old one. */
internal fun Web.updaterStatus(): String {
    val at = Updater.askedAt
    return when {
        at <= 0 -> ""
        Updater.waiting() -> """<p class="muted" role="status">${h(UpdaterTexts.asked(Html.date(at)))}</p>"""
        Updates.available() != null -> """<p class="muted" role="status">${h(UpdaterTexts.stillOld(Html.date(at)))}</p>"""
        else -> ""
    }
}

/** The updater's address and token: a folded form, kept closed until the admin wants it. Never shows the token. */
internal fun Web.updaterPanel(): String {
    val s = Updater.state()
    val summary = if (s.ready) UpdaterTexts.SUMMARY_SET else UpdaterTexts.SUMMARY_NEW
    return """<details id="updater"><summary>${h(summary)}</summary>
<p class="muted">${h(UpdaterTexts.INTRO)} <a href="$GUIDE#update-with-one-click">${h(UpdaterTexts.HOW)}</a></p>
<form method="post" action="/settings"><input type="hidden" name="action" value="updater">
<label for="updater-url">${h(UpdaterTexts.ADDRESS)}</label><input id="updater-url" name="url" type="text" inputmode="url" value="${h(s.url)}" placeholder="http://trackhop-updater:8080" autocomplete="off" spellcheck="false">
<label for="updater-token">${h(UpdaterTexts.TOKEN)}</label><input id="updater-token" name="token" type="password" autocomplete="new-password" placeholder="${if (s.tokenSet) h(UpdaterTexts.TOKEN_KEPT) else ""}">
<p class="actions"><button class="secondary">${h(UpdaterTexts.SAVE)}</button></p></form>
${if (s.url.isNotEmpty() || s.tokenSet) """<div class="actions">${Html.postButton("/settings", UpdaterTexts.REMOVE, "secondary", mapOf("action" to "updater-remove"))}</div>""" else ""}
</details>"""
}

/** The forms of the Updates card: the updater saved or removed, and "Update now". The caller checked it is the admin. */
internal fun Web.updaterAction(r: Web.Req) {
    val back = "/settings"
    when (r.form["action"]) {
        "updater" -> {
            if (!inDocker()) return redirect(r.ex, "$back?err=${q(UpdaterTexts.NOT_DOCKER)}#updates")
            val problem = Updater.save(r.form["url"].orEmpty(), r.form["token"])
            return redirect(r.ex, if (problem == null) "$back?ok=${q(UpdaterTexts.SAVED)}#updates" else "$back?err=${q(problem)}#updates")
        }
        "updater-remove" -> {
            Updater.clear()
            return redirect(r.ex, "$back?ok=${q(UpdaterTexts.REMOVED)}#updates")
        }
        "update-now" -> {
            val o = updateNow()
            // Taken: no notice, the card says it is waiting and the page watches for Trackhop to come back.
            return redirect(r.ex, if (o.ok) "$back#updates" else "$back?err=${q(o.message)}#updates")
        }
    }
    redirect(r.ex, back)
}

/** What /api/v1/updates says: no token, ever. */
internal fun Web.updatesJson(): JsonObject = buildJsonObject {
    val s = Updater.state()
    val a = Updates.available()
    put("version", Updates.version)
    put("docker", inDocker())
    put("check", Updates.enabled)
    put("checkedAt", Updates.checkedAt)
    put("latest", a?.version)
    put("url", a?.url)
    put("updatedBy", Updates.updatedBy)
    putJsonObject("updater") {
        put("url", s.url)
        put("tokenSet", s.tokenSet)
        put("ready", s.ready && inDocker())
        put("askedAt", Updater.askedAt)
    }
}

/**
 * /api/v1/updates: what is out and whether one click can install it, the updater's address and
 * token (PUT, DELETE: the token is never given back), and POST /updates/now. All the admin's. False
 * for any other call.
 */
internal fun Web.apiUpdater(ex: HttpExchange, method: String, rest: List<String>, json: (Int, JsonElement) -> Unit, error: (Int, String) -> Unit): Boolean {
    if (rest.firstOrNull() != "updates" || rest.size > 2) return false
    val known = mapOf(listOf("updates") to "GET", listOf("updates", "updater") to "PUT or DELETE", listOf("updates", "now") to "POST")
    val allowed = known[rest] ?: return false
    if (!seesUpdates()) return true.also { error(403, UpdaterTexts.ADMIN_ONLY) }
    when {
        rest == listOf("updates") && method == "GET" -> json(200, updatesJson())
        rest == listOf("updates", "updater") && method == "PUT" -> {
            if (!inDocker()) return true.also { error(409, UpdaterTexts.NOT_DOCKER) }
            val b = apiJson(ex) ?: return true.also { error(400, "Send JSON: {\"url\", \"token\"?}.") }
            val problem = Updater.save(b.text("url").orEmpty(), (b["token"] as? JsonPrimitive)?.contentOrNull)
            if (problem != null) error(400, problem) else json(200, updatesJson())
        }
        rest == listOf("updates", "updater") && method == "DELETE" -> {
            Updater.clear()
            json(200, updatesJson())
        }
        rest == listOf("updates", "now") && method == "POST" -> {
            val o = updateNow()
            if (o.ok) json(o.kind.http, buildJsonObject { put("requested", true); put("message", o.message) }) else error(o.kind.http, o.message)
        }
        else -> error(405, "$allowed /api/v1/${rest.joinToString("/")}.")
    }
    return true
}

/** Their lines in the API's description (ApiDocs). */
internal val UPDATER_CALLS: List<ApiDocs.Call> = listOf(
    ApiDocs.Call("GET", "/updates", "Updates", "Whether a new version is out and how to install it (admin only): version, docker (this server runs in Docker), check (the twice-a-day check is on), checkedAt, latest and url (null when there is none), updatedBy (a store that updates Trackhop), and updater: url, whether a token is set (the token is never given back), ready (one click can update) and askedAt (when the updater last took a request)."),
    ApiDocs.Call("PUT", "/updates/updater", "Updates", "Set the updater you run beside Trackhop (Docker only, admin only): its address and the token it was started with. A token left out keeps the one saved, for the same address only: another address wants the token again (400). Answers as GET /updates.", body = "{\"url\": \"http://trackhop-updater:8080\", \"token\"?}"),
    ApiDocs.Call("DELETE", "/updates/updater", "Updates", "Forget the updater's address and token (admin only). Answers as GET /updates."),
    ApiDocs.Call("POST", "/updates/now", "Updates", "Ask the updater to update Trackhop now (Docker only, admin only): answered 202 as soon as the updater has taken it, and Trackhop restarts in a moment. 409 when this is not Docker, no updater is set up or it is busy; 502 when the updater cannot be reached, refuses the token or has no update call; 504 when it does not answer in time."),
)

/** `trackhop update [--now]`. */
internal class CliUpdater(private val c: CliCommands) {
    companion object {
        val commands: List<Cli.Cmd> = listOf(
            Cli.Cmd("update", "Other", listOf("update [--now]"), "whether a new version is out; --now asks the updater beside Trackhop (Docker) to install it",
                "Without --now it only says what is out and whether one click can install it. --now needs the updater set up in Settings › Updates\n" +
                    "(the guide: Update): Trackhop restarts in a moment, and a sync that is running stops. The admin's."),
        )
        val flags: Set<String> = setOf("now")
    }

    fun run(command: String, p: List<String>, o: Cli.Opts): Int? {
        if (command != "update") return null
        if (p.isNotEmpty()) throw Cli.Failure(2, "usage: trackhop update [--now]")
        val r = if (o.has("now")) c.api.post("updates/now") else c.api.get("updates")
        val j = r as? JsonObject ?: throw Cli.Failure(1, "unexpected answer from Trackhop")
        if (c.asJson) {
            c.out.println(kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), j))
            return 0
        }
        fun text(k: String) = (j[k] as? JsonPrimitive)?.contentOrNull
        if (o.has("now")) {
            c.out.println(text("message") ?: UpdaterTexts.STARTED)
            return 0
        }
        c.out.println("Trackhop ${text("version")}")
        c.out.println(text("latest")?.let { "$it is out: ${text("url")}" } ?: "No newer version is known.")
        val updater = j["updater"] as? JsonObject
        val ready = (updater?.get("ready") as? JsonPrimitive)?.contentOrNull == "true"
        c.out.println(
            when {
                (j["docker"] as? JsonPrimitive)?.contentOrNull != "true" -> "One-click update is for Trackhop in Docker."
                ready -> "One-click update is set up: trackhop update --now"
                else -> "No updater is set up (Settings › Updates; the guide: $GUIDE#update)."
            },
        )
        return 0
    }
}
