package com.xlollx.songport.phone

import com.xlollx.songport.notify.Notify
import com.xlollx.songport.server.Auth
import com.xlollx.songport.server.Config
import com.xlollx.songport.server.Html
import com.xlollx.songport.server.JsonTokenVault
import com.xlollx.songport.server.Launched
import com.xlollx.songport.server.LocalOwner
import com.xlollx.songport.server.PhoneSettings
import com.xlollx.songport.server.launch
import com.xlollx.songport.server.RunMarks
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.sync.Timing
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Trackhop's engine and pages inside the app: Desktop's own start (server/…/Desktop.kt) without a tray and a browser.
 * [folder]: where everything is kept; [language]: the phone's, as "it-IT"; [store]: the edition for Apple's shop, with the same
 * line the server already draws for the Microsoft Store and Android for Google Play (installServerConnectors(officialOnly)).
 */
class PhoneServer(folder: String, told: String, store: Boolean = false, port: Int = PORT) {
    private val config = Config(
        // Deezer takes only https addresses: the site's page that hands the sign-in to the app, as on Android.
        keys + mapOf("SONGPORT_LOCALE" to told, "DEEZER_REDIRECT_URL" to "https://trackhop.org/deezer-redirect.html"), folder, HttpServer.free(port), "127.0.0.1",
    )
    private val app: Launched
    private var door: HttpServer

    init {
        Auth.appRedirect = APP
        com.xlollx.songport.server.phoneSpeaks(); PhoneSettings.speak(told)
        JsonTokenVault.elsewhere = { dir, saved -> phoneVault(dir, secrets(dir), saved) }
        if (!store) java.util.ServiceLoader.add("com.xlollx.songport.providers.ConnectorModule", com.xlollx.songport.yandex.YandexModule())
        if (!store) webViews()?.let { com.xlollx.songport.server.phoneBrowses(it) }
        hears()
        app = launch(config, Html.Edition.DESKTOP, officialOnly = store)
        PhoneSettings.speakAll(app.env)
        folders()?.let { com.xlollx.songport.server.phoneChoosesFolders(app.env, it) }
        // The secrets of the notification channels go in the Keychain with the sign-ins, as on Android in its Keystore; those a
        // build before this one left with the channels are moved.
        val left = Notify.channels(app.env).filter { c -> c.kind.fields.any { it.secret && !c.values[it.key].isNullOrEmpty() } }
        Notify.secretsInVault = true
        left.forEach { Notify.put(app.env, it) }
        door = app.web.start(config.port, loopbackOnly = true)
        app.started(warnNoPassword = false)
        com.xlollx.songport.ios.Naps.watch()
    }

    /** The pages' own address, without a page: on [PORT], or on any free port when another app has that one. */
    val base: String get() = "http://127.0.0.1:${door.address.port}"
    /** What the window opens first: it makes this window the owner's, once. */
    fun entrance(): String = LocalOwner.openUrl(base)
    /** The page that ends a sign-in the service sent back as [answer] ("songport://callback?code=…"). */
    fun ended(answer: String): String = "$base/callback" + answer.substring(answer.indexOfFirst { it == '?' || it == '#' }.takeIf { it >= 0 } ?: answer.length)
    /** Whether something is running: the screen stays on, and leaving the app is worth a word. */
    val busy: Boolean get() = com.xlollx.songport.sync.SyncState.running.value.isNotEmpty() || com.xlollx.songport.server.Tasks.all().any { !it.done }
    /**
     * Back on the screen: iOS may have closed the door while the app slept. When another app took the port meanwhile, the
     * pages open on another one: [base] changes, and the window must come in again through [entrance], because that app may
     * have seen its cookie, which is worth nothing from here on.
     */
    @Throws(Exception::class) fun back() {
        try { door.listenAgain() } catch (e: java.net.BindException) {
            LocalOwner.renew()
            door = app.web.start(HttpServer.free(0), loopbackOnly = true)
        }
    }
    /** What iOS does to an app it suspends; for the tests on a machine that suspends nobody. */
    internal fun asleep() = door.stop(0)
    /** Off the screen: everything on disk, since iOS may end the app without a word. */
    fun away() { app.runner.noteProgress(); app.env.store.flush() }

    private val watch = SyncWatch(app.env) { app.runner.startAll(listOf(it)) }
    /** The syncs as the app shows them over the pages; asked every couple of seconds while it is open. */
    fun look(): SyncLook = watch.look()
    /**
     * iOS is about to stop the app: each sync ends the song it is at and waits, with nothing half asked of a service.
     * If iOS leaves the app in memory [goOn] takes them from there; if not, the next start says how far they were.
     */
    fun sleep() { held = true; watch.sleep(); away() }
    fun goOn() { held = false; watch.goOn() }
    private var held = false
    private val onward = Onward(app.env)
    /** Whether a sync is at work or waits for its turn, one that is paused too. */
    val syncing: Boolean get() = SyncState.running.value.isNotEmpty() || SyncState.batches.value.values.any { !it.stopped && it.left.isNotEmpty() }
    /** What iOS is told while the syncs the person started go on off the screen; null when there is none. */
    fun going(): Going? = onward.look(held)
    /** [tell] at each start and end of a sync, on any thread: iOS is asked for its time at the tap, not when the app is leaving. */
    fun whenSyncsChange(tell: () -> Unit) { CoroutineScope(Dispatchers.Default).launch { SyncState.running.map { it.keys }.distinctUntilChanged().collect { tell() } } }
    /** What iOS did, in Settings > Log, for who writes to us about it. */
    fun note(text: String) = app.env.log("iPhone", text)
    /** The log to send, with what only the app's shell knows ([phone]); no secret, address or account in it. Not on the main thread: it reads the whole log. */
    fun report(phone: String): String = PhoneSettings.report(app.env, app.version, phone)
    /** The address of a new GitHub issue filled in with [report]. */
    fun issue(report: String): String = PhoneSettings.issue(report).first

