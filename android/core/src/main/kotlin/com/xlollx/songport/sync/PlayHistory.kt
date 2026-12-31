package com.xlollx.songport.sync

import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.PlayCounts
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.time.YearMonth
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Dated copies of a personal server's play counts. Navidrome and the other Subsonic servers, Jellyfin, Emby,
 * Plex and Lyrion keep one count per song, over all time ([PlayCounts]): what was played in a month or a year is
 * the difference between two copies, and a copy that was not taken on its day can never be made later.
 *
 * One copy a month per account of a server, each a small file of its own in [DIR]. They are the person's private
 * data: they stay on this device or server (a backup the person makes carries a few, [forBackup]), and the log says
 * how many songs, never which.
 */
object PlayHistory {
    /** The folder of the copies, under [Env.dataDir]. */
    const val DIR = "play-history"

    /** Songs kept in a copy at most, the most played first. */
    const val MAX_SONGS = 20_000

    /** The months whose first copy is kept; the first of each year stays for good. */
    const val MONTHS = 26

    /** The copies in a backup, all together, as they are written there (a server takes back a file of 24 MB at least: this is a small part of it). */
    const val MAX_BACKUP = 2_000_000

    /** What a copy may weigh once opened: over three times one of [MAX_SONGS] songs. */
    private const val MAX_TEXT = 16_000_000

    /** Before there was any copy: a day earlier than this is a clock not set yet (a Raspberry Pi has none of its own). */
    private val FIRST = LocalDate.of(2026, 12, 1)

    /** Goes up when a copy is taken or they are deleted, for a screen that shows what is kept. */
    val changes = MutableStateFlow(0)

    /** The tries a day at a server that does not answer; and as many, apart, when it evidently does ([look]). */
    const val TRIES = 3

    /** By account: the day a copy was last tried in vain and how many times, and the series it goes on with ([series]). Of this device only. */
    private const val STATE = "play_history"

    @Serializable
    data class Song(@SerialName("i") val id: String, @SerialName("p") val plays: Int, @SerialName("a") val artists: List<String> = emptyList(), @SerialName("t") val title: String = "")

    /**
     * The plays [service] (its kind: "subsonic", "plex") had counted for [account] on [day] (2027-01-01), the most
     * played song first. [all]: every song ever played is in it, so one that is not had no plays.
     */
    @Serializable
    data class Copy(val day: String, val service: String, val account: String, val all: Boolean, val songs: List<Song>) {
        val date: LocalDate get() = LocalDate.parse(day)
    }

    // ------------------------------------------------------------------ whose they are

    private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(4).joinToString("") { "%02x".format(it) }

    /**
     * The account [p] is signed in to, the same after signing out and in again: a hash of its user and one of its
     * server's address, so that a file's name tells neither. The address may change: see [series]. Null when it is signed out.
     */
    fun account(env: Env, p: MusicProvider): String? = env.tokens.get(p.id)?.let { t ->
        val url = t.extra["url"].orEmpty().trim().trimEnd('/').lowercase()
        // Plex tells no user: what is kept for one there is the address.
        val user = t.userName.trim().lowercase().takeIf { it != url.substringAfter("://") }.orEmpty().ifEmpty { t.userId }
        (if (user.isEmpty()) NO_USER else hash("${p.serviceId}|$user")) + "-" + hash(url)
    }

    private const val NO_USER = "00000000"

    /**
     * The series of copies [p]'s account goes on with: its own, or the one of the same library at another address
     * ([sameLibrary]), found when its first copy was due.
     */
    private fun series(env: Env, p: MusicProvider): String? = account(env, p)?.let { a -> env.keyValues(STATE)["series|${p.serviceId}|$a"]?.ifEmpty { null } ?: a }

    /** The connected servers that count the plays of their songs (Funkwhale answers none: it is no [Listening.Source]). */
    fun servers(env: Env): List<MusicProvider> =
        Providers.connectors().filter { it is PlayCounts && Listening.Source.of(it.serviceId)?.server == true && it.isConnected(env) }

