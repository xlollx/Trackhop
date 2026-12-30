package com.xlollx.songport.diy

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.KeyValues
import com.xlollx.songport.plugins.StrictJson
import com.xlollx.songport.providers.MusicProvider
import kotlinx.coroutines.delay
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * One do-it-yourself service as the pages show it. [recipe]: null for one that a file brought ([State.RECEIVED]), when a newer Trackhop made it ([State.NEWER]) or the
 * file holds something else ([State.DAMAGED]). [start]: the page its guide opens, where it is known.
 */
class DiyService(val number: Int, val name: String, val recipe: Recipe?, val state: State, val start: String? = recipe?.site?.start) {
    val id: String get() = DiyServices.id(number)

    enum class State {
        /** Signed in, and its last call worked, or none was made. */
        READY,
        /** Came in with a file, which says its name and its page and nothing else: it is taught again here, or removed. */
        RECEIVED,
        /** No sign-in here (a backup never brings one), or the site refused it. */
        SIGN_IN,
        /** The site asks for a person: its page has to be opened. */
        CHECK,
        /** The site answers otherwise than it did: it has to be taught again. */
        CHANGED,
        /** Its last calls failed; it tries again by itself. */
        FAILING,
        NEWER,
        DAMAGED,
    }
}

/** What a backup carries of a service: its number there, its name and the page its guide opens. Never how it is read, nor the sign-in: anybody can have written a file. */
@Serializable
data class SavedDiy(val number: Int, val name: String = "", val start: String = "")

/**
 * The do-it-yourself services of this device or person: their recipes in `<dir>/recipes.json`, their sign-ins with the [transport], how
 * each is doing in [state]. Beside the connectors and never among them: not in the services added, never a target. Reached through
 * [com.xlollx.songport.providers.Providers.diy], only while [DiySwitch.shown].
 */
