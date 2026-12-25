package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h

/**
 * The pages on a phone wear the app's look and move about as it does: the title large at the top left with the
 * round buttons beside it (or the way back and the title in a bar, on the inner pages), the app's five places in
 * a floating bar at the bottom, "New sync" floating over the list, a form's buttons pinned at the foot. On a phone on its side the places stand on a
 * rail at the left, as the app's. Everything here is plain links and a style sheet: the two small scripts at the
 * end only take the bar away while someone types and make "New sync" round while the page scrolls.
 *
 * A wider window (Desktop, a computer's browser) sees none of it: what is only for phones has the class "ph" and
 * is not displayed, what a phone does without has "wd", and every rule is inside [PHONE]. Measures and colours
 * are the app's (ui/ThemeChrome.kt, ui/Common.kt, ui/ThemeStyles.kt).
 */
internal object PhoneLook {
    /** A phone upright (the app's compact width: under 600). */
    private const val UPRIGHT = "(max-width:599px)"
    /** A phone on its side: low, touched, and no wider than the largest iPhone. */
    private const val SIDE = "(min-width:600px) and (max-width:960px) and (max-height:480px) and (pointer:coarse)"
    private const val PHONE = "$UPRIGHT,$SIDE"

    /** Material's icons, the ones the app shows in these places. */
    private val ICONS = mapOf(
        "sync" to "M12 4V1L8 5l4 4V6c3.31 0 6 2.69 6 6 0 1.01-.25 1.97-.7 2.8l1.46 1.46C19.54 15.03 20 13.57 20 12c0-4.42-3.58-8-8-8zm0 14c-3.31 0-6-2.69-6-6 0-1.01.25-1.97.7-2.8L5.24 7.74C4.46 8.97 4 10.43 4 12c0 4.42 3.58 8 8 8v3l4-4-4-4v3z",
        "account" to "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 3c1.66 0 3 1.34 3 3s-1.34 3-3 3-3-1.34-3-3 1.34-3 3-3zm0 14.2c-2.5 0-4.71-1.28-6-3.22.03-1.99 4-3.08 6-3.08 1.99 0 5.97 1.09 6 3.08-1.29 1.94-3.5 3.22-6 3.22z",
        "discover" to "M19 9l1.25-2.75L23 5l-2.75-1.25L19 1l-1.25 2.75L15 5l2.75 1.25L19 9zm-7.5.5L9 4 6.5 9.5 1 12l5.5 2.5L9 20l2.5-5.5L17 12l-5.5-2.5zM19 15l-1.25 2.75L15 19l2.75 1.25L19 23l1.25-2.75L23 19l-2.75-1.25L19 15z",
        "tools" to "M22.7 19l-9.1-9.1c.9-2.3.4-5-1.5-6.9-2-2-5-2.4-7.4-1.3L9 6 6 9 1.6 4.7C.4 7.1.9 10.1 2.9 12.1c1.9 1.9 4.6 2.4 6.9 1.5l9.1 9.1c.4.4 1 .4 1.4 0l2.3-2.3c.5-.4.5-1.1.1-1.4z",
        "settings" to "M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58c.18-.14.23-.41.12-.61l-1.92-3.32c-.12-.22-.37-.29-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54c-.04-.24-.24-.41-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58c-.18.14-.23.41-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z",
        "bell" to "M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z",
        "cup" to "M20 3H4v10c0 2.21 1.79 4 4 4h6c2.21 0 4-1.79 4-4v-3h2c1.11 0 2-.9 2-2V5c0-1.11-.89-2-2-2zm0 5h-2V5h2v3zM2 21h18v-2H2v2z",
        "history" to "M13 3c-4.97 0-9 4.03-9 9H1l3.89 3.89.07.14L9 12H6c0-3.87 3.13-7 7-7s7 3.13 7 7-3.13 7-7 7c-1.93 0-3.68-.79-4.94-2.06l-1.42 1.42C8.27 19.99 10.51 21 13 21c4.97 0 9-4.03 9-9s-4.03-9-9-9zm-1 5v5l4.28 2.54.72-1.21-3.5-2.08V8H12z",
        "list" to "M15 6H3v2h12V6zm0 4H3v2h12v-2zM3 16h8v-2H3v2zM17 6v8.18c-.31-.11-.65-.18-1-.18-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3V8h3V6h-5z",
        "search" to "M15.5 14h-.79l-.28-.27C15.41 12.59 16 11.11 16 9.5 16 5.91 13.09 3 9.5 3S3 5.91 3 9.5 5.91 16 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z",
        "select" to "M22 7h-9v2h9V7zm0 8h-9v2h9v-2zM5.54 11L2 7.46l1.41-1.41 2.12 2.12 4.24-4.24 1.41 1.41L5.54 11zm0 8L2 15.46l1.41-1.41 2.12 2.12 4.24-4.24 1.41 1.41L5.54 19z",
        "people" to "M16 11c1.66 0 2.99-1.34 2.99-3S17.66 5 16 5c-1.66 0-3 1.34-3 3s1.34 3 3 3zm-8 0c1.66 0 2.99-1.34 2.99-3S9.66 5 8 5C6.34 5 5 6.34 5 8s1.34 3 3 3zm0 2c-2.33 0-7 1.17-7 3.5V19h14v-2.5c0-2.33-4.67-3.5-7-3.5zm8 0c-.29 0-.62.02-.97.05 1.16.84 1.97 1.97 1.97 3.45V19h6v-2.5c0-2.33-4.67-3.5-7-3.5z",
    )

