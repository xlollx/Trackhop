package com.xlollx.songport.update

import com.xlollx.songport.net.arr
import com.xlollx.songport.net.bool
import com.xlollx.songport.net.get
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest

/**
 * What the self-update decides without Android: which release asset to take, when the quiet install
 * may run, and whether a downloaded APK may be handed to the installer. Tested on the JVM
 * (SelfUpdateRulesTest).
 */
object SelfUpdateRules {
    /** Only this repository's release downloads are fetched. */
    const val DOWNLOADS = "https://github.com/xlollx/Trackhop/releases/download/"

    /**
     * The quiet install takes only releases out for this long: a bad release (a taken-over account
     * builds one signed with the real key in CI) can be pulled before it reaches phones without a tap.
     */
    const val QUIET_AFTER_MS = 3L * 24 * 60 * 60 * 1000

    /** A refused version is not downloaded again before this. */
    const val RETRY_AFTER_MS = 12L * 60 * 60 * 1000

    /** The latest release's APK, with the SHA-256 GitHub computed for it when it was uploaded. */
    data class Release(
        val versionName: String, val notes: String, val apkUrl: String, val sha256: String, val pageUrl: String?,
        val publishedAt: Long = 0, val size: Long = 0,
    )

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
        val published = j["published_at"].str?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
        return Release(tag.removePrefix("v"), j["body"].str.orEmpty().trim(), url, sha, j["html_url"].str, published, asset["size"].long ?: 0L)
    }

    private val HEX64 = Regex("[0-9a-f]{64}")

    /** Out for [QUIET_AFTER_MS] at [now]; a release with no date never qualifies. */
    fun quietDue(publishedAt: Long, now: Long): Boolean = publishedAt > 0 && now - publishedAt >= QUIET_AFTER_MS

    /** False only for the version refused less than [RETRY_AFTER_MS] ago: no new download meanwhile. */
    fun mayRetry(refused: String?, refusedAt: Long, versionName: String, now: Long): Boolean =
        refused != versionName || now - refusedAt >= RETRY_AFTER_MS

    /** App stores that may ship this same APK: they update it, Trackhop only tells. */
    private val STORES = setOf(
        "com.android.vending", "com.sec.android.app.samsungapps", "com.huawei.appmarket", "com.xiaomi.market",
        "com.xiaomi.mipicks", "com.heytap.market", "com.oppo.market", "com.bbk.appstore", "com.amazon.venezia",
    )

    /**
     * Whether Trackhop may install its own update when [installer] put it on the phone: nobody (adb),
     * itself, or Android's own package installer (the GitHub APK opened from the browser or a file
     * manager). Any other app (an F-Droid client with the IzzyOnDroid repository, Obtainium, a store)
     * keeps it up to date itself: Trackhop then only shows the notice.
     */
    fun installerAllowed(installer: String?, own: String, installerIsSystem: Boolean): Boolean =
        installer == null || installer == own || (installerIsSystem && installer !in STORES)

    /** What the quiet install sees when its turn comes. */
    data class Conditions(
        val autoOn: Boolean, val checksOn: Boolean, val debugBuild: Boolean, val canInstall: Boolean, val ownInstaller: Boolean,
        val installerAllowed: Boolean, val publishedAt: Long, val now: Long,
        val charging: Boolean, val unmetered: Boolean, val foreground: Boolean, val syncing: Boolean,
    )

    enum class Quiet { SKIP, LATER, GO }

    /** [Quiet.SKIP] when it must not happen at all, [Quiet.LATER] when only the moment is wrong. */
    fun quiet(c: Conditions): Quiet = when {
        !c.autoOn || !c.checksOn || c.debugBuild || !c.canInstall || !c.ownInstaller || !c.installerAllowed -> Quiet.SKIP
        !quietDue(c.publishedAt, c.now) || !c.charging || !c.unmetered || c.foreground || c.syncing -> Quiet.LATER
        else -> Quiet.GO
    }

    /** Hashes [input] while copying it to [out]: the hex SHA-256 of exactly the bytes written. */
    fun copyHashing(input: InputStream, out: OutputStream): String {
        val digest = DigestInputStream(input, MessageDigest.getInstance("SHA-256"))
        digest.copyTo(out, 64 * 1024)
        return hex(digest.messageDigest.digest())
    }

    /**
     * Copies [input] into [out] (the install session) and says whether the bytes written are
     * [expectedSha]. On false the caller abandons the session: what is installed is what was checked.
     */
    fun copyChecked(input: InputStream, out: OutputStream, expectedSha: String): Boolean =
        copyHashing(input, out).equals(expectedSha, ignoreCase = true)

    /** A signing certificate as the hex SHA-256 of its bytes. */
    fun certDigest(cert: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(cert))

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    /** The SHA-256 of everything [input] holds (a download kept from an earlier try, read again). */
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

    /** What marks a downloaded, checked APK as [release]'s own: kept with it, so a later try needs no new download. */
    fun readyKey(release: Release): String = "${release.versionName}|${release.sha256.lowercase()}"

    /**
     * The update screen goes on by itself, without another tap: the person asked for the update (the
     * bell's or the notice's Update, or Allow before the setting), Android lets Trackhop install, nothing
     * runs yet, and on mobile data either they tapped Update on the screen that says the size or the
     * file is already downloaded.
     */
    fun goOn(asked: Boolean, canInstall: Boolean, busy: Boolean, metered: Boolean, meteredOk: Boolean, downloaded: Boolean): Boolean =
        asked && canInstall && !busy && (!metered || meteredOk || downloaded)

    /** A file of this repository at the release's tag (its localized notes, its versionCode). */
    fun rawUrl(versionName: String, path: String) = "https://raw.githubusercontent.com/xlollx/Trackhop/v$versionName/$path"

    /** The release's versionCode, from android/app/build.gradle at its tag. */
    fun versionCode(buildGradle: String): Long? =
        Regex("""(?m)^\s*versionCode\s+(\d+)\s*$""").find(buildGradle)?.groupValues?.get(1)?.toLongOrNull()

    private val CHANGELOG_DIRS = mapOf(
        "en" to "en-US", "it" to "it-IT", "fr" to "fr-FR", "de" to "de-DE", "es" to "es-ES", "pt" to "pt-BR",
        "pl" to "pl-PL", "ru" to "ru-RU", "tr" to "tr-TR", "zh" to "zh-CN", "ja" to "ja-JP", "ko" to "ko-KR",
    )

    /** The fastlane changelog folders to try for the app's [language], its own first, then English. */
    fun changelogDirs(language: String): List<String> =
        listOfNotNull(CHANGELOG_DIRS[language.lowercase()], "en-US").distinct()

    /**
     * A fastlane changelog fetched for [versionName], or null when it is not that release's (another
     * version's file, an error page): it must name the version. Its "Trackhop X.Y.Z." opening goes, the
     * screen's title says it.
     */
    fun changelog(text: String, versionName: String): String? {
        val t = text.replace("\r\n", "\n").trim()
        if (t.isEmpty() || t.length > 4000 || !t.contains(versionName) || t.startsWith("<")) return null
        return t.replaceFirst(Regex("""^Trackhop\s+v?${Regex.escape(versionName)}\.?\s*"""), "").trim().ifEmpty { null }
    }

    /**
     * GitHub's release body made readable: no HTML comments (the VirusTotal table between its markers
     * goes with them), no "Full Changelog" link, headings without their "#", "* x by @u in URL" as "• x",
     * no bare links, at most one blank line in a row. GitHub's own "What's Changed" heading goes too:
     * the screen has its own title.
     */
    fun cleanNotes(body: String): String {
        var s = body.replace("\r\n", "\n")
        s = Regex("""<!--\s*virustotal\s*-->.*?(<!--\s*/virustotal\s*-->|$)""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).replace(s, "")
        s = Regex("""<!--.*?(-->|$)""", RegexOption.DOT_MATCHES_ALL).replace(s, "")
        val out = mutableListOf<String>()
        for (raw in s.lines()) {
            val line = raw.trimEnd()
            val t = line.trim()
            if (t.isEmpty()) { out += ""; continue }
            if (Regex("""(?i)^\**\s*full changelog""").containsMatchIn(t)) continue
            if (t.startsWith("|") || Regex("""^[-*_=]{3,}$""").matches(t)) continue
            val heading = Regex("""^#{1,6}\s+(.*)$""").find(t)?.groupValues?.get(1)
            if (heading != null) {
                val h = inline(heading)
                if (h.isNotEmpty() && !h.equals("What's Changed", ignoreCase = true)) out += h
                continue
            }
            val bullet = Regex("""^[*+-]\s+(.*)$""").find(t)?.groupValues?.get(1)
            if (bullet != null) {
                val b = inline(bullet)
                if (b.isNotEmpty()) out += "• $b"
                continue
            }
            inline(t).takeIf { it.isNotEmpty() }?.let { out += it }
        }
        return out.joinToString("\n").replace(Regex("""\n{3,}"""), "\n\n").trim()
    }

    /** One line of Markdown as plain text: links as their words, no author/pull-request tail, no bare URLs. */
    private fun inline(text: String): String {
        var t = text
        t = Regex("""\[([^\]]*)]\((https?://[^)]*)\)""").replace(t) { it.groupValues[1] }
        t = Regex("""\s+(by\s+@[\w-]+(\[bot])?\s+)?in\s+https?://\S+\s*$""").replace(t, "")
        t = Regex("""\s+by\s+@[\w-]+(\[bot])?\s*$""").replace(t, "")
        t = Regex("""<?https?://\S+>?""").replace(t, "")
        t = t.replace("**", "").replace("__", "").replace("`", "")
        return t.replace(Regex("""\s{2,}"""), " ").trim().trimEnd(':').trim()
    }

    enum class Verdict { OK, BAD_HASH, WRONG_APP, NOT_NEWER, BAD_SIGNATURE, KEY_ROTATED }

    /**
     * What the downloaded file is, as Android's PackageManager reads the archive; [history] is its
     * signing lineage (key rotation), empty when it has none.
     */
    data class Archive(val sha256: String, val packageName: String?, val versionCode: Long, val certs: Set<String>, val history: Set<String> = emptySet())

    /**
     * Whether [archive] may replace the running Trackhop: the bytes GitHub published for [release],
     * the same app, a later version, and signed by exactly the certificates the installed app has.
     * A new key whose lineage holds the installed one is [Verdict.KEY_ROTATED]: not installed here,
     * the person is told to take it from the release page once.
     */
    fun verify(release: Release, archive: Archive, ownPackage: String, ownVersionCode: Long, ownCerts: Set<String>): Verdict = when {
        !archive.sha256.equals(release.sha256, ignoreCase = true) -> Verdict.BAD_HASH
        archive.packageName != ownPackage -> Verdict.WRONG_APP
        archive.versionCode <= ownVersionCode -> Verdict.NOT_NEWER
        ownCerts.isEmpty() || archive.certs.isEmpty() -> Verdict.BAD_SIGNATURE
        archive.certs == ownCerts -> Verdict.OK
        archive.history.containsAll(ownCerts) -> Verdict.KEY_ROTATED
        else -> Verdict.BAD_SIGNATURE
    }
}
