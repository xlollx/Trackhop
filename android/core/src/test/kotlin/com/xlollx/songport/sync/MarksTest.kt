package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.FileStore
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.model.SyncReport
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.shared.Nway
import com.xlollx.songport.shared.SharedEvent
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The marks on letters ([Marks]): where they make another word two titles are two songs; what is kept by a name is kept by the same one as before. Plain words as titles, invented acts. */
class MarksTest {
    private fun t(id: String, title: String, artist: String = "Marrowbrook", ms: Long = 200_000) = Track(id = id, title = title, artists = listOf(artist), album = "Thin Weather", durationMs = ms)

    /** Two words of each language that only their marks tell apart. */
    private val others = listOf(
        // Japanese: oyster and key, crow and glass, path and bus.
        "かき" to "かぎ", "カラス" to "ガラス", "ハス" to "バス", "バス" to "パス",
        // Thai: come and horse, tiger and shirt, near and far.
        "มา" to "ม้า", "เสือ" to "เสื้อ", "ใกล้" to "ไกล", "ปา" to "ป่า",
        // Hindi: day and poor, tomorrow and time, union and dirt.
        "दिन" to "दीन", "कल" to "काल", "मेल" to "मैल", "सुना" to "सूना",
        // Bengali, Tamil: tomorrow and time, art and stone.
        "কল" to "কাল", "கலை" to "கல்",
        // Arabic: he asked, it flowed: the hamza on another letter than alef.
        "سؤال" to "سوال",
    )
    /** With so many marks apart that no search would bring one for the other now: one song for 2.5.0. */
    private val far = listOf("ハカタ" to "バガダ", "かきくけこ" to "がぎぐげご", "ปา มา" to "ป้า ม้า", "मेल" to "मैंल")

    /** One word written in two ways. */
    private val same = listOf(
        "Café" to "Cafe", "Señorita" to "Senorita", "Łódź" to "Łodz", "Đường" to "Đuong", "Ελευθερία" to "Ελευθερια", "Мой" to "Мои", "Ёлка" to "Елка",
        "أنت" to "انت", "إلى" to "الى", "آه" to "اه", "حُبّ" to "حب", "حـــب" to "حب", "שָׁלוֹם" to "שלום", "❤️ Song" to "❤ Song",
        // Hindi: the dot few write, and one nasal written either way.
        "ज़िंदगी" to "जिंदगी", "माँ" to "मां",
        // Composed and in pieces, as two services may write it.
        "かぎ" to "か\u3099き\u3099".replace("か\u3099き\u3099", "かき\u3099"), "ガラス" to "カ\u3099ラス", "सड़क" to "सड\u093Cक", "মেঘো" to "মেঘ\u09C7\u09BE", "한국" to "\u1112\u1161\u11AB\u1100\u116E\u11A8",
    )

    @Test fun wordsThatOnlyTheirMarksTellApartAreTwo() {
        for ((a, b) in others) {
            assertNotEquals("$a / $b", Matcher.normalizeTitle(a), Matcher.normalizeTitle(b))
            assertNotEquals("$a / $b as acts", Matcher.normalizeArtist(a), Matcher.normalizeArtist(b))
            assertTrue("$a / $b by name", !Wanted.sameNames(t("1", a), t("2", b)))
            val score = Matcher.score(t("1", a), t("2", b))
            println("MARKS|$a|$b|before=${"%.2f".format(Matcher.before(t("1", a), t("2", b), com.xlollx.songport.model.MatchPolicy()))}|now=${"%.2f".format(score)}|act=${"%.2f".format(Matcher.score(t("1", "Lantern Street", a), t("2", "Lantern Street", b)))}")
            assertTrue("$a / $b taken as sure: $score", score < Matcher.REVIEW_THRESHOLD)
            val act = Matcher.score(t("1", "Lantern Street", a), t("2", "Lantern Street", b))
            // A letter more or less was another name before too, and is weighed as in any language.
            if (Matcher.keptArtist(a) == Matcher.keptArtist(b)) assertTrue("$a / $b as acts taken as sure: $act", act < Matcher.REVIEW_THRESHOLD)
        }
    }