    fun icon(name: String): String = """<svg class="mi" aria-hidden="true" focusable="false" viewBox="0 0 24 24"><path fill="currentColor" d="${ICONS.getValue(name)}"/></svg>"""

    private class Place(val href: String, val name: String, val icon: String)

    /** The app's five places, in its order; what the app calls Accounts is Services on these pages. */
    private val PLACES = listOf(
        Place("/", "Syncs", "sync"), Place("/connectors", "Services", "account"), Place("/discover", "Discover", "discover"),
        Place("/tools", "Tools", "tools"), Place("/settings", "Settings", "settings"),
    )

    /** The tools the app keeps in Discover, in its order there; on a wide window they are among the Tools. */
    val DISCOVER = listOf(
        "/tools/hopback", "/tools/releases", "/tools/compat", "/tools/roast", "/tools/vanished", "/tools/overlap", "/tools/poster",
        "/tools/concerts", "/tools/venues", "/tools/diary", "/tools/setlists", "/tools/records", "/tools/alerts", "/tools/myrecords", "/tools/lifetime", "/tools/plex",
    )

    /** The place [path] (no leading slash) belongs to, or null (a page that does not exist). */
    internal fun placeOf(path: String): String? = when (path.substringBefore('/')) {
        "", "syncs", "multi", "notifications", "tofix" -> "/"
        "connectors", "playlists", "files" -> "/connectors"
        "discover" -> "/discover"
        "tools" -> if (("/" + path.split('/').take(2).joinToString("/")) in DISCOVER) "/discover" else "/tools"
        "settings", "log", "users", "account" -> "/settings"
        else -> null
    }

    /** Where Back leads on a phone when it is not where [Html.backTo] says: the pages that are places of their own on a wide window. */
    internal fun backTo(path: String): String? {
        val place = placeOf(path)
        val wide = Html.backTo(path)
        return when {
            PLACES.any { it.href == "/$path" } -> null
            wide == "/tools" && place == "/discover" -> place
            wide != null -> null
            else -> place ?: "/"
        }
    }

    /** What the <body> says of the page: one of the five places ("tab"), a page behind one ("in"), or one with nowhere to go yet ("bare"). */
    fun bodyClass(path: String, showNav: Boolean): String = when {
        !showNav -> "bare"
        PLACES.any { it.href == "/$path" } -> "tab" + if (path == "settings") " about" else if (path.isEmpty() || path == "connectors") " adds" else ""
        else -> "in"
    }

    private val SWITCH = Regex("""<label class="check"(><input type="checkbox"(?![^>]* (?:form=|value="(?!on")))[^>]*>)""")

