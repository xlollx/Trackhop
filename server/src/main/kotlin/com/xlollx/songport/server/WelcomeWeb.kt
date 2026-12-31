package com.xlollx.songport.server

import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h

/**
 * The first start, as in the app (ui/OnboardingScreen.kt): what Trackhop does, the style, the three moves, how sign-ins are
 * kept. It stands in the place of the first page ("/", the same address and answer 200) of a Trackhop just installed, for each
 * person once, until it is skipped or ended; never after an update, nor where there is a service or a sync already.
 */
internal object Welcome {
    private const val KEY = "welcome"
    private const val DUE = "due"
    private const val DONE = "done"
    const val PAGES = 4

    /** Said at each start; the first one decides: [updated] when the data folder was a Trackhop's already. */
    fun atStart(env: ServerEnv, updated: Boolean) {
        val ui = env.keyValues("ui")
        if (ui[KEY] == null) ui[KEY] = if (updated) DONE else DUE
    }

    fun due(env: ServerEnv): Boolean = env.keyValues("ui")[KEY] == DUE && env.store.data.jobs.isEmpty() &&
        Providers.connectors().none { it.requiresAuth && it.isConnected(env) }

    fun done(env: ServerEnv) { env.keyValues("ui")[KEY] = DONE }

    /** The app's marks on its first page, those this server offers. */
    val SERVICES = listOf("spotify", "apple", "ytm", "amazon", "tidal", "deezer", "qobuz_web", "soundcloud", "anghami_web", "subsonic", "jellyfin", "emby", "plex")

    val CSS = """
.welcome .head{position:absolute;width:1px;height:1px;overflow:hidden;clip-path:inset(50%)}.welcome footer{display:none}
§§ .wlc{max-width:640px;margin:0 auto;padding-bottom:88px}
§§ .wlc .art{display:flex;flex-direction:column;align-items:center;gap:20px;padding:32px 24px;border-radius:28px;background:linear-gradient(12deg,#000 calc(74% - 340px),#400000 calc(74% - 4px),#421aff calc(74% + 4px),#59ffff calc(74% + 40px),#fff calc(74% + 305px));color:#fff}
§§ .wlc .art .tile{width:88px;height:88px}§§ .wlc .art .tile svg{width:100%;height:100%}§§ .wlc .art .wm{height:36px;width:auto}
§§ .wlc .marks{display:flex;flex-wrap:wrap;justify-content:center;gap:10px}
§§ .wlc .signs{display:flex;align-items:center;gap:8px}§§ .wlc .signs i{font-style:normal;opacity:.7}
§§ .wlc .sign{display:grid;place-items:center;width:56px;height:56px;border-radius:50%;background:rgba(255,255,255,.18)}§§ .wlc .sign.big{width:72px;height:72px}§§ .wlc .sign svg{width:50%;height:50%}
§§ .wlc h2{color:var(--ink);letter-spacing:normal;text-transform:none;font-weight:700;margin:24px 0 8px;font-size:28px;line-height:1.2}
§§ .wlc .big-t{font-size:16px;line-height:1.5}
§§ .wlc .step{display:flex;align-items:center;gap:14px;margin:10px 0;padding:14px 16px}§§ .wlc .step p{margin:2px 0 0}
§§ .wlc .step .on{display:grid;place-items:center;flex:none;width:44px;height:44px;border-radius:14px;background:var(--surface-2)}§§ .wlc .step svg{width:24px;height:24px}
§§ .wlc .styles{display:grid;gap:6px;margin:16px 0;padding:0;border:0}
§§ .wlc .styles button{display:flex;justify-content:flex-start;align-items:center;gap:14px;width:100%;min-height:56px;padding:8px 10px;border:2px solid transparent;border-radius:16px;background:none;color:var(--ink);box-shadow:none;text-align:left;font-weight:400}
§§ .wlc .styles button[aria-pressed=true]{border-color:var(--ink)}§§ .wlc .styles small{display:block;color:var(--ink-2);font-size:13px}§§ .wlc .styles b{font-weight:500;font-size:16px}
§§ .wlc .styles .sw{position:relative;flex:none;width:40px;height:40px;border-radius:10px;border:1px solid rgba(128,128,128,.6);overflow:hidden}
§§ .wlc .sw::before,§§ .wlc .sw::after{content:"";position:absolute;left:5px;right:5px;height:10px;border-radius:3px;background:var(--c)}§§ .wlc .sw::before{top:13px}§§ .wlc .sw::after{top:25px}
§§ .wlc .modes{display:flex;gap:8px}§§ .wlc .modes button{flex:1;padding:9px 6px;background:none;color:var(--ink);border:1px solid var(--line);box-shadow:none}§§ .wlc .modes button[aria-pressed=true]{background:var(--accent);color:var(--accent-ink);border-color:transparent}
§§ .wlc .foot{position:fixed;left:0;right:0;bottom:0;z-index:5;padding:12px 16px calc(12px + env(safe-area-inset-bottom));background:var(--bg)}
§§ .wlc .foot>div{display:grid;grid-template-columns:1fr auto 1fr;align-items:center;gap:12px;max-width:640px;margin:0 auto}
§§ .wlc .foot form{margin:0}§§ .wlc .foot .go{justify-self:end}§§ .wlc .foot button,§§ .wlc .foot .button{min-height:48px}§§ .wlc .foot .button{display:inline-flex;align-items:center}
§§ .wlc .foot .quiet{background:none;color:var(--ink-2);box-shadow:none;padding-left:4px;text-align:left}
§§ .wlc .dots{display:flex;gap:6px}§§ .wlc .dots i{width:8px;height:8px;border-radius:4px;background:var(--line)}§§ .wlc .dots i.on{width:22px;background:var(--accent)}
@media (max-width:599px){.welcome .top{display:none}§§ .wlc .art{margin:0 -16px;padding-top:calc(40px + env(safe-area-inset-top));border-radius:0}}
""".trim()
}

