package com.xlollx.songport.sync

import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.Http
import com.xlollx.songport.net.NetError
import com.xlollx.songport.net.ServerAddresses
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * This device and the user's own Trackhop server (the address and API token of "Coordinate with my
 * server", [ServerLocks.Config]), through the server's /api/v1: the server's syncs with their last
 * result, a run started there, a run's review, a sync handed over (made there from one of this
 * device's) or taken back, and the review's choices exchanged ([ReviewDecisions]).
 *
 * Whatever the server answers is checked before use: ids are plain, numbers are numbers, a list is a
 * list. Nothing of this device's accounts is ever sent: a sync goes as its two services' names and
 * its playlists' ids, and the server uses its own accounts.
 */
class ServerSyncs(address: String, private val token: String) {
    val base: String = ServerLocks.normalize(address)

    /** Why a call did not give what was asked, for words on screen. */
    class Failure(val kind: Kind, val detail: String = "", val bothDown: com.xlollx.songport.net.BothAddressesDown? = null) : Exception(detail.ifEmpty { kind.name }) {
        enum class Kind {
            /** No answer: offline, wrong address, server down. */
            UNREACHABLE,
            /** The token is not (or no longer) the server's. */
            TOKEN,
            /** A server older than these calls. */
            OLD,
            /** Refused, in the server's words ([detail]). */
            REFUSED,
            /** Not allowed for this token (403): the admin's to change. */
            FORBIDDEN,
            /** Not found there (a sync deleted on the server). */
            GONE,
            /** An answer that is not what the API gives. */
            ODD,
        }
    }

    private class Reply(val code: Int, val body: JsonElement)

