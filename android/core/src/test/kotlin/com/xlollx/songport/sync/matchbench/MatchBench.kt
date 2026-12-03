package com.xlollx.songport.sync.matchbench

import com.xlollx.songport.Features
import com.xlollx.songport.model.MatchPolicy
import com.xlollx.songport.model.Track
import com.xlollx.songport.sync.ArtistAliases
import com.xlollx.songport.sync.Matcher
import com.xlollx.songport.sync.PathMatch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File
import java.util.Locale

/**
 * Phase 0 of the matching-model study: a gold set the CURRENT [Matcher] is measured on.
 *
 * `src/test/resources/matchbench/gold.jsonl`, one JSON object per line:
 * `{id, category, source, candidates[], expected, band?, policy?, aliases?, note?}` where a track is
 * `{title, artists[], album?, durationMs?, isrc?, explicit?, path?}`, `expected` is the index of the
 * right candidate or "none", and `band` ("sure" / "review") is the band the match should land in.
 * Candidates are what a search would return, in its order.
 *
 * Run: `cd android && /home/user/wt/gradle-locked.sh :core:matchBench` (report on stdout,
 * `core/build/matchbench/features.csv` for training). `--args=--update-snapshot` rewrites
 * `snapshot.tsv`, which [MatchBenchGuardTest] holds the Matcher to. Measurement only: nothing here
 * changes how the Matcher decides.
 */
object MatchBench {
    class Entry(
        val id: String, val category: String, val source: Track, val candidates: List<Track>,
        val expected: Int?, val band: String?, val policy: MatchPolicy, val aliases: List<List<String>>,
    )

    enum class Band { SURE, REVIEW, NONE }

    /** What the Matcher did on an entry: the candidate it chose (null = none) and how sure it was. */
    class Outcome(val entry: Entry, val chosen: Int?, val score: Double) {
        val band: Band = when {
            chosen == null -> Band.NONE
            score >= entry.policy.reviewThreshold -> Band.SURE
            else -> Band.REVIEW
        }
        val choiceRight: Boolean get() = chosen == entry.expected
        val wrongAccepted: Boolean get() = !choiceRight && band == Band.SURE
        val wrongInReview: Boolean get() = !choiceRight && band == Band.REVIEW
        val missed: Boolean get() = entry.expected != null && chosen == null
        val offBand: Boolean get() = choiceRight && chosen != null && entry.band != null && entry.band != band.name.lowercase()
        /** Higher is better: wrong accepted 0, wrong in review 1, missed 2, right but off its band 3, right 4. */
        val rank: Int get() = when {
            wrongAccepted -> 0
            wrongInReview -> 1
            missed -> 2
            offBand -> 3
            else -> 4
        }
    }

    private val json = Json

