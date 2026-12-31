package com.xlollx.songport.server

import com.xlollx.songport.notify.Notify
import com.sun.net.httpserver.HttpExchange
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.server.Html.h
import com.xlollx.songport.sync.Labels
import com.xlollx.songport.sync.SyncState
import com.xlollx.songport.sync.TargetLocks
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.LongAdder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * A small JSON API for other tools (Home Assistant, n8n, scripts): the syncs and their runs, start
 * one or all, the services, the File playlists. Under /api/v1, with a token the user makes on the
 * API page (only its SHA-256 is kept) sent as "Authorization: Bearer <token>"; off until then. And a
 * webhook: when a run ends, a POST of it to the user's address, signed with HMAC-SHA256 when a
 * secret is set. Documented in docs/guide/docker.md#api.
 */
object Api {
    private const val KV = "api"

    private fun hash(token: String) = MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }

    fun enabled(env: ServerEnv) = !env.keyValues(KV)["token"].isNullOrEmpty()

    /**
     * A new token, shown once; the old one stops working. [scopes] (Scopes.kt) limits what it may do;
     * null, every one, as every token made before scopes existed.
     */
    fun newToken(env: ServerEnv, scopes: Set<String>? = null): String {
        val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
        val token = "th_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        env.keyValues(KV)["token"] = hash(token)
        setScopes(env, scopes ?: Scopes.EVERYTHING)
        return token
    }

    /** What the token may do: every scope unless it was made with fewer (Scopes.kt). */
    fun scopes(env: ServerEnv): Set<String> = env.keyValues(KV)["scopes"]?.takeIf { it.isNotBlank() }?.let { Scopes.parse(it) } ?: Scopes.EVERYTHING

    fun setScopes(env: ServerEnv, scopes: Set<String>) { env.keyValues(KV)["scopes"] = Scopes.format(scopes + Scopes.READ) }

    fun revoke(env: ServerEnv) { env.keyValues(KV)["token"] = "" }

    /**
     * "Sync anyway" (the page's button, the API's anyway=true): confirms only what the last run stopped
     * for, as the app's preview does: the target's shrink, or going ahead without the destination's
     * copy. A confirmation nobody asked for would wait for a later run and let it through unseen.
     */
    fun confirmAnyway(env: ServerEnv, job: SyncJob) {
        val last = job.lastReportId?.let { env.store.report(it) } ?: return
        if (last.targetShrunkFrom > 0) env.store.confirmTargetShrink(job.id)
        if (last.copyFailed) com.xlollx.songport.sync.DestinationCopies.confirmWithoutCopy(env, job.id)
    }

    fun authorized(env: ServerEnv, header: String?): Boolean {
        val stored = env.keyValues(KV)["token"].orEmpty().ifEmpty { return false }
        val given = header?.takeIf { it.startsWith("Bearer ") }?.substring(7)?.trim() ?: return false
        return MessageDigest.isEqual(hash(given).toByteArray(), stored.toByteArray())
    }

    /**
     * The key in the address of the "Missing on my server" list for Lidarr, whose Custom List only
     * GETs a URL and cannot send a token: it opens that list and nothing else, and changes with the
     * token (a new token, a new key; the API off, no key).
     */
    fun listKey(env: ServerEnv): String? {
        val stored = env.keyValues(KV)["token"].orEmpty().ifEmpty { return null }
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(stored.toByteArray(), "HmacSHA256")) }
        return mac.doFinal("trackhop wanted list".toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
    }

    private const val LIST_KEY = "ListKey "

    /**
     * The Authorization a call comes with; for GET /api/v1/wanted without one, its ?key= as
     * "ListKey <key>", so a shared server can tell whose list it is from the key alone.
     */
    fun authOf(ex: HttpExchange): String? = ex.requestHeaders.getFirst("Authorization")?.takeUnless { it.startsWith(LIST_KEY) } ?: run {
        if (ex.requestMethod.uppercase() != "GET" || ex.requestURI.path.trimEnd('/') != "/api/v1/wanted") return null
        ex.requestURI.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("key=") }?.substringAfter('=')?.takeIf { it.isNotEmpty() }?.let { LIST_KEY + it }
    }

    fun listKeyMatches(env: ServerEnv, header: String?): Boolean {
        val given = header?.takeIf { it.startsWith(LIST_KEY) }?.substring(LIST_KEY.length) ?: return false
        val key = listKey(env) ?: return false
        return MessageDigest.isEqual(given.toByteArray(), key.toByteArray())
    }

    fun webhook(env: ServerEnv): String = env.keyValues(KV)["webhook"].orEmpty()
    fun setWebhook(env: ServerEnv, url: String, secret: String?, events: Set<String>? = null) {
        env.keyValues(KV)["webhook"] = url
        if (secret != null) env.keyValues(KV)["secret"] = secret
        if (events != null) env.keyValues(KV)["events"] = EVENTS.filter { it in events }.joinToString(",")
    }

    // ------------------------------------------------------------------ in the encrypted backup

    /** The webhook and, with [token], the token: hashed as it is kept, so nobody reads it in the file, and whoever has it goes on using it. */
    fun forBackup(env: ServerEnv, token: Boolean): Map<String, String>? {
        val kv = env.keyValues(KV)
        val names = (if (webhook(env).isEmpty()) emptyList() else WEBHOOK) + (if (token && enabled(env)) TOKEN else emptyList())
        return names.mapNotNull { k -> kv[k]?.let { k to it } }.toMap().ifEmpty { null }
    }

    private val WEBHOOK = listOf("webhook", "secret", "events")
    private val TOKEN = listOf("token", "scopes")

    /** What of [s] is here with another value, as people read it. */
    fun conflicts(env: ServerEnv, s: Map<String, String>?): List<String> = parts(s).filter { (keys, _) -> held(env, keys) && env.keyValues(KV)[keys[0]] != s!![keys[0]] }.map { it.second }

    /** Puts [s] in, what is here already only when [replace]; [refused] says no to a webhook. How many came in, and the names of those kept. */
    fun restore(env: ServerEnv, s: Map<String, String>?, replace: Boolean, refused: (String) -> Boolean): Pair<Int, List<String>> {
        val kept = conflicts(env, s).filter { !replace }
        val taken = parts(s).filter { (keys, name) -> name !in kept && !(keys === WEBHOOK && refused(s!!.getValue("webhook"))) }
        taken.forEach { (keys, _) -> keys.forEach { k -> env.keyValues(KV)[k] = s!![k] ?: if (k == "events") DEFAULT_EVENTS.joinToString(",") else "" } }
        return taken.size to kept
    }

    private fun held(env: ServerEnv, keys: List<String>) = !env.keyValues(KV)[keys[0]].isNullOrEmpty()
    private fun parts(s: Map<String, String>?) = listOf(WEBHOOK to tx("web_webhook"), TOKEN to tx("server_locks_token")).filter { (keys, _) -> !s?.get(keys[0]).isNullOrEmpty() }

    fun hasSecret(env: ServerEnv) = !env.keyValues(KV)["secret"].isNullOrEmpty()

    /** What the webhook is told about: every event a receiver can ask for, and the two it gets unless it asks otherwise. */
    val EVENTS = listOf("sync.started", "sync.finished", "sync.failed", "backup.finished", "wanted.added", "multi.finished", WebhookNews.SIGNIN, WebhookNews.HELD, WebhookNews.NOT_FOUND)
    private val DEFAULT_EVENTS = setOf("sync.finished", "backup.finished")

    fun events(env: ServerEnv): Set<String> {
        val saved = env.keyValues(KV)["events"] ?: return DEFAULT_EVENTS
        return saved.split(',').map { it.trim() }.filter { it in EVENTS }.toSet()
    }

    // ------------------------------------------------------------------ JSON

    /** The matching rules' values as the API names them. */
    val STRICTNESS = mapOf(-1 to "loose", 0 to "normal", 1 to "strict")
    val FILTER_WORDS = mapOf(com.xlollx.songport.model.FilterMode.FOLLOW to "follow", com.xlollx.songport.model.FilterMode.ON to "always", com.xlollx.songport.model.FilterMode.OFF to "never")
    val EXPLICIT = mapOf(0 to "either", 1 to "explicit", -1 to "clean")

    fun job(env: ServerEnv, j: SyncJob, running: Boolean): JsonObject = buildJsonObject {
        put("id", j.id)
        put("name", j.name)
        put("source", ref(env, j.source.provider, j.source.playlistId, j.source.playlistName))
        put("target", ref(env, j.target.provider, j.target.playlistId, j.target.playlistName))
        put("schedule", j.schedule.name.lowercase())
        // The timing in full: every N minutes, at a time of day, on chosen days (1 = Monday).
        put("timing", com.xlollx.songport.sync.Timing.describe(j))
        put("every", com.xlollx.songport.sync.Timing.interval(j))
        put("at", j.at?.let { JsonPrimitive(it) } ?: JsonNull)
        put("days", buildJsonArray { j.days.forEach { add(it) } })
        // The saved schedule it follows (GET /schedules), if any.
        put("savedSchedule", j.scheduleId?.let { JsonPrimitive(it) } ?: JsonNull)
        put("color", j.color?.let { JsonPrimitive(it) } ?: JsonNull)
        // The one label it wears (its colour, with a name when the user gave one), its star and its tags.
        put("label", j.label?.let { JsonPrimitive(it) } ?: JsonNull)
        put("labelName", Labels.name(j, env.store.data.settings.labels).takeIf { it.isNotEmpty() }?.let { JsonPrimitive(it) } ?: JsonNull)
        put("favorite", j.favorite)
        put("tags", buildJsonObject { j.tags.forEach { (k, v) -> put(k, v) } })
        put("position", env.store.data.jobs.indexOfFirst { it.id == j.id } + 1)
        put("mirrorRemovals", j.mirrorRemovals)
        // The source changes by itself (a daylist): with mirrorRemovals, big removals need no confirmation.
        put("followsChanges", j.followsChanges)
        // Keeps every track ever seen: nothing is removed from the target, new tracks are added at the end.
        put("archive", j.archive)
        // Copies the source's star ratings (an iTunes library's, kept in a playlist file) to the target.
        put("copyCover", j.copyCover)
        // The user's own files in a Spotify playlist are looked for on the other service too (a pair's first half says it for both).
        put("ownFiles", com.xlollx.songport.sync.OwnFiles.on(env.store, j))
        put("followDescription", j.followDescription && !(j.twin && j.linkedJobId != null))
        put("copyRatings", j.copyRatings)
        // With copyRatings: a song nobody rated takes the stars iTunes derived from its album (#80).
        put("copyComputedRatings", j.copyComputedRatings)
        // How close a match must be, and the rest of the editor's matching choices (MatchPolicy); the source's order kept.
        put("policy", policyJson(j.policy))
        put("keepOrder", j.keepOrder)
        // This sync's own choice for the blocklist and "Skip known AI artists": follow (Settings'), always or never.
        put("blocklist", FILTER_WORDS.getValue(j.blocklistMode))
        put("aiFilter", FILTER_WORDS.getValue(j.aiFilterMode))
        // Half of a two-way pair: the other half's id, whether this is the "↔" half, and whether removals travel too.
        val other = j.linkedJobId?.let { env.store.job(it) }
        put("twoWay", other != null)
        put("linkedSyncId", other?.let { JsonPrimitive(it.id) } ?: JsonNull)
        put("twin", other != null && !other.twin && (j.twin || j.name == other.name + " ↔"))
        put("twoWayRemovals", j.twoWayRemovals)
        // The multi sync it is a part of (GET /multi): deleted, and its ways changed, only with that one.
        put("multi", com.xlollx.songport.shared.SharedGroups.sharedSide(j)?.let { gid -> env.store.data.groups.firstOrNull { it.id == gid && com.xlollx.songport.shared.Nway.isGroup(it) } }
            ?.let { g -> buildJsonObject { put("id", g.id); put("name", g.name) } } ?: JsonNull)
        // How a track is chosen among the candidates (the editor's Matching rules).
        put("matching", buildJsonObject {
            put("strictness", STRICTNESS[j.policy.strictness.coerceIn(-1, 1)])
            put("explicit", EXPLICIT[j.policy.explicit.coerceIn(-1, 1)])
            put("sameAlbum", j.policy.sameAlbum)
            put("studioOnly", j.policy.studioOnly)
            put("artistNamesCanDiffer", j.policy.artistsMayDiffer)
            put("explicitOnly", j.policy.explicitOnly)
            put("edition", j.policy.edition ?: AS_SETTINGS)
            put("media", j.policy.media ?: AS_SETTINGS)
        })
        put("enabled", j.enabled)
        // Came turned off with a configuration from another device: where its schedule runs (null once turned on here).
        put("scheduledOn", j.scheduledOn?.takeIf { !j.enabled }?.let { JsonPrimitive(it) } ?: JsonNull)
        // Brought by a restore without the plugin it needs: its schedule waits until that is here.
        if (com.xlollx.songport.plugins.PluginNeeds.held(env, j)) put("waitsForPlugin", true)
        // Its source is the playlist the Shazam app fills on Spotify or Apple Music.
        put("shazam", j.shazam)
        // The connector its source comes through: a radio station's ("radio@2") or Shazam's; null for any other sync.
        put("via", j.via?.let { JsonPrimitive(it) } ?: JsonNull)
        put("running", running)
        // Its last run by hand was cut short by a restart of Trackhop and has not been run again since.
        put("interrupted", env.marks.interrupted(RunMarks.SYNC, j.id) != null)
        put("lastRun", if (j.lastRunEpoch > 0) JsonPrimitive(j.lastRunEpoch) else JsonNull)
        put("nextRun", Runner.nextRun(env.store.data, j)?.let { JsonPrimitive(it) } ?: JsonNull)
        // Stopped by the service's limit of the day: whether it goes on by itself once that renews, and when; null for any other.
        put("continues", com.xlollx.songport.sync.DailyResume.state(env.store.data, j)?.let { s ->
            buildJsonObject { put("on", s.on); put("at", if (s.on) JsonPrimitive(s.at) else JsonNull); put("service", s.service) }
        } ?: JsonNull)
        // Whether its source is as it was at the last run (checked in the background, kept ten minutes): current, changed, unknown, or null when not checked yet.
        put("fresh", FreshnessServer.word(FreshnessServer.stateOf(env, j))?.let { JsonPrimitive(it) } ?: JsonNull)
        put("lastResult", j.lastReportId?.let { env.store.report(it) }?.let { run(it, tracks = false) } ?: JsonNull)
        j.radio?.let { r ->
            put("radio", buildJsonObject {
                put("station", r.station); put("stream", r.stream)
                put("window", com.xlollx.songport.sync.RadioTitles.describe(r))
                put("days", buildJsonArray { r.days.forEach { add(it) } })
                put("start", "%02d:%02d".format(r.startMinute / 60, r.startMinute % 60))
                put("end", "%02d:%02d".format(r.endMinute / 60, r.endMinute % 60))
            })
        }
    }

    /** A sync's matching choices as the API gives them: strictness and explicit as words, the two ticks. */
    fun policyJson(p: com.xlollx.songport.model.MatchPolicy) = buildJsonObject {
        put("strictness", when { p.strictness < 0 -> "lenient"; p.strictness > 0 -> "strict"; else -> "normal" })
        put("explicit", when { p.explicit < 0 -> "clean"; p.explicit > 0 -> "explicit"; else -> "either" })
        put("sameAlbum", p.sameAlbum)
        put("studioOnly", p.studioOnly)
        // With explicit clean or explicit: only that version, never the other (a song with none is skipped).
        put("explicitOnly", p.explicitOnly)
        put("edition", p.edition ?: AS_SETTINGS)
        put("media", p.media ?: AS_SETTINGS)
    }

    /** A sync's "edition" or "media" that says nothing itself: as PATCH /settings has it. */
    const val AS_SETTINGS = "settings"

    /**
     * The syncs a call asks for with "tag" (key:value, key=value or a key alone; several split by
     * commas, all wanted), "label" (id, colour or name) and "favorite" (true or false); every sync
     * without them. Throws IllegalArgumentException for a tag without a key.
     */
    fun selected(env: ServerEnv, query: Map<String, String>): List<SyncJob> {
        val d = env.store.data
        val favorite = query["favorite"]?.let { it.toBooleanStrictOrNull() ?: throw IllegalArgumentException("\"favorite\" is true or false.") }
        // The one-off transfers (Recent transfers) are not syncs.
        return Labels.select(d.syncs, d.settings.labels, query["tag"].orEmpty().split(',').filter { it.isNotBlank() }, query["label"], favorite)
    }

    fun grouped(query: Map<String, String>) = listOf("tag", "label", "favorite").any { !query[it].isNullOrBlank() }

    /** A label as the API shows it: the saved ones, and the ready colours (their key as the id, no name until given one). */
    fun label(env: ServerEnv, l: com.xlollx.songport.model.Label) = buildJsonObject {
        put("id", l.id); put("color", l.color)
        put("name", l.name.takeIf { it.isNotEmpty() }?.let { JsonPrimitive(it) } ?: JsonNull)
        put("syncs", env.store.data.jobs.count { it.label == l.id })
    }

    fun labels(env: ServerEnv): JsonArray {
        val saved = env.store.data.settings.labels
        return JsonArray(Labels.BASE.map { k -> label(env, Labels.find(saved, k)!!) } + saved.filter { !Labels.isBase(it.id) }.map { label(env, it) })
    }

    private fun ref(env: ServerEnv, provider: String, id: String?, name: String) = buildJsonObject {
        put("service", provider)
        put("serviceName", Providers.byId(provider)?.label(env) ?: provider)
        put("playlistId", id?.let { JsonPrimitive(it) } ?: JsonNull)
        put("playlist", name)
    }

    fun run(r: SyncReport, tracks: Boolean = true): JsonObject = buildJsonObject {
        put("id", r.id)
        put("syncId", r.jobId)
        put("syncName", r.jobName)
        put("started", r.startedEpoch)
        put("durationMs", r.durationMs)
        put("ok", r.ok)
        put("error", r.error?.let { JsonPrimitive(it) } ?: JsonNull)
        put("sourceTracks", r.sourceCount)
        put("added", r.added)
        put("removed", r.removed)
        put("notFound", r.unmatched.size)
        // Found, and refused by the destination's service when added, with its answer: never among the not found.
        put("rejected", r.rejected.size)
        put("toCheck", r.reviewTracks.size)
        put("targetTracks", r.targetCount)
        put("partial", r.partial)
        // The person stopped it before its turn (its multi sync, or all of them): it never started (ok stays true: nothing failed).
        put("stopped", r.stopped)
        // Removals the run held back (a quarter or more of the target, or of what a two-way pair shared): they wait for a confirmation.
        put("heldRemovals", r.heldBack)
        // A scheduled run that went ahead without the copy of its destination, which could not be made: the line saying so.
        r.copyWarning?.let { put("copyWarning", it) }
        // Star ratings set on the target's songs and albums (copyRatings).
        put("ratingsSet", r.ratingsSet)
        // Left out by the blocklist (GET /blocklist), and, with explicitOnly, songs the target has only in the other version.
        put("blocked", r.blocked)
        put("noVersion", r.noVersion.size)
        if (tracks) {
            put("noVersionTracks", buildJsonArray { r.noVersion.forEach { add(trackRef(it)) } })
            put("notFoundTracks", buildJsonArray { r.unmatchedTracks.forEach { add(trackRef(it)) } })
            put("rejectedTracks", buildJsonArray { r.unmatchedTracks.filter { it.id in r.rejected }.forEach { t -> add(buildJsonObject { put("track", trackRef(t)); put("reason", r.rejected[t.id].orEmpty()) }) } })
            put("addedTracks", buildJsonArray { r.addedTracks.forEach { add(trackRef(it)) } })
            put("removedTracks", buildJsonArray { r.removedTracks.forEach { add(trackRef(it)) } })
            // Left out because the person ignored them before; "service": from which playlist of a multi sync, when not this sync's own source.
            put("keptOutTracks", buildJsonArray { r.keptOut.forEach { k -> add(buildJsonObject { put("track", trackRef(k.track)); put("service", k.service?.let { JsonPrimitive(it) } ?: JsonNull) }) } })
            put("toCheckTracks", buildJsonArray { r.reviewTracks.forEach { m -> add(buildJsonObject { put("source", trackRef(m.source)); put("match", trackRef(m.chosen)); put("score", m.score)
                if (m.parts.isNotEmpty()) put("parts", buildJsonArray { m.parts.forEach { add(trackRef(it)) } }) }) } })
            // What the run had to say along the way (the page's grey lines under a run).
            put("notes", buildJsonArray { r.notes.forEach { add(it) } })
        }
    }

    // ------------------------------------------------------------------ metrics

    /**
     * What the runs that ended in this process added, removed and failed, per sync: the totals of
     * [metrics]. Counted as each run ends ([countRun]), not summed from the stored runs: the store keeps
     * only the last [com.xlollx.songport.data.FileStore.MAX_REPORTS] runs of all the syncs together, so
     * such a sum goes down as old runs fall out of it and then stays flat, and Prometheus' increase() and
     * rate() would read false jumps and no activity at all. A restart starts them again at 0, which
     * Prometheus reads as the counter reset it is.
     */
    private class RunCounts { val added = LongAdder(); val removed = LongAdder(); val failed = LongAdder() }
    private val runCounts = ConcurrentHashMap<String, RunCounts>()
    private fun counts(env: ServerEnv, syncId: String) = runCounts.computeIfAbsent(env.owner + "\u0000" + syncId) { RunCounts() }

    /** A run ended (the report is its final one): its tracks, and its failure if it failed, join the totals of [metrics]. */
    fun countRun(env: ServerEnv, syncId: String, report: SyncReport) {
        val c = counts(env, syncId)
        c.added.add(report.added.toLong())
        c.removed.add(report.removed.toLong())
        if (!report.ok) c.failed.increment()
    }

    /**
     * Each sync's last run in the numbers of [RunNumbers], by the sync's id: its report in the store or,
     * when the store has let that go (it keeps the last [com.xlollx.songport.data.FileStore.MAX_REPORTS]
     * runs of all the syncs together), its line in the run history ([history], the lines of [RunHistory]),
     * the one with the report's id. A sync that never ran, or whose last run is in neither, is not in the
     * map: nothing is made up for it, least of all a 0.
     */
    internal fun lastRuns(env: ServerEnv, jobs: List<SyncJob>, history: () -> List<RunHistory.Entry> = { RunHistory.of(env).entries() }): Map<String, RunNumbers> {
        val out = HashMap<String, RunNumbers>()
        // The history is read once, and only when a report is missing from the store.
        var lines: Map<String, RunHistory.Entry>? = null
        for (j in jobs) {
            val id = j.lastReportId ?: continue
            val report = env.store.report(id)
            if (report != null) { out[j.id] = RunNumbers.of(report); continue }
            val byId = lines ?: runCatching { history() }.getOrElse { emptyList() }.associateBy { it.id }.also { lines = it }
            byId[id]?.takeIf { it.sync == j.id }?.let { out[j.id] = RunNumbers.of(it) }
        }
        return out
    }

    /**
     * The syncs as Prometheus metrics (text format 0.0.4), for Grafana and the like: one series per
     * sync, labelled with its id and name. The `_last_` and `_source_` series are from its last run
     * ([lastRuns]: the store's report, or the run history's line once the store has forgotten it); a
     * sync whose last run neither has leaves them out, it never shows a 0 it does not know. The three
     * `_total` series are counters of the runs since the server started ([RunCounts]).
     */
    fun metrics(env: ServerEnv, running: Set<String>, history: () -> List<RunHistory.Entry> = { RunHistory.of(env).entries() }): String = buildString {
        fun esc(v: String) = v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
        val jobs = env.store.data.jobs
        fun gauge(name: String, help: String, value: Number) { append("# HELP $name $help\n# TYPE $name gauge\n$name $value\n") }
        gauge("trackhop_syncs", "Syncs configured", jobs.size)
        gauge("trackhop_syncs_enabled", "Syncs enabled", jobs.count { it.enabled })
        gauge("trackhop_syncs_running", "Syncs running now", running.size)
        gauge("trackhop_backup_last_run_timestamp_seconds", "Last full backup", Backups.lastRun(env) / 1000)
        // A run's numbers as the run history keeps them (RunNumbers): Tools › Statistics says the same.
        // A null leaves the sync out of that series (its last run is not known).
        val last = lastRuns(env, jobs, history)
        val series: List<Triple<String, String, (SyncJob, RunNumbers?) -> Number?>> = listOf(
            Triple("trackhop_sync_last_run_timestamp_seconds", "When the sync last ran") { j: SyncJob, _: RunNumbers? -> j.lastRunEpoch / 1000 },
            Triple("trackhop_sync_last_ok", "1 if the last run succeeded") { _: SyncJob, n: RunNumbers? -> n?.let { if (it.ok) 1 else 0 } },
            Triple("trackhop_sync_last_added", "Tracks added by the last run") { _: SyncJob, n: RunNumbers? -> n?.added },
            Triple("trackhop_sync_last_removed", "Tracks removed by the last run") { _: SyncJob, n: RunNumbers? -> n?.removed },
            Triple("trackhop_sync_last_not_found", "Tracks not found by the last run") { _: SyncJob, n: RunNumbers? -> n?.notFound },
            Triple("trackhop_sync_source_tracks", "Tracks in the source at the last run") { _: SyncJob, n: RunNumbers? -> n?.sourceTracks },
            Triple("trackhop_sync_running", "1 while the sync runs") { j: SyncJob, _: RunNumbers? -> if (j.id in running) 1 else 0 },
        )
        val totals = listOf(
            Triple("trackhop_sync_runs_failed_total", "Runs that failed since the server started") { id: String -> counts(env, id).failed.sum() },
            Triple("trackhop_sync_added_total", "Tracks added by the runs since the server started") { id: String -> counts(env, id).added.sum() },
            Triple("trackhop_sync_removed_total", "Tracks removed by the runs since the server started") { id: String -> counts(env, id).removed.sum() },
        )
        for ((name, help, value) in totals) {
            append("# HELP $name $help\n# TYPE $name counter\n")
            for (j in jobs) append("$name{id=\"${esc(j.id)}\",name=\"${esc(j.name)}\"} ${value(j.id)}\n")
        }
        for ((name, help, value) in series) {
            append("# HELP $name $help\n# TYPE $name gauge\n")
            for (j in jobs) {
                val v = value(j, last[j.id]) ?: continue
                append("$name{id=\"${esc(j.id)}\",name=\"${esc(j.name)}\"} $v\n")
            }
        }
    }

    // ------------------------------------------------------------------ webhook

    private val client by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build() }

    /**
     * Tells the webhook a run ended (sync.finished), and, when it failed, sync.failed too for a
     * receiver that only wants failures. Never fails the run: an error goes to the log.
     */
    fun notify(env: ServerEnv, job: SyncJob, report: SyncReport) {
        for (event in listOfNotNull("sync.finished", "sync.failed".takeIf { !report.ok })) post(env, event, buildJsonObject {
            put("event", event)
            put("sync", buildJsonObject { put("id", job.id); put("name", job.name) })
            put("run", run(report))
        })
    }

    /** Tells the webhook a run put tracks on the "Missing on my server" list for the first time. */
    fun notifyWanted(env: ServerEnv, job: SyncJob, added: List<com.xlollx.songport.sync.Wanted.Want>) {
        if (added.isEmpty()) return
        post(env, "wanted.added", buildJsonObject {
            put("event", "wanted.added")
            put("sync", buildJsonObject { put("id", job.id); put("name", job.name) })
            put("count", added.size)
            put("tracks", com.xlollx.songport.sync.Wanted.json(added))
        })
    }

    /** Tells the webhook a multi sync's run went to its end: the totals of its syncs, no track and no account. */
    fun notifyMulti(env: ServerEnv, group: com.xlollx.songport.shared.SharedGroup, t: com.xlollx.songport.sync.SyncLog.Totals) = post(env, "multi.finished", buildJsonObject {
        put("event", "multi.finished")
        put("multi", buildJsonObject { put("id", group.id); put("name", group.name) })
        put("ran", t.ran); put("failed", t.failed); put("added", t.added); put("removed", t.removed); put("notFound", t.notFound); put("ok", t.ok)
    })

    /** Tells the webhook a run started (by hand, by its schedule or by a call). */
    fun notifyStarted(env: ServerEnv, job: SyncJob, scheduled: Boolean) = post(env, "sync.started", buildJsonObject {
        put("event", "sync.started")
        put("sync", buildJsonObject { put("id", job.id); put("name", job.name) })
        put("scheduled", scheduled)
    })

    /** Tells the webhook a full backup ended: how many services, how many failures. */
    fun notifyBackup(env: ServerEnv, services: Int, failures: Int) = post(env, "backup.finished", buildJsonObject {
        put("event", "backup.finished")
        put("services", services)
        put("failures", failures)
        put("ok", failures == 0)
    })

    /** Whether event [name] goes anywhere: an address is set and it is ticked. */
    internal fun wants(env: ServerEnv, name: String): Boolean = env.may(Permissions.API) && webhook(env).isNotEmpty() && name in events(env)

    internal fun post(env: ServerEnv, name: String, event: JsonObject) {
        if (!wants(env, name)) return
        val url = webhook(env)
        val body = event.toString()
        // The address too is read in here: one that is no URL is a line in the log, never a sync that stops.
        runCatching {
            val req = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json").header("User-Agent", "Trackhop")
            env.keyValues(KV)["secret"].orEmpty().takeIf { it.isNotEmpty() }?.let { secret ->
                val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret.toByteArray(), "HmacSHA256")) }
                req.header("X-Trackhop-Signature", "sha256=" + mac.doFinal(body.toByteArray()).joinToString("") { "%02x".format(it) })
            }
            client.sendAsync(req.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.discarding())
        }.onFailure { env.log("api", "webhook: ${it.message}") }
    }
}


