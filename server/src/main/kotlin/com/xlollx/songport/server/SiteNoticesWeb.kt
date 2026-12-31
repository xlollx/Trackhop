package com.xlollx.songport.server

import com.xlollx.songport.notify.NotifyHistory
import com.xlollx.songport.notify.SiteNotices
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.server.Html.h
import java.io.File

/**
 * The notices from us ([SiteNotices]) on Docker, Desktop and the iPhone app: the file is read once a day at most by the
 * scheduler, beside the update check, by the engine of who runs Trackhop (the admin, on a shared server). Until the
 * person chooses they follow the update check's switch; SONGPORT_UPDATE_CHECK=false keeps both off.
 */
internal object ServerNotices {
    private const val LOOK_EVERY_MS = 10 * 60 * 1000L
    /** Tests only: the version the notices are chosen for. */
    @Volatile internal var version: String = serverVersion()
    @Volatile private var lookedAt = 0L

    fun on(env: ServerEnv): Boolean = !Updates.lockedOff && (env.store.data.settings.siteNotices ?: Updates.wanted)

    /** From the scheduler, every minute; [asked]: now, the switch was touched. */
    suspend fun tick(env: ServerEnv, now: Long = System.currentTimeMillis(), asked: Boolean = false) {
        // Not set up (a test): nothing is asked of the real address.
        if (!Updates.configured && SiteNotices.testing == null) return
        if (env.may(Permissions.ADMIN) && (asked || now - lookedAt !in 0 until LOOK_EVERY_MS)) {
            lookedAt = now
            SiteNotices.look(on(env), File(Updates.dataDir ?: env.dataDir, "site-notices"), version, if (ServerPlugins.storeRules) SiteNotices.Place.STORE else SiteNotices.Place.SERVER, now)
        }
        post(env)
    }

    /** What is on the bell's page brought in line with the notices of now, in the person's language. */
    private fun post(env: ServerEnv) {
        val texts = Language.unasked(env) ?: Strings.english
        SiteNotices.post(NotifyHistory.of(env), texts.text("site_notice_title"), texts.locale.toLanguageTag(), on(env))
    }

    /** The notices about [p]'s service, on its card and on its page. */
    fun cards(env: ServerEnv, p: MusicProvider): String =
        if (!on(env)) "" else SiteNotices.current.value.filter { p.serviceId in it.services }.joinToString("") { n ->
            """<p class="note site-notice">${h(n.words(Language.locale.toLanguageTag()))}${n.link?.let { """ <a href="${h(it)}" target="_blank" rel="noopener noreferrer">${th("site_notice_more")}</a>""" }.orEmpty()}</p>"""
        }

    /** Settings › About: the switch; nothing where the environment keeps it off. */
    fun row(env: ServerEnv): String =
        if (Updates.lockedOff) "" else SettingsRows.switch("site-notices", "campaign", tx("settings_site_notices"), tx("settings_site_notices_summary"), "site-notices", "siteNotices", on(env))
}

/** The switch, from the page and from the API: saved, and what is shown follows at once (a read, if one is due, in the background). */
internal fun Web.setSiteNotices(on: Boolean) {
    env.store.updateSettings { it.copy(siteNotices = on) }
    Thread { runCatching { kotlinx.coroutines.runBlocking { ServerNotices.tick(env, asked = true) } } }.apply { isDaemon = true }.start()
}
