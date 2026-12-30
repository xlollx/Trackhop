package com.xlollx.songport.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.diy.AppDiy
import com.xlollx.songport.diy.DiyBrowser
import com.xlollx.songport.diy.DiyGuide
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * The guide with which the user shows Trackhop a music site ([DiyGuideActivity] draws it): where it is, what was found, what comes next.
 * What the site answered stays in memory only ([capture]) and goes with the guide, whichever way it ends; so does the guide's sign-in, unless it became a service's.
 */
class DiyGuideModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    enum class Phase {
        ADDRESS, SIGN_IN, PLAYLISTS, SONGS, CHOOSE, READING, SONGS_SHOWN, NAME;

        /** The site is what the user looks at. */
        val onSite get() = this == SIGN_IN || this == PLAYLISTS || this == SONGS
    }

    /** What went wrong, with its text and its ways out in [DiyGuideActivity]. */
    enum class Trouble { UNREADABLE, NOT_YOURS, NO_PLAYLISTS, EMPTY, SIGN_IN, CHECK, CONNECTION, NOT_AGAIN, TOO_LONG, PAUSED }

    enum class Mode {
        /** A new service. */
        NEW,
        /** The site of a service here changed: the lists are shown again, its syncs go on. */
        TEACH,
        /** Its site alone, to sign in or to answer what it asks. */
        VISIT,
    }

    val mode: Mode = saved.get<String>(DiyGuideActivity.EXTRA_MODE)?.let { m -> Mode.entries.firstOrNull { it.name == m } } ?: Mode.NEW
    /** The number of the service taught again or visited; 0 for a new one. */
    val number: Int = saved[DiyGuideActivity.EXTRA_NUMBER] ?: 0

    private val transport = AppDiy.transport(app)
    private val services = AppDiy.services(app)
    val service = if (number > 0) services.get(number) else null
    /** Whose sign-in the site is opened with. */
    val profile: String get() = if (mode == Mode.VISIT) DiyServices.id(number) else DiyServices.TRIAL

    var typed by mutableStateOf(saved.get<String>(TYPED).orEmpty()); private set
    /** The site's page the guide opens; "" before there is one. */
    var start by mutableStateOf(saved.get<String>(START).orEmpty()); private set
    var phase by mutableStateOf(Phase.ADDRESS); private set
    var problem by mutableStateOf<DiyGuide.Address?>(null); private set
    /** The address in view now, as the site has it. */
    var address by mutableStateOf(saved.get<String>(ADDRESS).orEmpty()); private set
    var desktop by mutableStateOf(saved.get<Boolean>(DESKTOP) ?: false); private set
    /** The site asked for a sign-in while the guide was looking: it stopped, and is at the first step again. */
    var asked by mutableStateOf(false); private set
    /** Goes up when the page has to be loaded again, to be looked at from its start. */
    var reload by mutableIntStateOf(0); private set

    var found by mutableStateOf<Finding?>(null); private set
    /** The page has been still for a while and nothing like a list came. */
    var stuck by mutableStateOf(false); private set
    var choices by mutableStateOf<List<FoundList>>(emptyList()); private set
    /** What [choices] are: playlists, or the songs of one. */
    var choosing by mutableStateOf(GuideStep.PLAYLISTS); private set
    var trouble by mutableStateOf<Trouble?>(null); private set

    var recipe by mutableStateOf<Recipe?>(null); private set
    var listing by mutableStateOf<RecipeListing?>(null); private set
    var rows by mutableStateOf<List<RecipeRow>>(emptyList()); private set
    var playlistName by mutableStateOf(""); private set
    var name by mutableStateOf(saved.get<String>(NAME).orEmpty()); private set
    /** Set when the guide is over: the id of the service it made or mended. */
    var done by mutableStateOf<String?>(null); private set

    /** What would be sent of a site that cannot be read, while the user reads it; [Sending.report] null when no text could be made. */
    class Sending(val report: SiteReport?)
    var sending by mutableStateOf<Sending?>(null); private set
    /** The recipe of the last reading, for the report on a site that did not answer it. */
    private var tried: Recipe? = null

    private val capture = GuideCapture()
    /** The one thread that reads what the page sent: an answer can be long. */
    private val reader = Executors.newSingleThreadExecutor { r -> Thread(r, "diy-guide").apply { isDaemon = true } }
    private val reading = reader.asCoroutineDispatcher()
    @Volatile private var step: GuideStep? = null
    private var lists: FoundList? = null
    /** The page the playlists were on. */
    private var listsPage = ""
    private var songs: FoundList? = null
    private var looking: Job? = null
    private var still: Job? = null
    private var trying: Job? = null
    @Volatile private var kept = false

    init {
        if (saved.get<Boolean>(BEGUN) != true) {
            saved[BEGUN] = true
            when (mode) {
                Mode.NEW -> services.dropTrial()
                Mode.TEACH -> transport.lend(DiyServices.id(number))
                Mode.VISIT -> Unit
            }
            if (mode != Mode.VISIT) services.startTrial()
        }
        if (mode != Mode.NEW) service?.let { s ->
            if (start.isEmpty()) { start = s.start.orEmpty(); saved[START] = start; desktop = s.recipe?.site?.desktop == true; saved[DESKTOP] = desktop }
            name = s.name
        }
        // In view from the first moment, before the page has said anything.
        if (address.isEmpty()) address = start
        // Never looking from the first moment, with a sign-in there too: the site may ask for it again, and only the user can tell. The same when Android closed the app meanwhile.
        phase = if (start.isEmpty()) Phase.ADDRESS else Phase.SIGN_IN
    }

    // ------------------------------------------------------------------ the address and the sign-in

    fun type(text: String) { typed = text.take(500); saved[TYPED] = typed; problem = null }

    fun open() {
        when (val a = DiyGuide.address(typed)) {
            is DiyGuide.Address.Site -> open(a.url, a.host)
            // Known, and this build has none of its ways in: like any other site.
            is DiyGuide.Address.Known -> if (known(a) == null) open(a.url, a.host) else problem = a
            DiyGuide.Address.Wrong -> problem = a
        }
    }

    private fun open(url: String, host: String) {
        start = url; saved[START] = url
        address = url; saved[ADDRESS] = url
        rename(DiyGuide.suggestedName(host))
        phase = Phase.SIGN_IN
    }

    fun known(a: DiyGuide.Address.Known) = a.services.firstNotNullOfOrNull { id -> com.xlollx.songport.providers.Providers.services().firstOrNull { it.id == id } }

    fun at(url: String) {
        if (address == url) return
        address = url; saved[ADDRESS] = url
        // Another site is a sign-in there, or nothing the guide is about.
        if (step != null && url.startsWith("https://") && !DiyGuide.ofSite(Uri.parse(url).host, start)) return signInAsked()
        step?.let { s -> reader.execute { capture.at(url, s) } }
        moved()
    }

    /** "I've signed in": from here on the page is looked at, so it is loaded again. */
    fun signedIn() {
        transport.signed(profile)
        asked = false
        // Said on another site's page: the guide is about the one that was opened.
        if (mode != Mode.VISIT && !DiyGuide.ofSite(Uri.parse(address).host, start)) { address = start; saved[ADDRESS] = start }
        if (mode == Mode.VISIT) { services.mended(number); finish(DiyServices.id(number)); return }
        lists = null; songs = null
        phase = Phase.PLAYLISTS
        watch(GuideStep.PLAYLISTS)
        reload++
    }

    // ------------------------------------------------------------------ the page is looked at

    /** What waits to be read of what the page sent, in characters. */
    private val waiting = AtomicLong()

    /** What [DiyBrowser.script] says, on the main thread. [origin] and [main] are the browser's word, not the page's: only a page of the site the user opened is heard, never a frame in it. */
    fun heard(origin: Uri, main: Boolean, said: String) {
        val s = step ?: return
        if (!main || origin.scheme != "https" || !DiyGuide.ofSite(origin.host, start)) return
        fun run(what: () -> Unit) {
            waiting.addAndGet(said.length.toLong())
            runCatching { reader.execute { try { runCatching(what) } finally { waiting.addAndGet(-said.length.toLong()) } } }
        }
        when (said.firstOrNull()) {
            '<' -> run { capture.left(said.drop(1), s) }
            '>' -> {
                // More than can be kept in memory: that answer is not looked at, the page goes on.
                val fits = waiting.get() + said.length <= MAX_WAITING
                val json = if (fits) said.substringAfter(' ', "") else ""
                run { capture.came(said.substring(1).substringBefore(' '), DiyBrowser.captured(json)) }
                moved(); look()
            }
            '!' -> signInAsked()
        }
    }

    /** The site wants a sign-in while the guide looks: it stops, what it saw goes, and it begins again once the user says so. */
    private fun signInAsked() {
        trying?.cancel(); looking?.cancel()
        watch(null)
        still?.cancel()
        runCatching { reader.execute { capture.clear() } }
        lists = null; songs = null; choices = emptyList()
        asked = true
        phase = Phase.SIGN_IN
        reload++
    }

    val watching: Boolean get() = phase == Phase.PLAYLISTS || phase == Phase.SONGS

    private fun watch(s: GuideStep?) {
        step = s
        found = null
        stuck = false
        trouble = null
        moved()
    }

    /** Something happened on the page: it is not stuck, for now. */
    private fun moved() {
        still?.cancel()
        stuck = false
        if (step == null) return
        still = viewModelScope.launch {
            delay(STILL_MS)
            // What hung is let go by now: a last look.
            if (looking?.isActive != true) lookNow()
            stuck = found == null || found is Finding.None
        }
    }

    private fun look() {
        if (looking?.isActive == true) return
        looking = viewModelScope.launch { delay(LOOK_MS); lookNow() }
    }

    private suspend fun lookNow() {
        val s = step ?: return
        val f = withContext(reading) { runCatching { if (s == GuideStep.PLAYLISTS) capture.playlists() else capture.tracks() }.getOrNull() }
        if (step == s && f != null) found = f
    }

    /** "Next", after what the band says it found. */
    fun next() {
        val s = step ?: return
        when (val f = found) {
            is Finding.Sure -> take(f.list, s)
            is Finding.Ask -> { choices = f.lists; choosing = s; watch(null); phase = Phase.CHOOSE }
            else -> Unit
        }
    }

    fun choose(l: FoundList) = take(l, choosing)

    /** "None of these", or the way back to the page from any trouble. */
    fun backToSite(s: GuideStep = choosing) {
        trying?.cancel()
        // Shown again, they are found again.
        songs = null
        if (s == GuideStep.PLAYLISTS) lists = null
        phase = if (s == GuideStep.PLAYLISTS) Phase.PLAYLISTS else Phase.SONGS
        watch(s)
        reload++
    }

    private fun take(l: FoundList, s: GuideStep) {
        if (s == GuideStep.PLAYLISTS) {
            lists = l
            listsPage = address
            // The songs came first (the step was skipped): both are there now.
            if (songs != null) { choosing = GuideStep.PLAYLIST; watch(null); read(); return }
            phase = Phase.SONGS
            choosing = GuideStep.PLAYLIST
            watch(GuideStep.PLAYLIST)
        } else {
            songs = l
            choosing = GuideStep.PLAYLIST
            watch(null)
            if (lists == null) playlistsAfter() else read()
        }
    }

    /** "Open a playlist directly": the list of all of them is looked for on that page too. */
    fun skipPlaylists() {
        reader.execute { capture.skipFirst() }
        lists = null; songs = null; choices = emptyList()
        backToSite(GuideStep.PLAYLIST)
    }

    /** The songs are found and the step before was skipped: the playlists, now that one of them was opened. */
    private fun playlistsAfter() {
        phase = Phase.READING
        trying?.cancel()
        trying = viewModelScope.launch {
            when (val f = withContext(reading) { capture.playlists() }) {
                is Finding.Sure -> take(f.list, GuideStep.PLAYLISTS)
                is Finding.Ask -> { choices = f.lists; choosing = GuideStep.PLAYLISTS; phase = Phase.CHOOSE }
                is Finding.None -> trouble = Trouble.NO_PLAYLISTS
            }
        }
    }

    fun useDesktop() {
        desktop = true; saved[DESKTOP] = true
        trouble = null
        if (!watching) backToSite() else { moved(); reload++ }
    }

    /** "Send to Trackhop how it is made": the text is made once, here, and shown. Nothing leaves by itself. */
    fun send() {
        val s = if (phase == Phase.PLAYLISTS || trouble == Trouble.NO_PLAYLISTS) GuideStep.PLAYLISTS else GuideStep.PLAYLIST
        val r = tried?.takeIf { trouble == Trouble.NOT_AGAIN }
        viewModelScope.launch { sending = Sending(withContext(reading) { capture.report(BuildConfig.VERSION_NAME, start, s, r) }) }
    }

    fun notSending() { sending = null }

    fun signInAgain() { watch(null); phase = Phase.SIGN_IN; reload++ }

    // ------------------------------------------------------------------ the playlist read again from its start

    fun read() {
        val l = lists ?: return backToSite(GuideStep.PLAYLISTS)
        val t = songs ?: return backToSite(GuideStep.PLAYLIST)
        trouble = null
        accepted = false
        phase = Phase.READING
        trying?.cancel()
        trying = viewModelScope.launch {
            val r = DiyGuide.recipe(name.takeIf(RecipeFormat::isName) ?: "Service", listsPage, l, t, desktop)
            tried = r
            if (r == null) { trouble = Trouble.UNREADABLE; return@launch }
            try {
                services.startTrial()
                val runner = services.trial(r)
                val all = runner.playlists()
                val opened = withContext(reading) { capture.opened(all.rows) }
                if (opened == null) { trouble = Trouble.NOT_YOURS; return@launch }
                val read = runner.tracks(opened.values.mapValues { it.value.first() }, opened[RowField.COUNT]?.toIntOrNull())
                if (read.rows.isEmpty()) { trouble = Trouble.EMPTY; return@launch }
                recipe = r; listing = read; rows = read.rows; playlistName = opened[RowField.NAME].orEmpty()
                phase = Phase.SONGS_SHOWN
            } catch (e: CancellationException) {
                throw e
            } catch (e: RecipeException) {
                trouble = when (e.kind) {
                    RecipeException.Kind.SIGN_IN -> Trouble.SIGN_IN
                    RecipeException.Kind.CHECK -> Trouble.CHECK
                    RecipeException.Kind.TOO_LONG -> Trouble.TOO_LONG
                    RecipeException.Kind.LIMIT, RecipeException.Kind.PAUSED -> Trouble.PAUSED
                    else -> Trouble.NOT_AGAIN
                }
            } catch (_: java.io.IOException) {
                trouble = Trouble.CONNECTION
            } catch (_: Exception) {
                trouble = Trouble.NOT_AGAIN
            }
        }
    }

    fun swap(a: RowField, b: RowField) {
        val r = DiyGuide.swapped(recipe ?: return, a, b) ?: return
        recipe = r; rows = DiyGuide.swapped(rows, a, b)
    }

    /** "No, show another list": the other one found, else the page again. */
    fun another() {
        val other = choices.filter { it !== songs && choosing == GuideStep.PLAYLIST }
        if (other.size == 1 && choices.any { it === songs }) { choices = other; phase = Phase.CHOOSE } else { choices = emptyList(); backToSite(GuideStep.PLAYLIST) }
    }

    /** "Yes, these are mine". */
    fun accept() { accepted = true; if (mode == Mode.TEACH) keep() else phase = Phase.NAME }
    /** Nothing is ever kept without it. */
    private var accepted = false

    fun backToSongs() { accepted = false; phase = Phase.SONGS_SHOWN }

    fun rename(text: String) { name = text.take(RecipeFormat.MAX_NAME); saved[NAME] = name }
    val nameFits: Boolean get() = RecipeFormat.isName(name.trim())
    val room: Boolean get() = mode != Mode.NEW || services.all().size < DiyServices.MAX

    fun keep() {
        val r = (recipe ?: return).copy(name = if (mode == Mode.TEACH) service?.name ?: return else name.trim())
        if (!room || !accepted) return
        val id = runCatching { if (mode == Mode.TEACH) { services.replace(number, r); DiyServices.id(number) } else services.add(r).id }.getOrNull()
        if (id == null) { trouble = Trouble.NOT_AGAIN; phase = Phase.READING; return }
        finish(id)
    }

    private fun finish(id: String) {
        kept = true
        forget()
        DiyChanges.changed()
        done = id
    }

    /** What was seen of the site goes. */
    private fun forget() {
        step = null
        still?.cancel(); looking?.cancel()
        recipe = null; tried = null; sending = null; listing = null; rows = emptyList(); choices = emptyList(); found = null; lists = null; songs = null
        runCatching { reader.execute { capture.clear() } }
    }

    override fun onCleared() {
        forget()
        reader.shutdown()
        if (!kept && mode != Mode.VISIT) services.dropTrial()
    }

    private companion object {
        const val TYPED = "typed"; const val START = "start"; const val ADDRESS = "address"; const val DESKTOP = "desktop"; const val NAME = "name"; const val BEGUN = "begun"
        const val LOOK_MS = 400L
        /** A page that says nothing for this long has nothing more to say by itself. */
        const val STILL_MS = 7_000L
        /** Some of the longest answers there can be. */
        const val MAX_WAITING = 24_000_000L
    }
}
