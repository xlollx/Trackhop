package com.xlollx.songport.server

import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.server.PhoneAccess.Side
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Desktop's start (Desktop.kt): the phones' door, opened again if it was on. Whatever goes wrong here never stops Trackhop. */
internal fun Web.usePhones(dataDir: File, port: Int) {
    val log = { s: String -> env.log("phone", s) }
    runCatching {
        val links = phoneLinks(dataDir)
        // Also with the door closed: a sync a phone made goes on reading its link under the same rule.
        com.xlollx.songport.net.PublicOnly.applies = links::held
        phoneDoor = PhoneDoor(this, PhoneAccess(dataDir, log = log), port, log = log, links = links).also { it.begin() }
    }
        .onFailure { log("use from your phone did not start: ${it.message}") }
}

internal fun Web.phoneLinks(dataDir: File) = PhoneLinks(dataDir, owners = { env.store.data.jobs.flatMap { listOfNotNull(it.source.playlistId, it.target.playlistId) }.toSet() })

/** Why this request of a phone's is not taken: a form phones do not have, or a link into the home. Null when it is. */
internal fun Web.phoneRefusal(r: Web.Req): String? {
    if (r.method == "POST") PhoneRules.form(r.path, r.form)?.let { return it }
    val links = phoneDoor?.links ?: return PhoneRules.PROGRAM
    return links.refuse(r.path.asSequence() + r.query.values + r.form.values + r.rawForm.map { it.second })
}

/** A page of Trackhop's on its way to a phone that came in by the door: what only the computer has is taken off. */
internal object PhoneView {
    private const val AT_SERVICES = """<p class="muted">From a phone you can look, test, rename and choose a colour or a profile. Signing in and changing keys or addresses is done on the computer.</p>"""

    fun adapt(html: String, path: String): String {
        val page = html.replaceFirst(Html.DESKTOP_LINKS, Pwa.HEAD)
            .replaceFirst(Html.QUIT, " · " + Html.postButton("/phone/out", "Sign out this phone", "link", confirm = "Sign out this phone? To come back it needs a new code from the computer, or the password."))
        return if ("/connectors/" in path && !path.endsWith("/add")) page.replaceFirst("</h1>", "</h1>$AT_SERVICES") else page
    }

    /** "iPhone" from the browser's own words: the name in the computer's list, which the person can change. */
    fun name(userAgent: String?): String = when {
        userAgent == null -> "Phone"
        "iPhone" in userAgent -> "iPhone"
        "iPad" in userAgent -> "iPad"
        "Android" in userAgent -> if ("Mobile" in userAgent) "Android phone" else "Android tablet"
        "Macintosh" in userAgent -> "iPad or Mac"
        "Windows" in userAgent -> "Windows computer"
        else -> "Phone"
    }

    const val IPHONE_STEPS = """<ol><li>In <b>Safari</b>, tap <b>Share</b> (the square with the arrow; on the newest iOS it may be inside <b>•••</b>).</li><li>Tap <b>Add to Home Screen</b>, then <b>Add</b>.</li><li>Open <b>Trackhop</b> from the home screen.</li></ol>"""
    const val ANDROID_STEPS = """<ol><li>In <b>Chrome</b>, tap the menu <b>⋮</b>.</li><li>Tap <b>Add to Home screen</b>, then <b>Add</b>.</li><li>Open <b>Trackhop</b> from the home screen.</li></ol>"""

    fun steps(): String = """<h3>iPhone and iPad</h3>$IPHONE_STEPS<h3>Android</h3>$ANDROID_STEPS"""

    /** A code's letters in two halves, easier to read and type: "K7MQ W2XP". */
    fun spaced(code: String): String = code.chunked(4).joinToString(" ")

    fun time(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))

    fun ago(ms: Long): String = when {
        ms < 2 * 60_000L -> "now"
        ms < 2 * 3_600_000L -> "${ms / 60_000L} minutes ago"
        ms < 48 * 3_600_000L -> "${ms / 3_600_000L} hours ago"
        else -> "${ms / 86_400_000L} days ago"
    }
}

/** The card in Settings that leads to the page. */
internal fun Web.phoneCard(r: Web.Req): String {
    val door = phoneDoor
    if (door == null && edition == Html.Edition.DESKTOP) return ""
    val state = when {
        r.ex is PhoneExchange -> "This phone is using the Trackhop of your computer."
        door == null -> "This server's address and its QR code, and how to put it on the home screen."
        !door.access.on -> "Open this computer's Trackhop from an iPhone or an Android phone, and keep it on the home screen. Off."
        else -> "<strong>On.</strong> ${door.access.livePhones().size.let { if (it == 1) "1 phone" else "$it phones" }} let in."
    }
    return """<div class="card" id="phone"><h3><a href="/settings/phone">Use from your phone</a></h3><p class="muted">$state</p></div>"""
}