    @Test fun oneWordWrittenInTwoWaysStaysOne() {
        for ((a, b) in same) {
            assertEquals("$a / $b", Matcher.normalizeTitle(a), Matcher.normalizeTitle(b))
            assertEquals("$a / $b as acts", Matcher.normalizeArtist(a), Matcher.normalizeArtist(b))
            assertTrue("$a / $b", Matcher.score(t("1", a), t("2", b)) >= Matcher.REVIEW_THRESHOLD)
        }
    }

    /** The search is asked the word as it is written. */
    @Test fun theSearchKeepsTheWord() {
        assertEquals("かぎ", Matcher.searchTitle("かぎ")); assertEquals("ม้า", Matcher.searchTitle("ม้า")); assertEquals("काल", Matcher.searchTitle("काल")); assertEquals("cafe", Matcher.searchTitle("Café"))
    }

    /** Written by 2.5.0 and before in the files of a group, read by both: letter for letter what it was. */
    @Test fun whatASongIsKeptByIsWrittenAsBefore() {
        assertEquals("t:かく|かき", SharedEvent.keyOf(t("1", "かぎ", "がく")))
        assertEquals("t:marrowbrook|มา", SharedEvent.keyOf(t("1", "ม้า")))
        assertEquals("t:marrowbrook|क ल", SharedEvent.keyOf(t("1", "काल")))
        assertEquals("t:marrowbrook|سوال", SharedEvent.keyOf(t("1", "سؤال")))
        assertEquals("t:marrowbrook|حـب", SharedEvent.keyOf(t("1", "حـب")))
        assertEquals("marrowbrook|かき", Wanted.titleKey(t("1", "かぎ")))
        assertEquals("かく", ArtistAlerts.key("がく"))
        for ((a, b) in same.take(7) + listOf("Мой" to "Ёлка", "星空" to "한국", "Quiet Engine (Live)" to "R.E.M. & Co.")) for (x in listOf(a, b)) {
            assertEquals(x, Matcher.keptTitle(x), Matcher.normalizeTitle(x)); assertEquals(x, Matcher.keptArtist(x), Matcher.normalizeArtist(x))
        }
    }

    // ------------------------------------------------------------------ what a person has today

    private lateinit var env: ContractEnv
    private lateinit var a: MemoryService
    private lateinit var b: MemoryService
    private val others8 = listOf("Harbour Glass", "Velvet Compass", "Orchard Signal", "Winter Almanac", "Paper Meridian", "Quiet Engine", "Saffron Tide", "Hollow Parade")
    private fun ids(s: MemoryService) = s.lists["p"]!!.map { it.id }

    @Before fun setUp() {
        com.xlollx.songport.Features.build = true
        com.xlollx.songport.shared.SigCache.clear()
        env = ContractEnv(); a = MemoryService("spa"); b = MemoryService("spb")
        Providers.testDoubles = listOf(a, b)
        a.lists["p"] = others8.mapIndexed { i, x -> t("a-$i", x) }.toMutableList(); b.lists["p"] = others8.mapIndexed { i, x -> t("b-$i", x) }.toMutableList()
        a.catalogue += a.lists["p"]!!; b.catalogue += b.lists["p"]!!
    }
    @After fun tearDown() { Providers.testDoubles = emptyList(); com.xlollx.songport.Features.build = false }

    private val ref = { s: MemoryService -> PlaylistRef(s.serviceId, "p", "p") }
    private fun run(vararg ids: String): List<SyncReport> = runBlocking { ids.map { SyncEngine(env).run(env.store.job(it)!!) } }
    private val modes: List<Pair<String, () -> (() -> List<SyncReport>)>> = listOf(
        "Mirror" to { env.store.upsertJob(SyncJob("j", "One", ref(a), ref(b), mirrorRemovals = true)); { run("j") } },
        "adds only" to { env.store.upsertJob(SyncJob("j", "One", ref(a), ref(b))); { run("j") } },
        "two-way" to {
            env.store.upsertJob(SyncJob("ab", "Pair", ref(a), ref(b), linkedJobId = "ba", twoWayRemovals = true))
            env.store.upsertJob(SyncJob("ba", "Pair ↔", ref(b), ref(a), linkedJobId = "ab", twoWayRemovals = true, twin = true)); { run("ab", "ba") }
        },
        "kept equal" to { Nway.create(env, "Equal", listOf(ref(a) to true, ref(b) to true)); { runBlocking { Nway.run(env, SyncEngine(env), env.store.data.groups.single()) } } },
    )

