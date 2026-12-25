package com.xlollx.songport.data

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.notify.Notify
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.Random
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The encrypted file a piece at a time ([EncryptedPieces]): the very bytes of the platform's own AES-GCM, which 2.4.6 and 2.5.0 use. */
class EncryptedPiecesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val random = Random(260)
    private fun bytes(n: Int) = ByteArray(n).also(random::nextBytes)

    private fun platform(mode: Int, key: ByteArray, nonce: ByteArray, aad: ByteArray, text: ByteArray): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run {
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        updateAAD(aad)
        doFinal(text)
    }

    /** A known answer (GCM's test case 16: 256-bit key, 60 bytes of text, 20 beside it), so that not both can be wrong together. */
    @Test fun theKnownAnswer() {
        fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val sealed = ByteArrayOutputStream()
        EncryptedPieces.seal(
            sealed, hex("feffe9928665731c6d6a8f9467308308feffe9928665731c6d6a8f9467308308"), hex("cafebabefacedbaddecaf888"), hex("feedfacedeadbeeffeedfacedeadbeefabaddad2"),
        ) { it.write(hex("d9313225f88406e5a55909c5aff5269a86a7a9531534f7da2e4c303d8a318a721c3c0c95956809532fcf0e2449a6b525b16aedf5aa0de657ba637b39")) }
        assertEquals(
            "522dc1f099567d07f47f37a32a84427d643a8cdcbfe5c0c97598a2bd2555d1aa8cb08e48590dbb3da7b08b1056828838c5f61e6393ba7a0abcc9f662" + "76fc6ece0f4e1768cddf8853bb2d551b",
            Base64.getDecoder().decode(sealed.toByteArray()).joinToString("") { "%02x".format(it) },
        )
    }

    @Test fun theSameBytesAsThePlatforms() {
        for (size in (0..70) + listOf(4095, 4096, 4097, 65_535, 65_536, 65_537, 300_001)) {
            val key = bytes(32); val nonce = bytes(12); val aad = bytes(random.nextInt(70)); val text = bytes(size)
            val sealed = ByteArrayOutputStream()
            EncryptedPieces.seal(sealed, key, nonce, aad) { out ->
                var at = 0
                while (at < size) { val n = minOf(size - at, 1 + random.nextInt(5000)); out.write(text, at, n); at += n }
            }
            val got = Base64.getDecoder().decode(sealed.toByteArray())
            assertArrayEquals("$size bytes", platform(Cipher.ENCRYPT_MODE, key, nonce, aad, text), got)
            assertTrue(EncryptedPieces.matches(got::inputStream, got.size.toLong(), key, nonce, aad))
            assertArrayEquals(text, EncryptedPieces.text(got::inputStream, got.size.toLong(), key, nonce).use { it.readBytes() })
            // One bit changed anywhere, in the text or in the tag, or another key.
            val at = random.nextInt(got.size)
            got[at] = (got[at].toInt() xor (1 shl random.nextInt(8))).toByte()
            assertFalse("$size bytes, $at changed", EncryptedPieces.matches(got::inputStream, got.size.toLong(), key, nonce, aad))
            assertFalse(EncryptedPieces.matches(got::inputStream, got.size.toLong(), bytes(32), nonce, aad))
        }
    }

    private val password = "correct-horse-1"
    private fun phone() = ContractEnv().apply {
        com.xlollx.songport.providers.LocalFilesProvider.dir(this).let { d ->
            File(d, "Città.csv").writeText("Title,Artist\nSong,Björk 中\n")
            File(d, "Big.csv").writeText("Title,Artist\n" + "\"A \"\"song\"\"\",Somebody\n".repeat(20_000))
        }
        tokens.set("spotify", Tokens(accessToken = "token-a"))
        Notify.put(this, Notify.Channel("t1", Notify.Kind.TELEGRAM, "Chat", true, setOf(Notify.Event.FAILED), mapOf("token" to "1:BOT", "chat" to "7")))
    }

    private fun written(env: ContractEnv) = ByteArrayOutputStream().also {
        EncryptedBackup.write(env, it, "Trackhop test (Android)", EncryptedBackup.collect(env), password.toCharArray(), deviceName = "Phone A")
    }.toString("UTF-8")

    private fun locked(text: String): EncryptedBackup.Locked? = EncryptedBackup.locked(text.byteInputStream(), tmp.root)

    /** What a version that reads it whole finds inside: the plain file's own JSON, the channels and the secrets with it. */
    @Test fun theFileIsTheOneItAlwaysWas() {
        val env = phone()
        val text = written(env)
        val e = Json.parseToJsonElement(text).jsonObject
        assertEquals(listOf("format", "version", "cipher", "kdf", "salt", "nonce", "ciphertext"), e.keys.toList())
        val b64 = Base64.getDecoder()
        fun field(k: String) = b64.decode(e[k]!!.jsonPrimitive.content)
        val key = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(javax.crypto.spec.PBEKeySpec(password.toCharArray(), field("salt"), 600_000, 256)).encoded
        val inside = String(platform(Cipher.DECRYPT_MODE, key, field("nonce"), "trackhop-config-encrypted/1/AES-256-GCM/PBKDF2WithHmacSHA256/600000/256".toByteArray(), field("ciphertext")))
        val snapshot = ConfigBackup.read(inside)
        assertEquals(ConfigBackup.read(ConfigBackup.export(env, "Trackhop test (Android)", now = snapshot.writtenAt, deviceName = "Phone A")), snapshot)
        assertEquals(setOf("Città", "Big"), snapshot.files.keys)
        assertEquals(listOf("t1"), Notify.inBackup(inside).map { it.id })
        assertEquals("token-a", EncryptedBackup.unwrap(text, password.toCharArray()).secrets.vault["spotify"]?.accessToken)
    }

    /** Written whole, as before, and laid out in other ways: read from disk, which keeps nothing of it. */
    @Test fun itIsReadFromTheDisk() {
        val env = phone()
        val plain = Notify.intoBackup(env, ConfigBackup.export(env, "Trackhop test (Android)"))
        val whole = EncryptedBackup.wrap(plain, EncryptedBackup.collect(env), password.toCharArray())
        val one = Json.parseToJsonElement(whole).jsonObject
        val other = kotlinx.serialization.json.JsonObject(one.entries.reversed().associate { it.key to it.value }).toString().replace("/", "\\/")
        for (text in listOf(whole, one.toString(), other, "\uFEFF" + whole, whole.replace("\n", "\r\n"), written(env))) {
            locked(text)!!.use { l ->
                assertEquals(1, tmp.root.list()!!.size)
                assertEquals("Wrong password, or the file was changed: nothing was imported.", runCatching { l.contents("another-horse-1".toCharArray()) }.exceptionOrNull()?.message)
                val c = l.contents(password.toCharArray())
                assertEquals(ConfigBackup.read(plain).files, c.snapshot.files)
                assertEquals(listOf("t1"), c.channels.map { it.id })
                assertEquals("token-a", c.secrets.vault["spotify"]?.accessToken)
            }
            assertEquals(emptyList<String>(), tmp.root.list()!!.toList())
        }
    }

    @Test fun whatIsNotOneIsSaidAsBefore() {
        val env = phone()
        val plain = ConfigBackup.export(env, "Trackhop test (Android)")
        val whole = written(env)
        fun read(text: String) = File(tmp.root, "chosen").let { f -> f.writeText(text); try { EncryptedBackup.read(f, tmp.root) } finally { f.delete() } }
        fun why(text: String) = (runCatching { read(text) }.exceptionOrNull() as ConfigBackup.Unreadable).why
        for (text in listOf(plain, "\uFEFF" + plain, Json.parseToJsonElement(plain).toString())) {
            assertNull(locked(text))
            assertEquals(ConfigBackup.read(plain), (read(text) as EncryptedBackup.Plain).snapshot)
        }
        assertEquals(listOf("t1"), (read(Notify.intoBackup(env, plain)) as EncryptedBackup.Plain).channels.map { it.id })
        for (cut in listOf(1, 3, 40, whole.length / 2, whole.length - 60)) assertEquals("$cut", ConfigBackup.Unread.NOT_WHOLE, why(whole.dropLast(cut)))
        for (cut in listOf(2, plain.length / 2)) assertEquals(ConfigBackup.Unread.NOT_WHOLE, why(plain.dropLast(cut)))
        assertEquals(ConfigBackup.Unread.NOT_WHOLE, why(""))
        assertEquals(ConfigBackup.Unread.NEWER, why(plain.replace("\"version\": 1", "\"version\": 9")))
        for (text in listOf("Title,Artist", "Title,\"Artist", "{\"format\":\"another\",\"a\":1}", "{\"format\":\"another\",\"a", "{}", "[1,2]", "x".repeat(2_000_000))) assertEquals(text.take(30), ConfigBackup.Unread.NOT_OURS, why(text))
        assertEquals(emptyList<String>(), tmp.root.list()!!.toList())
        // The sealed bytes changed, the envelope whole: the password's error, as before.
        val at = whole.indexOf("\"ciphertext\"") + 40
        val changed = whole.substring(0, at) + (if (whole[at] == 'A') 'B' else 'A') + whole.substring(at + 1)
        locked(changed)!!.use { l -> assertTrue(runCatching { l.contents(password.toCharArray()) }.exceptionOrNull() is EncryptedBackup.WrongPassword) }
        assertTrue(runCatching { platform(Cipher.DECRYPT_MODE, bytes(32), bytes(12), bytes(3), bytes(40)) }.exceptionOrNull() is AEADBadTagException)
    }

    /** Wherever a plain set-up was cut, the same is said of it, while it can still be told for ours: also in what 2.6.0 writes for a sync with the user's own files. */
    @Test fun aSetUpCutAnywhereIsNotWhole() {
        val env = ContractEnv()
        env.store.upsertJob(com.xlollx.songport.model.SyncJob("j", "Città", com.xlollx.songport.model.PlaylistRef("spotify", "a", "a"), com.xlollx.songport.model.PlaylistRef("deezer", "b", "b"), mirrorRemovals = true, ownFiles = true))
        env.store.update { it.copy(ownFiles = mapOf("j" to setOf("x"))) }
        val text = ConfigBackup.export(env, "test")
        assertTrue("the removals of such a sync are in the file", "ownFilesRemovals" in text)
        val file = File(tmp.root, "cut")
        val told = text.indexOf("trackhop-config") + "trackhop-config".length + 1
        val wrong = (told until text.length).filter { n ->
            file.writeText(text.take(n))
            (runCatching { EncryptedBackup.read(file, tmp.root) }.exceptionOrNull() as? ConfigBackup.Unreadable)?.why != ConfigBackup.Unread.NOT_WHOLE
        }
        assertEquals("cut after so many characters of ${text.length}", emptyList<Int>(), wrong)
    }

    /** A file made to keep who reads it busy (a server takes them from its page): each is gone through once, and nothing piles up. */
    @Test(timeout = 20_000) fun aFileMadeToBeSlowIsNot() {
        fun why(text: String) = (runCatching { File(tmp.root, "chosen").let { f -> f.writeText(text); EncryptedBackup.read(f, tmp.root) } }.exceptionOrNull() as ConfigBackup.Unreadable).why
        val many = "\"a\":\"\",".repeat(120_000)
        assertEquals(ConfigBackup.Unread.NOT_OURS, why("{$many\"b\":1}"))
        assertEquals(ConfigBackup.Unread.NOT_WHOLE, why("{\"format\":\"${EncryptedBackup.FORMAT}\",$many"))
        assertEquals(ConfigBackup.Unread.NOT_OURS, why("[".repeat(900_000)))
        val slashes = "{\"format\":\"${EncryptedBackup.FORMAT}\",\"ciphertext\":\"" + "\\".repeat(900_000)
        assertEquals(ConfigBackup.Unread.NOT_WHOLE, why(slashes))
        // Whole and ours, but not as this version knows it.
        assertEquals(ConfigBackup.Unread.NEWER, why("$slashes\"}"))
    }

    /** Each File playlist is read when its turn comes: one deleted after the backup began is left out, and the backup goes on. */
    @Test fun aPlaylistDeletedMeanwhileDoesNotStopIt() {
        val env = ContractEnv()
        val dir = com.xlollx.songport.providers.LocalFilesProvider.dir(env)
        val text = "Title,Artist\n" + "A song,Somebody\n".repeat(20_000)
        for (name in listOf("One", "Two", "Three")) File(dir, "$name.csv").writeText(text)
        // The first piece goes out half way through the first playlist.
        val out = object : ByteArrayOutputStream() {
            override fun write(b: ByteArray, off: Int, len: Int) { super.write(b, off, len); dir.listFiles()!!.forEach { it.delete() } }
        }
        ConfigBackup.write(env, out, "Trackhop test (Android)")
        assertEquals(listOf(text), ConfigBackup.read(out.toString("UTF-8")).files.values.toList())
    }
}
