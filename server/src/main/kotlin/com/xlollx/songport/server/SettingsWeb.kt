package com.xlollx.songport.server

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
            // The service music links open on (OpenOnWeb.kt).
            "open-on" -> {
                env.store.updateSettings { it.copy(openOn = openOnId(r.form["openOn"].orEmpty()).orEmpty()) }
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#row-open-on")
            }
            // The notices from us (SiteNoticesWeb.kt).
            "site-notices" -> {
                setSiteNotices(r.form["siteNotices"] == "on")
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#site-notices")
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
            "edition" -> {
                r.form["edition"]?.takeIf { it in com.xlollx.songport.model.MatchPolicy.EDITIONS }?.let { v -> env.store.updateSettings { it.copy(edition = v) } }
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#edition")
            }
            "media" -> {
                r.form["media"]?.takeIf { it in com.xlollx.songport.model.MatchPolicy.MEDIA }?.let { v -> env.store.updateSettings { it.copy(media = v) } }
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#media")
            }
            "favorites" -> {
                env.store.updateSettings { it.copy(favoritesOnTop = r.form["favoritesOnTop"] == "on") }
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#favorites")
            }
            "images" -> {
                env.store.updateSettings { it.copy(discoverImages = r.form["images"] == "on") }
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#images")
            }
            "server-locks" -> return ServerLocksWeb.save(this, r)
            "help-buttons" -> {
                env.store.updateSettings { it.copy(helpButtons = r.form["helpButtons"] == "on") }
                return redirect(r.ex, "/settings?ok=${q(tx("web_lidarr_saved"))}#help-buttons")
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
    body.append(settingsSections())
    send(r.ex, 200, page(tx("tab_settings"), body.toString(), updateRefresh()))
}

internal fun Web.updatesCard(): String = buildString {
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
