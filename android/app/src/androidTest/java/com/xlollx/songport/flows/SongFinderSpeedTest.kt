package com.xlollx.songport.flows

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.xlollx.songport.model.Track
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.sync.PlaylistHistory
import com.xlollx.songport.sync.SongFinder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Random

/**
 * "Where is this song?" on the machine the tests run on, with 200 playlists of 1,000 songs ([SongFinder]): the times are
 * written to the log (tag SongFinder), to be read beside the phone's name; a second is what a person waits gladly. Not
 * asked for here, where the machine has other work: how the work grows is in the core's SongFinderTest, counted.
 */
@RunWith(AndroidJUnit4::class)
class SongFinderSpeedTest {
    private val env = AndroidEnv.of(InstrumentationRegistry.getInstrumentation().targetContext.applicationContext)

    @After fun nothingLeft() { SongFinder.clear(env); PlaylistHistory.clear(env) }

    @Test
    fun aLargeLibraryIsSearched() {
        SongFinder.clear(env)
        val r = Random(7)
        val words = (1..4_000).map { n -> buildString { var x = n * 7919; repeat(3 + n % 6) { append('a' + (x % 26)); x = x / 26 + n * (it + 3) } } }
        val songs = (0 until 60_000).map { i -> Track(id = "s$i", title = listOf(words[r.nextInt(4_000)], words[r.nextInt(400)], words[r.nextInt(4_000)]).joinToString(" "), artists = listOf(words[r.nextInt(3_000)] + " " + words[r.nextInt(3_000)]), album = words[r.nextInt(4_000)], durationMs = 200_000) }
        val wanted = Track(id = "w", title = "In the End", artists = listOf("Linkin Park"), durationMs = 216_000)
        val t0 = System.nanoTime()
        for (p in 0 until 200) SongFinder.note(env, "csv", "list$p", "List $p", (0 until 1_000).map { if (it == 500 && p % 10 == 0) wanted else songs[r.nextInt(songs.size)] }, own = true)
        val written = (System.nanoTime() - t0) / 1_000_000
        assertEquals(200, SongFinder.lists(env).size)
        fun times(q: String): List<Long> = (1..5).map { val t = System.nanoTime(); SongFinder.search(env, q); (System.nanoTime() - t) / 1_000_000 }
        val one = times("in the end linkin"); val common = times(words[5]); val wrong = times("in the end linkon")
        Log.i("SongFinder", "200 x 1,000 songs on ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}: written in $written ms; one song $one ms, a common word $common ms, a letter wrong $wrong ms")
        assertEquals(20, SongFinder.search(env, "in the end linkin").songs.first().lists)
        assertEquals("a letter wrong", 20, SongFinder.search(env, "in the end linkon").songs.first().lists)
    }
}
