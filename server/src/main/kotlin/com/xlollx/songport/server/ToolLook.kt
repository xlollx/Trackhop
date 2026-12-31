package com.xlollx.songport.server

import com.xlollx.songport.server.Html.h

/**
 * What the pages of the tools share, as the app draws them (ui/WantedPage.kt): a big number with its button first, choices as
 * chips, songs in rows, a setting as a row that opens, and the long explanation closed under "How to". Its classes ("wt")
 * are styled by [STYLE], which a page that uses them puts at its top.
 */
internal object ToolLook {
    const val DOWNLOAD = """<svg class="mi" aria-hidden="true" focusable="false" viewBox="0 0 24 24"><path fill="currentColor" d="M19 9h-4V3H9v6H5l7 7 7-7zM5 18v2h14v-2H5z"/></svg>"""

    /** The page's number, what it counts, and the button beside it. [html]: [line] where it has marks of its own. */
    fun top(n: Int, line: String, action: String = "", html: String = h(line)): String =
        """<div class="wt-top"><div><b class="wt-n" id="wt-n">$n</b><span id="wt-s">$html</span></div>$action</div>"""

    /** The Export button and its menu: each way out's name, by its address. */
    fun exports(links: List<Pair<String, String>>): String =
        """<details class="mo wt-ex"><summary class="button">$DOWNLOAD<span>${th("csv_export")}</span></summary><div class="menu"><b class="t">${th("csv_export")}</b>${links.joinToString("") { (href, label) -> """<a href="${h(href)}" download>${h(label)}</a>""" }}</div></details>"""

    /** A choice that is a link: the page again, with it made. */
    fun chip(on: Boolean, href: String, label: String, id: String = ""): String =
        """<a class="chip${if (on) " on" else ""}"${if (id.isEmpty()) "" else " id=\"$id\""} href="${h(href)}"${if (on) " aria-current=\"true\"" else ""}>${h(label)}</a>"""

    /** A row that says how a thing stands and opens in place to [card]. [of]: its name in an address ("#folder"). */
    fun fold(of: String, icon: String, name: String, line: String, card: String, open: Boolean = false, wrong: Boolean = false): String =
        """<details class="wt-set" data-of="$of"${if (open) " open" else ""}><summary class="card wt-w${if (wrong) " bad" else ""}">${PhoneLook.icon(icon)}<span><b>${h(name)}</b>${if (line.isEmpty()) "" else "<small>${h(line)}</small>"}</span></summary>$card</details>"""

    /** The explanation a person reads once ([parts], in HTML), closed at the end of a form; [title]: "How to". */
    fun more(vararg parts: String, title: String = tx("howto_title")): String =
        """<details class="wt-how"><summary>${h(title)}</summary>${parts.filter { it.isNotEmpty() }.joinToString("") { "<p>$it</p>" }}</details>"""

    /** A song in a list: its title, under it what else is known, and at its end what was found of it ([end], in HTML). */
    fun song(title: String, line: String, end: String = ""): String {
        val words = """<b>${h(title)}</b>${if (line.isEmpty()) "" else "<small>${h(line)}</small>"}"""
        return if (end.isEmpty()) """<div class="wt-s">$words</div>""" else """<div class="wt-s wt-e"><span>$words</span>$end</div>"""
    }

    /** [rows] in one card, and in words how many there are beyond them. */
    fun rows(rows: List<String>, more: Int = 0): String =
        """<div class="card wt-l">${rows.joinToString("")}</div>${if (more > 0) """<p class="wt-foot muted">…${th("web_and_more_3", more)}</p>""" else ""}"""

    /** [html] in the tools' look. */
    fun look(html: String): String = """$STYLE<div class="wt">$html</div>"""

    /** What the tool is about ([parts], in HTML): read once, so it is at the page's end. */
    fun about(vararg parts: String): String = parts.filter { it.isNotEmpty() }.joinToString("") { """<p class="wt-foot muted">$it</p>""" }

    /** What the page works on, as a row that leads to another choice: [line] says where it is and that it can change. */
    fun chosen(href: String, name: String, line: String, icon: String = "list", wrong: Boolean = false): String =
        """<a class="card wt-w${if (wrong) " bad" else ""}" href="${h(href)}">${PhoneLook.icon(icon)}<span><b>${h(name)}</b>${if (line.isEmpty()) "" else "<small>${h(line)}</small>"}</span></a>"""