/** /api/v1/…: answered before the page's own password, with the API's token instead. */
internal fun Web.api(ex: HttpExchange, method: String, path: List<String>, query: Map<String, String>) {
    fun json(code: Int, e: JsonElement) = send(ex, code, e.toString(), "application/json")
    fun error(code: Int, message: String) = json(code, buildJsonObject { put("error", message) })
    // The calls' description is public: it holds nothing of the user's, and tools read it before a token is made.
    if (path.drop(2) == listOf("openapi.json") && method == "GET") return send(ex, 200, ApiDocs.openApi(version, env.baseUrl).toString(), "application/json")
    // The command line on this machine (LocalKey) gets in without the API being turned on.
    val auth = Api.authOf(ex)
    // A shared playlist's group key opens that group's mailbox and nothing else (GroupMailboxes).
    GroupMailboxes.capabilityOf(auth)?.let { return groupKeyCall(ex, method, path.drop(2), query, it) }
    if (!env.may(Permissions.API)) return error(403, "The API is not turned on for you on this server: ask its admin.")
    // What this caller may do (Scopes.kt): null, everything (the command line's own key).
    var granted: Set<String>? = null
    if (!LocalKey.matches(auth, ex.remoteAddress?.address)) {
        if (!Api.enabled(env)) return error(403, "The API is off: make a token on the page, Tools › API.")
        // The list's own key (Lidarr's Custom List cannot send a token) opens GET /wanted only: authOf gives it for that call alone.
        // The servers' list only: the songs not found everywhere (scope=all) need the token.
        val listOnly = method == "GET" && path.drop(2) == listOf("wanted") && com.xlollx.songport.sync.Wanted.Scope.of(query["scope"]) == com.xlollx.songport.sync.Wanted.Scope.SERVERS &&
            Api.listKeyMatches(env, auth)
        // An assistant signed in with OAuth reaches the API through /mcp only, with its grant's own key (OAuth.kt).
        val grant = oauth.internalGrant(auth)
        when {
            grant != null -> granted = grant.scopes
            Api.authorized(env, auth) -> granted = Api.scopes(env)
            listOnly -> {}
            else -> return error(401, "Send the API token as: Authorization: Bearer <token>")
        }
    }
    val rest = path.drop(2)
    Scopes.refusal(granted, method, rest, query)?.let { return error(403, it) }
    if (rest == listOf("scopes") && method == "GET") return json(200, scopesJson(granted))
    if (apiOAuth(method, rest, { apiJson(ex) }, ::json, ::error)) return
    val running = SyncState.running.value
    val jobs = env.store.data.jobs
    // The release switch: 1.18's calls are unknown until it is on (Features).
    if (Features.hidesCall(method, rest)) return error(404, "Unknown call. See https://trackhop.org/guide/docker#api")
    // Before the channels' calls: "history" is not a channel's id.
    if (apiNotifyHistory(method, rest, { apiJson(ex) }, ::json, ::error)) return
    if (apiDiag(ex, method, rest, query, ::json, ::error)) return
    // The one-click update of a Docker server (UpdaterWeb.kt).
    if (apiUpdater(ex, method, rest, ::json, ::error)) return
    // Multi syncs: one source kept on several targets (ApiMulti.kt).
    if (apiMulti(ex, method, rest, ::json, ::error)) return
    // Radio stations and Shazam as connectors (ApiRadio.kt), before the services' and the syncs' own calls.
    if (apiRadio(ex, method, rest, query, ::json, ::error)) return
    if (apiSyncs(ex, method, rest, query, ::json, ::error)) return
    // The app's features brought here in 2.2 (ApiParity.kt).
    if (apiParity(ex, method, rest, query, ::json, ::error, granted)) return
    if (apiMore(ex, method, rest, query, ::json, ::error)) return
    if (apiPlex(ex, method, rest, query, ::json, ::error)) return
    if (apiWanted(ex, method, rest, query, ::json, ::error)) return
    // The run history behind Tools › Statistics (StatisticsWeb.kt).
    if (apiStatistics(ex, method, rest, query, ::json, ::error)) return
    // The app's logs sent to this server (DeviceLogsWeb.kt).
    if (apiDeviceLogs(ex, method, rest, query, ::json, ::error)) return
    if (apiConcerts(method, rest, query, ::json, ::error)) return
    if (apiSetlists(method, rest, query, ::json, ::error)) return
    if (apiRecords(method, rest, query, ::json, ::error)) return
    if (Features.v2 && apiV2(ex, method, rest, query, ::json, ::error)) return
    if (apiGroups(ex, method, rest, query, ::json, ::error)) return
    if (apiReset(ex, method, rest, ::json, ::error)) return
    when {
        rest == listOf("status") && method == "GET" -> json(200, buildJsonObject {
            put("version", version)
            // What an older version does not know and would not say: a phone asks before it hands such a sync over (HandOver.needsOwnFiles, needsParts).
            put("features", buildJsonArray { add("ownFiles"); add("fileUpdate"); add("parts"); add("edition"); add("followDescription") })
            put("syncs", jobs.size)
            put("running", buildJsonArray { running.keys.forEach { add(it) } })
            put("lastRun", jobs.maxOfOrNull { it.lastRunEpoch } ?: 0)
            // What a restart of Trackhop cut short (a sync run by hand, a long tool): waiting for a retry, never run again by itself.
            put("interrupted", buildJsonArray {
                env.marks.interrupted().forEach { m -> add(buildJsonObject { put("kind", m.kind); put("id", m.id); put("title", m.title); put("started", m.at) }) }
            })
        })
        // A playlist reserved by another device (a phone set to coordinate with this server) before it
        // writes there, for a while it renews as it runs: this server's syncs skip it meanwhile, and a
        // reservation is refused while one of them writes there (TargetLocks).
        rest == listOf("locks") && method == "POST" -> {
            val b = apiJson(ex) ?: return error(400, "Send JSON: {\"target\": \"service|playlist\", \"holder\": \"who\", \"ttl\": seconds}.")
            val target = b.text("target")?.takeIf { '|' in it && it.length <= 500 } ?: return error(400, "\"target\" is the playlist as \"service|playlist\" (spotify|37i9dQZF1DX…).")
            val holder = b.text("holder")?.take(80) ?: return error(400, "\"holder\" says who reserves it, as people should read it (\"Pixel 8\").")
            val ttl = b.number("ttl")?.takeIf { it > 0 }?.let { it * 1000L } ?: TargetLocks.DEFAULT_TTL_MS
            when (val a = TargetLocks.take(target, holder, ttl)) {
                is TargetLocks.Answer.Taken -> json(200, lockJson(a.lease))
                is TargetLocks.Answer.Busy -> {
                    val who = a.holder ?: productName
                    json(409, buildJsonObject { put("error", "Running on $who."); put("target", target); put("holder", who); put("until", a.until) })
                }
            }
        }
        rest.size == 2 && rest[0] == "locks" && method == "PUT" -> {
            val b = apiJson(ex) ?: return error(400, "Send JSON: {\"ttl\": seconds}, or nothing.")
            val ttl = b.number("ttl")?.takeIf { it > 0 }?.let { it * 1000L } ?: TargetLocks.DEFAULT_TTL_MS
            val lease = TargetLocks.renew(rest[1], ttl) ?: return error(404, "No such reservation: it ended (given back or expired). Ask for it again.")
            json(200, lockJson(lease))
        }
        rest.size == 2 && rest[0] == "locks" && method == "DELETE" -> {
            if (!TargetLocks.release(rest[1])) return error(404, "No such reservation: it had ended already.")
            json(200, buildJsonObject { put("released", true) })
        }
        rest == listOf("syncs") && method == "GET" -> {
            val wanted = runCatching { Api.selected(env, query) }.getOrElse { return error(400, it.message ?: "Wrong request.") }
            json(200, JsonArray(wanted.map { Api.job(env, it, it.id in running) }))
        }
        // A group of syncs at once: those with a tag, a label, or the starred ones (turned on only).
        rest == listOf("syncs", "run") && method == "POST" -> {
            if (!Api.grouped(query)) return error(400, "Say which syncs: ?tag=key:value, ?label=… or ?favorite=true (POST /api/v1/syncs/run-all starts them all).")
            val started = runCatching { Api.selected(env, query) }.getOrElse { return error(400, it.message ?: "Wrong request.") }.filter { it.enabled }
            runner.startAll(started)
            json(202, buildJsonObject {
                put("started", started.size)
                put("syncs", buildJsonArray { started.forEach { add(buildJsonObject { put("id", it.id); put("name", it.name) }) } })
            })
        }
        rest == listOf("tags") && method == "GET" -> json(200, buildJsonObject {
            // Every tag key in use, with the values the syncs give it (none for a key used alone).
            Labels.keysInUse(jobs).forEach { k -> put(k, buildJsonArray { Labels.valuesInUse(jobs, k).forEach { add(it) } }) }
        })
        rest == listOf("labels") && method == "GET" -> json(200, Api.labels(env))
        rest == listOf("metrics") && method == "GET" -> send(ex, 200, Api.metrics(env, running.keys), "text/plain; version=0.0.4")
        rest == listOf("config") && method == "GET" -> {
            ex.responseHeaders.add("Content-Disposition", "attachment; filename=\"${com.xlollx.songport.data.ConfigBackup.fileName()}\"")
            sendFile(ex, SetUpFile.plain(env, "$productName $version (API)", history = query["history"] == "true"), "application/json; charset=utf-8")
        }
        rest == listOf("backup") && method == "GET" -> json(200, buildJsonObject {
            put("running", Tasks.running(Backups.TITLE))
            put("lastRun", Backups.lastRun(env))
            put("schedule", env.store.data.settings.backupSchedule.name.lowercase())
        })
        rest == listOf("backup") && method == "POST" -> {
            if (Tasks.running(Backups.TITLE)) return error(409, "A backup is already running.")
            val task = Tasks.start(Backups.TITLE, "/tools/backup", { env.log("backup", it) }, env.owner, env.marks) { t -> Backups.run(env) { t.progress = it } }
            json(202, buildJsonObject { put("task", task.id) })
        }
        rest.size == 2 && rest[0] == "tasks" && method == "GET" -> {
            val t = Tasks.get(rest[1], env.sees) ?: run {
                env.marks.interrupted(RunMarks.TASK, rest[1])?.let { return json(200, interruptedTask(it)) }
                return error(404, "No task with that id (finished tasks are kept for an hour).")
            }
            json(200, buildJsonObject {
                put("id", t.id); put("title", t.title); put("done", t.done); put("progress", t.progress)
                put("error", t.error?.let { JsonPrimitive(it) } ?: JsonNull)
                put("finished", if (t.finishedAt > 0) JsonPrimitive(t.finishedAt) else JsonNull)
            })
        }
        rest == listOf("syncs", "run-all") && method == "POST" -> {
            val started = jobs.filter { it.enabled }
            // A multi sync's syncs run as one batch of their own (Runner.startAll).
            runner.startAll(started)
            json(202, buildJsonObject { put("started", started.size) })
        }
        rest == listOf("syncs", "stop-all") && method == "POST" -> json(200, buildJsonObject { put("stopped", runner.stopAll()) })
        rest == listOf("syncs", "pause-all") && method == "POST" -> json(200, buildJsonObject { put("paused", runner.pauseAll()) })
        rest == listOf("syncs", "resume-all") && method == "POST" -> json(200, buildJsonObject { put("resumed", runner.resumeAll()) })
        rest.size >= 2 && rest[0] == "syncs" -> {
            val job = env.store.job(rest[1]) ?: return error(404, "No sync with that id.")
            when {
                rest.size == 2 && method == "GET" -> json(200, buildJsonObject {
                    // ?fresh=check looks the source up now; otherwise a check starts in the background.
                    if (query["fresh"] == "check" && FreshnessServer.worthChecking(job)) kotlinx.coroutines.runBlocking { FreshnessServer.checkNow(env, job) } else FreshnessServer.refresh(env, listOf(job))
                    Api.job(env, job, job.id in running).forEach { (k, v) -> put(k, v) }
                    // The target's songs it holds for the user's own files: a phone that takes the sync back holds them too.
                    com.xlollx.songport.sync.OwnFiles.held(env.store, job.id).takeIf { it.isNotEmpty() }?.let { ids -> put("ownFilesHeld", buildJsonArray { ids.forEach { add(it) } }) }
                    put("runs", JsonArray(env.store.data.reports.filter { it.jobId == job.id }.take(20).map { Api.run(it, tracks = false) }))
                })
                rest.size == 3 && (rest[2] == "enable" || rest[2] == "disable") && method == "POST" -> {
                    enablePair(job, rest[2] == "enable")
                    json(200, Api.job(env, env.store.job(job.id) ?: job, job.id in running))
                }
                rest.size == 3 && rest[2] == "run" && method == "POST" -> {
                    val already = job.id in running
                    // After a run stopped by the target's size check: the caller says the smaller target is real.
                    // Or after a big change whose copy of the destination could not be made: it goes ahead without one.
                    if (query["anyway"] == "true") Api.confirmAnyway(env, job)
                    // Removals a run holds back (a quarter or more of the target): confirmed for this run, as
                    // the app's preview does. true confirms what the preview shows now; a list of track
                    // ids (the preview's toRemove) only those, so nothing unseen goes.
                    val b = apiJson(ex) ?: JsonObject(emptyMap())
                    val ids = (b["confirmRemovals"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    val confirm = ids == null && (b.flag("confirmRemovals") ?: (query["confirmRemovals"] == "true"))
                    if (already && (confirm || ids != null)) return error(409, "${job.name} is running: confirm the removals when it has ended.")
                    if (ids != null) env.store.confirmRemovals(job.id, ids)
                    // The last run's not found searched again (#103): the server may have them since its last scan.
                    val retry = b.flag("retryNotFound") ?: (query["retryNotFound"] == "true")
                    if (already && retry) return error(409, "${job.name} is running: search its not found again when it has ended.")
                    val retried = if (retry) env.store.forgetLastMisses(job) else 0
                    // Asked for right after a result came, while that run still closes: it starts as that one is over.
                    val started = runner.start(job, confirmRemovals = confirm)
                    json(202, buildJsonObject { put("started", started); put("running", true); if (confirm || ids != null) put("removalsConfirmed", true); if (retry) put("retriedNotFound", retried) })
                }
                else -> error(404, "Unknown call.")
            }
        }
        rest == listOf("notifications") && method == "GET" -> json(200, JsonArray(Notify.channels(env).map { Notify.shown(it) }))
        rest.size == 3 && rest[0] == "notifications" && rest[2] == "test" && method == "POST" -> {
            val c = Notify.channel(env, rest[1]) ?: return error(404, "No notification channel with that id.")
            val failed = Notify.test(c)
            env.log("notify", "test to ${c.name} (${c.kind.label}): ${failed ?: "sent"}")
            if (failed != null) return error(502, "${c.name}: $failed")
            json(200, buildJsonObject { put("sent", true); put("channel", Notify.shown(c)) })
        }
        rest.size == 2 && rest[0] == "runs" && method == "GET" -> {
            val report = env.store.data.reports.firstOrNull { it.id == rest[1] } ?: return error(404, "No run with that id.")
            // What its playlist was before it, to go back to (RunUndoWeb.kt).
            json(200, JsonObject(Api.run(report) + ("before" to beforeJson(report))))
        }
        rest.size >= 3 && rest[0] == "services" -> ApiPlaylists.handle(this, ex, method, query["folders"] in setOf("1", "true"), rest, ::json, ::error)
        // "Which service?": every service this server offers, with its category and other names; ?q= searches, ?category= narrows.
        rest == listOf("catalog") && method == "GET" -> json(200, catalogJson(env, query["q"], query["category"]))
        rest == listOf("services") && method == "GET" -> {
            // The Services page's search and chips: q= words, kind= all, official, web or connected.
            val chip = ServicesFilter.chip(query["kind"]) ?: return error(400, "\"kind\" is all, official, web or connected.")
            json(200, JsonArray(ServicesFilter.shown(env, Providers.connectors(), query["q"].orEmpty(), chip).map { p ->
            buildJsonObject {
                put("web", ServicesFilter.web(p))
                put("id", p.id); put("name", p.label(env))
                // Which service, and which of its accounts ("" the main one, "2", "3"… the others): id is "jellyfin@2".
                put("serviceId", p.serviceId); put("slot", p.slot)
                put("connected", !p.requiresAuth || p.isConnected(env))
                put("account", p.accountName(env)?.let { JsonPrimitive(it) } ?: JsonNull)
                // A radio connector's station and stream, how many syncs come through it or Shazam.
                connectorExtras(p)?.forEach { (k, v) -> put(k, v) }
            }
        }))
        }
        rest == listOf("files") && method == "GET" -> json(200, JsonArray(csvFiles().map { JsonPrimitive(it.name) }))
        rest.size == 2 && rest[0] == "files" && (method == "POST" || method == "PUT") -> {
            // A playlist file in the body (CSV, M3U, XSPF, JSPF, WPL/ZPL, iTunes XML, rekordbox XML, JSON, plain text), named by the path.
            // It goes to disk first (#67), then is read a piece at a time: a file can be any size, whatever its format.
            val dir = LibraryUploads.dir(env)
            val tmp = java.io.File.createTempFile("api-", ".part", dir.also { LibraryUploads.budget(it) })
            try {
                val budget = LibraryUploads.budget(dir)
                val copied = runCatching { tmp.outputStream().buffered().use { out -> copyAtMost(ex.requestBody, out, budget) } }
                    .getOrElse { return error(400, "The file did not arrive whole: try again.") }
                if (copied > budget) return error(413, "This file is too big for the space left here.")
                // ?update=<playlist> (#267): the songs of a File playlist that is here, replaced by this file's.
                query["update"]?.let { return apiFileUpdate(it, rest[1], tmp, query, ::json, ::error) }
                if (LibraryUploads.isLibrary(tmp)) {
                    val lib = runCatching { LibraryUploads.readLibrary(tmp, env.text("liked_songs")) }.getOrElse { return error(400, it.message ?: "Could not read the library.") }
                    // ?playlists=A,B picks by name; ?whole=true adds the library as one file; neither: all of the person's own playlists.
                    // ?genre=…&year=1990-1999&rating=4&mostPlayed=100&playedAtLeast=10&addedMonths=12&artist=…&bpm=120-130 (#92) make one playlist
                    // of the songs that pass (&name= names it, &preview=true only counts): given alone, they add that playlist and no other.
                    val names = query["playlists"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                    val filter = try {
                        com.xlollx.songport.sync.LibraryFilter.parse(query["genre"], query["year"], query["rating"], query["mostPlayed"], query["playedAtLeast"], query["addedMonths"], query["artist"], query["bpm"])
                    } catch (e: IllegalArgumentException) { return error(400, e.message ?: "Bad filter.") }
                    if (query["preview"] == "true") {
                        if (filter.isEmpty) return error(400, "Give at least one filter: genre, year, rating, mostPlayed, playedAtLeast, addedMonths, artist or bpm.")
                        val (n, examples) = lib.preview(filter, 5)
                        return json(200, buildJsonObject {
                            put("matches", n); put("name", filter.suggestedName())
                            put("examples", JsonArray(examples.map { JsonPrimitive(it) }))
                        })
                    }
                    val filtered = if (filter.isEmpty) null else (query["name"]?.trim()?.takeIf { it.isNotEmpty() } ?: filter.suggestedName()) to filter
                    val whole = query["whole"] == "true" || (filtered == null && !lib.worthPicking)
                    val picked = when {
                        !lib.worthPicking -> emptyList()
                        names.isNotEmpty() -> lib.choices.filter { it.name in names }.also { found ->
                            (names - found.map { it.name }.toSet()).firstOrNull()?.let { return error(404, "No playlist called \"$it\" in the library.") }
                        }
                        query["whole"] == "true" || filtered != null -> emptyList()
                        else -> lib.choices.filter { it.kind == com.xlollx.songport.sync.ItunesLibrary.Kind.USER }
                    }
                    val added = LibraryUploads.add(env, lib, rest[1], picked, whole, filters = listOfNotNull(filtered))
                    val n = added.sumOf { it.second }
                    if (n == 0) return error(400, "No tracks found in the file.")
                    env.log("files", "imported ${rest[1]} through the API: ${added.size} files, $n tracks")
                    return json(201, buildJsonObject {
                        put("tracks", n)
                        put("files", JsonArray(added.map { (name, count) -> buildJsonObject { put("name", "$name.csv"); put("tracks", count) } }))
                        leftOutJson(lib.leftOutWhy)?.let { put("leftOut", it) }
                    })
                }
                var leftOut = com.xlollx.songport.sync.ItunesLibrary.LeftOut()
                val n = runCatching { tmp.inputStream().use { com.xlollx.songport.providers.LocalFilesProvider.importStream(env, rest[1], com.xlollx.songport.sync.PlaylistFiles.reader(it), onLeftOut = { l -> leftOut = l }).trackCount } }
                    .getOrElse { return error(400, it.message ?: "Could not read the file.") }
                if (n == 0) return error(400, "No tracks found in the file.")
                env.log("files", "imported ${rest[1]} through the API: $n tracks")
                json(201, buildJsonObject { put("tracks", n); leftOutJson(leftOut)?.let { put("leftOut", it) } })
            } finally { tmp.delete() }
        }
        rest.size == 2 && rest[0] == "files" && method == "GET" -> {
            val f = csvFiles().firstOrNull { it.name == rest[1] } ?: return error(404, "No such file.")
            val format = ExportFormat.of(query["format"])
            val text = if (format == ExportFormat.CSV) f.readText() else format.render(env, f.nameWithoutExtension, com.xlollx.songport.sync.CsvCodec.parse(f.readText()))
            send(ex, 200, text, format.mime)
        }
        rest == listOf("lyrics") && (method == "GET" || method == "POST") -> {
            if (edition != Html.Edition.SERVER || !env.may(Permissions.ADMIN)) return error(403, "Lyrics are for whoever runs the Docker server.")
            val root = Lyrics.musicDir ?: return error(409, "No music folder: mount it and set SONGPORT_MUSIC (see the guide, Lyrics).")
            if (method == "GET") return json(200, buildJsonObject {
                put("folder", root.path)
                put("running", Tasks.running(Lyrics.TITLE))
                put("weekly", Lyrics.weekly(env))
                put("lastRun", Lyrics.lastRun(env)?.let { s ->
                    buildJsonObject {
                        put("at", s.at); put("files", s.files); put("saved", s.saved); put("synced", s.synced); put("plain", s.plain)
                        put("hadLyrics", s.had); put("instrumental", s.instrumental); put("notFound", s.missing); put("unreadable", s.unreadable)
                    }
                } ?: JsonNull)
            })
            if (Tasks.running(Lyrics.TITLE)) return error(409, "Lyrics are already being looked for.")
            val folder = query["folder"].orEmpty()
            if (Lyrics.target(root, folder) == null) return error(400, "$folder is not a folder of the library.")
            val options = Lyrics.Options(folder, syncedOnly = query["synced"] == "true", retryMissing = query["retry"] == "true")
            val task = Tasks.start(Lyrics.TITLE, "/tools/lyrics", { env.log("lyrics", it) }, env.owner, env.marks) { t -> lyricsResult(Lyrics.run(env, options) { t.progress = it }) }
            json(202, buildJsonObject { put("task", task.id) })
        }
        else -> error(404, "Unknown call. See https://trackhop.org/guide/docker#api")
    }
}

/** What an import left out of a library, by why (#103): {"total", "radio", "cloud", "podcasts", "videos", "text"}; null for none. */
internal fun leftOutJson(l: com.xlollx.songport.sync.ItunesLibrary.LeftOut): JsonObject? = if (l.total == 0) null else buildJsonObject {
    put("total", l.total); put("radio", l.radio); put("cloud", l.cloud); put("podcasts", l.podcasts); put("videos", l.videos)
    put("text", l.text())
}

private fun lockJson(l: TargetLocks.Lease) = buildJsonObject {
    put("id", l.id); put("target", l.target); put("holder", l.holder); put("until", l.until)
}

private val WEBHOOK_EVENT_NAMES get() = mapOf(
    "sync.started" to tx("web_a_sync_starts"), "sync.finished" to tx("web_a_sync_ends"), "sync.failed" to tx("web_a_sync_fails"), "backup.finished" to tx("web_a_full_backup_ends"),
    "wanted.added" to tx("web_new_tracks_are_missing_on_your"), "multi.finished" to tx("web_a_multi_syncs_run_ends_its"),
    WebhookNews.SIGNIN to tx("web_event_signin_expired"), WebhookNews.HELD to tx("web_event_removals_held"), WebhookNews.NOT_FOUND to tx("web_event_songs_notfound"),
)

/** Tools › API: the token (made, shown once, revoked) and the webhook. */
internal fun Web.apiPage(r: Web.Req) {
    if (!env.may(Permissions.API)) return send(r.ex, 403, page("API", NOT_ALLOWED))
    var shown: String? = null
    if (r.method == "POST") {
        oauthAction(r)?.let { return redirect(r.ex, it) }
        when (r.form["action"]) {
            "token" -> {
                if (!ownerHere(r)) return redirect(r.ex, "/tools/api?err=${q(LocalOwner.NEEDED)}")
                // What it may do (Scopes.kt): everything unless narrowed here; an older form without the choice, everything.
                shown = Api.newToken(env, if (r.form.containsKey("preset")) chosenScopes(r.form, r.rawForm) else null)
            }
            "token-scopes" -> {
                if (!ownerHere(r)) return redirect(r.ex, "/tools/api?err=${q(LocalOwner.NEEDED)}")
                Api.setScopes(env, chosenScopes(r.form, r.rawForm))
                return redirect(r.ex, "/tools/api?ok=${q(tx("web_saved_the_token_may_now_do", Scopes.format(Api.scopes(env)).replace(" ", ", ")))}")
            }
            "revoke" -> {
                Api.revoke(env)
                // The assistants signed in reach Trackhop through the API: they go with it.
                oauth.revokeAll()
                return redirect(r.ex, "/tools/api?ok=${q(tx("web_the_api_is_off"))}")
            }
            "webhook" -> {
                val url = r.form["url"].orEmpty().trim()
                if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) return redirect(r.ex, "/tools/api?err=${q(tx("web_lidarr_url_scheme"))}")
                internalAddressProblem(url)?.let { return redirect(r.ex, "/tools/api?err=${q(it)}") }
                // The events' boxes are on the form only from this version: an older form leaves them as they were.
                val events = if (r.form["ev"] == "1") r.rawForm.filter { it.first == "event" }.map { it.second }.toSet() else null
                Api.setWebhook(env, url, r.form["secret"]?.trim().orEmpty().ifEmpty { if (r.form["clearsecret"] != null) "" else null }, events)
                return redirect(r.ex, "/tools/api?ok=${q(tx("web_lidarr_saved"))}")
            }
        }
    }
    val body = StringBuilder(notice(r))
    body.append("""<div class="card"><p>${th("web_other_tools_home_assistant_n8n_node", h(env.baseUrl), """<a href="https://trackhop.org/guide/docker#api">""")} · <a href="/api/v1/openapi.json">${th("web_openapi_description")}</a> · <a href="/tools/api/recipes">${th("web_recipes_scripts_to_copy")}</a></p>""")
    if (shown != null) {
        body.append("""<div class="card ok">${th("web_your_token_copy_it_now_it")}<pre>${h(shown)}</pre><span class="muted">${th("web_send_it_as_authorization_bearer")}</span></div>""")
    }
    body.append(if (Api.enabled(env)) """<p class="ok">${th("web_the_api_is_on_the_token")} ${h(if (Scopes.full(Api.scopes(env))) "everything" else Scopes.format(Api.scopes(env)).replace(" ", ", "))}.</p>""" else """<p class="muted">${th("web_the_api_is_off_until_you")}</p>""")
    val enabled = Api.enabled(env)
    body.append("""<form method="post" action="/tools/api"${if (enabled) " onsubmit=\"return confirm('${h(Html.js(tx("web_token_stops_make_new")))}')\"" else ""}><input type="hidden" name="action" value="token">""" +
        scopeChooser(Scopes.EVERYTHING, Scopes.EVERYTHING, "t") + """<div class="actions"><button>${if (enabled) th("web_make_a_new_token") else th("web_make_a_token")}</button></div></form>""")
    if (enabled) {
        body.append("""<details><summary>${th("web_change_what_the_current_token_may")}</summary><form method="post" action="/tools/api"><input type="hidden" name="action" value="token-scopes">""" +
            scopeChooser(Scopes.EVERYTHING, Api.scopes(env), "c") + """<p><button class="secondary">${th("web_lidarr_save")}</button></p></form></details>""")
        body.append("<div class=\"actions\">" + Html.postButton("/tools/api", tx("web_turn_the_api_off"), "danger", fields = mapOf("action" to "revoke"), confirm = tx("web_turn_the_api_off_the_token")) + "</div>")
    }
    body.append("</div>")
    body.append(oauthCard(r))
    body.append(
        """<form method="post" action="/tools/api" class="card"><input type="hidden" name="action" value="webhook"><h3>${th("web_webhook")}</h3>
<p class="muted">${th("web_when_something_below_happens")}</p>
<label>${th("capture_site_address")}</label><input type="text" name="url" value="${h(Api.webhook(env))}" placeholder="https://homeassistant.local:8123/api/webhook/trackhop">
${savedSecretField(tx("web_secret"), tx("web_secret_optional"), "secret", Api.hasSecret(env), "off")}
<input type="hidden" name="ev" value="1"><fieldset><legend>${th("web_tell_it_when")}</legend>${Api.EVENTS.joinToString("") { e -> """<label class="check"><input type="checkbox" name="event" value="$e"${if (e in Api.events(env)) " checked" else ""}> ${h(WEBHOOK_EVENT_NAMES[e].orEmpty())} <code>$e</code></label>""" }}</fieldset>
<p><button class="secondary">${th("web_lidarr_save")}</button></p></form>""",
    )
    send(r.ex, 200, page("API", body.toString()))
}

/** Copies at most [max] + 1 bytes of [inp] to [out]: the count says whether it went over. */
internal fun copyAtMost(inp: java.io.InputStream, out: java.io.OutputStream, max: Long): Long {
    val buf = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val n = inp.read(buf)
        if (n < 0) return total
        total += n
        if (total > max) return total
        out.write(buf, 0, n)
    }
}
