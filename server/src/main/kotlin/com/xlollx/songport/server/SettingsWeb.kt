package com.xlollx.songport.server

import com.xlollx.songport.notify.Notify
import com.xlollx.songport.server.Html.h
import kotlinx.coroutines.runBlocking

/** The page's look: the system's, or always light, or always dark. Each person keeps their own. */
internal object Theme {
    const val SYSTEM = "system"
    val ALL = listOf(SYSTEM to "Same as the system", "light" to "Light", "dark" to "Dark")

    fun of(env: ServerEnv): String = env.keyValues("ui")["theme"]?.takeIf { t -> ALL.any { it.first == t } } ?: SYSTEM

    fun set(env: ServerEnv, theme: String) {
        if (ALL.any { it.first == theme }) env.keyValues("ui")["theme"] = theme
    }
}

/** The home page's side column: where it goes and which cards it shows. Each person keeps their own. */
internal object HomeSide {
    const val LEFT = "left"; const val RIGHT = "right"; const val HIDDEN = "hidden"
    val PLACES = listOf(LEFT to "On the left", RIGHT to "On the right", HIDDEN to "Hidden")
    /** The cards, in order: the chart first, as by default. */
    val CARDS = listOf("activity" to "Last two weeks (chart)", "numbers" to "Your numbers", "runs" to "Latest runs", "services" to "Services")

    fun place(env: ServerEnv): String = env.keyValues("ui")["side"]?.takeIf { p -> PLACES.any { it.first == p } } ?: LEFT

    /** The cards shown: all of them until the person picks. */
    fun cards(env: ServerEnv): Set<String> =
        env.keyValues("ui")["sideCards"]?.split(',')?.filter { c -> CARDS.any { it.first == c } }?.toSet() ?: CARDS.map { it.first }.toSet()

    fun set(env: ServerEnv, place: String, cards: Collection<String>) {
        if (PLACES.any { it.first == place }) env.keyValues("ui")["side"] = place
        env.keyValues("ui")["sideCards"] = CARDS.map { it.first }.filter { it in cards }.joinToString(",")
    }
}

/** True when this person is told about updates: the one who runs Trackhop (the admin, on a shared server). */
internal fun Web.seesUpdates(): Boolean = Updates.configured && env.may(Permissions.ADMIN)

/** The line under the header while the server has no internet (its last runs found none); "" otherwise. */
internal fun Web.offlineBanner(): String {
    runner.offlineSince ?: return ""
    return """<p class="net-note" role="status"><span aria-hidden="true">☁︎</span> ${h(env.text("net_offline_server"))}</p>"""
}

/** The line under the header when the saved state could not be read or written ([ServerEnv.storageTrouble]); "" otherwise. */
internal fun Web.storageBanner(): String =
    env.storageTrouble()?.let { """<p class="net-note" role="alert"><span aria-hidden="true">⚠</span> ${h(it)}</p>""" }.orEmpty()

/** The line under the header when a newer version is out. */
internal fun Web.updateBanner(): String {
    if (!seesUpdates()) return ""
    val a = Updates.available() ?: return ""
    return """<p class="update-note">${h(productName)} ${h(a.version)} is out. <a href="${h(a.url)}">What's new</a> · <a href="/settings#updates">How to update</a></p>"""
}

