package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * A playlist by rules as a file, to open on another phone or server: the rules, and of each list its
 * service, its id there and its name. Never which account it was read with, nor a name an account goes
 * by. The fields are those of the API (GET /api/v1/rules).
 *
 * The file may come from anybody: its size and the length of everything in it have a limit, a field not
 * known here is passed over, a value that cannot be is refused in plain words. What [read] gives is kept
 * nowhere: a list that is not on this phone or server stays "to choose" ([toChoose]) and
 * [RuleList.problem] says so until the user has picked one, or taken it out.
 */
object RulesFile {
    const val MIME = "application/json"
    /** Room for thousands of names, and little enough for the form to be kept while the app is closed. */
    const val MAX_BYTES = 64 * 1024
    private const val KIND = "rules"
    /** Raised only when a Trackhop that reads this one would get the rules wrong. */
    private const val VERSION = 1
    private const val MAX_ID = 500
    private const val MAX_TEXT = 300
    private const val MAX_WORDS = 1000
    private const val MAX_YEAR = 9999
    private const val MAX_DAYS = 9999
    private const val MAX_SONGS = 99_999

    /** In place of the provider's id: a list that is not here, of the service named after it. */
    private const val TO_CHOOSE = "choose:"

    /** The service of a list still to choose; null for one that is chosen. */
    fun toChoose(i: RuleInput): String? = if (i.provider.startsWith(TO_CHOOSE)) i.provider.removePrefix(TO_CHOOSE) else null

    /** Of [services], the first that is the one [i], still to choose, comes from. */
    fun serviceFor(i: RuleInput, services: List<MusicProvider>): MusicProvider? = toChoose(i)?.let { s -> services.firstOrNull { FileStore.service(it.id) == s } }

    fun fileName(l: RuleList): String = CsvCodec.safeName(l.name.ifBlank { "Trackhop" }) + ".rules.json"

    // ------------------------------------------------------------------ writing