class DiyServices(
    dir: File,
    private val transport: RecipeTransport,
    private val state: KeyValues,
    /** Lines for the log: "service 1: a playlist, page 3: 200, 50 rows". */
    private val log: (String) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val dns: Dns = Dns.SYSTEM,
) {
    /** [name] and [hosts] of one taken away: the log still has its lines, and no report says them ([DiyNames]). */
    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    private data class Gone(val number: Int, val name: String, @EncodeDefault(EncodeDefault.Mode.NEVER) val hosts: List<String> = emptyList())

    /** [recipe]: of one that a file brought ([Kept.received]), its name and its page alone, where a recipe has them. */
    @Serializable
    private data class Made(val number: Int, val recipe: JsonElement)

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    private data class Kept(
        val format: Int = 1,
        /** The highest number ever given: one is never given twice, or a sync of the one before would read the new one. */
        val last: Int = 0,
        val services: List<Made> = emptyList(),
        /** The numbers a file brought, not taught here yet ([DiyService.State.RECEIVED]). */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val received: Set<Int> = emptySet(),
        @EncodeDefault(EncodeDefault.Mode.NEVER) val gone: List<Gone> = emptyList(),
    )

    private class Entry(val saved: Made, val name: String, val hosts: List<String>, val recipe: Recipe?, val newer: Boolean, val start: String?)

    private val file = File(dir, "recipes.json")
    private val lock = Any()
    private var kept: Triple<Long, Long, Pair<Kept, List<Entry>>>? = null
    private val providers = ConcurrentHashMap<Int, RecipeProvider>()
    private val paces = ConcurrentHashMap<String, RecipePace>()

    // ------------------------------------------------------------------ what is here

    fun all(): List<DiyService> = entries().map { e -> DiyService(e.saved.number, e.name, e.recipe, stateOf(e), e.start) }

    fun get(number: Int): DiyService? = all().firstOrNull { it.number == number }

    /** The source [id] names (`custom.1`), null when it is none of ours. One taken away is still answered, so that its syncs say why they stop. */
    fun byId(id: String): MusicProvider? {
        val n = numberOf(id)?.takeIf { it <= load().first.last } ?: return null
        return providers.getOrPut(n) { RecipeProvider(n, this) }
    }

    /** The ones a sync can be made from. */
    fun offered(): List<MusicProvider> = entries().filter { it.recipe != null }.mapNotNull { byId(id(it.saved.number)) }

    private fun stateOf(e: Entry): DiyService.State {
        val service = id(e.saved.number)
        if (received(e.saved.number)) return DiyService.State.RECEIVED
        if (e.recipe == null) return if (e.newer) DiyService.State.NEWER else DiyService.State.DAMAGED
        if (!transport.signedIn(service)) return DiyService.State.SIGN_IN
        return when (pace(service).lastError()) {
            null -> DiyService.State.READY
            RecipeException.Kind.SIGN_IN -> DiyService.State.SIGN_IN
            RecipeException.Kind.CHECK -> DiyService.State.CHECK
            RecipeException.Kind.CHANGED -> DiyService.State.CHANGED
            else -> DiyService.State.FAILING
        }
    }

    // ------------------------------------------------------------------ what the pages do

    /**
     * Tries [recipe] before it is kept, with the sign-in the guide holds under [TRIAL]: a runner like any other, with the same limits.
     * Only for one made here, from what the user's own browser showed: never one that somebody sent. [RecipeFormat.Refused] when it is no recipe.
     */
    fun trial(recipe: Recipe): RecipeRunner {
        val r = RecipeFormat.read(RecipeFormat.write(recipe))
        return runner(TRIAL, r, "a trial")
    }

    /** A new guide starts: what stopped the trial before is forgotten, its pace and its count of calls are not. */
    fun startTrial() = pace(TRIAL).mended()

    /** The guide was left without keeping anything: its sign-in goes. */
    fun dropTrial() { transport.forget(TRIAL); pace(TRIAL).mended() }

    /** Keeps [recipe] as a new service, with the sign-in of the trial. [RecipeFormat.Refused] when it is no recipe. */
    fun add(recipe: Recipe): DiyService {
        val text = RecipeFormat.write(recipe)
        val n = synchronized(lock) {
            val k = load().first
            require(k.services.size < MAX) { "more than $MAX do-it-yourself services" }
            val n = k.last + 1
            // Before anything is written or moved: a number past the last is no service's.
            require(n <= MAX_NUMBER) { "no number left" }
            save(k.copy(last = n, services = k.services + Made(n, StrictJson.parse(text))))
            n
        }
        transport.move(TRIAL, id(n))
        log("service $n: added")
        return get(n)!!
    }

    /** The site was taught again: [recipe] takes the place of [number]'s, whose syncs go on, with the sign-in of the trial. */
    fun replace(number: Int, recipe: Recipe) {
        val text = RecipeFormat.write(recipe)
        synchronized(lock) {
            val k = load().first
            require(k.services.any { it.number == number }) { "no such service" }
            save(k.copy(services = k.services.map { if (it.number == number) Made(number, StrictJson.parse(text)) else it }, received = k.received - number))
        }
        if (transport.signedIn(TRIAL)) transport.move(TRIAL, id(number))
        state[FROM_FILE + number] = ""
        mended(number)
        log("service $number: taught again")
    }

    /** The user signed in again, or answered the site's check: it is asked again at once. */
    fun mended(number: Int) {
        providers.remove(number)
        pace(id(number)).mended()
    }

    /** Whether the guide made [number] here, with this user looking on. One that a file brought is, once it is taught again ([replace]). */
    fun madeHere(number: Int): Boolean = recipe(number) != null && !received(number) && state[FROM_FILE + number].isNullOrEmpty()

    /** Whether the user can still be asked about [number], once a sync of it worked: one answer, whatever it is, and never again ([answered]). */
    fun askable(number: Int, data: StoreData): Boolean = madeHere(number) && state[ANSWERED + number] == null && data.jobs.filter { it.source.provider == id(number) }.map { it.id }
        .let { jobs -> data.reports.any { it.jobId in jobs && it.error == null && !it.partial } }

    fun answered(number: Int) { state[ANSWERED + number] = "1" }

    /** Its sign-in goes, the recipe stays. */
    fun signOut(number: Int) = transport.forget(id(number))

    /** Takes the service away, sign-in and all. Its syncs stay, and say why they stop. */
    fun remove(number: Int) {
        synchronized(lock) {
            val k = load().first
            if (k.services.none { it.number == number }) return
            save(k.copy(services = k.services.filter { it.number != number }))
        }
        transport.forget(id(number))
        mended(number)
        log("service $number: removed")
    }

    // ------------------------------------------------------------------ for a backup

    fun saved(): List<SavedDiy>? = entries().mapNotNull { e -> e.start?.let { SavedDiy(e.saved.number, e.name, it) } }.ifEmpty { null }

    /**
     * Brings in the services of a backup, by name and page alone: one that is here already ([same]) stays as it is here, any other comes beside those and waits to be
     * taught again ([DiyService.State.RECEIVED]). Answers how the numbers changed, for the syncs of the file: file's id to the id here, those that stay the same left
     * out. The numbers are given here, whatever the file says: the next ones, as for any new service.
     */
    fun restore(list: List<SavedDiy>): Map<String, String> = synchronized(lock) {
        var k = load().first
        val moved = LinkedHashMap<String, String>()
        for (s in list.distinctBy { it.number }.filter { it.number in 1..MAX_NUMBER && isSound(it) }) {
            val same = same(k, s)
            val n = same?.number ?: k.last + 1
            if (same == null) {
                if (k.services.size >= MAX || n > MAX_NUMBER) continue
                state[FROM_FILE + n] = "1"
                k = k.copy(last = n, services = k.services + stub(n, s.name, s.start), received = k.received + n)
            }
            if (n != s.number) moved[id(s.number)] = id(n)
        }
        if (k != load().first) save(k)
        moved
    }

    /** The service here that [s] of a file is: the same name for the same page. */
    private fun same(k: Kept, s: SavedDiy): Made? = k.services.firstOrNull { nameOf(it) == s.name && startOf(it) == s.start }

    private fun isSound(s: SavedDiy) = RecipeFormat.isName(s.name) && RecipeFormat.isStart(s.start)

    private fun stub(number: Int, name: String, start: String) = Made(number, buildJsonObject { put("name", name); put("site", buildJsonObject { put("start", start) }) })

    /** What bringing [s] in would come to: the id of the service here that it is (null: a new one), and its name. Null when it would not come in. */
    fun seen(s: SavedDiy): Pair<String?, String>? = if (!isSound(s)) null else same(load().first, s)?.let { id(it.number) } to s.name

    // ------------------------------------------------------------------ for the provider and the reports

    internal fun recipe(number: Int): Recipe? = entry(number)?.recipe
    internal fun newer(number: Int): Boolean = entry(number)?.newer == true
    internal fun name(number: Int): String = entry(number)?.name ?: load().first.gone.lastOrNull { it.number == number }?.name ?: id(number)
    internal fun received(number: Int): Boolean = number in load().first.received
    internal fun signedIn(number: Int): Boolean = recipe(number) != null && transport.signedIn(id(number))
    /** Null for one that is not here, cannot be read, or came with a file and was not taught yet. */
    internal fun runner(number: Int): RecipeRunner? = recipe(number)?.let { runner(id(number), it, "service $number") }
    internal fun now(): Long = clock()

    /** [names] ready to hide in a line, made again when a service changes. */
    @Volatile private var hiding: Pair<Any, DiyNames>? = null
    internal fun hiding(): DiyNames { val now = load(); return hiding?.takeIf { it.first === now }?.second ?: DiyNames(names()).also { hiding = now to it } }

    /** The names and hosts no report says, those taken away too. */
    internal fun names(): List<DiyNames.Named> = entries().map { DiyNames.Named(it.saved.number, it.name, it.hosts) } + load().first.gone.map { DiyNames.Named(it.number, it.name, it.hosts) }

    private fun runner(service: String, r: Recipe, called: String) = RecipeRunner(service, r, transport, pace(service), { log("$called: $it") }, dns)

    private fun pace(service: String): RecipePace = paces.getOrPut(service) { RecipePace(service, state, clock, pause) }

    // ------------------------------------------------------------------ the file

    private fun entries(): List<Entry> = load().second
    private fun entry(number: Int): Entry? = entries().firstOrNull { it.saved.number == number }

    private fun nameOf(s: Made): String? = ((s.recipe as? JsonObject)?.get("name") as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(RecipeFormat::isName)
    private fun startOf(s: Made): String? = (((s.recipe as? JsonObject)?.get("site") as? JsonObject)?.get("start") as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(RecipeFormat::isStart)

    /** The recipe is read again as if it came from anywhere: a file edited by hand gets no more than any other. Of one that is [received] nothing else is read. */
    private fun entry(s: Made, received: Boolean): Entry {
        var newer = false
        val r = if (received) null else try { RecipeFormat.read(s.recipe.toString()) } catch (e: RecipeFormat.Refused) { newer = e.reason == RecipeFormat.Reason.NEWER; null }
        val name = r?.name ?: nameOf(s) ?: id(s.number)
        val start = r?.site?.start ?: startOf(s)
        return Entry(r?.let { Made(s.number, StrictJson.parse(RecipeFormat.write(it))) } ?: s, name, r?.site?.hosts ?: listOfNotNull(start?.toHttpUrlOrNull()?.host), r, newer, start)
    }

    private fun load(): Pair<Kept, List<Entry>> = synchronized(lock) {
        val at = file.lastModified(); val size = file.length()
        kept?.takeIf { it.first == at && it.second == size }?.let { return it.third }
        val k = read() ?: Kept()
        val sound = k.services.filter { it.number in 1..MAX_NUMBER }.distinctBy { it.number }
        val last = maxOf(k.last.coerceIn(0, MAX_NUMBER), sound.maxOfOrNull { it.number } ?: 0, k.gone.maxOfOrNull { it.number } ?: 0)
        val out = k.copy(services = sound, last = last) to sound.map { entry(it, it.number in k.received) }
        kept = Triple(at, size, out)
        out
    }

    /** Null when the file is there and cannot be read. */
    private fun read(): Kept? = if (!file.isFile) Kept() else runCatching { json.decodeFromString(Kept.serializer(), file.readText()) }.getOrNull()

    private fun save(next: Kept) {
        // One that cannot be read (cut short, edited by hand) is set aside before it is written over.
        if (read() == null) runCatching { file.copyTo(File(file.parentFile, "recipes.json.damaged"), overwrite = true) }
        val before = load().second
        val went = before.filter { e -> next.services.none { it.number == e.saved.number && it.recipe == e.saved.recipe } }.map { Gone(it.saved.number, it.name, it.hosts) }
        val received = next.received.filter { n -> next.services.any { it.number == n } }.toSet()
        AtomicFiles.write(file, json.encodeToString(Kept.serializer(), next.copy(received = received, gone = (next.gone + went).distinct().takeLast(MAX_GONE))))
        kept = null
    }

    companion object {
        /** What a service's id starts with. A dot: a colon separates the parts of saved matches. */
        const val PREFIX = "custom."
        /** The sign-in of a recipe being made, before it has a number. */
        const val TRIAL = "custom.new"
        /** More than anybody has; each is a site somebody showed Trackhop by hand. */
        const val MAX = 20
        private const val MAX_NUMBER = 9_999
        private const val MAX_GONE = 50
        private const val ANSWERED = "answered "
        private const val FROM_FILE = "from a file "
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
        private val ID = Regex("custom\\.([1-9][0-9]{0,3})")

        fun id(number: Int): String = PREFIX + number
        fun numberOf(id: String): Int? = ID.matchEntire(id)?.groupValues?.get(1)?.toInt()
        /** Whether [id] is a do-it-yourself service's, here or not. */
        fun isDiy(id: String): Boolean = numberOf(id) != null

        /** The services of [env], with the platform's [transport]. */
        fun of(env: Env, transport: RecipeTransport): DiyServices =
            DiyServices(File(env.dataDir, "diy"), transport, env.keyValues("diy_state"), log = { env.log("diy", it) })

        /** The name of the text that says [kind] to the user. */
        fun said(kind: RecipeException.Kind): String = when (kind) {
            RecipeException.Kind.SIGN_IN -> "diy_sign_in"
            RecipeException.Kind.CHECK -> "diy_check"
            RecipeException.Kind.CHANGED -> "diy_changed"
            RecipeException.Kind.TOO_LONG -> "diy_too_long"
            RecipeException.Kind.LIMIT -> "diy_limit"
            RecipeException.Kind.PAUSED, RecipeException.Kind.REFUSED -> "diy_paused"
            RecipeException.Kind.ADDRESS -> "diy_address"
            RecipeException.Kind.GONE -> "diy_gone"
        }
    }
}
