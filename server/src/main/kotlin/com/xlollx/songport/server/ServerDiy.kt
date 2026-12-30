package com.xlollx.songport.server

import com.xlollx.songport.diy.Captured
import com.xlollx.songport.diy.DiyGuide
import com.xlollx.songport.diy.DiyService
import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.diy.Finding
import com.xlollx.songport.diy.FoundList
import com.xlollx.songport.diy.GuideCapture
import com.xlollx.songport.diy.GuideStep
import com.xlollx.songport.diy.Recipe
import com.xlollx.songport.diy.RecipeException
import com.xlollx.songport.diy.RecipeFormat
import com.xlollx.songport.diy.RecipeListing
import com.xlollx.songport.diy.RecipeRow
import com.xlollx.songport.diy.RowField
import com.xlollx.songport.diy.SiteReport
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * The do-it-yourself connector on Desktop and Docker: a service Trackhop does not have, shown to it by the user in the browser here
 * ([SiteGuide]), and read from then on by that browser alone ([BrowserRecipeTransport]). The engine is the app's (`:core`, package `diy`);
 * here is what stands between the browser and a service, for the pages (DiyWeb.kt). While `DiySwitch` is off none of it is there; the
 * Microsoft Store's package, the iPhone app, and a person of a shared server without the unofficial connectors, never have it.
 */
internal object ServerDiy {
    private val all = ConcurrentHashMap<String, DiyServices>()
    private val drafts = ConcurrentHashMap<String, DiyDraft>()

    /** Another site than the internet's, and windows that are not a browser's: for the tests only. */
    @Volatile internal var testServices: ((ServerEnv) -> DiyServices)? = null
    @Volatile internal var testWindow: ((Asked) -> GuideWindow)? = null

    /** The windows a guide asks for: see [SiteGuide]. */
    class Asked(val env: ServerEnv, val start: String, val look: WindowStart, val existing: String?, val visit: Pair<String, () -> Unit>?, val on: (GuideStep, Captured) -> Unit)

    /** At the start: a sync of [env] can read the services made here. A guide the last stop cut short leaves no sign-in behind. */
    fun install(env: ServerEnv, officialOnly: Boolean) {
        // Nor in the iPhone app: it is this server with no browser beside it that could show a site and read it again.
        Providers.diyServices = if (officialOnly || Auth.appRedirect != null) null else { { of(env) } }
        if (Providers.diy() != null && env.tokens.get(DiyServices.TRIAL) != null) of(env).dropTrial()
    }

    private fun of(env: ServerEnv): DiyServices = all.getOrPut(env.owner) { testServices?.invoke(env) ?: DiyServices.of(env, BrowserRecipeTransport(env)) }

    /** Tests only. */
    internal fun forget() { drafts.values.forEach { it.drop() }; drafts.clear(); all.clear(); testServices = null; testWindow = null }

    /** Null while there is no such thing here. */
    val services: DiyServices? get() = Providers.diy()

    fun draft(env: ServerEnv): DiyDraft? = drafts[env.owner]?.takeIf { it.alive() }

    fun drop(env: ServerEnv) { drafts.remove(env.owner)?.drop() }

    /** [d] was left alone for too long. */
    fun expire(env: ServerEnv, d: DiyDraft) { drafts.remove(env.owner, d); d.drop() }

    /** The service was made, or signed in to: what the guide held goes, and its sign-in is the service's now. */
    fun done(env: ServerEnv) { drafts.remove(env.owner)?.forget() }

    /** Why a guide does not begin. [code]: for the page's address; [text]: its words, where they are not the browser's own. */
    enum class Refused(val code: String, val text: String) {
        WRONG("address", "diy_address_wrong"), FULL("full", "diy_too_many"), GONE("gone", "diy_server_no_service"), NO_BROWSER("browser", ""), PASSWORD("password", "browser_needs_password"), OWNER("owner", ""),
    }

    class Refusal(val why: Refused) : Exception(why.code)
    /** Trackhop has the service of that site. */
    class Known(val service: MusicProvider) : Exception()

    /** Whether this person has a browser here for it. */
    fun hasBrowser(env: ServerEnv): Boolean = testWindow != null || BrowserEngine.on(env)

