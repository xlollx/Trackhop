package com.xlollx.songport.community

import com.xlollx.songport.data.Redact
import com.xlollx.songport.platform.Env
import com.xlollx.songport.plugins.BuiltInPlugins
import com.xlollx.songport.plugins.PluginManifests
import com.xlollx.songport.plugins.PluginStore
import com.xlollx.songport.providers.Providers
import java.io.File
import java.text.Normalizer
import java.util.Locale

/**
 * The syncs', playlists', shared playlists' and collections' names, out of a report's log lines and errors while
 * "Hide playlist names" is on: "[sync 3]" for a sync, by its place in the list, "[a playlist]" for the rest.
 *
 * A name is a run of words, compared without case, accents, or what stands between the words (`Compleanno_di_Marta`).
 * It is hidden wherever it is, one cut short ("Compleanno di Mar…") too. One that is also an ordinary word ("Rock", "error"),
 * only of such words ("error 40"; "Summer Hits" is hidden where it is written just so), a number, or one or two ASCII
 * letters is hidden only where the log writes names ([place]); anywhere else it is left, and [left] says where,
 * for the page to show it as a point to look at. A service's own name is not a name. [people]: the accounts' names, of
 * which only those of one or two characters are looked for here, as "[user]" ([com.xlollx.songport.data.Redact] has the rest).
 * The web plugins no list has go too, id and name, as "[a plugin]": they say who wrote them, or whose server it is.
 *
 * A name can be part of an address or of an account's name ("Rossi" in `music.rossi.it`), and an account's name part of
 * a sync's. So the cleaning of the private data stands between two reads: [hide] with `first` takes the names that stand
 * by themselves, the one after it those that are left. [servers]: the user's own.
 */
internal class HiddenNames(env: Env, people: Collection<String> = emptyList(), servers: Collection<String> = emptyList()) {
    private class Name(val words: List<String>, val lead: String, val trail: String, val with: String, val common: Boolean, /** Ordinary words, sure when written as here. */ val exact: String? = null)

    private val people = people.map { it.trim() }.filter { it.length >= 3 && !Redact.common(it) }
    private val known = this.people + servers.map { it.substringAfter("://").substringBefore('/').substringAfterLast('@') }.filter { it.length >= 3 }

    private val byWord = HashMap<String, MutableList<Name>>()
    /** Names looked for letter by letter, by their first character: those in a script without spaces between words, and those with no letter at all. */
    private val literal = HashMap<Char, MutableList<Literal>>()
    private class Literal(val text: String, val with: String, val common: Boolean, /** In a longer run of letters it may be another word. */ val alone: Boolean)

    /** The plugins anybody may know of: the head of the report names them too ([com.xlollx.songport.plugins.PluginLines]). */
    private val published = BuiltInPlugins.all.keys.toMutableSet()

