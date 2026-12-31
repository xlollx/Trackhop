package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h

/**
 * One line for who has an iPhone, on the first page of a Trackhop updated to 2.6.0 or later: it is about
 * something else to install, not about what is new here ([WhatsNew]). Each person's Trackhop says it until it is closed, once, and one that was just installed never does.
 * Only a [launch] that asks for it has the line, so the Microsoft Store's package and the iPhone app, which starts these
 * same pages, never show it.
 */
internal object IphoneLine {
    /** The line's switch: false leaves it out everywhere, for a release without the alpha. The changelog says it too, by hand. */
    const val ON = true

    /** The guide, in Italian or in English. */
    val guide: String get() = "https://trackhop.org/guide/" + if (Language.tag == "it") "alpha-su-iphone" else "iphone-alpha"
    private const val KEY = "iphoneLine"
    private const val DUE = "due"
    private const val DONE = "done"

    /** Said at each start; the first one decides: [updated] when the data folder was a Trackhop's already. */
    fun atStart(env: ServerEnv, updated: Boolean, on: Boolean = ON) {
        val ui = env.keyValues("ui")
        if (on && ui[KEY] == null) ui[KEY] = if (updated) DUE else DONE
    }

    fun shown(env: ServerEnv, on: Boolean = ON): Boolean = on && env.keyValues("ui")[KEY] == DUE

    fun close(env: ServerEnv) { env.keyValues("ui")[KEY] = DONE }
}

/** The line itself, looking as [updateBanner] does, with its Close; "" when it is not to be shown. */
internal fun Web.iphoneLine(): String {
    if (!IphoneLine.shown(env)) return ""
    return """<div class="update-note closable"><span>${th("web_iphone_alpha", """<a href="${h(IphoneLine.guide)}">""")}</span>""" +
        """<form method="post" action="/settings"><input type="hidden" name="action" value="iphone-line"><button aria-label="${h(tx("ai_done_close"))}">×</button></form></div>"""
}
