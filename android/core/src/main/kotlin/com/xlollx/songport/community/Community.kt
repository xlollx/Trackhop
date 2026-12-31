package com.xlollx.songport.community

import com.xlollx.songport.platform.Env
import com.xlollx.songport.plugins.Capability
import com.xlollx.songport.plugins.PluginStore
import com.xlollx.songport.plugins.PluginsSwitch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * The plugin "Trackhop Community" (docs-dev/community-plugin.md): its one function, "Report a problem", for
 * the app, Desktop and Docker. Built into Trackhop, off and out of sight until the person adds it.
 *
 * Every call to the database here answers a tap: [send] on "Approve and send", [answer] on opening that
 * report, [delete] on "Delete". Nothing is queued and nothing is tried again. The only thing read without a
 * tap is the status file, with the plugin list once a day ([refreshStatus]).
 *
 * The key of a report is on this device before the report leaves ([SentReport.pending]): whatever happens to the
 * answer, or to Trackhop itself, that report can be found and deleted with it.
 */
class Community(
    private val env: Env,
    private val store: PluginStore,
    /** False where the log is about more people than the one who sends it (a server several people use): then nothing can be sent, and what was sent can still be read and deleted. */
    private val allowed: () -> Boolean = { true },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val dir = File(store.dir, ID)
    private val history = CommunityHistory(dir, env.tokens, clock)
    private val day = CommunityDay(File(dir, "today"), clock)
    private val status = CommunityStatus(File(dir, "status.json"), { CommunityNet() }, clock)

    /** Added by the person and not switched off (by them or by the signed list): only then its buttons exist. */
    val active: Boolean get() = offered && store.get(ID)?.allows(Capability.REPORT) == true && allowed()

    /** Whether reports are taken now, as the last status file says. No request: it is asked while a screen is drawn. */
    val open: Boolean get() = active && status.on()

    /** Whether as many reports as a day takes left from here today ([CommunityDay]): asked before the person writes one. */
    val dayFull: Boolean get() = day.full

    /** Reads the status file: with the daily refresh of the plugin list, when the plugin is added, and on opening the page while [open] is false. */
    suspend fun refreshStatus(): Boolean = active && status.refresh()

    /** The reports sent from here, newest first. */
    fun sent(): List<SentReport> = if (active || store.get(ID) != null) history.all() else emptyList()

    fun report(code: String): SentReport? = history.get(code)

    /** The report [code] with the answer as it was last read, without asking anybody. */
    fun known(code: String): Read? = history.get(code)?.let { Read(it, true) }

    // ------------------------------------------------------------------ sending

    sealed class Sent {
        class Ok(val report: SentReport) : Sent()
        /** Nothing left this device. */
        object Offline : Sent()
        /** The database cannot be reached or does not take reports now; nothing was kept there. */
        object Unavailable : Sent()
        /** The reports of today are all used up. */
        object Busy : Sent()
        /** As many as a day takes left from here already ([dayFull]): nothing left. */
        object DayFull : Sent()
        /** The database refused the text. */
        object Refused : Sent()
        /** Its key could not be written here (the storage is full): nothing left. */
        object NotKept : Sent()
        /** It had left and no answer came: it may have arrived. [report] is [SentReport.pending]: [answer] looks for it, [delete] withdraws it. */
        class Unknown(val report: SentReport) : Sent()
    }

    /** Sends [built], the very text that was shown, and [note] as its field shows it, after its label. Called by the "Approve and send" button and nothing else. */
    suspend fun send(built: ReportText.Built, note: String?): Sent {
        if (!open) return Sent.Unavailable
        // Once started it goes to its end, with its code and key kept, even if the page is closed meanwhile.
        return withContext(NonCancellable) {
            // Counted before it leaves, as its key is kept: one that may have arrived counts, whatever happens here.
            val counted = runCatching { day.take() }.getOrElse { return@withContext Sent.NotKept } ?: return@withContext Sent.DayFull
            val key = newKey()
            val said = ReportText.noteSent(note)
            val now = clock()
            // Not known until the answer: a day more than the database keeps it, for a night between the two clocks.
            val lastDay = Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).toLocalDate().plusDays(DAYS + 1)
            val waiting = SentReport(CommunityHistory.localCode(), now, lastDay.toString(), built.text, said, pending = true)
            // Before it leaves, not after: a report nobody here holds the key of could not be found nor deleted.
            if (runCatching { history.add(waiting, key); history.key(waiting.code) == key }.getOrDefault(false).not()) {
                runCatching { history.forget(waiting.code) }
                day.giveBack(counted)
                return@withContext Sent.NotKept
            }
            fun nothingThere(s: Sent): Sent { runCatching { history.forget(waiting.code) }; day.giveBack(counted); return s }
            val body = buildJsonObject {
                put("report", built.text)
                put("delete_hash", ReportText.sha256(key))
                put("app", built.app)
                put("build", built.build)
                said?.let { put("note", it) }
            }
            when (val r = CommunityNet().call(CommunityNet.SUBMIT, body)) {
                CommunityNet.Reply.Offline -> nothingThere(Sent.Offline)
                CommunityNet.Reply.Unavailable -> nothingThere(Sent.Unavailable)
                CommunityNet.Reply.Unknown -> Sent.Unknown(waiting)
                is CommunityNet.Reply.Answer -> when {
                    r.body.flag("ok") == true -> {
                        val kept = arrived(waiting, r.body) ?: return@withContext Sent.Unknown(waiting)
                        // Its code could not be written (the storage filled up meanwhile): the one waiting is still here, with the key that finds it.
                        if (runCatching { history.replace(waiting.code, kept) }.isSuccess) Sent.Ok(kept) else Sent.Unknown(waiting)
                    }
                    r.body.text("why") == "busy" -> nothingThere(Sent.Busy)
                    r.body.text("why") == "invalid" -> nothingThere(Sent.Refused)
                    r.body.text("why") == "closed" -> nothingThere(Sent.Unavailable)
                    else -> Sent.Unknown(waiting)
                }
            }
        }
    }

    // ------------------------------------------------------------------ deleting

    enum class Deleted {
        DONE, /** It was not there any more. */ GONE, OFFLINE, FAILED,
        /** Of a [SentReport.pending] one: it is not there, and it could still arrive ([LATE_MS]). It stays here, with its key. */ NOT_YET,
        /** Of a [SentReport.pending] one: it never arrived. */ NEVER_ARRIVED,
    }

    /** The database's code and the day of [waiting], as the answer to the sending or to a question with its key says them; null when they are not such. */
    private fun arrived(waiting: SentReport, o: JsonObject): SentReport? {
        val code = o.text("code")?.takeIf(ReportText.CODE::matches) ?: return null
        val expires = o.text("expires")?.takeIf { DAY.matches(it) && runCatching { LocalDate.parse(it) }.isSuccess } ?: return null
        return waiting.copy(code = code, expires = expires, identical = o.text("sha256") == ReportText.sha256(waiting.text), pending = false, gone = false, checkedAt = 0)
    }

    /** Whether [r], not found, can still arrive: a request cut on its way may be read there some time later. */
    private fun late(r: SentReport) = clock() - r.sentAt < LATE_MS

    /** Deletes the report [code] from the database, then from here. Works while reports are closed and while the plugin is off. */
    suspend fun delete(code: String): Deleted = withContext(NonCancellable) {
        val here = history.get(code) ?: return@withContext Deleted.GONE.also { history.forget(code) }
        // Without its key nobody can ask, and nothing says that it is gone: it stays in the list.
        val key = history.key(code) ?: return@withContext Deleted.FAILED
        val waiting = here.takeIf { it.pending }
        when (val r = CommunityNet().call(CommunityNet.DELETE, pair(code, key, waiting))) {
            CommunityNet.Reply.Offline -> Deleted.OFFLINE
            CommunityNet.Reply.Unavailable, CommunityNet.Reply.Unknown -> Deleted.FAILED
            is CommunityNet.Reply.Answer -> when {
                r.body.flag("deleted") == true -> Deleted.DONE.also { history.forget(code) }
                // "false" is also what an error in there says: gone only when it is not found either.
                (CommunityNet().call(CommunityNet.STATUS, pair(code, key, waiting)) as? CommunityNet.Reply.Answer)?.body?.flag("found") == false -> when {
                    waiting == null -> Deleted.GONE.also { history.forget(code) }
                    late(waiting) -> Deleted.NOT_YET
                    else -> Deleted.NEVER_ARRIVED.also { history.forget(code) }
                }
                else -> Deleted.FAILED
            }
        }
    }

    /** Before the plugin goes, when the person asks for it: every report still there. Returns how many could not be deleted. */
    suspend fun deleteAll(): Int = history.all().count { delete(it.code) in setOf(Deleted.OFFLINE, Deleted.FAILED, Deleted.NOT_YET) }

    // ------------------------------------------------------------------ the answer

    /**
     * The report [code] with the developer's answer, for the page the person opened. Asked for at most once every
     * [ANSWER_EVERY_MS], never in the background. A call that fails leaves what was known ([Read.fresh] false).
     *
     * One whose answer to the sending never came ([SentReport.pending]) is looked for with its key alone, at every
     * request: found, the report that comes back has its code; not found, it stays as it is for [LATE_MS] and then is
     * [SentReport.gone]: it never arrived.
     */
    suspend fun answer(code: String): Read? {
        val r = history.get(code) ?: return null
        if (r.gone || !r.pending && clock() - r.checkedAt in 0 until ANSWER_EVERY_MS) return Read(r, true)
        val key = history.key(code) ?: return Read(r, false)
        val body = (CommunityNet().call(CommunityNet.STATUS, pair(code, key, r)) as? CommunityNet.Reply.Answer)?.body ?: return Read(r, false)
        if (r.pending) return when (body.flag("found")) {
            true -> arrived(r, body)?.copy(answer = readAnswer(body), checkedAt = clock())?.let { found -> if (withContext(NonCancellable) { runCatching { history.replace(code, found) }.isSuccess }) Read(found, true) else null } ?: Read(r, false)
            false -> history.update(code) { it.copy(gone = !late(it), checkedAt = clock()) }?.let { Read(it, true) }
            null -> Read(r, false)
        }
        val next = when (body.flag("found")) {
            true -> history.update(code) { it.copy(answer = readAnswer(body), checkedAt = clock()) }
            false -> history.update(code) { it.copy(gone = true, checkedAt = clock()) }
            null -> return Read(r, false)
        }
        return next?.let { Read(it, true) }
    }

    class Read(val report: SentReport, val fresh: Boolean)

    /** What a question about one report carries. The name of a [SentReport.pending] one is ours alone: the key goes with an empty code. */
    private fun pair(code: String, key: String, r: SentReport?) = buildJsonObject { put("code", if (r?.pending == true) "" else code); put("delete_key", key) }

    companion object {
        const val ID = "org.trackhop.community"
        const val ANSWER_EVERY_MS = 6 * 3_600_000L
        /** For how long a report that is not found may still arrive. */
        const val LATE_MS = 10 * 60_000L
        /** How long the database keeps a report (`report_days` of schema.sql). */
        private const val DAYS = 30L
        private val DAY = Regex("""\d{4}-\d\d-\d\d""")
        private val VERSION = Regex("""\d{1,3}\.\d{1,3}(\.\d{1,3})?""")
        private val random = SecureRandom()

        /** False in a store's build until the store's own form about data says that reports can be sent (SongportApp sets it at the start). */
        @Volatile var declared = true

        /** Whether this build shows the plugin at all: plugins are switched on, reports are [declared] and the database's address is a real one. */
        val offered: Boolean get() = PluginsSwitch.shown && declared && CommunityServer.target.configured

        /** 128 random bits. It never leaves this device but to delete the report or to read its answer. */
        private fun newKey(): String = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }

        /** Only what is in the closed lists: a word that is not is a state "of a newer Trackhop", and nothing the database says is ever shown as it is. */
        internal fun readAnswer(o: JsonObject): CommunityAnswer {
            val state = o.text("state")
            return CommunityAnswer(
                CommunityAnswer.State.entries.firstOrNull { it.key == state && it.key.isNotEmpty() } ?: CommunityAnswer.State.NEWER,
                fixedIn = o.text("fixed_in")?.takeIf(VERSION::matches),
                question = (o["question"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.takeIf { it in 1..99 },
                on = o.text("answered_on")?.takeIf(DAY::matches),
            )
        }

        private fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        private fun JsonObject.flag(k: String) = (this[k] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
    }
}
