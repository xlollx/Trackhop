package com.xlollx.songport.server

/** What the iPhone app asks of its own side, on its Settings page: only there ([Auth.appRedirect]). */
object PhoneSettings {
    private const val FILE = "phone"
    private const val LONG = "long-sync"
    private val CHOICES = listOf("ask" to "Ask me each time", "keep" to "Keep the screen on", "leave" to "Stop when I leave Trackhop")

    /** What Trackhop runs on, in the pages' words. */
    internal fun device(): String = if (Auth.appRedirect != null) "this iPhone" else "this computer"

    /** What a sync just made waits for: on an iPhone no schedule starts it with the app closed. */
    internal fun runIt(): String = if (Auth.appRedirect != null) "Run it now." else "Run it now, or let the schedule start it."

    /** The theme of the pages, which the app's own windows follow. */
    fun theme(env: ServerEnv): String = Theme.of(env)

    /** While a long sync is at work: "ask", "keep" the screen on, or stop when the person "leave"s the app. */
    fun longSync(env: ServerEnv): String = env.keyValues(FILE)[LONG]?.takeIf { v -> CHOICES.any { it.first == v } } ?: "ask"
    fun keepLongSync(env: ServerEnv, choice: String) { if (CHOICES.any { it.first == choice }) env.keyValues(FILE)[LONG] = choice }

    internal fun card(env: ServerEnv): String {
        val lock = env.store.data.settings.appLock; val long = longSync(env)
        return """<form method="post" action="/settings" class="card" id="phone"><input type="hidden" name="action" value="phone"><h3>This iPhone</h3>
<label class="check"><input type="checkbox" name="lock"${if (lock) " checked" else ""}> ${Html.h(env.text("security_lock"))}</label>
<p class="muted">Face ID, Touch ID or the iPhone's code, at the start and after a minute away.</p>
<label for="long">Long syncs</label><select id="long" name="long">${CHOICES.joinToString("") { (k, name) -> """<option value="$k"${if (k == long) " selected" else ""}>$name</option>""" }}</select>
<p class="muted">iOS stops every app half a minute after it leaves the screen. A sync that is stopped goes on from where it was, and nothing is ever added twice.</p>
<p><button>Save</button></p></form>"""
    }

    internal fun save(env: ServerEnv, form: Map<String, String>) {
        env.store.updateSettings { it.copy(appLock = form["lock"] == "on") }
        keepLongSync(env, form["long"].orEmpty())
    }
}
