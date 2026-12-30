package com.xlollx.songport.community

import com.xlollx.songport.data.PrivateData
import com.xlollx.songport.data.Redact
import com.xlollx.songport.diy.DiyNames
import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.data.ReportNames
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.Timing
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The text of a report. Not "Export log" less something: it is made piece by piece, and each piece says what
 * it may hold (docs-dev/community-plugin.md):
 *
 * - two lines of fixed fields (Trackhop's version and channel, the system, the model, the language and the
 *   offset from UTC);
 * - the services by their id and state, never an account or an address;
 * - the syncs of the last 24 hours as "Sync 1: spotify -> qobuz", numbers in place of names;
 * - the plugins, a line each: those published by id, one of the user's own only as that;
 * - the lines of the log, and of the plugin app's where there is one, that carry a tag of [TAGS] or a service's id, cleaned one by one ([line]).
 *
 * It is made once, into a [Built] whose text never changes: the screen shows that text, that text is
 * sent, that text is kept. Changing a choice makes another one.
 */
object ReportText {
    /** What the platform gives: fixed fields, and the raw lines of its log since [SINCE_MS] ago. */
    class Source(
        /** "2.4.7", for the text and the `app` field. */
        val version: String,
        /** "Trackhop 2.4.7 (247)". */
        val product: String,
        /** One of [BUILDS]. */
        val build: String,
        /** "Android 15 · samsung SM-S918B". */
        val system: String,
        val log: () -> List<String>,
        /** Names a shared server knows its people by. */
        val people: () -> Collection<String> = { emptyList() },
        /** The plugins here, a line each ([com.xlollx.songport.plugins.PluginLines]). */
        val plugins: () -> List<String> = { emptyList() },
        /** The log of the plugin app, where the connectors are in one; null where there is none. Its lines are cleaned here as the others are. */
        val addOn: () -> AddOnLog? = { null },
    )

    /** What the plugin app gave of its log: its raw [lines], or [why] there are none. */
    class AddOnLog(val lines: List<String>, val why: String? = null)

    /** What the person chose. */
    data class Choice(val hideNames: Boolean = true, val includeLog: Boolean = true, /** The sync the report was opened from. */ val job: String? = null, /** The report whose question this one answers. */ val about: String? = null)

    /** The text as it is shown, sent and kept. */
    class Built internal constructor(val text: String, val app: String, val build: String, val choice: Choice, private val names: HiddenNames? = null) {
        val sha256: String by lazy { sha256(text) }
        val lines: Int by lazy { text.count { it == '\n' } + 1 }
        /** What is left and looks like a name, an address or a long number: places in [text] to look at first. */
        val points: List<IntRange> by lazy { points(text, names) }
    }

    const val SINCE_MS = 24 * 3_600_000L
    const val MAX_LINES = 300
    const val MAX_LINE = 300
    /** What is read of a line, which then is cut to [MAX_LINE]: a service can answer anything, and some of the rules take longer than a line's length. */
    private const val MAX_READ = 4_000
    /** Of the answers' bodies in a line, each one looked into. */
    private const val MAX_BODIES = 20
    /** Of the plugin app's log: beside the text's own limit, so that Trackhop's lines always have their place. */
    const val MAX_ADD_ON_LINES = 80
    const val MAX_CHARS = 58_000
    const val MAX_BYTES = 115_000
    /** Before every note: what is stored never starts with a character a spreadsheet would run, whatever is typed. It is on the page, before the field. */
    const val NOTE_LABEL = "Note: "
    /** What fits in the field: the database takes 1000 with the label. */
    const val MAX_NOTE = 1000 - NOTE_LABEL.length
    val BUILDS = setOf("play", "appgallery", "full", "fdroid", "ios", "desktop", "msstore", "flatpak", "snap", "docker")