/** Settings: the look, and the update check. */
internal fun Web.settingsPage(r: Web.Req) {
    if (r.method == "POST") {
        when (r.form["action"]) {
            "theme" -> {
                Theme.set(env, r.form["theme"].orEmpty())
                return redirect(r.ex, "/settings")
            }
            "style" -> {
                Look.set(env, r.form["style"].orEmpty().ifEmpty { Look.style(env) }, r.form["texture"] == "on", r.form["fill"] == "on")
                return redirect(r.ex, "/settings")
            }
            "phone" -> {
                if (Auth.appRedirect != null) PhoneSettings.save(env, r.form)
                return redirect(r.ex, "/settings?ok=${q("Saved.")}")
            }
            "home" -> {
                HomeSide.set(env, r.form["side"].orEmpty(), r.rawForm.filter { it.first == "card" }.map { it.second })
                return redirect(r.ex, "/settings?ok=${q("Saved.")}")
            }
            "updates" -> {
                if (!seesUpdates()) return send(r.ex, 403, page("Settings", NOT_ALLOWED))
                Updates.setEnabled(r.form["check"] == "on")
                return redirect(r.ex, "/settings?ok=${q("Saved.")}#updates")
            }
            // The one-click update of a Docker server (UpdaterWeb.kt).
            "updater", "updater-remove", "update-now" -> {
                if (!seesUpdates()) return send(r.ex, 403, page("Settings", NOT_ALLOWED))
                return updaterAction(r)
            }
            "isrc" -> {
                env.store.updateSettings { it.copy(isrcLookup = r.form["isrc"] == "on") }
                return redirect(r.ex, "/settings?ok=${q("Saved.")}#isrc")
            }
            // "Synced with Trackhop" in the descriptions of the playlists it writes to (SignatureWeb.kt).
            "signature" -> {
                env.store.updateSettings { it.copy(descriptionSignature = r.form["signature"] == "on") }
                return redirect(r.ex, "/settings?ok=${q("Saved.")}#signature")
            }
            // The monthly copies of the servers' play counts (PlayHistoryWeb.kt).
            "play-history" -> {
                env.store.updateSettings { it.copy(playHistory = r.form["playHistory"] == "on") }
                return redirect(r.ex, "/settings?ok=${q("Saved.")}#play-history")
            }
            "play-history-delete" -> {
                com.xlollx.songport.sync.PlayHistory.deleteAll(env)
                return redirect(r.ex, "/settings?ok=${q(env.text("play_history_deleted"))}#play-history")
            }
            "signature-remove" -> {
                val task = SignatureServer.startRemoval(env) ?: return redirect(r.ex, "/settings?err=${q("The line is already being taken off.")}#signature")
                return redirect(r.ex, "/tools/task/${q(task.id)}")
            }
            "browser" -> {
                BrowserEngine.turn(env, r.form["browser"] == "on")
                return redirect(r.ex, "/settings?ok=${q("Saved.")}#browser")
            }
            "ticketmaster" -> {
                saveTicketmasterKey(r.form)
                return redirect(r.ex, "/settings?ok=${q("Saved.")}#ticketmaster")
            }
            "setlistfm" -> {
                saveSetlistfmKey(r.form)
                return redirect(r.ex, "/settings?ok=${q("Saved.")}#setlistfm")
            }
            "discogs" -> {
                saveDiscogsToken(r.form)
                return redirect(r.ex, "/settings?ok=${q("Saved.")}#discogs")
            }
            "check" -> {
                if (!seesUpdates()) return send(r.ex, 403, page("Settings", NOT_ALLOWED))
                val answered = runBlocking { Updates.check() }
                val msg = when {
                    !answered -> "err=${q("GitHub did not answer: try again later.")}"
                    Updates.available() != null -> "ok=${q("A new version is out.")}"
                    else -> "ok=${q("This is the latest version.")}"
                }
                return redirect(r.ex, "/settings?$msg#updates")
            }
        }
        return redirect(r.ex, "/settings")
    }
    val body = StringBuilder(notice(r))
    if (Auth.appRedirect != null) body.append(PhoneSettings.card(env))
    val theme = Theme.of(env)
    body.append("""<form method="post" action="/settings" class="card"><input type="hidden" name="action" value="theme"><h3>Appearance</h3>""")
    Theme.ALL.forEach { (key, label) ->
        body.append("""<label class="check"><input type="radio" name="theme" value="$key"${if (key == theme) " checked" else ""}> ${h(label)}</label>""")
    }
    body.append("""<p class="muted">Kept for ${if (account != null) "your account, on every browser" else if (Auth.appRedirect != null) "this iPhone" else "this ${if (edition == Html.Edition.DESKTOP) "computer" else "server"}, on every browser"}.</p><p><button>Save</button></p></form>""")
    val style = Look.style(env)
    body.append("""<form method="post" action="/settings" class="card" id="style"><input type="hidden" name="action" value="style"><h3>Style</h3>
<p class="muted">The look of every page. Each style has a light and a dark version, set by the choice above.</p>""")
    Look.STYLES.forEach { (key, label) ->
        body.append("""<label class="check"><input type="radio" name="style" value="$key"${if (key == style) " checked" else ""}> ${h(label)}</label>""")
    }
    body.append("""<label class="check"><input type="checkbox" name="texture" value="on"${if (Look.texture(env)) " checked" else ""}> <span>Material texture <span class="muted">(brushed metal, grooves, wood grain; flat colours when off)</span></span></label>
<label class="check"><input type="checkbox" name="fill" value="on"${if (Look.fill(env)) " checked" else ""}> <span>Fill cards with the sync's colour <span class="muted">(otherwise the colour is an accent)</span></span></label>
<p><button>Save</button></p></form>""")
    val place = HomeSide.place(env)
    val cards = HomeSide.cards(env)
    body.append("""<form method="post" action="/settings" class="card"><input type="hidden" name="action" value="home"><h3>Home page</h3>
<p class="muted">A column next to the syncs, on a wide screen only (not on a phone).</p><label>Column</label>""")
    HomeSide.PLACES.forEach { (key, label) ->
        body.append("""<label class="check inline"><input type="radio" name="side" value="$key"${if (key == place) " checked" else ""}> ${h(label)}</label>""")
    }
    body.append("<label>Show</label>")
    HomeSide.CARDS.forEach { (key, label) ->
        body.append("""<label class="check"><input type="checkbox" name="card" value="$key"${if (key in cards) " checked" else ""}> ${h(label)}</label>""")
    }
    body.append("""<p><button>Save</button></p></form>""")
    // The metadata of every sync (IsrcOracle): the app's own setting and texts.
    body.append("""<form method="post" action="/settings" class="card" id="isrc"><input type="hidden" name="action" value="isrc"><h3>${h(env.text("settings_isrc"))}</h3>
<label class="check"><input type="checkbox" name="isrc"${if (env.store.data.settings.isrcLookup) " checked" else ""}> ${h(env.text("settings_isrc_summary"))}</label>
<p class="muted">${h(env.text("settings_isrc_desc"))}</p><p><button>Save</button></p></form>""")
    // Signing in to the web connectors with the browser (BrowserWeb.kt): there where there is one, turned off here.
    BrowserEngine.place?.let { place ->
        body.append("""<form method="post" action="/settings" class="card" id="browser"><input type="hidden" name="action" value="browser"><h3>${h(env.text("browser_signin_button"))}</h3>
<label class="check"><input type="checkbox" name="browser"${if (BrowserEngine.offFor(env)) "" else " checked"}> ${h(env.text("browser_setting", place.name))}</label>
<p class="muted">${h(env.text("browser_setting_desc"))}</p><p><button>Save</button></p></form>""")
    }
    // "Synced with Trackhop" at the end of the descriptions Trackhop writes (SignatureWeb.kt).
    body.append(signatureCard())
    body.append(playHistoryCard())
    // Saved schedules (SchedulesWeb.kt): a timing kept once for many syncs.
    env.store.data.settings.savedSchedules.size.let { n ->
        body.append("""<div class="card"><h3><a href="/settings/schedules">Schedules</a></h3><p class="muted">A timing kept once, with a name, for many syncs: change it and they all follow. ${if (n == 0) "None saved." else "$n saved."}</p></div>""")
    }
    // Artists and songs never added anywhere (BlocklistWeb.kt).
    body.append(blocklistCard())
    // Web plugins: the plugin list, adding by address, consent, on/off (PluginsWeb.kt).
    body.append(pluginsCard())
    body.append(diyCard())
    if (env.may(Permissions.API)) {
        val n = Notify.channels(env).count { it.enabled }
        body.append("""<div class="card"><h3><a href="/settings/notifications">Notifications</a></h3><p class="muted">Telegram, ntfy, Gotify, Discord, Slack, Matrix, Pushover or Apprise, when a sync changes something, fails or waits for you. ${if (n == 0) "None set up." else "$n ${if (n == 1) "channel" else "channels"} on."}</p></div>""")
    }
    // The keys of Concerts, Setlists and Records and merch, which are 1.18's (Features).
    if (Features.v2) {
        body.append(ticketmasterKeyCard())
        body.append(setlistfmKeyCard())
        body.append(discogsTokenCard())
    }
    if (seesUpdates()) body.append(updatesCard())
    body.append(
        """<div class="card"><h3>Language</h3><p class="muted">These pages are in English for now. The texts that come from the app (services, notes) follow ${
            if (Auth.appRedirect != null) "the iPhone's language" else if (edition == Html.Edition.DESKTOP) "the computer's language" else "<code>SONGPORT_LOCALE</code>"
        }.</p></div>""",
    )
    if (edition == Html.Edition.DESKTOP && mayReset()) body.append(resetCard())
    send(r.ex, 200, page("Settings", body.toString(), updateRefresh()))
}

