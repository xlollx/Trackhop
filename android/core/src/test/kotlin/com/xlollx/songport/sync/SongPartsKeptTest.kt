package com.xlollx.songport.sync

import com.xlollx.songport.Features
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.Env
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.NwayEdit
import com.xlollx.songport.shared.SigCache
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Nothing a person has leaves a playlist or goes in twice because a song became several tracks: two playlists that hold the
 * same songs, one of them as "A / B" on one side and as "A" and "B" on the other, stay as they are in every kind of sync,
 * whoever gives the place on the album and when, over what 2.5.0 left or from nothing, whether the choice was made before
 * the first run, after it, or never; and numbered anew by its server too. Invented songs, two services in memory.
 */
class SongPartsKeptTest {
    private class Shop(id: String) : MemoryService(id) {
        var moves = false
        override val losesIds: Boolean get() = moves
        override suspend fun lostIds(ctx: Env, ids: Collection<String>): Set<String> = catalogue.mapTo(HashSet()) { it.id }.let { known -> ids.filterTo(HashSet()) { it !in known } }
        override suspend fun search(ctx: Env, track: Track): List<Track> {
            val words = Matcher.normalizeTitle(track.title).split(' ').toSet()
            return catalogue.filter { Matcher.normalizeTitle(it.title).split(' ').any { w -> w in words } }
        }
    }

    private lateinit var env: ContractEnv
    private lateinit var a: Shop
    private lateinit var b: Shop
    private var was = false
    private var combos = 0
    private val failures = ArrayList<String>()

    private fun t(title: String, seconds: Int, no: Int) = Track(id = "", title = title, artists = listOf("Marrowbrook"), album = "Thin Weather", durationMs = seconds * 1000L, trackNo = no, discNo = 1, albumArtist = "Marrowbrook")
    private val whole = t("Lantern Street / Copper Rain", 400, 4)
    private val parts = listOf(t("Lantern Street", 190, 4), t("Copper Rain", 210, 5))
    private val three = t("Harbour Glass / Velvet Compass / Orchard Signal", 600, 7)
    private val ofThree = listOf(t("Harbour Glass", 200, 8), t("Velvet Compass", 180, 9), t("Orchard Signal", 220, 10))
    /** One side has "A / B" and the three, the other the two and "A / B / C": each side has a song that is several on the other. */
    private val left = listOf(t("Winter Almanac", 201, 1), whole, t("Paper Meridian", 202, 2)) + ofThree + t("Quiet Engine", 203, 3)
    private val right = listOf(t("Winter Almanac", 201, 1)) + parts + t("Paper Meridian", 202, 2) + three + t("Quiet Engine", 203, 3)

    private fun on(s: MemoryService, t: Track, mark: String = "") = t.copy(id = s.serviceId + mark + "|" + t.title)
    private fun bare(t: Track) = t.copy(trackNo = 0, discNo = 0, albumArtist = "")

    @Before fun setUp() = start("ova", "ovb")
    private fun start(one: String, two: String) {
        was = Features.build; Features.build = true
        SigCache.clear()
        env = ContractEnv()
        a = Shop(one); b = Shop(two)
        Providers.testDoubles = listOf(a, b)
    }

    @After fun tearDown() { Providers.testDoubles = emptyList(); Features.build = was }

    private fun ref(s: MemoryService) = PlaylistRef(s.serviceId, "p", "p")
    private fun titles(s: MemoryService) = s.lists["p"]!!.map { it.title }.sorted()
    private fun fill(flip: Boolean) {
        a.lists["p"] = (if (flip) right else left).map { on(a, it) }.toMutableList()
        b.lists["p"] = (if (flip) left else right).map { on(b, it) }.toMutableList()
        a.catalogue += a.lists["p"]!!; b.catalogue += b.lists["p"]!!
    }
    private fun each(s: Shop, how: (Track) -> Track) {
        s.lists["p"] = s.lists["p"]!!.map(how).toMutableList()
        val c = s.catalogue.map(how); s.catalogue.clear(); s.catalogue += c
    }
    private fun fields(s: Shop, given: Boolean) {
        val full = (left + right).associateBy { it.title }
        each(s) { t -> if (given) full.getValue(t.title).copy(id = t.id) else bare(t) }
    }
    private fun run(vararg ids: String): List<SyncReport> = runBlocking { ids.map { SyncEngine(env).run(env.store.job(it)!!) } }
    private fun asLeftBy250() = env.store.update { d ->
        d.copy(autoMatches = d.autoMatches.mapValues { (_, v) -> "4|" + v.substringAfter('|') }, reports = d.reports.map { it.copy(reviewTracks = emptyList()) }, missRevision = 4, serverMissRevision = 6)
    }