    // ------------------------------------------------------------------ the files

    private val NAME = Regex("""(\d{4}-\d{2}-\d{2})_([a-z0-9]+)_([0-9a-f]{8}-[0-9a-f]{8})\.json\.gz""")

    private class Named(val file: File, val day: LocalDate, val service: String, val account: String)

    private fun named(f: File): Named? = NAME.matchEntire(f.name)?.destructured?.let { (day, service, account) ->
        runCatching { LocalDate.parse(day) }.getOrNull()?.let { Named(f, it, service, account) }
    }

    /** The copies' files, the oldest first; whatever else is in the folder is not ours. */
    private fun files(env: Env): List<Named> =
        File(env.dataDir, DIR).listFiles { f -> f.isFile }.orEmpty().mapNotNull(::named).sortedWith(compareBy({ it.day }, { it.file.name }))

    private fun files(env: Env, p: MusicProvider): List<Named> = series(env, p)?.let { a -> files(env).filter { it.service == p.serviceId && it.account == a } }.orEmpty()

    private val json = Json { ignoreUnknownKeys = true }

    internal fun write(c: Copy): ByteArray = ByteArrayOutputStream().also { out ->
        GZIPOutputStream(out).use { it.write(json.encodeToString(Copy.serializer(), c).toByteArray()) }
    }.toByteArray()