    /** Reads the store, the vault and the log: not for the main thread. */
    fun build(env: Env, source: Source, choice: Choice = Choice(), now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Built {
        val since = now - SINCE_MS
        val private = PrivateData.of(env)
        val names = if (choice.hideNames) ReportNames(env, source.people(), songs = false, own = false) else null
        val own = if (choice.hideNames) HiddenNames(env, private.people + source.people(), private.servers) else null
        val d = env.store.data
        // Of the syncs (a multi sync's are syncs), the shared playlists and the collections: whoever has the id of an unlisted one can open it.
        val ids = if (choice.hideNames) (d.jobs.flatMap { listOfNotNull(it.source.playlistId, it.target.playlistId) } + d.groups.map { it.id } +
            d.collections.flatMap { c -> listOfNotNull(c.id, c.list.id) + c.seen + c.on + c.known + c.todo.mapNotNull { it.playlist.playlistId } }).filter { it.length >= 6 }.distinct().sortedByDescending { it.length } else emptyList()
        // Whole blocks: some of the rules read more than one line, and a needle is looked for once.
        fun clean(said: List<String>): List<String> {
            if (said.isEmpty()) return said
            val raw = said.map { HiddenNames.nfc(Redact.cut(it, MAX_READ)) }
            fun once(l: List<String>): List<String> {
                // Names in what each line says: its time and its area are the log's own. Before the private data those that stand
                // by themselves, after it the rest: a name inside an address would cut it in two, and nothing would know it.
                fun named(one: String, first: Boolean): String = own?.let { val at = START.find(one)?.value?.length ?: 0; one.substring(0, at) + it.hide(one.substring(at), first) } ?: one
                // The plugins first: a sync called by a word of a plugin's name would cut it in two.
                var t = l.joinToString("\n") { named(private.unplugged(it), first = true) }
                ids.forEach { t = t.replace(it, ReportShapes.PLAYLIST_ID) }
                if (choice.hideNames) t = ReportShapes.playlists(t)
                val out = private.clean(names?.hide(t) ?: t).split('\n')
                // A rule that joined two lines would shift every one after it: then each is cleaned by itself.
                val clean = if (out.size == l.size) out else t.split('\n').map { one -> private.clean(names?.hide(one) ?: one).replace('\n', ' ') }
                return clean.map { named(it, first = false) }
            }
            val whole = once(raw)
            // A hidden character inside a name or a host would keep it from being found: looked for without them too.
            val bare = raw.map(::bare)
            val again = if (bare == raw) whole else once(bare)
            return raw.indices.map { i -> line(if (bare[i] == raw[i] || again[i] == bare[i]) whole[i] else again[i] + " [hidden characters]") }
        }

        val head = ArrayList<String>()
        head += "${fixed(source.product)} · ${source.build}"
        val offset = zone.rules.getOffset(Instant.ofEpochMilli(now)).id.let { if (it == "Z") "" else it }
        head += "${fixed(source.system)} · ${Locale.getDefault().toLanguageTag()} · UTC$offset"
        choice.about?.takeIf { CODE.matches(it) }?.let { head += "About report: ${SentReport.shown(it)}" }

        val runs = d.reports.filter { it.startedEpoch >= since && !it.partial }
        val ran = runs.map { it.jobId }.toSet()
        val syncs = d.jobs.withIndex().filter { (_, j) -> j.id in ran || j.id == choice.job }.take(30)
        val time = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).withZone(zone)

        val used = syncs.flatMap { listOf(it.value.source.provider, it.value.target.provider) }.toSet()
        head += ""
        head += "Services:"
        Providers.connectors().filter { it.requiresAuth }.map { p -> p.id to runCatching { p.isConnected(env) }.getOrDefault(false) }
            .filter { (id, on) -> on || id in used }.map { (id, on) -> "  ${service(id)}: ${if (on) "connected" else "not connected"}" }.distinct()
            .let { head += it.ifEmpty { listOf("  (none)") } }

        source.plugins().takeIf { it.isNotEmpty() }?.let { l ->
            head += ""
            head += "Plugins:"
            head += l.map { "  " + fixed(it) }
        }

        if (syncs.isNotEmpty()) {
            head += ""
            head += "Syncs:"
            for ((i, j) in syncs) {
                val last = runs.filter { it.jobId == j.id }.maxByOrNull { it.startedEpoch } ?: d.reports.filter { it.jobId == j.id }.maxByOrNull { it.startedEpoch }
                head += "  Sync ${i + 1}: ${service(j.source.provider)} -> ${service(j.target.provider)}, ${Timing.describe(j.copy(at = j.at?.takeIf(CLOCK::matches)))}" +
                    (if (j.mirrorRemovals) ", mirror" else "") + (if (j.enabled) "" else ", off") +
                    (last?.let { ", ${it.sourceCount} songs, last run ${if (it.error == null) "ok" else "failed"}" } ?: ", never run")
            }
            if (!choice.hideNames) head += clean(syncs.map { (i, j) -> "  Sync ${i + 1} is ${j.name}: ${j.source.playlistName} -> ${j.target.playlistName}" })
        }
        val failed = runs.sortedBy { it.startedEpoch }.takeLast(30)
        if (failed.isNotEmpty()) {
            head += ""
            head += "Runs:"
            // Only the error is somebody else's words: the rest is this report's own.
            val errors = clean(failed.map { it.error?.replace('\n', ' ')?.replace('\r', ' ')?.take(1200).orEmpty() })
            head += failed.mapIndexed { i, r ->
                val n = d.jobs.indexOfFirst { it.id == r.jobId }
                cut("  ${time.format(Instant.ofEpochMilli(r.startedEpoch))} ${if (n >= 0) "Sync ${n + 1}" else "A sync"}: +${r.added} -${r.removed}, not found ${r.unmatched.size}" +
                    (if (r.error != null) " ERROR: ${errors[i]}" else ""), MAX_LINE)
            }
        }

        val log = if (choice.includeLog) clean(allowed(source.log()).takeLast(MAX_LINES)) else emptyList()
        val addOn = if (choice.includeLog) source.addOn() else null
        val theirs = addOn?.let { a -> clean(allowed(a.lines).takeLast(MAX_ADD_ON_LINES)).ifEmpty { listOf("  (${a.why ?: "nothing in the last 24 hours"})") } }.orEmpty()
        val top = head.joinToString("\n")
        // The oldest lines go first when the text would be longer than the database takes.
        var from = 0
        fun text() = (if (log.isEmpty()) top else top + "\n\nLog:\n" + (if (from > 0) "  ($from older lines left out)\n" else "") + log.subList(from, log.size).joinToString("\n")) +
            (if (theirs.isEmpty()) "" else "\n\nLog of the add-on:\n" + theirs.joinToString("\n"))
        var t = text()
        while (from < log.size && (t.length > MAX_CHARS || t.toByteArray(Charsets.UTF_8).size > MAX_BYTES)) { from = minOf(log.size, from + 10); t = text() }
        return Built(t, app(source.version), source.build.takeIf { it in BUILDS } ?: "full", choice, own)
    }

