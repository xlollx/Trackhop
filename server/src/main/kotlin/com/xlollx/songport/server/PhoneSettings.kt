package com.xlollx.songport.server

/** What the iPhone app asks of its own side, on its Settings page: only there ([Auth.appRedirect]). Its texts are in server/src/phone. */
object PhoneSettings {
    private const val FILE = "phone"
    private const val LONG = "long-sync"
    private val CHOICES = listOf("ask", "keep", "leave")
    /** Set by the app where iOS lets a sync go on off the screen (26 and later): "leave" is then no stop, and there is nothing to ask. */
    @Volatile var goesOn = false

    /** Links the app takes for itself: the log as a file in iOS's share sheet, and a GitHub issue filled in with it. */
    const val SHARE_LOG = "songport://log/share"
    const val REPORT_LOG = "songport://log/report"

    /** The log to send, as Android's: the same summary, the same cleaning. [phone]: what only the app's own side knows. A week, as much as fits a message. */
    fun report(env: ServerEnv, version: String, phone: String): String =
        Diagnostics.report(env, "Trackhop for iPhone", version, System.currentTimeMillis() - 7 * 86_400_000L, names = true, more = phone)
    private fun q(s: String) = java.net.URLEncoder.encode(s, Charsets.UTF_8)
    /** A new GitHub issue with as much of [report] as fits a link, and whether some was left out: the whole is then in the clipboard, as on Android. */
    fun issue(report: String): Pair<String, Boolean> {
        val fits = Issues.forLink(report, 5_500); val cut = fits.length < report.length
        return "https://github.com/xlollx/Trackhop/issues/new?title=" + q("[iPhone] ") + "&body=" + q("<!-- Describe what you were doing. Issues are public: read the text below first. Trackhop takes out the keys, addresses and account names it recognizes; names of playlists, songs and artists stay. -->\n\n```\n$fits\n```" +
            if (cut) "\n\n<!-- The full report is in your clipboard: paste it below if you like. -->\n" else "") to cut
    }

    /** One of the app's own sentences, in the language of the pages. */
    fun say(name: String, vararg args: Any): String = tx(name, *args)
    /** 1234 as the pages' language writes it. */
    fun number(n: Int): String = "%,d".format(Language.locale, n)
    /** The language of what the app says by itself: chosen in Settings, or the phone's. */
    fun language(): String = Language.locale.toLanguageTag()
    /** The first of the phone's languages that Trackhop has. */
    fun spoken(preferred: List<String>): String = preferred.firstOrNull { Language.of(it) != null } ?: "en"

    /** Under "Paused since …": why, and how far the run got. */
    internal fun stopped(m: RunMarks.Mark): String = th("ios_stopped") + " " + if (m.total > 0) th("ios_reached", number(m.done), number(m.total)) else th("ios_nothing_lost")

    /** From here on every thread speaks the language [tag], then the one [env]'s person chose: a phone has one person. */
    fun speak(tag: String) { val t = Language.strings(Language.of(tag) ?: "en"); everywhere { t } }
    fun speakAll(env: ServerEnv) = everywhere { Language.unasked(env) }
    /** Set by the app ([everywhere] of the JVM does nothing): how a thread that was told nothing speaks. */
    internal var everywhere: (() -> Strings?) -> Unit = {}

    /** The theme of the pages, which the app's own windows follow. */
    fun theme(env: ServerEnv): String = Theme.of(env)

    /** While a long sync is at work: "ask", "keep" the screen on, or stop when the person "leave"s the app. */
    fun longSync(env: ServerEnv): String = env.keyValues(FILE)[LONG]?.takeIf { it in CHOICES } ?: "ask"
    fun keepLongSync(env: ServerEnv, choice: String) { if (choice in CHOICES) env.keyValues(FILE)[LONG] = choice }

    internal fun card(env: ServerEnv): String {
        val lock = env.store.data.settings.appLock; val long = longSync(env)
        return """<form method="post" action="/settings" class="card" id="phone"><input type="hidden" name="action" value="phone"><h3>${th("ios_this")}</h3>
<label class="check"><input type="checkbox" name="lock"${if (lock) " checked" else ""}> ${Html.h(env.text("security_lock"))}</label>
<p class="muted">${th("ios_lock_about")}</p>
<label for="long">${th("ios_long")}</label><select id="long" name="long">${(if (goesOn) listOf("leave", "keep") else CHOICES).joinToString("") { k -> """<option value="$k"${if (k == long) " selected" else ""}>${th(if (goesOn && k == "leave") "ios_long_go" else "ios_long_$k")}</option>""" }}</select>
<p class="muted">${th(if (goesOn) "ios_long_go_about" else "ios_long_about")}</p>
<p class="muted">${th("ios_daily")}</p>
<p><button>${th("web_lidarr_save")}</button></p></form>"""
    }

    internal fun save(env: ServerEnv, form: Map<String, String>) {
        env.store.updateSettings { it.copy(appLock = form["lock"] == "on") }
        keepLongSync(env, form["long"].orEmpty())
    }
}