    /** The person's two choices, each made in the review of the side that has the one song. */
    private fun choose(flip: Boolean) {
        val (l, r) = if (flip) b to a else a to b
        choose(l, whole, r, parts); choose(r, three, l, ofThree)
    }
    private fun choose(from: Shop, song: Track, to: Shop, its: List<Track>) {
        val s = on(from, song); val tracks = its.map { on(to, it) }
        val key = FileStore.cacheKey(from.serviceId, s.id, to.serviceId)
        env.store.recordDecisions(mapOf(key to ReviewDecision(DecisionKind.MATCH, tracks.first().id, 1_000, Named.of(s), Named.of(tracks.first()), SongParts.chosen(tracks))))
        env.store.putMatches(mapOf(key to tracks.first().id))
    }

    private val modes: List<Pair<String, () -> (() -> List<SyncReport>)>> = listOf(
        "Mirror" to { env.store.upsertJob(SyncJob("j", "One", ref(a), ref(b), mirrorRemovals = true)); { run("j") } },
        "adds only" to { env.store.upsertJob(SyncJob("j", "One", ref(a), ref(b))); { run("j") } },
        "two-way" to {
            env.store.upsertJob(SyncJob("ab", "Pair", ref(a), ref(b), linkedJobId = "ba", twoWayRemovals = true))
            env.store.upsertJob(SyncJob("ba", "Pair ↔", ref(b), ref(a), linkedJobId = "ab", twoWayRemovals = true, twin = true)); { run("ab", "ba") }
        },
        "kept equal" to { Nway.create(env, "Equal", listOf(ref(a) to true, ref(b) to true)); { runBlocking { Nway.run(env, SyncEngine(env), env.store.data.groups.single()) } } },
        "multi with exact copy" to {
            fun item(s: MemoryService, m: NwayEdit.Mode) = NwayEdit.Item(s.serviceId, "p", "p", mode = m, asked = true)
            NwayEdit.create(env, NwayEdit.Draft("Copy", item(a, NwayEdit.Mode.TWO_WAY), listOf(item(b, NwayEdit.Mode.EXACT)))); { runBlocking { Nway.run(env, SyncEngine(env), env.store.data.groups.single()) } }
        },
    )

    /** Three runs of [sync]: the two playlists are what they were, song by song. */
    private fun stays(name: String, sync: () -> List<SyncReport>, new: Boolean = false) {
        combos++
        val before = titles(a) to titles(b)
        for (n in 1..3) {
            val r = sync()
            if (!r.all { it.ok }) failures += "$name, run $n: ${r.map { it.error }}"
            for ((side, was, now) in listOf(Triple("source", before.first, titles(a)), Triple("target", before.second, titles(b))))
                if (was != now) { failures += "$name, run $n, $side: +${now - was.toSet()} -${was - now.toSet()}${if (now.size != now.toSet().size) " twice: $now" else ""}"; return }
            // A multi sync's own list is filled by its first run.
            if (r.any { it.added + it.removed > 0 } && !(new && n == 1)) failures += "$name, run $n: said +${r.sumOf { it.added }} -${r.sumOf { it.removed }}"
        }
    }

    @Test fun theSameSongsStayWhereTheyAre() {
        val whos = listOf("both", "a", "b", "none")
        fun give(who: String) { fields(a, who == "both" || who == "a"); fields(b, who == "both" || who == "b") }
        for (flip in listOf(false, true)) for (first in whos) for (then in whos) for (state in listOf("from nothing", "after one run", "left by 2.5.0")) {
            if (state == "from nothing" && first != then) continue
            for ((mode, make) in modes) for (said in listOf("before", "after")) {
                if (state == "from nothing" && said == "after") continue
                // Without a word of it the first run of an exact copy takes off what the rules do not know, as it always did.
                if (said == "after" && mode in listOf("Mirror", "multi with exact copy")) continue
                tearDown(); setUp(); fill(flip); give(first)
                if (said == "before") choose(flip)
                val sync = make()
                if (state != "from nothing") { sync(); if (state == "left by 2.5.0") asLeftBy250() }
                if (said == "after") choose(flip)
                give(then)
                stays("$mode, $state, chosen $said, first=$first then=$then, flip=$flip", sync, new = state == "from nothing")
            }
        }
        println("SONG-PARTS|$combos combinations, ${failures.size} failures")
        assertTrue(failures.take(40).joinToString("\n"), failures.isEmpty())
    }