    /**
     * Shortcuts' "Sync now": what is due by its schedule and what iOS stopped half way; when that is nothing, every sync with a
     * schedule, or simply every one. As a schedule would: a playlist that has not changed is only looked at. Answers how many.
     */
    fun syncNow(): Int {
        goOn()
        val env = app.env; val now = java.lang.System.currentTimeMillis(); val jobs = env.store.data.jobs
        if (SyncState.running.value.isNotEmpty()) return SyncState.running.value.size
        val cut = env.marks.interrupted().filter { it.kind == RunMarks.SYNC }.map { it.id }.toSet()
        val pick = jobs.filter { it.id in cut || app.runner.isDue(it, now) }.ifEmpty { jobs.filter { Timing.scheduled(it) } }.ifEmpty { jobs }
        val groups = Nway.groups(env).filter { g -> pick.any { SharedGroups.sharedSide(it) == g.id } }
        val grouped = Nway.memberJobIds(env.store.data)
        val alone = pick.filter { it.id !in grouped }
        alone.forEach { app.runner.start(it, scheduled = true) }
        return alone.size + groups.count { app.runner.startGroup(it, scheduled = true) }
    }
    /** Whether every sync has reached the point where it waits (or none runs): iOS may stop the app now, and no answer is lost. */
    val still: Boolean get() = com.xlollx.songport.sync.SyncState.let { it.parked.value.containsAll(it.running.value.keys) }

    /** What a long sync does with the screen: "ask", "keep" it on, or stop when the person "leave"s. Settings › This iPhone. */
    var longSync: String
        get() = PhoneSettings.longSync(app.env)
        set(value) { PhoneSettings.keepLongSync(app.env, value) }
    /** Whether this iPhone lets a sync go on off the screen (iOS 26 and later): the choices in Settings are other ones then. */
    var goesOn: Boolean
        get() = PhoneSettings.goesOn
        set(value) { PhoneSettings.goesOn = value }
    /** The pages' theme: "light", "dark", or anything else for the phone's own. The status bar and iOS's windows follow it. */
    val theme: String get() = PhoneSettings.theme(app.env)
    /** "Lock the app", as on Android. */
    val locked: Boolean get() = app.env.store.data.settings.appLock

    companion object {
        /** Desktop's: the address people registered with a service for it stays valid here. */
        const val PORT = 8642
        const val APP = "songport://callback"
        /** Before [start], for what is said when it fails. */
        fun speak(languages: List<String>) { Auth.appRedirect = APP; com.xlollx.songport.server.phoneSpeaks(); PhoneSettings.speak(PhoneSettings.spoken(languages)) }
        /** One of the app's own sentences (server/src/phone), its places filled in order. */
        fun say(name: String, with: List<String>): String = PhoneSettings.say(name, *with.toTypedArray())
        /** The language of the pages, as "it": the app's own windows speak it too. */
        val language: String get() = PhoneSettings.language()
        /** A line in the log, of the app's own windows. */
        internal fun note(text: String) = com.xlollx.songport.server.phoneNote(text)
        fun number(n: Int): String = PhoneSettings.number(n)
        /** [text] without what looks like a secret, an address or a person: for a log sent while the engine could not start, which would know them by name. */
        fun cleaned(text: String): String = com.xlollx.songport.data.Redact.text(text)
        /** "2.6.0 (1a2b3c4d5)": the engine in the app, and the commit it was built from. */
        val built: String get() = listOf("songport-version.txt", "commit.txt").map { com.xlollx.songport.ios.resource(it)?.takeIf { f -> f.isFile }?.readText()?.trim().orEmpty() }.let { (v, c) -> v + if (c.isEmpty()) "" else " ($c)" }
        /** [languages]: the phone's, the first wanted first. */
        @Throws(Exception::class) fun start(folder: String, languages: List<String>, store: Boolean): PhoneServer =
            try { PhoneServer(folder, PhoneSettings.spoken(languages), store) } catch (e: Exception) { throw e } catch (e: Throwable) { throw Exception("${e::class.simpleName}: ${e.message}") }
        /** The services' keys this build has (TIDAL_CLIENT_ID=…), as Android's has them: none in a build of anybody else, who types their own. */
        private var keys: Map<String, String> = com.xlollx.songport.ios.resource("keys.properties")?.takeIf { it.isFile }?.readLines().orEmpty()
            .filter { '=' in it }.associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
        /**
         * Only for the tests: every service is this address instead of its own; the path stays, the host goes in a header.
         * With "#real" after it the sign-in windows alone open the real sites, for a look at their first page.
         */
        fun pretend(at: String) {
            keys = mapOf("TIDAL_CLIENT_ID" to "made-up")
            if (!at.endsWith("#real")) com.xlollx.songport.server.phonePretends(at)
            com.xlollx.songport.ios.pretendServices(at.substringBefore('#'))
        }
    }
}