    /** One of a few answers a form sends, as the app's chips: [options] are what is sent and what is read, [on] the one that is on. [help]: under them. */
    fun choices(name: String, label: String, options: List<Pair<String, String>>, on: String, help: String = ""): String =
        """<p class="wt-lab wt-q"><b>${h(label)}</b></p><div class="wt-cs" role="radiogroup" aria-label="${h(label)}">${options.joinToString("") { (v, text) -> """<label><input type="radio" name="$name" value="${h(v)}"${if (v == on) " checked" else ""}><span>${h(text)}</span></label>""" }}</div>${if (help.isEmpty()) "" else """<p class="muted wt-help">${h(help)}</p>"""}"""

    /** Nothing to show yet: [text] says why. */
    fun none(icon: String, text: String): String = """<div class="wt-none"><span class="ei">${PhoneLook.icon(icon)}</span><p>${h(text)}</p></div>"""

    /** A part's title, how many it has, and what can be done with all of it ([action], in HTML). */
    fun head(title: String, line: String = "", action: String = ""): String =
        """<div class="wt-h"><div><h2 class="wt-t">${h(title)}</h2>${if (line.isEmpty()) "" else "<small>${h(line)}</small>"}</div>$action</div>"""

    /** Nothing to show, and that is good. */
    fun allGood(text: String): String = """<div class="wt-none"><span class="ei good">${PhoneLook.icon("check")}</span><p>${h(text)}</p></div>"""

    /** The row an address names ("#folder") is open. */
    const val OPEN = """<script>(function(){function o(){var d=document.querySelector('.wt-set[data-of="'+location.hash.slice(1).replace(/[^a-z]/g,'')+'"]');if(d){d.open=true;d.scrollIntoView()}}o();addEventListener('hashchange',o)})()</script>"""

    private const val CART = "url(\"data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath d='M7 18a2 2 0 100 4 2 2 0 000-4zM1 2v2h2l3.6 7.59-1.35 2.45A2 2 0 007 17h12v-2H7.42l1.1-2h7.45c.75 0 1.41-.41 1.75-1.03L21.7 4.96A1 1 0 0020 4H5.21l-.94-2zm16 16a2 2 0 100 4 2 2 0 000-4z'/%3E%3C/svg%3E\")"

