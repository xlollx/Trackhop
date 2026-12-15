package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h

/**
 * What Trackhop Desktop says about installing its own updates ([DesktopUpdater]), by key: English
 * only for now, kept together so they can be translated as a set.
 */
internal object DesktopUpdateTexts {
    val TEXTS: Map<String, String> = linkedMapOf(
        // The line under the header, and Settings › Updates.
        "desktop_update_banner" to "%1\$s %2\$s is out.",
        "desktop_update_whats_new" to "What's new",
        "desktop_update_now" to "Update now",
        "desktop_update_offer" to "Trackhop can install it for you: it downloads it, checks that it is the release's own file (SHA-256 and signature), closes, installs it and opens again. Your syncs and sign-ins stay. If %1\$s does not start, Trackhop puts this version back.",
        "desktop_update_offer_password" to "Your system asks for your password to install it.",
        "desktop_update_other_ways" to "All the ways to install",
        "desktop_update_under_way" to "An update is under way:",
        "desktop_update_see_progress" to "see its progress",
        "desktop_update_auto" to "Update automatically",
        "desktop_update_auto_help" to "New versions are downloaded and checked in the background a day after their release, then installed when Trackhop is idle (no sync or task running, its pages left alone for 10 minutes) or at its next start: it closes and opens again by itself. A version that does not start here is not tried again by itself.",
        "desktop_update_auto_password" to "Installing the .deb needs your password: Trackhop gets new versions ready, then waits for you to choose Update now.",
        "desktop_update_ready" to "%1\$s is downloaded and checked: it is installed when Trackhop is idle, or at its next start.",
        "desktop_update_ready_password" to "%1\$s is downloaded and checked: choose Update now to install it.",
        "desktop_update_last" to "Last update (%1\$s): %2\$s",
        "desktop_update_save" to "Save",
        "desktop_update_saved" to "Saved.",
        "desktop_update_gone" to "That version is no longer the one to install: see Settings › Updates.",
        "desktop_update_busy" to "An update is already being prepared: try again in a moment.",
        // The Notifications page.
        "desktop_update_not_installed" to "Trackhop %1\$s was not installed",
        // The update's own page while it runs.
        "desktop_update_task" to "Update Trackhop",
        "desktop_update_checking" to "Checking the signature of %1\$s…",
        "desktop_update_downloading" to "Downloading %1\$s: %2\$s…",
        "desktop_update_way_back" to "Getting %1\$s ready to go back to…",
        "desktop_update_unpacking" to "Unpacking %1\$s…",
        "desktop_update_waiting_syncs" to "Waiting for the running syncs to end before closing Trackhop…",
        "desktop_update_waiting_task" to "Waiting for the running task to end before closing Trackhop…",
        "desktop_update_asks_password" to "Installing %1\$s: your system asks for your password…",
        "desktop_update_closing" to "Closing Trackhop to install %1\$s. It opens again by itself in a moment.",
        "desktop_update_installing" to "Installing %1\$s…",
        // Why an update is not installed.
        "desktop_update_why_not_desktop" to "Only Trackhop Desktop installs its own updates.",
        "desktop_update_why_managed" to "Updates come from %1\$s.",
        "desktop_update_why_no_key" to "This version cannot check the signature of updates.",
        "desktop_update_why_no_asset" to "There is no %1\$s for this computer's processor.",
        "desktop_update_why_no_admin" to "Installing the .deb needs an administrator, and this computer has no way to ask for the password (pkexec).",
        "desktop_update_why_no_way_back" to "The package of %1\$s, to go back to if %2\$s does not start, could not be had.",
        "desktop_update_why_not_it" to "The unpacked %1\$s is not Trackhop %2\$s.",
        "desktop_update_why_hash" to "The downloaded %1\$s is not the file the release lists (its SHA-256 differs).",
        "desktop_update_why_syncs" to "Syncs kept running for half an hour: try again once they have ended.",
        "desktop_update_why_helper" to "The installer of the update did not start: see the log.",
        "desktop_update_why_no_sums" to "The release has no list of checksums (SHA256SUMS).",
        "desktop_update_why_unsigned" to "The release is not signed (no SHA256SUMS.sig).",
        "desktop_update_why_bad_signature" to "The release's signature is not Trackhop's.",
        "desktop_update_why_not_listed" to "%1\$s is not in the release's signed list.",
        // The last update, as the helper wrote it (%1$s the version before, %2$s the new one).
        "desktop_update_result_installed" to "Updated from %1\$s to %2\$s.",
        "desktop_update_result_not_installed" to "%2\$s could not be installed; %1\$s stays.",
        "desktop_update_result_rolled_back" to "%2\$s did not start on this computer: Trackhop went back to %1\$s.",
        "desktop_update_result_broken_install" to "%2\$s could not be installed, and %1\$s did not start again: open Trackhop, or install it again from the release.",
        "desktop_update_result_broken_restore" to "%2\$s did not start, and %1\$s could not be put back: install Trackhop again from the release.",
        "desktop_update_result_broken_after" to "%2\$s did not start, and neither did %1\$s once put back: see the log.",
        "desktop_update_result_not_started" to "Trackhop did not close for the update; nothing was changed.",
    )

    fun t(key: String, vararg args: Any): String = TEXTS[key]?.let { if (args.isEmpty()) it else String.format(it, *args) } ?: key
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
<p class="actions"><button class="secondary">${h(t("desktop_update_save"))}</button></p></form>""",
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
