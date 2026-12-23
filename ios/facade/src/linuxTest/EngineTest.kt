@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xlollx.songport.ios.app

import com.xlollx.songport.ios.Secrets
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** What the screens do, without the screens: on this machine, against the two Navidrome of prove/navidrome.sh. */
class EngineTest {
    private fun env(name: String) = platform.posix.getenv(name)?.toKString().orEmpty()
    /** The two servers; SERVERS_AT gives other ports, as "1453" for the UI tests' own server (FakeSubsonic.swift). */
    private val at = env("SERVERS_AT").ifEmpty { "453" }
    private val a = "http://127.0.0.1:${at}3"
    private val b = "http://127.0.0.1:${at}4"

    /** What survives the app's end: its folder and the Keychain. */
    private class Phone(name: String) {
        val dir = File(platform.posix.getenv("TMPDIR")!!.toKString() + "/" + name).also { it.deleteRecursively() }
        val secrets = Kept()
    }
    private class Kept : Secrets {
        val all = HashMap<String, String>()
        /** A Keychain that answers with an error instead of "nothing there". */
        var broken = false
        override fun read(name: String) = if (broken) throw java.io.IOException("Keychain: read failed (-34018)") else all[name]
        override fun write(name: String, text: String) { all[name] = text }
        override fun delete(name: String) { all.remove(name) }
        override fun names() = all.keys.toSet()
    }
    private fun open(p: Phone) = Engine(p.dir, p.secrets, readTexts(File(env("ENGINE_TEXTS")).readText()), Dispatchers.Default)

    private suspend fun Engine.server(url: String, away: String = "", password: String = "tester", id: String? = null): String? =
        CompletableDeferred<String?>().also { d -> saveServer(id, url, away, "tester", password) { d.complete(it) } }.await()
    private suspend fun Engine.lists(server: String): List<PlaylistRow> =
        CompletableDeferred<List<PlaylistRow>>().also { d -> playlists(server) { l, e -> assertNull(e); d.complete(l) } }.await()
    private suspend fun Engine.pasted(name: String, text: String): Pair<FileRow?, String?> =
        CompletableDeferred<Pair<FileRow?, String?>>().also { d -> importText(name, text) { r, e -> d.complete(r to e) } }.await()
    private suspend fun Engine.ended(id: String): SyncRow = withTimeout(60_000) {
        while (true) { val r = state().syncs.first { it.id == id }; if (r.run == null && r.last != null) return@withTimeout r; delay(20) }
        @Suppress("UNREACHABLE_CODE") error("")
    }

    @Test fun aListGoesToTheServerOnceAndIsStillThereTomorrow() = runBlocking {
        val phone = Phone("list")
        val e = open(phone)
        assertTrue(e.state().servers.isEmpty() && e.state().syncs.isEmpty())
        assertNull(e.server(a))
        assertEquals(a.substringAfter("://"), e.state().servers.single().name)

        val csv = File(phone.dir, "in.csv").also { it.writeText(File(env("SONGS_CSV")).readText()) }
        val file = CompletableDeferred<FileRow?>().also { d -> e.importFile("Road trip.csv", csv.path) { r, err -> assertNull(err); d.complete(r) } }.await()
        assertEquals(12, assertNotNull(file).songs)
        assertEquals("Road trip", file.id)

        val name = "Road trip ${java.lang.System.currentTimeMillis()}"
        val id = e.createSync(null, file.id, file.id, "subsonic", null, name)
        assertNull(e.state().syncs.single().last)
        e.start(id)
        val r = assertNotNull(e.ended(id).last)
        assertEquals("done", r.outcome, r.error)
        assertEquals(12, r.songs)
        assertEquals(10, r.added)
        assertEquals(setOf("A Song Nobody Has", "Another Missing One"), r.notFound.map { it.title }.toSet())
        assertEquals(10, e.lists("subsonic").single { it.name == name }.songs)

        // Again: nothing twice.
        e.start(id)
        assertEquals(0, assertNotNull(e.ended(id).last).added)
        assertEquals(10, e.lists("subsonic").single { it.name == name }.songs)

        // The app closed and opened again.
        e.flush()
        val later = open(phone).state()
        assertEquals("done", later.syncs.single().last?.outcome)
        assertEquals(2, later.syncs.single().last?.notFound?.size)
        assertEquals("tester", later.servers.single().user)
        assertEquals("Road trip", later.files.single().id)
        assertTrue(!later.damaged)
        assertTrue(phone.dir.walkTopDown().filter { it.isFile }.none { "\"accessToken\"" in it.readText() }, "a password is on the disk")
    }