    init {
        val d = env.store.data
        val services = Providers.all().flatMap { listOf(it.id, it.displayName, it.label(env)) }.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        val seen = HashSet<String>()
        fun add(raw: String?, with: String, asWritten: Boolean = false) {
            val n = nfc(raw?.trim().orEmpty())
            if (n.isEmpty() || n.lowercase(Locale.ROOT) in services || !seen.add(n.lowercase(Locale.ROOT))) return
            val t = tokens(n)
            if (t.isEmpty()) {
                // Hearts and stars, but not a dash or three dots.
                literal.getOrPut(n[0]) { ArrayList() } += Literal(n, with, common = n.all { it.code < 0x2600 }, alone = false)
                return
            }
            val words = t.map { it.word }
            val letters = words.sumOf { it.length }
            val ascii = words.all { w -> w.all { it.code < 128 } }
            val phrase = words.joinToString(" ") in PHRASES
            val common = ascii && letters < 3 || phrase || words.all { w -> w in ORDINARY || w.all(Char::isDigit) }
            // "Summer Hits" with its capitals is the name; "Top 50" and "Songs added" may be a sentence's start.
            val exact = n.substring(t.first().from, t.last().to).takeIf { asWritten || !phrase && t.count { w -> n[w.from].isUpperCase() } > 1 }
            val name = Name(words, n.substring(0, t.first().from), n.substring(t.last().to), with, common, exact)
            byWord.getOrPut(words[0]) { ArrayList() } += name
            // Written in one piece, as a file's name may be.
            if (words.size > 1 && letters >= 8 && ascii) byWord.getOrPut(words.joinToString("")) { ArrayList() } += Name(listOf(words.joinToString("")), "", "", with, false)
            if (n.any(::unspaced)) literal.getOrPut(n[0]) { ArrayList() } += Literal(n, with, common, alone = n.codePointCount(0, n.length) < 3)
        }
        d.jobs.forEachIndexed { i, j -> add(j.name, "[sync ${i + 1}]") }
        d.jobs.forEach { j -> add(j.source.playlistName, "[a playlist]"); add(j.target.playlistName, "[a playlist]") }
        d.reports.forEach { add(it.jobName, "[sync]") }
        d.groups.forEach { add(it.name, "[a playlist]") }
        d.collections.forEach { c -> add(c.list.name, "[a collection]") }
        runCatching { com.xlollx.songport.sync.PlaylistNotices.entries(env) }.getOrDefault(emptyList()).forEach { add(it.name, "[a playlist]") }
        d.settings.watched.forEach { add(it.name, "[a playlist]") }
        d.settings.linkCopies.forEach { add(it.name, "[a playlist]") }
        runCatching { com.xlollx.songport.sync.LinkUpdates.list(env) }.getOrDefault(emptyList()).forEach { add(it.name, "[a playlist]") }
        d.settings.keptFolders.forEach { k -> k.folder.forEach { add(it.name, "[a folder]") } }
        val (listed, own) = runCatching { PluginStore(File(env.dataDir, "plugins"), env.tokens).all() }.getOrDefault(emptyList()).partition(PluginStore::published)
        published += listed.map { it.id }
        own.forEach { add(it.id, "[a plugin]", asWritten = true); add(it.parsed?.name, "[a plugin]") }
        people.filter { it.trim().length in 1..2 }.forEach { add(it, "[user]") }
        // A name and a surname, also with more than a space between them, and the surname first.
        people.map { it.trim().split(BLANKS) }.filter { it.size in 2..3 }.forEach { w -> add(w.joinToString(" "), "[user]"); add((w.takeLast(1) + w.dropLast(1)).joinToString(" "), "[user]") }
        byWord.values.forEach { l -> l.sortByDescending { it.words.size } }
        literal.values.forEach { l -> l.sortByDescending { it.text.length } }
    }

    /** [message]: what a line of the log says, after its time and tag; or an error's text. [first]: before the private data is cleaned. */
    fun hide(message: String, first: Boolean = false): String {
        // The id of one that was removed since is known by its place alone.
        PLUGIN_ID.findAll(message).mapNotNull { it.groups[1] ?: it.groups[2] }.firstOrNull { PluginManifests.validId(it.value) && it.value !in published }?.let { return hide(message.replaceRange(it.range, "[a plugin]"), first) }
        val out = StringBuilder(message.length)
        var at = 0
        val sure = matches(message).filter { it.sure }
        if (sure.isEmpty()) return message
        val put = if ('[' in message) PLACED.findAll(message).map { it.range }.toList() else emptyList()
        for (m in sure) if (put.none { m.from in it } && !(first && waits(message, m))) { out.append(message, at, m.from).append(m.with); at = m.to }
        return if (at == 0) message else out.append(message, at, message.length).toString()
    }

    /** The places in [message], as it leaves, of what reads like a name and was left. */
    fun left(message: String): List<IntRange> {
        val put = PUT.findAll(message).map { it.range }.toList()
        return matches(message).filter { m -> !m.sure && put.none { m.from in it } }.map { it.from until it.to }
    }

    /** Whether [m] may be a piece of something private, which is to be found whole first. */
    private fun waits(s: String, m: Match): Boolean {
        if (('@' in s || "%40" in s) && MAIL.findAll(s).any { m.from in it.range }) return true
        val length = m.to - m.from
        for (k in known) {
            if (k.length <= length) continue
            var i = s.indexOf(k, maxOf(0, m.to - k.length), ignoreCase = true)
            while (i in 0..m.from) { if (i + k.length >= m.to) return true; i = s.indexOf(k, i + 1, ignoreCase = true) }
        }
        val said = s.substring(m.from, m.to)
        if (people.any { it.length < length && said.contains(it, ignoreCase = true) }) return false
        return !free(s, m.from, m.to) || said.none(Char::isWhitespace) && CALLED.containsMatchIn(s.substring(maxOf(0, m.from - 14), m.from))
    }

