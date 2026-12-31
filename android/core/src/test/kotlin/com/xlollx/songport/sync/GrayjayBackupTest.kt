package com.xlollx.songport.sync

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.model.Track
import com.xlollx.songport.providers.Providers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/** Playlists for Grayjay: the file read as Grayjay's public source reads one. */
class GrayjayBackupTest {
    @After fun tearDown() { Providers.testDoubles = emptyList() }

    private fun song(id: String) = NewPipeBackup.Song(id, "Tall Grass", "Paper Owls", 201_000)
    private fun files(b: ByteArray) = LinkedHashMap<String, String>().also { m -> ZipInputStream(b.inputStream()).use { z -> while (true) { val e = z.nextEntry ?: break; m[e.name] = z.readBytes().decodeToString() } } }

    /** What Grayjay makes of one text of `stores/Playlists`: a heading passed over, the name up to ":::", then the addresses. */
    private fun asGrayjay(text: String): Pair<String, List<String>> {
        val body = if (text.startsWith("@/") && "\n" in text) text.substringAfter("\n") else text
        val lines = body.split("\n")
        return lines[0].substringBefore(":::") to lines.drop(1).filter { it.isNotEmpty() }
    }
    private fun write(vararg lists: NewPipeBackup.Entry): Pair<List<NewPipeBackup.Added>, List<Pair<String, List<String>>>> {
        val out = ByteArrayOutputStream(); val added = GrayjayBackup.write(lists.toList(), out); val f = files(out.toByteArray())
        assertEquals(listOf("exportInfo", "stores/Playlists"), f.keys.toList())
        assertEquals(mapOf("version" to "1"), Json.decodeFromString<Map<String, String>>(f.getValue("exportInfo")))
        return added to Json.decodeFromString<List<String>>(f.getValue("stores/Playlists")).map(::asGrayjay)
    }
    private fun url(id: String) = "https://www.youtube.com/watch?v=$id"

    @Test fun playlistsAsItsOwnExportHasThem() {
        val (added, read) = write(
            NewPipeBackup.Entry("Road trip", listOf(song("aaaaaaaaaa1"), song("aaaaaaaaaa2"), song("aaaaaaaaaa1"))), NewPipeBackup.Entry("Road trip", listOf(song("aaaaaaaaaa3"))),
            NewPipeBackup.Entry("Empty", emptyList()), NewPipeBackup.Entry("No video", listOf(song("not one"))),
        )
        assertEquals(listOf(NewPipeBackup.Added("Road trip", 3), NewPipeBackup.Added("Road trip (2)", 1)), added)
        assertEquals(listOf("Road trip" to listOf(url("aaaaaaaaaa1"), url("aaaaaaaaaa2"), url("aaaaaaaaaa1")), "Road trip (2)" to listOf(url("aaaaaaaaaa3"))), read)
    }

    @Test fun aNameIsReadWholeWhateverIsInIt() {
        for ((name, there) in listOf("Two\nlines" to "Two lines", "a:::b" to "a:b", "@/Playlist" to "@ /Playlist", "@home" to "@home", "\"Quoted\" è \\ 夏" to "\"Quoted\" è \\ 夏", " " to "Trackhop"))
            assertEquals(listOf(there to listOf(url("aaaaaaaaaa1"))), write(NewPipeBackup.Entry(name, listOf(song("aaaaaaaaaa1")))).second)
    }

    @Test fun aServicesPlaylistsAreFoundOnYouTube() = runBlocking {
        val env = ContractEnv(); val a = MemoryService("ma"); Providers.testDoubles = listOf(a)
        a.lists["p"] = mutableListOf(Track("a-1", "Tall Grass", listOf("Paper Owls")), Track("a-2", "Slow Ferry", listOf("Harbour Lights Club")))
        env.store.putMatches(mapOf(com.xlollx.songport.data.FileStore.cacheKey("ma", "a-1", "youtube") to "aaaaaaaaaa1"), auto = true)
        val out = ByteArrayOutputStream()
        val o = GrayjayBackup.export(env, a, listOf(com.xlollx.songport.model.Playlist("p", "Road trip")), out, search = null)
        assertEquals(listOf(NewPipeBackup.Added("Road trip", 1)), o.added); assertEquals(listOf("a-2"), o.left.getValue("Road trip").map { it.id })
        assertTrue(files(out.toByteArray()).getValue("stores/Playlists").contains("aaaaaaaaaa1"))
        val none = ByteArrayOutputStream()
        assertTrue(GrayjayBackup.export(env, a, emptyList(), none, search = null).added.isEmpty()); assertEquals("no file without a song", 0, none.size())
    }

    @Test fun typedInASearch() { assertTrue(GrayjayBackup.named("Grayjay")); assertTrue(GrayjayBackup.named("gray")); assertFalse(GrayjayBackup.named("gr")); assertFalse(GrayjayBackup.named("newpipe")) }
}
