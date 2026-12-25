package com.xlollx.songport.ios.prova

import com.xlollx.songport.model.Track
import com.xlollx.songport.shared.Ed25519
import com.xlollx.songport.sync.Matcher
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.measureTime

/** How long the engine's own work takes here, printed (lines "SPEED"): Kotlin/Native reads patterns and makes objects slower than the JVM. */
class SpeedTest {
    private fun songs(n: Int) = (1..n).map { Track("t$it", "${word(it)} ${word(it * 31 + 7)} (feat. Guest ${it % 700}) - Remastered 2011", listOf("The Band ${it % 300}", "Guest ${it % 700}"), "Album ${it % 500} (Deluxe Edition)", 200_000) }
    /** Words of their own, as titles have: in a list where every title is "Song number …" each song is held against all the others. */
    private fun word(n: Int): String = buildString { var x = n % 1_700 + 50; while (x > 0) { append("bdfgklmnprstvz"[x % 14]).append("aeiou"[x % 5]); x /= 14 } }
    private fun said(what: String, n: Int, block: () -> Unit) {
        val took = measureTime(block)
        println("SPEED $what: $n in ${took.inWholeMilliseconds} ms, ${took.inWholeMicroseconds / n} us each")
        assertTrue(took.inWholeSeconds < 60, what)
    }

    @Test fun theEnginesOwnWork() {
        val all = songs(5_000); val other = songs(5_000).map { it.copy(id = "x" + it.id) }
        said("titles put in order", all.size) { all.forEach { Matcher.normalizeTitle(it.title) } }
        said("songs made ready to compare", all.size) { all.forEach { Matcher.norm(it) } }
        val a = all.map { Matcher.norm(it) }; val b = other.map { Matcher.norm(it) }
        said("their versions", all.size) { a.forEach { it.versions } }
        said("their remixers", all.size) { a.forEach { it.remixers } }
        said("their people", all.size) { a.forEach { it.people } }
        said("their imitators", all.size) { a.forEach { it.imitator } }
        said("songs compared the first time", all.size) { a.forEachIndexed { i, n -> Matcher.scoreN(n, b[i]) } }
        said("songs compared again", all.size) { a.forEachIndexed { i, n -> Matcher.scoreN(n, b[i]) } }
        var index: Matcher.TrackIndex? = null
        said("a playlist made ready to look in", other.size) { index = Matcher.TrackIndex(other) }
        // Not all: a song is held against every one of its artists' in the list.
        said("songs looked for in it", 500) { all.take(500).forEach { assertTrue(index!!.best(it) != null) } }
        val key = Ed25519.newPrivateKey(); val public = Ed25519.publicKey(key); val text = "a song of a shared playlist".encodeToByteArray()
        var signed = ByteArray(0)
        said("signatures made", 50) { repeat(50) { signed = Ed25519.sign(key, text) } }
        said("signatures checked", 50) { repeat(50) { assertTrue(Ed25519.verify(public, text, signed)) } }
    }
}
