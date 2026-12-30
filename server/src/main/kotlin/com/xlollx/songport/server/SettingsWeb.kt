package com.xlollx.songport.server

import com.xlollx.songport.notify.Notify
import com.xlollx.songport.server.Html.h

/** The page's look: the system's, or always light, or always dark. Each person keeps their own. */
internal object Theme {
    const val SYSTEM = "system"
    val ALL get() = listOf(SYSTEM to tx("web_same_as_the_system"), "light" to tx("settings_theme_light"), "dark" to tx("settings_theme_dark"))

    fun of(env: ServerEnv): String = env.keyValues("ui")["theme"]?.takeIf { t -> ALL.any { it.first == t } } ?: SYSTEM

    fun set(env: ServerEnv, theme: String) {
        if (ALL.any { it.first == theme }) env.keyValues("ui")["theme"] = theme
    }
}

/** The home page's side column: where it goes and which cards it shows. Each person keeps their own. */
internal object HomeSide {
    const val LEFT = "left"; const val RIGHT = "right"; const val HIDDEN = "hidden"
    val PLACES get() = listOf(LEFT to tx("web_on_the_left"), RIGHT to tx("web_on_the_right"), HIDDEN to tx("web_hidden"))
    /** The cards, in order: the chart first, as by default. */
    val CARDS get() = listOf("activity" to tx("web_last_two_weeks_chart"), "numbers" to tx("stats_hero_link"), "runs" to tx("web_latest_runs"), "services" to tx("discover_wrapped_services"))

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
    return """<p class="update-note">${th("web_is_out_whats_new", h(productName), h(a.version), """<a href="${h(a.url)}">""")} · <a href="/settings#updates">${th("web_how_to_update")}</a></p>"""
}