    // ------------------------------------------------------------------ the log

    /** The areas of the log whose lines may be in a report, besides the services' ids. A new one is added here on purpose, or its lines stay out. */
    internal val TAGS = setOf(
        "engine", "shared", "sync", "syncs", "backup", "server", "radio", "concerts", "api", "setlists", "notify", "lyrics", "auth", "files", "automation", "alerts",
        "unplayable", "releases", "records", "hopback", "dedupe", "web", "wanted-folder", "wanted", "services", "oauth", "link", "lidarr", "diy", "keepalive", "groups", "config",
        "ai", "ai-songs", "Plugins", "musicbrainz", "mbtags", "matches", "isrc", "history", "twins", "transfer", "tokens", "playlists", "mix", "copies", "compat", "updates", "update",
        "tools", "store", "storage", "scheduler", "schedule", "scan", "preview", "podcasts", "overlap", "net", "log", "lifetime", "exit", "diary", "covers", "crash", "desktop",
        // The services' names where the line does not carry the connector's own id.
        "amazon", "anghami", "apple", "audiomack", "charts", "deezer", "discogs", "gaana", "listenbrainz", "liveone", "navidrome", "qobuz", "shazam", "soundcloud", "spotify", "tunefind", "ytm",
    )
    private val LINE = Regex("""^\d{4}-\d\d-\d\d \d\d:\d\d:\d\d \[([^\]]{1,40})] .*""", RegexOption.DOT_MATCHES_ALL)
    /** The start of a log line: its time and its area. */
    private val START = Regex("""^\d{4}-\d\d-\d\d \d\d:\d\d:\d\d \[([^\]]{1,40})] """)
    /** The start of a run's line, up to its error. */
    private val RUN = Regex("""^  \d\d:\d\d (?:Sync \d+|A sync): \+\d+ -\d+, not found \d+ ERROR: """)
    private val AGAIN = Regex("""^\d{4}-\d\d-\d\d \d\d:\d\d:\d\d \(the line above came \d+ more times\)$""")

