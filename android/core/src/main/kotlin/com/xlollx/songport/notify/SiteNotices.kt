package com.xlollx.songport.notify

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.plugins.PluginNet
import com.xlollx.songport.plugins.PluginRegistry
import com.xlollx.songport.plugins.PluginVersions
import com.xlollx.songport.plugins.RegistryProblem
import com.xlollx.songport.plugins.SignedFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Notices from us ("Amazon Music changed something, a fix is on its way"): a small file on GitHub Pages, read once a
 * day at most beside the update check, with nothing about the person or the device in the request. Shown once in the
 * bell, and on the card of the service it is about for as long as it lasts. How to write one: docs-dev/notices.md.
 *
 * What it says is a sentence and at most one link, to trackhop.org ([ours]): never code, HTML or an address in the
 * words. The file is published and signed by the plugin list's repository, with its key ([PluginRegistry.KEYS]) but as
 * another thing ([SIGNED_AS]): a signed list is not a notice, nor the other way round. An older file served again is
 * refused ([SignedFile]: "generated" only grows), and every notice has its last day.
 */
object SiteNotices {
    const val BASE = PluginRegistry.BASE
    const val FILE = "notices.json"

    /** What is signed is this and then the file's bytes. The same words are in the repository's publish.yml. */
    const val SIGNED_AS = "trackhop-notices-v1\n"

    /** Where a notice is meant to be read ("in"): the app from GitHub and F-Droid, the stores' builds, Docker and Desktop. */
    enum class Place { APP, STORE, SERVER }

    data class Notice(
        val id: String,
        /** The services it is about, by service id: on their cards; none: in the bell only. */
        val services: Set<String>,
        val link: String?,
        private val text: Map<String, String>,
    ) {
        /** Its words in [language] ("pt-BR", "it"), else in English. */
        fun words(language: String): String = text[language] ?: text[language.substringBefore('-').substringBefore('_')]
            ?: text.entries.firstOrNull { it.key.substringBefore('-') == language.substringBefore('-') }?.value ?: text.getValue("en")

        /** Its entry in the bell. */
        val entryId: String get() = PREFIX + id
    }

    private const val PREFIX = "site-"
    const val KIND = "site"
    const val MAX_TEXT = 300
    private const val MAX_NOTICES = 5
    private const val MAX_BYTES = 50_000L
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val HOUR_MS = 60 * 60 * 1000L
    private const val FORMAT = 1
    private val ID = Regex("[a-z0-9-]{1,40}")
    private val JSON = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Doc(val format: Int, val generated: String, val notices: List<JsonElement> = emptyList())

    @Serializable
    private data class Item(
        val id: String, val services: List<String> = emptyList(), val from: String, val to: String, val until: String,
        val `in`: List<String>, val text: Map<String, String>, val link: String? = null,
    )

    private fun doc(json: String): Doc? = runCatching { JSON.decodeFromString(Doc.serializer(), json) }.getOrNull()

    /** A page of trackhop.org, the only place a notice can lead to. */
    fun ours(link: String): Boolean {
        val u = link.toHttpUrlOrNull() ?: return false
        return u.isHttps && u.port == 443 && u.username.isEmpty() && u.password.isEmpty() && u.host == "trackhop.org"
    }

    /** The notices of [json] for Trackhop [version] read in [place] at [now]; one that is not written as it must be is left out. */
    fun parse(json: String, version: String, place: Place, now: Long): List<Notice> {
        val mine = PluginVersions.appVersion(version) ?: return emptyList()
        val today = Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).toLocalDate()
        return doc(json)?.takeIf { it.format == FORMAT }?.notices.orEmpty().mapNotNull { e ->
            val n = runCatching { JSON.decodeFromJsonElement(Item.serializer(), e) }.getOrNull() ?: return@mapNotNull null
            val until = runCatching { LocalDate.parse(n.until) }.getOrNull() ?: return@mapNotNull null
            val from = PluginVersions.parse(n.from) ?: return@mapNotNull null
            val to = PluginVersions.parse(n.to) ?: return@mapNotNull null
            if (today > until || mine < from || mine > to || place.name.lowercase() !in n.`in`) return@mapNotNull null
            if (!ID.matches(n.id) || n.link != null && !ours(n.link)) return@mapNotNull null
            val text = n.text.mapValues { plain(it.value) ?: return@mapNotNull null }
            if ("en" !in text) return@mapNotNull null
            Notice(n.id, n.services.toSet(), n.link, text)
        }.distinctBy { it.id }.take(MAX_NOTICES)
    }

    /** One plain sentence or two: no control or invisible character, no address in it (the link has its own place). */
    private fun plain(s: String): String? {
        val t = s.map { if (it.isWhitespace()) ' ' else it }.filterNot { it.category == CharCategory.CONTROL || it.category == CharCategory.FORMAT }.joinToString("").trim()
        return t.takeIf { it.isNotEmpty() && it.length <= MAX_TEXT && "://" !in it && "www." !in it.lowercase() }
    }

    private val shown = MutableStateFlow<List<Notice>>(emptyList())
    private val looking = Mutex()

    /** The notices to show now. */
    val current: StateFlow<List<Notice>> get() = shown

    /** Tests only: a file at another address, signed with another key. */
    @Volatile var testing: Source? = null
    class Source(val base: String, val keys: List<ByteArray>, val net: PluginNet = PluginNet.forTests())

    private val keys by lazy { PluginRegistry.keys() }

    /**
     * Brings [current] and the bell ([history]) up to date: the copy kept in [dir], and a new read when the last one is
     * a day old (an hour, when there was no connection). Not [on]: nothing is asked, and nothing of it stays shown.
     */
    suspend fun look(on: Boolean, dir: File, version: String, place: Place, now: Long = System.currentTimeMillis()) = looking.withLock {
        if (!on) { shown.value = emptyList(); return@withLock }
        val src = testing ?: Source(BASE, keys, PluginNet.shared)
        val file = SignedFile(dir, FILE, src.base, src.keys, src.net, { now }, MAX_BYTES, { t -> doc(t)?.let { d -> runCatching { Instant.parse(d.generated).toEpochMilli() }.getOrNull() } }, signedAs = SIGNED_AS)
        val next = File(dir, "$FILE.next")
        val due = runCatching { next.readText().trim().toLong() }.getOrNull() ?: 0L
        // More than a day ahead: the clock was put back since.
        if (now >= due || due - now > DAY_MS) {
            val r = file.refresh(force = true, maxAgeMs = 0)
            dir.mkdirs()
            runCatching { AtomicFiles.write(next, (now + if (r.problem == RegistryProblem.OFFLINE) HOUR_MS else DAY_MS).toString()) }
        }
        shown.value = file.cached()?.let { parse(it.text, version, place, now) }.orEmpty()
    }

    /** Puts [current] in [history], each once for good, under [title] and in [language]; takes out those that ended. */
    fun post(history: NotifyHistory, title: String, language: String, on: Boolean = true) {
        val now = if (on) current.value else emptyList()
        history.keepOnly(KIND, now.map { it.entryId }.toSet())
        now.forEach { n -> history.addWithId(n.entryId, KIND, title, n.words(language), n.link?.let { NotifTarget.Link(it) }) }
    }
}