    @Test fun fromOneServerToAnotherStoppedAndTakenUpAgain() = runBlocking {
        val phone = Phone("servers")
        val e = open(phone)
        assertNull(e.server(a)); assertNull(e.server(b))
        assertEquals(listOf("subsonic", "subsonic@2"), e.state().servers.map { it.id })
        val stamp = java.lang.System.currentTimeMillis()

        // A long list to server b, stopped on the way.
        val (long, err) = e.pasted("Long", (1..300).joinToString("\n") { "The Testers - Test Song Number $it" })
        assertNull(err)
        val run = e.createSync(null, long!!.id, long.id, "subsonic@2", null, "Long $stamp")
        e.start(run)
        withTimeout(30_000) { while ((e.state().syncs.first { it.id == run }.run?.done ?: 0) < 20) delay(2) }
        e.stop(run)
        assertEquals("stopped", e.ended(run).last?.outcome)
        e.start(run)
        val r = e.ended(run).last!!
        assertEquals("done", r.outcome, r.error)
        assertEquals(300, e.lists("subsonic@2").single { it.name == "Long $stamp" }.songs)

        // From a to b: six songs are there, the others are said.
        val (all, _) = e.pasted("All", File(env("SONGS_CSV")).readText())
        val first = e.createSync(null, all!!.id, all.id, "subsonic", null, "All $stamp")
        e.start(first); e.ended(first)
        val from = e.lists("subsonic").single { it.name == "All $stamp" }
        val across = e.createSync("subsonic", from.id, from.name, "subsonic@2", null, "Copied $stamp")
        e.start(across)
        val c = e.ended(across).last!!
        assertEquals("done", c.outcome, c.error)
        assertEquals(6 to 4, c.added to c.notFound.size)
        assertEquals(6, e.lists("subsonic@2").single { it.name == "Copied $stamp" }.songs)

        // Forgotten, with its syncs; the other stays.
        e.removeServer("subsonic@2")
        assertEquals(listOf("subsonic"), e.state().servers.map { it.id })
        assertEquals(listOf(first), e.state().syncs.map { it.id })
        assertEquals(setOf("subsonic"), phone.secrets.names())
    }

    @Test fun whatCannotWorkIsSaid() = runBlocking {
        val phone = Phone("wrong")
        val e = open(phone)
        assertTrue("Wrong username or password" in assertNotNull(e.server(a, password = "no")))
        assertTrue("reach" in assertNotNull(e.server("http://127.0.0.1:1")))
        assertTrue(e.state().servers.isEmpty())
        // At home nobody answers: the second address does.
        assertNull(e.server("http://127.0.0.1:1", away = a))
        assertEquals(a, e.state().servers.single().away)
        assertEquals("error.no_songs", e.pasted("Nothing", "\n \n").second)
        assertTrue(e.state().files.isEmpty())
        // Its log says what happened, and neither where the server is nor who the person is.
        val log = CompletableDeferred<String>().also { d -> e.report { d.complete(it) } }.await()
        assertTrue("server saved" in log)
        assertTrue("${at}3" !in log && "tester" !in log, log)
    }

    @Test fun aRunCutShortByTheEndOfTheAppIsSaid() = runBlocking {
        val phone = Phone("cut")
        val e = open(phone)
        assertNull(e.server(a))
        val (l, _) = e.pasted("One", "Radiohead - No Surprises")
        val id = e.createSync(null, l!!.id, l.id, "subsonic", null, "Cut ${java.lang.System.currentTimeMillis()}")
        com.xlollx.songport.ios.FileValues(File(phone.dir, "kv/running.json"))[id] = "${java.lang.System.currentTimeMillis()}"
        val again = open(phone)
        assertEquals("interrupted", again.state().syncs.single().last?.outcome)
        again.start(id)
        assertEquals("done", again.ended(id).last?.outcome)
        assertEquals("done", open(phone).state().syncs.single().last?.outcome)
    }

    /** The Keychain belongs to who signed the app: signed by another Apple ID, the app finds its files and not its passwords. */
    @Test fun aLostPasswordIsAskedForAgainAndTheSyncsStay() = runBlocking {
        for (broken in listOf(false, true)) {
            val phone = Phone("lost")
            val before = open(phone)
            assertNull(before.server(a))
            val (l, _) = before.pasted("One", "Radiohead - No Surprises")
            val name = "Lost ${java.lang.System.currentTimeMillis()}"
            val id = before.createSync(null, l!!.id, l.id, "subsonic", null, name)
            before.start(id); before.ended(id); before.flush()

            phone.secrets.all.clear(); phone.secrets.broken = broken
            val e = open(phone)
            val server = e.state().servers.single()
            assertEquals(listOf(a, "tester", false), listOf(server.address, server.user, server.signedIn))
            assertEquals("subsonic", e.state().syncs.single().signIn?.id)
            assertEquals("done", e.state().syncs.single().last?.outcome)
            // Run all the same: it says so, and nothing is lost.
            e.start(id)
            assertEquals("failed", e.ended(id).last?.outcome)
            assertTrue(CompletableDeferred<String?>().also { d -> e.playlists("subsonic") { _, err -> d.complete(err) } }.await() != null)

            phone.secrets.broken = false
            assertNull(e.server(server.address, id = server.id))
            assertEquals(1, e.state().servers.size)
            assertNull(e.state().syncs.single().signIn)
            e.start(id)
            val r = e.ended(id).last!!
            assertEquals("done" to 0, r.outcome to r.added, r.error)
            assertEquals(1, e.lists("subsonic").single { it.name == name }.songs)
        }
    }
}