private const val PHONE_TITLE = "Use from your phone"
private const val AT = "/settings/phone"

/** Settings › Use from your phone: the switch and its phones on Desktop; the address on a server; this phone on a phone. */
internal fun Web.phoneAccessPage(r: Web.Req) {
    if (r.ex is PhoneExchange) return send(r.ex, 200, page(PHONE_TITLE, thisPhone(r.ex.phone)))
    val door = phoneDoor ?: return if (edition == Html.Edition.DESKTOP) send(r.ex, 404, errorPage(404)) else send(r.ex, 200, page(PHONE_TITLE, serverPhone(r)))
    val owner = ownerHere(r)
    if (r.method == "POST") {
        if (!owner) return redirect(r.ex, "$AT?err=${q(LocalOwner.NEEDED)}")
        return phoneAccessAction(r, door)
    }
    if (owner && door.access.on && r.query["pair"] != null) return pairView(r, door)
    if (owner) door.access.saveAgain()
    val body = StringBuilder(notice(r))
    door.access.unsaved?.let { body.append("""<div class="card err" role="alert"><p>${h(it)}</p></div>""") }
    if (!owner) body.append("""<div class="card"><p>${h(LocalOwner.NEEDED)}</p></div>""")
    if (door.access.on) onView(body, door, owner) else offView(body, door, owner)
    send(r.ex, 200, page(PHONE_TITLE, body.toString()))
}

private fun Web.phoneAccessAction(r: Web.Req, door: PhoneDoor) {
    val access = door.access
    // What did not reach the disk is said by the page itself ([PhoneAccess.unsaved]): "Off" alone would promise too much.
    fun back(ok: String? = null, err: String? = null, to: String = "") = redirect(r.ex, AT + (ok?.let { "?ok=${q(it)}" } ?: err?.let { "?err=${q(it)}" } ?: "") + to)
    val nets = r.rawForm.filter { it.first == "net" }.map { it.second }.toSet()
    when (r.form["action"]) {
        "on" -> {
            door.turnOn(r.form["password"].orEmpty().trim(), nets)?.let { return back(err = it) }
            access.newCode()
            return redirect(r.ex, "$AT?pair=1")
        }
        "off" -> { door.turnOff(); return back(ok = "Off: no phone can reach this computer's Trackhop. The phones stay in the list for the next time.") }
        "done" -> { access.dropCode(); return back() }
        "code" -> { if (access.on) access.newCode(); return redirect(r.ex, "$AT?pair=1${r.form["at"]?.let { "&at=${q(it)}" }.orEmpty()}") }
        "allow" -> { door.allow(nets); return back(ok = "Phones are let in on this network too.") }
        "forget-network" -> { door.forgetNetwork(r.form["id"].orEmpty()); return back(ok = "Phones are no longer let in on that network.") }
        "password" -> {
            val typed = r.form["password"].orEmpty().trim()
            access.passwordProblem(typed)?.let { return back(err = it) }
            access.setPassword(typed)
            return back(ok = "The password is changed. The phones already in stay in: sign them out if you need to.")
        }
        "out" -> { access.signOut(r.form["id"].orEmpty()); return back(ok = "Signed out: that phone needs a new code.", to = "#phones") }
        "out-all" -> { access.signOutAll(); return back(ok = "Every phone is signed out.", to = "#phones") }
        "away-on" -> {
            val name = Tailnet.name(r.form["name"]) ?: return back(err = "That is not a Tailscale name: it looks like my-computer.tail1234.ts.net.")
            door.setAway(true, name)
            return back(to = "#away")
        }
        "away-off" -> { door.setAway(false, null); return back(ok = "Trackhop no longer answers to your Tailscale name.") }
    }
    back()
}

// ------------------------------------------------------------------ the computer's pages

private const val HTTP_NOTE = """At home the page travels as plain http: it is not encrypted. Someone on the same Wi-Fi who knows how could read <b>and change</b> what the phone sees and sends, and use Trackhop as that phone until you sign it out. They would not get your services' sign-ins, nor this password unless it is typed on the phone: pair with the code, and never type a service's password on a page that says it is Trackhop's. For an encrypted address, use Tailscale (“Away from home” on this page, once it is on)."""