    /** Whether what is [from] to [to] stands by itself: not in an address, a file's name, a key or a password. */
    private fun free(s: String, from: Int, to: Int): Boolean {
        val before = from == 0 || s[from - 1].let { it.isWhitespace() || it in OPEN || it == '(' }
        fun ends(i: Int) = i >= s.length || s[i].let { it.isWhitespace() || it in CLOSE || it == ')' }
        return before && (ends(to) || s[to] in ".,;:!?…" && ends(to + 1))
    }

    private class Match(val from: Int, val to: Int, val with: String, val sure: Boolean)

    private fun matches(s: String): List<Match> {
        val found = ArrayList<Match>()
        val t = tokens(s)
        var i = 0
        while (i < t.size) {
            var next = i + 1
            for (n in byWord[t[i].word].orEmpty()) {
                val short = cutShort(s, t, i, n)
                if (short != null) { found += short; while (next < t.size && t[next].from < short.to) next++; break }
                if (i + n.words.size > t.size || !n.words.indices.all { k -> t[i + k].word == n.words[k] && (k == 0 || t[i + k].from - t[i + k - 1].to <= GAP) }) continue
                val last = t[i + n.words.size - 1]
                val from = if (n.lead.isNotEmpty() && s.startsWith(n.lead, t[i].from - n.lead.length)) t[i].from - n.lead.length else t[i].from
                val to = if (n.trail.isNotEmpty() && s.startsWith(n.trail, last.to)) last.to + n.trail.length else last.to
                found += Match(from, to, n.with, !n.common || n.exact != null && s.startsWith(n.exact, t[i].from) || place(s, from, to))
                next = i + n.words.size
                break
            }
            i = next
        }
        if (literal.isNotEmpty()) {
            val more = ArrayList<Match>()
            var k = 0
            while (k < s.length) {
                val n = literal[s[k]]?.firstOrNull { s.startsWith(it.text, k) }
                if (n == null) { k++; continue }
                val to = k + n.text.length
                val bounded = !(k > 0 && wordly(s[k - 1])) && !(to < s.length && wordly(s[to]))
                more += Match(k, to, n.with, (!n.common && (!n.alone || bounded)) || place(s, k, to))
                k = to
            }
            // The longer of two that share a place.
            for (m in more) {
                val over = found.filter { it.from < m.to && m.from < it.to }
                if (over.all { it.to - it.from < m.to - m.from || !it.sure && m.sure }) { found.removeAll(over.toSet()); found += m }
            }
            found.sortBy { it.from }
        }
        return found
    }

    /** [n], of which at least a word is whole, cut at [i] by "…" or "...". */
    private fun cutShort(s: String, t: List<Token>, i: Int, n: Name): Match? {
        fun dots(at: Int) = when { s.startsWith("…", at) -> 1; s.startsWith("...", at) -> 3; else -> 0 }
        for (k in n.words.indices) {
            val w = t.getOrNull(i + k) ?: return null
            if (k > 0 && w.from - t[i + k - 1].to > GAP || !n.words[k].startsWith(w.word)) return null
            val whole = w.word.length == n.words[k].length
            val more = dots(w.to)
            if (more > 0 && (k > 0 || whole) && k < n.words.size - (if (whole) 1 else 0)) return Match(t[i].from, w.to + more, n.with, n.words.take(k + 1).any { it.length > 2 && it !in ORDINARY })
            if (!whole) return null
        }
        return null
    }

    /** Whether the log writes a name from [from] to [to]: "<name>: …" and "<name> (…" at the start or after "; ", "preview of <name>", a whole quoted text, "playlist <name> copied", "<name> -> <name>". */
    private fun place(s: String, from: Int, to: Int): Boolean {
        val before = s.substring(maxOf(0, from - 12), from)
        val starts = from == 0 || before.endsWith("; ") || before.endsWith("web plugin: ") || s.substring(0, from).let { it == "preview of " }
        if (starts && (s.startsWith(":", to) || s.startsWith(" (", to) || s.startsWith(" -> ", to))) return true
        if (from > 0 && to < s.length && s[from - 1] in OPEN && s[to] in CLOSE) return true
        if (before.endsWith("playlist ") && s.startsWith(" copied", to)) return true
        return before.endsWith(" -> ") && to == s.length
    }

