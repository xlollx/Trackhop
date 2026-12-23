package com.xlollx.songport.server

import java.io.File
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * The keys Trackhop Desktop trusts for its own updates. Each `server-v…` release carries
 * `SHA256SUMS` (the SHA-256 of every file, as `sha256sum` writes them) and `SHA256SUMS.sig`, an
 * Ed25519 signature of that file, made with a private key the maintainer keeps (packaging/README.md,
 * "Desktop updates: the signing key"). Only the public half is here.
 *
 * While [EMBEDDED] holds only the placeholder, no key is trusted and Trackhop never installs an
 * update itself: the notice links to the release, as before.
 */
internal object DesktopUpdateKeys {
    /** Stands for the real key until the maintainer's public key replaces it. */
    const val PLACEHOLDER = "PASTE-THE-ED25519-PUBLIC-KEY-HERE"

    /**
     * The public keys, as `openssl pkey -pubout` prints them between its BEGIN and END lines (the
     * base64 of the key's SubjectPublicKeyInfo, 60 characters for Ed25519). More than one while a
     * key is being replaced: a release signed by any of them is accepted.
     */
    val EMBEDDED: List<String> = listOf(PLACEHOLDER)

    /**
     * A key built in by `gradle -PdesktopUpdateTestKey=<base64>` (desktop-update.yml): the CI's own
     * throwaway key, for its end-to-end test. Releases are built without it.
     */
    private const val TEST_KEY_RESOURCE = "/desktop-update-test-key.txt"

    /** Set by tests instead of the keys above. */
    @Volatile internal var override: List<PublicKey>? = null

    private val testKey: PublicKey? by lazy {
        DesktopUpdateKeys::class.java.getResourceAsStream(TEST_KEY_RESOURCE)?.use { String(it.readBytes()) }?.let { DesktopUpdateSigning.publicKey(it) }
    }

    /** True in the builds of desktop-update.yml, which carry [testKey]; never in a release (sign-release.sh looks). */
    val testBuild: Boolean get() = testKey != null

    /** The keys a release may be signed with; none while only the placeholder is there. */
    fun trusted(): List<PublicKey> = override ?: (EMBEDDED.mapNotNull { DesktopUpdateSigning.publicKey(it) } + listOfNotNull(testKey))
}

/** Checking a downloaded release file: its SHA-256 against a signed SHA256SUMS. */
internal object DesktopUpdateSigning {
    const val SUMS = "SHA256SUMS"
    const val SIGNATURE = "SHA256SUMS.sig"

    /**
     * A release's other signature while the key is being changed: SHA256SUMS.sig by the old key, for the
     * versions that know only that one, and this one by the new key. Either will do.
     */
    const val SIGNATURE2 = "SHA256SUMS.sig2"

    /** The signatures beside [sums], as they were downloaded. */
    fun signatures(sums: File): List<ByteArray> = listOf(SIGNATURE, SIGNATURE2).map { File(sums.parentFile, it) }.filter { it.isFile && it.length() < 10_000 }.map { it.readBytes() }

    /** An Ed25519 public key from the base64 of its SubjectPublicKeyInfo, with or without the PEM lines; null when it is not one. */
    fun publicKey(text: String): PublicKey? = runCatching {
        val body = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("-----") }.joinToString("")
        val der = Base64.getDecoder().decode(body)
        KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(der))
    }.getOrNull()

    /** True when [signature] (64 bytes, as `openssl pkeyutl -sign -rawin` writes it) signs [data] with one of [keys]. */
    fun signedBy(data: ByteArray, signature: ByteArray, keys: List<PublicKey>): Boolean = keys.any { key ->
        runCatching {
            Signature.getInstance("Ed25519").run {
                initVerify(key)
                update(data)
                verify(signature)
            }
        }.getOrDefault(false)
    }

    /**
     * The lines of a SHA256SUMS: file name to its lowercase SHA-256. `sha256sum`'s two forms ("hash  name",
     * and "hash *name" for binary mode), Windows line ends; anything else is left out.
     */
    fun parseSums(text: String): Map<String, String> = text.lineSequence().mapNotNull { line ->
        Regex("""^([0-9a-fA-F]{64}) [ *](.+)$""").find(line.trimEnd('\r'))?.let { m -> m.groupValues[2].trim() to m.groupValues[1].lowercase() }
    }.toMap()

    fun sha256(file: File): String = file.inputStream().use { input ->
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Why a file may or may not be installed. */
    sealed class Verdict {
        /** Signed and listed: the SHA-256 it must have. */
        data class Listed(val sha256: String) : Verdict()
        data class Refused(val reason: String) : Verdict()
    }

    /**
     * The SHA-256 [asset] must have, from [sums] when one of [signatures] proves they are Trackhop's;
     * refused otherwise. No trusted key, no signature, a signature by another key, a
     * file not listed: all refused, and nothing is installed.
     */
    fun expected(sums: ByteArray?, signatures: List<ByteArray>, asset: String, keys: List<PublicKey>): Verdict = when {
        keys.isEmpty() -> Verdict.Refused(DesktopUpdateTexts.t("desktop_update_why_no_key"))
        sums == null -> Verdict.Refused(DesktopUpdateTexts.t("desktop_update_why_unsigned"))
        signatures.isEmpty() -> Verdict.Refused(DesktopUpdateTexts.t("desktop_update_why_unsigned"))
        signatures.none { signedBy(sums, it, keys) } -> Verdict.Refused(DesktopUpdateTexts.t("desktop_update_why_bad_signature"))
        else -> parseSums(String(sums, Charsets.UTF_8))[asset]?.let { Verdict.Listed(it) } ?: Verdict.Refused(DesktopUpdateTexts.t("desktop_update_why_not_listed", asset))
    }

    /** True when [file]'s SHA-256 is [sha256]. */
    fun matches(file: File, sha256: String): Boolean = file.isFile && MessageDigest.isEqual(sha256(file).toByteArray(), sha256.lowercase().toByteArray())
}