private fun passwordField(label: String): String =
    """<label for="phone-pw">${h(label)}</label><input type="text" id="phone-pw" name="password" value="${h(PhoneAccess.proposedPassword())}" minlength="${PhoneAccess.MIN_PASSWORD}" maxlength="200" autocomplete="off" autocapitalize="none" spellcheck="false" required style="font-family:ui-monospace,monospace">
<p class="muted">Keep it somewhere safe, or write your own (${PhoneAccess.MIN_PASSWORD} characters at least). You need it only for a phone that cannot scan the code. Trackhop does not show it again.</p>"""

private fun networkField(list: List<PhoneDoor.Around>): String {
    if (list.isEmpty()) return """<p class="warn">This computer is on no home network Trackhop can use now (no router found). You can turn it on anyway, for Tailscale, and let phones in when it is back on your Wi-Fi.</p>"""
    val one = list.size == 1
    return list.joinToString("") { n ->
        (if (one) """<input type="hidden" name="net" value="${h(n.key)}"><p>Network: <b>${h(n.label)}</b> <span class="muted">(this computer is ${h(n.address)})</span></p>"""
        else """<label class="check"><input type="checkbox" name="net" value="${h(n.key)}"> <span><b>${h(n.label)}</b> <span class="muted">(this computer is ${h(n.address)} there)</span></span></label>""") +
            if (n.known) "" else """<p class="muted">Trackhop cannot recognise this network's router, so here it stays on only until the computer sleeps, changes network or Trackhop restarts.</p>"""
    }
}

private fun firewallNote(port: Int): String {
    val os = System.getProperty("os.name").orEmpty()
    return when {
        os.startsWith("Windows", true) -> """<p class="warn"><b>Windows may ask</b> whether Trackhop can use your network: choose <b>Allow</b>, for private networks. If you cancel, Windows blocks phones and does not ask again.</p>"""
        os.startsWith("Mac", true) -> """<p class="muted">If macOS asks whether Trackhop may accept incoming connections, choose <b>Allow</b>.</p>"""
        else -> """<p class="muted">If this computer has a firewall on (ufw, firewalld), it has to let TCP port $port in.</p>"""
    }
}

private fun Web.offView(body: StringBuilder, door: PhoneDoor, owner: Boolean) {
    body.append("""<div class="card"><p>Open the Trackhop of <b>this computer</b> from your iPhone, iPad or Android phone, and keep it on the home screen like an app: your syncs, playlists and tools, free.</p>
<p class="muted">Trackhop keeps running here, so this computer has to be on and awake. Now it is <b>off</b>: Trackhop answers this computer only.</p></div>""")
    if (!owner) return
    body.append("""<form method="post" action="$AT" class="card"><input type="hidden" name="action" value="on"><h3>Turn it on</h3>${networkField(door.around(fresh = true))}
<p class="muted">Do this <b>at home</b>, on your own Wi-Fi: not in a café, a hotel or an office. On any other network it closes by itself. The computer itself still needs no password.</p>
${passwordField("Password for the phones")}${firewallNote(door.nextPort)}
<p class="warn">At home it is plain http: somebody on your Wi-Fi who knows how could read and change what the phone sees and sends. <a href="#good-to-know">More</a>.</p>
<p><button>Turn on and show the code</button></p></form>""")
    body.append("""<div class="card" id="good-to-know"><h3>Good to know</h3><p class="muted">$HTTP_NOTE</p>$CANNOT</div>""")
}

private const val CANNOT = """<p class="muted">A phone let in can see, run, change and delete your syncs, playlists and files here.</p><details><summary>What a phone cannot do</summary><p class="muted">Add a service or a radio station; sign in to a service or change its keys; read a playlist link that leads into your home network; make or restore a backup; choose folders of the computer; change where notifications, Lidarr or the AI point to; add plugins; update, reset or quit Trackhop. All of that stays on the computer, so a lost phone cannot give your sign-ins away.</p></details>"""

