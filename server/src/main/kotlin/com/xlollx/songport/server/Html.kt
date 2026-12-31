package com.xlollx.songport.server

import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date

/** Small pieces of HTML for the server's pages: no template engine, no script beyond what a page needs. */
object Html {
    fun h(s: String?): String = (s ?: "").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

    /**
     * [s] inside a JavaScript string in quotes ('…'), for an inline handler: then [h] for the
     * attribute. The browser turns &#39; back into ' before the script runs, so [h] alone would let
     * a name with an apostrophe end the string.
     */
    fun js(s: String): String = s.replace("\\", "\\\\").replace("'", "\\'").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "").replace("<", "\\x3c")

    /** A moment as the page's language writes it; in English, and outside a page, "2026-12-25 09:30". */
    fun date(epoch: Long): String = when {
        epoch <= 0 -> tx("web_never")
        Language.tag == "en" -> SimpleDateFormat("yyyy-MM-dd HH:mm").format(Date(epoch))
        else -> Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault()).let {
            it.toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Language.locale)) + " " + it.format(DateTimeFormatter.ofPattern("HH:mm"))
        }
    }

    /** A button that posts to [action]: every change goes through POST, never a link. */
    fun postButton(action: String, label: String, style: String = "", fields: Map<String, String> = emptyMap(), confirm: String? = null): String =
        """<form method="post" action="${h(action)}" class="inline"${confirm?.let { " onsubmit=\"return confirm('${h(js(it))}')\"" } ?: ""}>""" +
            fields.entries.joinToString("") { (k, v) -> """<input type="hidden" name="${h(k)}" value="${h(v)}">""" } +
            """<button class="${h(style)}">${h(label)}</button></form>"""

    /** Where the engine runs: in a container ([SERVER]) or as an app on the user's computer ([DESKTOP]). */
    /** [stage]: Docker server was a beta from 0.4.0 and Trackhop Desktop from 0.4.1; both are out of it ("") since 0.8.1/2.3, keep the paths for a future "alpha"/"beta". */
    enum class Edition(private val own: String, val guide: String, val stage: String) {
        SERVER("Trackhop server", "https://trackhop.org/guide/docker", ""),
        DESKTOP("Trackhop Desktop", "https://trackhop.org/guide/desktop", ""),
        ;
        /** The iPhone app is Desktop's own edition, in a window of its own. */
        val product: String get() = if (Auth.appRedirect != null) "Trackhop for iPhone" else own
    }

    /** The index of every guide page, with a search box at its top: the footer's way to the help. */
    const val GUIDES = "https://trackhop.org/guide/"

    /** The 2.3 icon (docs/assets/logo-icon.svg), the header's tile. */
    private const val MARK = """<svg aria-hidden="true" viewBox="0 0 256 256"><defs><linearGradient id="tb" gradientUnits="userSpaceOnUse" x1="128" y1="256" x2="128" y2="0" gradientTransform="rotate(12 128 128)"><stop offset=".42" stop-color="#000"/><stop offset=".74" stop-color="#400000"/><stop offset=".765" stop-color="#421aff"/><stop offset=".82" stop-color="#59ffff"/><stop offset="1" stop-color="#fff"/></linearGradient><clipPath id="tc"><rect width="256" height="256" rx="61"/></clipPath></defs><g clip-path="url(#tc)"><rect x="-40" y="-40" width="336" height="336" fill="url(#tb)"/><circle cx="112" cy="136" r="80" fill="rgba(255,255,255,.14)" stroke="rgba(255,255,255,.55)" stroke-width="2.5"/><circle cx="112" cy="136" r="72" fill="none" stroke="rgba(255,255,255,.28)" stroke-width="1.6"/><circle cx="112" cy="136" r="66" fill="none" stroke="rgba(255,255,255,.28)" stroke-width="1.6"/><circle cx="112" cy="136" r="60" fill="none" stroke="rgba(255,255,255,.28)" stroke-width="1.6"/><circle cx="112" cy="136" r="38" fill="none" stroke="rgba(255,255,255,.28)" stroke-width="1.6"/><circle cx="112" cy="136" r="31" fill="rgba(255,255,255,.20)"/><path d="M 112.00 86.00 A 50 50 0 1 1 63.94 122.22" fill="none" stroke="#fff" stroke-width="10" stroke-linecap="round"/><path d="M 51.85 120.83 L 68.62 105.88 L 74.92 127.45 Z" fill="#fff"/><circle cx="204" cy="44" r="17" fill="rgba(255,255,255,.18)" stroke="#fff" stroke-width="4"/><path d="M 204 44 L 204 113.6 L 153.0 164.7" fill="none" stroke="#fff" stroke-width="12" stroke-linecap="round" stroke-linejoin="round"/><circle cx="204" cy="44" r="7" fill="#fff"/><rect x="141.0" y="156.7" width="24" height="16" rx="4" transform="rotate(-45 153.0 164.7)" fill="#fff"/><rect x="219" y="120" width="6" height="58" rx="3" fill="rgba(255,255,255,.55)"/><rect x="212" y="140" width="20" height="10" rx="3" fill="#fff"/><circle cx="220" cy="214" r="13" fill="rgba(255,255,255,.18)" stroke="#fff" stroke-width="3.5"/><line x1="220" y1="214" x2="225.8" y2="207.1" stroke="#fff" stroke-width="3.5" stroke-linecap="round"/><ellipse cx="108" cy="147" rx="13.5" ry="11" transform="rotate(-20 108 147)" fill="#fff"/><rect x="116.0" y="114" width="6.4" height="33" rx="3.2" fill="#fff"/><path d="M 116.0 115 C 127.2 117 136.2 126 132.2 140 C 130.2 133 124.2 129 116.0 128 Z" fill="#fff"/><circle cx="112" cy="136" r="4.5" fill="#1a0b14" stroke="#fff" stroke-width="2"/></g></svg>"""

    /** The 2.3 wordmark (docs/assets/wordmark.svg) in the text colour of the header. */
    private const val WORDMARK = """<svg class="wm" aria-hidden="true" viewBox="0 0 862.85 213.74"><path fill="currentColor" fill-rule="evenodd" d="M814.08 173.62Q828.28 173.62 839.29 166.83Q850.29 160.04 856.57 148.31Q862.85 136.58 862.85 121.56Q862.85 106.54 856.57 94.81Q850.29 83.08 839.29 76.29Q828.28 69.5 814.08 69.5Q804 69.5 795.56 73.62Q791.38 75.66 787.95 78.46V71.56H756.47V213.74H787.54V164.76Q791.12 167.65 795.56 169.71Q804 173.62 814.08 173.62ZM218.11 173.62Q228.19 173.62 236.42 169.71Q241.71 167.19 245.68 163.45V171.56H276.54V71.56H245.68V79.81Q241.64 75.97 236.32 73.41Q228.19 69.5 218.11 69.5Q204.32 69.5 193.52 76.29Q182.72 83.08 176.44 94.81Q170.16 106.54 170.16 121.56Q170.16 136.58 176.44 148.31Q182.72 160.04 193.52 166.83Q204.32 173.62 218.11 173.62ZM687.43 162.82Q703.07 162.82 715.42 155.93Q727.76 149.04 734.97 137.1Q742.17 125.17 742.17 110.35Q742.17 95.54 734.97 83.71Q727.76 71.87 715.42 65.08Q703.07 58.29 687.43 58.29Q671.8 58.29 659.45 65.19Q647.11 72.08 639.9 83.81Q632.7 95.54 632.7 110.35Q632.7 125.17 639.9 137.1Q647.11 149.04 659.55 155.93Q672 162.82 687.43 162.82ZM592.79 145.8 624.16 143.06 618.58 79.31Q617.59 68.04 612.03 59.95Q606.47 51.87 597.23 47.82Q588 43.77 576.31 44.8Q564.84 45.8 556.44 51.39Q553.01 53.67 550.29 56.57L545.34 0L513.98 2.74L527 151.56L558.36 148.81L553.39 92.04Q552.94 86.91 554.85 82.72Q556.75 78.52 560.46 76.03Q564.16 73.54 569.29 73.09Q576.67 72.44 581.91 76.84Q587.14 81.23 587.83 89.02ZM459.47 171.56H496.5L457.88 118.7L494.44 71.56H459.26L426.95 116.29V22.18H395.47V171.56H426.95V123.37ZM22.63 140.69C22.63 145.04 24.4 148.98 27.24 151.82L46.98 171.56H58.43L74.97 155.03L56.29 136.35C54.93 134.77 54.12 132.71 54.12 130.46H54.12V98.31H76.75V71.56H54.12V30.2H22.63V71.56H0V98.31H22.63ZM344.24 173.82Q356.38 173.82 366.26 169.6Q376.13 165.39 383.95 157.15L363.99 136.99Q360.49 140.9 355.66 143.06Q350.82 145.22 344.65 145.22Q338.07 145.22 332.72 142.13Q327.37 139.05 324.38 133.7Q321.4 128.35 321.4 121.35Q321.4 114.36 324.38 109.11Q327.37 103.86 332.61 100.88Q337.86 97.9 344.65 97.9Q350.62 97.9 355.25 99.75Q359.88 101.6 363.37 105.51L383.54 85.34Q375.93 77.32 366.15 73.31Q356.38 69.29 344.65 69.29Q329.01 69.29 316.46 76.08Q303.91 82.87 296.6 94.71Q289.3 106.54 289.3 121.56Q289.3 136.37 296.5 148.31Q303.7 160.24 316.26 167.03Q328.81 173.82 344.24 173.82ZM91.36 171.56H122.84V116.62Q122.84 106.95 127.47 102.11Q132.1 97.28 139.92 97.28Q143.83 97.28 146.91 98.51Q150 99.75 152.06 102.01L170.78 78.35Q166.67 73.82 161.21 71.66Q155.76 69.5 148.56 69.5Q132.1 69.5 122.84 79.17V71.56H91.36ZM714.18 110.46C714.18 125.8 702.21 138.23 687.43 138.23C672.66 138.23 660.69 125.8 660.69 110.46C660.69 95.11 672.66 82.68 687.43 82.68C702.21 82.68 714.18 95.11 714.18 110.46ZM224.49 145.22Q218.11 145.22 212.96 142.13Q207.82 139.05 204.94 133.7Q202.06 128.35 202.06 121.56Q202.06 114.56 205.04 109.21Q208.02 103.86 213.07 100.88Q218.11 97.9 224.69 97.9Q231.28 97.9 236.32 100.88Q241.36 103.86 244.14 109.21Q246.91 114.56 246.91 121.56Q246.91 131.85 240.74 138.53Q234.57 145.22 224.49 145.22ZM808.32 145.22Q801.94 145.22 796.8 142.13Q791.65 139.05 788.87 133.7Q786.1 128.35 786.1 121.56Q786.1 114.56 788.98 109.21Q791.86 103.86 796.9 100.88Q801.94 97.9 808.52 97.9Q815.11 97.9 820.15 100.88Q825.19 103.86 828.07 109.21Q830.95 114.56 830.95 121.56Q830.95 128.35 828.07 133.7Q825.19 139.05 820.15 142.13Q815.11 145.22 808.32 145.22ZM696.49 110.46C696.49 105.46 692.43 101.4 687.43 101.4C682.43 101.4 678.38 105.46 678.38 110.46C678.38 115.46 682.43 119.51 687.43 119.51C692.43 119.51 696.49 115.46 696.49 110.46Z"/></svg>"""

    /**
     * In Desktop's own window, a link to another site opens in the system's browser: the window only
     * shows Trackhop (and a service's sign-in, which a form starts, not a link).
     */
    private const val DESKTOP_LINKS = """<script>document.addEventListener('click',function(e){var a=e.target.closest&&e.target.closest('a[href]');if(!a||a.host===location.host)return;e.preventDefault();location.href='trackhop-external:'+a.href})</script>"""

    /**
     * On an iPhone or an iPad the text follows the size chosen in Settings › Display (Safari gives it only to pages that
     * ask, in the system's own body font: 17 px at the ordinary size). Nowhere else: a Mac has no such setting and no touch screen.
     */
    private const val TEXT_SIZE = """<script>(function(){if(!navigator.maxTouchPoints||!window.CSS||!CSS.supports('font','-apple-system-body'))return;var d=document.documentElement,s=document.createElement('span');s.style.font='-apple-system-body';d.appendChild(s);var k=parseFloat(getComputedStyle(s).fontSize)/17;d.removeChild(s);if(k>1.02||k<.98)d.style.webkitTextSizeAdjust=Math.round(Math.min(k,2)*100)+'%'})()</script>"""

    /**
     * A field takes the name of the label written just before it: a screen reader (VoiceOver, TalkBack, NVDA) says it, and a
     * tap on the words lands in the field. Written on the field itself where it has an example too ([placeholder]): VoiceOver
     * on iOS 15 reads the example instead of the name. Forms are written all over the server: said once here, so none can forget it.
     */
    internal const val FIELD_NAMES = """<script>(function(){var n=0;document.querySelectorAll('label:not([for])').forEach(function(l){if(l.control)return;var F='input,select,textarea',f=l.nextElementSibling,i=0;while(f&&i++<3&&f.matches('p,small,span')&&!f.querySelector(F))f=f.nextElementSibling;if(f&&!f.matches(F))f=f.matches('label,form')?null:f.querySelector(F);if(!f||/^(hidden|radio|checkbox)$/.test(f.type)||f.labels&&f.labels.length)return;if(!f.id)f.id='said-'+(++n);l.htmlFor=f.id});document.querySelectorAll('input[placeholder],textarea[placeholder]').forEach(function(f){if(f.labels&&f.labels.length&&!f.hasAttribute('aria-label'))f.setAttribute('aria-label',[].map.call(f.labels,function(l){return l.contains(f)?l.firstChild.textContent||'':l.textContent}).join(' ').trim()||f.placeholder)})})()</script>"""

    private val NAV get() = listOf("/" to th("tab_syncs"), "/playlists" to th("test_playlists"), "/connectors" to th("discover_wrapped_services"), "/tools" to th("tab_tools"), "/log" to th("tab_log"), "/notifications" to th("bell_title"), "/settings" to th("tab_settings"))

    /**
     * A service's mark as the app draws it: its glyph (ServiceMarks) white on a circle in its brand
     * colour; a folder or a server icon for File and Subsonic; the initial otherwise. With [ring]
     * ("#RRGGBB", an account's colour, AccountColors) a ring a gap away round it, as the app draws
     * it: the mark itself keeps the brand's colours, and the layout does not move.
     */
    fun logo(serviceId: String?, brandColor: Long?, name: String, size: Int = 32, ring: String? = null): String {
        val color = brandColor?.let { "#%06X".format(it and 0xFFFFFF) } ?: "#6E6878"
        val glyph = com.xlollx.songport.providers.ServiceMarks.pathData(serviceId)?.let { """<svg viewBox="0 0 24 24"><path fill="#fff" d="$it"/></svg>""" }
            ?: when (serviceId) {
                // Line-style marks, as the app's Outlined icons: Kodi (a screen) and 1001 Albums Generator (a record).
                "kodi" -> """<svg viewBox="0 0 24 24"><path fill="#fff" d="M21 3H3c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h5v2h8v-2h5c1.1 0 1.99-.9 1.99-2L23 5c0-1.1-.9-2-2-2zm0 14H3V5h18v12z"/></svg>"""
                "albums1001" -> """<svg viewBox="0 0 24 24"><path fill="#fff" d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8zm0-12.5c-2.49 0-4.5 2.01-4.5 4.5s2.01 4.5 4.5 4.5 4.5-2.01 4.5-4.5-2.01-4.5-4.5-4.5zm0 5.5c-.55 0-1-.45-1-1s.45-1 1-1 1 .45 1 1-.45 1-1 1z"/></svg>"""
                "csv" -> """<svg viewBox="0 0 24 24"><path fill="#fff" d="M10 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z"/></svg>"""
                "ibroadcast" -> """<svg viewBox="0 0 24 24"><path fill="#fff" d="M19.35 10.04C18.67 6.59 15.64 4 12 4 9.11 4 6.6 5.64 5.35 8.04 2.34 8.36 0 10.91 0 14c0 3.31 2.69 6 6 6h13c2.76 0 5-2.24 5-5 0-2.64-2.05-4.78-4.65-4.96z"/></svg>"""
                "subsonic", "koel", "funkwhale", "synology" -> """<svg viewBox="0 0 24 24"><path fill="#fff" d="M20 13H4c-.55 0-1 .45-1 1v6c0 .55.45 1 1 1h16c.55 0 1-.45 1-1v-6c0-.55-.45-1-1-1zM7 19c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zM20 3H4c-.55 0-1 .45-1 1v6c0 .55.45 1 1 1h16c.55 0 1-.45 1-1V4c0-.55-.45-1-1-1zM7 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2z"/></svg>"""
                // A radio station's service (one per station) and Shazam's (2.2).
                "radio" -> """<svg viewBox="0 0 24 24"><path fill="#fff" d="M3.24 6.15C2.51 6.43 2 7.17 2 8v12c0 1.1.89 2 2 2h16c1.11 0 2-.9 2-2V8c0-1.11-.89-2-2-2H8.3l8.26-3.34L15.88 1 3.24 6.15zM7 20c-1.66 0-3-1.34-3-3s1.34-3 3-3 3 1.34 3 3-1.34 3-3 3zm13-8h-2v-2h-2v2H4V8h16v4z"/></svg>"""
                "shazam" -> """<svg viewBox="0 0 24 24"><path fill="#fff" d="${com.xlollx.songport.providers.ServiceMarks.SHAZAM}"/></svg>"""
                else -> """<b>${h(name.take(1).uppercase())}</b>"""
            }
        val ringStyle = ring?.takeIf { Regex("#[0-9A-Fa-f]{6}").matches(it) }?.let {
            val w = (size * 0.0625).coerceIn(1.5, 3.0)
            ";box-shadow:0 0 0 ${w}px var(--surface),0 0 0 ${w * 2}px $it"
        }.orEmpty()
        return """<span class="logo${if (ringStyle.isEmpty()) "" else " ringed"}" style="--s:${size}px;background:$color$ringStyle" role="img" aria-label="${h(name)}">$glyph</span>"""
    }

    /** The colours a sync can wear, as the app's JobColor: key to light and dark shade. */
    val JOB_COLORS = linkedMapOf(
        "red" to ("#E5484D" to "#FF7A7A"), "orange" to ("#F76B15" to "#FF9A5C"), "yellow" to ("#D69E00" to "#FFCB47"),
        "green" to ("#2F9E62" to "#5BD18F"), "teal" to ("#12A594" to "#3DD6C3"), "blue" to ("#0B84E8" to "#63B3FF"),
        "purple" to ("#8E4EC6" to "#B98AF0"), "pink" to ("#D6409F" to "#F57CC6"),
    )

    /** The style attribute that gives a card a sync's colour, or "" for a sync with none. */
    fun jobStyle(key: String?): String = (JOB_COLORS[key] ?: customColor(key)?.let { it to forDark(it) })
        ?.let { (light, dark) ->
            // --ja/--ji: the style's accent and text colour (Tones), light and dark; --job: the colour itself.
            val style = Look.current.get() ?: Look.DEFAULT
            val (a, i) = Tones.translate(light, style, false); val (ad, id) = Tones.translate(light, style, true)
            """ style="--job:$light;--job-dark:$dark;--ja:$a;--ji:$i;--jad:$ad;--jid:$id""""
        } ?: ""

    /** A colour of the user's own, "#RRGGBB" as the app stores it; null for anything else. */
    fun customColor(key: String?): String? = key?.trim()?.uppercase()?.takeIf { Regex("#[0-9A-F]{6}").matches(it) }

    /** [hex] lifted towards white until it shows on a dark page, as the app does. */
    private fun forDark(hex: String): String {
        var r = hex.substring(1, 3).toInt(16); var g = hex.substring(3, 5).toInt(16); var b = hex.substring(5, 7).toInt(16)
        fun lum(): Double {
            fun ch(v: Int) = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
            return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b)
        }
        var i = 0
        while (lum() < 0.28 && i++ < 10) { r += ((255 - r) * 0.15).toInt() + 1; g += ((255 - g) * 0.15).toInt() + 1; b += ((255 - b) * 0.15).toInt() + 1; r = minOf(r, 255); g = minOf(g, 255); b = minOf(b, 255) }
        return "#%02X%02X%02X".format(r, g, b)
    }

    /**
     * Where "Back" leads from [path] (no leading slash): the level above, by the page's own address
     * (not the browser's history, which holds the forms' redirects); null on the tabs themselves.
     */
    fun backTo(path: String): String? {
        val parts = path.split('/').filter { it.isNotEmpty() }
        if (parts.size <= 1 && parts.firstOrNull() != "syncs") return null
        return when {
            parts[0] == "syncs" && parts.size <= 2 -> "/"
            parts[0] == "syncs" && parts.size == 4 && parts[2] == "review" -> "/syncs/" + java.net.URLEncoder.encode(parts[1], Charsets.UTF_8)
            parts[0] == "tools" && parts.getOrNull(1) == "task" -> "/tools"
            // Opened from the File playlists.
            "/$path" == NewPipeWeb.PAGE -> "/connectors/csv"
            parts[0] == "files" -> "/connectors/csv"
            else -> "/" + parts.dropLast(1).joinToString("/") { java.net.URLEncoder.encode(it, Charsets.UTF_8).replace("+", "%20") }
        }
    }

    /** Who is signed in, on a server shared by several people (MultiUser.kt); null on a single-user one. */
    class Account(val name: String, val admin: Boolean)

    /** The header's links: the pages, then (several people) the users' page for the admin and one's own account. */
    private fun nav(path: String, account: Account?): String {
        val links = NAV + listOfNotNull(
            ("/users" to th("web_users")).takeIf { account?.admin == true },
            account?.let { "/account" to "👤 ${h(it.name)}" },
        )
        return links.joinToString("") { (href, label) ->
            val on = if (href == "/") path.isEmpty() || path.startsWith("syncs") else path.startsWith(href.drop(1))
            """<a href="$href"${if (on) " class=\"on\" aria-current=\"page\"" else ""}>$label</a>"""
        }
    }

    fun page(
        title: String, body: String, version: String, refreshSeconds: Int? = null, edition: Edition = Edition.SERVER, path: String = "",
        account: Account? = null,
        /** False for the sign-in page: nothing to go to before signing in. */
        showNav: Boolean = true,
        /** "light" or "dark" to set the look; anything else follows the system. */
        theme: String = "system",
        /** A line under the header (a new version is out), or "". */
        banner: String = "",
        /** The home page's two columns: a wider page on a wide screen. */
        wide: Boolean = false,
        /** The style's attributes (Look.attrs); the default style's on a page drawn before anyone's look is known. */
        look: String = Look.DEFAULT_ATTRS,
        /** The heading's own markup in place of [title] in words (a feature's wordmark: Hopback's), or null. */
        heading: String? = null,
        /** On a phone, the round buttons beside the title ([PhoneLook.homeButtons]), or "". */
        buttons: String = "",
        /** Where Back leads instead of the level above, at any width; null for the level above. */
        back: String? = null,
    ): String = """<!doctype html>
<html lang="${Language.tag}"${if (theme == "light" || theme == "dark") " data-theme=\"$theme\"" else ""}$look><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="theme-color" content="#09090A">
${refreshSeconds?.let { """<noscript><meta http-equiv="refresh" content="$it"></noscript>""" } ?: ""}
<title>${h(title)} · Trackhop</title>
<link rel="stylesheet" href="/style.css">
$TEXT_SIZE
${if (Auth.appRedirect != null) "" else if (edition == Edition.DESKTOP) DESKTOP_LINKS else Pwa.HEAD}
</head><body class="${PhoneLook.bodyClass(path, showNav)}">
<header class="top"><a class="brand" href="/"><span class="tile">$MARK</span><span class="wmw" role="img" aria-label="Trackhop">$WORDMARK</span>${if (edition.stage.isNotEmpty()) """ <span class="${edition.stage}">${edition.stage}</span>""" else ""}</a>
${if (showNav) "<nav>${nav(path, account)}</nav>" else ""}${supportMenu()}</header>
$banner${if (edition.stage.isEmpty()) "" else """<p class="alpha-note">${if (edition.stage == "beta") th("web_beta_note", h(edition.product)) else th("web_alpha_note", h(edition.product))} ${th("web_keep_a_copy_and_report", """<a href="https://trackhop.org/guide/reporting-a-problem">""")}</p>"""}
<main${if (wide) " class=\"wide\"" else ""}>
<div class="head">${if (showNav && back == null) PhoneLook.backTo(path)?.let { """<a class="back ph" href="${h(it)}">‹ ${th("nav_back")}</a>""" } ?: "" else ""}
${(back ?: backTo(path))?.let { """<a class="back" href="${h(it)}">‹ ${th("nav_back")}</a>""" } ?: ""}
<h1>${heading ?: h(title)}</h1>${if (buttons.isEmpty()) "" else """<div class="acts ph">$buttons</div>"""}</div>
${if (showNav) PhoneLook.rows(path, account) else ""}${PhoneLook.switches(named(body))}
</main>
<footer>${supportMenu().let { if (it.isEmpty()) "" else "$it<br>" }}
${h(if (Auth.appRedirect == null) edition.product else "Trackhop")} ${h(version)}${if (edition.stage.isNotEmpty()) " · ${edition.stage}" else ""} · <a href="${edition.guide}">${th("web_guide")}</a> · <a href="$GUIDES">${th("howto_search")}</a> · <a href="https://github.com/xlollx/Trackhop" title="${th("web_free_software_under_the_agpl_3")}">${th("web_source_code")}</a> · Trackhop by xlollx${if (edition == Edition.DESKTOP && Auth.appRedirect == null) " · " + postButton("/quit", tx("web_quit_trackhop"), "link", confirm = tx("web_stop_trackhop_scheduled_syncs_run")) else ""}</footer>
${if (showNav) PhoneLook.tabs(path) + PhoneLook.SCRIPT else ""}
${Help.sheets(body + buttons)}${linkWatch(refreshSeconds)}${MenuFind.of(body)}${WhenScript.of(body)}${PickScript.of(body)}$FIELD_NAMES
</body></html>"""

    /**
     * Every name written right before its field (`<label>Name</label><input …>`) tied to it: a screen reader says it
     * on the field, and a tap on the name goes there. A name that already says its field (for=) stays as it is.
     */
    internal fun named(body: String): String {
        var at = body.indexOf(NAME)
        if (at < 0) return body
        val out = StringBuilder(body.length + 1024)
        var written = 0
        var n = 0
        while (at >= 0) {
            val end = body.indexOf(NAME_END, at)
            if (end < 0) break
            var tag = end + NAME_END.length
            while (tag < body.length && body[tag].isWhitespace()) tag++
            // An explanation may stand between the name and its field ("Add a playlist file", what it takes, the field).
            var after = tag
            while (EXPLAINED.any { body.startsWith(it, after) }) {
                val over = body.indexOf("</p>", after).takeIf { it > 0 } ?: break
                if (body.substring(after, over).let { part -> OTHERS.any { it in part } }) break
                after = over + 4
                while (after < body.length && body[after].isWhitespace()) after++
            }
            if (after != tag && !CHOICE.containsMatchIn(body.substring(after, body.indexOf('>', after).takeIf { it > 0 } ?: body.length))) tag = after
            val field = FIELDS.firstOrNull { body.startsWith(it, tag) }
            if (field != null) {
                val id = Regex("""\sid="([^"]+)"""").find(body.substring(tag, body.indexOf('>', tag).takeIf { it > 0 } ?: body.length))?.groupValues?.get(1)
                val name = id ?: "field-${++n}"
                out.append(body, written, at).append("<label for=\"").append(name).append("\">").append(body, at + NAME.length, tag + field.length)
                if (id == null) out.append("id=\"").append(name).append("\" ")
                written = tag + field.length
            }
            at = body.indexOf(NAME, maxOf(written, end))
        }
        return out.append(body, written, body.length).toString()
    }
    private const val NAME = "<label>"
    private const val NAME_END = "</label>"
    private val FIELDS = listOf("<input ", "<select ", "<textarea ")
    private val EXPLAINED = listOf("<p>", "<p ")
    /** What makes a paragraph more than an explanation. */
    private val OTHERS = FIELDS + listOf("<label", "<button", "<form")
    private val CHOICE = Regex("""type="(?:hidden|radio|checkbox|submit|button)"""")

    /**
     * The page keeps an eye on the server it came from: when the browser can no longer reach it (the
     * server stopped, the network between them gone) a small notice at the bottom says so, without
     * covering anything, and goes once the server answers again. A page that refreshes itself while a
     * sync runs ([refreshSeconds]) asks the server first, so it never lands on the browser's error
     * page; without scripts the plain refresh in the head does it as before.
     */
    internal fun linkWatch(refreshSeconds: Int?): String = """<div id="link-note" class="link-note" role="status" aria-live="polite" hidden>${th("web_cant_reach_trackhop_right_now")} · ${th("web_trying_again")}</div>
<script>(function(){var n=document.getElementById('link-note'),down=false,refresh=${refreshSeconds ?: 0};
function show(d){down=d;n.hidden=!d}
function ping(then){var c=window.AbortController?new AbortController():null,t=setTimeout(function(){if(c)c.abort()},8000);
fetch('/health',{cache:'no-store',credentials:'same-origin',signal:c?c.signal:undefined}).then(function(r){clearTimeout(t);then(r.ok)}).catch(function(){clearTimeout(t);then(false)})}
function watch(){ping(function(ok){var was=down;show(!ok);if(ok&&was&&refresh)location.reload();setTimeout(watch,ok?30000:5000)})}
window.addEventListener('offline',function(){show(true)});
window.addEventListener('online',function(){ping(function(ok){show(!ok)})});
if(refresh)setTimeout(function again(){ping(function(ok){if(ok)location.reload();else{show(true);setTimeout(again,5000)}})},refresh*1000);
setTimeout(watch,30000)})()</script>"""

    /**
     * "Support Trackhop" at the top and in the footer: Ko-fi or GitHub Sponsors in a small menu
     * (no script). Optional and unlocks nothing. Not in an iPhone app of the App Store, which wants gifts paid through Apple.
     */
    internal fun supportMenu(label: String = "☕ ${th("web_support")}") = if (Auth.appRedirect != null && ServerPlugins.storeRules) "" else """<details class="support"><summary>$label</summary><div class="pop">""" +
        """<p>${th("web_optional_nothing_is_unlocked")}</p>""" +
        """<a href="https://ko-fi.com/xlollx" target="_blank" rel="noopener"><span class="i">☕</span><span><b>Ko-fi</b><small>${th("web_one_off")} · ${th("web_card_or_paypal")} · ${th("web_no_account_needed")}</small></span></a>""" +
        """<a href="https://github.com/sponsors/xlollx" target="_blank" rel="noopener"><span class="i">♥</span><span><b>GitHub Sponsors</b><small>${th("web_monthly_or_one_off")} · ${th("web_with_a_github_account")}</small></span></a>""" +
        """</div></details>"""

    /**
     * The app's look (ui/Theme.kt): its Material 3 colours, dark unless the system is light; large
     * soft cards, pill buttons, and the brand "beam" (the same stops as Brand.beam and the site's
     * --beam) behind the header and the home page's hero.
     *
     * People open this page on iPhones too, old ones included (IPhoneCssTest keeps these): color-mix() (Safari 16.2)
     * goes inside "@supports (background:color-mix(...))" after a plain value, since a line before it is no fallback
     * once a var() is in it; backdrop-filter has its -webkit- twin (until Safari 18); a flex column <button> says its
     * align-items; :has() (15.4) is never the only way to something. At the end of the sheet: Safari on iPhone zooms
     * in on a field under 16 px and stays there, so fields are 16 px there alone. Last, touch screens only: navigation
     * and buttons 44 px high (the equal sync's choice and "more" lines too), bare search fields like the others,
     * chips and "Back" answering a little outside their edge. With a mouse the pages stay as they are.
     */
    private const val BASE_CSS = """
[hidden]{display:none!important}
:root{--bar:#000;--bg:#fbf8ff;--surface:#f6f2fc;--surface-2:#eae6f1;--line:#cbc4d1;--ink:#1c1b22;--ink-2:#49454f;--ink-3:#6e6878;--accent:#5b3fd9;--accent-ink:#fff;--accent-2:#e6deff;--accent-2-ink:#1b0062;--link:#4c32c4;--ok:#1b7f4b;--err:#b3261e;--radius:20px;color-scheme:light}
@media (prefers-color-scheme:dark){:root:not([data-theme=light]){--bg:#141218;--surface:#1d1b20;--surface-2:#2b2930;--line:#49454f;--ink:#e6e1ea;--ink-2:#cac4d0;--ink-3:#948f99;--accent:#c8bfff;--accent-ink:#2b0a9a;--accent-2:#4327c0;--accent-2-ink:#e6deff;--link:#c8bfff;--ok:#7dd8a3;--err:#ffb4ab;color-scheme:dark}}
:root[data-theme=dark]{--bg:#141218;--surface:#1d1b20;--surface-2:#2b2930;--line:#49454f;--ink:#e6e1ea;--ink-2:#cac4d0;--ink-3:#948f99;--accent:#c8bfff;--accent-ink:#2b0a9a;--accent-2:#4327c0;--accent-2-ink:#e6deff;--link:#c8bfff;--ok:#7dd8a3;--err:#ffb4ab;color-scheme:dark}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--ink);font:15px/1.5 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}
a{color:var(--link)}
.top{display:flex;flex-wrap:wrap;gap:10px 20px;align-items:center;justify-content:space-between;padding:12px 16px;color:#fff;
 background:linear-gradient(12deg,#000 0%,#1a0000 45%,#400000 80%,#2a10a0 100%),#000;position:relative;z-index:21}
.top>*{position:relative;z-index:1}
.brand{display:inline-flex;align-items:center;gap:10px;font-weight:700;font-size:19px;color:#fff;text-decoration:none}
.tile{display:inline-flex;width:36px;height:36px;border-radius:22%;box-shadow:0 0 0 1px rgba(255,255,255,.28)}
.wmw{display:inline-flex}.wm{height:20px;width:auto;aspect-ratio:862.85/213.74}
.tile svg{width:100%;height:100%}
.top nav{display:flex;gap:4px;flex-wrap:wrap}
.top nav a{color:#fff;text-decoration:none;padding:6px 14px;border-radius:999px;font-weight:600;font-size:14px}
.top nav a:hover{background:rgba(255,255,255,.14)}
.top nav a.on{background:rgba(255,255,255,.92);color:#1c1b22}
main{max-width:920px;margin:0 auto;padding:16px;overflow-wrap:anywhere}
h1{font-size:26px;margin:8px 0 16px;letter-spacing:-.01em}
.back{display:inline-block;margin:4px 0 0;padding:4px 12px 4px 8px;border-radius:999px;background:var(--surface-2);color:var(--ink);text-decoration:none;font-weight:600;font-size:14px}
.back:hover{background:var(--accent-2);color:var(--accent-2-ink)}
h2{font-size:18px;margin:24px 0 8px}
h3{margin:0 0 4px;font-size:16px}
.card{background:var(--surface);border-radius:var(--radius);padding:16px 18px;margin:0 0 12px}
.hero{border-radius:28px;padding:20px 22px;margin:0 0 16px;color:#fff;position:relative;overflow:hidden;
 background:linear-gradient(12deg,#000 0%,#2a0000 50%,#400000 66%,#421aff 70%,#59ffff 80%,#fff 100%)}
.hero>*{position:relative;z-index:1}
.hero h2{margin:0 0 4px;font-size:22px}
.hero .muted{color:rgba(255,255,255,.85)}
.hero button{background:#fff;color:#1c1b22}
.hero-link{color:#fff;font-weight:600;font-size:14px;text-decoration:none;margin-left:6px}
.stats{display:grid;grid-template-columns:repeat(auto-fit,minmax(180px,1fr));gap:12px;margin:0 0 12px}
.stat{margin:0;display:flex;flex-direction:column;gap:2px}.stat b{font-size:24px}
.row{display:flex;flex-wrap:wrap;gap:10px;align-items:center;justify-content:space-between}
.who{display:flex;gap:12px;align-items:center;min-width:0}
.pair{display:inline-flex;align-items:center}
.pair .logo+.logo{margin-left:-8px;box-shadow:0 0 0 2px var(--surface)}
.logo{display:inline-flex;align-items:center;justify-content:center;flex:none;width:var(--s);height:var(--s);border-radius:50%;color:#fff;font-size:calc(var(--s)*.45)}
.logo svg{width:56%;height:56%}
.muted{color:var(--ink-3);font-size:13px}
.ok{color:var(--ok)}.err{color:var(--err)}
.card.ok,.card.err{color:var(--ink)}
.card.ok{box-shadow:inset 4px 0 0 var(--ok)}.card.err{box-shadow:inset 4px 0 0 var(--err)}
p.warn{margin:8px 0;padding:10px 12px;border-radius:12px;background:#fff4d6;color:#6b4e00;border:1px solid #e8c55a}
@media (prefers-color-scheme:dark){:root:not([data-theme=light]) p.warn{background:#3b3015;color:#f3d78a;border-color:#7a6420}}
:root[data-theme=dark] p.warn{background:#3b3015;color:#f3d78a;border-color:#7a6420}
.alpha{display:inline-block;font-size:10.5px;font-weight:700;letter-spacing:.05em;text-transform:uppercase;padding:1px 8px;border-radius:999px;background:#ffb4ab;color:#690005;vertical-align:middle}
.beta{display:inline-block;font-size:10.5px;font-weight:700;letter-spacing:.05em;text-transform:uppercase;padding:1px 8px;border-radius:999px;background:#c8e6ff;color:#003258;vertical-align:middle}
.net{color:var(--ink-2)}
.net-note{margin:0;padding:10px 16px;background:var(--surface-2);color:var(--ink);font-size:14px;font-weight:600;text-align:center}
.link-note{position:fixed;left:50%;bottom:16px;transform:translateX(-50%);z-index:50;max-width:calc(100vw - 32px);padding:10px 18px;border-radius:999px;background:var(--ink);color:var(--bg);font-size:14px;font-weight:600;box-shadow:0 6px 20px rgba(0,0,0,.25)}
.link-note[hidden]{display:none}
.update-note{margin:0;padding:10px 16px;background:var(--accent-2);color:var(--accent-2-ink);font-size:14px;font-weight:600;text-align:center}
.update-note a{color:inherit}
.update-note.closable{display:flex;align-items:center;justify-content:center;gap:4px;padding:0 4px 0 16px}.update-note.closable>span{padding:10px 0}
.update-note.closable form{flex:none;margin:0}.update-note.closable button{min-width:44px;min-height:44px;padding:0;background:none;color:inherit;box-shadow:none;font-size:20px;font-weight:400}
.alpha-note{margin:0;padding:10px 16px;background:var(--surface-2);color:var(--ink-2);font-size:13.5px;text-align:center}
.badge{display:inline-block;font-size:12px;padding:2px 10px;border-radius:999px;background:var(--surface-2);color:var(--ink-2)}
button,.button{font:inherit;font-weight:600;font-size:14px;cursor:pointer;border:0;border-radius:999px;padding:9px 18px;background:var(--accent);color:var(--accent-ink);text-decoration:none;display:inline-block;line-height:1.3}
button:hover,.button:hover{filter:brightness(1.08)}
button.secondary,.button.secondary{background:var(--accent-2);color:var(--accent-2-ink)}
button.danger{background:transparent;color:var(--err);box-shadow:inset 0 0 0 1px var(--line)}
form.inline{display:inline}
button.link{background:none;padding:0;border-radius:0;color:var(--link);text-decoration:underline;font-weight:400;font-size:inherit}
label{display:block;margin:12px 0 6px;font-weight:600;font-size:14px}
input[type=text],input[type=password],input[type=url],input[type=file],input.find-in,select,textarea{width:100%;font:inherit;padding:10px 12px;border-radius:12px;border:1px solid var(--line);background:var(--bg);color:var(--ink)}
.find-in{margin-bottom:8px}.find-n{margin:0 0 8px;flex-basis:100%}
.check{display:flex;gap:8px;align-items:center;font-weight:400}
.check.inline{display:inline-flex;margin-right:10px}
svg.kind{vertical-align:-3px;color:var(--accent)}
pre{white-space:pre-wrap;word-break:break-word;font-size:12.5px;background:var(--surface);border-radius:var(--radius);padding:14px;overflow:auto}
code{background:var(--surface-2);padding:1px 6px;border-radius:6px;word-break:break-all}
ol li,ul li{margin:4px 0}
details summary{cursor:pointer}
.which{margin:8px 0;background:var(--surface-2);border-radius:14px;color:var(--ink-2)}.which>summary{list-style:none;display:flex;align-items:center;gap:10px;min-height:44px;box-sizing:border-box;padding:10px 14px;font-size:14px}.which>summary::-webkit-details-marker{display:none}.which>summary::after{content:"";flex:none;width:8px;height:8px;margin:0 4px 0 auto;border:solid var(--ink-3);border-width:2px 2px 0 0;transform:rotate(45deg)}.which[open]>summary::after{transform:rotate(135deg)}
.which>p{margin:0 14px 6px;font-size:13px}.which>ul{list-style:none;margin:0;padding:0 14px 10px}.which li{display:flex;align-items:center;gap:10px;min-height:44px;margin:0;color:var(--ink)}.which li.head{min-height:0;padding-top:12px;color:var(--accent)}.which li>span{flex:1;min-width:0;overflow-wrap:anywhere}.which small{display:block}
footer{max-width:920px;margin:24px auto;padding:0 16px 24px;color:var(--ink-3);font-size:13px;line-height:2}
.support{position:relative;display:inline-block}.support>summary{list-style:none;cursor:pointer;display:inline-block;padding:5px 14px;border-radius:999px;font-weight:600;font-size:14px;background:var(--surface-2);color:var(--ink)}.support>summary::-webkit-details-marker{display:none}.top .support>summary{background:#ffe2a8;color:#4a2c00}.support .pop{position:absolute;z-index:20;line-height:1.4;width:300px;max-width:calc(100vw - 32px);background:var(--bg);color:var(--ink);border:1px solid var(--line);border-radius:16px;box-shadow:0 8px 28px rgba(0,0,0,.2);padding:12px;text-align:left;font-weight:400}.top .support .pop{right:0;top:calc(100% + 8px)}footer .support .pop{left:0;bottom:calc(100% + 8px)}.support .pop p{margin:0 0 4px;font-size:13px;color:var(--ink-3)}.support .pop a{display:flex;gap:12px;align-items:center;padding:10px 12px;border-radius:12px;text-decoration:none;color:var(--ink);background:var(--surface-2);margin-top:8px}.support .pop a:hover{background:var(--accent-2);color:var(--accent-2-ink)}.support .pop b{display:block;font-size:15px}.support .pop small{display:block;color:var(--ink-3);font-size:12px}.support .pop span.i{font-size:22px}
.actions{display:flex;gap:6px;flex-wrap:wrap;align-items:center}
.swap{display:grid;grid-template-columns:minmax(0,1fr) minmax(0,1fr) auto;gap:4px 16px;align-items:center;padding:10px 0;border-top:1px solid var(--line)}.swap>.muted{grid-column:1/-1;margin:0}.who+.swap{margin-top:10px}.again{padding:10px 0;border-top:1px solid var(--line)}.again p{margin:0 0 6px}.who+.again{margin-top:10px}.swap.one{grid-template-columns:minmax(0,1fr) auto;padding:6px 0}
@media (max-width:700px){.swap:not(.one){grid-template-columns:minmax(0,1fr) minmax(0,1fr);align-items:start}.swap:not(.one)>.actions{grid-column:1/-1}}
.finder{display:flex;gap:6px;align-items:center;flex-wrap:wrap;margin:8px 0}.finder input[type=search]{flex:1;min-width:12em;font:inherit;padding:10px 12px;border-radius:12px;border:1px solid var(--line);background:var(--bg);color:var(--ink)}
.chips{display:flex;gap:6px;flex-wrap:wrap;margin:8px 0}
.chip{display:inline-flex;align-items:center;gap:6px;font-size:13px;padding:4px 12px;border-radius:999px;border:1px solid var(--line);color:var(--ink);text-decoration:none}
.chip.on{background:var(--ink);color:var(--bg);border-color:var(--ink)}
.chip-dot{width:12px;height:12px;border-radius:50%;display:inline-block}
.swatches{display:flex;gap:8px;flex-wrap:wrap}
.swatches label{margin:0;display:inline-flex;cursor:pointer}
.swatches input{position:absolute;opacity:0;width:1px;height:1px}
.dot{display:inline-block;width:30px;height:30px;border-radius:50%;box-shadow:inset 0 0 0 1px rgba(0,0,0,.15)}
.dot.none{background:transparent;box-shadow:inset 0 0 0 2px var(--line)}
.swatches input:checked+.dot{outline:3px solid var(--ink);outline-offset:2px}
.swatches input:focus-visible+.dot{outline:3px dashed var(--link);outline-offset:2px}
.swatches input[type=color]{position:static;opacity:1;width:30px;height:30px;padding:0;border:0;border-radius:50%;background:conic-gradient(red,yellow,lime,cyan,blue,magenta,red);cursor:pointer}
.swatches input[type=color]::-webkit-color-swatch-wrapper{padding:3px}.swatches input[type=color]::-webkit-color-swatch{border:0;border-radius:50%}
.swatches input:checked+input[type=color]{outline:3px solid var(--ink);outline-offset:2px}
a b,.card a{text-decoration:none}
progress{width:100%;accent-color:var(--accent)}
.diy-steps{list-style:none;margin:0;padding:0;display:grid;gap:16px}.diy-steps li{display:flex;gap:16px;align-items:flex-start}.diy-steps svg{flex:none;color:var(--accent)}
.diy-scroll{overflow-x:auto;overflow-wrap:normal}.diy-songs{border-collapse:collapse;width:100%;font-size:14px}.diy-songs th,.diy-songs td{padding:6px 10px 6px 0;border-bottom:1px solid var(--line);text-align:left;vertical-align:top}.diy-songs summary{white-space:nowrap;cursor:pointer;color:var(--link)}
@media (max-width:480px){.diy-steps li{flex-direction:column;gap:6px}}
main.wide{max-width:1240px}
.dash{display:grid;gap:0 20px}
@media (min-width:1000px){.dash{grid-template-columns:320px minmax(0,1fr)}.dash-side{order:-1;position:sticky;top:12px;align-self:start}.dash.side-right{grid-template-columns:minmax(0,1fr) 320px}.dash.side-right .dash-side{order:1}.dash.no-side{grid-template-columns:minmax(0,1fr)}}
@media (max-width:999px){.dash-side{display:none}}
.dash-side h3{margin-bottom:8px}
.figures{display:grid;grid-template-columns:1fr 1fr;gap:12px;margin:0 0 12px}
.figures div{margin:0}.figures dt{color:var(--ink-3);font-size:13px}.figures dd{margin:0;font-size:22px;font-weight:700}
.runs,.services{list-style:none;margin:0;padding:0}
.runs li{margin:0 0 8px}
.services{display:flex;flex-direction:column;gap:6px;margin-bottom:10px}.services li{display:flex;align-items:center;gap:8px;margin:0}
svg.activity{width:100%;height:auto;display:block;margin-top:6px}
svg.activity .bar{fill:var(--accent)}
svg.activity .col:hover .bar{fill:var(--link);filter:brightness(1.15)}
svg.activity .axis{stroke:var(--line);stroke-width:1}
svg.activity .tick{fill:var(--ink-3);font-size:10px}
:root{--viz-1:#5b3fd9;--viz-2:#c0560f;--viz-fail:#b3261e}
@media (prefers-color-scheme:dark){:root:not([data-theme=light]){--viz-1:#9887ef;--viz-2:#e76624;--viz-fail:#eb6263}}
:root[data-theme=dark]{--viz-1:#9887ef;--viz-2:#e76624;--viz-fail:#eb6263}
svg.viz{width:100%;height:auto;display:block;margin:6px 0 0}
svg.viz .s-ok,svg.viz .s-add{fill:var(--viz-1)}svg.viz .s-fail{fill:var(--viz-fail)}svg.viz .s-rem{fill:var(--viz-2)}
svg.viz .s-line{fill:none;stroke:var(--viz-1);stroke-width:2;stroke-linejoin:round;stroke-linecap:round}
svg.viz .pt{fill:var(--viz-1);stroke:var(--surface);stroke-width:2;opacity:0}
svg.viz .pt.last,svg.viz .col:hover .pt{opacity:1}
svg.viz .hit{fill:transparent}svg.viz .col:hover .hit{fill:var(--ink);fill-opacity:.06}
svg.viz .axis{stroke:var(--ink-3);stroke-width:1}svg.viz .grid{stroke:var(--line);stroke-width:1}
svg.viz .tick{fill:var(--ink-3);font-size:11px}
@media (max-width:760px){svg.viz{min-width:560px}svg.viz .tick{font-size:15px}}
.viz-legend{display:flex;flex-wrap:wrap;gap:4px 16px;margin:6px 0 0;font-size:13px;color:var(--ink-2)}
.viz-key{display:inline-flex;align-items:center;gap:6px}
.viz-sw{width:12px;height:12px;border-radius:3px;display:inline-block}
.viz-sw.s-ok,.viz-sw.s-add{background:var(--viz-1)}.viz-sw.s-fail{background:var(--viz-fail)}.viz-sw.s-rem{background:var(--viz-2)}
.viz-tip{position:fixed;z-index:40;pointer-events:none;max-width:280px;padding:6px 10px;border-radius:10px;background:var(--ink);color:var(--bg);font-size:13px;line-height:1.35;box-shadow:0 4px 14px rgba(0,0,0,.2)}
.viz-scroll{overflow-x:auto}
.stats.viz-tiles{grid-template-columns:repeat(auto-fit,minmax(150px,1fr))}.viz-api code{white-space:nowrap}
table.viz-table{border-collapse:collapse;width:100%;font-size:14px;margin:8px 0 0;overflow-wrap:normal}
table.viz-table th,table.viz-table td{padding:6px 8px;border-bottom:1px solid var(--line);text-align:right;white-space:nowrap;font-variant-numeric:tabular-nums}
table.viz-table th:first-child{text-align:left;white-space:normal;font-weight:600;min-width:7em}
table.viz-table thead th{font-size:12px;color:var(--ink-3);font-weight:600}
.viz-meter{display:inline-block;width:40px;height:6px;border-radius:3px;background:var(--surface-2);vertical-align:middle;margin:0 6px 0 0;overflow:hidden}
.viz-meter i{display:block;height:100%;background:var(--viz-fail);border-radius:3px}
.viz-failing{list-style:none;margin:6px 0 0;padding:0}.viz-failing li{padding:8px 0;border-top:1px solid var(--line)}.viz-failing li:first-child{border-top:0}
.sr{position:absolute;width:1px;height:1px;margin:-1px;padding:0;overflow:hidden;clip:rect(0 0 0 0);white-space:nowrap;border:0}
.tools-find{position:relative;margin:0 0 4px}
.tools-find .ti-q{position:absolute;left:13px;top:50%;width:18px;height:18px;margin-top:-9px;color:var(--ink-3);pointer-events:none}
.tools-find input[type=search]{width:100%;min-height:44px;font:inherit;padding:10px 14px 10px 40px;border-radius:12px;border:1px solid var(--line);background:var(--surface);color:var(--ink)}
.tools-find input[type=search]:focus-visible{outline:3px solid var(--link);outline-offset:1px}.tools-find input::placeholder{color:var(--ink-3);opacity:1}
.tools{list-style:none;margin:0 0 6px;padding:0;display:grid;grid-template-columns:repeat(auto-fill,minmax(min(300px,100%),1fr));gap:10px}
.tools li{margin:0;display:flex;min-width:0}.tools li[hidden]{display:none}
.card.tool{display:grid;grid-template-columns:36px minmax(0,1fr);grid-template-rows:auto auto;column-gap:12px;row-gap:1px;align-content:center;width:100%;margin:0;padding:12px 14px;color:var(--ink);text-decoration:none;transition:transform .12s}
.card.tool .ti{grid-row:1/3;align-self:center;width:36px;height:36px;padding:8px;border-radius:11px;background:var(--accent-2);color:var(--accent-2-ink)}
.card.tool .tn{font-weight:600;font-size:15px;line-height:1.3;align-self:end}
.card.tool .td{color:var(--ink-3);font-size:13px;line-height:1.35;align-self:start;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.card.tool:hover{transform:translateY(-1px)}.card.tool:hover .tn{color:var(--link)}
.card.tool:focus-visible{outline:3px solid var(--link);outline-offset:2px}
.tsvc>h2{margin-bottom:4px}.tg-about{margin:0 0 8px;font-size:14px;color:var(--ink-3)}
.ts{list-style:none;display:flex;gap:4px;margin:0;padding:0;overflow-x:auto;scrollbar-width:none}.ts::-webkit-scrollbar{display:none}.ts li{flex:none;margin:0}
.ts a{display:flex;flex-direction:column;align-items:center;gap:6px;width:92px;box-sizing:border-box;padding:6px 4px;border-radius:12px;color:var(--ink-3);font-size:13px;line-height:1.3;text-align:center;text-decoration:none;overflow-wrap:anywhere}
.ts a.on{color:var(--ink);font-weight:600}.ts a:hover{color:var(--link)}.ts a:focus-visible{outline:3px solid var(--link);outline-offset:-3px}
.fold .fi .mi{display:inline-block;width:20px;height:20px;margin-inline-end:8px;vertical-align:-4px}
.ts .tl{position:relative;display:block;padding:3px;border:2px solid transparent;border-radius:50%;line-height:0}.ts .on .tl{border-color:var(--sel-flat)}.ts .mi{position:absolute;top:-4px;right:-6px;width:20px;height:20px;border-radius:50%;background:var(--surface);color:var(--sel-flat)}
.tpart{margin:26px 0 2px}.tpart,.tg-svc .tg-btn{font-size:22px!important}.finding .tpart{display:none}.tg-svc .tg-btn>[aria-hidden]{line-height:0}
.card.tool.off{opacity:.6}.card.tool .badge{font-weight:400}
.tgroup{margin:10px 0 0}.tgroup[hidden],.tg-list[hidden]{display:none}
.tgroup>h2{margin:0 0 6px}
#tool-list .tg-btn{display:inline-flex;align-items:center;gap:8px;min-height:44px;margin:0;padding:4px 10px 4px 0;border:0;border-radius:10px;background:none;box-shadow:none;color:var(--ink);font:inherit;text-align:left;cursor:default;filter:none}
#tool-list.js .tg-btn{cursor:pointer}#tool-list.js .tg-btn:hover{color:var(--link)}
#tool-list.js .tg-btn::before{content:"";flex:none;width:7px;height:7px;margin:0 6px 0 4px;border-right:2px solid var(--ink-3);border-bottom:2px solid var(--ink-3);transform:rotate(-45deg);transition:transform .15s}
#tool-list.js .tg-btn[aria-expanded=true]::before{transform:rotate(45deg) translate(-2px,-2px)}
#tool-list .tg-btn:focus-visible{outline:3px solid var(--link);outline-offset:2px}
.tgroup .count{font-size:12px;font-weight:600;min-width:24px;text-align:center;padding:1px 8px;border-radius:999px;background:var(--surface-2);color:var(--ink-2)}
@media (max-width:560px){.tools{gap:8px}.card.tool{padding:10px 12px}}
@media (max-width:389px){.card.tool .td{white-space:normal;display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:2}}
@media (prefers-reduced-motion:reduce){.card.tool,#tool-list.js .tg-btn::before{transition:none}.card.tool:hover{transform:none}}
.route{display:flex;flex-wrap:wrap;gap:6px;align-items:center;margin:10px 0 8px}.route>span{display:inline-flex;align-items:center;gap:6px}.arrow{color:var(--accent);font-weight:700}
.nway-choice{display:flex;border:1px solid var(--line);border-radius:999px;overflow:hidden;margin:16px 0 8px}
.nway-choice>*{flex:1;min-width:0;padding:11px 14px;text-align:center;font-weight:600;font-size:14px;line-height:1.3;color:var(--ink);text-decoration:none;display:flex;gap:6px;align-items:center;justify-content:center}
.nway-choice>*+*{border-left:1px solid var(--line)}.nway-choice .on{background:var(--sel-tex,var(--accent));color:var(--sel-ink,var(--accent-ink))}.nway-choice button{background:none;border-radius:0;font-family:inherit}.nway-choice+.nway-choice{margin-top:0}.nway-choice :is(a,button):hover{background:var(--surface-2);filter:none}.nway-choice :is(a,button):focus-visible{outline:3px solid var(--link);outline-offset:-3px}
.nway-block.edge{box-shadow:inset 4px 0 0 var(--accent)}.nway-block>h3{margin-bottom:6px}
.nway-row{padding:10px 0;border-top:1px solid var(--line)}.nway-block>h3+.nway-row{border-top:0}
.nway-row>.button,.nway-row>form,.nway-row>details{margin:8px 0 0 44px}
.nway-more>summary{color:var(--link);font-weight:600;font-size:14px;padding:4px 0}
.nway-of{margin:0 0 12px}.nway-what{font-size:18px;margin:0 0 6px}.nway-state{font-size:14px;color:var(--ink-2)}.nway-mark{display:inline-block;width:18px;height:18px;line-height:18px;border-radius:50%;text-align:center;font-size:12px;font-weight:700;background:var(--surface-2);color:var(--ink-2)}
.nway-mark.ok{background:var(--ok);color:var(--surface)}.nway-mark.new{background:var(--accent);color:var(--accent-ink)}.nway-mark.bad{background:var(--err);color:var(--surface)}.nway-mark.wait{background:#fff4d6;color:#6b4e00}.wait{color:#8a5a00}
@media (prefers-color-scheme:dark){:root:not([data-theme=light]) .wait{color:#f3d78a}:root:not([data-theme=light]) .nway-mark.wait{background:#3b3015}}
:root[data-theme=dark] .wait{color:#f3d78a}:root[data-theme=dark] .nway-mark.wait{background:#3b3015}
.nway-need{display:flex;flex-wrap:wrap;gap:8px 12px;align-items:center;justify-content:space-between;padding:10px 0;border-top:1px solid var(--line)}.nway-block>h3+.nway-need{border-top:0}.nway-need>.who{flex:1 1 220px}
.nway-runs{display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:8px;margin:0 0 12px}.nway-runs>a{background:var(--surface);border:1px solid var(--line);border-radius:14px;padding:10px 12px;color:var(--ink);text-decoration:none;font-size:14px;display:flex;flex-direction:column;gap:4px}.nway-runs>a:hover{background:var(--surface-2)}.nway-runs>a:focus-visible{outline:3px solid var(--link)}
.nway-down{text-align:center;color:var(--accent);font-size:22px;line-height:1;margin:0 0 12px}
.nway-pick{display:flex;gap:12px;align-items:center;min-height:48px;padding:8px 0;color:var(--ink);text-decoration:none}a.nway-pick:hover b{color:var(--link)}a.nway-pick:focus-visible{outline:3px solid var(--link)}.nway-pick.off{opacity:.65}
.answers{border:0;margin:8px 0 0;padding:0}.answers legend{font-weight:600;font-size:14px;padding:0 0 4px}.answer{display:flex;gap:10px;align-items:flex-start;font-weight:400;margin:0;padding:8px 0}.answer input{margin-top:4px}.answer input:disabled+span{opacity:.6}
.nway-tick>.nway-more{margin:0 0 0 24px}@supports selector(:has(*)){.nway-tick:not(:has(input[name=target]:checked))>.nway-more{display:none}}
.nway-changes{list-style:none;padding:0}
@media (max-width:560px){h1{font-size:22px}.top{padding:10px 12px}.top>.support{position:absolute;top:14px;right:12px}}
@supports (-webkit-touch-callout:none){input,select,textarea{font-size:max(16px,1em)!important}}
@media (pointer:coarse){.top nav{row-gap:2px}.top nav a{display:inline-flex;align-items:center;min-height:44px}
button,.button{padding:13px 18px}.back{padding:9px 16px 9px 12px}
.nway-choice>*{min-height:44px}.nway-more>summary{padding:12px 0}
:where(input[type=search]){width:100%;font:inherit;padding:10px 12px;border-radius:12px;border:1px solid var(--line);background:var(--bg);color:var(--ink)}
:where(main :not(.finder):not(.row):not(.check)>select,main :not(.finder):not(.row):not(.check)>input[type=search])+:where(select,button){margin-top:8px}
th{overflow-wrap:normal}
:where(.back,.chip,.support>summary){position:relative}
.back::after,.chip::after,.support>summary::after{content:"";position:absolute;inset:-7px 0}.back::after,.chip::after{inset:-3px 0}}
"""

    /** The base stylesheet, the five styles (LookCss), the phone's look (PhoneLook) and, last, the pages before the sign-in (DoorCss). */
    val CSS: String by lazy { BASE_CSS + LookCss.CSS + SyncCardsCss.css + PhoneLook.CSS + DoorCss.CSS }
}
