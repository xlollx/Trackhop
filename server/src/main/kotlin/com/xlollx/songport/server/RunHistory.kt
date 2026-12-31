package com.xlollx.songport.server

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.sync.RunsCsv
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.lang.ref.WeakReference
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * What one run did, in the numbers GET /api/v1/metrics gives for a sync's last run and the run
 * history ([RunHistory]) keeps for every run: one definition, so a Grafana dashboard made on the
 * metrics and Tools › Statistics say the same.
 */
internal data class RunNumbers(
    /** trackhop_sync_last_ok: it ended without an error. */
    val ok: Boolean,
    /** trackhop_sync_last_added. */
    val added: Int,
    /** trackhop_sync_last_removed. */
    val removed: Int,
    /** trackhop_sync_last_not_found: the source's tracks it could not find on the target. */
    val notFound: Int,
    /** Matches it left to check in the review. */
    val toReview: Int,
    /** trackhop_sync_source_tracks: the tracks it read in the source (0: it read none). */
    val sourceTracks: Int,
    /** It read and wrote nothing: the source was unchanged, or another device was writing there. */
    val skipped: Boolean,
) {
    companion object {
        fun of(r: SyncReport): RunNumbers =
            RunNumbers(r.ok, r.added, r.removed, r.unmatched.size, r.reviewTracks.size, r.sourceCount, r.skipped)

        /** The numbers of a run from its line of the history ([RunHistory.Entry.of] is the way in): the same as [of] gave for its report. */
        fun of(e: RunHistory.Entry): RunNumbers =
            RunNumbers(e.ok, e.added, e.removed, e.notFound, e.toReview, e.sourceTracks, e.skipped)
    }
}

/**
 * Every sync run of this Trackhop, one short line each, in run-history.json in its data folder (on a
 * shared server each person's own, in their folder): for Tools › Statistics, GET /api/v1/statistics,
 * `trackhop statistics` and the assistants' get_sync_statistics. Nothing of it leaves the server.
 *
 * The syncs' own history (the store's reports) keeps the last runs with their tracks; this one keeps
 * only their numbers ([RunNumbers]), for [KEEP_DAYS] days and at most [MAX_ENTRIES] lines. Skipped
 * runs of a sync one after the other on the same day share one line ([Entry.runs]): a sync run every
 * hour costs a line a day while its source does not change.
 *
 * Written whole or not at all ([AtomicFiles]), as store.json is. When the file is not there yet (the
 * first start with it) the history starts with the runs the store still has; an unreadable file is
 * kept aside ([keepDamaged]) and the history starts again the same way.
 */
