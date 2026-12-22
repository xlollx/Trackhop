package com.xlollx.songport.sync

import com.xlollx.songport.model.ProviderException
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.json
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.platform.Env
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement

/**
 * "My records" (Discover): the user's own Discogs collection and wantlist, from the official API
 * with their personal token ([Records.token], the one Records & merch already uses; 60 calls a
 * minute, [Records.tokenPace]):
 * - `GET /oauth/identity` says whose token it is;
 * - `GET /users/{name}/collection/folders/0/releases` the records, `…/collection/value` Discogs' own
 *   estimate of what they are worth (minimum, median, maximum, in the account's currency);
 * - `GET /users/{name}/wants` the wantlist, `GET /marketplace/stats/{release}` what is for sale of
 *   each and from which price ([Records.parseStats]);
 * - `GET /releases/{id}` a record's songs, for "My records as a playlist";
 * - `GET /database/search` to find a record to add; `PUT /users/{u}/wants/{release}` and
 *   `POST /users/{u}/collection/folders/1/releases/{release}` add it, `DELETE /users/{u}/wants/{release}`
 *   and `DELETE /users/{u}/collection/folders/{folder}/releases/{release}/instances/{instance}`
 *   take it off (only the very copies the user picked, after a confirmation the page asks for).
 *
 * Discogs' API terms: the data is shown with [Records.ATTRIBUTION] linking to Discogs, nothing shown
 * is more than six hours older than on Discogs ([Records.DISCOGS_TTL_MS]), and it is not passed on:
 * what is read stays on this device (the kept answers) and goes nowhere. Nothing is bought or paid
 * here: a record's page on Discogs opens in the browser.
 */
object Discogs {
    /** The records of a collection or wantlist read at most: 100 a page. */
    const val MAX_PAGES = 30
    /** A record's songs change seldom: asked once a month. */
    const val TRACKS_TTL_MS = 30L * 24 * 3_600_000
    /** The wanted records whose market is asked when the wantlist is shown (those with an alert first). */
    const val MARKET_SHOWN = 25
    /** The alerts looked at in one background run. */
    const val MAX_ALERTS = 50
    /** The look for the alerts runs once a day, whatever wakes it. */
    const val CHECK_EVERY_MS = 20L * 3_600_000

    private const val KV = "discogs"
    private const val TRACKS = "discogs_tracks"

    /**
     * One record (a release): [url] its page on Discogs, [sellUrl] its copies for sale. [instance] and
     * [folder] say which copy of a collection it is (0 for a wantlist's or search's record): a copy is
     * taken off by them, never by the release alone, which would be every copy there is.
     */
    @Serializable
    data class Item(
        val id: Long, val title: String, val artist: String, val year: Int? = null, val thumb: String = "", val formats: List<String> = emptyList(),
        val instance: Long = 0, val folder: Long = 0,
    ) {
        val url: String get() = "https://www.discogs.com/release/$id"
        val sellUrl: String get() = "https://www.discogs.com/sell/release/$id"
    }

    /** Discogs' estimate of a collection, as it writes it ("€1,240.00"). */
    @Serializable
    data class Value(val minimum: String, val median: String, val maximum: String)

    @Serializable
    data class Collection(val user: String, val items: List<Item>, val value: Value? = null, val at: Long = 0)

    /** What the marketplace has of a record: [lowest] null when none is for sale. */
    @Serializable
    data class Market(val forSale: Int, val lowest: Double? = null, val currency: String? = null, val at: Long = 0)

    /** [markets] by release id, for the records asked so far. */
    @Serializable
    data class Wantlist(val user: String, val items: List<Item>, val markets: Map<String, Market> = emptyMap(), val at: Long = 0)

    class NoToken : Exception("Discogs: no token")

    private fun now() = Records.now()

    private suspend fun get(env: Env, path: String): String {
        val token = Records.token(env) ?: throw NoToken()
        val r = try { Records.discogsGet(token, path) } catch (e: Records.SlowDown) { throw ProviderException(env.text("records_slowed")) }
            catch (e: Records.TokenRefused) { throw ProviderException(env.text("records_token_refused"), code = 401) }
        return r?.body ?: throw ProviderException(env.text("records_discogs_down"))
    }