    @Test fun aServerThatNumbersItsSongsAnewKeepsThem() {
        for (flip in listOf(false, true)) for ((mode, make) in modes) for (which in listOf("a", "b", "both")) {
            tearDown(); setUp(); a.moves = true; b.moves = true; fill(flip); choose(flip)
            val sync = make(); sync()
            if (which != "b") each(a) { on(a, it, "2") }
            if (which != "a") each(b) { on(b, it, "2") }
            stays("$mode, $which numbered anew, flip=$flip", sync)
        }
        println("SONG-PARTS|$combos numbered anew, ${failures.size} failures")
        assertTrue(failures.take(40).joinToString("\n"), failures.isEmpty())
    }

    /**
     * Never chosen by anyone, on the person's own server ([PartsOffers.byItself]): the runs put them together by themselves where
     * they can, both playlists stay as they are, and stay so after each undo. The same with "Always ask me".
     */
    @Test fun doneByThemselvesTheyStayWhereTheyAre() {
        val done = sortedMapOf<String, Int>()
        for ((one, two) in listOf("ova" to "jellyfin", "jellyfin" to "ovb", "subsonic" to "jellyfin")) for (flip in listOf(false, true)) for (who in listOf("both", "a", "b", "none"))
            for (state in listOf("from nothing", "left by 2.5.0")) for (ask in listOf(false, true)) for ((mode, make) in modes.filter { it.first in listOf("adds only", "two-way", "kept equal") }) {
                tearDown(); start(one, two); fill(flip); env.store.updateSettings { it.copy(askParts = true) }
                fields(a, who == "both" || who == "a"); fields(b, who == "both" || who == "b")
                val sync = make()
                if (state != "from nothing") { sync(); asLeftBy250() }
                env.store.updateSettings { it.copy(askParts = ask) }
                env.store.update { it.copy(missCache = emptyMap()) }
                val name = "$one to $two, $mode, $state, places=$who, ask=$ask, flip=$flip"
                stays(name, sync, new = state == "from nothing")
                val own = PartsOffers.applied(env.store.data)
                if (ask && own.isNotEmpty()) failures += "$name: done without asking"
                // Nothing was added for them: an undo takes nothing out, and is not done again.
                own.forEach { done.merge("$mode, $state", 1, Int::plus); if (runBlocking { SyncEngine(env).undoOffer(it.first) } != 0) failures += "$name: the undo took a track of the person's" }
                if (own.isNotEmpty()) { env.store.update { it.copy(missCache = emptyMap()) }; stays("$name, undone", sync); if (PartsOffers.applied(env.store.data).isNotEmpty()) failures += "$name: done again" }
            }
        println("SONG-PARTS|$combos done by themselves or asked, $done done, ${failures.size} failures")
        // A multi sync's own list took the song from one side and its tracks from the other, each as a song of its own: they are held, so
        // nothing is done there (PartsByThemselvesTest has the multi sync where only one side has the song).
        assertEquals(setOf("adds only", "two-way"), done.keys.map { it.substringBefore(",") }.toSet())
        assertTrue(failures.take(40).joinToString("\n"), failures.isEmpty())
    }

    /** One removed by the person, on either side: only that song leaves, on both sides, and a single track of a song takes nothing with it. */
    @Test fun whatThePersonTakesOffIsAllThatLeaves() {
        for (flip in listOf(false, true)) for ((mode, make) in modes.filter { it.first in listOf("two-way", "kept equal") }) {
            tearDown(); setUp(); fill(flip); choose(flip)
            // Enough other songs that three tracks are not a quarter of the playlist: that much is asked about first, as ever.
            val more = (1..12).map { t("Quiet Harvest No. $it", 150 + 5 * it, 20 + it).copy(album = "Harvest") }
            for (s in listOf(a, b)) { s.lists["p"]!! += more.map { on(s, it) }; s.catalogue += more.map { on(s, it) } }
            val (one, two) = if (flip) b to a else a to b
            val sync = make(); repeat(2) { sync() }
            fun off(s: Shop, title: String) = s.lists["p"]!!.removeAll { it.title == title }
            fun expect(step: String, x: List<Track>, y: List<Track>) {
                repeat(3) { sync() }
                if (titles(one) != (x + more).map { it.title }.sorted()) failures += "$mode, flip=$flip, $step: ${titles(one)}"
                if (titles(two) != (y + more).map { it.title }.sorted()) failures += "$mode, flip=$flip, $step: ${titles(two)}"
            }
            combos++
            off(two, "Copper Rain"); expect("one track off", left, right.filter { it.title != "Copper Rain" })
            off(two, "Lantern Street"); expect("the other off", left - whole, right - parts.toSet())
            off(two, three.title); expect("the three as one off", left - whole - ofThree.toSet(), right - parts.toSet() - three)
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }
}