class RunHistory internal constructor(
    private val file: File,
    /** The runs the store has, the newest first: where a new history starts. */
    private val seed: () -> List<SyncReport> = { emptyList() },
    /** The days skipped runs are counted in (the server's time zone). */
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val log: (String) -> Unit = {},
) {
    /**
     * One run, or with [runs] > 1 skipped runs of one sync in a row on one day ([started] the first's,
     * [ended] and [id] the last's). Times are epoch milliseconds; the numbers are [RunNumbers]'.
     */
    data class Entry(
        val id: String,
        val sync: String,
        val name: String,
        val started: Long,
        val ended: Long,
        val ok: Boolean,
        val added: Int = 0,
        val removed: Int = 0,
        val notFound: Int = 0,
        val toReview: Int = 0,
        val sourceTracks: Int = 0,
        val skipped: Boolean = false,
        val runs: Int = 1,
        /** Why it failed, cut to [ERROR_CHARS]. */
        val error: String? = null,
        /** It failed or stopped for the connection (no internet, a service out of reach), not because of the service. */
        val network: Boolean = false,
        /** The playlists it read and wrote, as they were then; null in the lines of before 2.6.0. */
        val playlists: RunsCsv.Playlists? = null,
    ) {
        val durationMs: Long get() = (ended - started).coerceAtLeast(0)

        /** The JSON of the file and of the API: [compact] leaves out what is zero or false. */
        fun json(compact: Boolean = false): JsonObject = buildJsonObject {
            put("id", id); put("sync", sync); put("name", name); put("started", started); put("ended", ended); put("ok", ok)
            fun n(k: String, v: Int) { if (!compact || v != 0) put(k, v) }
            n("added", added); n("removed", removed); n("notFound", notFound); n("toReview", toReview); n("sourceTracks", sourceTracks)
            if (!compact || skipped) put("skipped", skipped)
            if (!compact || runs != 1) put("runs", runs)
            if (error != null) put("error", error) else if (!compact) put("error", JsonNull)
            if (!compact || network) put("network", network)
            playlists?.let { put("fromService", it.fromService); put("from", it.from); put("toService", it.toService); put("to", it.to) }
        }

        companion object {
            fun of(r: SyncReport): Entry {
                val n = RunNumbers.of(r)
                return Entry(
                    id = r.id, sync = r.jobId, name = r.jobName, started = r.startedEpoch, ended = r.startedEpoch + r.durationMs.coerceAtLeast(0),
                    ok = n.ok, added = n.added, removed = n.removed, notFound = n.notFound, toReview = n.toReview, sourceTracks = n.sourceTracks,
                    skipped = n.skipped, error = r.error?.let { clip(it) }, network = r.netError != null, playlists = RunsCsv.playlists(r),
                )
            }

            /** One line of the file; null when it lacks what makes it a run (its id, its sync, its start). */
            fun from(o: JsonObject): Entry? {
                fun p(k: String) = o[k] as? JsonPrimitive
                fun s(k: String) = p(k)?.takeIf { it.isString }?.content
                fun n(k: String) = p(k)?.intOrNull?.coerceAtLeast(0) ?: 0
                val id = s("id")?.takeIf { it.isNotEmpty() } ?: return null
                val sync = s("sync")?.takeIf { it.isNotEmpty() } ?: return null
                val started = p("started")?.longOrNull?.takeIf { it > 0 } ?: return null
                val error = s("error")?.let { clip(it) }
                return Entry(
                    id = id, sync = sync, name = s("name").orEmpty(), started = started,
                    ended = (p("ended")?.longOrNull ?: started).coerceAtLeast(started),
                    ok = p("ok")?.booleanOrNull ?: (error == null),
                    added = n("added"), removed = n("removed"), notFound = n("notFound"), toReview = n("toReview"), sourceTracks = n("sourceTracks"),
                    skipped = p("skipped")?.booleanOrNull == true, runs = n("runs").coerceAtLeast(1), error = error,
                    network = p("network")?.booleanOrNull == true,
                    playlists = s("toService")?.takeIf { it.isNotEmpty() }?.let { RunsCsv.Playlists(s("fromService").orEmpty(), s("from").orEmpty(), it, s("to").orEmpty()) },
                )
            }

            private fun clip(s: String) = if (s.length <= ERROR_CHARS) s else s.take(ERROR_CHARS - 1).trimEnd() + "…"
        }
    }

    private val lock = Any()
    private var cache: List<Entry>? = null

    /** Every line kept, the newest first. */
    fun entries(): List<Entry> = synchronized(lock) { load() }

    /** A run that ended (one still running, [SyncReport.partial], waits for its end). */
    fun record(report: SyncReport, now: Long = System.currentTimeMillis()) {
        // Stopped with its multi sync before its turn: it never ran, so it is no run to count.
        if (report.partial || report.stopped) return
        synchronized(lock) {
            val next = prune(insert(load(), Entry.of(report), zone()), now)
            save(next)
        }
    }

    private fun load(): List<Entry> {
        cache?.let { return it }
        var damaged = false
        val read = if (!file.exists()) null else runCatching { parse(file.readText()) }.getOrElse {
            damaged = true
            keepDamaged(file)
            null
        }
        if (read != null) return read.also { cache = it }
        val started = prune(fromStore(), System.currentTimeMillis())
        cache = started
        if (damaged) log("$FILE started again from the ${started.size} runs the syncs' history still has")
        // Written at once: an unreadable file is not kept aside again at the next start.
        runCatching { save(started) }.onFailure { log("$FILE not written: ${it.message}") }
        return started
    }

    private fun fromStore(): List<Entry> {
        val z = zone()
        return seed().filter { !it.partial }.reversed().fold(emptyList()) { list, r -> insert(list, Entry.of(r), z) }
    }

    private fun save(list: List<Entry>) {
        cache = list
        AtomicFiles.write(file, encode(list))
    }

    companion object {
        const val FILE = "run-history.json"
        /** Lines older than this go: a year and a day, so a year's chart is whole. */
        const val KEEP_DAYS = 366
        /** At most this many lines (about 2 MB): the oldest go first. */
        const val MAX_ENTRIES = 10_000
        /** An error is kept up to this length: enough to tell one from another. */
        const val ERROR_CHARS = 300
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val VERSION = 1

        private val open = ConcurrentHashMap<String, RunHistory>()
        /** Whose folder it is now. Weak: a history kept here must not keep all a person has in memory once they are closed ([MultiUser]). */
        private val asked = ConcurrentHashMap<String, WeakReference<ServerEnv>>()

        /** [env]'s history: one per data folder, so each person's on a shared server. */
        fun of(env: ServerEnv): RunHistory {
            val folder = env.dataDir.absolutePath
            if (asked[folder]?.get() !== env) asked[folder] = WeakReference(env)
            fun now() = asked[folder]?.get()
            return open.computeIfAbsent(folder) { RunHistory(File(env.dataDir, FILE), seed = { now()?.store?.data?.reports.orEmpty() }, log = { now()?.log("history", it) }) }
        }

        /**
         * [e] put in [list] (the newest first). The same run again (its id) takes its line's place; a
         * skipped run right after a skipped run of the same sync on the same day joins its line.
         */
        internal fun insert(list: List<Entry>, e: Entry, zone: ZoneId): List<Entry> {
            val same = list.indexOfFirst { it.id == e.id }
            if (same >= 0) {
                val old = list[same]
                return list.toMutableList().also { it[same] = if (old.runs > 1) e.copy(started = old.started, runs = old.runs) else e }
            }
            val last = list.indexOfFirst { it.sync == e.sync }
            val prev = list.getOrNull(last)
            if (e.skipped && prev != null && prev.skipped && e.started >= prev.started && day(prev.started, zone) == day(e.started, zone)) {
                return list.toMutableList().also { it[last] = prev.copy(id = e.id, name = e.name, ended = maxOf(prev.ended, e.ended), runs = prev.runs + e.runs) }
            }
            val at = list.indexOfFirst { it.started <= e.started }.let { if (it < 0) list.size else it }
            return list.toMutableList().also { it.add(at, e) }
        }

        /** Nothing older than [KEEP_DAYS] days, at most [MAX_ENTRIES] lines. */
        internal fun prune(list: List<Entry>, now: Long): List<Entry> {
            val since = now - KEEP_DAYS * DAY_MS
            return list.filter { it.ended >= since }.take(MAX_ENTRIES)
        }

        internal fun encode(list: List<Entry>): String = buildJsonObject {
            put("version", VERSION)
            put("runs", buildJsonArray { list.forEach { add(it.json(compact = true)) } })
        }.toString()

        /** The file's lines; a file that is not this JSON at all throws (it is then kept aside). */
        internal fun parse(text: String): List<Entry> {
            val root = Json.parseToJsonElement(text) as? JsonObject ?: throw IllegalArgumentException("not a JSON object")
            val runs = root["runs"] as? JsonArray ?: throw IllegalArgumentException("no \"runs\"")
            return runs.mapNotNull { (it as? JsonObject)?.let(Entry::from) }.sortedByDescending { it.started }
        }

        private fun day(at: Long, zone: ZoneId) = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    }
}
