package com.xlollx.songport.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

/**
 * A release file is installed only when its SHA-256 is in a SHA256SUMS signed by a trusted key. Each
 * test makes its own throwaway Ed25519 keys: no real key is anywhere near the tests.
 */
class DesktopUpdateSigningTest {
    @get:Rule val tmp = TemporaryFolder()

    companion object {
        fun keyPair(): KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

        fun sign(data: ByteArray, keys: KeyPair): ByteArray = Signature.getInstance("Ed25519").run {
            initSign(keys.private)
            update(data)
            sign()
        }

        /** The public key as `openssl pkey -pubout` prints it. */
        fun pem(keys: KeyPair): String =
            "-----BEGIN PUBLIC KEY-----\n" + Base64.getEncoder().encodeToString(keys.public.encoded) + "\n-----END PUBLIC KEY-----\n"
    }

    private val asset = "Trackhop-Desktop-v0.9.1-linux.tar.gz"

    private fun sums(vararg files: Pair<String, ByteArray>): ByteArray =
        files.joinToString("") { (name, bytes) -> "${sha256Hex(bytes)}  $name\n" }.toByteArray()

    @Test fun aSignedListLetsItsFileThrough() {
        val keys = keyPair()
        val file = "the package".toByteArray()
        val list = sums(asset to file, "Trackhop-Desktop-v0.9.1-windows.msi" to "another".toByteArray())
        val verdict = DesktopUpdateSigning.expected(list, listOf(sign(list, keys)), asset, listOf(keys.public))
        assertEquals(DesktopUpdateSigning.Verdict.Listed(sha256Hex(file)), verdict)
        val f = tmp.newFile(asset).apply { writeBytes(file) }
        assertTrue(DesktopUpdateSigning.matches(f, (verdict as DesktopUpdateSigning.Verdict.Listed).sha256))
        // Any of the trusted keys will do (while one replaces another).
        assertTrue(DesktopUpdateSigning.expected(list, listOf(sign(list, keys)), asset, listOf(keyPair().public, keys.public)) is DesktopUpdateSigning.Verdict.Listed)
    }

    @Test fun aChangedFileAChangedListOrAnotherKeyIsRefused() {
        val keys = keyPair()
        val file = "the package".toByteArray()
        val list = sums(asset to file)
        val signature = sign(list, keys)
        // The file changed after the list was signed: its SHA-256 differs.
        val f = tmp.newFile(asset).apply { writeBytes("the package, changed".toByteArray()) }
        val listed = DesktopUpdateSigning.expected(list, listOf(signature), asset, listOf(keys.public)) as DesktopUpdateSigning.Verdict.Listed
        assertFalse(DesktopUpdateSigning.matches(f, listed.sha256))
        // The list changed (another file's hash put in): its signature no longer holds.
        val forged = sums(asset to "something else".toByteArray())
        assertTrue(DesktopUpdateSigning.expected(forged, listOf(signature), asset, listOf(keys.public)) is DesktopUpdateSigning.Verdict.Refused)
        // Signed, but by a key Trackhop does not trust.
        val stranger = keyPair()
        assertTrue(DesktopUpdateSigning.expected(list, listOf(sign(list, stranger)), asset, listOf(keys.public)) is DesktopUpdateSigning.Verdict.Refused)
        // A signature cut short, or not one at all.
        assertTrue(DesktopUpdateSigning.expected(list, listOf(signature.copyOf(32)), asset, listOf(keys.public)) is DesktopUpdateSigning.Verdict.Refused)
        assertTrue(DesktopUpdateSigning.expected(list, listOf("not a signature".toByteArray()), asset, listOf(keys.public)) is DesktopUpdateSigning.Verdict.Refused)
    }