    /** Whose token it is: asked once per token. */
    suspend fun user(env: Env): String {
        val token = Records.token(env) ?: throw NoToken()
        val kv = env.keyValues(KV)
        kv["user"]?.split('|', limit = 2)?.takeIf { it.size == 2 && it[0] == token.hashCode().toString() && it[1].isNotBlank() }?.let { return it[1] }
        val name = parseJson(get(env, "oauth/identity"))["username"].str ?: throw ProviderException(env.text("records_discogs_down"))
        kv["user"] = "${token.hashCode()}|$name"
        return name
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    // ---------------------------------------------------------------- reading the answers

    /** A record of a collection or wantlist page ("basic_information"); null without an id or a title. */
    fun parseItem(e: JsonElement?): Item? {
        val b = e["basic_information"]
        val id = b["id"].long ?: e["id"].long ?: return null
        val title = b["title"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val thumb = webUrl(b["thumb"].str).takeUnless { it.endsWith("spacer.gif") }.orEmpty()
        return Item(
            id, title, b["artists"].arr.mapNotNull { it["name"].str }.joinToString(", ") { Records.creditName(it) },
            b["year"].int?.takeIf { it > 1800 }, thumb, b["formats"].arr.mapNotNull { it["name"].str }.distinct(),
            e["instance_id"].long ?: 0, e["folder_id"].long ?: 0,
        )
    }

    /** The records of a database search ("Artist - Title" as Discogs writes it, the year as a string); releases only. */
    fun parseSearch(body: String): List<Item> = parseJson(body)["results"].arr.mapNotNull { r ->
        if (r["type"].str?.let { it != "release" } == true) return@mapNotNull null
        val id = r["id"].long ?: return@mapNotNull null
        val full = r["title"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val artist = if (" - " in full) Records.creditName(full.substringBefore(" - ")) else ""
        Item(
            id, if (" - " in full) full.substringAfter(" - ").trim() else full, artist, r["year"].str?.toIntOrNull()?.takeIf { it > 1800 },
            webUrl(r["thumb"].str).takeUnless { it.endsWith("spacer.gif") }.orEmpty(), r["format"].arr.mapNotNull { it.str }.take(1),
        )
    }

    /** A page's records under [key] ("releases", "wants") and how many pages there are. */
    fun parsePage(body: String, key: String): Pair<List<Item>, Int> {
        val j = parseJson(body)
        return j[key].arr.mapNotNull { parseItem(it) } to (j["pagination"]["pages"].int ?: 1)
    }

    fun parseValue(body: String): Value? {
        val j = parseJson(body)
        return Value(j["minimum"].str ?: return null, j["median"].str.orEmpty(), j["maximum"].str ?: return null)
    }

    /**
     * A release's songs as tracks: its "track" lines (no headings, no index tracks), each under its
     * own artists when it names some (a compilation), else the release's; the album is the release.
     */
    fun parseTracks(body: String): List<Track> {
        val j = parseJson(body)
        val album = j["title"].str.orEmpty()
        val artists = j["artists"].arr.mapNotNull { it["name"].str }.map { Records.creditName(it) }
        return j["tracklist"].arr.mapNotNull { t ->
            if (t["type_"].str?.let { it != "track" } == true) return@mapNotNull null
            val title = t["title"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val own = t["artists"].arr.mapNotNull { it["name"].str }.map { Records.creditName(it) }
            CsvCodec.withStableId(Track(id = "", title = title, artists = own.ifEmpty { artists }.filter { it.isNotBlank() && !it.equals("Various", ignoreCase = true) }, album = album))
        }
    }

    // ---------------------------------------------------------------- collection and wantlist

    private suspend fun pages(env: Env, path: String, key: String, progress: (Int, Int) -> Unit): List<Item> {
        val all = ArrayList<Item>()
        var page = 1
        var pages = 1
        while (page <= pages) {
            progress(page - 1, pages)
            val (items, total) = parsePage(get(env, "$path?page=$page&per_page=100"), key)
            all += items
            pages = total.coerceIn(1, MAX_PAGES)
            page++
        }
        // Two copies of a record are two items (each its own instance), a wanted one is once.
        return all.distinctBy { it.id to it.instance }
    }

    private fun <T> kept(env: Env, k: String, s: kotlinx.serialization.KSerializer<T>): T? =
        env.keyValues(KV)[k]?.takeIf { it.isNotEmpty() }?.let { runCatching { json.decodeFromString(s, it) }.getOrNull() }

    /** The collection last read, whatever its age (for a page opened again, before it is read anew). */
    fun keptCollection(env: Env): Collection? = kept(env, "collection", Collection.serializer())
    fun keptWantlist(env: Env): Wantlist? = kept(env, "wantlist", Wantlist.serializer())

    fun keep(env: Env, c: Collection) { env.keyValues(KV)["collection"] = json.encodeToString(Collection.serializer(), c) }
    fun keep(env: Env, w: Wantlist) { env.keyValues(KV)["wantlist"] = json.encodeToString(Wantlist.serializer(), w) }

    /**
     * The collection, as added (the latest first), and its value: the one kept while within Discogs' six
     * hours, unless [refresh]. An empty one kept is read again (one call): a record just added on Discogs shows.
     */
    suspend fun collection(env: Env, refresh: Boolean = false, progress: (Int, Int) -> Unit = { _, _ -> }): Collection {
        val user = user(env)
        // One kept before the copies were told apart (instance 0) is read anew: nothing could be taken off by it.
        keptCollection(env)?.takeIf { !refresh && it.user == user && it.items.isNotEmpty() && it.items.all { i -> i.instance > 0 } && now() - it.at < Records.DISCOGS_TTL_MS }?.let { return it }
        val items = pages(env, "users/${enc(user)}/collection/folders/0/releases", "releases", progress)
        // The value is the owner's to see; a failure leaves the records without it.
        val value = try { parseValue(get(env, "users/${enc(user)}/collection/value")) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        return Collection(user, items.asReversed(), value, now()).also { keep(env, it) }
    }

    /**
     * The wantlist with the market of its first [MARKET_SHOWN] records (those in [first], the ones
     * with an alert, before the others), in [currency]: kept while within Discogs' six hours, unless [refresh].
     */
    suspend fun wantlist(env: Env, currency: String, first: Set<String> = emptySet(), refresh: Boolean = false, progress: (Int, Int) -> Unit = { _, _ -> }): Wantlist {
        val user = user(env)
        // The records bought while Discogs asked to slow down come off first, before the list is read.
        finishPending(env)
        keptWantlist(env)?.takeIf { !refresh && it.user == user && it.items.isNotEmpty() && now() - it.at < Records.DISCOGS_TTL_MS }?.let { return it }
        // Those still waiting are bought: never shown as wanted.
        val waiting = pendingRemovals(env)
        val items = pages(env, "users/${enc(user)}/wants", "wants") { _, _ -> }.filter { it.id !in waiting }
        val ask = (items.filter { it.id.toString() in first } + items).distinctBy { it.id }.take(MARKET_SHOWN)
        val markets = HashMap<String, Market>()
        ask.forEachIndexed { i, item ->
            progress(i, ask.size)
            market(env, item.id, currency)?.let { markets[item.id.toString()] = it }
        }
        return Wantlist(user, items, markets, now()).also { keep(env, it) }
    }

    /** What is for sale of a release and from which price; null when Discogs did not say. */
    suspend fun market(env: Env, releaseId: Long, currency: String): Market? {
        val body = try { get(env, "marketplace/stats/$releaseId?curr_abbr=$currency") } catch (e: ProviderException) { if (e.code == 401) throw e else return null }
        val (n, price, cur) = Records.parseStats(body) ?: return Market(0, null, null, now())
        return Market(n, price, cur, now())
    }

    // ---------------------------------------------------------------- search, add and take off

    /** The most records a search shows. */
    const val SEARCH_SHOWN = 25
    /** The folder a record is added to: "Uncategorized". */
    const val ADD_FOLDER = 1L

    /** A release (`GET /releases/{id}`) as one record: what a record added by its number is shown as. Null without a title. */
    fun parseRelease(body: String): Item? {
        val j = parseJson(body)
        val id = j["id"].long ?: return null
        val title = j["title"].str?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return Item(
            id, title, j["artists"].arr.mapNotNull { it["name"].str }.joinToString(", ") { Records.creditName(it) },
            j["year"].int?.takeIf { it > 1800 }, webUrl(j["thumb"].str).takeUnless { it.endsWith("spacer.gif") }.orEmpty(),
            j["formats"].arr.mapNotNull { it["name"].str }.distinct(),
        )
    }

    /** The record with this release number, or a failure when Discogs has none (a wrong number is not added blind). */
    suspend fun release(env: Env, id: Long): Item =
        parseRelease(get(env, "releases/$id")) ?: throw ProviderException(env.text("records_discogs_down"))

    /** A search text that is a barcode: 8 to 14 digits, spaces and dashes aside. */
    fun barcodeOf(text: String): String? = text.filter { !it.isWhitespace() && it != '-' }.takeIf { it.length in 8..14 && it.all(Char::isDigit) }

    /** The records on Discogs for an artist and title, or a barcode. Empty for a blank text. */
    suspend fun search(env: Env, text: String): List<Item> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        val what = barcodeOf(t)?.let { "barcode=$it" } ?: "q=${enc(t)}"
        return parseSearch(get(env, "database/search?$what&type=release&per_page=$SEARCH_SHOWN")).distinctBy { it.id }
    }

    /** A write to Discogs, whatever it answers (the caller reads the code); fails only when Discogs did not answer. */
    private suspend fun write(env: Env, method: String, path: String): com.xlollx.songport.net.HttpResponse {
        val token = Records.token(env) ?: throw NoToken()
        val r = try { Records.discogsSend(method, token, path) } catch (e: Records.SlowDown) { throw ProviderException(env.text("records_slowed"), e, code = 429) }
            catch (e: Records.TokenRefused) { throw ProviderException(env.text("records_token_refused"), code = 401) }
        return r ?: throw ProviderException(env.text("records_discogs_down"))
    }

    private fun refused(env: Env, item: Item, code: Int) = ProviderException(env.text("myrecords_write_failed", item.title, code), code = code)

    /** Puts [item] in the kept wantlist (first) or takes [gone] off it; nothing when none is kept (it would pass for the whole). */
    private fun keepWants(env: Env, add: Item? = null, gone: Set<Long> = emptySet()) {
        val w = keptWantlist(env) ?: return
        keep(env, w.copy(items = (listOfNotNull(add) + w.items).filter { it.id !in gone || it === add }.distinctBy { it.id }))
    }

    private fun keepCollection(env: Env, add: Item? = null, gone: Set<Pair<Long, Long>> = emptySet()) {
        val c = keptCollection(env) ?: return
        keep(env, c.copy(items = listOfNotNull(add) + c.items.filter { (it.id to it.instance) !in gone }))
    }

    /** `PUT /users/{u}/wants/{id}`: wanted (Discogs answers the same when it already was). */
    suspend fun addToWantlist(env: Env, item: Item) {
        val r = write(env, "PUT", "users/${enc(user(env))}/wants/${item.id}")
        if (r.code != 200 && r.code != 201) throw refused(env, item, r.code)
        // Wanted again: a removal left for later (a record bought, see [bought]) must not take it off.
        dropPending(env, setOf(item.id))
        keepWants(env, add = item.copy(instance = 0, folder = 0))
    }

    /** `POST /users/{u}/collection/folders/1/releases/{id}`: one more copy in Uncategorized, which Discogs numbers (the instance). */
    suspend fun addToCollection(env: Env, item: Item): Item {
        val r = write(env, "POST", "users/${enc(user(env))}/collection/folders/$ADD_FOLDER/releases/${item.id}")
        if (r.code != 201 && r.code != 200) throw refused(env, item, r.code)
        val instance = runCatching { parseJson(r.body)["instance_id"].long }.getOrNull() ?: 0
        return item.copy(instance = instance, folder = ADD_FOLDER).also { keepCollection(env, add = it.takeIf { i -> i.instance > 0 }) }
    }

    /**
     * Takes off the wantlist exactly the [picked] records (`DELETE /users/{u}/wants/{id}`, one call
     * each): the ones taken off are returned and gone from the kept wantlist, even when a later one
     * fails (then the failure is thrown). One Discogs says is not there is already as wanted.
     */
    suspend fun removeFromWantlist(env: Env, picked: List<Item>): List<Item> {
        val user = user(env)
        val removed = ArrayList<Item>()
        try {
            for (item in picked.distinctBy { it.id }) {
                val r = write(env, "DELETE", "users/${enc(user)}/wants/${item.id}")
                if (r.code != 204 && r.code != 404) throw refused(env, item, r.code)
                removed += item
            }
        } finally {
            if (removed.isNotEmpty()) {
                dropPending(env, removed.map { it.id }.toSet())
                keepWants(env, gone = removed.map { it.id }.toSet())
            }
        }
        return removed
    }

    /**
     * Takes off the collection exactly the [picked] copies, each by its own folder, release and instance
     * (`DELETE /users/{u}/collection/folders/{folder}/releases/{id}/instances/{instance}`), never by the
     * release alone: another copy of the same record stays. A copy whose instance is not known (kept
     * before they were) is not touched. A refusal, even a 404 (moved to another folder meanwhile), stops
     * the run: what was taken off is returned and gone from the kept collection, the failure thrown.
     */
    suspend fun removeFromCollection(env: Env, picked: List<Item>): List<Item> {
        val user = user(env)
        val removed = ArrayList<Item>()
        try {
            for (item in picked.filter { it.instance > 0 }.distinctBy { it.instance }) {
                val folder = item.folder.takeIf { it > 0 } ?: ADD_FOLDER
                val r = write(env, "DELETE", "users/${enc(user)}/collection/folders/$folder/releases/${item.id}/instances/${item.instance}")
                if (r.code != 204) throw refused(env, item, r.code)
                removed += item
            }
        } finally { if (removed.isNotEmpty()) keepCollection(env, gone = removed.map { it.id to it.instance }.toSet()) }
        return removed
    }

    /**
     * What [bought] did: [item] the copy now in the collection; [wantlistPending] when Discogs asked to
     * slow down before it came off the wantlist (it is left for later, [finishPending], after [retryAfterMs]).
     */
    data class Bought(val item: Item, val wantlistPending: Boolean = false, val retryAfterMs: Long = 0)

    /**
     * Bought: into the collection first, off the wantlist after (a failure in between leaves it wanted
     * and owned, never lost). Discogs refusing the second call for its 60 calls a minute (06/12: reading
     * the wantlist with its prices had spent them) is no failure: the record is in the collection, its
     * removal from the wantlist waits for Discogs' window ([pendingRemovals]) and is done by the next
     * open of the wantlist ([finishPending]) or sooner by the app; meanwhile it is shown off the wantlist.
     */
    suspend fun bought(env: Env, item: Item): Bought {
        val copy = addToCollection(env, item)
        return try {
            removeFromWantlist(env, listOf(item))
            Bought(copy)
        } catch (e: ProviderException) {
            val slow = e.cause as? Records.SlowDown ?: throw e
            val wait = (slow.retryAfterSec ?: SLOW_DOWN_SEC) * 1000L
            queueRemoval(env, item.id, now() + wait)
            keepWants(env, gone = setOf(item.id))
            env.log("discogs", "bought: in the collection; Discogs asked to slow down (429), off the wantlist in ${wait / 1000} s")
            Bought(copy, wantlistPending = true, retryAfterMs = wait)
        }
    }

    // ---------------------------------------------------------------- removals left for later

    /** Discogs' window when its 429 names none: its limit is per minute. */
    const val SLOW_DOWN_SEC = 60

    private val pendingMap = MapSerializer(String.serializer(), Long.serializer())

    /** The wanted records to take off ([bought] while Discogs asked to slow down), each with the time it may be asked from. */
    private fun pending(env: Env): Map<String, Long> =
        env.keyValues(KV)["wants_pending"]?.takeIf { it.isNotEmpty() }?.let { runCatching { json.decodeFromString(pendingMap, it) }.getOrNull() }.orEmpty()

    private fun savePending(env: Env, m: Map<String, Long>) {
        env.keyValues(KV)["wants_pending"] = if (m.isEmpty()) "" else json.encodeToString(pendingMap, m)
    }

    private fun queueRemoval(env: Env, id: Long, notBefore: Long) = savePending(env, pending(env) + (id.toString() to notBefore))

    private fun dropPending(env: Env, ids: Set<Long>) {
        val p = pending(env)
        if (ids.any { it.toString() in p }) savePending(env, p - ids.map { it.toString() }.toSet())
    }

    /** The release ids still to take off the wantlist. */
    fun pendingRemovals(env: Env): Set<Long> = pending(env).keys.mapNotNullTo(LinkedHashSet()) { it.toLongOrNull() }

    /**
     * Takes off the wantlist the records left for later whose wait is over (one call each): done on a
     * 204 or a 404 (not there any more); Discogs slowing down again puts the rest off once more; any
     * other refusal drops the removal (the record shows as wanted again, said in the log). Returns how
     * many came off. Never throws but for a token Discogs refuses; nothing asked when nothing waits.
     */
    suspend fun finishPending(env: Env): Int {
        val due = pending(env).filterValues { it <= now() }.keys.mapNotNull { it.toLongOrNull() }
        if (due.isEmpty() || Records.token(env) == null) return 0
        val user = user(env)
        var done = 0
        for (id in due) {
            val r = try { write(env, "DELETE", "users/${enc(user)}/wants/$id") } catch (e: ProviderException) {
                val slow = e.cause as? Records.SlowDown
                if (slow != null) {
                    savePending(env, pending(env).mapValues { (k, at) -> if (k.toLongOrNull() in due) now() + (slow.retryAfterSec ?: SLOW_DOWN_SEC) * 1000L else at })
                    return done
                }
                if (e.code == 401) throw e
                return done // Discogs did not answer: the next open tries again.
            }
            dropPending(env, setOf(id))
            if (r.code == 204 || r.code == 404) {
                done++
                keepWants(env, gone = setOf(id))
            } else env.log("discogs", "wantlist: a record bought was not taken off (HTTP ${r.code}): it shows as wanted again")
        }
        if (done > 0) env.log("discogs", "wantlist: $done record(s) bought taken off, as Discogs allowed")
        return done
    }

    // ---------------------------------------------------------------- as a playlist

    private val trackList = ListSerializer(Track.serializer())

    /**
     * The songs of the collection's records, record after record as added (the latest first), each
     * record's songs asked once a month. A record Discogs does not answer for is asked at the next
     * run; when none answers the run fails, so a sync never empties its playlist for it.
     */
    suspend fun collectionTracks(env: Env, progress: (Int, Int) -> Unit = { _, _ -> }): List<Track> {
        val items = collection(env).items
        val kv = env.keyValues(TRACKS)
        val out = ArrayList<Track>()
        var answered = 0
        items.forEachIndexed { i, item ->
            progress(i, items.size)
            val saved = kv[item.id.toString()]?.let { s ->
                val at = s.substringBefore('|').toLongOrNull() ?: 0
                if (now() - at < TRACKS_TTL_MS) runCatching { json.decodeFromString(trackList, s.substringAfter('|')) }.getOrNull() else null
            }
            val tracks = saved ?: try {
                parseTracks(get(env, "releases/${item.id}")).also {
                    if (kv.size >= 5_000) kv.clear()
                    kv[item.id.toString()] = "${now()}|" + json.encodeToString(trackList, it)
                }
            } catch (e: CancellationException) { throw e } catch (e: NoToken) { throw e } catch (_: Exception) { null }
            if (tracks != null) { answered++; out += tracks }
        }
        if (items.isNotEmpty() && answered == 0) throw ProviderException(env.text("records_discogs_down"))
        return out.distinctBy { it.id }
    }

    // ---------------------------------------------------------------- wantlist alerts

    /** What to be told about a wanted record: a [newCopy] for sale, a price [below] an amount (in the app's currency for the user). */
    @Serializable
    data class WantAlert(val newCopy: Boolean = false, val below: Double? = null) {
        val any: Boolean get() = newCopy || below != null
    }

    /** What the last look saw of a wanted record, and the price last told as "below". */
    @Serializable
    data class Seen(val forSale: Int, val lowest: Double? = null, val told: Double? = null)

    enum class Kind { NEW_COPY, BELOW }

    /** Something to tell: [price] the lowest now, in [currency]. */
    data class Hit(val item: Item, val kind: Kind, val price: Double?, val currency: String?, val below: Double? = null)

    /**
     * What is new in [now] against [seen] for [alert], and what to remember. A new copy: more for
     * sale than at the last look (the first look only takes note). A price below the amount: told
     * the first time it is, and again only when it has gone lower still, or back above and below again.
     */
    fun diff(alert: WantAlert, seen: Seen?, now: Market): Pair<Seen, List<Kind>> {
        val kinds = ArrayList<Kind>()
        if (alert.newCopy && seen != null && now.forSale > seen.forSale) kinds += Kind.NEW_COPY
        var told = seen?.told
        val below = alert.below
        if (below != null && now.lowest != null && now.lowest < below) {
            if (told == null || now.lowest < told) { kinds += Kind.BELOW; told = now.lowest }
        } else told = null
        // One thing said per record: the price says more than "a new copy".
        return Seen(now.forSale, now.lowest, told) to (if (Kind.BELOW in kinds) listOf(Kind.BELOW) else kinds)
    }

    private val seenMap = MapSerializer(String.serializer(), Seen.serializer())

    /**
     * The daily look at the wanted records with an alert ([alerts], by release id): at most once in
     * [CHECK_EVERY_MS] and [MAX_ALERTS] records a run, each one call. Never throws: a record Discogs
     * did not answer for is looked at again tomorrow. Without a token nothing is asked.
     */
    suspend fun checkWants(env: Env, alerts: Map<String, WantAlert>, currency: String): List<Hit> {
        // A record bought, waiting to come off the wantlist, is no longer looked for.
        val bought = pendingRemovals(env).map { it.toString() }.toSet()
        val wanted = alerts.filterValues { it.any }.filterKeys { it !in bought }
        val kv = env.keyValues(KV)
        if (wanted.isEmpty() || Records.token(env) == null) return emptyList()
        if (now() - (kv["checked"]?.toLongOrNull() ?: 0) < CHECK_EVERY_MS) return emptyList()
        kv["checked"] = now().toString()
        var seen = kv["seen"]?.let { runCatching { json.decodeFromString(seenMap, it) }.getOrNull() }.orEmpty().filterKeys { it in wanted }
        val names = keptWantlist(env)?.items.orEmpty().associateBy { it.id.toString() }
        val hits = ArrayList<Hit>()
        for ((id, alert) in wanted.entries.take(MAX_ALERTS)) {
            val market = try { market(env, id.toLongOrNull() ?: continue, currency) } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: continue
            val (s, kinds) = diff(alert, seen[id], market)
            seen = seen + (id to s)
            val item = names[id] ?: Item(id.toLong(), "Discogs #$id", "")
            kinds.forEach { hits += Hit(item, it, market.lowest, market.currency, alert.below) }
        }
        kv["seen"] = json.encodeToString(seenMap, seen)
        if (hits.isNotEmpty()) env.log("discogs", "wantlist: ${hits.size} to tell")
        return hits
    }
}