    /** [list] as a file; throws what is wrong with it in plain words. */
    fun write(ctx: Env, list: RuleList): String {
        val l = list.clean()
        l.problem()?.let { throw ProviderException(ctx.text(it)) }
        fun inputs(all: List<RuleInput>) = JsonArray(all.map { i ->
            val account = Providers.byId(i.provider)?.accountName(ctx)
            buildJsonObject {
                put("service", FileStore.service(i.provider))
                // "Liked songs" of a second account is not the first one's; an address may hold a key, an id the user's name.
                val another = '@' in i.provider && ownEntry(i.playlistId)
                if (!another && i.playlistId.length <= MAX_ID && i.playlistId.none { it.isISOControl() } && "://" !in i.playlistId && without(i.playlistId, account) == i.playlistId) put("playlist", i.playlistId)
                put("name", plain(without(i.name, account)).take(MAX_TEXT))
            }
        })
        fun words(all: List<String>) = JsonArray(all.map { JsonPrimitive(plain(it)) })
        val text = Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("trackhop", KIND); put("version", VERSION); put("name", plain(l.name))
            put("from", inputs(l.from)); put("in", if (l.inAll) "all" else "any"); put("minus", inputs(l.minus))
            put("artists", words(l.artists)); put("notArtists", words(l.notArtists)); put("genres", words(l.genres))
            put("yearFrom", l.yearFrom); put("yearTo", l.yearTo); put("addedDays", l.addedDays)
            put("explicit", l.explicit?.let { JsonPrimitive(it) } ?: JsonNull)
            // Only when it is asked: a file without it opens where the rule is not known.
            l.christmas?.let { put("christmas", it) }
            put("unjudged", if (l.keepUnjudged) "keep" else "leave"); put("limit", l.limit); put("order", l.order.name.lowercase())
        })
        // Never a file that the other side would refuse.
        parse(ctx, text.toByteArray())
        return text
    }

    private fun ownEntry(id: String) = id.startsWith("__")

    /** [text] without the name of the [account]: "Daily mix of someone" says who the user is. */
    private fun without(text: String, account: String?): String {
        val names = listOfNotNull(account, account?.substringBefore('@')).map { it.trim() }.filter { it.length > 2 }.distinct()
        return names.fold(text) { t, n -> t.replace(Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(n) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE), "…") }
    }

    // ------------------------------------------------------------------ reading

    /**
     * The rules in [bytes], new ones kept nowhere yet. A list is taken for one of the user's when one of
     * [services], those the user can read here, lists it; else it is to choose. Throws why the file cannot be used.
     */
    suspend fun read(ctx: Env, bytes: ByteArray, services: List<MusicProvider>): RuleList {
        val file = parse(ctx, bytes)
        val listed = HashMap<String, List<Playlist>>()
        suspend fun lists(p: MusicProvider): List<Playlist> = listed[p.id] ?: try {
            p.libraryEntries(ctx, asTarget = false) + p.playlists(ctx)
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            ctx.log(p.id, "lists not read for a file of rules: ${e.message?.take(160) ?: e.javaClass.simpleName}")
            emptyList()
        }.also { listed[p.id] = it }
        suspend fun here(i: RuleInput): RuleInput {
            val service = toChoose(i) ?: return i
            if (i.playlistId.startsWith(NO_ID)) return i
            val own = ownEntry(i.playlistId)
            // Where every server counts its own way, one number is another playlist on another server: the name must agree too.
            val named = !own && (Wanted.isServer(service) || DiyServices.isDiy(service))
            val found = services.filter { FileStore.service(it.id) == service }.mapNotNull { p ->
                lists(p).firstOrNull { it.id == i.playlistId && (!named || it.name == i.name) }?.let { RuleInput(p.id, it.id, it.name) }
            }
            // The liked songs of which account? Only the user knows.
            return if (own && found.size > 1) i else found.firstOrNull() ?: i
        }
        return file.copy(from = file.from.map { here(it) }, minus = file.minus.map { here(it) })
    }

    /** Then its place in the file: a list whose id the file does not give. */
    private const val NO_ID = "?"

    /** What the file says, every list still to choose. */
    private fun parse(ctx: Env, bytes: ByteArray): RuleList {
        fun refuse(text: String, vararg of: Any): Nothing = throw ProviderException(ctx.text(text, *of))
        if (bytes.size > MAX_BYTES) refuse("rules_file_big")
        val o = try { Json.parseToJsonElement(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")) as? JsonObject } catch (_: Exception) { null } catch (_: StackOverflowError) { null }
        if (o == null || (o["trackhop"] as? JsonPrimitive)?.contentOrNull != KIND) refuse("rules_file_not")
        fun wrong(field: String): Nothing = refuse("rules_file_wrong", field)
        /** The field, null when it is not there or says nothing. */
        fun JsonObject.at(key: String): JsonElement? = this[key]?.takeIf { it !is JsonNull }
        fun JsonObject.words(key: String, max: Int): String? = at(key)?.let { v ->
            (v as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.length <= max } ?: wrong(key)
        }
        fun number(key: String, max: Int): Int = o.at(key)?.let { v -> (v as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.takeIf { it in 0..max } ?: wrong(key) } ?: 0
        fun <T> one(key: String, none: T, choices: Map<String, T>): T = o.at(key)?.let { choices[(it as? JsonPrimitive)?.contentOrNull] ?: wrong(key) } ?: none
        fun list(key: String): JsonArray = o.at(key)?.let { it as? JsonArray ?: wrong(key) } ?: JsonArray(emptyList())
        fun names(key: String): List<String> = list(key).also { if (it.size > MAX_WORDS) wrong(key) }.map { v ->
            (v as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.length <= MAX_TEXT }?.let(::plain) ?: wrong(key)
        }
        val version = (o.at("version") as? JsonPrimitive)?.intOrNull ?: wrong("version")
        if (version > VERSION) refuse("rules_file_newer")
        if (version < 1) wrong("version")
        fun inputs(key: String): List<RuleInput> = list(key).also { if (it.size > RuleList.MAX_LISTS) refuse("rules_error_too_many") }.mapIndexed { n, v ->
            val i = v as? JsonObject ?: wrong(key)
            val service = i.words("service", 60)?.takeIf { SERVICE.matches(it) } ?: wrong("service")
            val name = plain(i.words("name", MAX_TEXT).orEmpty()).trim()
            val id = i.words("playlist", MAX_ID)?.takeIf { it.isNotBlank() }
            if (id != null && id.any { it.isISOControl() }) wrong("playlist")
            RuleInput(TO_CHOOSE + service, id ?: "$NO_ID$key$n", name.ifEmpty { "?" })
        }
        val l = RuleList(
            id = UUID.randomUUID().toString(), name = plain(o.words("name", RuleList.MAX_NAME).orEmpty()),
            from = inputs("from"), minus = inputs("minus"), inAll = one("in", false, mapOf("any" to false, "all" to true)),
            artists = names("artists"), notArtists = names("notArtists"), genres = names("genres"),
            yearFrom = number("yearFrom", MAX_YEAR), yearTo = number("yearTo", MAX_YEAR), addedDays = number("addedDays", MAX_DAYS),
            explicit = o.at("explicit")?.let { v -> (v as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: wrong("explicit") },
            christmas = o.at("christmas")?.let { v -> (v as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: wrong("christmas") },
            keepUnjudged = one("unjudged", false, mapOf("leave" to false, "keep" to true)),
            limit = number("limit", MAX_SONGS), order = one("order", RuleList.Order.LISTED, RuleList.Order.entries.associateBy { it.name.lowercase() }),
        ).clean()
        // What no choice of the user's could mend; the name can still be typed.
        l.copy(name = "x").problem()?.takeIf { it != "rules_error_choose" }?.let { refuse(it) }
        return l
    }

    private val SERVICE = Regex("[A-Za-z0-9._-]+")

    /** Without what is not seen: line ends, and the characters that turn the text around them the other way. */
    private fun plain(s: String): String = s.map { if (it.isISOControl()) ' ' else it }.filter { it !in TURNING }.joinToString("")
    private val TURNING = setOf('\u202A', '\u202B', '\u202C', '\u202D', '\u202E', '\u2066', '\u2067', '\u2068', '\u2069')
}