    private class Token(val from: Int, val to: Int, val word: String)

    private fun tokens(s: String): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        while (i < s.length) {
            // "%20" in an address is what stands between two words.
            if (s[i] == '%' && i + 2 < s.length && hex(s[i + 1]) && hex(s[i + 2])) { i += 3; continue }
            if (!wordly(s[i])) { i++; continue }
            val from = i
            while (i < s.length && wordly(s[i])) i++
            out += Token(from, i, fold(s.substring(from, i)))
        }
        return out
    }

    internal companion object {
        /** What the cleaning puts in place of something. */
        private val PUT = Regex("""\[[a-z][a-z0-9 ]{0,40}]""")

        /** Of those, the ones that are ours: not a word in brackets that somebody wrote. */
        private val PLACED = Regex("""\[(?:sync(?: \d+)?|a playlist(?: id)?|a plugin|a collection|a station|track|artist|album|data|disk|email|file|folder|hidden|host|id|name|path|phone|server|user)]""")
        /** Where the log writes a web plugin's id ([com.xlollx.songport.plugins.WebPlugins], and the plugin list's changes). */
        private val PLUGIN_ID = Regex("""^(?:plugin |(?=\S+: changed by the plugin list))([a-z0-9.-]+)|(?<![^\s;(])([a-z0-9-]+\.[a-z0-9.-]*[a-z0-9-])(?=: (?:removed|added|changed|updated)\b| (?:is turned off|was removed)\b)""")
        private val BLANKS = Regex("""\s+""")

        fun ordinary(word: String): Boolean = word.lowercase(Locale.ROOT) in ORDINARY
        private val MAIL = Regex("""[\p{L}\p{N}._+'-]{1,64}(?:@|%40)[\p{L}\p{N}.-]+""")
        /** Before the word an account is called by. */
        private val CALLED = Regex("""(?i)\b(?:user|username|account|as|by) ["'“]?$""")

        /** What may stand between two words of a name: "Marta - 2024", "di%20Marta". */
        private const val GAP = 3
        private const val OPEN = "\"“„«‘'「『"
        private const val CLOSE = "\"”“»’'」』"

        fun nfc(s: String): String = if (s.all { it.code < 0x300 }) s else Normalizer.normalize(s, Normalizer.Form.NFC)

        private fun hex(c: Char) = c in '0'..'9' || c in 'A'..'F' || c in 'a'..'f'

        /** A letter, a digit, a mark on one, or half of a letter beyond the first plane (an emoji is not one: its halves are told by [Character.isLetter] of the pair, never here). */
        private fun wordly(c: Char) = c.isLetterOrDigit() || c.code >= 0x300 && when (Character.getType(c).toByte()) {
            Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> c !in '\uFE00'..'\uFE0F'
            else -> false
        }

        /** Letters that are another one with a sign no rule of Unicode takes off, or two of them. */
        private val LETTERS = mapOf('ı' to "i", 'ß' to "ss", 'ł' to "l", 'ø' to "o", 'đ' to "d", 'ð' to "d", 'æ' to "ae", 'œ' to "oe")

        /** Without case, accents and other widths. */
        private fun fold(s: String): String {
            if (s.all { it.code < 128 }) return s.lowercase(Locale.ROOT)
            val plain = Normalizer.normalize(s, Normalizer.Form.NFKD).filter { Character.getType(it).toByte() != Character.NON_SPACING_MARK }.lowercase(Locale.ROOT).ifEmpty { s }
            if (plain.none { it in LETTERS }) return plain
            return buildString { for (c in plain) append(LETTERS[c] ?: c) }
        }

        /** Of a script that writes no space between words, or joins small words to a name. */
        private fun unspaced(c: Char): Boolean = c.code >= 0xE00 && when (Character.UnicodeScript.of(c.code)) {
            Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL,
            Character.UnicodeScript.THAI, Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER, Character.UnicodeScript.MYANMAR -> true
            else -> false
        }

        /** More than one word, and the log's own all the same. */
        private val PHRASES = setOf("liked songs", "my playlist", "new playlist", "last run", "not found", "no name", "not read", "new songs", "all songs")

        /**
         * Ordinary words: those of the log's own sentences, and those music is spoken of with. A sync called like
         * one of them is hidden where the log writes a sync's name; hidden everywhere, the report would lose its own words.
         */
        private val ORDINARY: Set<String> = """
a able access account acoustic action activity add added adding address admin after again ahead album albums alerts all allow allowed alone already always ambient amici an
and android anime another answer answered answering any api apikey app april are artist artists ask asked assistant august auth authorization auto automation autumn
available away baby back background backup bad bass battery before being best between big blocked blocklist blues body both bought brani brought browser but call called
can canceled cancelled canciones cannot canzoni car casa certificate change changed changes channel chansons charts check checked children chill chillout choice choices
choose chosen christmas classic classical classics clean clone closed code collection com command community compat concert concerts config configuration configured confirm
confirmed connect connected connection connector cookie cookies copied copies copy could count country counts cover covers create created creator csv curator daily dance
data dates day days december decisions dedupe default delete deleted description desktop destination device diary did discard disco discover discovery disk dns documented
does down drill drive driving drum drums duplicates each edit edition edm either electro electronic else empty enabled encrypted end ended engine entries entry env err
error estate evening events every exact exceeded exception exchange expired explicit export extra fail failed failure failures false family favoris favoritas favorite
favoriten favorites favourite favourites february feel festa file files film filter find finished first five focus folder folk follow followed follows for forbidden
forgotten format found four friday friends from full funk game games gaming gateway gave get give goes gone good group groups guitar gym had half handed handshake happy
has head headers held help her here hip hiphop his history hit hits holder home hop host hour house how html http https i ignore image images imported indie installed
instead instrumental internal internet interrupted into invalid inverno invitation invite io isrc items its itself january java jazz join json july june keep keepalive
keeps kept key keys kids kind kinds known kotlin label labels large last later latin lavoro layout lead least left let level library lieder like liked likes limit line
link list listed listening lists live lofi log login longer look looked lookup loose lost love loved lrclib lyrics macchina machine made mailbox main make manage manual
many march match matches matching may mbtags me member memory merge message metal method milliseconds min mine minutes mirror mismatch missing mix mixes monday month
monthly mood more morning most moved movie movies multi music musica musicas musik musique my name names natale need needed needs network new next night none normal
nostalgia not nothing notification notifications notify notte november now ntfy null number numbers oauth object october off offered office official offline old older
oldies once one online only open opera options order ost osu other our out over own page pair palestra part party password pasted patch path pattern permissions personal
phone piano pick plan played player playlist playlists plays please plugin plugins png pop port possible post poster preferiti presets preview private profile profiles
public punk put queue quick quota radar radio random rap rate ratings reachable reached read readable reading recent reconnect records redirects refresh refused reggae
reggaeton relax release releases remix removals remove removed removing renewed replace replaced report reports request requests reservation reset resolve response rest
restore restored retro retrying review rnb road roast rock row rows run running runs sad same saturday save saved say scan scanned schedule scheduled scheduler schedules
scope scopes search searched searches searching second secret see send sends sent sentence september series server service services session sessions set setlist setlists
settings shared show shuffle sight sign signature signed signin since site size skipped sleep socket some song songs sort soul sound soundtrack soundtracks source space
split spring ssl star start started starting state station stay still stopped storage store stream strict strictness study such summer sunday sync syncs syntax system
tablet tag tags take taken takes target targets task techno temp terminal test tests text than that the their them then there they third this three through throwback
thursday tick time timed timeout title tls tmp today tofix token tokens too tools top track tracks training trance transfer transfers trap travel trip true try tuesday
turned twins two unauthorized unavailable under unexpected unfollow unknown unnamed unofficial unplayable unreachable unreadable unsupported untitled update url usage use
used user username users value variant various venues version viaggio vintage vocal vocals voice wait waiting waits wanted wantlist was way web wednesday week weekly were
what when which while whole wifi will window winter with without work workout works write writing written wrong xml year yearly yesterday yet you your yours
""".split(' ', '\n').filterTo(HashSet()) { it.isNotEmpty() }
    }
}