    /**
     * What is on or off by itself (a box without a value of its own) has the class "sw": a switch at the end of its line
     * on a phone, as the app's. A box that picks something out of a list stays a box, as there.
     */
    fun switches(body: String): String = if ("class=\"check\"" in body) SWITCH.replace(body) { """<label class="check sw"${it.groupValues[1]}""" } else body

    /** The bar at the bottom of the five places, and only there: an inner page has Back, a form its own buttons, as in the app. The current place a pill with its name, the others their icon, named for a screen reader. */
    fun tabs(path: String): String {
        if (PLACES.none { it.href == "/$path" }) return ""
        val here = placeOf(path)
        return PLACES.joinToString("", """<nav class="tabs ph" aria-label="Trackhop">""", "</nav>") { p ->
            val on = p.href == here
            """<a href="${p.href}"${if (on) """ class="on" aria-current="page"""" else ""}>${icon(p.icon)}<span>${p.name}</span></a>"""
        }
    }

    /** The round buttons beside "Syncs", as the app's: Sync all (with [syncAll]), the bell with the number of notices not read, the cup ([support]). */
    fun homeButtons(syncAll: Boolean, running: Boolean, unread: Int, support: String): String =
        (if (syncAll) """<form method="post" action="/syncs/all"><button class="rb go${if (running) " busy" else ""}" aria-label="${if (running) "Syncing…" else "Sync all now"}">${icon("sync")}</button></form>""" else "") +
            """<a class="rb bell" href="/notifications" aria-label="Notifications${if (unread > 0) ", $unread not read" else ""}">${icon("bell")}${com.xlollx.songport.notify.NotifyHistory.badge(unread, false)?.let { """<b aria-hidden="true">$it</b>""" } ?: ""}</a>""" + support

    /** On the line of the count, as the app: the magnifier that opens the search, and the way to pick several syncs ([select], its address). */
    fun homeLinks(find: Boolean, select: String?): String =
        (if (find) """<a class="ib ph" href="#find" aria-label="Find a sync">${icon("search")}</a>""" else "") +
            (select?.let { """<a class="ib ph" href="${h(it)}" aria-label="Select syncs">${icon("select")}</a>""" } ?: "")

    /** Cancel beside a form's button, on a phone, where the wide page has none (there, Back and the menu are in sight). */
    fun cancel(href: String): String = """ <a class="button secondary ph" href="$href">Cancel</a>"""

    /** The pages the app keeps behind another one: Playlists behind the services; the log, the server's people and one's own account in Settings. */
    fun rows(path: String, account: Html.Account?): String {
        fun row(href: String, name: String, about: String, icon: String) =
            """<a href="$href">${icon(icon)}<span><b>${h(name)}</b><small>${h(about)}</small></span></a>"""
        val rows = when (path) {
            "connectors" -> listOf(row("/playlists", "Playlists", "Browse, edit and copy between services", "list"))
            "settings" -> listOfNotNull(
                row("/log", "Log", "What Trackhop did, line by line", "history"),
                row("/users", "Users", "Who has an account on this server", "people").takeIf { account?.admin == true },
                account?.let { row("/account", it.name, "Your account on this server", "account") },
            )
            else -> return ""
        }
        return """<div class="card rows ph">${rows.joinToString("")}</div>"""
    }

    /**
     * While someone types, the bar goes (it would sit on the keyboard, over the field); it comes back a moment after,
     * so a tap on a button under it lands on the button. And "New sync" is round while the list scrolls, as in the app.
     */
    const val SCRIPT = """<script>(function(){var d=document.documentElement.classList,t,touch=window.matchMedia&&matchMedia('(pointer:coarse)');
function typed(n){return n&&(n.tagName==='TEXTAREA'||n.tagName==='INPUT'&&!/^(checkbox|radio|file|button|submit|color|range|hidden|reset)$/.test(n.type))}
document.addEventListener('focusin',function(e){if(touch&&touch.matches&&typed(e.target)){clearTimeout(t);d.add('typing')}});
document.addEventListener('focusout',function(){clearTimeout(t);t=setTimeout(function(){d.remove('typing')},250)});
if(document.body.classList.contains('adds'))window.addEventListener('scroll',function(){d[window.pageYOffset>24?'add':'remove']('down')},{passive:true})})()</script>"""

