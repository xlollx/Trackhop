package com.xlollx.songport.sync.matchcases

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.shared.SigCache
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.MemoryService
import com.xlollx.songport.sync.SyncEngine
import com.xlollx.songport.sync.matchcases.MatchCases.song
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * Whole runs of every kind of sync where a side gives the place on the album and the album's artist, on every run or only
 * on some: no song already in a playlist leaves it or is there twice. Two services in memory; each pair is one invented
 * song as the two sides write it.
 */
class PlaceFieldsComeAndGoTest {
    private open class Shop(id: String) : MemoryService(id) {
        var searches = 0
        override suspend fun search(ctx: Env, track: Track): List<Track> {
            searches++
            val words = Matcher.normalizeTitle(track.title).split(' ').toSet()
            return catalogue.filter { Matcher.normalizeTitle(it.title).split(' ').any { w -> w in words } }
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var a: Shop
    private lateinit var b: Shop
    private var was = false
    private val failures = ArrayList<String>()
    private var n0 = 0

    private fun Track.at(no: Int, disc: Int = 1) = copy(trackNo = no, discNo = disc)
    private val tape = "Forbice Mixtape, Vol. 3"
    private val pairs: Map<String, Pair<Track, Track>> = mapOf(
        "word, same place" to (song("L'ancora inabissata di Re Tolomeo", "Capoverso", "Il sarto", "3:13").at(7) to song("L'ancora perduta di Re Tolomeo", "Capoverso", "Il sarto", "3:13").at(7)),
        "short word, same place" to (song("Love Me Tender", "Marrowbrook", "Thin Weather", "3:20").at(3) to song("Love Me Sweet", "Marrowbrook", "Thin Weather", "3:20").at(3)),
        "sibling" to (song("Prima Lettera Dal Fronte", "Capoverso", "Il sarto", "3:13").at(2) to song("Ultima Lettera Dal Fronte", "Capoverso", "Il sarto", "3:14").at(11)),
        "album artist" to (song("Bugie & Cortesia", "Veltro", tape, "3:44").at(5).copy(albumArtist = "Forbice Crew") to song("Bugie & Cortesia", "Forbice Crew", tape, "3:44").at(5).copy(albumArtist = "Forbice Crew")),
        "long word" to (song("Never Gonna Mock With Me Again Tonight", "Lumenfall", "Glass Orchard", "4:02").at(4) to song("Never Gonna Mess With Me Again Tonight", "Lumenfall", "Glass Orchard", "4:02").at(4)),
    )

    private fun on(s: MemoryService, t: Track) = t.copy(id = s.serviceId + "|" + t.title + "|" + t.artists.first())
    private fun bare(t: Track) = t.copy(trackNo = 0, discNo = 0, albumArtist = "")

    @Before fun setUp() {
        was = Features.build; Features.build = true
        SigCache.clear()
        env = ContractEnv(); SharedGroups.forgetPlaces()
        a = Shop("ova"); b = Shop("ovb")
        for (s in listOf(a, b)) s.lists["p"] = ArrayList()
        Providers.testDoubles = listOf(a, b)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); Features.build = was }

    private fun titles(s: MemoryService) = s.lists["p"]!!.map { it.title + "|" + it.artists.first() }.sorted()
    private fun ref(s: MemoryService) = PlaylistRef(s.serviceId, "p", "p")
    private fun fill(flip: Boolean) {
        a.lists["p"] = pairs.values.map { on(a, if (flip) it.second else it.first) }.toMutableList()
        b.lists["p"] = pairs.values.map { on(b, if (flip) it.first else it.second) }.toMutableList()
        // Each service has the song as it writes it, and nothing else.
        a.catalogue += a.lists["p"]!!; b.catalogue += b.lists["p"]!!
    }
    /** The service stops (or starts) giving the new fields: the same songs, the same ids. */
    private fun fields(s: Shop, given: Boolean) {
        val full = pairs.values.flatMap { listOf(it.first, it.second) }.map { on(s, it) }.associateBy { it.id }
        fun as_(t: Track) = if (given) full[t.id] ?: t else bare(t)
        s.lists["p"] = s.lists["p"]!!.map(::as_).toMutableList()
        val c = s.catalogue.map(::as_); s.catalogue.clear(); s.catalogue += c
    }
    private fun run(vararg ids: String): List<SyncReport> = runBlocking { ids.map { SyncEngine(env).run(env.store.job(it)!!) } }
    private fun asLeftBy250() = env.store.update { d ->
        d.copy(autoMatches = d.autoMatches.mapValues { (_, v) -> "4|" + v.substringAfter('|') }, reports = d.reports.map { it.copy(reviewTracks = emptyList()) })
    }