/** Settings: the look, and the update check. */
internal fun Web.settingsPage(r: Web.Req) {
    if (r.method == "POST") {
        when (r.form["action"]) {
            "theme" -> {
                Theme.set(env, r.form["theme"].orEmpty())
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}")
            }
            "style" -> {
                Look.set(env, r.form["style"].orEmpty().ifEmpty { Look.style(env) }, r.form["texture"] == "on", r.form["fill"] == "on")
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}")
            }
            "phone" -> {
                if (Auth.appRedirect != null) PhoneSettings.save(env, r.form)
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}")
            }
            "cards", "view" -> return saveCardStyle(r)
            "language" -> {
                Language.choose(env, r.form["language"].orEmpty())
                // Said in the language just chosen.
                Texts.speaking.set(Language.page(env, r.ex.requestHeaders.getFirst("Accept-Language")))
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#language")
            }
            // The Close of the line for iPhone owners, on the first page (IphoneLine.kt).
            "iphone-line" -> {
                IphoneLine.close(env)
                return redirect(r.ex, "/")
            }
            "home" -> {
                HomeSide.set(env, r.form["side"].orEmpty(), r.rawForm.filter { it.first == "card" }.map { it.second })
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}")
            }
            "updates" -> {
                if (!seesUpdates()) return send(r.ex, 403, page(tx("tab_settings"), NOT_ALLOWED))
                Updates.setEnabled(r.form["check"] == "on")
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#updates")
            }
            // The one-click update of a Docker server (UpdaterWeb.kt).
            "updater", "updater-remove", "update-now" -> {
                if (!seesUpdates()) return send(r.ex, 403, page(tx("tab_settings"), NOT_ALLOWED))
                return updaterAction(r)
            }
            "isrc" -> {
                env.store.updateSettings { it.copy(isrcLookup = r.form["isrc"] == "on") }
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#isrc")
            }
            // "Synced with Trackhop" in the descriptions of the playlists it writes to (SignatureWeb.kt).
            "signature" -> {
                env.store.updateSettings { it.copy(descriptionSignature = r.form["signature"] == "on") }
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#signature")
            }
            // The monthly copies of the servers' play counts (PlayHistoryWeb.kt).
            "play-history" -> {
                env.store.updateSettings { it.copy(playHistory = r.form["playHistory"] == "on") }
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#play-history")
            }
            "play-history-delete" -> {
                com.xlollx.songport.sync.PlayHistory.deleteAll(env)
                return redirect(r.ex, "/settings?ok=${q(env.text("play_history_deleted"))}#play-history")
            }
            "signature-remove" -> {
                val task = SignatureServer.startRemoval(env) ?: return redirect(r.ex, "/settings?err=${q(tx("web_the_line_is_already_being_taken"))}#signature")
                return redirect(r.ex, "/tools/task/${q(task.id)}")
            }
            "browser" -> {
                BrowserEngine.turn(env, r.form["browser"] == "on")
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#browser")
            }
            "ticketmaster" -> {
                saveTicketmasterKey(r.form)
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#ticketmaster")
            }
            "setlistfm" -> {
                saveSetlistfmKey(r.form)
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#setlistfm")
            }
            "discogs" -> {
                saveDiscogsToken(r.form)
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#discogs")
            }
            "check" -> {
                if (!seesUpdates()) return send(r.ex, 403, page(tx("tab_settings"), NOT_ALLOWED))
                val answered = runBlocking { Updates.check() }
                val msg = when {
                    !answered -> "err=${q(tx("web_github_did_not_answer_try_again"))}"
                    Updates.available() != null -> "ok=${q(tx("web_a_new_version_is_out"))}"
                    else -> "ok=${q(tx("web_this_is_the_latest_version"))}"
                }
                return redirect(r.ex, "/settings?$msg#updates")
            }
        }
        return redirect(r.ex, "/settings")
    }
    val body = StringBuilder(notice(r))
    if (Auth.appRedirect != null) body.append(PhoneSettings.card(env))
    val theme = Theme.of(env)
    body.append("""<form method="post" action="/settings" class="card"><input type="hidden" name="action" value="theme"><h3>${th("settings_section_appearance")}</h3>""")
    Theme.ALL.forEach { (key, label) ->
        body.append("""<label class="check"><input type="radio" name="theme" value="$key"${if (key == theme) " checked" else ""}> ${h(label)}</label>""")
    }
    body.append("""<p class="muted">${if (account != null) th("web_kept_for_your_account_on_every") else if (edition == Html.Edition.DESKTOP) th("web_kept_for_this_computer_on_every") else th("web_kept_for_this_server_on_every")}</p><p><button>${th("web_lidarr_save")}</button></p></form>""")
    val style = Look.style(env)
    body.append("""<form method="post" action="/settings" class="card" id="style"><input type="hidden" name="action" value="style"><h3>${th("job_style")}</h3>
<p class="muted">${th("web_the_look_of_every_page_each")}</p>""")
    Look.STYLES.forEach { (key, label) ->
        body.append("""<label class="check"><input type="radio" name="style" value="$key"${if (key == style) " checked" else ""}> ${h(label)}</label>""")
    }
    body.append("""<label class="check"><input type="checkbox" name="texture" value="on"${if (Look.texture(env)) " checked" else ""}> <span>${th("settings_theme_texture")} <span class="muted">${th("web_brushed_metal_grooves_wood_grain")}</span></span></label>
<label class="check"><input type="checkbox" name="fill" value="on"${if (Look.fill(env)) " checked" else ""}> <span>${th("web_fill_cards_with_the_syncs_colour")} <span class="muted">${th("web_otherwise_the_colour_is_an_accent")}</span></span></label>
<p><button>${th("web_lidarr_save")}</button></p></form>""")
    body.append(cardStyleCard())
    val place = HomeSide.place(env)
    val cards = HomeSide.cards(env)
    body.append("""<form method="post" action="/settings" class="card wd"><input type="hidden" name="action" value="home"><h3>${th("web_home_page")}</h3>
<p class="muted">${th("web_a_column_next_to_the_syncs")}</p><label>${th("web_column")}</label>""")
    HomeSide.PLACES.forEach { (key, label) ->
        body.append("""<label class="check inline"><input type="radio" name="side" value="$key"${if (key == place) " checked" else ""}> ${h(label)}</label>""")
    }
    body.append("<label>${th("web_stats_show")}</label>")
    HomeSide.CARDS.forEach { (key, label) ->
        body.append("""<label class="check"><input type="checkbox" name="card" value="$key"${if (key in cards) " checked" else ""}> ${h(label)}</label>""")
    }
    body.append("""<p><button>${th("web_lidarr_save")}</button></p></form>""")
    // The metadata of every sync (IsrcOracle): the app's own setting and texts.
    body.append("""<form method="post" action="/settings" class="card" id="isrc"><input type="hidden" name="action" value="isrc"><h3>${h(env.text("settings_isrc"))}</h3>
<label class="check"><input type="checkbox" name="isrc"${if (env.store.data.settings.isrcLookup) " checked" else ""}> ${h(env.text("settings_isrc_summary"))}</label>
<p class="muted">${h(env.text("settings_isrc_desc"))}</p><p><button>${th("web_lidarr_save")}</button></p></form>""")
    // Signing in to the web connectors with the browser (BrowserWeb.kt): there where there is one, turned off here.
    BrowserEngine.place?.let { place ->
        body.append("""<form method="post" action="/settings" class="card" id="browser"><input type="hidden" name="action" value="browser"><h3>${h(env.text("browser_signin_button"))}</h3>
<label class="check"><input type="checkbox" name="browser"${if (BrowserEngine.offFor(env)) "" else " checked"}> ${h(env.text("browser_setting", place.name))}</label>
<p class="muted">${h(env.text("browser_setting_desc"))}</p><p><button>${th("web_lidarr_save")}</button></p></form>""")
    }
    // "Synced with Trackhop" at the end of the descriptions Trackhop writes (SignatureWeb.kt).
    body.append(signatureCard())
    body.append(playHistoryCard())
    // Saved schedules (SchedulesWeb.kt): a timing kept once for many syncs.
    env.store.data.settings.savedSchedules.size.let { n ->
        body.append("""<div class="card"><h3><a href="/settings/schedules">${th("sched_title")}</a></h3><p class="muted">${th("web_a_timing_kept_once_with_a")} ${if (n == 0) th("web_none_saved") else th("web_saved", n)}</p></div>""")
    }
    // Artists and songs never added anywhere (BlocklistWeb.kt).
    body.append(blocklistCard())
    // Web plugins: the plugin list, adding by address, consent, on/off (PluginsWeb.kt).
    body.append(pluginsCard())
    body.append(diyCard())
    if (env.may(Permissions.API)) {
        val n = Notify.channels(env).count { it.enabled }
        body.append("""<div class="card"><h3><a href="/settings/notifications">${th("bell_title")}</a></h3><p class="muted">${th("web_telegram_ntfy_gotify_discord_slack")} ${if (n == 0) th("web_none_set_up") else thp("web_channels_on", n, n)}</p></div>""")
    }
    // The keys of Concerts, Setlists and Records and merch, which are 1.18's (Features).
    if (Features.v2) {
        body.append(ticketmasterKeyCard())
        body.append(setlistfmKeyCard())
        body.append(discogsTokenCard())
    }
    if (seesUpdates()) body.append(updatesCard())
    val language = Language.chosen(env).orEmpty()
    body.append("""<form method="post" action="/settings" class="card" id="language"><input type="hidden" name="action" value="language"><h3>${th("settings_language")}</h3>
<select name="language" aria-label="${th("settings_language")}">""")
    (listOf("" to tx("settings_language_system")) + Language.ALL.map { it to Language.name(it) }).forEach { (tag, label) ->
        body.append("""<option value="$tag"${if (tag == language) " selected" else ""}>${h(label)}</option>""")
    }
    body.append("""</select><p class="muted">${if (edition == Html.Edition.DESKTOP) th("web_language_desktop") else th("web_language_server")}</p><p><button>${th("web_lidarr_save")}</button></p></form>""")
    if (edition == Html.Edition.DESKTOP && mayReset()) body.append(resetCard())
    send(r.ex, 200, page(tx("tab_settings"), body.toString(), updateRefresh()))
}