    /** The colours the app has and the pages did not: the bell's disc, the cup's, a switch, the names of a page's parts. */
    private fun tokens(): String {
        val sec = "sec" to "#0A6ABF|#63B3FF"
        val cup = arrayOf("cup" to "#FFE2A8|#4A3410", "cup-ink" to "#4A2C00|#FFDF9E")
        fun t(style: String, vararg t: Pair<String, String>) = LookCss.themed(style, "", linkedMapOf(sec, *cup, *t))
        return t("vinyl", "disc" to "#EDE6D6|#3D2F12", "disc-ink" to "#2A1D05|#F6E2B8", "sw" to "#141416|#E9C27A", "sw-dot" to "#FFFFFF|#0A0A0B", "idle" to "#55524C|#A6A39D", "err-ink" to "#FFFFFF|#690005", "ring" to "#7E7A73|#807D78") +
            t("classic", "disc" to "#DCEBFF|#0B3A75", "disc-ink" to "#001D3D|#D6E8FF", "sw" to "#248A3D|#30D158", "sw-dot" to "#FFFFFF|#FFFFFF", "idle" to "#636366|#AEAEB2", "err-ink" to "#FFFFFF|#000000", "ring" to "#8E8E93|#8E8E93") +
            t("satin", "disc" to "#D7E3F6|#23477F", "disc-ink" to "#0B2350|#D7E3F6", "sw" to "#1F2125|#A9C5F5", "sw-dot" to "#E6E8EB|#1A1C20", "idle" to "#454A52|#AEB3BA", "err-ink" to "#FFFFFF|#601410", "ring" to "#6E747D|#8A9099") +
            t("walnut", "disc" to "#F7DCCB|#6B3410", "disc-ink" to "#3A1203|#FFDCC4", "sw" to "#A4461A|#F2A866", "sw-dot" to "#F3ECE0|#2A190C", "idle" to "#E0CDB6|#CDB9A2", "err-ink" to "#FFFFFF|#690005", "ring" to "#83756A|#8E7F70")
    }

    private const val ARROW = """url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath d='M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z'/%3E%3C/svg%3E")"""
    private const val PLUS = """url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath d='M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z'/%3E%3C/svg%3E")"""
    private const val CHEVRON = """url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath d='M10 6L8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z'/%3E%3C/svg%3E")"""

    private const val DOWN = """url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath fill='%238a867f' d='M7 10l5 5 5-5z'/%3E%3C/svg%3E")"""