private fun Web.onView(body: StringBuilder, door: PhoneDoor, owner: Boolean) {
    val access = door.access
    val around = door.around(fresh = owner)
    val homes = door.homeAddresses()
    val strange = around.filter { !it.allowed }
    door.trouble?.let { body.append("""<div class="card err" role="alert"><p>${h(it)}</p></div>""") }
    body.append("""<div class="card ${if (homes.isNotEmpty() || door.awayOpen) "ok" else ""}">""")
    if (homes.isNotEmpty()) {
        body.append("""<h3>On</h3><p>Phones on your network open ${homes.joinToString(" or ") { "<code>http://${h(it)}</code>" }}</p>""")
        door.homeName()?.let { body.append("""<p class="muted">Or <code>http://${h(it)}</code>: a name that stays good if your router gives this computer another number. On a Wi-Fi with people you do not know, use the number: any device there can answer to a name.</p>""") }
    } else body.append("""<h3>On, but not on this network</h3><p>Phones cannot reach Trackhop here${if (door.awayOpen) ", except through Tailscale" else ""}. Back on your own network it opens again by itself.</p>""")
    if (around.any { it.allowed && !it.known }) body.append("""<p class="muted">Trackhop cannot recognise this network's router: here it stays on until the computer sleeps, changes network or Trackhop restarts.</p>""")
    if (owner) {
        body.append("""<div class="actions">""")
        if (homes.isNotEmpty() || door.awayOpen) body.append(Html.postButton(AT, "Add a phone", "", mapOf("action" to "code")))
        body.append(Html.postButton(AT, "Turn off", "secondary", mapOf("action" to "off")) + "</div>")
    }
    body.append("</div>")
    if (owner && strange.isNotEmpty()) body.append("""<form method="post" action="$AT" class="card"><input type="hidden" name="action" value="allow"><h3>${if (homes.isEmpty()) "You are on another network" else "Another network too"}</h3>
${networkField(strange)}<p class="muted">Let phones in here only if you know who else is on it: your home, not a café, a hotel or an office.</p><p><button class="secondary">Let phones in here too</button></p></form>""")

    access.tries?.let { t -> body.append("""<div class="card"><p><b>${if (t.count == 1) "1 wrong try" else "${t.count} wrong tries"}</b> with a code or the password since Trackhop started, the last from <code>${h(t.from)}</code>, ${PhoneView.ago(System.currentTimeMillis() - t.at)}.</p><p class="muted">Each wrong one makes the next wait longer. If it was nobody of yours, somebody on your network is trying: look at who uses your Wi-Fi.</p></div>""") }
    if (door.strangeAt != 0L) body.append("""<div class="card"><p>Something asked for this address through your router or a proxy, ${PhoneView.ago(System.currentTimeMillis() - door.strangeAt)}, and was refused: phones are let in only straight from your own network.</p><p class="muted">If the router forwards port ${access.port} from the internet to this computer, take that rule away. A repeater or a second router that puts its own number in place of the phones' has the same effect: connect the phone to the main Wi-Fi.</p></div>""")

    val phones = access.livePhones()
    body.append("""<div class="card" id="phones"><h3>Phones let in</h3>""")
    if (phones.isEmpty()) body.append("""<p class="muted">None yet.</p>""")
    val now = System.currentTimeMillis()
    for (p in phones) body.append("""<div class="row" style="margin:10px 0"><div><b>${h(p.name)}</b> <span class="badge">${if (p.side == Side.AWAY) "Tailscale" else "home"}</span><br><span class="muted">Last here ${PhoneView.ago(now - p.seen)}, from ${h(p.from)} · since ${h(Html.date(p.created))}</span></div>""" +
        (if (owner) Html.postButton(AT, "Sign out", "secondary", mapOf("action" to "out", "id" to p.id)) else "") + "</div>")
    if (owner && phones.isNotEmpty()) body.append("""<p>${Html.postButton(AT, "Sign out all phones", "danger", mapOf("action" to "out-all"), confirm = "Sign out every phone? Each one needs a new code, or the password, to come back.")}</p>""")
    body.append("""<p class="muted">A phone you do not know? Sign it out, then change the password. Each one is signed out by itself after 30 days without use, and in any case after 180 days.</p></div>""")
    if (!owner) return

    body.append(awayCard(door))
    if (access.networks.isNotEmpty()) body.append("""<details class="card"><summary>Networks where phones are let in (${access.networks.size})</summary>""" + access.networks.joinToString("") { n ->
        """<div class="row" style="margin:10px 0"><div>${h(n.label)}${if (door.around().any { it.key == n.id }) """ <span class="badge">here now</span>""" else ""}</div>${Html.postButton(AT, "Remove", "secondary", mapOf("action" to "forget-network", "id" to n.id))}</div>"""
    } + "</details>")
    body.append("""<details class="card"><summary>Change the password</summary><form method="post" action="$AT"><input type="hidden" name="action" value="password">${passwordField("New password")}<p><button class="secondary">Change it</button></p></form></details>""")
    body.append("""<details class="card"><summary>The phone does not open the page?</summary>${troubleList(access.port)}</details>""")
    body.append("""<div class="card" id="good-to-know"><h3>Good to know</h3><p class="muted">$HTTP_NOTE</p>$CANNOT</div>""")
}

