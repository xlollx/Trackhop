package com.xlollx.songport.community

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.data.TokenVault
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.plugins.PluginStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** A report sent from here, with the exact text that left. Its delete key is not here: it is in the vault. */
@Serializable
data class SentReport(
    /** The database's; while [pending], a name of this device alone that no database gives ([CommunityHistory.localCode]). */
    val code: String,
    val sentAt: Long,
    /** The day the database deletes it by itself (its own count, "2027-01-21"). */
    val expires: String,
    val text: String,
    val note: String? = null,
    /** The database's SHA-256 of what it kept is that of [text]. */
    val identical: Boolean = false,
    val answer: CommunityAnswer? = null,
    /** When the answer was last asked for: at most once every six hours. */
    val checkedAt: Long = 0,
    /** The database no longer has it; while [pending], it never arrived. */
    val gone: Boolean = false,
    /** It was about to leave, or left, and no answer came: nobody here knows whether it arrived. Its key finds it ([Community.answer]) or deletes it ([Community.delete]). */
    val pending: Boolean = false,
) {
    /** The code as people read it: "K7QM-2XFD". */
    val shown: String get() = shown(code)

    companion object {
        fun shown(code: String) = code.take(4) + "-" + code.drop(4)
    }
}

/** The developer's answer: a state of a closed list, a version, the number of a question whose words are in the app. Never a text. */
@Serializable
data class CommunityAnswer(val state: State, val fixedIn: String? = null, val question: Int? = null, val on: String? = null) {
    enum class State(val key: String) {
        RECEIVED("received"), LOOKING("looking"), NEED_INFO("need_info"), FIXED("fixed"), KNOWN("known"), NOT_A_BUG("not_a_bug"), CLOSED("closed"),
        /** One a newer Trackhop knows. */
        NEWER("");

        /** Its text: `community_state_<…>`. */
        val textName: String get() = "community_state_" + key.ifEmpty { "newer" }
    }

    /** The question's text name, null for none and for one this version does not know ([unknownQuestion]). */
    val questionText: String? get() = question?.takeIf { it in 1..QUESTIONS }?.let { "community_question_$it" }
    val unknownQuestion: Boolean get() = question != null && question !in 1..QUESTIONS

    companion object {
        /** The questions in the app's texts: `community_question_1` to this one. */
        const val QUESTIONS = 8
    }
}

/** The reports sent from here, in the plugin's own folder (removed with it), and their keys in the vault under the plugin's name (never in a backup). */
internal class CommunityHistory(private val dir: File, private val vault: TokenVault, private val clock: () -> Long) {
    private val file = File(dir, "reports.json")
    private val lock = Any()

    /** Newest first. Those past their day are forgotten here too, with their key. */
    fun all(): List<SentReport> = synchronized(lock) {
        val list = read()
        val today = Instant.ofEpochMilli(clock()).atZone(ZoneOffset.UTC).toLocalDate()
        val (old, kept) = list.partition { r -> runCatching { LocalDate.parse(r.expires) }.getOrNull()?.let { !today.isBefore(it) } ?: true }
        if (old.isNotEmpty()) { write(kept); old.forEach { vault.clear(keyId(it.code)) } }
        kept
    }

    fun get(code: String): SentReport? = all().firstOrNull { it.code == code }

    fun add(r: SentReport, key: String) = synchronized(lock) {
        // The key first: a report in the list can always be deleted.
        vault.set(keyId(r.code), Tokens(accessToken = key))
        try { write(listOf(r) + read().filter { it.code != r.code }) } catch (e: Exception) { vault.clear(keyId(r.code)); throw e }
    }

    /** [code] is [r] from now on, with the same key: what was [SentReport.pending] is found. Fails, changing nothing, when that key cannot be read. */
    fun replace(code: String, r: SentReport) = synchronized(lock) {
        val key = checkNotNull(key(code)) { "the report's key cannot be read" }
        vault.set(keyId(r.code), Tokens(accessToken = key))
        write(read().filter { it.code != r.code }.map { if (it.code == code) r else it })
        if (r.code != code) runCatching { vault.clear(keyId(code)) }
    }

    fun update(code: String, change: (SentReport) -> SentReport): SentReport? = synchronized(lock) {
        val list = read().map { if (it.code == code) change(it) else it }
        write(list)
        list.firstOrNull { it.code == code }
    }

    fun forget(code: String) = synchronized(lock) {
        write(read().filter { it.code != code })
        vault.clear(keyId(code))
    }

    fun key(code: String): String? = vault.get(keyId(code))?.accessToken

    private fun read(): List<SentReport> = stored().getOrDefault(emptyList())
    private fun stored() = runCatching { json.decodeFromString<List<SentReport>>(file.readText()) }

    private fun write(list: List<SentReport>) {
        // One that cannot be read (cut short, a newer version's) is set aside before it is written over, under a name of its own.
        if (file.isFile && stored().isFailure) {
            val stamp = "${file.name}.damaged-${System.currentTimeMillis()}"
            file.renameTo(generateSequence(1) { it + 1 }.map { File(dir, if (it == 1) stamp else "$stamp-$it") }.first { !it.exists() })
        }
        AtomicFiles.write(file, json.encodeToString(list))
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val random = SecureRandom()
        private const val LETTERS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

        /** The name of a report whose code is not known. It starts with U, which no code of the database holds ([ReportText.CODE]). */
        fun localCode(): String = "U" + String(CharArray(7) { LETTERS[random.nextInt(LETTERS.length)] })

        private fun keyId(code: String) = PluginStore.vaultId(Community.ID) + ":" + code
    }
}