    /** Upright and on its side. "§§" is the <html> of any style, as in [LookCss]. */
    private const val BOTH = """
§§ .ph{display:revert}§§ .wd{display:none}
§§{scroll-padding:76px 0 110px}
§§ body{padding-bottom:calc(104px + env(safe-area-inset-bottom))}
§§ body.adds{padding-bottom:calc(168px + env(safe-area-inset-bottom))}
§§ body.bare{padding-bottom:env(safe-area-inset-bottom)}§§ body.in{padding-bottom:calc(16px + env(safe-area-inset-bottom))}
§§ body:not(.bare)>.top{display:none}
§§ body.in>footer,§§ body.tab:not(.about)>footer{display:none}
§§ main{padding:0 16px 8px}
§§ .head{display:flex;align-items:center}
§§ .head h1{flex:1;min-width:0;margin:0}
§§ body.tab .head{flex-wrap:wrap;min-height:64px;padding:calc(8px + env(safe-area-inset-top)) 0 8px;margin:0 0 4px}
§§ body.tab .head h1{flex:1 0 auto;max-width:100%;font-size:var(--ttl-size);line-height:1.18}
§§ body.bare .head{padding:20px 0 12px}
§§ body.in .head{gap:4px;min-height:64px;margin:0 -16px 16px;padding:calc(8px + env(safe-area-inset-top)) 16px 8px 4px;background:var(--top-tex);color:var(--top-ink)}
§§ body.in .head h1{font-size:22px;line-height:1.27;font-weight:600;letter-spacing:-.15px}
§§ .back.ph~.back:not(.ph){display:none}
§§ .back{flex:none;display:block;position:relative;width:48px;height:48px;margin:0;padding:0;overflow:hidden;white-space:nowrap;text-indent:60px;background:none;box-shadow:none;border-radius:50%;color:inherit}
§§ .back:hover{background:none;color:inherit}
§§ .back::before{content:"";position:absolute;left:12px;top:12px;width:24px;height:24px;background:currentColor;-webkit-mask:$ARROW center/24px no-repeat;mask:$ARROW center/24px no-repeat}
§§ .back::after{display:none}
§§ .mi{flex:none;width:24px;height:24px;display:block}
§§ .acts{display:flex;align-items:center;flex:none;gap:8px;margin-inline-start:8px}
§§ .acts form{margin:0;display:block}
§§ .rb,§§ .acts .support>summary{position:relative;display:flex;align-items:center;justify-content:center;width:40px;height:40px;padding:0;border-radius:50%;background:var(--disc);color:var(--disc-ink);box-shadow:none}
§§ .rb::after,§§ .acts .support>summary::after{content:"";position:absolute;inset:-4px}
§§ .rb .mi,§§ .acts .mi{width:22px;height:22px}
§§ .rb.go{background:var(--btn-tex);color:var(--accent-ink)}
§§ .rb b{position:absolute;top:-4px;right:-4px;min-width:18px;height:18px;padding:0 4px;border-radius:9px;background:var(--err);color:var(--err-ink);font-size:11px;line-height:18px;text-align:center;box-shadow:0 0 0 2px var(--bg);-webkit-text-size-adjust:100%;text-size-adjust:100%}
§§ .acts .support>summary{background:var(--cup);color:var(--cup-ink)}
§§ .tabs{position:fixed;z-index:30;display:flex;background:var(--top-tex);color:var(--idle);-webkit-text-size-adjust:100%;text-size-adjust:100%}
§§ .tabs a{display:flex;align-items:center;justify-content:center;min-width:0;color:inherit;text-decoration:none;-webkit-tap-highlight-color:transparent}
§§ .tabs a.on{background:var(--nav-on);color:var(--nav-on-ink);box-shadow:var(--nav-on-sh)}
§§ .tabs a:focus-visible,§§ .rb:focus-visible,§§ .back:focus-visible,§§ summary:focus-visible,§§ .rows a:focus-visible,§§ .ib:focus-visible{outline:3px solid var(--link);outline-offset:2px}
§§.typing .tabs,§§.typing .fab{visibility:hidden}
§§ .fab{position:fixed;z-index:29;display:flex;align-items:center;gap:12px;height:56px;padding:0 20px 0 16px;border-radius:28px;font-size:14px;box-shadow:0 6px 16px rgba(0,0,0,.28)}
§§ .fab::before{content:"";flex:none;width:24px;height:24px;background:currentColor;-webkit-mask:$PLUS center/24px no-repeat;mask:$PLUS center/24px no-repeat}
§§ .pin{position:sticky;z-index:20;bottom:0;display:flex;flex-wrap:nowrap;gap:8px;margin:16px -16px 0;padding:10px 16px calc(10px + env(safe-area-inset-bottom));background:var(--bg)}
§§ .card .pin,§§ .card.pin{margin-bottom:-16px;border-radius:0 0 var(--card-r) var(--card-r);background:var(--surface)}
§walnut .card .pin{margin-left:-14px;margin-right:-14px}
§§ .pin>*{flex:1 1 0;min-width:0;min-height:48px;margin:0;display:flex;align-items:center;justify-content:center;text-align:center}
§§ .pin>.secondary:not(.save){order:-1;background:none;color:var(--ink);box-shadow:inset 0 0 0 1px var(--ring)}
§§ .pin>.save{background:var(--btn-tex);color:var(--accent-ink);box-shadow:var(--btn-sh)}
§§.typing .pin{position:static}
§§ .link-note{bottom:calc(92px + env(safe-area-inset-bottom));width:max-content}
§§ .dash{grid-template-columns:minmax(0,1fr)}
§§ .sel{display:none}§§ #find:not(:target):not(.on){display:none}
§§ .new-syncs{margin:0}§§ .new-syncs>.secondary{display:none}
§§ .hero{display:flex;flex-wrap:wrap;align-items:center;gap:0 12px;margin:0 0 12px;padding:0;background:none;box-shadow:none;border-radius:0;overflow:visible}
§§ .hero h2,§§ .hero form[action$="/syncs/all"]{display:none}
§§ .hero .more{display:none}
§§ .hero .muted{flex:1 1 auto;margin:8px 0;font-size:14px;font-weight:600;color:var(--ink)}
§§ .hero .actions{display:contents}
§§ .ib{display:flex;align-items:center;justify-content:center;order:5;width:44px;height:44px;margin:0 -8px;color:var(--ink-2)}
§§ .hero-link[href$="/tofix"]{order:9}
§§ .hero-link{margin:0;padding:12px 0;color:var(--link)}
§§ .card.rows{padding:4px 0;margin-bottom:12px}
§§ .rows a{display:flex;align-items:center;gap:16px;min-height:56px;padding:8px 16px;color:var(--ink);text-decoration:none}
§§ .rows a>.mi{color:var(--ink-3)}
§§ .rows a>span{flex:1;min-width:0}§§ .rows b{display:block;font-weight:500;font-size:16px}§§ .rows small{display:block;font-size:13px;color:var(--ink-3)}
§§ .rows a::after{content:"";flex:none;width:24px;height:24px;background:var(--ink-3);-webkit-mask:$CHEVRON center/24px no-repeat;mask:$CHEVRON center/24px no-repeat}
§§ .chips.ph{display:flex}
§§ .card:not(.tool):not(.rows){padding:16px;margin-bottom:12px}
§§ .adds .card[id^="sync-"]::after,§§ .adds .card[id^="multi-"]::after{display:none}
§§ .adds .card[id^="sync-"] .who,§§ .adds .card[id^="multi-"] .who{padding-inline-end:52px}
§§ .adds .card[id^="sync-"] .who .muted{display:block;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}§§ .adds .card[id^="sync-"] .who>div{min-width:0}
§§ .adds .card[id] form[action$="/run"],§§ .adds .card[id] form[action$="/stop"]{position:absolute;top:14px;right:14px}
§§ .adds .card[id] form[action$="/run"] button,§§ .adds .card[id] form[action$="/stop"] button{display:flex;align-items:center;justify-content:center;width:44px;height:44px;padding:0;border-radius:50%;background:var(--surface-2);color:var(--ink);box-shadow:none;font-size:0}
§§ .adds .card[id] form[action$="/run"] button::before,§§ .adds .card[id] form[action$="/stop"] button::before{content:"";width:0;height:0;margin-left:3px;border:7px solid transparent;border-left:11px solid currentColor;border-right:0}
§§ .adds .card[id] form[action$="/stop"] button::before{width:12px;height:12px;margin:0;border:0;background:currentColor}
§§ .adds .card[id] form[action$="/move"],§§ .adds .card[id^="multi-"]:not(.err) .actions>a.button.secondary[href*="/multi/"]{display:none}
§vinyl .card[id^="sync-"] .who,§vinyl .card[id^="multi-"] .who{padding-inline-end:60px}§walnut .card[id^="sync-"] .who,§walnut .card[id^="multi-"] .who{padding-inline-end:24px}
§walnut .card:not(.tool):not(.rows){padding:16px 24px}§satin .card[style*="--ja"]:not(.tool){padding-left:28px}
§§ .card[id^="sync-"] .who a,§§ .card[id^="multi-"] .who a{color:var(--ink);font-size:16px;font-weight:600}
§§ .card .who a>b{color:var(--ink)}
§§ .row>label.inline+*{flex:1 1 60%}
§§ .card[id]>div>.row>.actions:last-child{margin-inline-start:auto;justify-content:flex-end}
§§ h2{font-size:16px;line-height:1.4;margin:24px 0 10px;color:var(--sec);font-weight:600}
§§ main>h2:not([class])::before,§§ .dash-main>h2:not([class])::before{content:"";display:inline-block;width:4px;height:16px;margin-inline-end:10px;border-radius:2px;background:currentColor;vertical-align:-2px}
§§ .finder{margin:4px 0 8px}§§ .finder input[type=search]{min-width:min(12em,100%)}
§§ .card:not(.tool)>p:first-child,§§ .card>form:first-child>p:first-child{margin-top:0}§§ .card>p:last-child{margin-bottom:0}
§§ .card>.row>div[style="flex:1"]{flex:1 1 60%!important}
§§ input:not([type]),§§ input[type=text],§§ input[type=password],§§ input[type=url],§§ input[type=search],§§ input[type=number],§§ input[type=email],§§ input[type=date],§§ input[type=month],§§ input[type=time],§§ input[type=datetime-local],§§ select{min-height:48px;max-width:100%;padding:10px 14px;border:1px solid var(--ring);border-radius:var(--field-r);background-color:var(--surface);color:var(--ink);font:inherit;font-size:16px}
§§ .tools-find input[type=search]{padding-inline-start:42px}
§§ input[type=number]{width:7em}
§§ textarea,§§ input[type=file]{border:1px solid var(--ring);border-radius:var(--field-r);padding:12px 14px}
§§ select{-webkit-appearance:none;appearance:none;padding-inline-end:40px;text-overflow:ellipsis;background-image:$DOWN;background-repeat:no-repeat;background-position:right 10px center;background-size:24px}
§§ input::file-selector-button{margin-inline-end:12px;padding:8px 14px;border:0;border-radius:18px;background:var(--accent-2);color:var(--accent-2-ink);font:inherit;font-weight:600}
§§ .card>table.lines,§§ .lines tbody,§§ .lines td{display:block}§§ .lines thead{display:none}
§§ .lines tr{display:flex;flex-wrap:wrap;align-items:center;gap:2px 12px;padding:12px 0;border-top:1px solid var(--line)}§§ .lines tr:first-child{border-top:0}
§§ .lines td{padding:0;min-width:0}§§ .lines td.main{flex:1 0 100%;order:-1}§§ .lines td.main.to::before{content:"→ ";color:var(--ink-3)}§§ .lines td:empty{display:none}
§§ label>input[type=text],§§ label>input:not([type]){width:100%}
§§ .card[style*="overflow-x"]>table{min-width:640px}
§§ .card>h2:first-child{margin-top:0}§§ .nway-of>form>button{width:100%}
§§ .nway-choice{border-color:var(--ring);margin-top:12px}§§ .nway-choice>*+*{border-color:var(--ring)}
§§ .nway-choice.kind .on{background:var(--accent-2);color:var(--accent-2-ink)}§§ .nway-choice.kind .on::before{content:"✓"}
§§ .chip{min-height:36px;padding:6px 14px;font-size:14px}
§§ input,§§ select,§§ textarea{accent-color:var(--accent)}
§§ input[type=checkbox],§§ input[type=radio]{flex:none;width:20px;height:20px}
§§ label.sw>input[type=checkbox]{-webkit-appearance:none;appearance:none;flex:none;width:52px;height:32px;margin:0;border:2px solid var(--ring);border-radius:16px;cursor:pointer;background:radial-gradient(circle at 14px 50%,var(--ring) 0 7.5px,transparent 8.5px) var(--surface-2);background-origin:border-box;background-clip:border-box}
§§ label.sw>input[type=checkbox]:checked{border-color:transparent;background:radial-gradient(circle at 36px 50%,var(--sw-dot) 0 11.5px,transparent 12.5px) var(--sw);background-origin:border-box;background-clip:border-box}
§§ label.sw>input[type=checkbox]:disabled{opacity:.45}
§§ label.sw>input[type=checkbox]:focus-visible{outline:3px solid var(--link);outline-offset:2px}
§§ label.check{display:block;position:relative;min-height:44px;margin-top:0;margin-bottom:0;padding:10px 0 10px 32px;font-size:15px}
§§ label.check.inline{display:inline-block}
§§ li>label.check{display:inline-block!important}§§ label.check>.logo{vertical-align:middle;margin-inline-end:10px}
§§ label.check>input{position:absolute;top:12px;left:0;margin:0}
§§ label.sw{padding:11px 64px 11px 0}
§§ label.sw>input[type=checkbox]{position:absolute;top:50%;right:0;left:auto;margin-top:-16px}
§§ .support[open]>summary::before{content:"";position:fixed;z-index:59;top:0;right:0;bottom:0;left:0;background:rgba(0,0,0,.5);cursor:default}
§§ .top .support .pop,§§ .acts .support .pop,§§ footer .support .pop{position:fixed;z-index:60;top:auto;right:0;bottom:0;left:0;width:auto;max-width:640px;max-height:80vh;margin:0 auto;overflow:auto;border:0;border-radius:28px 28px 0 0;padding:36px 16px calc(24px + env(safe-area-inset-bottom))}
§§ .support .pop::before{content:"";position:absolute;top:16px;left:50%;width:32px;height:4px;margin-left:-16px;border-radius:2px;background:var(--ink-3)}
@media (prefers-reduced-motion:no-preference){§§ .busy .mi{animation:mi-turn 1.4s linear infinite}@keyframes mi-turn{to{transform:rotate(360deg)}}}
"""

