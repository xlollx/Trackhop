package com.xlollx.songport.server

import com.xlollx.songport.data.Tokens
import com.xlollx.songport.diy.DiyGuide
import com.xlollx.songport.diy.DiyService
import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.diy.Finding
import com.xlollx.songport.diy.FoundList
import com.xlollx.songport.diy.GuideCapture
import com.xlollx.songport.diy.GuideStep
import com.xlollx.songport.diy.HttpRecipeTransport
import com.xlollx.songport.diy.NotFound
import com.xlollx.songport.diy.Recipe
import com.xlollx.songport.diy.RecipeException
import com.xlollx.songport.diy.RecipeFormat
import com.xlollx.songport.diy.RecipeListing
import com.xlollx.songport.diy.RecipeRow
import com.xlollx.songport.diy.RecipeSession
import com.xlollx.songport.diy.RowField
import com.xlollx.songport.diy.SiteReport
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.ytmbridge.YtmCookies
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * The do-it-yourself connector on Desktop and Docker: a service Trackhop does not have, added from a HAR file of the user's own browser
 * ([HarFile]). The engine is the app's (`:core`, package `diy`); here is what stands between the file and a service, for the pages, the API
 * and the command line alike (DiyWeb.kt). While `DiySwitch` is off none of it is there; the Microsoft Store's package, and a person of a
 * shared server without the unofficial connectors, never have it.
 */
internal object ServerDiy {
    private val all = ConcurrentHashMap<String, DiyServices>()
    private val drafts = ConcurrentHashMap<String, DiyDraft>()

    /** Another site than the internet's: for the tests only. */
    @Volatile internal var testServices: ((ServerEnv) -> DiyServices)? = null

    /** At the start: a sync of [env] can read the services made here. A guide the last stop cut short leaves no sign-in behind. */
    fun install(env: ServerEnv, officialOnly: Boolean) {
        Providers.diyServices = if (officialOnly) null else { { of(env) } }
        if (Providers.diy() != null && env.tokens.get(DiyServices.TRIAL) != null) of(env).dropTrial()
    }

    private fun of(env: ServerEnv): DiyServices = all.getOrPut(env.owner) { testServices?.invoke(env) ?: DiyServices.of(env, HttpRecipeTransport(env.tokens)) }

    /** Tests only. */
    internal fun forget() { drafts.values.forEach { it.drop() }; drafts.clear(); all.clear(); testServices = null }

    /** Null while there is no such thing here. */
    val services: DiyServices? get() = Providers.diy()

    fun draft(env: ServerEnv): DiyDraft? = drafts[env.owner]?.takeIf { it.alive() }

    fun drop(env: ServerEnv) { drafts.remove(env.owner)?.drop() }

    /** [d] was left alone for too long. */
    fun expire(env: ServerEnv, d: DiyDraft) { drafts.remove(env.owner, d); d.drop() }

    /** The service was made: what the guide held goes, and its sign-in is the service's now. */
    fun done(env: ServerEnv) { drafts.remove(env.owner)?.forget() }

    /** Why a file is not taken. [code]: for the page's address and the API. */
    enum class Refused(val code: String, val text: String) {
        NOT_HAR("not-har", "diy_server_not_har"), TOO_LARGE("too-large", "diy_server_too_large"), CUT("cut", "diy_server_cut"),
        FULL("full", "diy_too_many"), GONE("gone", "diy_server_no_service"), NO_SIGN_IN("no-sign-in", "diy_server_no_sign_in"),
        SIGN_IN("sign-in", "diy_server_err_sign_in"), NO_FILE("no-file", "diy_server_no_file"), NO_COOKIES("no-cookies", "diy_server_no_cookies"),
        RECEIVED("received", "diy_server_allow_first"),
    }

    class Refusal(val why: Refused) : Exception(why.code)

    private fun <T> reading(read: () -> T): T = try { read() } catch (_: HarFile.NotOne) { throw Refusal(Refused.NOT_HAR) } catch (_: HarFile.TooLarge) { throw Refusal(Refused.TOO_LARGE) } catch (_: MultipartToDisk.Incomplete) { throw Refusal(Refused.CUT) }

    /** Reads the file and starts the guide on it: for a new service, or ([teach]) for one whose site changed. */
    fun begin(env: ServerEnv, input: InputStream, teach: Int = 0): DiyDraft {
        val s = services ?: throw Refusal(Refused.GONE)
        if (teach == 0 && s.all().size >= DiyServices.MAX) throw Refusal(Refused.FULL)
        val service = if (teach == 0) null else s.get(teach) ?: throw Refusal(Refused.GONE)
        if (service?.state == DiyService.State.RECEIVED) throw Refusal(Refused.RECEIVED)
        val capture = GuideCapture()
        val file = reading { HarFile.read(input, capture) }
        val d = DiyDraft(env, s, teach, service?.name, capture, file)
        drafts.put(env.owner, d)?.drop()
        d.begin()
        return d
    }