    /** The lines of [raw] that carry a known tag, and the counts that follow one. */
    internal fun allowed(raw: List<String>): List<String> {
        val services = Providers.all().filter { !it.id.startsWith(PLUGIN) }.map { it.id }.toSet()
        var kept = false
        return raw.map { it.replace('\n', ' ') }.filter { l ->
            if (AGAIN.matches(l)) return@filter kept
            val tag = LINE.matchEntire(l)?.groupValues?.get(1)
            kept = tag != null && (tag in TAGS || tag in services)
            kept
        }
    }

    /** One line, its names and secrets already out: error bodies and addresses reduced, hidden characters made visible, cut. */
    internal fun line(s: String): String {
        val at = START.find(s)
        val places = DASHED.replace(DISK.replace(FOLDER.replace(JOINED.replace(s, "[user]"), "[user]")) { it.groupValues[1] + "[disk]" }, "[host]")
        return cut(ReportShapes.noBridge(visible(parameters(ReportShapes.clean(bodies(places), at?.value?.length ?: 0, at?.groupValues?.get(1))))), MAX_LINE)
    }

    /** A folder with a person's name in it goes whole: an account called "mario" hid only half of `C:\Users\Mario Rossi\`. */
    private val FOLDER = Regex("""(?<=[\\/])[^\\/:"\n]*\[user][^\\/:"\n]*(?=[\\/])""")

    /** What is joined to a name that was hidden: "mario" hides only half of "mario.rossi". */
    private val JOINED = Regex("""(?:(?<![\w.-])[\w.-]+)?\[user][\w-]*(?:\.[\w-]+)*+""")

    /** A disk's own name, after the person's in `/media/<user>/<disk>/`. */
    private val DISK = Regex("""(/media/\[user]/)[^/"\n]+(?=/)""")

    /** An address of four numbers written with dashes, as Plex names the user's own server, or with underscores. */
    private val DASHED = Regex("""(?<![\w-])\d{1,3}(?:-\d{1,3}){3}(?=\.)|(?<![\d_])\d{1,3}(?:_\d{1,3}){3}(?![\d_])""")

    private val JSON_START = Regex("""\{\s*\\*"|\[\s*\{|\{\s*\}""")
    private val FIELD = Regex("""(?<!\\)\\*"(error|message|code|status|reason)\\*"\s*:\s*(?:\\*"((?:[^"\\]++|\\[^"])*+)|(-?\d+|true|false|null))""")
    /** Before an answer's body: of the app's own errors, and of the plugin app's lines about a refusal. */
    private val ANSWER = Regex("""\b(?:(?:API|HTTP) \d{3}|(body)): (?!empty(?:;|$)|\[\d+ characters)""")
    private val WHERE = Regex(""" @ [\w.$]+:\d+(?: < [\w.$]+:\d+)*+$""")

    /** An answer's body in an error becomes its fields error, message, code, status and reason; one that is not JSON, its length. */
    internal fun bodies(said: String, most: Int = MAX_BODIES): String {
        if (most == 0) return "[${said.length} characters]"
        val s = texts(said)
        val at = JSON_START.find(s) ?: return s
        val where = WHERE.find(s)?.takeIf { it.range.first > at.range.first }?.value.orEmpty()
        val body = s.substring(at.range.first, s.length - where.length)
        val end = end(body)
        val fields = FIELD.findAll(body.substring(0, end)).take(8).joinToString(", ") { m ->
            m.groupValues[1] + ": " + m.groupValues[3].ifEmpty { "\"" + cut(m.groupValues[2].trimEnd('\\'), 160) + "\"" }
        }
        val rest = body.substring(end)
        return s.substring(0, at.range.first) + "{" + fields.ifEmpty { "$end characters" } + "}" + (if (rest.isEmpty()) "" else bodies(rest, most - 1)) + where
    }

    /** The first body in [s] that is a page or a text: its length. A page may hold JSON too, and goes whole; of a text before some JSON, only that text. */
    private fun texts(s: String): String {
        val m = ANSWER.find(s) ?: return s
        val from = m.range.last + 1
        val ours = m.groupValues[1].isNotEmpty()
        if (from >= s.length || !ours && s[from] in "{[(") return s
        val json = JSON_START.find(s, from)?.range?.first
        if (json == from) return s
        val stop = s.lastIndexOf("; sent: ").takeIf { ours && it >= from } ?: WHERE.find(s, from)?.range?.first ?: s.length
        val to = if (s[from] == '<' || ours || json == null) stop else minOf(json, stop)
        return if (to <= from) s else s.substring(0, from) + "[${to - from} characters]" + s.substring(to)
    }

