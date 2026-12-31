package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.ServerLocks
import kotlinx.coroutines.runBlocking

/**
 * Settings › Advanced › Coordinate with my server, as in the app (ui/ServerLocksDialog.kt): the address of the person's Trackhop
 * server and the API token made there. For Desktop and the iPhone app: a server itself is what the others take turns with.
 */
internal object ServerLocksWeb {
    /** Set by Desktop's start: this Trackhop is one of a person's devices. */
    @Volatile var desktop = false
    val offered: Boolean get() = desktop || Auth.appRedirect != null

    /** How this device calls itself on that server, for the others' notes. */
    val holder: String by lazy { if (Auth.appRedirect != null) "iPhone" else runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull().orEmpty().substringBefore('.').ifEmpty { "Trackhop Desktop" } }

    private fun shown(address: String) = address.removePrefix("http://").removePrefix("https://")

    fun row(env: ServerEnv): String {
        if (!offered) return ""
        val now = ServerLocks.config(env)
        val phone = Auth.appRedirect != null
        val about = now?.let { c -> shown(c.address) + (ServerLocks.via(env)?.let { (at, away) -> " · " + tx(if (away) "account_via_away" else "account_via_home", shown(at)) } ?: "") } ?: tx(if (phone) "server_locks_desc" else "web_server_locks_desc")
        // The token kept is never written in the page: an empty field leaves it as it is.
        return SettingsRows.fold("server-locks", "dns", tx("server_locks_title"), about, """<p class="muted">${th(if (phone) "help_server_locks_body" else "web_server_locks_desc")}</p>
<form method="post" action="/settings" class="set-f"><input type="hidden" name="action" value="server-locks"><label for="sl-a">${th("server_locks_address")}</label><input type="text" id="sl-a" name="address" inputmode="url" autocapitalize="none" autocorrect="off" spellcheck="false" required placeholder="http://192.168.1.10:8080" value="${h(now?.address)}">
<label for="sl-w">${th("login_url_away")}</label><input type="text" id="sl-w" name="away" inputmode="url" autocapitalize="none" autocorrect="off" spellcheck="false" placeholder="https://…" value="${h(now?.away)}"><p class="muted">${th("login_url_away_hint")}</p>
<label for="sl-t">${th("server_locks_token")}</label><input type="password" id="sl-t" name="token" autocomplete="off"${if (now != null) " placeholder=\"••••••••\"" else " required"}><p class="muted">${th("server_locks_token_hint")}</p>
<p><button>${th("web_lidarr_save")}</button>${if (now == null) "" else """ <button class="secondary" name="off" value="1" formnovalidate>${th("remove")}</button>"""}</p></form>""")
    }

    /** Saves the pair and tries it at once: what the server answers is said, and the address stays either way (it may be off now). */
    fun save(web: Web, r: Web.Req) {
        val env = web.env
        fun back(ok: Boolean, text: String) = web.redirect(r.ex, "/settings?${if (ok) "ok" else "err"}=${java.net.URLEncoder.encode(text, "UTF-8")}#server-locks")
        if (!offered) return web.redirect(r.ex, "/settings")
        if (r.form["off"] == "1") {
            ServerLocks.clear(env); env.log("server", "no longer coordinating with a server")
            return back(true, tx("web_lidarr_saved"))
        }
        val old = ServerLocks.config(env)
        val address = r.form["address"].orEmpty().trim()
        // The kept token goes on only to the server it was made on.
        val token = r.form["token"].orEmpty().trim().ifEmpty { old?.takeIf { ServerLocks.normalize(it.address) == ServerLocks.normalize(address) }?.token.orEmpty() }
        if (address.isEmpty() || token.isEmpty()) return back(false, tx(if (address.isEmpty()) "server_locks_address" else "server_locks_token") + "?")
        ServerLocks.save(env, ServerLocks.Config(address, token, r.form["away"].orEmpty().trim().ifEmpty { null }))
        env.log("server", "coordinating with ${ServerLocks.normalize(address)}")
        val answer = runCatching { runBlocking { ServerLocks(address, token, holder, { env.log("server", it) }).check() } }.getOrElse { ServerLocks.Check.Refused(it.message ?: it.javaClass.simpleName) }
        when (answer) {
            ServerLocks.Check.Ok -> back(true, tx("server_locks_ok"))
            ServerLocks.Check.Old -> back(false, tx("server_locks_old"))
            ServerLocks.Check.Token -> back(false, tx("server_locks_token_wrong"))
            is ServerLocks.Check.Unreachable -> back(false, tx(if (Auth.appRedirect != null) "server_locks_unreachable" else "web_server_locks_unreachable"))
            is ServerLocks.Check.Refused -> back(false, tx("server_locks_refused", answer.why))
        }
    }
}
