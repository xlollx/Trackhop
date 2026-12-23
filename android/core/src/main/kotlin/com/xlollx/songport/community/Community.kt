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
import java.time.LocalDate

/**
 * The plugin "Trackhop Community" (docs-dev/community-plugin.md): its one function, "Report a problem", for
 * the app, Desktop and Docker. Built into Trackhop, off and out of sight until the person adds it.
 *
 * Every call to the database here answers a tap: [send] on "Approve and send", [answer] on opening that
 * report, [delete] on "Delete". Nothing is queued and nothing is tried again. The only thing read without a
 * tap is the status file, with the plugin list once a day ([refreshStatus]).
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
    private val status = CommunityStatus(File(dir, "status.json"), { CommunityNet() }, clock)

    /** Added by the person and not switched off (by them or by the signed list): only then its buttons exist. */
    val active: Boolean get() = offered && store.get(ID)?.allows(Capability.REPORT) == true && allowed()

    /** Whether reports are taken now, as the last status file says. No request: it is asked while a screen is drawn. */
    val open: Boolean get() = active && status.on()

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
        /** The database refused the text. */
        object Refused : Sent()
        /** It had left and no answer came: it may have arrived, and without its code it cannot be deleted from here. */
        object Unknown : Sent()
    }

    /** Sends [built], the very text that was shown, and [note] as its field shows it, after its label. Called by the "Approve and send" button and nothing else. */
    suspend fun send(built: ReportText.Built, note: String?): Sent {
        if (!open) return Sent.Unavailable
        // Once started it goes to its end, with its code and key kept, even if the page is closed meanwhile.
        return withContext(NonCancellable) {
            val key = newKey()
            val said = ReportText.noteSent(note)
            val body = buildJsonObject {
                put("report", built.text)
                put("delete_hash", ReportText.sha256(key))
                put("app", built.app)
                put("build", built.build)
                said?.let { put("note", it) }
            }
            when (val r = CommunityNet().call(CommunityNet.SUBMIT, body)) {
                CommunityNet.Reply.Offline -> Sent.Offline
                CommunityNet.Reply.Unavailable -> Sent.Unavailable
                CommunityNet.Reply.Unknown -> Sent.Unknown
                is CommunityNet.Reply.Answer -> when {
                    r.body.flag("ok") == true -> {
                        val code = r.body.text("code")?.takeIf(ReportText.CODE::matches) ?: return@withContext Sent.Unknown
                        val expires = r.body.text("expires")?.takeIf { DAY.matches(it) && runCatching { LocalDate.parse(it) }.isSuccess } ?: return@withContext Sent.Unknown
                        val kept = SentReport(code, clock(), expires, built.text, said, identical = r.body.text("sha256") == built.sha256)
                        history.add(kept, key)
                        Sent.Ok(kept)
                    }
                    r.body.text("why") == "busy" -> Sent.Busy
                    r.body.text("why") == "invalid" -> Sent.Refused
                    r.body.text("why") == "closed" -> Sent.Unavailable
                    else -> Sent.Unknown
                }
            }
        }
    }

    // ------------------------------------------------------------------ deleting

    enum class Deleted { DONE, /** It was not there any more. */ GONE, OFFLINE, FAILED }

    /** Deletes the report [code] from the database, then from here. Works while reports are closed and while the plugin is off. */
    suspend fun delete(code: String): Deleted = withContext(NonCancellable) {
        val key = history.key(code) ?: return@withContext Deleted.GONE.also { history.forget(code) }
        when (val r = CommunityNet().call(CommunityNet.DELETE, pair(code, key))) {
            CommunityNet.Reply.Offline -> Deleted.OFFLINE
            CommunityNet.Reply.Unavailable, CommunityNet.Reply.Unknown -> Deleted.FAILED
            is CommunityNet.Reply.Answer -> when {
                r.body.flag("deleted") == true -> Deleted.DONE.also { history.forget(code) }
                // "false" is also what an error in there says: gone only when it is not found either.
                (CommunityNet().call(CommunityNet.STATUS, pair(code, key)) as? CommunityNet.Reply.Answer)?.body?.flag("found") == false -> Deleted.GONE.also { history.forget(code) }
                else -> Deleted.FAILED
            }
        }
    }

    /** Before the plugin goes, when the person asks for it: every report still there. Returns how many could not be deleted. */
    suspend fun deleteAll(): Int = history.all().count { delete(it.code).let { d -> d == Deleted.OFFLINE || d == Deleted.FAILED } }

    // ------------------------------------------------------------------ the answer

    /**
     * The report [code] with the developer's answer, for the page the person opened. Asked for at most once every
     * [ANSWER_EVERY_MS], never in the background. A call that fails leaves what was known ([Read.fresh] false).
     */
    suspend fun answer(code: String): Read? {
        val r = history.get(code) ?: return null
        if (r.gone || clock() - r.checkedAt in 0 until ANSWER_EVERY_MS) return Read(r, true)
        val key = history.key(code) ?: return Read(r, false)
        val body = (CommunityNet().call(CommunityNet.STATUS, pair(code, key)) as? CommunityNet.Reply.Answer)?.body ?: return Read(r, false)
        val next = when (body.flag("found")) {
            true -> history.update(code) { it.copy(answer = readAnswer(body), checkedAt = clock()) }
            false -> history.update(code) { it.copy(gone = true, checkedAt = clock()) }
            null -> return Read(r, false)
        }
        return next?.let { Read(it, true) }
    }

    class Read(val report: SentReport, val fresh: Boolean)

    private fun pair(code: String, key: String) = buildJsonObject { put("code", code); put("delete_key", key) }

    companion object {
        const val ID = "org.trackhop.community"
        const val ANSWER_EVERY_MS = 6 * 3_600_000L
        private val DAY = Regex("""\d{4}-\d\d-\d\d""")
        private val VERSION = Regex("""\d{1,3}\.\d{1,3}(\.\d{1,3})?""")
        private val random = SecureRandom()

        /** Whether this build shows the plugin at all: plugins are switched on and the database's address is a real one. */
        val offered: Boolean get() = PluginsSwitch.shown && CommunityServer.target.configured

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