    internal fun window(a: Asked): GuideWindow =
        testWindow?.invoke(a) ?: SiteGuide(a.env, BrowserEngine.place ?: throw Refusal(Refused.NO_BROWSER), a.start, a.look, a.existing, a.visit, a.on).begin()

    /** The guide of a new service, on the site at the address the user typed. */
    fun begin(env: ServerEnv, typed: String, look: WindowStart): DiyDraft {
        val s = services ?: throw Refusal(Refused.GONE)
        val url = when (val a = DiyGuide.address(typed.take(500))) {
            DiyGuide.Address.Wrong -> throw Refusal(Refused.WRONG)
            is DiyGuide.Address.Site -> a.url
            // Known, and this server has none of its ways in: like any other site.
            is DiyGuide.Address.Known -> { a.services.firstNotNullOfOrNull { id -> Providers.services().firstOrNull { it.id == id } }?.let { throw Known(it) }; a.url }
        }
        if (s.all().size >= DiyServices.MAX) throw Refusal(Refused.FULL)
        return start(env, DiyDraft(env, s, DiyDraft.Kind.NEW, 0, url, null, look))
    }

    /** One that is here: taught again from its page ([DiyDraft.Kind.TEACH]), or signed in to again ([DiyDraft.Kind.VISIT]). */
    fun begin(env: ServerEnv, kind: DiyDraft.Kind, number: Int, look: WindowStart): DiyDraft {
        val s = services ?: throw Refusal(Refused.GONE)
        val service = s.get(number) ?: throw Refusal(Refused.GONE)
        val start = service.start?.takeIf { kind == DiyDraft.Kind.TEACH || service.recipe != null } ?: throw Refusal(Refused.GONE)
        return start(env, DiyDraft(env, s, kind, number, start, service.name, look))
    }

    private fun start(env: ServerEnv, d: DiyDraft): DiyDraft {
        if (!hasBrowser(env)) throw Refusal(Refused.NO_BROWSER)
        // The one before goes first: it has the browser.
        drafts.put(env.owner, d)?.drop()
        d.open()
        return d
    }
}

/**
 * One guide under way: where the user is, what the site showed, which list is the playlists' and which the opened playlist's, the playlist
 * read again from its start, the user's yes. In memory only, for [KEPT_MS] after the last touch; the sign-in stands under
 * [DiyServices.TRIAL] meanwhile.
 */