    private suspend fun call(method: String, path: String, body: JsonElement? = null): JsonElement {
        val r = try {
            withContext(Dispatchers.IO) {
                val req = Request.Builder().url("$base/api/v1/$path")
                    .header("Authorization", "Bearer $token").header("Accept", "application/json")
                    .method(method, body?.toString()?.toRequestBody(JSON) ?: if (method == "POST") "".toRequestBody(JSON) else null)
                    .build()
                ServerAddresses.execute(client, req).use { res ->
                    // A sync list of a few hundred syncs is far below this; anything larger is not the API.
                    val text = res.body?.source()?.let { s -> s.request(MAX_BODY); s.buffer.readUtf8(minOf(s.buffer.size, MAX_BODY)) }.orEmpty()
                    Reply(res.code, runCatching { parseJson(text) }.getOrDefault(JsonNull))
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            throw Failure(Failure.Kind.UNREACHABLE, e.message.orEmpty())
        } catch (e: java.io.IOException) {
            throw Failure(Failure.Kind.UNREACHABLE, NetError.bothDown(e)?.detail ?: e.message ?: e.javaClass.simpleName, NetError.bothDown(e))
        }
        if (r.code in 200..299) return r.body
        val said = ((r.body as? JsonObject)?.get("error") as? JsonPrimitive)?.contentOrNull?.take(300).orEmpty()
        throw when (r.code) {
            401 -> Failure(Failure.Kind.TOKEN, said)
            403 -> Failure(Failure.Kind.FORBIDDEN, said)
            404 -> if (said.startsWith("Unknown call")) Failure(Failure.Kind.OLD, said) else Failure(Failure.Kind.GONE, said)
            else -> Failure(Failure.Kind.REFUSED, said.ifEmpty { "HTTP ${r.code}" })
        }
    }

    /** The server's services: which are connected there. */
    suspend fun services(): List<Service> = parseServices(call("GET", "services"))

    /** The server's settings, as it answers (see [WantedServerSettings.parse]). */
    suspend fun settings(): JsonElement = call("GET", "settings")

    /** Changes the server's settings with [body] (PATCH /settings); the admin's, 403 otherwise. */
    suspend fun changeSettings(body: JsonObject) { call("PATCH", "settings", body) }

    /**
     * Whether the server knows the user's own files in a playlist (2.6.0). An older one leaves the option out without
     * a word, and takes off the target the songs that came from them.
     */
    suspend fun knowsOwnFiles(): Boolean = knows("ownFiles")

    /** Whether the server knows songs that are several tracks ([SongParts], 2.6.0). An older one would add the first alone, and take the others for songs of their own. */
    suspend fun knowsParts(): Boolean = knows("parts")

    private suspend fun knows(feature: String): Boolean =
        ((call("GET", "status") as? JsonObject)?.get("features") as? JsonArray).orEmpty().any { (it as? JsonPrimitive)?.contentOrNull == feature }

    /** The target's songs the server's sync [id] holds for the user's own files; none from a server that does not know them. */
    suspend fun ownFilesHeld(id: String): Set<String> =
        ((call("GET", "syncs/${safeId(id)}") as? JsonObject)?.get("ownFilesHeld") as? JsonArray).orEmpty()
            .mapNotNullTo(LinkedHashSet()) { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull?.takeIf { s -> s.length in 1..MAX_TEXT } }

    /** Every sync of the server, with its last result. */
    suspend fun syncs(): List<Sync> = parseSyncs(call("GET", "syncs"))

    /** Starts [id] on the server. */
    suspend fun run(id: String) { call("POST", "syncs/${safeId(id)}/run") }
    /** Starts the multi sync [id] on the server, whole, as its own run. */
    /** Already running there counts as started, as /syncs/{id}/run answers for a sync that is running: several syncs of
     *  the same multi sync started together (an automation by tag) start it once, without an error for the others. */
    suspend fun runMulti(id: String) {
        try {
            call("POST", "multi/${safeId(id)}/run")
        } catch (e: Failure) {
            if (e.kind != Failure.Kind.REFUSED || !e.detail.endsWith("is running already.")) throw e
        }
    }

    /** Deletes [id] on the server (its playlists stay as they are). A sync gone already is no failure. */
    suspend fun delete(id: String) {
        try { call("DELETE", "syncs/${safeId(id)}") } catch (e: Failure) { if (e.kind != Failure.Kind.GONE) throw e }
    }

    /**
     * Makes [job] on the server with its services [plan] picked there; answers the new sync's id. It
     * asks for the id [HandOver.serverId]: sent again after an answer lost on the way, the server
     * gives back the sync it made then, not a second one (a server that does not take it picks its own).
     */
    suspend fun create(job: SyncJob, plan: HandOver.Plan.Ready): String = made(job, plan, pair = false).id

    /** What the server made: the sync's id, and for a two-way pair the id of its reverse (↔) half. */
    data class Made(val id: String, val linkedId: String?)

    /**
     * [create], for a two-way pair when [pair]: [job] must be the pair's original half; one call makes
     * both halves there, and the answer names the reverse one (`linkedSyncId`). Asked again with the
     * same id, the server gives back the pair it made. [held]: the target's songs [job] holds for the
     * user's own files ([OwnFiles.held]); such a sync goes only to a server that [knowsOwnFiles].
     */
    suspend fun made(job: SyncJob, plan: HandOver.Plan.Ready, pair: Boolean, held: Set<String> = emptySet()): Made {
        val made = call("POST", "syncs", HandOver.body(job, plan, pair, held))
        val id = made.idOrNull("id") ?: throw Failure(Failure.Kind.ODD, "no id")
        val linked = made.idOrNull("linkedSyncId")
        // A pair answered without its other half is not a pair: nothing is marked until the server says so.
        if (pair && linked == null) throw Failure(Failure.Kind.ODD, "no linked sync")
        return Made(id, linked)
    }

    /** One playlist of a multi sync the server made: its service there, its playlist, and the ids of its syncs there ([up] for a two-way one). */
    data class MadeMember(val service: String, val playlistId: String?, val down: String, val up: String?)

    /**
     * Makes the multi sync of [body] ([HandOver.groupBody]) on the server; answers its playlists with
     * their syncs there. Sent again with the same id, the server gives back the multi sync it made.
     * [onlyRead]: nothing may be written to its source ([com.xlollx.songport.shared.NwayEdit.mustOnlyBeRead]).
     * A server that does not say it only reads it (before 2.5.0) would write: taken off there again, and [Failure.Kind.OLD].
     */
    suspend fun createMulti(body: JsonObject, onlyRead: Boolean = false): List<MadeMember> {
        val made = call("POST", "multi", body)
        if (onlyRead && ((made as? JsonObject)?.get("copyOnly") as? JsonPrimitive)?.contentOrNull != "true") {
            made.idOrNull("id")?.let { deleteMulti(it) }
            throw Failure(Failure.Kind.OLD, "the server would write to the playlist it copies from")
        }
        return parseMulti(made)
    }

    /** Deletes the multi sync [id] on the server (its playlists stay as they are). One gone already is no failure. */
    suspend fun deleteMulti(id: String) {
        try { call("DELETE", "multi/${safeId(id)}") } catch (e: Failure) { if (e.kind != Failure.Kind.GONE) throw e }
    }

    /** A run's review there: not found, and matches to check. */
    suspend fun review(runId: String): Review = parseReview(call("GET", "runs/${safeId(runId)}/review"))

    /** Ignores ([ignore]) tracks not found, or keeps matches to check, of a run there; answers the review left. */
    suspend fun act(runId: String, ignore: Boolean, sourceIds: List<String>): Review {
        val body = buildJsonObject {
            put("action", if (ignore) "ignore" else "keep")
            put("tracks", buildJsonArray { sourceIds.forEach { add(JsonPrimitive(it)) } })
        }
        return parseReview((call("POST", "runs/${safeId(runId)}/review", body) as? JsonObject)?.get("review"))
    }

    /**
     * Sends this device's review choices for the server's sync [id] and answers the server's, both
     * sides' merged there ([ReviewDecisions]). A server without the call: [Failure.Kind.OLD]. Those of songs that are
     * several tracks go once it has answered that it reads them.
     */
    suspend fun exchange(id: String, mine: Map<String, ReviewDecision>, now: Long = System.currentTimeMillis()): Map<String, ReviewDecision> {
        suspend fun post(several: Boolean) = call("POST", "syncs/${safeId(id)}/decisions", buildJsonObject {
            put("decisions", ReviewDecisions.toJson(mine, several)); put("parts", JsonPrimitive(true))
        }) as? JsonObject ?: throw Failure(Failure.Kind.ODD, "not an object")
        var got = post(false)
        if (got.flag("parts") && mine.values.any { it.tracks.isNotEmpty() }) got = post(true)
        return try { ReviewDecisions.parse(got["decisions"], now) } catch (e: IllegalArgumentException) { throw Failure(Failure.Kind.ODD, e.message.orEmpty()) }
    }

    /** A service on the server: its connector id ("jellyfin@2"), its service ("jellyfin"), connected there. */
    data class Service(val id: String, val serviceId: String, val name: String, val connected: Boolean)

    /** One side of a server's sync. */
    data class Side(val service: String, val serviceName: String, val playlistId: String?, val playlist: String)

    /** A server's run, in short. */
    data class Run(
        val id: String, val started: Long, val ok: Boolean, val error: String?,
        val added: Int, val removed: Int, val notFound: Int, val toCheck: Int,
        /** Songs the target found and refused when they were added: not among [notFound], to fix all the same. */
        val rejected: Int = 0,
    )

    /** A sync of the server, as its list says. */
    data class Sync(
        val id: String, val name: String, val source: Side, val target: Side, val timing: String,
        val enabled: Boolean, val running: Boolean, val lastRun: Long?, val nextRun: Long?, val last: Run?,
        /** The id of the other half of a two-way pair (the server's `linkedSyncId`), else null. */
        val linkedId: String? = null,
        /** The reverse (↔) half of a pair. */
        val twin: Boolean = false,
    )

    data class ReviewTrack(val id: String, val artist: String, val title: String)
    data class ReviewMatch(val source: ReviewTrack, val match: ReviewTrack)
    /**
     * A run's review. Among [notFound], [rejected] are the songs [rejectedBy] (the target's service) found
     * and refused when they were added, by id with its answer; a server older than that says none.
     */
    data class Review(
        val notFound: List<ReviewTrack>, val toCheck: List<ReviewMatch>,
        val rejected: Map<String, String> = emptyMap(), val rejectedBy: String? = null,
    )

    companion object {
        private val JSON = "application/json".toMediaType()
        private const val MAX_BODY = 8L * 1024 * 1024
        private const val MAX_TEXT = 500
        // Not dots alone: "." and ".." in an address would reach another call of the server.
        private val ID = Regex("(?!\\.+$)[A-Za-z0-9_.@:-]{1,128}")
        private val client by lazy {
            Http.client.newBuilder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).writeTimeout(20, TimeUnit.SECONDS).build()
        }

        /** The calls of "Coordinate with my server", or null while it is off. */
        fun of(env: com.xlollx.songport.platform.Env): ServerSyncs? = ServerLocks.config(env)?.let { ServerSyncs(it.address, it.token) }

        /** An id the server gave, put in an address only when it is a plain one. */
        fun safeId(id: String): String = id.takeIf { ID.matches(it) } ?: throw Failure(Failure.Kind.ODD, "id")

        private fun JsonElement?.textOrNull(k: String): String? =
            ((this as? JsonObject)?.get(k) as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.contentOrNull?.take(MAX_TEXT)
        private fun JsonElement?.idOrNull(k: String): String? = textOrNull(k)?.takeIf { ID.matches(it) }
        private fun JsonElement?.count(k: String): Int = (((this as? JsonObject)?.get(k) as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull ?: 0L).coerceIn(0, 1_000_000).toInt()
        private fun JsonElement?.time(k: String): Long? = ((this as? JsonObject)?.get(k) as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it > 0 }
        private fun JsonElement?.flag(k: String): Boolean = ((this as? JsonObject)?.get(k) as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull == true

        private fun list(e: JsonElement?): JsonArray = e as? JsonArray ?: throw Failure(Failure.Kind.ODD, "not a list")

        fun parseServices(e: JsonElement?): List<Service> = list(e).mapNotNull { s ->
            val id = s.idOrNull("id") ?: return@mapNotNull null
            Service(id, s.idOrNull("serviceId") ?: id.substringBefore('@'), s.textOrNull("name") ?: id, s.flag("connected"))
        }

        private fun side(e: JsonElement?): Side? {
            val service = e.idOrNull("service") ?: return null
            return Side(service, e.textOrNull("serviceName") ?: service, e.textOrNull("playlistId"), e.textOrNull("playlist").orEmpty())
        }

        private fun run(e: JsonElement?): Run? {
            val o = e as? JsonObject ?: return null
            val id = o.idOrNull("id") ?: return null
            return Run(id, o.time("started") ?: 0, o.flag("ok"), o.textOrNull("error"), o.count("added"), o.count("removed"), o.count("notFound"), o.count("toCheck"), o.count("rejected"))
        }

        /** The server's GET /syncs, the entries that are not a sync left out. */
        fun parseSyncs(e: JsonElement?): List<Sync> = list(e).mapNotNull { s ->
            val id = s.idOrNull("id") ?: return@mapNotNull null
            val source = side((s as JsonObject)["source"]) ?: return@mapNotNull null
            val target = side(s["target"]) ?: return@mapNotNull null
            Sync(
                id, s.textOrNull("name") ?: source.playlist, source, target, s.textOrNull("timing").orEmpty(),
                s.flag("enabled"), s.flag("running"), s.time("lastRun"), s.time("nextRun"), run(s["lastResult"]),
                s.idOrNull("linkedSyncId"), s.flag("twin"),
            )
        }

        /** The server's answer about a multi sync (GET or POST /multi): its source and its targets, each with its syncs' ids there. */
        fun parseMulti(e: JsonElement?): List<MadeMember> {
            val o = e as? JsonObject ?: throw Failure(Failure.Kind.ODD, "not a multi sync")
            fun member(m: JsonElement?): MadeMember? {
                val service = m.idOrNull("service") ?: return null
                val down = m.idOrNull("syncId") ?: return null
                return MadeMember(service, m.textOrNull("playlistId"), down, m.idOrNull("twinId"))
            }
            val source = member(o["source"]) ?: throw Failure(Failure.Kind.ODD, "no source")
            return listOf(source) + (o["targets"] as? JsonArray).orEmpty().mapNotNull { member(it) }
        }

        private fun track(e: JsonElement?): ReviewTrack? {
            val id = e.textOrNull("id")?.takeIf { it.isNotBlank() } ?: return null
            return ReviewTrack(id, e.textOrNull("artist").orEmpty(), e.textOrNull("title").orEmpty())
        }

        fun parseReview(e: JsonElement?): Review {
            val o = e as? JsonObject ?: throw Failure(Failure.Kind.ODD, "not a review")
            // The songs refused when added, with the service's answer: only with the service that refused them.
            val by = o.textOrNull("rejectedBy")?.takeIf { it.isNotBlank() }
            val rejected = if (by == null) emptyMap() else (o["rejectedTracks"] as? JsonArray).orEmpty().mapNotNull { r ->
                track((r as? JsonObject)?.get("track"))?.let { t -> t.id to r.textOrNull("reason").orEmpty() }
            }.toMap()
            return Review(
                (o["notFound"] as? JsonArray).orEmpty().mapNotNull { track(it) },
                (o["toCheck"] as? JsonArray).orEmpty().mapNotNull { m -> (m as? JsonObject)?.let { mo -> track(mo["source"])?.let { s -> track(mo["match"])?.let { ReviewMatch(s, it) } } } },
                rejected, by.takeIf { rejected.isNotEmpty() },
            )
        }
    }
}

/**
 * "Hand over to the server": whether a sync of this device can be made on the user's server, with
 * which of the server's accounts, and the API body that makes it there.
 */
object HandOver {
    sealed class Plan {
        /** It can go: the server's connector for each side. */
        data class Ready(val source: String, val target: String) : Plan()
        /** The server has no connected account of these services (their ids on this device). */
        data class Missing(val services: List<String>) : Plan()
        /** A kind of sync that lives on this device only. */
        data class NotHere(val why: Why) : Plan()
        /** A multi sync can go as one: the server's connector for each of its playlists' services (by their ids on this device). */
        data class Group(val connectors: Map<String, String>) : Plan()
    }

    /** [TWO_WAY]: a pair whose other half is no longer on this phone, so it cannot be handed over as a pair. */
    enum class Why { RADIO, TWO_WAY, SHAZAM, FILES }

    /**
     * What [job] needs on a server with [services]. A side goes to the connector with the same id
     * when it is connected there, otherwise to a connected account of the same service (the main
     * one first); the playlists are the server's to check when the sync is made. A half of a two-way
     * pair is planned as its pair ([pair]) from [jobs], this phone's syncs: both halves use the same two services.
     */
    fun plan(job: SyncJob, services: List<ServerSyncs.Service>, jobs: List<SyncJob> = emptyList(), groups: List<SharedGroup> = emptyList()): Plan {
        // A sync of a multi sync (a group of the user's own playlists, [groups]): the whole multi sync goes, as one.
        groups.firstOrNull { it.id == SharedGroups.sharedSide(job) && Nway.isGroup(it) }?.let { return planGroup(Nway.members(jobs, it.id), services) }
        val job = if (job.linkedJobId != null) pair(job, jobs)?.first ?: return Plan.NotHere(Why.TWO_WAY) else job
        when {
            job.radio != null -> return Plan.NotHere(Why.RADIO)
            job.shazam -> return Plan.NotHere(Why.SHAZAM)
            // File playlists are each device's own.
            FileStore.family(job.source.provider) == "csv" || FileStore.family(job.target.provider) == "csv" -> return Plan.NotHere(Why.FILES)
        }
        val src = pick(job.source.provider, services)
        val dst = pick(job.target.provider, services)
        if (src != null && dst != null) return Plan.Ready(src, dst)
        return Plan.Missing(listOfNotNull(job.source.provider.takeIf { src == null }, job.target.provider.takeIf { dst == null }).distinct())
    }

    /**
     * What a multi sync of [members] (its playlists, [Nway.members]) needs on a server with [services]:
     * a connector there for every playlist's service, as [pick] finds one. File playlists stay here.
     */
    fun planGroup(members: List<Nway.Member>, services: List<ServerSyncs.Service>): Plan {
        if (members.isEmpty()) return Plan.NotHere(Why.TWO_WAY)
        if (members.any { FileStore.family(it.playlist.provider) == "csv" }) return Plan.NotHere(Why.FILES)
        val picked = members.map { it.playlist.provider }.distinct().associateWith { pick(it, services) }
        val missing = picked.filterValues { it == null }.keys.toList()
        if (missing.isNotEmpty()) return Plan.Missing(missing)
        return Plan.Group(picked.mapValues { it.value!! })
    }

    /** A multi sync's way of following as the server's API names it: exact, keep or two_way. */
    fun wayName(m: Nway.Member): String = NwayEdit.modeOf(m).name.lowercase()

    /**
     * The body of POST /api/v1/multi that makes [group] on the server with the connectors of [plan]:
     * the same id (asked again after a lost answer, the server gives back the one it made), the source,
     * each target with its way, and the group's timing. The group's own list does not travel: the
     * server fills its own from the source and the two-way targets at the first run, as after a
     * configuration file ([Nway.restore]). [removed]: the songs removed here that one of the playlists
     * still holds ([Nway.leftBehind]), or a service that never removes one would give it back to all; a
     * server before 2.5.0 does not read them.
     */
    fun groupBody(group: SharedGroup, members: List<Nway.Member>, plan: Plan.Group, removed: List<Track> = emptyList()): JsonObject {
        val source = requireNotNull(Nway.source(group, members)) { "A multi sync needs its source" }
        fun side(m: Nway.Member) = buildJsonObject {
            put("service", plan.connectors.getValue(m.playlist.provider))
            m.playlist.playlistId?.let { put("playlist", it) }
            put("name", m.playlist.playlistName)
        }
        val timed = source.down
        return buildJsonObject {
            put("id", group.id)
            put("name", group.name)
            put("source", side(source))
            put("targets", buildJsonArray { members.filter { it !== source }.forEach { m -> add(buildJsonObject { side(m).forEach { (k, v) -> put(k, v) }; put("way", wayName(m)); if (m.down.unconfirmedExact) put("confirm", false) }) } })
            put("every", Timing.interval(timed))
            timed.at?.let { put("at", it) }
            put("days", buildJsonArray { timed.days.forEach { add(JsonPrimitive(it)) } })
            put("enabled", timed.enabled)
            if (removed.isNotEmpty()) put("removed", buildJsonArray {
                removed.take(MAX_REMOVED).forEach { t ->
                    add(buildJsonObject { put("title", t.title); put("artists", buildJsonArray { t.artists.forEach { add(JsonPrimitive(it)) } }); t.isrcNorm?.let { put("isrc", it) } })
                }
            })
        }
    }

    /** The songs of "removed" in a body of [groupBody]; what is not one is left out. */
    fun removedOf(body: JsonObject): List<Track> = (body["removed"] as? JsonArray).orEmpty().take(MAX_REMOVED).mapNotNull { e ->
        fun said(x: JsonElement?) = (x as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
        val o = e as? JsonObject ?: return@mapNotNull null
        Track(id = "", title = said(o["title"]) ?: return@mapNotNull null, artists = (o["artists"] as? JsonArray).orEmpty().mapNotNull(::said), isrc = said(o["isrc"]))
    }

    private const val MAX_REMOVED = 2_000

    /**
     * Why the multi sync [group] cannot be made on a server: one of its playlists that give and receive
     * is on a service that never removes a song (a group of before 2.5.0). It stays here, as it is.
     */
    fun refused(env: com.xlollx.songport.platform.Env, group: SharedGroup, members: List<Nway.Member>): NwayEdit.Problem? =
        NwayEdit.misfits(env, NwayEdit.draftOf(group, members)).firstOrNull { it.place == NwayEdit.Place.EQUAL }

    /**
     * Which sync there is which sync here: each of [members]' syncs (this device's) by the id of the
     * server's sync for the same playlist ([made]), the same service and playlist. A playlist the
     * server did not name is left out. [connectors]: the server's account the body named for each
     * service here ([Plan.Group.connectors]).
     */
    fun groupIds(members: List<Nway.Member>, made: List<ServerSyncs.MadeMember>, connectors: Map<String, String> = emptyMap()): Map<String, String> = buildMap {
        for (m in members) {
            val same = made.filter { FileStore.service(it.service) == FileStore.service(m.playlist.provider) && it.playlistId == m.playlist.playlistId }
            // Two accounts of one service can each have a playlist of that id: then only the one the body
            // named for it there, or the one of this very account, else none (the handover is refused as
            // not made whole, never crossed).
            val there = same.singleOrNull()
                ?: connectors[m.playlist.provider]?.let { c -> same.singleOrNull { it.service == c } }
                ?: same.singleOrNull { it.service == m.playlist.provider } ?: continue
            put(m.down.id, there.down)
            val up = m.up
            if (up != null && there.up != null) put(up.id, there.up)
        }
    }

    /**
     * The two halves of the pair [job] belongs to, as (original, reverse) from [jobs], or null when it is
     * not in a pair or the other half is gone. The reverse half is the one flagged [SyncJob.twin]; a pair
     * saved before the flag is told apart by the name the editor gave its reverse half ("Name ↔").
     * The two syncs of a shared playlist are linked the same way but are the group's, never a pair here.
     */
    fun pair(job: SyncJob, jobs: List<SyncJob>): Pair<SyncJob, SyncJob>? {
        val other = job.linkedJobId?.let { id -> jobs.firstOrNull { it.id == id } }?.takeIf { it.linkedJobId == job.id } ?: return null
        if (SharedGroups.sharedSide(job) != null || SharedGroups.sharedSide(other) != null) return null
        val jobIsTwin = job.twin || (!other.twin && job.name == other.name + " ↔")
        return if (jobIsTwin) other to job else job to other
    }

    /** The server's connector for this device's [provider], or null when none is connected there. */
    fun pick(provider: String, services: List<ServerSyncs.Service>): String? {
        val connected = services.filter { it.connected }
        connected.firstOrNull { it.id == provider }?.let { return it.id }
        // By the service, not the family: the accounts of a server are numbered by each device its own way.
        val service = FileStore.service(provider)
        return connected.filter { FileStore.service(it.id) == service }.sortedBy { if ('@' in it.id) 1 else 0 }.firstOrNull()?.id
    }

    /**
     * Whether [job] (a pair's original half) may only go to a server that knows the user's own files
     * ([ServerSyncs.knowsOwnFiles]): it takes them, or it removes and still holds songs for them.
     */
    fun needsOwnFiles(d: com.xlollx.songport.data.StoreData, job: SyncJob): Boolean =
        job.ownFiles || (job.mirrorRemovals || job.twoWayRemovals) && OwnFiles.concerns(job, d.jobs, d.ownFiles)

    /** Whether [jobs] may only go to a server that knows songs that are several tracks ([ServerSyncs.knowsParts]): one was chosen between their two services. */
    fun needsParts(d: com.xlollx.songport.data.StoreData, jobs: List<SyncJob>): Boolean =
        jobs.any { j -> SongParts.between(d, j.source.provider, FileStore.matchTarget(j.target.provider, j.target.playlistId)).isNotEmpty() }

    /**
     * The id [job] asks for on the server: always the same for a sync of this device, so a hand-over
     * whose answer was lost (or cut short) finds the sync it made there instead of making another.
     */
    fun serverId(job: SyncJob): String = "phone-" + job.id.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }.take(80)

    /**
     * The body of POST /api/v1/syncs that makes [job] on the server, with the connectors of [plan]. With
     * [pair], [job] is a two-way pair's original half and the server makes the reverse one too.
     */
    fun body(job: SyncJob, plan: Plan.Ready, pair: Boolean = false, held: Set<String> = emptySet()): JsonObject = buildJsonObject {
        put("id", serverId(job))
        put("name", job.name.ifBlank { job.source.playlistName })
        put("source", buildJsonObject {
            put("service", plan.source)
            if (job.source.link != null) put("link", job.source.link) else job.source.playlistId?.let { put("playlist", it) }
        })
        put("target", buildJsonObject {
            put("service", plan.target)
            job.target.playlistId?.let { put("playlist", it) }
        })
        put("every", Timing.interval(job))
        job.at?.let { put("at", it) }
        put("days", buildJsonArray { job.days.forEach { add(JsonPrimitive(it)) } })
        put("changes", if (job.archive) "archive" else if (job.mirrorRemovals) "mirror" else "add")
        if (job.mirrorRemovals && !job.archive) put("follows", job.followsChanges)
        if (!job.copyCover) put("copyCover", false)
        if (job.ownFiles && OwnFiles.offered(job.source.provider, job.target.provider, job.linkedJobId != null)) put("ownFiles", true)
        // What it holds for them already, or the first run there could take off a song whose file is gone.
        if (held.isNotEmpty()) put("ownFilesHeld", buildJsonArray { held.forEach { add(JsonPrimitive(it)) } })
        if (job.followDescription) put("followDescription", true)
        // Only what the sync says itself: a server of before does not know them, and does as it always did.
        if (job.policy.edition != null || job.policy.media != null) put("policy", buildJsonObject {
            job.policy.edition?.let { put("edition", it) }
            job.policy.media?.let { put("media", it) }
        })
        if (job.copyRatings) put("copyRatings", true)
        if (job.copyRatings && job.copyComputedRatings) put("copyComputedRatings", true)
        put("enabled", job.enabled)
        if (pair) {
            put("twoWay", true)
            put("twoWayRemovals", job.twoWayRemovals && !job.archive)
        }
        put("favorite", job.favorite)
        if (job.tags.isNotEmpty()) put("tags", buildJsonObject { job.tags.forEach { (k, v) -> put(k, v) } })
    }

    /**
     * [d] with the handed-over sync [jobId] back on this device: no longer marked as on the server,
     * and on or off as it was when handed over. Nothing else changes; a sync not handed over stays as it is.
     * The same whether the server deleted its copy or could not be asked (brought back without it).
     */
    fun takenBack(d: com.xlollx.songport.data.StoreData, jobId: String): com.xlollx.songport.data.StoreData {
        val h = d.handedOver[jobId] ?: return d
        return d.copy(
            handedOver = d.handedOver - jobId,
            // What the server did meanwhile is not known here: nothing of before starts by itself.
            dailyResume = d.dailyResume - jobId,
            jobs = d.jobs.map { if (it.id == jobId) it.copy(enabled = h.wasEnabled) else it },
        )
    }

    /**
     * A sync of this device that is the same as the server's [s] (the same two playlists, on the
     * same services), not handed over: its review choices are shared too.
     */
    fun sameAs(job: SyncJob, s: ServerSyncs.Sync): Boolean =
        job.source.playlistId != null && job.target.playlistId != null &&
            FileStore.service(job.source.provider) == FileStore.service(s.source.service) && job.source.playlistId == s.source.playlistId &&
            FileStore.service(job.target.provider) == FileStore.service(s.target.service) && job.target.playlistId == s.target.playlistId
}