private fun sign(icon: String, big: Boolean = false) = """<span class="sign${if (big) " big" else ""}">${SettingsRows.icon(icon)}</span>"""

/** [Welcome]'s page [at] (0 to 3), at "/" with ?welcome=. */
internal fun Web.welcomePage(r: Web.Req) {
    val at = (r.query["welcome"]?.toIntOrNull() ?: 0).coerceIn(0, Welcome.PAGES - 1)
    val phone = Auth.appRedirect != null
    fun button(what: String, label: String, css: String, more: String = "") =
        """<form method="post" action="/welcome"><input type="hidden" name="action" value="$what">$more<button class="$css">$label</button></form>"""
    val body = StringBuilder("""<div class="wlc">""")
    when (at) {
        0 -> {
            val marks = Welcome.SERVICES.mapNotNull { id -> Providers.services().firstOrNull { it.serviceId == id } }.distinctBy { it.serviceId }
            body.append("""<div class="art">${Html.MARK_TILE}${Html.WORDMARK}<div class="marks">${marks.joinToString("") { Html.logo(it.serviceId, it.brandColor, it.displayName, 44) }}</div></div>
<h2 aria-hidden="true">${th("onboarding_title")}</h2><p class="muted big-t">${th("onboarding_intro")}</p>""")
            // The set-up of another Trackhop, by its file.
            body.append(button("restore", if (phone) th("onboarding_other_phone") else th("web_welcome_bring"), "secondary"))
        }
        1 -> {
            val style = Look.style(env); val theme = Theme.of(env)
            val about = mapOf("vinyl" to "theme_style_vinyl_desc", "classic" to "theme_style_classic_desc", "satin" to "theme_style_satin_desc", "walnut" to "theme_style_walnut_desc")
            // Page and card of each style, light (docs/desktop's own colours): a small picture, not the style itself.
            val face = mapOf("vinyl" to "#eceae5;--c:#fcfbf8", "classic" to "#f2f2f7;--c:#fff", "satin" to "#c9cdd2;--c:#e6e9ec", "walnut" to "linear-gradient(#7a4a28 28%,#d9cfbd 28%);--c:#eee6d7")
            body.append("""<h2>${th("onboarding_style_title")}</h2><p class="muted big-t">${th("onboarding_style_text")}</p><div class="styles" role="group" aria-label="${th("settings_theme_style")}">""")
            for ((key, name) in Look.STYLES) body.append("""<form method="post" action="/welcome"><input type="hidden" name="action" value="style"><button name="style" value="$key" aria-pressed="${key == style}"><span class="sw" style="background:${face.getValue(key)}"></span><span><b>${h(name)}</b><small>${th(about.getValue(key))}</small></span></button></form>""")
            body.append("""</div><form class="modes" method="post" action="/welcome" role="group" aria-label="${th("settings_theme")}"><input type="hidden" name="action" value="theme">""")
            for ((key, name) in Theme.ALL) body.append("""<button name="theme" value="$key" aria-pressed="${key == theme}">${h(name)}</button>""")
            body.append("</form>")
        }
        2 -> {
            body.append("""<div class="art"><div class="signs">${sign("account")}<i>→</i>${sign("listadd")}<i>→</i>${sign("sync")}</div></div>""")
            for ((n, icon) in listOf("account", "listadd", "schedule").withIndex()) body.append("""<div class="card step"><span class="on">${SettingsRows.icon(icon)}</span><div><b>${th("onboarding_step${n + 1}_title")}</b><p class="muted">${th("onboarding_step${n + 1}_desc")}</p></div></div>""")
        }
        else -> {
            body.append("""<div class="art">${sign("lock", big = true)}</div><h2>${th("security_title")}</h2>""")
            body.append(if (phone) """<p class="big-t">${th("onboarding_security")}</p><p class="muted">${th("onboarding_credentials")}</p>""" else """<p class="big-t">${th("on_server_accounts_intro")}</p>""")
            val support = Html.supportMenu()
            body.append("""<div class="card"><h3>${th("free_why_title")}</h3><p class="muted">${if (support.isEmpty()) th("settings_free_note") else th("free_why_body")}</p>$support</div>""")
        }
    }
    val dots = (0 until Welcome.PAGES).joinToString("") { """<i${if (it == at) " class=\"on\"" else ""}></i>""" }
    val last = at == Welcome.PAGES - 1
    body.append("""<div class="foot"><div>${button("done", if (last) th("onboarding_start") else th("onboarding_skip"), "quiet")}<span class="dots" role="img" aria-label="${th("onboarding_page", at + 1, Welcome.PAGES)}">$dots</span><span class="go">""")
    body.append(if (last) button("connect", th("onboarding_connect_first"), "") else """<a class="button" href="/?welcome=${at + 1}">${th("onboarding_next")} →</a>""").append("</span></div></div></div>")
    send(r.ex, 200, Html.page(tx("onboarding_title"), body.toString(), version, null, edition, "welcome", null, showNav = false, theme = Theme.of(env), look = Look.attrs(env)))
}

/** A choice made on the welcome: a look is kept and shown at once, the rest ends it and goes where it says. */
internal fun Web.welcomeAction(r: Web.Req) {
    when (r.form["action"]) {
        "style" -> { Look.set(env, r.form["style"].orEmpty(), Look.texture(env), Look.fill(env)); return redirect(r.ex, "/?welcome=1") }
        "theme" -> { Theme.set(env, r.form["theme"].orEmpty()); return redirect(r.ex, "/?welcome=1") }
    }
    Welcome.done(env)
    redirect(r.ex, when (r.form["action"]) { "connect" -> "/connectors"; "restore" -> "/tools/backup"; else -> "/" })
}