private fun troubleList(port: Int): String {
    val os = System.getProperty("os.name").orEmpty()
    val firewall = when {
        os.startsWith("Windows", true) -> "<b>Windows Firewall.</b> Open <b>Windows Security › Firewall &amp; network protection › Allow an app through firewall</b>, find <b>Trackhop</b> and tick <b>Private</b>. If Windows calls your home Wi-Fi Public, do not tick Public: change the Wi-Fi to Private instead (<b>Settings › Network &amp; internet › Wi-Fi ›</b> your network's properties). If Trackhop is there twice or blocked, remove it, turn this off and on again, and choose Allow."
        os.startsWith("Mac", true) -> "<b>The Mac's firewall</b>, if it is on: <b>System Settings › Network › Firewall › Options</b>, and allow incoming connections for Trackhop."
        else -> "<b>A firewall</b> on this computer: let TCP port $port in from your network (for example <code>sudo ufw allow from 192.168.0.0/16 to any port $port proto tcp</code>)."
    }
    return """<ul><li>The phone must be on the <b>same Wi-Fi</b> as this computer: not on mobile data, not on the guest Wi-Fi.</li><li>$firewall</li>
<li>Some routers keep devices apart (“AP isolation”, “client isolation”): turn it off for your own Wi-Fi.</li><li>A <b>VPN</b> on the phone or here can hide the home network: pause it to try.</li><li>The computer must be awake.</li><li>It worked and then stopped? The router may have given this computer <b>another number</b>: use the address on this page, and reserve it for this computer in the router’s settings so it stays.</li></ul>"""
}

private fun awayCard(door: PhoneDoor): String {
    val access = door.access
    val t = Tailnet.look(access.port)
    val sb = StringBuilder("""<div class="card" id="away"><h3>Away from home (and encrypted)</h3><p class="muted"><a href="https://tailscale.com">Tailscale</a> joins your own devices in a private network, free for personal use. Your phone then reaches this computer from anywhere, over https, and nothing is put on the internet. The devices of your Tailscale network, and people you shared this computer with there, can open the sign-in page; they still need a code or the password.</p>""")
    fun form(name: String?) = """<form method="post" action="$AT"><input type="hidden" name="action" value="away-on">""" +
        (if (name != null) """<input type="hidden" name="name" value="${h(name)}">""" else """<label for="ts-name">This computer's Tailscale name</label><input type="text" id="ts-name" name="name" value="${h(access.awayName.orEmpty())}" placeholder="my-computer.tail1234.ts.net" autocapitalize="none" autocomplete="off" spellcheck="false" required>""") +
        """<p><button class="secondary">${if (name != null) "Let my phones in from Tailscale" else "Use this name"}</button></p></form>"""
    val name = access.awayName
    when {
        !access.away && t == null -> sb.append("""<p>Trackhop does not see Tailscale here. Install it on this computer and on the phone, sign in to both with the same account, then open this page again.</p><details><summary>It is installed</summary>${form(null)}</details>""")
        !access.away && t?.running != true -> sb.append("""<p>Tailscale is installed but not connected: open it and sign in, then open this page again.</p>""")
        !access.away && t?.name == null -> sb.append("""<p>Tailscale gives this computer no name yet: turn on <b>MagicDNS</b> in Tailscale's DNS settings, then open this page again.</p>""")
        !access.away -> sb.append("""<p>This computer is <b>${h(t!!.name)}</b> in your Tailscale network.</p>${form(t.name)}""")
        else -> {
            if (t?.funnel == true) sb.append("""<p class="warn"><b>Funnel is on</b> for this address: it offers it to the whole internet. Trackhop refuses those visitors, but turn it off: <code>tailscale funnel --https=443 off</code></p>""")
            if (t?.name != null && t.name != name) sb.append("""<p class="warn">Tailscale now calls this computer <b>${h(t.name)}</b>.</p>${form(t.name)}""")
            if (t?.serves == true) sb.append("""<p><span class="ok">Ready:</span> <code>https://${h(name)}</code></p>""")
            else sb.append("""<p>One command, once, in ${if (System.getProperty("os.name").startsWith("Windows", true)) "PowerShell" else "a terminal"} on this computer:</p><pre>tailscale serve --bg ${access.port}</pre>
<p class="muted">The first time, Tailscale may give you a link to turn on https for your network. On Linux it may want <code>sudo</code> in front. Then your phone opens <code>https://${h(name)}</code>, with Tailscale on.</p>""")
            sb.append("""<p class="muted">A phone needs its own code for this address: <b>Add a phone</b>, then <b>Tailscale</b>. To undo the command: <code>tailscale serve --https=443 off</code>.</p>""")
            sb.append(Html.postButton(AT, "Stop using Tailscale", "secondary", mapOf("action" to "away-off")))
        }
    }
    return sb.append("</div>").toString()
}