    /**
     * [before]: which sides give the fields on the first run (and to the state saved "by 2.5.0" when [saved]);
     * [after]: which give them on the three runs counted.
     */
    private fun stays(name: String, sync: () -> List<SyncReport>, change: () -> Unit, prepare: Boolean, saved: Boolean) {
        if (prepare) { sync(); if (saved) { asLeftBy250(); env.store.update { it.copy(missRevision = 4, serverMissRevision = 6) } } }
        val sides = titles(a) to titles(b)
        // An update starts the app anew.
        if (saved) SharedGroups.forgetPlaces()
        change()
        val asked = (1..3).map { n ->
            val r = sync()
            if (!r.all { it.ok }) failures += "$name, run $n: not ok ${r.map { it.error }}"
            // With no state a song the rules do not know leaves an exact copy, as it did with 2.5.0: told, not counted.
            // With a state nothing may leave; a song missed before may be found and added once the fields are given.
            for ((side, was, now) in listOf(Triple("SOURCE", sides.first, titles(a)), Triple("TARGET", sides.second, titles(b)))) {
                if (was == now) continue
                val line = "$name, run $n: $side CHANGED +${now - was.toSet()} -${was - now.toSet()}"
                if (prepare && (was - now.toSet()).isNotEmpty() || now.size != now.toSet().size) failures += line
            }
            r.sumOf { it.reviewTracks.size }
        }
        if (n0++ % 40 == 0) println("PLACE-RUNS|$name|a ${titles(a).size} b ${titles(b).size}|questions in three runs: $asked")
    }

    @Test fun nothingMovesWhateverSideGivesTheFieldsAndWhen() {
        // first: who gives the fields on the first run; then: who gives them after.
        val whos = listOf("both", "a", "b", "none")
        fun give(who: String) { fields(a, who == "both" || who == "a"); fields(b, who == "both" || who == "b") }
        for (flip in listOf(false, true)) for (first in whos) for (then in whos) for (state in listOf("no state", "after one run", "saved by 2.5.0")) {
            if (state == "no state" && first != then) continue
            val prepare = state != "no state"; val saved = state == "saved by 2.5.0"
            val tag = "$state, first=$first then=$then, flip=$flip"
            for (mirror in listOf(true, false)) {
                tearDown(); setUp(); fill(flip); give(first)
                SyncJob("j", "One", ref(a), ref(b), mirrorRemovals = mirror).also { env.store.upsertJob(it) }
                stays("${if (mirror) "Mirror" else "adds only"}, $tag", { run("j") }, { give(then) }, prepare, saved)
            }
            tearDown(); setUp(); fill(flip); give(first)
            env.store.upsertJob(SyncJob("ab", "Pair", ref(a), ref(b), linkedJobId = "ba", twoWayRemovals = true))
            env.store.upsertJob(SyncJob("ba", "Pair ↔", ref(b), ref(a), linkedJobId = "ab", twoWayRemovals = true, twin = true))
            stays("two-way, $tag", { run("ab", "ba") }, { give(then) }, prepare, saved)
            tearDown(); setUp(); fill(flip); give(first)
            val g = Nway.create(env, "Equal", listOf(ref(a) to true, ref(b) to true))
            stays("kept equal, $tag", { runBlocking { Nway.run(env, SyncEngine(env), env.store.data.groups.single()) } }, { give(then) }, prepare, saved)
            tearDown(); setUp(); fill(flip); give(first)
            fun item(s: MemoryService, m: NwayEdit.Mode) = NwayEdit.Item(s.serviceId, "p", "p", mode = m, asked = true)
            NwayEdit.create(env, NwayEdit.Draft("Copy", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.EXACT))))
            stays("multi with exact copy, $tag", { runBlocking { Nway.run(env, SyncEngine(env), env.store.data.groups.single()) } }, { give(then) }, prepare, saved)
        }
        failures.forEach { println("PLACE-RUNS-FAIL|$it") }
        org.junit.Assert.assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }
}