    private const val UP = """
§§ .tabs{left:calc(16px + env(safe-area-inset-left));right:calc(16px + env(safe-area-inset-right));bottom:max(10px,env(safe-area-inset-bottom));height:64px;gap:2px;padding:6px;border-radius:32px;box-shadow:0 0 0 1px var(--line),0 8px 24px rgba(0,0,0,.22)}
§§ .tabs a{flex:1 1 0;height:52px;padding:0 6px;border-radius:26px}
§§ .tabs a.on{flex-grow:2.3;gap:4px}
§§ .tabs a>span{font-size:14px;font-weight:500;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
§§ .tabs a:not(.on)>span{position:absolute;width:1px;height:1px;overflow:hidden;clip:rect(0 0 0 0)}
§classic .tabs{background:var(--surface)}§classic .tabs a{flex:1 1 0;flex-direction:column;gap:0;padding:0 2px;border-radius:16px}§classic .tabs a.on{flex:1 1 0;gap:0;background:none;color:var(--accent)}
§classic .tabs a>span,§classic .tabs a:not(.on)>span{position:static;width:auto;height:auto;max-width:100%;clip:auto;font-size:11px;line-height:16px}
§§ .fab{right:calc(16px + env(safe-area-inset-right));bottom:calc(max(10px,env(safe-area-inset-bottom)) + 80px)}
§§.down .fab{gap:0;width:56px;padding:0 16px;font-size:0}
@media (min-height:500px){§§ body.in .head{position:sticky;top:0;z-index:22}}
"""