internal class DiyDraft(
    private val env: ServerEnv, private val services: DiyServices, val kind: Kind, val number: Int, val start: String, private val oldName: String?, private val look: WindowStart,
) {
    enum class Kind { NEW, TEACH, VISIT }

    enum class Step {
        /** The site is in front of the user: a window of their own, a moment between two windows, then one that Trackhop reads. */
        SIGN_IN, OPENING, PLAYLISTS, PLAYLIST,
        CHOOSE_PLAYLISTS, CHOOSE_SONGS, READING, TROUBLE, SONGS,
        /** Signed in again: nothing more to do. */
        DONE;

        val onSite get() = this == SIGN_IN || this == OPENING || this == PLAYLISTS || this == PLAYLIST
    }

    /** What went wrong; [text]: its words. */
    enum class Trouble(val text: String) {
        WINDOW(""), CLOSED("diy_server_closed"), NO_PLAYLISTS("diy_err_no_playlists"), UNREADABLE("diy_unreadable"),
        SIGN_IN("diy_err_sign_in"), CHECK("diy_err_check"), CONNECTION("diy_err_connection"), NOT_AGAIN("diy_err_not_again"),
        TOO_LONG("diy_err_too_long"), PAUSED("diy_err_paused"), NOT_YOURS("diy_err_not_yours"), EMPTY("diy_err_empty"),
        ;

        /** The same reading, asked again, may do. */
        val again get() = this == CONNECTION || this == PAUSED || this == NOT_AGAIN || this == UNREADABLE
        /** How the site is made can be sent: it is the site that was not read. */
        val send get() = this == NO_PLAYLISTS || this == UNREADABLE || this == NOT_AGAIN
    }

    val host: String = start.toHttpUrlOrNull()?.host.orEmpty()
    private val capture = GuideCapture()
    @Volatile private var calls = 0
    @Volatile private var movedAt = System.currentTimeMillis()
    /** The page the playlists were asked from. */
    @Volatile private var listsPage: String? = null
    private var lists: FoundList? = null
    private var songs: FoundList? = null
    private var job: Job? = null
    @Volatile private var touched = System.currentTimeMillis()
    @Volatile private var over = false

    @Volatile private var opened: GuideWindow? = null
    /** The site's window, while there is one to show. */
    val window: GuideWindow? get() = opened?.takeIf { it.running }
    /** Which of the two pages the user is asked for. */
    private var looking = GuideStep.PLAYLISTS
    private var askedBefore = 0
    /** The site asked for the sign-in while Trackhop was looking. */
    @Volatile var asked = false; private set
    /** Null: the site's windows say where the guide is. */
    @Volatile private var phase: Step? = null

    @Volatile var trouble: Trouble? = null; private set
    @Volatile var choices: List<FoundList> = emptyList(); private set
    @Volatile var recipe: Recipe? = null; private set
    @Volatile var listing: RecipeListing? = null; private set
    @Volatile var rows: List<RecipeRow> = emptyList(); private set
    @Volatile var playlist = ""; private set
    val suggested: String = oldName ?: DiyGuide.suggestedName(host)

    fun alive(): Boolean { if (!over) touched = System.currentTimeMillis(); return !over }

    init {
        scope.launch {
            while (!over) { delay(60_000); if (System.currentTimeMillis() - touched > KEPT_MS) ServerDiy.expire(env, this@DiyDraft) }
        }
    }

    // ------------------------------------------------------------------ the site's windows

    /** Opens the site: in the profile of the sign-in this guide has already, if it has one. */
    @Synchronized fun open() {
        phase = null; trouble = null; asked = false; askedBefore = 0
        val id = if (kind == Kind.VISIT) DiyServices.id(number) else DiyServices.TRIAL
        val existing = env.tokens.get(id)?.let { BrowserRecipeTransport.nameOf(it) }
        val visit = if (kind == Kind.VISIT) id to { services.mended(number); env.log("diy", "service $number: signed in") } else null
        opened = ServerDiy.window(ServerDiy.Asked(env, start, look, existing, visit, ::seen)).also { it.show(looking) }
    }

    /** One call of the site's page, from the browser's thread. */
    private fun seen(step: GuideStep, c: Captured) {
        if (over) return
        val key = "${++calls}"
        capture.left(key, step); capture.came(key, c)
        if (step == GuideStep.PLAYLISTS) c.page?.takeIf { DiyGuide.ofSite(it.toHttpUrlOrNull()?.host, start) }?.let { listsPage = it }
        movedAt = System.currentTimeMillis()
    }

    private fun touch() { opened?.usedAt = System.currentTimeMillis(); movedAt = System.currentTimeMillis() }

    val step: Step @Synchronized get() {
        phase?.let { return it }
        val w = opened ?: return Step.OPENING
        if (w.again != askedBefore) {
            // What was seen goes: it is shown again once the user signed in.
            askedBefore = w.again; asked = true
            capture.clear(); calls = 0; lists = null; songs = null; looking = GuideStep.PLAYLISTS; w.show(looking)
        }
        return when (w.step) {
            GuideWindow.Step.SIGN_IN -> Step.SIGN_IN
            GuideWindow.Step.OPENING -> Step.OPENING
            GuideWindow.Step.WATCHING -> if (looking == GuideStep.PLAYLISTS) Step.PLAYLISTS else Step.PLAYLIST
            GuideWindow.Step.FAILED -> wrong(Trouble.WINDOW)
            GuideWindow.Step.OVER -> when {
                kind == Kind.VISIT -> Step.DONE.also { phase = it }
                // Its user closed it: what it showed is still there.
                found().let { it is Finding.Sure || it is Finding.Ask } -> if (looking == GuideStep.PLAYLISTS) Step.PLAYLISTS else Step.PLAYLIST
                else -> wrong(Trouble.CLOSED)
            }
        }
    }

    private fun wrong(t: Trouble): Step { trouble = t; phase = Step.TROUBLE; return Step.TROUBLE }
    /** The text of what went wrong with the window. */
    val problem: String? get() = opened?.problem

    private var looked: Triple<GuideStep, Int, Finding>? = null
    /** What the search makes of what the site showed until now. */
    @Synchronized fun found(): Finding {
        looked?.takeIf { it.first == looking && it.second == calls }?.let { return it.third }
        val n = calls
        val f = if (looking == GuideStep.PLAYLISTS) capture.playlists() else capture.tracks()
        looked = Triple(looking, n, f)
        return f
    }
    /** The page has been still for a while and nothing like a list came. */
    val stuck: Boolean get() = System.currentTimeMillis() - movedAt > STILL_MS

    @Synchronized fun signedIn() { if (step == Step.SIGN_IN) { asked = false; touch(); opened?.signedIn() } }

    /** "Next", after what the page says it found. */
    @Synchronized fun next() {
        val s = step
        if (s != Step.PLAYLISTS && s != Step.PLAYLIST) return
        touch()
        when (val f = found()) {
            is Finding.Sure -> take(f.list, s == Step.PLAYLISTS)
            is Finding.Ask -> { choices = f.lists; phase = if (s == Step.PLAYLISTS) Step.CHOOSE_PLAYLISTS else Step.CHOOSE_SONGS }
            is Finding.None -> Unit
        }
    }

    /** "Open a playlist directly": the list of all of them is looked for on that page too. */
    @Synchronized fun skip() { if (step != Step.PLAYLISTS) return; capture.skipFirst(); lists = null; songs = null; ask(GuideStep.PLAYLIST) }

    private fun ask(what: GuideStep) { looking = what; phase = null; trouble = null; touch(); opened?.show(what) }

    private fun take(l: FoundList, playlists: Boolean) {
        if (playlists) { lists = l; if (songs != null) read() else ask(GuideStep.PLAYLIST); return }
        songs = l
        if (lists != null) return read()
        // The step before was skipped: the playlists, now that one of them was opened.
        when (val f = capture.playlists()) {
            is Finding.Sure -> take(f.list, true)
            is Finding.Ask -> { choices = f.lists; phase = Step.CHOOSE_PLAYLISTS }
            is Finding.None -> wrong(Trouble.NO_PLAYLISTS)
        }
    }

    /** One of [choices], from 0; null: none of them, and the site's page again. */
    @Synchronized fun choose(i: Int?) {
        val s = phase
        if (s != Step.CHOOSE_PLAYLISTS && s != Step.CHOOSE_SONGS) return
        val l = if (i == null) null else choices.getOrNull(i) ?: return
        if (l != null) take(l, s == Step.CHOOSE_PLAYLISTS) else back(if (s == Step.CHOOSE_PLAYLISTS) GuideStep.PLAYLISTS else GuideStep.PLAYLIST)
    }

    /** "No, show another list": the other one that was found, if there was one; else the site's page again. */
    @Synchronized fun another() {
        if (phase != Step.SONGS) return
        val other = choices.filter { it !== songs && it !== lists }
        if (choices.any { it === songs } && other.size == 1) { choices = other; phase = Step.CHOOSE_SONGS } else back(GuideStep.PLAYLIST)
    }

    /** The way back to the site from any trouble: its window if it is there, else another one, signed in as before. */
    @Synchronized fun back(to: GuideStep = if (lists == null || trouble == Trouble.NO_PLAYLISTS) GuideStep.PLAYLISTS else GuideStep.PLAYLIST) {
        job?.cancel()
        // Shown again, they are found again.
        songs = null
        if (to == GuideStep.PLAYLISTS) lists = null
        ask(to)
        if (window == null) open()
    }

    // ------------------------------------------------------------------ the playlist read again from its start

    @Synchronized fun again() { if (phase == Step.SONGS || phase == Step.TROUBLE && trouble?.again == true) read() }

    /** Closes the site's window and reads the opened playlist from its start with the recipe, in the background: a call every second or so. */
    private fun read() {
        val l = lists ?: return back(GuideStep.PLAYLISTS); val t = songs ?: return back(GuideStep.PLAYLIST)
        val r = DiyGuide.recipe("Service", listsPage ?: start, l, t, desktop = false) ?: run { wrong(Trouble.UNREADABLE); return }
        recipe = r
        trouble = null; phase = Step.READING
        val w = opened
        w?.finish(true)
        job?.cancel()
        job = scope.launch {
            val failed: Trouble? = try {
                val until = System.currentTimeMillis() + CLOSING_MS
                while (w?.running == true && System.currentTimeMillis() < until) delay(50)
                if (w != null && w.step != GuideWindow.Step.OVER) Trouble.WINDOW else {
                    env.tokens.get(DiyServices.TRIAL)?.takeIf { BrowserRecipeTransport.nameOf(it) != null }?.let { env.tokens.set(DiyServices.TRIAL, BrowserRecipeTransport.at(it, r.site.start)) }
                    services.startTrial()
                    val runner = services.trial(r)
                    val open = runner.playlists().let { all -> capture.opened(all.rows) }
                    val read = open?.let { o -> runner.tracks(o.values.mapValues { it.value.first() }, o[RowField.COUNT]?.toIntOrNull()) }
                    if (read == null) Trouble.NOT_YOURS else if (read.rows.isEmpty()) Trouble.EMPTY
                    else { listing = read; rows = read.rows; playlist = open[RowField.NAME].orEmpty(); null }
                }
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
            synchronized(this@DiyDraft) { if (!over && phase == Step.READING && recipe === r) { if (failed == null) phase = Step.SONGS else wrong(failed) } }
        }
    }

    /** The columns of the songs that can be mixed up. */
    val columns: List<RowField> get() = recipe?.let(DiyGuide::columns).orEmpty()

    @Synchronized fun swap(a: RowField, b: RowField): Boolean {
        if (phase != Step.SONGS) return false
        recipe = DiyGuide.swapped(recipe ?: return false, a, b) ?: return false
        rows = DiyGuide.swapped(rows, a, b)
        return true
    }

    /** "Yes, these are mine": the service, made or taught again. Null when [name] is no name. */
    @Synchronized fun keep(name: String): DiyService? {
        val r = recipe?.takeIf { phase == Step.SONGS && !over } ?: return null
        val named = r.copy(name = oldName ?: name.trim().takeIf(RecipeFormat::isName) ?: return null)
        val s = if (kind == Kind.TEACH) { services.replace(number, named); services.get(number) } else services.add(named)
        ServerDiy.done(env)
        return s
    }

    // ------------------------------------------------------------------ what would be sent, and the end

    /** How many calls of the site were looked at. */
    val seen: Int get() = calls
    /** Why the search found no list to read again; null for any other trouble, or while there is one. */
    val reason get() = if (phase == null && !over) (found() as? Finding.None)?.why else null

    /** Whether how the site is made can be sent now: it is in view, or it is what was not read. */
    val sends: Boolean get() = step.let { it == Step.PLAYLISTS || it == Step.PLAYLIST || it == Step.TROUBLE && trouble?.send == true }

    /** What would be sent of a site that cannot be read. [fresh]: as it is now, to be shown; else the one that was shown last, which is what is saved. */
    @Synchronized fun report(version: String, fresh: Boolean): SiteReport? {
        if (over || !sends) return null
        if (fresh) made = capture.report(version, start, if (lists == null) GuideStep.PLAYLISTS else GuideStep.PLAYLIST, recipe?.takeIf { trouble == Trouble.NOT_AGAIN })
        return made
    }
    private var made: SiteReport? = null

    /** Everything seen goes; the window and the trial's sign-in too. */
    fun drop() { val was = !over; forget(); opened?.finish(false); if (was && kind != Kind.VISIT) services.dropTrial() }

    @Synchronized fun forget() {
        over = true
        job?.cancel()
        capture.clear(); looked = null; choices = emptyList(); lists = null; songs = null; rows = emptyList(); listing = null; recipe = null; made = null
    }

    companion object {
        const val KEPT_MS = 30L * 60 * 1000
        /** A page that says nothing for this long has nothing more to say by itself. */
        internal var STILL_MS = 7_000L
        /** For the window to close and its profile to be written. */
        private const val CLOSING_MS = 60_000L
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