/** The code on show, until a phone uses it: the page asks again every few seconds. */
private fun Web.pairView(r: Web.Req, door: PhoneDoor) {
    val access = door.access
    val code = access.shownCode()
    val again = Html.postButton(AT, "Show a new code", "", mapOf("action" to "code"))
    // Its press also ends the code: whoever photographed the screen has nothing.
    val done = Html.postButton(AT, "Done", "secondary", mapOf("action" to "done"))
    if (code == null) return send(r.ex, 200, page("Add a phone", """<div class="card"><p>The code has expired: each one is good for five minutes.</p><div class="actions">$again $done</div></div>"""))
    code.usedBy?.let { return redirect(r.ex, "$AT?ok=${q("$it is in. If that was not your phone, sign it out below.")}#phones") }
    val homes = door.homeAddresses().map { "http://$it" }
    val away = access.awayName?.takeIf { door.awayOpen }?.let { "https://$it" }
    val all = homes + listOfNotNull(away)
    val at = r.query["at"]?.takeIf { it in all } ?: all.firstOrNull()
        ?: return redirect(r.ex, "$AT?err=${q(door.trouble ?: "Phones cannot reach this computer on this network.")}")
    val link = "$at/phone/pair?c=${code.long}"
    val body = StringBuilder()
    body.append("""<div class="card" style="text-align:center"><p>Point your phone's <b>camera</b> at this code, open the link and tap <b>Pair</b>.</p>
<p>${ShareLink.qrSvg(link, 240)?.replace("QR code of the link", "QR code to pair a phone").orEmpty()}</p>
<p class="muted">One phone, once, until ${PhoneView.time(code.until)}. Do not send it to anyone.</p>""")
    if (all.size > 1) body.append("""<p>""" + all.joinToString(" ") { a ->
        val label = if (a == away) "Tailscale" else if (homes.size > 1) "Home ${a.substringAfter("//").substringBeforeLast(':')}" else "At home"
        """<a class="button ${if (a == at) "" else "secondary"}" href="$AT?pair=1&amp;at=${q(a)}"${if (a == at) " aria-current=\"true\"" else ""}>$label</a>"""
    } + "</p>")
    body.append("</div>")
    body.append("""<div class="card"><h3>No camera?</h3><p>On the phone open <code style="white-space:nowrap">${h(at)}</code> and type</p><p style="font-size:1.9em;font-weight:700;letter-spacing:.12em;margin:.2em 0"><code>${PhoneView.spaced(code.short)}</code></p>
<p class="muted">The phone has to be on ${if (at == away) "your Tailscale network" else "the same Wi-Fi as this computer"}.</p></div>""")
    body.append("""<div class="card"><h3>Then, on the home screen</h3><p class="muted">The phone shows these steps too, after pairing.</p>${PhoneView.steps()}</div>""")
    body.append("""<div class="actions">$again $done</div>""")
    send(r.ex, 200, page("Add a phone", body.toString(), refresh = 4))
}

// ------------------------------------------------------------------ a phone's pages

private fun thisPhone(p: PhoneAccess.Phone): String =
    """<div class="card"><p>This is <b>${h(p.name)}</b>, using the Trackhop of your computer. The computer has to be on and awake.</p>
<p>${Html.postButton("/phone/out", "Sign out this phone", "secondary")}</p></div><div class="card"><h3>On the home screen</h3>${PhoneView.steps()}</div><div class="card">$CANNOT</div>"""