    private fun track(o: JsonObject, id: String): Track = Track(
        id = id,
        title = o["title"]!!.jsonPrimitive.content,
        artists = o["artists"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty(),
        album = o["album"]?.jsonPrimitive?.content.orEmpty(),
        durationMs = o["durationMs"]?.jsonPrimitive?.long ?: 0,
        isrc = o["isrc"]?.jsonPrimitive?.content,
        explicit = o["explicit"]?.jsonPrimitive?.booleanOrNull,
        path = o["path"]?.jsonPrimitive?.content,
    )

    fun parse(text: String): List<Entry> = text.lines().filter { it.isNotBlank() }.map { line ->
        val o = json.parseToJsonElement(line).jsonObject
        val id = o["id"]!!.jsonPrimitive.content
        val exp = o["expected"]!!.jsonPrimitive
        val p = o["policy"]?.jsonObject
        fun flag(k: String) = p?.get(k)?.jsonPrimitive?.boolean ?: false
        Entry(
            id = id, category = o["category"]!!.jsonPrimitive.content,
            source = track(o["source"]!!.jsonObject, "$id/s"),
            candidates = o["candidates"]!!.jsonArray.mapIndexed { i, c -> track(c.jsonObject, "$id/c$i") },
            expected = if (exp.isString) null else exp.int,
            band = o["band"]?.jsonPrimitive?.content,
            policy = MatchPolicy(
                strictness = p?.get("strictness")?.jsonPrimitive?.intOrNull ?: 0, explicit = p?.get("explicit")?.jsonPrimitive?.intOrNull ?: 0,
                sameAlbum = flag("sameAlbum"), studioOnly = flag("studioOnly"), artistsMayDiffer = flag("artistsMayDiffer"),
                fileNames = flag("fileNames"), explicitOnly = flag("explicitOnly"),
            ),
            aliases = (o["aliases"] as? JsonArray)?.map { g -> g.jsonArray.map { it.jsonPrimitive.content } }.orEmpty(),
        )
    }

    fun loadGold(): List<Entry> =
        parse(MatchBench::class.java.getResourceAsStream("/matchbench/gold.jsonl")!!.bufferedReader().readText())

    /** Runs [body] as the app ships: the 2.x features on, no aliases but the entry's own. */
    private fun <T> shipped(entry: Entry, body: () -> T): T {
        val was = Features.build
        Features.build = true
        ArtistAliases.reset()
        entry.aliases.forEach { ArtistAliases.teach(it) }
        try { return body() } finally { ArtistAliases.reset(); Features.build = was }
    }

    /** The Matcher as the engine calls it: the best candidate at the policy's acceptance threshold. */
    fun run(entry: Entry): Outcome = shipped(entry) {
        val best = Matcher.bestScored(entry.source, entry.candidates, entry.policy.acceptThreshold, entry.policy)
        Outcome(entry, best?.let { b -> entry.candidates.indexOfFirst { it === b.track }.takeIf { it >= 0 } }, best?.score ?: 0.0)
    }

    fun runAll(entries: List<Entry> = loadGold()): List<Outcome> = entries.map(::run)

    /** The snapshot line of an outcome: `id<TAB>chosen or none<TAB>band`. */
    fun snapshotLine(o: Outcome) = "${o.entry.id}\t${o.chosen ?: "none"}\t${o.band.name.lowercase()}"

    // ------------------------------------------------------------------ report

    private fun pct(n: Int, d: Int) = if (d == 0) "-" else String.format(Locale.ROOT, "%.1f%%", 100.0 * n / d)

    fun report(out: List<Outcome>): String = buildString {
        fun line(name: String, os: List<Outcome>) = appendLine(
            String.format(
                Locale.ROOT, "%-18s %4d  acc %6s  wrongAcc %6s  wrongRev %6s  missed %6s  review %6s  band %6s",
                name, os.size, pct(os.count { it.choiceRight }, os.size), pct(os.count { it.wrongAccepted }, os.size),
                pct(os.count { it.wrongInReview }, os.size), pct(os.count { it.missed }, os.size),
                pct(os.count { it.band == Band.REVIEW }, os.size),
                pct(os.count { it.entry.band == null || it.choiceRight && !it.offBand }, os.size),
            ),
        )
        appendLine("MatchBench: current Matcher on ${out.size} gold entries (v2 features on)")
        appendLine("acc = chosen candidate is the expected one (or none, when none is); wrongAcc = wrong and sure (no review);")
        appendLine("wrongRev = wrong but in the review band; missed = expected a match, found none; review = review band;")
        appendLine("band = right band where the entry states one")
        appendLine()
        line("ALL", out)
        appendLine()
        out.groupBy { it.entry.category }.toSortedMap().forEach { (c, os) -> line(c, os) }
        val bad = out.filter { it.rank < 4 }
        if (bad.isNotEmpty()) {
            appendLine()
            appendLine("Entries not right (${bad.size}):")
            bad.sortedBy { it.rank }.forEach { o ->
                val e = o.entry
                appendLine(
                    "  [${e.id}] ${tag(o)} expected=${e.expected ?: "none"}${e.band?.let { "/$it" }.orEmpty()} " +
                        "got=${o.chosen ?: "none"}/${o.band.name.lowercase()} score=${String.format(Locale.ROOT, "%.3f", o.score)}  " +
                        "${e.source.title} | ${e.source.artists.joinToString()}  ->  ${o.chosen?.let { e.candidates[it].title } ?: "-"}",
                )
            }
        }
    }

    private fun tag(o: Outcome) = when {
        o.wrongAccepted -> "WRONG-ACCEPTED"; o.wrongInReview -> "wrong-in-review"; o.missed -> "missed"; else -> "off-band"
    }

    // ------------------------------------------------------------------ features (input of later training)

    val FEATURE_COLUMNS = listOf(
        "entry", "category", "cand", "label", "position", "n_cands", "score", "rank_by_score", "margin_to_best_other", "same_title_count",
        "title_sim", "artist_score", "artist_known", "dur_src_ms", "dur_cand_ms", "dur_diff_ms", "dur_missing", "duration_factor", "close_length",
        "version_factor", "markers_src", "markers_cand", "remix_conflict", "imitator_differs", "album_factor", "same_album", "live_album_factor",
        "people_src", "people_cand", "people_shared", "explicit_src", "explicit_cand", "isrc_equal", "path_equal", "src_foreign", "cand_foreign",
    )

    fun featureRows(o: Outcome): List<List<String>> = shipped(o.entry) {
        val e = o.entry
        val s = Matcher.norm(e.source)
        val cs = e.candidates.map { Matcher.norm(it) }
        val scores = cs.map { Matcher.scoreN(s, it, e.policy) }
        val order = scores.indices.sortedByDescending { scores[it] }
        fun d(x: Double) = String.format(Locale.ROOT, "%.4f", x)
        fun b(x: Boolean) = if (x) "1" else "0"
        fun ex(t: Track) = Matcher.explicitOf(t)?.let { if (it) "1" else "0" } ?: "-1"
        cs.mapIndexed { i, c ->
            val sd = e.source.durationMs; val cd = c.track.durationMs
            val others = scores.filterIndexed { j, _ -> j != i }
            val ps = Matcher.people(e.source); val pc = Matcher.people(c.track)
            listOf(
                e.id, e.category, "$i", b(e.expected == i), "$i", "${cs.size}", d(scores[i]), "${order.indexOf(i) + 1}",
                d(scores[i] - (others.maxOrNull() ?: 0.0)), "${cs.count { it.title == c.title }}",
                d(Matcher.similarity(s.title, c.title)), d(Matcher.artistScore(s.artists, c.artists)), b(s.artists.isNotEmpty() && c.artists.isNotEmpty()),
                "$sd", "$cd", if (sd > 0 && cd > 0) "${kotlin.math.abs(sd - cd)}" else "-1", b(sd <= 0 || cd <= 0), d(Matcher.durationFactor(sd, cd)), b(Matcher.closeLength(sd, cd)),
                d(Matcher.versionFactor(e.source.title, c.track.title)), "${s.markers.size}", "${c.markers.size}",
                b(s.remixers.isNotEmpty() && c.remixers.isNotEmpty() && s.remixers.none { it in c.remixers }), b(s.imitator != c.imitator),
                d(Matcher.albumFactor(e.source.album, c.track.album, e.policy)), b(Matcher.sameAlbum(e.source.album, c.track.album)),
                d(Matcher.liveAlbumFactor(e.source.album, c.track.album, e.policy)),
                "${ps.size}", "${pc.size}", "${ps.count { it in pc }}", ex(e.source), ex(c.track), b(s.isrc != null && s.isrc == c.isrc),
                b(PathMatch.same(e.source.path, c.track.path)), b(s.foreign), b(c.foreign),
            )
        }
    }

    fun writeFeatures(out: List<Outcome>, file: File) {
        file.parentFile.mkdirs()
        file.printWriter().use { w ->
            w.println(FEATURE_COLUMNS.joinToString(","))
            out.forEach { o -> featureRows(o).forEach { r -> w.println(r.joinToString(",") { csv(it) }) } }
        }
    }

    private fun csv(x: String) = if (x.any { it == ',' || it == '"' || it == '\n' }) "\"" + x.replace("\"", "\"\"") + "\"" else x
}

/** `:core:matchBench`: prints the report and writes build/matchbench/features.csv; `--update-snapshot` rewrites snapshot.tsv. */
fun main(args: Array<String>) {
    val out = MatchBench.runAll()
    println(MatchBench.report(out))
    val csv = File("build/matchbench/features.csv")
    MatchBench.writeFeatures(out, csv)
    println("\nfeatures: ${csv.path} (${MatchBench.FEATURE_COLUMNS.size} columns)")
    if ("--update-snapshot" in args) {
        val f = File("src/test/resources/matchbench/snapshot.tsv")
        f.writeText(out.joinToString("\n", postfix = "\n") { MatchBench.snapshotLine(it) })
        println("snapshot rewritten: ${f.path}")
    }
}