    /** Null for a file cut short or damaged (gzip ends with a checksum), too large, or that is not a copy. */
    internal fun read(s: InputStream): Copy? = runCatching {
        val out = ByteArrayOutputStream()
        GZIPInputStream(s).use { z ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = z.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                require(out.size() <= MAX_TEXT)
            }
        }
        json.decodeFromString(Copy.serializer(), out.toString("UTF-8")).also { it.date }
    }.getOrNull()

    private fun read(n: Named): Copy? = runCatching { n.file.inputStream().use(::read) }.getOrNull()?.takeIf { it.date == n.day }

    /** [p]'s copies that can be read, the oldest first. */
    fun copies(env: Env, p: MusicProvider): List<Copy> = files(env, p).mapNotNull(::read)

    /** Since when [p]'s counts are kept; null without a copy that can be read. */
    fun since(env: Env, p: MusicProvider): LocalDate? = files(env, p).firstOrNull { read(it) != null }?.day

    /** How many copies are kept here, of every account. */
    fun count(env: Env): Int = files(env).size

    /** Deletes every copy kept here; answers how many. */
    fun deleteAll(env: Env): Int {
        val n = files(env).count { it.file.delete() }
        env.keyValues(STATE).clear()
        env.log("play counts", "$n copies deleted")
        changes.update { it + 1 }
        return n
    }

    // ------------------------------------------------------------------ taking one

    fun on(env: Env): Boolean = env.store.data.settings.playHistory

    /** Something to look at: the switch is on and a server that counts plays is connected. */
    fun wanted(env: Env): Boolean = on(env) && servers(env).isNotEmpty()

    /** The servers without a copy of [today]'s month, each account once. Reads this device's files only. */
    fun due(env: Env, today: LocalDate): List<MusicProvider> {
        if (!on(env) || today < FIRST) return emptyList()
        return servers(env).filter { account(env, it) != null }.distinctBy { it.serviceId to series(env, it) }
            .filter { p -> files(env, p).none { YearMonth.from(it.day) == YearMonth.from(today) && read(it) != null } }
    }

    private fun day(tried: String?): LocalDate? = tried?.substringBefore('|')?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** How many times [p] was tried in vain on [today]; [seen]: counted apart, the tries made while it evidently answers. */
    private fun tries(env: Env, p: MusicProvider, today: LocalDate, seen: Boolean): Int =
        env.keyValues(STATE)[key(env, p, seen)]?.takeIf { day(it) == today }?.substringAfter('|')?.toIntOrNull() ?: 0

    private fun key(env: Env, p: MusicProvider, seen: Boolean) = (if (seen) "seen|" else "tried|") + p.serviceId + "|" + account(env, p)

    /**
     * The servers that are due a copy [today] and may still be tried today ([TRIES]). [seen]: a sync has just read or
     * written them, or Hopback was opened: then those among [only] (connector ids; null: any), whatever the daily
     * look tried in vain while they were out of reach.
     */
    fun toTry(env: Env, today: LocalDate = LocalDate.now(), seen: Boolean = false, only: Collection<String>? = null): List<MusicProvider> =
        due(env, today).filter { (only == null || it.id in only) && tries(env, it, today, seen) < TRIES }

    /** One look at a time: the daily one, a sync's end and Hopback may ask together. */
    private val looking = Mutex()

    /**
     * A copy of every server that is due one and may be tried ([toTry]). One that does not answer is said in the log once
     * a month. Costs nothing when none is due. Answers how many were taken.
     */
    suspend fun look(env: Env, today: LocalDate = LocalDate.now(), seen: Boolean = false, only: Collection<String>? = null): Int = looking.withLock {
        toTry(env, today, seen, only).count { take(env, it, today, seen) }
    }

    private suspend fun take(env: Env, p: MusicProvider, today: LocalDate, seen: Boolean): Boolean {
        val account = account(env, p) ?: return false
        val state = env.keyValues(STATE)
        fun inVain(why: String): Boolean {
            val before = listOf(true, false).mapNotNull { day(state[key(env, p, it)]) }
            state[key(env, p, seen)] = "$today|${tries(env, p, today, seen) + 1}"
            if (before.none { YearMonth.from(it) == YearMonth.from(today) }) env.log("play counts", "${p.serviceId}: no copy this time ($why); asked again every day")
            return false
        }
        try {
            val read = (p as PlayCounts).topPlays(env, MAX_SONGS)
            val songs = read.plays.filter { it.plays > 0 && it.track.kind.isEmpty() }.distinctBy { it.track.id }.sortedByDescending { it.plays }
            // Nothing played yet, or a server that is not itself today: an empty copy would make every play ever one of this year's.
            if (songs.isEmpty()) return inVain("it counts no plays")
            // Turned off, or signed in to another account, while the songs were read.
            if (!on(env) || account(env, p) != account) return false
            for (seenToo in listOf(true, false)) state[key(env, p, seenToo)] = ""
            if (files(env, p).isEmpty()) sameLibrary(env, p, account, songs)?.let {
                state["series|${p.serviceId}|$account"] = it
                env.log("play counts", "${p.serviceId}: the same library at another address, the copies kept go on")
                changes.update { n -> n + 1 }
                // This month's was taken at the address before.
                if (p !in due(env, today)) return false
            }
            val kept = songs.take(MAX_SONGS)
            val copy = Copy(today.toString(), p.serviceId, series(env, p)!!, read.all && kept.size == songs.size, kept.map { Song(it.track.id, it.plays, it.track.artists, it.track.title) })
            AtomicFiles.write(File(File(env.dataDir, DIR), "${copy.day}_${copy.service}_${copy.account}.json.gz"), write(copy))
            env.log("play counts", "${p.serviceId}: a copy of the plays of ${kept.size} songs" + if (copy.all) "" else ", not all of them")
            prune(files(env, p))
            changes.update { it + 1 }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return inVain(e.message?.take(160) ?: e.javaClass.simpleName)
        }
    }

    /** The most played songs of a copy that say which library it is of, and the fewest that can. */
    private const val KNOWN_BY = 200
    private const val KNOWN_BY_AT_LEAST = 10

    /**
     * The series of [p]'s kind that the account [account], which has none, goes on with: the library moved to another
     * address, or a backup came from a device that reaches it by another one. Clearly the same: of the [KNOWN_BY] most
     * played songs of its newest copy at least 6 in 10 are among [now], with no fewer plays than then. Never the
     * series of another user, nor one a connected account has as its own; none of these: a new series starts.
     */
    private fun sameLibrary(env: Env, p: MusicProvider, account: String, now: List<Listening.Play>): String? {
        val user = account.substringBefore('-')
        val taken = servers(env).filter { it.id != p.id && it.serviceId == p.serviceId }.mapNotNull { series(env, it) }.toSet()
        // The plays of each song found again: by its name, or by its id under the same title: two libraries that count from 1 give the same ids to other songs.
        val byId = now.associateBy { it.track.id }
        val byName = now.groupBy { name(it.track.title, it.track.artists) }.mapValues { (_, l) -> l.maxOf { it.plays } }
        fun plays(s: Song): Int = maxOf(
            byName[name(s.title, s.artists)] ?: 0,
            byId[s.id]?.takeIf { it.track.title.trim().equals(s.title.trim(), true) }?.plays ?: 0,
        )
        return files(env).filter { it.service == p.serviceId && it.account != account && it.account !in taken }
            .filter { it.account.substringBefore('-').let { u -> u == user || u == NO_USER || user == NO_USER } }
            .groupBy { it.account }.values.mapNotNull { l -> l.asReversed().firstNotNullOfOrNull(::read) }.sortedByDescending { it.day }
            .firstOrNull { c ->
                val known = c.songs.sortedByDescending { it.plays }.take(KNOWN_BY)
                known.size >= KNOWN_BY_AT_LEAST && known.count { plays(it) >= it.plays } * 10 >= known.size * 6
            }?.account
    }

    /**
     * Of one account's copies, the first of each of the last [MONTHS] months that have one and the first of every year
     * stay. Counted on the copies and not on today's date: a clock set years ahead deletes nothing. One that cannot be
     * read is left where it is, and never stands for its month.
     */
    private fun prune(all: List<Named>) {
        val good = all.filter { read(it) != null }
        val months = good.distinctBy { YearMonth.from(it.day) }
        val keep = (months.takeLast(MONTHS) + good.distinctBy { it.day.year }).toSet()
        good.filterNot { it in keep }.forEach { it.file.delete() }
    }

    // ------------------------------------------------------------------ in a backup

    /**
     * What a backup carries, by file name: the first copy of each year and the latest one of every account, up to
     * [MAX_BACKUP] in all. Where they do not all fit, this year's first comes before the latest, and that before older years'.
     */
    fun forBackup(env: Env): Map<String, String> {
        val accounts = files(env).groupBy { it.service to it.account }.values.map { l -> l.filter { read(it) != null } }.filter { it.isNotEmpty() }
        val firsts = accounts.map { l -> l.distinctBy { it.day.year }.asReversed() }
        val order = firsts.map { it.first() } + accounts.map { it.last() } + firsts.flatMap { it.drop(1) }.sortedByDescending { it.day }
        val out = LinkedHashMap<String, String>()
        var size = 0
        for (n in order.distinct()) {
            val text = runCatching { Base64.getEncoder().encodeToString(n.file.readBytes()) }.getOrNull() ?: continue
            if (size + text.length > MAX_BACKUP) continue
            size += text.length
            out[n.file.name] = text
        }
        return out
    }

    /** Brings a backup's copies in beside those here (one already here stays); answers how many. What is not a copy is left out. */
    fun restore(env: Env, from: Map<String, String>): Int {
        var n = 0
        for ((name, text) in from) {
            if (text.length > MAX_BACKUP) continue
            val target = named(File(File(env.dataDir, DIR), File(name).name)) ?: continue // never outside the folder, whatever the name says
            if (target.file.exists()) continue
            val bytes = runCatching { Base64.getDecoder().decode(text) }.getOrNull() ?: continue
            val copy = read(ByteArrayInputStream(bytes)) ?: continue
            if (copy.date != target.day || copy.service != target.service || copy.account != target.account) continue
            AtomicFiles.write(target.file, bytes)
            n++
        }
        return n
    }

    // ------------------------------------------------------------------ a month, half a year, a year

    /** A copy younger than this tells no month yet (February's 28 days). */
    private const val MONTH_DAYS = 28L

    /**
     * What [s] can tell, read from [p]: a server's own "all time", and once a copy is a month old the last month, the 6
     * months and the year too. Where no copy goes back that far, the plays since the oldest one, and the page says since when.
     */
    fun periods(env: Env, s: Listening.Source, p: MusicProvider, today: LocalDate = LocalDate.now()): List<Listening.Period> =
        if (!s.server || since(env, p)?.let { it <= today.minusDays(MONTH_DAYS) } != true) s.periods
        else s.periods + listOf(Listening.Period.MONTH, Listening.Period.HALF_YEAR, Listening.Period.YEAR)

    /** The copy, at least a month old, taken nearest to the start of [period]; null for all time, or without one. */
    fun baseline(copies: List<Copy>, period: Listening.Period, today: LocalDate): Copy? =
        if (period.days <= 0) null
        else copies.filter { it.date <= today.minusDays(MONTH_DAYS) }.minByOrNull { kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(it.date, today.minusDays(period.days.toLong()))) }

    /**
     * What [p]'s server counted in [period]: its counts of now less those of [baseline]'s copy, or all of them, as it
     * keeps them, without one. [songs]: how many to read for all time; a difference reads as many as a copy holds.
     */
    suspend fun report(env: Env, p: MusicProvider, period: Listening.Period, songs: Int, onSongs: (Int) -> Unit = {}, today: LocalDate = LocalDate.now()): Listening.Report {
        val from = if (period.days > 0) baseline(copies(env, p), period, today) else null
        if (from == null) return Listening.fromCounts((p as PlayCounts).topPlays(env, songs, onSongs))
        return Listening.fromCounts(played((p as PlayCounts).topPlays(env, MAX_SONGS, onSongs), from)).copy(since = from.day)
    }

    // ------------------------------------------------------------------ the difference

    private fun name(title: String, artists: List<String>) = title.trim().lowercase() + "|" + artists.firstOrNull().orEmpty().trim().lowercase()

    /**
     * What was played between [copy] and [now]: a song is found again by its id and, where the server numbered its
     * songs anew, by its artist and title. A song with no more plays than then is left out (none since, or a count
     * started again), and so is one missing from a copy that was not whole: nobody knows how often it had been played.
     */
    fun played(now: Listening.Counted, copy: Copy): Listening.Counted {
        val byId = copy.songs.associateBy { it.id }
        val byName = copy.songs.groupBy { name(it.title, it.artists) }.mapValues { (_, l) -> ArrayDeque(l) }
        val before = HashMap<String, Int>()
        // The same id with the same name first, so that no other song takes that entry by its name.
        for (p in now.plays) byId[p.track.id]?.takeIf { name(it.title, it.artists) == name(p.track.title, p.track.artists) }?.let {
            before[p.track.id] = it.plays
            byName[name(it.title, it.artists)]?.remove(it)
        }
        for (p in now.plays) if (p.track.id !in before) {
            // The name before the id alone: an id under another name is a song renamed, or a number given again.
            val was = byName[name(p.track.title, p.track.artists)]?.removeFirstOrNull() ?: byId[p.track.id]
            if (was != null) before[p.track.id] = was.plays else if (copy.all) before[p.track.id] = 0
        }
        val since = now.plays.mapNotNull { p -> before[p.track.id]?.let { p.plays - it }?.takeIf { it > 0 }?.let { p.copy(plays = it) } }
        return Listening.Counted(since.sortedByDescending { it.plays }, now.all && copy.all)
    }
}