/** /phone/…: the door's own pages, the only ones a phone sees before it is let in. */
internal fun Web.phoneOwnPages(ex: HttpExchange, door: PhoneDoor, method: String, page: String, side: Side, from: String, phone: PhoneAccess.Phone?) {
    val access = door.access
    val query = fields(ex.requestURI.rawQuery.orEmpty())
    val form = if (method == "POST") fields(String(ex.requestBody.readNBytes(4_096))) else emptyMap()
    fun show(title: String, body: String, code: Int = 200, home: String? = null) {
        // Drawn as Desktop draws its pages, with no menu and no version: nobody is in yet.
        val html = Html.page(title, body, "", edition = Html.Edition.DESKTOP, showNav = false, theme = Theme.of(env), look = Look.attrs(env))
            .replaceFirst(Html.DESKTOP_LINKS, Pwa.HEAD).replaceFirst(Html.QUIT, "")
        send(ex, code, if (home == null) html else html.replaceFirst("\"/manifest.webmanifest\"", "\"/phone/app.webmanifest?k=${q(home)}\""))
    }
    fun letIn(e: PhoneAccess.Entry) {
        ex.responseHeaders.add("Set-Cookie", PhoneGate.cookie(e.session, side))
        redirect(ex, "/phone/home?k=${q(e.home)}")
    }
    val agent = PhoneView.name(ex.requestHeaders.getFirst("User-Agent"))
    when ("$method $page") {
        "GET pair" -> when {
            phone != null -> show("This phone is in", """<div class="card"><p>This phone is paired with the computer already.</p><p><a class="button" href="/">Open Trackhop</a></p></div>""")
            !access.goodCode(query["c"]) -> show("This code no longer works", """<div class="card"><p>It was used, or more than five minutes have passed. On the computer, open <b>Settings › Use from your phone › Add a phone</b> for a new one.</p><p class="muted">If nobody of yours used it, look at the list of phones there and sign out the one you do not know.</p><p><a class="button secondary" href="/phone/in">Type a code or the password</a></p></div>""", 410)
            else -> show("Pair this phone", """<form method="post" action="/phone/pair" class="card"><input type="hidden" name="c" value="${h(query["c"])}"><p>This phone will open the Trackhop of your computer.</p>
<label for="n">Name, for the computer's list</label><input type="text" id="n" name="name" value="${h(agent)}" maxlength="40" autocomplete="off"><p><button>Pair</button></p></form>""")
        }
        "POST pair" -> access.pair(form["c"], form["name"] ?: agent, side, from)?.let(::letIn) ?: redirect(ex, "/phone/pair")
        "GET in" -> if (phone != null) redirect(ex, "/") else show("Trackhop on your computer", signInBody(query["e"], query["s"]?.toLongOrNull()?.coerceIn(1, 3_600) ?: 60, side))
        "POST in" -> {
            // Counted before anything is compared: while it waits, not even the right password is looked at.
            val typed = form["typed"].orEmpty().trim()
            val wait = access.limit.attempt(from, "phone", typed)
            if (wait > 0) return redirect(ex, "/phone/in?e=wait&s=${(wait + 999) / 1000}")
            val e = access.signIn(typed, agent, side, from)
            if (e != null) { access.limit.succeeded(from, "phone", typed); letIn(e) }
            else { access.wrongTry(from, side); redirect(ex, "/phone/in?e=no") }
        }
        "POST out" -> {
            phone?.let { access.signOut(it.id) }
            ex.responseHeaders.add("Set-Cookie", PhoneGate.noCookie(side))
            redirect(ex, "/phone/in")
        }
        // Whether the cookie is there, for a page opened from another app (SameSite=Strict keeps it back on that first load).
        "GET here" -> send(ex, if (phone != null) 200 else 401, if (phone != null) "yes" else "no", "text/plain")
        "GET home" -> when {
            !access.goodHandoff(query["k"]) -> redirect(ex, "/")
            phone != null -> show("This phone is in", """<div class="card ok"><p>Now put Trackhop on the home screen, <b>from this page</b>.</p></div><div class="card">${if (agent.startsWith("Android")) PhoneView.ANDROID_STEPS else if (agent.startsWith("iP")) PhoneView.IPHONE_STEPS else PhoneView.steps()}
<p class="muted">If the home-screen app asks to sign in, use a new code from the computer, once.</p></div><p><a class="button" href="/">Open Trackhop here</a></p>
<script>if(navigator.standalone||matchMedia('(display-mode: standalone)').matches)location.replace('/')</script>""", home = query["k"])
            else -> show("Trackhop", """<form method="post" action="/phone/home" class="card" id="go"><input type="hidden" name="k" value="${h(query["k"])}"><p>Trackhop, from your home screen.</p><p><button>Open Trackhop</button></p></form>
<script>if(navigator.standalone||matchMedia('(display-mode: standalone)').matches)document.getElementById('go').submit()</script>""")
        }
        "POST home" -> {
            if (phone == null) access.handoff(form["k"], side)?.let { (_, session) -> ex.responseHeaders.add("Set-Cookie", PhoneGate.cookie(session, side)) }
            redirect(ex, "/")
        }
        "GET app.webmanifest" -> send(ex, 200, Pwa.manifest(startAt = "/phone/home?k=${q(query["k"].orEmpty())}"), "application/manifest+json")
        else -> send(ex, 404, "Not found", "text/plain")
    }
}

