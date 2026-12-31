package com.xlollx.songport.server

import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.providers.MusicProvider
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest

/**
 * The webhook's events that tell a thing once when it happens, not at every sync: a sign-in the
 * service ended ([SIGNIN]), removals that start to wait for a confirmation ([HELD]), songs that are
 * not found for the first time ([NOT_FOUND]). Off until ticked, like every event but the first two.
 *
 * What was told is kept per sync while its event is ticked, and forgotten when it is not. A sync with
 * nothing kept starts from its run before this one, so ticking an event never brings the old news in.
 * No account name, no address and no id that is one goes out.
 */
internal object WebhookNews {
    const val SIGNIN = "signin.expired"
    const val HELD = "removals.held"
    const val NOT_FOUND = "songs.notfound"

    private const val KV = "webhooknews"
    private fun heldKey(job: String) = "held.$job"
    private fun songsKey(job: String) = "songs.$job"

    /** [p]'s service ended its session: called where the "sign in again" notice is, so as often (again only after it worked once more). */
    fun signIn(env: ServerEnv, p: MusicProvider) = Api.post(env, SIGNIN, buildJsonObject {
        put("event", SIGNIN)
        put("service", p.serviceId)
        put("serviceName", p.displayName)
        // Which of several accounts of the service: Trackhop's own id for it, as in GET /services.
        put("account", p.id)
    })

    /** After a run of [job]: what it holds back and did not find, that the runs before it did not. */
    fun afterRun(env: ServerEnv, job: SyncJob, r: SyncReport) {
        // Looked at nothing (unchanged, stopped before its turn, another device at work): nothing is new and nothing is settled.
        if (r.skipped || r.stopped || r.partial) return
        val before by lazy { env.store.data.reports.filter { it.jobId == job.id && it.id != r.id && !it.skipped && !it.stopped && !it.partial }.maxByOrNull { it.startedEpoch } }
        // A run that failed or was cut short says what it saw; what it does not say is not settled.
        val whole = r.ok && !r.unfinished
        val kv = env.keyValues(KV) as JsonKeyValues
        val told = HashMap<String, String?>()

        if (Api.wants(env, HELD)) {
            val was = kv[heldKey(job.id)]?.toIntOrNull() ?: before?.heldBack ?: 0
            if (r.heldBack > was) Api.post(env, HELD, buildJsonObject {
                about(HELD, job, r)
                put("count", r.heldBack)
            })
            // The most that was told, until a whole run holds nothing back: a number going up and down is one happening.
            told[heldKey(job.id)] = (if (whole && r.heldBack == 0) 0 else maxOf(was, r.heldBack)).toString()
        } else told[heldKey(job.id)] = null

        if (Api.wants(env, NOT_FOUND)) {
            val was = kv[songsKey(job.id)]?.split(' ')?.toSet() ?: before?.notFoundTracks.orEmpty().mapTo(HashSet()) { mark(it.id) }
            val now = r.notFoundTracks.associateBy { mark(it.id) }
            val fresh = now.filterKeys { it !in was }.values
            if (fresh.isNotEmpty()) Api.post(env, NOT_FOUND, buildJsonObject {
                about(NOT_FOUND, job, r)
                put("count", fresh.size)
                put("tracks", buildJsonArray {
                    fresh.forEach { t ->
                        add(buildJsonObject {
                            // A song of a feed or of a file may have its address for an id: that can carry a key.
                            if ("://" !in t.id) put("id", t.id)
                            put("artist", t.artistLine); put("title", t.title)
                            if (t.album.isNotBlank()) put("album", t.album)
                            t.isrc?.takeUnless { t.isrcDerived }?.let { put("isrc", JsonPrimitive(it)) }
                        })
                    }
                })
            })
            told[songsKey(job.id)] = (if (whole) now.keys else was + now.keys).joinToString(" ")
        } else told[songsKey(job.id)] = null

        kv.update { all ->
            val jobs = env.store.data.jobs.mapTo(HashSet()) { it.id }
            (all + told.mapValues { it.value ?: GONE }).filter { (k, v) -> v != GONE && k.substringAfter('.') in jobs }
        }
    }

    private fun JsonObjectBuilder.about(event: String, job: SyncJob, r: SyncReport) {
        put("event", event)
        put("sync", buildJsonObject { put("id", job.id); put("name", job.name) })
        // For GET /runs/{run} and its review.
        put("run", r.id)
    }

    private const val GONE = "-"

    /** A song's id, short: a sync can miss thousands. */
    private fun mark(id: String): String =
        MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).take(6).joinToString("") { "%02x".format(it) }
}
