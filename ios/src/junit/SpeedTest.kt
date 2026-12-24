package com.xlollx.songport.ios.prova

import com.xlollx.songport.model.Track
import com.xlollx.songport.shared.Ed25519
import com.xlollx.songport.sync.Matcher
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.measureTime

/** How long the engine's own work takes here, printed (lines "SPEED"): Kotlin/Native reads patterns and makes objects slower than the JVM. */
class SpeedTest {
    private fun songs(n: Int) = (1..n).map { Track("t$it", "Song number $it (feat. Somebody Else) - Remastered 2011", listOf("The Band ${it % 300}", "Somebody Else"), "Album ${it % 500} (Deluxe Edition)", 200_000) }
    private fun said(what: String, n: Int, block: () -> Unit) {
        val took = measureTime(block)
        println("SPEED $what: $n in ${took.inWholeMilliseconds} ms, ${took.inWholeMicroseconds / n} us each")
        assertTrue(took.inWholeSeconds < 60, what)
    }

    @Test fun theEnginesOwnWork() {
        val all = songs(5_000); val other = songs(5_000).map { it.copy(id = "x" + it.id) }
        said("titles put in order", all.size) { all.forEach { Matcher.normalizeTitle(it.title) } }
        said("songs compared", all.size) { all.forEachIndexed { i, t -> Matcher.score(t, other[i]) } }
        var index: Matcher.TrackIndex? = null
        said("a playlist made ready to look in", other.size) { index = Matcher.TrackIndex(other) }
        said("songs looked for in it", all.size) { all.forEach { assertTrue(index!!.best(it) != null) } }
        val key = Ed25519.newPrivateKey(); val public = Ed25519.publicKey(key); val text = "a song of a shared playlist".encodeToByteArray()
        var signed = ByteArray(0)
        said("signatures made", 50) { repeat(50) { signed = Ed25519.sign(key, text) } }
        said("signatures checked", 50) { repeat(50) { assertTrue(Ed25519.verify(public, text, signed)) } }
    }
}
