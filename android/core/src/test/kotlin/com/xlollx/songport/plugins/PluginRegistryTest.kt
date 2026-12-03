package com.xlollx.songport.plugins

import com.xlollx.songport.shared.Ed25519
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64

/** The registry client: the signature, the cache on disk, the daily refresh, no going back to an older index. */
class PluginRegistryTest {
    @get:Rule val tmp = TemporaryFolder()

    companion object {
        /** The test key of docs/plugins/index.sample.json.sig: sha256 of this sentence is its seed. Never a real key. */
        val TEST_SEED: ByteArray = MessageDigest.getInstance("SHA-256").digest("trackhop plugin registry TEST key, never for real use".toByteArray())
        val TEST_KEY: ByteArray = Ed25519.publicKey(TEST_SEED)
        fun sign(bytes: ByteArray, seed: ByteArray = TEST_SEED): ByteArray = Base64.getEncoder().encodeToString(Ed25519.sign(seed, bytes)).toByteArray()
        fun indexBytes(generated: String = "2026-12-03T10:00:00Z", transform: (String) -> String = { it }): ByteArray =
            transform(File(PluginManifestTest.DOCS, "index.sample.json").readText().replace("2026-12-03T10:00:00Z", generated)).toByteArray()
    }

    /** A registry server in memory: what [files] holds, and how often it was asked. */
    private class Remote {
        val files = HashMap<String, ByteArray>()
        var asked = 0
        var down = false
        suspend fun fetch(url: String): ByteArray {
            asked++
            if (down) throw IOException("offline")
            return files[url.substringAfterLast('/')] ?: throw IOException("HTTP 404")
        }
        fun publish(bytes: ByteArray, sig: ByteArray = sign(bytes)) { files["index.json"] = bytes; files["index.json.sig"] = sig }
    }

    private var clock = 1_000_000_000L
    private fun registry(remote: Remote, dir: File = tmp.root, keys: List<ByteArray> = listOf(TEST_KEY)) =
        PluginRegistry(dir, keys, "https://registry.example.org/index.json", remote::fetch) { clock }

    @Test fun theDocsSampleIsSignedByTheTestKey() {
        val r = registry(Remote())
        val i = r.verify(File(PluginManifestTest.DOCS, "index.sample.json").readBytes(), File(PluginManifestTest.DOCS, "index.sample.json.sig").readBytes())
        assertEquals(3, i.plugins.size)
    }

    @Test fun aChangedIndexOrAnotherKeyIsRefused() {
        val r = registry(Remote())
        val bytes = indexBytes()
        val tampered = indexBytes { it.replace("charts.example.org\"]", "charts.example.org\", \"evil.example.com\"]") }
        assertRefused { r.verify(tampered, sign(bytes)) }
        val other = ByteArray(32) { 7 }
        assertRefused { r.verify(bytes, sign(bytes, other)) }
        assertRefused { r.verify(bytes, "not base64!".toByteArray()) }
        // A build with no key trusts nothing.
        assertRefused { registry(Remote(), keys = emptyList()).verify(bytes, sign(bytes)) }
        // Either of two keys (a rotation) will do.
        assertEquals(3, registry(Remote(), keys = listOf(Ed25519.publicKey(other), TEST_KEY)).verify(bytes, sign(bytes)).plugins.size)
    }

    @Test fun anInvalidPluginIsLeftOutTheRestKept() {
        val bytes = indexBytes { it.replaceFirst("\"version\": \"1.0.0\"", "\"version\": \"one\"") }
        val i = registry(Remote()).verify(bytes, sign(bytes))
        assertEquals(listOf("org.example.finder", "org.example.app"), i.plugins.map { it.id })
    }

    @Test fun refreshKeepsTheIndexOnDiskAndReadsItBack() = runBlocking {
        val remote = Remote().apply { publish(indexBytes()) }
        val r = registry(remote)
        assertNull(r.index())
        r.refresh()
        assertEquals(clock, r.refreshedAt())
        // A new start: read from disk, checked again, nothing asked.
        val again = registry(remote)
        remote.asked = 0
        assertEquals(3, again.index()!!.plugins.size)
        assertEquals(0, remote.asked)
        // The file changed on disk: not trusted.
        File(tmp.root, "index.json").writeText(String(indexBytes()).replace("Example Charts", "Evil Charts"))
        assertNull(registry(remote).index())
    }

    @Test fun aFailedRefreshKeepsWhatIsHeld() = runBlocking {
        val remote = Remote().apply { publish(indexBytes()) }
        val r = registry(remote)
        r.refresh()
        remote.publish(indexBytes("2026-12-04T10:00:00Z"), sign("other".toByteArray()))
        assertFails { r.refresh() }
        assertNotNull(r.lastError)
        assertEquals("2026-12-03T10:00:00Z", r.index()!!.generated)
        remote.down = true
        assertFails { r.refresh() }
        assertEquals(3, r.index()!!.plugins.size)
    }

    @Test fun anOlderIndexIsRefused() = runBlocking {
        val remote = Remote().apply { publish(indexBytes("2026-12-03T10:00:00Z")) }
        val r = registry(remote)
        r.refresh()
        remote.publish(indexBytes("2026-11-01T10:00:00Z") { it.replace("\"play\": true", "\"play\": false") })
        assertFails { r.refresh() }
        assertTrue(r.lastError!!.contains("older"))
        assertTrue(r.index()!!.plugins.first().play)
    }

    @Test fun refreshedOnceADayAndNotHammeredWhileFailing() = runBlocking {
        val remote = Remote().apply { publish(indexBytes()) }
        val r = registry(remote)
        assertEquals(true, r.refreshIfStale())
        remote.asked = 0
        clock += 23 * 3_600_000L
        assertNull(r.refreshIfStale())
        assertEquals(0, remote.asked)
        clock += 2 * 3_600_000L
        remote.publish(indexBytes("2026-12-04T10:00:00Z"))
        assertEquals(true, r.refreshIfStale())
        assertEquals("2026-12-04T10:00:00Z", r.index()!!.generated)
        // Failing: tried again after an hour, not at every call.
        clock += 25 * 3_600_000L
        remote.down = true; remote.asked = 0
        assertEquals(false, r.refreshIfStale())
        assertNull(r.refreshIfStale())
        assertEquals(1, remote.asked)
        clock += 3_600_001L
        assertEquals(false, r.refreshIfStale())
        assertEquals(2, remote.asked)
    }

    @Test fun withoutAKeyNothingIsFetched() = runBlocking {
        val remote = Remote().apply { publish(indexBytes()) }
        val r = registry(remote, keys = emptyList())
        assertFails { r.refresh() }
        assertEquals(0, remote.asked)
        assertTrue(PluginRegistry.PINNED_KEYS.all { it.size == 32 })
    }

    private inline fun assertRefused(block: () -> Unit) {
        try { block(); fail("expected the index to be refused") } catch (_: PluginRegistry.Refused) {}
    }

    private suspend fun assertFails(block: suspend () -> Unit) {
        try { block(); fail("expected a failure") } catch (_: Exception) {}
    }
}