private fun Web.updatesCard(): String = buildString {
    append("""<div class="card" id="updates"><h3>Updates</h3><p>This is ${h(productName)} ${h(Updates.version)}.</p>""")
    val by = Updates.updatedBy
    if (by != null) {
        append("""<p class="muted">Updates come from ${h(by)}: Trackhop does not check on its own.</p></div>""")
        return@buildString
    }
    val a = Updates.available()
    when {
        a != null -> append("""<p><strong>${h(a.version)} is out.</strong> <a href="${h(a.url)}">What's new</a></p>${if (inDocker()) dockerUpdate(a.version) else howToUpdate(a.version)}""")
        Updates.enabled && Updates.checkedAt > 0 -> append("""<p class="muted">The latest version. Last checked ${h(Html.date(Updates.checkedAt))}.</p>""")
    }
    // A Docker server: what the updater was asked, and its address and token (UpdaterWeb.kt).
    if (inDocker()) append(updaterStatus() + updaterPanel())
    if (Updates.lockedOff) {
        append("""<p class="muted">The check is off: <code>SONGPORT_UPDATE_CHECK</code> is set to false.</p>""")
    } else {
        append(
            """<form method="post" action="/settings"><input type="hidden" name="action" value="updates">
<label class="check"><input type="checkbox" name="check"${if (Updates.enabled) " checked" else ""}> Tell me when a new version is out</label>
<p class="muted">Twice a day at most, Trackhop asks GitHub's public API which version is the latest: no account, nothing about you or your music.</p>
<p class="actions"><button class="secondary">Save</button></p></form>""",
        )
        if (Updates.enabled) append(Html.postButton("/settings", "Check now", "secondary", mapOf("action" to "check")))
    }
    append("</div>")
}

/** What to do for [version], where this Trackhop runs. */
internal fun Web.howToUpdate(version: String): String =
    if (edition == Html.Edition.DESKTOP) {
        """<p>Download it and install it over this one: your syncs and sign-ins stay.</p>
<p class="actions"><a class="button" href="${h(Updates.RELEASES)}/tag/server-v${h(version)}">Download ${h(version)}</a> <a href="https://trackhop.org/guide/desktop#install">All the ways to install</a></p>"""
    } else {
        """<p>Pull the new image and start Trackhop again: the data volume stays.</p>
<p class="muted">With Docker Compose, in the folder of your compose file:</p>
<pre>docker compose pull &amp;&amp; docker compose up -d</pre>
<p class="muted">With <code>docker run</code>:</p>
<pre>docker pull ghcr.io/xlollx/trackhop:latest
docker stop trackhop &amp;&amp; docker rm trackhop
docker run … ghcr.io/xlollx/trackhop:latest   # the same command as the first time</pre>
<p class="muted">Pinned to a version (<code>trackhop:${h(Updates.version)}</code>)? Change the tag to <code>${h(version)}</code> first. <a href="https://trackhop.org/guide/docker#update">More</a></p>"""
    }