    /** A new sign-in for the service [number], from a file: only what its own hosts were sent, and of the headers those its recipe names. */
    fun signIn(env: ServerEnv, number: Int, input: InputStream) {
        val r = recipe(number)
        val file = reading { HarFile.read(input, null) }
        val session = file.signIns.of(r.site.hosts, r.session.headers)
        file.signIns.clear()
        if (isEmpty(session)) throw Refusal(Refused.NO_SIGN_IN)
        trySession(env, number, session)
    }

    /** The same from cookies pasted; the headers it had stay. */
    fun signIn(env: ServerEnv, number: Int, pasted: String) {
        val r = recipe(number)
        val had = env.tokens.get(DiyServices.id(number))?.let(RecipeSession::of) ?: RecipeSession()
        trySession(env, number, withCookies(r, had, pasted) ?: throw Refusal(Refused.NO_COOKIES))
    }

    private fun recipe(number: Int): Recipe {
        val s = services?.get(number) ?: throw Refusal(Refused.GONE)
        if (s.state == DiyService.State.RECEIVED) throw Refusal(Refused.RECEIVED)
        return s.recipe ?: throw Refusal(Refused.GONE)
    }

    /** One reading of the playlists shows whether the site takes it; if it says no, the sign-in of before stays. */
    private fun trySession(env: ServerEnv, number: Int, session: RecipeSession) {
        val id = DiyServices.id(number)
        val before: Tokens? = env.tokens.get(id)
        env.tokens.set(id, session.toTokens())
        val s = services!!
        s.mended(number)
        try { runBlocking { s.byId(id)!!.playlists(env) } } catch (e: ProviderException) {
            if (e.code != 401) return
            if (before == null) env.tokens.clear(id) else env.tokens.set(id, before)
            throw Refusal(Refused.SIGN_IN)
        } catch (_: java.io.IOException) {
            // No connection says nothing of the sign-in.
        }
        env.log("diy", "service $number: signed in")
    }

    fun isEmpty(s: RecipeSession) = s.cookies.isEmpty() && s.headers.isEmpty()

    /** [had] with the cookies of [pasted] for [r]'s hosts: a bare `Cookie` line names no site, so it goes to the service's own alone. */
    fun withCookies(r: Recipe, had: RecipeSession, pasted: String): RecipeSession? {
        val bare = YtmCookies.header(pasted, listOf("nowhere.invalid")) != null
        val cookies = r.site.hosts.filter { !bare || DiyGuide.ofSite(it, r.site.start) }
            .mapNotNull { h -> YtmCookies.header(pasted, listOf(DiyGuide.siteOf(h)))?.takeIf { v -> v.length <= 16_000 && v.all { it.code in 0x20..0x7E } }?.let { h to it } }.toMap()
        return if (cookies.isEmpty()) null else had.copy(cookies = had.cookies + cookies)
    }

    /** The service this Trackhop has for the site at [host], if any. */
    fun known(host: String): MusicProvider? = (DiyGuide.address(host) as? DiyGuide.Address.Known)?.services?.firstNotNullOfOrNull { id -> Providers.services().firstOrNull { it.id == id } }
}

/**
 * One file on its way to become a service: which list is the playlists', which the opened playlist's, the playlist read again from its
 * start, the user's yes. In memory only, for [KEPT_MS] after the last touch; the sign-in stands under [DiyServices.TRIAL] meanwhile.
 */