    /** Where the JSON value that starts [s] ends; its whole length when it was cut short. */
    private fun end(s: String): Int {
        var depth = 0
        var text = false
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                text && c == '\\' && i + 1 < s.length && s[i + 1] != '"' -> i++
                c == '"' && !(text && i > 0 && s[i - 1] == '\\') -> text = !text
                text -> Unit
                c == '{' || c == '[' -> depth++
                c == '}' || c == ']' -> if (--depth == 0) return i + 1
            }
            i++
        }
        return s.length
    }

    private val QUERY = Regex("""(?<=[\w/.\]%-])\?([^\s"'<>]*=[^\s"'<>]*)""")
    private val FRAGMENT = Regex("""(https?://[^\s"'<>#]+)#[^\s"'<>]+""")
    private val HARMLESS = setOf("limit", "offset", "page", "per_page", "format", "f", "v", "method", "type", "part", "maxResults", "order", "sort", "count", "size")
    private val PLAIN = Regex("""[A-Za-z0-9._,-]{1,40}""")

    /** Of an address's parameters only the harmless ones stay. */
    internal fun parameters(s: String): String = FRAGMENT.replace(QUERY.replace(s) { m ->
        val all = m.groupValues[1].split('&')
        val kept = all.filter { p -> p.substringBefore('=') in HARMLESS && PLAIN.matches(p.substringAfter('=', "")) }
        "?" + (kept + if (kept.size < all.size) listOf("…") else emptyList()).joinToString("&")
    }) { m -> m.groupValues[1] + "#…" }

    private val WEB_ID = Regex("""_bridge\b""")
    private const val PLUGIN = "plugin."

    /** A service's id as the report says it. One of a web plugin carries its author's name or a server's: only that it is one. */
    private fun service(id: String): String = DiyServices.numberOf(id)?.let(DiyNames::said) ?: if (id.startsWith(PLUGIN) || Providers.all().none { it.id == id }) "web plugin" else WEB_ID.replace(id, "_web")

    // ------------------------------------------------------------------ characters

    /** Characters nobody would see, or that change what is seen: what the database refuses (community/schema.sql, _clean), and halves of a pair. */
    internal fun hidden(c: Int): Boolean = c < 0x20 && c != 0x0A && c != 0x09 || c in 0x7F..0x9F || c > 0x9F && (c in 0xD800..0xDFFF || HIDDEN.any { c in it })

    /** Bidi and zero-width characters, line separators, tags, variation selectors but U+FE0F, format characters of scripts, and letters and symbols without a shape. */
    private val HIDDEN = listOf(
        0xAD..0xAD, 0x34F..0x34F, 0x600..0x605, 0x61C..0x61C, 0x6DD..0x6DD, 0x70F..0x70F, 0x890..0x891, 0x8E2..0x8E2, 0x115F..0x1160, 0x17B4..0x17B5, 0x180B..0x180F,
        0x200B..0x200F, 0x2028..0x202E, 0x2060..0x206F, 0x2800..0x2800, 0x3164..0x3164, 0xFE00..0xFE0E, 0xFEFF..0xFEFF, 0xFFA0..0xFFA0, 0xFFF9..0xFFFC, 0x110BD..0x110BD, 0x110CD..0x110CD,
        0x13430..0x1343F, 0x1BCA0..0x1BCA3, 0x1D173..0x1D17A, 0xE0000..0xE01EF,
    )

    /** Blanks wider or narrower than a space: five in a row push what follows out of sight. */
    private fun wide(c: Int) = c == 0xA0 || c == 0x1680 || c in 0x2000..0x200A || c == 0x202F || c == 0x205F || c == 0x3000

    /** Whether the characters read so far end with too many marks, or too many wide spaces, together. */
    private class Runs {
        private var marks = 0
        private var blanks = 0
        fun tooMany(c: Int): Boolean {
            marks = if (ReportMarks.has(c)) marks + 1 else 0
            blanks = if (wide(c)) blanks + 1 else 0
            return marks > 4 || blanks > 4
        }
    }

    private inline fun each(s: String, use: (Int) -> Unit) {
        var i = 0
        while (i < s.length) { val c = s.codePointAt(i); use(c); i += Character.charCount(c) }
    }

    /** [s] with every hidden character written out (`\u{202E}`), and of a long run of accents on one letter, or of wide spaces, the fifth and later. */
    internal fun visible(s: String): String {
        val out = StringBuilder(s.length)
        val runs = Runs()
        each(s) { c ->
            if (runs.tooMany(c) || hidden(c)) out.append("\\u{").append("%04X".format(Locale.ROOT, c)).append('}') else out.appendCodePoint(c)
        }
        return out.toString()
    }

    private fun bare(s: String): String {
        val out = StringBuilder(s.length)
        each(s) { c -> if (!hidden(c)) out.appendCodePoint(c) }
        return out.toString()
    }

    private fun cut(s: String, max: Int): String {
        if (s.length <= max) return s
        val n = if (s[max - 2].isHighSurrogate()) max - 2 else max - 1
        return s.substring(0, n) + "…"
    }

    private fun fixed(s: String) = cut(visible(s.replace('\n', ' ')), 160)

    /** What the note's field holds after an edit: without what the database refuses, so that the field is what is sent. */
    fun note(typed: String): String {
        val out = StringBuilder()
        val runs = Runs()
        each(typed.replace("\r\n", "\n").replace('\r', '\n')) { c ->
            if (!runs.tooMany(c) && !hidden(c) && out.length + Character.charCount(c) <= MAX_NOTE) out.appendCodePoint(c)
        }
        return out.toString()
    }

    /** What leaves for the [typed] note, label and all; null when nothing is typed. */
    fun noteSent(typed: String?): String? = typed?.let(::note)?.trim()?.ifEmpty { null }?.let { NOTE_LABEL + it }

    /** A sync's time as it is set in Trackhop. A file could hold anything there. */
    private val CLOCK = Regex("""\d{1,2}:\d\d""")

    private val APP = Regex("""^\d{1,3}\.\d{1,3}(\.\d{1,3})?(-[a-z0-9.]{1,16})?""")
    /** The version in the form the database takes. */
    internal fun app(version: String): String = APP.find(version)?.value ?: "0.0"

    internal val CODE = Regex("""[0-9A-HJKMNP-TV-Z]{8}""")

    fun sha256(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    // ------------------------------------------------------------------ what to look at

    private val LOOK = listOf(
        // A quoted text, two or more capitalised words together, what has an @, a long number.
        Regex("""(?<!\b(?:error|code|status|reason): )"([^"\n]{3,80})""""),
        Regex("""(?<![\w.])(\p{Lu}[\p{L}'’]+(?: \p{Lu}[\p{L}'’]+)+)(?![\w.:])"""),
        Regex("""(\S*@[\w.-]+\S*)"""),
        Regex("""(?<![\w-])(\+?\d(?:[ ]?\d){6,})(?![\w-])"""),
        // A phone number in parts.
        Regex("""(?<![\w.-])(\(?\d{2,4}\)?[ .-]\d{2,4}[ .-]\d{3,4})(?![\w-])"""),
    )
    private const val MAX_POINTS = 20

    internal fun points(text: String, names: HiddenNames? = null): List<IntRange> {
        val start = listOf("\nRuns:\n", "\nLog:\n", "\nLog of the add-on:\n").map { text.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return emptyList()
        val services = Providers.all().map { it.displayName.lowercase() }.toSet()
        val found = ArrayList<IntRange>()
        for (r in LOOK) for (m in r.findAll(text, start)) {
            val g = m.groups[1]!!
            if (g.value.startsWith("[") && g.value.endsWith("]") || g.value.lowercase().removeSuffix(" api").removeSuffix(" http") in services) continue
            if (found.none { it.first <= g.range.last && g.range.first <= it.last }) found += g.range
        }
        val first = found.sortedBy { it.first }.take(MAX_POINTS)
        if (names == null || first.size == MAX_POINTS) return first
        // Then the names that read like ordinary words, where they were left.
        val more = ArrayList<IntRange>()
        var at = start
        for (l in text.substring(start).split('\n')) {
            val said = (START.find(l) ?: RUN.find(l))?.value?.length
            if (said != null) for (p in names.left(l.substring(said))) {
                val r = at + said + p.first..at + said + p.last
                if (first.none { it.first <= r.last && r.first <= it.last }) more += r
            }
            at += l.length + 1
        }
        return (first + more.take(MAX_POINTS - first.size)).sortedBy { it.first }
    }
}