private fun signInBody(problem: String?, waitS: Long, side: Side): String {
    val said = when (problem) {
        "no" -> """<div class="card err" role="alert"><p>That is not the code on the computer, nor the password.</p></div>"""
        "wait" -> """<div class="card err" role="alert"><p>Too many tries: wait ${MultiUser.waitText(waitS * 1000)}, or scan the QR code on the computer, which always works.</p></div>"""
        else -> ""
    }
    return said + """<div class="card"><p>This phone is not let in yet. On the computer, open <b>Trackhop › Settings › Use from your phone › Add a phone</b>, then scan the code with the camera, or type it here.</p>
<form method="post" action="/phone/in"><label for="c">The code on the computer</label><input type="text" id="c" name="typed" autocomplete="one-time-code" autocapitalize="characters" autocorrect="off" spellcheck="false" maxlength="12" required><p><button>Open Trackhop</button></p></form></div>
<details class="card"><summary>Use the password</summary><form method="post" action="/phone/in"><input type="text" name="username" value="Trackhop" autocomplete="username" hidden><label for="p">Password for the phones</label><input type="password" id="p" name="typed" autocomplete="current-password" maxlength="200" required>${if (side == Side.HOME) """<p class="muted">Typed here, the password crosses your Wi-Fi without encryption. The code does not have that problem: it works once.</p>""" else ""}<p><button class="secondary">Open Trackhop</button></p></form></details>
<script>fetch('/phone/here',{credentials:'same-origin',cache:'no-store'}).then(function(r){if(r.ok)location.replace('/')}).catch(function(){})</script>"""
}

private fun fields(s: String): Map<String, String> = s.split('&').filter { it.isNotEmpty() }.mapNotNull { p ->
    runCatching { URLDecoder.decode(p.substringBefore('='), Charsets.UTF_8) to URLDecoder.decode(p.substringAfter('=', ""), Charsets.UTF_8) }.getOrNull()
}.toMap()

private fun q(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

// ------------------------------------------------------------------ a server (Docker)

/** A server listens on the network already, with its own password: its address, a QR code of it (nothing secret in it), the steps. */
private fun Web.serverPhone(r: Web.Req): String {
    val address = serverAddress(r.ex.requestHeaders.getFirst("Host"), r.ex.requestHeaders.getFirst("X-Forwarded-Proto"), env.baseUrl)
    val sb = StringBuilder()
    if (unprotected) sb.append("""<div class="card err" role="alert"><p>This Trackhop has <b>no password</b>: anybody who reaches this address can use it. Set <code>SONGPORT_PASSWORD</code> before using it from a phone.</p></div>""")
    if (address == null) sb.append("""<div class="card"><p>You opened Trackhop as <code>${h(r.ex.requestHeaders.getFirst("Host"))}</code>, which only works on this machine. Open it from its network address (for example <code>http://192.168.1.20:8080</code>) and come back here for the QR code.</p></div>""")
    else sb.append("""<div class="card" style="text-align:center"><p>Point your phone's <b>camera</b> at this code and sign in${if (account != null) " with your own name" else ""}.</p><p>${ShareLink.qrSvg(address, 240)?.replace("QR code of the link", "QR code of this server's address").orEmpty()}</p><p><code>${h(address)}</code></p>
<p class="muted">The code holds the address only, not the password.</p></div>""")
    sb.append("""<div class="card"><h3>On the home screen</h3>${PhoneView.steps()}<p class="muted">The home-screen app may ask for the password again, once.</p></div>""")
    if (address?.startsWith("https://") != true) sb.append("""<div class="card"><h3>From outside, and encrypted</h3><p class="muted">On <code>http://</code> the password crosses your Wi-Fi without encryption. With <a href="https://tailscale.com">Tailscale</a> (free for personal use) on this server and on the phone, one command gives it a private https address, for the devices of your Tailscale network:</p>
<pre>tailscale serve --bg 8080</pre><p class="muted">8080 is the port Trackhop has on the server. ${if (unprotected) "" else "The password stays. "}A reverse proxy with https works too: <a href="https://trackhop.org/guide/docker#behind-a-reverse-proxy">how</a>.</p></div>""")
    return sb.toString()
}

/** The address the browser is using, when a phone could use it too; null on the machine's own (localhost, 127.0.0.1). */
internal fun serverAddress(host: String?, forwardedProto: String?, baseUrl: String): String? {
    val h = host?.trim()?.lowercase()?.takeIf { Regex("""[a-z0-9.\-]+(:\d{1,5})?|\[[0-9a-f:.]+](:\d{1,5})?""").matches(it) } ?: return null
    val name = h.substringBeforeLast(':', h).ifEmpty { h }
    if (name == "localhost" || h.startsWith("localhost") || name.startsWith("127.") || h.startsWith("[::1]") || name == "0.0.0.0") return null
    val base = baseUrl.trimEnd('/')
    if (base.substringAfter("://").substringBefore('/').lowercase() == h) return base
    return (if (forwardedProto?.substringBefore(',')?.trim() == "https") "https" else "http") + "://" + h + SubPath(baseUrl).prefix
}