internal class DiyDraft(
    private val env: ServerEnv, private val services: DiyServices, val teach: Int, val teachName: String?,
    private val capture: GuideCapture, file: HarFile.Read,
) {
    enum class Step { CHOOSE_PLAYLISTS, CHOOSE_SONGS, READING, TROUBLE, SONGS }

    /** What went wrong; [text]: its words. */
    enum class Trouble(val text: String) {
        NO_PLAYLISTS("diy_server_no_playlists"), NO_SONGS("diy_server_no_songs"), UNREADABLE("diy_unreadable"), KNOWN("diy_known"), NO_OTHER("diy_server_no_other"),
        NO_SIGN_IN("diy_server_no_sign_in"), SIGN_IN("diy_server_err_sign_in"), CHECK("diy_server_err_check"), CONNECTION("diy_err_connection"), NOT_AGAIN("diy_err_not_again"),
        TOO_LONG("diy_err_too_long"), PAUSED("diy_err_paused"), NOT_YOURS("diy_server_not_yours"), EMPTY("diy_err_empty"),
        ;

        /** The same file, asked again, may do. */
        val again get() = this == CONNECTION || this == PAUSED || this == NOT_AGAIN
        /** Cookies pasted may do. */
        val cookies get() = this == NO_SIGN_IN || this == SIGN_IN
        /** Another recording may show what this one did not. */
        val record get() = this == NO_PLAYLISTS || this == NO_SONGS || this == NO_OTHER || this == NOT_YOURS || this == EMPTY
        /** The site itself may be one that cannot be read. */
        val site get() = record || this == UNREADABLE || this == NOT_AGAIN
        /** How the site is made can be sent: it is the site that was not read, not the wrong playlist that was opened. */
        val send get() = site && this != NOT_YOURS && this != EMPTY
    }

    private val signIns = file.signIns
    private val pages = file.pages
    private var lists: FoundList? = null
    private var songs: FoundList? = null
    private var pasted: String? = null
    private var job: Job? = null
    @Volatile private var touched = System.currentTimeMillis()
    @Volatile private var over = false

    @Volatile var step = Step.READING; private set
    @Volatile var trouble: Trouble? = null; private set
    @Volatile var choices: List<FoundList> = emptyList(); private set
    @Volatile var known: MusicProvider? = null; private set
    @Volatile var recipe: Recipe? = null; private set
    @Volatile var listing: RecipeListing? = null; private set
    @Volatile var rows: List<RecipeRow> = emptyList(); private set
    @Volatile var playlist = ""; private set
    @Volatile var suggested = teachName.orEmpty(); private set

    fun alive(): Boolean { if (!over) touched = System.currentTimeMillis(); return !over }

    init {
        scope.launch {
            while (!over) { delay(60_000); if (System.currentTimeMillis() - touched > KEPT_MS) ServerDiy.expire(env, this@DiyDraft) }
        }
    }

    /** Why the search found no list to read again; null for any other trouble. */
    @Volatile var reason: NotFound? = null; private set
    /** How many calls the file had. */
    val calls = file.calls
    /** The playlists that were found, when it is the songs that were not. */
    val playlistsFound: Int? get() = lists?.rowsRead

    /** What would be sent of a site that cannot be read: made once for each trouble, so that what is saved is what was shown. Null when no text could be made. */
    @Synchronized fun report(version: String): SiteReport? {
        val t = trouble?.takeIf { it.send && step == Step.TROUBLE && !over } ?: return null
        if (made?.first != t) made = t to capture.report(version, lists?.let { pageOf(it) ?: "https://${it.host}/" }, if (lists == null) GuideStep.PLAYLISTS else GuideStep.PLAYLIST, recipe?.takeIf { t == Trouble.NOT_AGAIN })
        return made?.second
    }
    private var made: Pair<Trouble, SiteReport?>? = null

    private fun wrong(t: Trouble, why: NotFound? = null) { made = null; trouble = t; reason = why; step = Step.TROUBLE }

    @Synchronized fun begin() = next(capture.playlists(), Step.CHOOSE_PLAYLISTS, Trouble.NO_PLAYLISTS) { take(it) }

    private fun next(f: Finding, ask: Step, none: Trouble, sure: (FoundList) -> Unit) = when (f) {
        is Finding.Sure -> sure(f.list)
        is Finding.Ask -> { choices = f.lists; step = ask }
        is Finding.None -> wrong(if (f.why == NotFound.NO_LIST || f.why == NotFound.NOTHING_SEEN) none else Trouble.UNREADABLE, f.why)
    }

    private fun take(l: FoundList) {
        val host = pageOf(l)?.toHttpUrlOrNull()?.host ?: l.host
        ServerDiy.known(host)?.let { known = it; return wrong(Trouble.KNOWN) }
        lists = l
        if (suggested.isEmpty()) suggested = DiyGuide.suggestedName(host)
        next(capture.tracks(), Step.CHOOSE_SONGS, Trouble.NO_SONGS) { songs = it; read() }
    }

    private fun pageOf(l: FoundList) = pages[l.host]

    /** One of [choices], from 0; null: none of them. */
    @Synchronized fun choose(i: Int?) {
        if (step != Step.CHOOSE_PLAYLISTS && step != Step.CHOOSE_SONGS) return
        val l = i?.let { choices.getOrNull(it) ?: return } ?: return wrong(Trouble.NO_OTHER)
        if (step == Step.CHOOSE_PLAYLISTS) take(l) else { songs = l; read() }
    }

    /** "No, show another list": the other one that was found, if there was one. */
    @Synchronized fun another() {
        if (step != Step.SONGS) return
        val other = choices.filter { it !== songs && it !== lists }
        val wereSongs = choices.any { it === songs }
        if (wereSongs && other.size == 1) { choices = other; step = Step.CHOOSE_SONGS } else wrong(Trouble.NO_OTHER)
    }

    @Synchronized fun paste(cookies: String): Boolean {
        val r = recipe ?: return false
        if (ServerDiy.withCookies(r, RecipeSession(), cookies) == null) return false
        pasted = cookies
        read()
        return true
    }

    @Synchronized fun again() { if (step == Step.SONGS || step == Step.TROUBLE && trouble?.again == true) read() }

    /** Reads the opened playlist from its start with the recipe, in the background: a call every second or so. */
    private fun read() {
        val l = lists ?: return; val t = songs ?: return
        val r = DiyGuide.recipe("Service", pageOf(l).orEmpty(), l, t, desktop = true) ?: return wrong(Trouble.UNREADABLE)
        recipe = r
        // The other sites of the file are of no use any more.
        signIns.keepOnly(r.site.hosts + choices.flatMap { c -> listOfNotNull(c.host, c.call?.details?.request?.url?.toHttpUrlOrNull()?.host) })
        val s = signIns.of(r.site.hosts, r.session.headers).let { of -> pasted?.let { ServerDiy.withCookies(r, of, it) } ?: of }
        if (ServerDiy.isEmpty(s)) return wrong(Trouble.NO_SIGN_IN)
        trouble = null; step = Step.READING
        env.tokens.set(DiyServices.TRIAL, s.toTokens())
        services.startTrial()
        job?.cancel()
        job = scope.launch {
            val failed: Trouble? = try {
                val runner = services.trial(r)
                val opened = runner.playlists().let { all -> capture.opened(all.rows) }
                val read = opened?.let { o -> runner.tracks(o.values.mapValues { it.value.first() }, o[RowField.COUNT]?.toIntOrNull()) }
                if (read == null) Trouble.NOT_YOURS else if (read.rows.isEmpty()) Trouble.EMPTY
                else { listing = read; rows = read.rows; playlist = opened[RowField.NAME].orEmpty(); null }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RecipeException) {
                when (e.kind) {
                    RecipeException.Kind.SIGN_IN -> Trouble.SIGN_IN
                    RecipeException.Kind.CHECK -> Trouble.CHECK
                    RecipeException.Kind.TOO_LONG -> Trouble.TOO_LONG
                    RecipeException.Kind.LIMIT, RecipeException.Kind.PAUSED -> Trouble.PAUSED
                    else -> Trouble.NOT_AGAIN
                }
            } catch (_: java.io.IOException) {
                Trouble.CONNECTION
            } catch (_: Exception) {
                Trouble.NOT_AGAIN
            }
            synchronized(this@DiyDraft) { if (!over) { if (failed == null) step = Step.SONGS else wrong(failed) } }
        }
    }

    /** The columns of the songs that can be mixed up. */
    val columns: List<RowField> get() = recipe?.let(DiyGuide::columns).orEmpty()

    @Synchronized fun swap(a: RowField, b: RowField): Boolean {
        if (step != Step.SONGS) return false
        recipe = DiyGuide.swapped(recipe ?: return false, a, b) ?: return false
        rows = DiyGuide.swapped(rows, a, b)
        return true
    }

    /** "Yes, these are mine": the service, made or taught again. Null when [name] is no name. */
    @Synchronized fun keep(name: String): DiyService? {
        val r = recipe?.takeIf { step == Step.SONGS && !over } ?: return null
        val n = teachName ?: name.trim().takeIf(RecipeFormat::isName) ?: return null
        val named = r.copy(name = n)
        val s = if (teach > 0) { services.replace(teach, named); services.get(teach) } else services.add(named)
        ServerDiy.done(env)
        return s
    }

    /** Everything seen goes; the trial's sign-in too. */
    fun drop() { val was = !over; forget(); if (was) services.dropTrial() }

    @Synchronized fun forget() {
        over = true
        job?.cancel()
        capture.clear(); signIns.clear(); pasted = null; choices = emptyList(); lists = null; songs = null; rows = emptyList(); listing = null; recipe = null; made = null
    }

    companion object {
        const val KEPT_MS = 30L * 60 * 1000
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