    private const val ON_SIDE = """
§classic .tabs{background:var(--surface)}
§§ body{padding:0 env(safe-area-inset-right) calc(24px + env(safe-area-inset-bottom)) calc(80px + env(safe-area-inset-left))}
§§ body.adds{padding-bottom:calc(24px + env(safe-area-inset-bottom))}§§ body.bare,§§ body.in{padding-left:env(safe-area-inset-left)}§§ body.in{padding-bottom:calc(16px + env(safe-area-inset-bottom))}
§§ .tabs{top:0;bottom:0;left:0;width:calc(80px + env(safe-area-inset-left));padding:4px 0 4px env(safe-area-inset-left);flex-direction:column;justify-content:center;overflow-y:auto;border-right:1px solid var(--line)}
§§ body.adds .tabs{justify-content:flex-start;padding-top:72px}
§§ .tabs a{flex:0 0 auto;flex-direction:column;height:48px;margin:0 6px;border-radius:16px}
§§ .tabs a>span{font-size:11px;line-height:14px}
§§ .fab{left:calc(12px + env(safe-area-inset-left));top:8px;z-index:31;gap:0;width:56px;padding:0 16px;font-size:0;border-radius:16px}
§§ .link-note{bottom:16px}
§§.typing .tabs{visibility:visible}
"""

    val CSS: String by lazy {
        val css = "\n/* phones */\n.ph{display:none}\n" + "@media $PHONE{" + tokens() + BOTH + "}\n@media $UPRIGHT{$UP}\n@media $SIDE{$ON_SIDE}\n"
        LookCss.names(css).lines().filter { it.isNotBlank() }.joinToString("\n") + "\n"
    }
}
