package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h

/**
 * What Trackhop Desktop says about installing its own updates ([DesktopUpdater]): the app's texts
 * (`web_desktop_update_…`), in the language the server speaks; the helper, which has none, writes its
 * log in English and leaves the outcome as a text's key.
 */
internal object DesktopUpdateTexts {
    fun t(key: String, vararg args: Any): String = Texts.t("web_$key", *args)

    /** What the helper may answer when it does not go ahead. */
    val WHYS = setOf("desktop_update_why_helper", "desktop_update_why_changed", "desktop_update_why_password")
}

private fun t(key: String, vararg args: Any) = DesktopUpdateTexts.t(key, *args)

/** The update running now, if any. */
private fun runningUpdate(): Tasks.Task? = Tasks.all().firstOrNull { it.title == DesktopUpdater.TITLE && !it.done }

/**
 * The line under the header on Desktop where Trackhop installs [a] itself: with its "Update now"
 * (a form, so a <div>, not the usual <p>). Null elsewhere: the usual line, with "How to update".
 */
internal fun Web.desktopUpdateBanner(a: Updates.Available): String? {
    if (edition != Html.Edition.DESKTOP || DesktopUpdater.refusal(a.version) != null) return null
    val button = runningUpdate()?.let { """<a href="/tools/task/${q(it.id)}">${h(t("desktop_update_see_progress"))}</a>""" }
        ?: """<form method="post" action="/settings" class="inline"><input type="hidden" name="action" value="desktop-update"><input type="hidden" name="version" value="${h(a.version)}"><button class="link" style="color:inherit;font-weight:inherit">${h(t("desktop_update_now"))}</button></form>"""
    return """<div class="update-note" role="status">${h(t("desktop_update_banner", productName, a.version))} <a href="${h(a.url)}">${h(t("desktop_update_whats_new"))}</a> · $button</div>"""
}

/** Settings › Updates, for [version]: "Update now" where Trackhop installs it itself; null where it does not. */
internal fun Web.desktopUpdateOffer(version: String): String? {
    if (edition != Html.Edition.DESKTOP || DesktopUpdater.refusal(version) != null) return null
    val running = runningUpdate()
    val password = if (DesktopUpdater.asksPassword()) " " + h(t("desktop_update_offer_password")) else ""
    val action = if (running != null) """<p>${h(t("desktop_update_under_way"))} <a href="/tools/task/${q(running.id)}">${h(t("desktop_update_see_progress"))}</a></p>"""
        else """<p class="actions">${Html.postButton("/settings", t("desktop_update_now"), "", mapOf("action" to "desktop-update", "version" to version))} <a href="https://trackhop.org/guide/desktop#install">${h(t("desktop_update_other_ways"))}</a></p>"""
    return """<p>${h(t("desktop_update_offer", version))}$password</p>$action"""
}

/** Settings › Updates on Desktop: "Update automatically", what is ready, the last update. "" where Trackhop does not update itself. */
internal fun Web.desktopUpdateOptions(): String {
    if (edition != Html.Edition.DESKTOP || DesktopUpdater.install?.kind == null || !DesktopUpdater.ready) return ""
    val st = DesktopUpdater.state ?: return ""
    val out = StringBuilder()
    st.result?.let { r ->
        out.append("""<p class="muted">${h(t("desktop_update_last", Html.date(r.at), r.text))}</p>""")
    }
    if (!Updates.enabled) return out.toString()
    val auto = st.auto
    if (auto) DesktopUpdater.readyPlan()?.takeIf { Updates.available()?.version == it.to }?.let { p ->
        out.append("""<p class="muted">${h(t(if (DesktopUpdater.asksPassword()) "desktop_update_ready_password" else "desktop_update_ready", p.to))}</p>""")
    }
    out.append(
        """<form method="post" action="/settings"><input type="hidden" name="action" value="desktop-update-auto">
<label class="check"><input type="checkbox" name="auto"${if (auto) " checked" else ""}> ${h(t("desktop_update_auto"))}</label>
<p class="muted">${h(t("desktop_update_auto_help"))}${if (DesktopUpdater.asksPassword()) " " + h(t("desktop_update_auto_password")) else ""}</p>
<p class="actions"><button class="secondary">${h(Texts.t("save"))}</button></p></form>""",
    )
    return out.toString()
}

/** Settings' "desktop-update" (Update now) and "desktop-update-auto" (the choice), by the computer's owner only. */
internal fun Web.desktopUpdatePost(r: Web.Req) {
    if (edition != Html.Edition.DESKTOP || !seesUpdates()) return send(r.ex, 403, page("Settings", NOT_ALLOWED))
    if (!ownerHere(r)) return redirect(r.ex, "/settings?err=${q(LocalOwner.NEEDED)}#updates")
    if (r.form["action"] == "desktop-update-auto") {
        val on = r.form["auto"] == "on"
        DesktopUpdater.state?.setAuto(on)
        Log.add("update", "Update automatically: ${if (on) "on" else "off"}")
        return redirect(r.ex, "/settings?ok=${q(t("desktop_update_saved"))}#updates")
    }
    val version = r.form["version"].orEmpty()
    // Only the version the check found: never one a form names.
    if (Updates.available()?.version != version) return redirect(r.ex, "/settings?err=${q(t("desktop_update_gone"))}#updates")
    DesktopUpdater.refusal(version)?.let { return redirect(r.ex, "/settings?err=${q(it)}#updates") }
    val task = DesktopUpdater.updateNow(version, background = false, owner = env.owner) ?: runningUpdate()
        ?: return redirect(r.ex, "/settings?err=${q(t("desktop_update_busy"))}#updates")
    redirect(r.ex, "/tools/task/${q(task.id)}")
}
