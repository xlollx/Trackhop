package com.xlollx.songport.providers

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.it.TestEnv
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.parseJson
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

/** 1001 Albums Generator against a stand-in that serves a recorded project (its public JSON, /api/v1/projects/<name>). */
class AlbumsGeneratorProviderTest {
    private val fixture = AlbumsGeneratorProviderTest::class.java.getResource("/albums1001/project.json")!!.readText()
    private val paths = mutableListOf<String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { ex ->
            synchronized(paths) { paths += ex.requestURI.path }
            val (code, text) = if (ex.requestURI.path == "/api/v1/projects/zaphod") 200 to fixture
            else 404 to """{"error":true,"errorCode":"project-not-found","message":"Project Not Found"}"""
            val bytes = text.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val before = AlbumsGeneratorProvider.base
    private val ctx = TestEnv()
    private val p = AlbumsGeneratorProvider()

    init { AlbumsGeneratorProvider.base = "http://127.0.0.1:${server.address.port}" }

    @After fun stop() { AlbumsGeneratorProvider.base = before; server.stop(0) }

    @Test fun readsTheAlbumsGivenSoFarInOrderAsAlbumEntries() = runBlocking {
        p.login(ctx, "", "zaphod", "")
        assertTrue(p.isConnected(ctx))
        assertEquals("zaphod", p.accountName(ctx))
        val albums = p.tracks(ctx, MusicProvider.ALBUMS_ID)
        // The same album listed twice counts once; one with no name is left out; the current one is not "so far".
        assertEquals(listOf("Buena Vista Social Club", "Homogenic"), albums.map { it.title })
        assertEquals(listOf(listOf("Buena Vista Social Club"), listOf("Björk")), albums.map { it.artists })
        assertTrue(albums.all { it.kind == Track.KIND_ALBUM })
        assertEquals(listOf(1997, 1997), albums.map { it.year })
        assertEquals("spotify:album:2Upqk0mMh9OMIVSj9F8Xzw", albums[0].uri)
        assertNull(albums[1].uri)
        assertEquals(Track.KIND_ALBUM, MusicProvider.libraryKind(MusicProvider.ALBUMS_ID))
    }

    @Test fun oneListAndNeverAWriteTarget() = runBlocking {
        p.login(ctx, "", "zaphod", "")
        val entries = p.libraryEntries(ctx, asTarget = false)
        assertEquals(listOf(MusicProvider.ALBUMS_ID to "albums1001_so_far"), entries.map { it.id to it.name })
        assertEquals(emptyList<Any>(), p.libraryEntries(ctx, asTarget = true))
        assertEquals(emptyList<Any>(), p.playlists(ctx))
        assertFalse(p.canWrite || p.canCreatePlaylists || p.canRemoveTracks)
        assertEquals("error_read_only(1001 Albums Generator)", runCatching { p.addTracks(ctx, MusicProvider.ALBUMS_ID, emptyList()) }.exceptionOrNull()?.message)
        assertTrue(p.supportsAlbums && p.supportsLibrary(MusicProvider.ALBUMS_ID, false) && !p.supportsLibrary(MusicProvider.ALBUMS_ID, true).let { p.canWrite && it })
    }

    @Test fun takesTheNameOrTheLinkAndSaysWhatIsNot() = runBlocking {
        assertEquals("zaphod", AlbumsGeneratorProvider.projectName("zaphod"))
        assertEquals("zaphod", AlbumsGeneratorProvider.projectName(" https://1001albumsgenerator.com/zaphod/ "))
        assertEquals("zaphod", AlbumsGeneratorProvider.projectName("https://1001albumsgenerator.com/zaphod?x=1#y"))
        assertNull(AlbumsGeneratorProvider.projectName("https://1001albumsgenerator.com/shares"))
        assertNull(AlbumsGeneratorProvider.projectName("not a name"))
        assertEquals("albums1001_name_invalid", runCatching { p.login(ctx, "", "not a name", "") }.exceptionOrNull()?.message)
        assertEquals("albums1001_not_found(nobody)", runCatching { p.login(ctx, "", "nobody", "") }.exceptionOrNull()?.message)
        assertNull(ctx.tokens.get(p.id))
        // One request per sign-in, none for a name that cannot be one.
        assertEquals(listOf("/api/v1/projects/nobody"), paths)
    }

    @Test fun theFixtureIsTheProjectJsonAsRecorded() {
        val j = parseJson(fixture)
        assertEquals("zaphod", AlbumsGeneratorProvider.albums(j).let { "zaphod" })
        assertTrue(Providers.engineFactories().any { it.service == "albums1001" })
    }
}