private fun Web.updatesCard(): String = buildString {
    append("""<div class="card" id="updates"><h3>${th("web_updates")}</h3><p>${th("web_this_is", h(productName), h(Updates.version))}</p>""")
    val by = Updates.updatedBy
    if (by != null) {
        append("""<p class="muted">${th("web_updates_come_from_trackhop_does_not", h(by))}</p></div>""")
        return@buildString
    }
    val a = Updates.available()
    when {
        a != null -> append("""<p><strong>${th("web_is_out", h(a.version))}</strong> <a href="${h(a.url)}">${th("whats_new_row")}</a></p>${if (inDocker()) dockerUpdate(a.version) else howToUpdate(a.version)}""")
        Updates.enabled && Updates.checkedAt > 0 -> append("""<p class="muted">${th("web_the_latest_version_last_checked", h(Html.date(Updates.checkedAt)))}</p>""")
    }
    // A Docker server: what the updater was asked, and its address and token (UpdaterWeb.kt).
    if (inDocker()) append(updaterStatus() + updaterPanel())
    if (Updates.lockedOff) {
        append("""<p class="muted">${th("web_the_check_is_off_songport_update")}</p>""")
    } else {
        append(
            """<form method="post" action="/settings"><input type="hidden" name="action" value="updates">
<label class="check"><input type="checkbox" name="check"${if (Updates.enabled) " checked" else ""}> ${th("web_tell_me_when_a_new_version")}</label>
<p class="muted">${th("web_twice_a_day_at_most_trackhop")}</p>
<p class="actions"><button class="secondary">${th("web_lidarr_save")}</button></p></form>""",
        )
        if (Updates.enabled) append(Html.postButton("/settings", tx("notices_check_now"), "secondary", mapOf("action" to "check")))
    }
    append("</div>")
}

/** What to do for [version], where this Trackhop runs. */
internal fun Web.howToUpdate(version: String): String =
    if (edition == Html.Edition.DESKTOP) {
        """<p>${th("web_download_it_and_install_it_over")}</p>
<p class="actions"><a class="button" href="${h(Updates.RELEASES)}/tag/server-v${h(version)}">${th("web_download_all_the_ways_to_install", h(version), """<a href="https://trackhop.org/guide/desktop#install">""")}</p>"""
    } else {
        """<p>${th("web_pull_the_new_image_and_start")}</p>
<p class="muted">${th("web_with_docker_compose_in_the_folder")}</p>
<pre>docker compose pull &amp;&amp; docker compose up -d</pre>
<p class="muted">${th("web_with_docker_run")}</p>
<pre>docker pull ghcr.io/xlollx/trackhop:latest
docker stop trackhop &amp;&amp; docker rm trackhop
docker run … ghcr.io/xlollx/trackhop:latest   # the same command as the first time</pre>
<p class="muted">${th("web_pinned_to_a_version_trackhop_change", h(Updates.version), h(version), """<a href="https://trackhop.org/guide/docker#update">""")}</p>"""
    }
