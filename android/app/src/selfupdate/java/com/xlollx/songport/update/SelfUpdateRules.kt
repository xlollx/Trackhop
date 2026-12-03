package com.xlollx.songport.update

import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import java.io.InputStream
import java.security.MessageDigest

/**
 * What the self-update decides without Android: which release asset to take, and whether a
 * downloaded APK may be handed to the installer. Tested on the JVM (SelfUpdateRulesTest).
 */
object SelfUpdateRules {
    /** Only this repository's release downloads are fetched. */
    const val DOWNLOADS = "https://github.com/xlollx/Trackhop/releases/download/"

    /** The latest release's APK, with the SHA-256 GitHub computed for it when it was uploaded. */
    data class Release(val versionName: String, val notes: String, val apkUrl: String, val sha256: String, val pageUrl: String?)

    /**
     * GitHub's "latest release" answer → the release's own APK ("Trackhop-v2.3.0.apk", never the
     * fdroid/appgallery builds of the other prerelease), or null when it lacks one we can check: no
     * such asset, a download outside [DOWNLOADS], no sha256 digest, a draft or a prerelease.
     */
    fun parse(body: String): Release? {
        val j = runCatching { parseJson(body) }.getOrNull() ?: return null
        if (j["draft"].bool == true || j["prerelease"].bool == true) return null
        val tag = j["tag_name"].str ?: return null
        val asset = j["assets"].arr.firstOrNull { it["name"].str == "Trackhop-$tag.apk" } ?: return null
        val url = asset["browser_download_url"].str?.takeIf { it.startsWith(DOWNLOADS) } ?: return null
        val sha = asset["digest"].str?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase()
            ?.takeIf { HEX64.matches(it) } ?: return null
        return Release(tag.removePrefix("v"), j["body"].str.orEmpty().trim(), url, sha, j["html_url"].str)
    }

    private val HEX64 = Regex("[0-9a-f]{64}")

    fun sha256(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
        return hex(md.digest())
    }

    /** A signing certificate as the hex SHA-256 of its bytes. */
    fun certDigest(cert: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(cert))

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    enum class Verdict { OK, BAD_HASH, WRONG_APP, NOT_NEWER, BAD_SIGNATURE }

    /** What the downloaded file is, as Android's PackageManager reads the archive. */
    data class Archive(val sha256: String, val packageName: String?, val versionCode: Long, val certs: Set<String>)

    /**
     * Whether [archive] may replace the running Trackhop: the bytes GitHub published for [release],
     * the same app, a later version, and signed by exactly the certificates the installed app has.
     */
    fun verify(release: Release, archive: Archive, ownPackage: String, ownVersionCode: Long, ownCerts: Set<String>): Verdict = when {
        !archive.sha256.equals(release.sha256, ignoreCase = true) -> Verdict.BAD_HASH
        archive.packageName != ownPackage -> Verdict.WRONG_APP
        archive.versionCode <= ownVersionCode -> Verdict.NOT_NEWER
        ownCerts.isEmpty() || archive.certs != ownCerts -> Verdict.BAD_SIGNATURE
        else -> Verdict.OK
    }
}