    /** Three runs with the song [x] on one side and [y] on the other, each service having both: what moved, null for nothing. */
    private fun moved(x: String, y: String, act: Boolean, longer: Long, saved: Boolean, make: () -> (() -> List<SyncReport>)): String? {
        tearDown(); setUp()
        fun song(id: String, name: String, ms: Long) = if (act) t(id, "Lantern Street", name, ms) else t(id, name, ms = ms)
        val s = song("a-x", x, 200_000); val d = song("b-x", y, 200_000 + longer)
        a.lists["p"]!! += s; b.lists["p"]!! += d; a.catalogue += s; b.catalogue += d
        // Found now, the other's song must not go in beside the one that is there.
        a.catalogue += song("a-other", y, 200_000 + longer); b.catalogue += song("b-other", x, 200_000)
        val key = FileStore.cacheKey("spa", "a-x", "spb")
        if (saved) env.store.update { it.copy(matchCache = mapOf(key to "b-x"), autoMatches = mapOf(key to "4|b-x"), missRevision = 4) }
        val sync = make(); val before = ids(a) to ids(b)
        for (n in 1..3) {
            val r = sync(); if (r.any { !it.ok }) return "run $n: ${r.map { it.error }}"
            val now = ids(a) to ids(b)
            if (now != before) return "run $n: +${now.first - before.first.toSet()} +${now.second - before.second.toSet()} -${before.first - now.first.toSet()} -${before.second - now.second.toSet()}"
        }
        return null
    }

    /**
     * Two songs that 2.5.0 had as one, each on its side: they stay where they are, with the saved match or without. What 2.5.0 did is
     * told by the same playlists with both names written as it read them.
     */
    @Test fun aPairThatWasOneStaysWhereItIs() {
        val failures = ArrayList<String>(); var combos = 0; var held = 0
        for ((x, y) in others + far) for ((mode, make) in modes) for (saved in listOf(false, true)) for (act in listOf(false, true)) for (longer in listOf(0L, 6_000L, 15_000L)) {
            combos++
            if (moved(Matcher.keptTitle(x), Matcher.keptTitle(y), act, longer, saved, make) != null) continue
            held++
            moved(x, y, act, longer, saved, make)?.let { failures += "$x/$y act=$act +${longer / 1000}s $mode, ${if (saved) "saved by 2.5.0" else "nothing saved"}, $it" }
        }
        println("MARKS|$combos combinations, $held that 2.5.0 left alone, ${failures.size} failures")
        assertTrue("$held", held > 400)
        assertTrue(failures.take(30).joinToString("\n"), failures.isEmpty())
    }

    /** Both songs on one side: each finds its own, none is taken for the other, and the runs come to rest. */
    @Test fun bothSongsOfAPairGoAcrossAsTwo() {
        val failures = ArrayList<String>()
        for ((x, y) in others) for ((mode, make) in modes) {
            tearDown(); setUp()
            // A group writes both under one id, which 2.5.0 reads too ([whatASongIsKeptByIsWrittenAsBefore]): there they are one song, as before.
            val there = if (mode == "kept equal" && Wanted.titleKey(t("", x)) == Wanted.titleKey(t("", y))) setOf("b-x") else setOf("b-x", "b-y")
            val s = listOf(t("a-x", x), t("a-y", y)); val d = listOf(t("b-x", x), t("b-y", y))
            a.lists["p"]!! += s; a.catalogue += s; b.catalogue += d
            val sync = make(); val said = (1..3).map { n -> sync().sumOf { it.added + it.removed } }
            if (ids(b).drop(8).toSet() != there || ids(b).size != 8 + there.size || ids(a).size != 10) failures += "$x/$y $mode: ${ids(a).drop(8)} ${ids(b).drop(8)}"
            if (said.drop(1).any { it != 0 }) failures += "$x/$y $mode never rests: $said"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }
}