    /** On the colours and shapes of the person's look (LookCss.kt); a menu is the pages' own (SyncCards.kt). */
    const val STYLE = """<style>
.wt-top{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:8px 16px;margin:4px 4px 14px}.wt-top>div{min-width:0}.wt-top>div>span{display:block;color:var(--ink-2);font-size:15px}
.wt-n{display:block;font-size:46px;line-height:1.1;font-weight:800;color:var(--accent)}
.wt .wt-ex>summary{width:auto!important;height:auto!important;min-height:44px;gap:8px;padding:0 18px;color:var(--accent-ink)}.wt .wt-ex>summary:hover{filter:none}.wt .wt-ex>summary .mi{width:20px;height:20px}
.wt .wt-w{display:flex;align-items:center;gap:14px;min-height:64px;box-sizing:border-box;margin:0 0 12px;padding:10px 14px!important;color:var(--ink);text-decoration:none;cursor:pointer;list-style:none}.wt-w::-webkit-details-marker{display:none}
.wt-w>.mi{flex:none;width:40px!important;height:40px!important;box-sizing:border-box;padding:10px;border-radius:50%;background:var(--sel-flat);color:var(--sel-ink)}.wt-w>span{flex:1;min-width:0;overflow-wrap:anywhere}.wt-w b{display:block;font-weight:600;font-size:16px}.wt-w small{display:block;font-size:14px;color:var(--ink-2)}.wt-w.bad small{color:var(--err)}
.wt .wt-w::after{content:"";display:block;position:static;flex:none;width:9px;height:9px;margin:0 6px;border:solid var(--ink-3);border-width:2px 2px 0 0;transform:rotate(45deg)}[dir=rtl] .wt .wt-w::after{transform:rotate(-135deg)}.wt-set>.wt-w::after{transform:rotate(135deg)}.wt-set[open]>.wt-w::after{transform:rotate(-45deg)}
.wt-set #folder>h3{display:none}.wt-set #folder>h3+p{margin-top:0}
.wt-pick{margin:0 0 4px;display:flex;gap:8px}.wt-pick select{flex:1;min-width:0}
.wt-chips{margin:12px 0 4px}.wt-chips .chip{min-height:36px;padding:0 14px;box-sizing:border-box}.wt-chips:not(.wt-many) .chip:last-child{margin-inline-start:auto}.wt-many{margin-bottom:14px}
.wt-h{display:flex;align-items:center;gap:8px;margin:18px 4px 8px}.wt-h>div{flex:1;min-width:0}.wt .wt-t{margin:0!important;font-size:15px!important;line-height:1.35!important;font-weight:600;color:var(--ink)!important;overflow-wrap:anywhere}.wt .wt-t::before{display:none!important}.wt-h small{color:var(--ink-3);font-size:13px}.wt-h .link{flex:none;min-height:44px;padding:0 4px;text-decoration:none;font-weight:600;font-size:14px}
.wt .wt-l{padding:0!important;margin-bottom:0}
.wt-r{display:flex;align-items:center;padding-inline-end:6px}.wt-r+.wt-r{border-top:1px solid var(--line)}
.wt .wt-c{flex:1;display:flex;align-items:center;gap:14px;min-width:0;min-height:60px;margin:0;padding:8px 0 8px 14px!important;border:0;border-radius:0!important;background:none!important;box-shadow:none!important;color:var(--ink)!important;font:inherit;text-align:start;overflow-wrap:anywhere}
.wt-c>i{flex:none;position:relative;width:24px;height:24px;box-sizing:border-box;border:2px solid var(--ink-3);border-radius:50%}.wt-c>span{flex:1;min-width:0}.wt-c b{display:block;font-weight:500;font-size:16px}.wt-c small{display:block;font-size:14px;color:var(--ink-2)}
.wt-c[aria-checked=true]>i{background:var(--accent);border-color:var(--accent)}.wt-c[aria-checked=true]>i::after{content:"";position:absolute;left:6px;top:2px;width:6px;height:11px;box-sizing:border-box;border:solid var(--bg);border-width:0 2px 2px 0;transform:rotate(45deg)}.wt-c[aria-checked=true] b{color:var(--ink-3);text-decoration:line-through}
.wt-c:focus-visible{outline:3px solid var(--link);outline-offset:-3px}
.wt-cart{display:block;width:22px;height:22px;background:currentColor;-webkit-mask:$CART center/22px no-repeat;mask:$CART center/22px no-repeat}
.wt .menu small{display:block;padding:8px 18px;color:var(--ink-3)}
.wt-bar{position:sticky;z-index:25;bottom:16px;max-height:45vh;overflow:auto;display:flex;flex-wrap:wrap;align-items:center;gap:10px 14px;margin:20px 0 0;padding:12px 12px 12px 18px;border-radius:24px;background:var(--surface-2);color:var(--ink);box-shadow:0 8px 30px rgba(0,0,0,.35)}.wt-bar[hidden]{display:none}
.wt-bar>div{flex:1 1 160px;min-width:0}.wt-bar b,.wt-bar small{display:block}.wt-bar small{font-size:13px;color:var(--ink-2)}.wt-bar button{display:flex;align-items:center;justify-content:center;gap:8px;min-height:44px;margin-inline-start:auto}.wt-bar .mi{width:20px;height:20px}
.wt-empty,.wt-none{display:flex;flex-direction:column;align-items:center;gap:10px;padding:32px 20px;text-align:center}.wt-empty b{font-size:19px}.wt-empty p,.wt-none p{margin:0;color:var(--ink-2)}.wt .ei{display:flex;align-items:center;justify-content:center;width:72px;height:72px;border-radius:50%;background:var(--accent-2);color:var(--accent-2-ink)}.wt .ei .mi{width:34px!important;height:34px!important}
.wt-foot{margin:20px 4px 0;font-size:13px;text-shadow:0 0 2px var(--bg),0 0 4px var(--bg),0 0 8px var(--bg)}.wt .stats{display:grid;grid-template-columns:repeat(auto-fit,minmax(90px,1fr));gap:8px 14px}
@media (max-width:599px),(min-width:600px) and (max-width:960px) and (max-height:480px) and (pointer:coarse){.wt-bar{bottom:calc(88px + env(safe-area-inset-bottom))}}
@media (min-width:600px) and (max-width:960px) and (max-height:480px) and (pointer:coarse){.wt-bar{bottom:calc(10px + env(safe-area-inset-bottom))}}
.wt .wt-g>.card,.wt .wt-form{margin-bottom:12px}.wt-form label:not(.check){display:block;margin:14px 0 6px;font-weight:600}.wt .wt-form>:first-child,.wt .wt-form>input[type=hidden]+*{margin-top:0}
.wt-form .wt-do{display:flex;flex-wrap:wrap;gap:10px;margin:16px 0 0}.wt-form .wt-ticks{display:flex;flex-wrap:wrap;gap:4px 18px}.wt-form .wt-ticks label{margin:0}
.wt-path{margin:8px 0 0;font-size:13px;color:var(--ink-3);overflow-wrap:anywhere}.wt-path code{overflow-wrap:anywhere;word-break:break-word}
.wt-how{margin:16px 0 0;border-top:1px solid var(--line)}.wt-how>summary{display:flex;align-items:center;gap:8px;min-height:48px;font-weight:600;color:var(--link);list-style:none}.wt-how>summary::-webkit-details-marker{display:none}
.wt-how>summary::after{content:"";width:8px;height:8px;margin:0 4px;border:solid;border-width:2px 2px 0 0;transform:rotate(135deg)}.wt-how[open]>summary::after{transform:rotate(-45deg)}.wt-how>p{margin:0 0 10px;font-size:14px;color:var(--ink-2);overflow-wrap:anywhere}.wt-how code{overflow-wrap:anywhere}
.wt-how>label:first-of-type{margin-top:0!important}.wt-how .muted{font-size:14px}.wt-then{margin-top:20px;border-top:1px solid var(--line)}
.wt-s{padding:10px 14px;overflow-wrap:anywhere}.wt-s+.wt-s{border-top:1px solid var(--line)}.wt-s b{display:block;font-weight:500;font-size:16px}.wt-s small{display:block;font-size:14px;color:var(--ink-2)}
.wt-e{display:flex;align-items:center;gap:12px}.wt-e>span:first-child{flex:1;min-width:0}.wt-e>.badge{flex:none;margin:0}
.wt-foot+.wt-foot{margin-top:8px}.wt .wt-form form.inline{margin:0}.wt-form .wt-do button,.wt-form .wt-do .button,.wt-top form button{min-height:48px;margin:0}.wt-do .button{display:inline-flex;align-items:center;box-sizing:border-box}
@media (max-width:599px){.wt-form .wt-do>button:first-child,.wt-form .wt-do>form:first-child,.wt-form .wt-do>form:first-child>button{flex:1 1 100%;width:100%}}
.wt-l>details+details{border-top:1px solid var(--line)}.wt-l>details>summary{cursor:pointer;list-style:none;min-height:60px;box-sizing:border-box}.wt-l>details>summary::-webkit-details-marker{display:none}
.wt-l>details>summary::after{content:"";flex:none;width:9px;height:9px;margin:0 6px;border:solid var(--ink-3);border-width:2px 2px 0 0;transform:rotate(135deg)}.wt-l>details[open]>summary::after{transform:rotate(-45deg)}
.wt .wt-f{flex:1;display:flex;align-items:center;gap:14px;min-width:0;min-height:60px;margin:0;padding:8px 0 8px 14px;cursor:pointer;overflow-wrap:anywhere}.wt-f input{flex:none;margin:0}.wt-f>span{flex:1;min-width:0}.wt-f b{display:block;font-weight:500;font-size:16px}.wt-f a,.wt-s b a{color:inherit;text-decoration-color:var(--ink-3);text-underline-offset:3px}.wt-f small{display:block;font-size:14px;font-weight:400;color:var(--ink-2)}
.wt-gap{margin-top:12px!important}.wt .wt-lab{margin:0 0 10px!important}.wt-filter{display:grid;gap:8px}.wt-filter>*{width:100%;box-sizing:border-box;margin:0!important}
.wt-ticked{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:8px;margin:8px 4px 14px}.wt-form form+.row{margin-top:18px}.wt-ticked button{margin:0}.wt-ticked>small{flex:1 1 180px}.wt-two{display:flex;flex-wrap:wrap;gap:8px;margin-top:10px}.wt-two button{min-height:44px;margin:0}.wt .wt-mid{text-align:center}.wt-e form,.wt-m form{flex:none;margin:0}.wt-m{gap:12px;padding:10px 14px}.wt-m>input{flex:none;margin:0}.wt-m>div{flex:1;min-width:0;overflow-wrap:anywhere}.wt-m b,.wt-m small,.wt-m>div>span{display:block}.wt-m b{font-weight:500;font-size:16px}.wt-m small{font-size:13px;color:var(--ink-3)}.wt-m>div>span{font-size:14px;color:var(--ink-2)}
.wt-all{margin:0 4px 8px}.wt-t1{margin-bottom:12px}.wt-t1>small{display:block;font-size:14px;color:var(--ink-2)}.wt-t1>p{margin:10px 0;overflow-wrap:anywhere}.wt-t1 .wt-do{display:flex;flex-wrap:wrap;align-items:center;justify-content:flex-end;gap:10px}.wt-t1 .wt-do form{margin:0}.wt-t1 .wt-do button,.wt-t1 .wt-do .button{min-height:44px;margin:0}
.wt-in{padding:0 14px 14px}.wt-in ol{margin:0 0 10px;padding-inline-start:28px}.wt-in li{padding:2px 0;overflow-wrap:anywhere}.wt-in .wt-do{display:flex;flex-wrap:wrap;align-items:center;gap:10px 16px}.wt-in .wt-do form{margin:0}.wt-in .wt-do button{min-height:44px;margin:0}
@media (max-width:260px){.wt .wt-w>.mi{display:none!important}.wt-e:not(summary),.wt-m{flex-wrap:wrap}.wt-e:not(summary)>span:first-child{flex:1 1 100%}.wt-m>div{flex:1 1 60%}.wt-h{flex-wrap:wrap}.wt-h>div{flex:1 1 60%}.wt-rx{flex-wrap:wrap;justify-content:flex-end}.wt-rx>.wt-f{flex:1 1 100%}}
.wt a.wt-c{text-decoration:none}.wt-dl{flex:none;display:flex;align-items:center;justify-content:center;width:48px;height:48px;color:var(--link)}.wt-dl .mi{width:22px;height:22px}
.wt-h form,.wt-r>form,.wt-s form{flex:none;margin:0}.wt-h button{min-height:44px;margin:0}.wt-x{flex:none;min-width:48px;min-height:48px;margin:0!important;padding:0!important;color:var(--ink-3)!important;text-decoration:none}
.wt-in details.wt-how{margin-top:0;border-top:0}.wt-in pre,.wt-t1 pre,.wt-form pre{overflow-x:auto}.wt-copy{display:flex;align-items:center;justify-content:space-between;gap:10px;margin:12px 0 6px}.wt-copy button{min-height:44px;margin:0}
.wt-form>.pf{margin-bottom:4px}.wt .wt-q{margin:18px 0 8px!important}.wt .wt-form>.wt-q:first-child,.wt .wt-form>input[type=hidden]+.wt-q{margin-top:0!important}.wt .wt-then+.wt-t{margin-top:16px!important}.wt .wt-help{margin:6px 0 0;font-size:14px}.wt .wt-form button:disabled{opacity:.5;cursor:default}
.wt-cs{display:flex;flex-wrap:wrap;gap:8px}.wt .wt-form .wt-cs>label{position:relative;display:inline-flex;align-items:center;max-width:100%;min-height:44px;margin:0;font-weight:500}
.wt .wt-cs input{position:absolute;top:0;right:0;bottom:0;left:0;width:100%!important;height:100%!important;min-width:0;-webkit-appearance:none;appearance:none;margin:0!important;border:1px solid var(--ring);border-radius:22px!important;background:none;cursor:pointer}.wt .wt-cs input::before,.wt .wt-cs input::after,.wt .wt-tiles input::before,.wt .wt-tiles input::after{display:none!important}.wt .wt-cs input:checked{background:var(--accent-2);border-color:transparent;box-shadow:0 0 0 1px var(--ink)}
.wt .wt-cs input:focus-visible,.wt .wt-tiles input:focus-visible{outline:3px solid var(--link);outline-offset:2px}.wt-cs span{position:relative;pointer-events:none;padding:8px 16px;font-size:15px;line-height:20px;overflow-wrap:anywhere}.wt-cs input:checked+span{color:var(--accent-2-ink)}
.wt-tiles{display:flex;flex-wrap:wrap;gap:4px}.wt .wt-tiles>.tile-s{margin:0;min-height:44px}.wt .wt-tiles>label.tile-s{position:relative;display:flex;cursor:pointer}.wt .wt-tiles input{position:absolute;top:0;right:0;bottom:0;left:0;width:100%!important;height:100%!important;-webkit-appearance:none;appearance:none;margin:0!important;border:0!important;border-radius:16px!important;background:none;cursor:pointer}
.wt-tiles input:checked~.logo{outline:3px solid var(--accent);outline-offset:2px}.wt-tiles input:checked~span:last-child{font-weight:700}
.wt .wt-form fieldset{min-width:0;margin:4px 0 0;padding:0;border:0}.wt-form legend{padding:12px 0 2px;font-weight:600}.wt .wt-form .check code{display:inline-block;max-width:100%}.wt .wt-form .wt-do+.wt-t,.wt .wt-form form+.wt-t{margin-top:20px!important}.wt .pf-t>b,.wt .pf-t>span{white-space:normal;overflow-wrap:anywhere}
@media (max-width:260px){.wt .pf>.th{display:none}.wt .pf-t>small{overflow-wrap:normal}}
</style>"""
}