    @Test fun whileTheKeyChangesEitherSignatureWillDo() {
        val old = keyPair()
        val new = keyPair()
        val list = sums(asset to "x".toByteArray())
        val both = listOf(sign(list, old), sign(list, new))
        fun ok(signatures: List<ByteArray>, vararg keys: KeyPair) = DesktopUpdateSigning.expected(list, signatures, asset, keys.map { it.public }) is DesktopUpdateSigning.Verdict.Listed
        // A version that knows only the old key, one with both, one with only the new.
        assertTrue(ok(both, old))
        assertTrue(ok(both, old, new))
        assertTrue(ok(both, new))
        assertFalse(ok(both, keyPair()))
        assertFalse(ok(listOf(sign(list, old)), new))
        // Read from beside the list.
        val f = tmp.newFile("SHA256SUMS").apply { writeBytes(list) }
        assertTrue(DesktopUpdateSigning.signatures(f).isEmpty())
        tmp.newFile("SHA256SUMS.sig").writeBytes(both[0])
        tmp.newFile("SHA256SUMS.sig2").writeBytes(both[1])
        assertEquals(both.map { it.toList() }, DesktopUpdateSigning.signatures(f).map { it.toList() })
    }

    @Test fun nothingMissingIsTakenOnTrust() {
        val keys = keyPair()
        val list = sums(asset to "x".toByteArray())
        val signature = sign(list, keys)
        fun refused(v: DesktopUpdateSigning.Verdict) = (v as DesktopUpdateSigning.Verdict.Refused).reason
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_unsigned"), refused(DesktopUpdateSigning.expected(null, listOf(signature), asset, listOf(keys.public))))
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_unsigned"), refused(DesktopUpdateSigning.expected(list, emptyList(), asset, listOf(keys.public))))
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_no_key"), refused(DesktopUpdateSigning.expected(list, listOf(signature), asset, emptyList())))
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_not_listed", "Trackhop-Desktop-v0.9.1-linux.deb"), refused(DesktopUpdateSigning.expected(list, listOf(signature), "Trackhop-Desktop-v0.9.1-linux.deb", listOf(keys.public))))
        assertFalse(DesktopUpdateSigning.matches(tmp.root.resolve("missing"), sha256Hex("x".toByteArray())))
    }

    @Test fun thePlaceholderTrustsNothingSoTheUpdaterStaysOff() {
        assertNull(DesktopUpdateSigning.publicKey(DesktopUpdateKeys.PLACEHOLDER))
        assertNull(DesktopUpdateSigning.publicKey(""))
        // (Unless this build carries desktop-update.yml's test key: -PdesktopUpdateTestKey.)
        val testKey = DesktopUpdateKeys::class.java.getResourceAsStream("/desktop-update-test-key.txt")?.use { String(it.readBytes()).trim() }.orEmpty()
        if (DesktopUpdateKeys.EMBEDDED == listOf(DesktopUpdateKeys.PLACEHOLDER) && testKey.isEmpty()) assertTrue(DesktopUpdateKeys.trusted().isEmpty())
        // The real key, once pasted, is read as openssl prints it: with or without its PEM lines.
        val keys = keyPair()
        assertEquals(keys.public, DesktopUpdateSigning.publicKey(pem(keys)))
        assertEquals(keys.public, DesktopUpdateSigning.publicKey(Base64.getEncoder().encodeToString(keys.public.encoded)))
        // Not an Ed25519 key: refused.
        val rsa = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        assertNull(DesktopUpdateSigning.publicKey(Base64.getEncoder().encodeToString(rsa.public.encoded)))
        try {
            DesktopUpdateKeys.override = listOf(keys.public)
            assertEquals(listOf(keys.public), DesktopUpdateKeys.trusted())
        } finally {
            DesktopUpdateKeys.override = null
        }
    }

    @Test fun theListIsReadAsSha256sumWritesIt() {
        val a = "a".repeat(64)
        val b = "B".repeat(64)
        val parsed = DesktopUpdateSigning.parseSums("$a  Trackhop-Desktop-v1-linux.deb\r\n$b *Trackhop-Desktop-v1-windows.msi\nnot a line\n${"c".repeat(63)}  short\n")
        assertEquals(mapOf("Trackhop-Desktop-v1-linux.deb" to a, "Trackhop-Desktop-v1-windows.msi" to b.lowercase()), parsed)
        assertNotNull(DesktopUpdateSigning.sha256(tmp.newFile("empty")))
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", DesktopUpdateSigning.sha256(tmp.root.resolve("empty")))
    }
}
