package com.xlollx.songport.server

import com.xlollx.songport.net.Http
import com.xlollx.songport.net.get
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.notify.NotifTarget
import com.xlollx.songport.notify.NotifyHistory
import com.xlollx.songport.sync.SyncState
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream

/**
 * Trackhop Desktop installing its own updates, where nothing else does ([DesktopInstall]: the .msi,
 * the .zip, the macOS app, the .tar.gz; the .deb, which only root replaces, keeps the notice).
 * [Updates] finds the new version, as before; then:
 *
 * 1. the release's `SHA256SUMS` and `SHA256SUMS.sig` are fetched and the signature checked against
 *    [DesktopUpdateKeys] (no trusted key, no signature, a wrong one: nothing more is downloaded);
 * 2. the file for this install and this processor is downloaded, its SHA-256 checked against the list;
 * 3. it is made ready beside the app (unpacked, and its fingerprint kept; for the .msi, the
 *    current version's package is fetched too, checked the same way, to go back to);
 * 4. a copy of this version starts as the helper ([DesktopUpdateHelper]), checks all of it again and
 *    answers; Trackhop waits for its syncs and quits; the helper installs, starts the new version and
 *    goes back if it gives no sign of life.
 *
 * Only a version newer than this one, whose number is a plain x.y.z, is ever taken: the signed list names
 * its files with their version, so an older release's list signs no file of a newer number.
 *
 * By hand from Settings › Updates ("Update now"). "Update automatically" is written and tested but not
 * offered yet ([AUTOMATIC]), and off until the person turns it on: steps 1-3 in the background, step 4
 * when no sync or other task runs and the pages have not been used for a while, or at the next start,
 * once GitHub says the version is still offered. A version that failed here is not tried again by itself. Off altogether while [DesktopUpdateKeys] holds only its placeholder: then the notice links to
 * the release, as before. Everything goes to the log under "update".
 */
internal object DesktopUpdater {
    val TITLE: String get() = DesktopUpdateTexts.t("desktop_update_task")

    /**
     * "Update automatically" is offered. Not in the first versions that update themselves: Trackhop
     * closes for an update only when the person asks, until enough of those went well.
     */
    private const val AUTOMATIC = false

    /** Set by tests instead of [AUTOMATIC]. */
    @Volatile internal var automaticOverride: Boolean? = null
    val automatic: Boolean get() = automaticOverride ?: (AUTOMATIC || DesktopUpdateKeys.testBuild)

    /** How long the pages must have been left alone before an automatic update closes Trackhop. */
    const val QUIET_MS = 10 * 60_000L

    /** An automatic update waits this long after the release: time to withdraw a bad one before it spreads. */
    const val MIN_AGE_MS = 24 * 3_600_000L

    /** The largest file Trackhop downloads for an update (the packages are about 100 MB). */
    private const val MAX_BYTES = 600L * 1024 * 1024

    /** How long the quitting Trackhop waits for the helper to say it runs. */
    private const val HANDSHAKE_MS = 120_000L

    /** How long an update waits for the syncs and the tasks under way to end. */
    const val SYNCS_MS = 30 * 60_000L

    /** Room left on the disk after everything an update writes. */
    private const val SPARE_BYTES = 100L * 1024 * 1024

    /** After a failure in the background (no signature yet, no network, a helper that did not answer): the wait before trying again. */
    private const val RETRY_MS = 6 * 3_600_000L

    /** Where releases and their files come from: GitHub, or SONGPORT_UPDATE_SOURCE (desktop-update.yml's stand-in, in its test builds only). */
    internal class Source(val list: String, private val tagApi: String, private val files: String) {
        fun tag(tag: String) = "$tagApi/$tag"
        fun file(tag: String, name: String) = "$files/$tag/$name"
        /** Every download must start with this. */
        val filesPrefix: String get() = "$files/"

        companion object {
            val GITHUB = Source(
                "https://api.github.com/repos/xlollx/Trackhop/releases?per_page=30",
                "https://api.github.com/repos/xlollx/Trackhop/releases/tags",
                "https://github.com/xlollx/Trackhop/releases/download",
            )

            /** A stand-in for GitHub: https anywhere, plain http only on this computer. */
            fun of(base: String?): Source? {
                val b = base?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return null
                val ok = b.startsWith("https://") || Regex("""^http://(127\.0\.0\.1|localhost)(:\d+)?(/.*)?$""").matches(b)
                return if (ok) Source("$b/api/releases?per_page=30", "$b/api/releases/tags", "$b/download") else null
            }
        }
    }

    /** What the in-app half does outside the JVM, so tests can fake it. */
    internal interface Io {
        /** GET [url] into [to]; [progress] gets the bytes so far and the total (0 when not known). */
        fun download(url: String, to: File, max: Long, progress: (Long, Long) -> Unit)
        /** Unpacks [pkg] (.zip, .tar.gz, .dmg) into [into]: the app's folder or bundle in it. */
        fun unpack(kind: InstallKind, pkg: File, into: File, work: File): File
        /** A new copy of the app at [root] under [into], whatever was there before; its launcher. */
        fun helperCopy(root: File, os: DesktopOs, into: File): File
        fun launch(launcher: File, args: List<String>): Process?
        /** The free bytes on the disk of [dir]. */
        fun free(dir: File): Long
    }

    @Volatile internal var io: Io = RealIo
    @Volatile internal var source: Source = Source.GITHUB
    @Volatile var install: DesktopInstall? = null
        private set
    @Volatile private var dataDir: File? = null
    @Volatile private var workDir: File? = null
    @Volatile private var current = ""
    /** Quits Trackhop for the helper (Desktop.kt: the tray's Quit). */
    @Volatile internal var quit: () -> Unit = { kotlin.system.exitProcess(0) }
    /** Whether Trackhop's window is in front: the restarted one opens the same way. */
    @Volatile internal var shown: () -> Boolean = { false }
    @Volatile internal var clock: () -> Long = System::currentTimeMillis
    private val busy = AtomicBoolean(false)
    /** When each release was published (GitHub's API asked once per version, at most hourly when it does not answer). */
    private val published = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val publishedAskedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** The version whose background preparation, or hand-over, last failed, and when. */
    @Volatile private var failedAt: Pair<String, Long>? = null

    val state: DesktopUpdateState? get() = dataDir?.let { DesktopUpdateState(it) }
    val work: File? get() = workDir

    /**
     * Desktop's start. Without a key to check releases with (a build before the maintainer put it in),
     * nothing more happens: the computer is not looked at, nothing is written, and the notice links to
     * the release as it always did.
     */
    fun setUp(dataDir: File, version: String, store: Boolean, env: Map<String, String>) {
        this.dataDir = dataDir
        current = version.substringBefore(' ').trim()
        if (DesktopUpdateKeys.trusted().isEmpty()) return
        val install = DesktopInstalls.detect(store)
        configure(install, dataDir, workDir(env, install.os, System.getProperty("user.home")), version)
        // Another place to take releases from: only in the builds of the update's own test.
        if (DesktopUpdateKeys.testBuild) Source.of(env["SONGPORT_UPDATE_SOURCE"])?.let { s ->
            source = s
            Updates.api = s.list
        }
        install.why?.let { log("Trackhop does not install its own updates here: $it") }
    }

    /** This computer's install, where data and downloads go, this version. */
    internal fun configure(install: DesktopInstall, dataDir: File, work: File, version: String) {
        this.install = install
        this.dataDir = dataDir
        this.workDir = work
        current = version.substringBefore(' ').trim()
    }

    /** Back to nothing (tests). */
    internal fun reset() {
        install = null; dataDir = null; workDir = null; current = ""; io = RealIo; source = Source.GITHUB
        quit = { kotlin.system.exitProcess(0) }; shown = { false }; clock = System::currentTimeMillis
        busy.set(false); automaticOverride = null; published.clear(); publishedAskedAt.clear(); failedAt = null
        DesktopUpdateKeys.override = null
        publishedAt = ::releasedAt
        stillOffered = ::askedNow
    }

    /** [workDir] of this computer's user, as this process sees it. */
    fun workDir(): File = workDir(System.getenv(), DesktopInstalls.os(System.getProperty("os.name")), System.getProperty("user.home"))

    /** Where the downloads, the helper's copy and its log go: a cache folder, never the (roaming) data folder. */
    fun workDir(env: Map<String, String>, os: DesktopOs, home: String): File = when (os) {
        DesktopOs.WINDOWS -> File(env["LOCALAPPDATA"]?.takeIf { it.isNotBlank() } ?: "$home\\AppData\\Local", "Trackhop-updates")
        DesktopOs.MAC -> File(home, "Library/Caches/Trackhop/updates")
        else -> File(env["XDG_CACHE_HOME"]?.takeIf { it.isNotBlank() } ?: "$home/.cache", "trackhop/updates")
    }

    /** True when Trackhop can update this install itself: a kind it knows, and a key to check releases with. */
    val ready: Boolean get() = install?.kind != null && DesktopUpdateKeys.trusted().isNotEmpty() && current.isNotEmpty() && current != "dev"

    /** True when [version] may replace [installed]: a plain version number (it goes into file names and addresses), and a newer one. */
    fun mayFollow(version: String, installed: String): Boolean = VERSION.matches(version) && VERSION.matches(installed) && Updates.newer(version, installed)

    private val VERSION = Regex("""\d{1,5}\.\d{1,5}\.\d{1,5}""")

    /** Why "Update now" is not offered for [version] here; null when it is. */
    fun refusal(version: String): String? {
        val i = install ?: return T("desktop_update_why_not_desktop")
        val kind = i.kind ?: return i.managedBy?.let { T("desktop_update_why_managed", it) } ?: i.why ?: T("desktop_update_why_not_desktop")
        if (!ready) return T("desktop_update_why_no_key")
        if (!mayFollow(version, current)) return T("desktop_update_why_not_newer", version, current)
        if (kind.asset(version, i.arch) == null) return T("desktop_update_why_no_asset", kind.label)
        return null
    }

    // ---------------------------------------------------------------- download and check

    /** An update refused, with the reason in plain words. */
    class Refused(message: String) : Exception(message)

    /**
     * Downloads and checks [version] for this install and makes it ready: the plan the helper will
     * carry out (also saved, for an install at the next start). [needWayBack]: refuse an .msi
     * update when the current version's package cannot be had to go back to (automatic updates).
     */
    fun prepare(version: String, progress: (String) -> Unit = {}, needWayBack: Boolean = false): UpdatePlan {
        val i = install ?: throw Refused(T("desktop_update_why_not_desktop"))
        refusal(version)?.let { throw Refused(it) }
        // The helper of the last update still watches it start.
        if (helperRuns()) throw Refused(T("desktop_update_busy"))
        val kind = i.kind!!
        val root = i.root!!
        val asset = kind.asset(version, i.arch)!!
        val work = workDir!!
        val tag = "server-v$version"
        val dir = privately { UpdateFiles.privateDir(work); UpdateFiles.privateDir(File(work, version)) }
        log("preparing $version: ${kind.label}, $asset")
        progress(T("desktop_update_checking", version))
        val sums = File(dir, DesktopUpdateSigning.SUMS)
        val sha = verifiedHash(tag, asset, dir)
        val pkg = File(dir, asset)
        if (DesktopUpdateSigning.matches(pkg, sha)) log("$asset: already downloaded and checked")
        else fetch(tag, asset, pkg, sha) { done, total -> progress(T("desktop_update_downloading", version, mb(done) + if (total > 0) " / ${mb(total)}" else "")) }
        log("$asset: SHA-256 and signature checked")
        // The copies made later: the helper's, and the data's.
        room(work, runCatching { UpdateFiles.size(root) }.getOrDefault(0))
        room(dataDir!!, runCatching { DataCopy(dataDir!!) {}.size() }.getOrDefault(0))
        val plan = when (kind) {
            InstallKind.WINDOWS_MSI -> {
                progress(T("desktop_update_way_back", current))
                val back = wayBack(kind, i.arch)
                if (back == null && needWayBack) throw Refused(T("desktop_update_why_no_way_back", current, version))
                if (back == null) log("no way back to $current for this update: if $version does not start, install $current again from its release")
                UpdatePlan(
                    kind, i.os, current, version, 0, root, pkg = pkg, previousPkg = back?.first, sums = sums, previousSums = back?.second,
                    dataDir = dataDir!!, work = work,
                )
            }
            else -> {
                progress(T("desktop_update_unpacking", version))
                val beside = Beside(work, ::log)
                val (staging, backup) = privately { listOf(beside.claim(File(root.parentFile, Beside.STAGED + version)), beside.claim(File(root.parentFile, Beside.PREVIOUS + current))) }
                // Unpacked, a version takes about two and a half times its package.
                room(root.parentFile, pkg.length() * 3)
                try {
                    UpdateFiles.freshDir(staging)
                    val staged = io.unpack(kind, pkg, staging, dir)
                    val jar = File(DesktopInstalls.appDirIn(staged, i.os), "songport-server-$version.jar")
                    if (!jar.isFile) throw java.io.IOException("$asset does not hold Trackhop $version")
                    UpdateFiles.sync(staged)
                    UpdatePlan(
                        kind, i.os, current, version, 0, root, staged = staged, stagedPrint = UpdateFiles.fingerprint(staged),
                        backup = backup, sums = sums, dataDir = dataDir!!, work = work,
                    )
                } catch (e: Exception) {
                    beside.remove(staging)
                    log("$asset: not unpacked: ${e.javaClass.simpleName}: ${e.message}")
                    throw e as? Refused ?: Refused(T("desktop_update_why_unpack", asset))
                }
            }
        }
        plan.save(readyFile())
        log("$version is ready to install")
        return plan
    }

    /** [make]'s folder; refused where it would not be this user's alone. */
    private fun <T> privately(make: () -> T): T = try { make() } catch (e: java.io.IOException) {
        log("no safe folder for the update: ${e.message}")
        throw Refused(T("desktop_update_why_folder"))
    }

    /** Refuses when the disk of [dir] has no room for [bytes] and some to spare. */
    private fun room(dir: File, bytes: Long) {
        val free = io.free(dir)
        if (free >= bytes + SPARE_BYTES) return
        log("${mb(bytes + SPARE_BYTES)} needed in ${dir.path}, ${mb(free)} free")
        throw Refused(T("desktop_update_why_space", mb(bytes + SPARE_BYTES)))
    }

    /** [asset]'s SHA-256 from [tag]'s SHA256SUMS, once its signature (or its second one) is checked; refused otherwise. */
    private fun verifiedHash(tag: String, asset: String, dir: File): String {
        val sums = File(dir, DesktopUpdateSigning.SUMS)
        val names = listOf(DesktopUpdateSigning.SUMS, DesktopUpdateSigning.SIGNATURE, DesktopUpdateSigning.SIGNATURE2)
        names.forEach { File(dir, it).delete() }
        fun get(name: String) = runCatching { io.download(source.file(tag, name), File(dir, name), 1_000_000) { _, _ -> } }
            .onFailure { log("$tag: no $name (${it.message})") }
        fun signed() = sums.isFile && DesktopUpdateSigning.signatures(sums).any { DesktopUpdateSigning.signedBy(sums.readBytes(), it, DesktopUpdateKeys.trusted()) }
        get(DesktopUpdateSigning.SUMS)
        get(DesktopUpdateSigning.SIGNATURE)
        // Signed by a key this version does not know (yet, or any more): the other signature, if there is one.
        if (sums.isFile && !signed()) get(DesktopUpdateSigning.SIGNATURE2)
        return when (val v = DesktopUpdateSigning.expected(sums.takeIf { it.isFile }?.readBytes(), DesktopUpdateSigning.signatures(sums), asset, DesktopUpdateKeys.trusted())) {
            is DesktopUpdateSigning.Verdict.Listed -> v.sha256
            is DesktopUpdateSigning.Verdict.Refused -> {
                log("$tag: $asset refused: ${v.reason}")
                throw Refused(v.reason)
            }
        }
    }

    /** Downloads [name] of [tag] into [to] and checks its SHA-256; nothing is left behind when it differs. */
    private fun fetch(tag: String, name: String, to: File, sha256: String, progress: (Long, Long) -> Unit) {
        val url = source.file(tag, name)
        require(url.startsWith(source.filesPrefix)) { "not a release file: $url" }
        val part = File(to.path + ".part")
        part.delete()
        log("downloading $url")
        try {
            io.download(url, part, MAX_BYTES) { done, total ->
                if (done == 0L) room(to.parentFile, total)
                progress(done, total)
            }
        } catch (e: Exception) {
            part.delete()
            log("$name: not downloaded: ${e.javaClass.simpleName}: ${e.message}")
            throw e as? Refused ?: Refused(T("desktop_update_why_download", name))
        }
        if (!DesktopUpdateSigning.matches(part, sha256)) {
            part.delete()
            log("$name: SHA-256 differs from the signed list: refused")
            throw Refused(T("desktop_update_why_hash", name))
        }
        Files.move(part.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    /**
     * The current version's package and its signed list, to go back to: the one the last update
     * installed (kept by the helper), else the current release's own, checked the same way. Null
     * when neither can be had (a release from before signed updates).
     */
    private fun wayBack(kind: InstallKind, arch: DesktopArch): Pair<File, File>? {
        val asset = kind.asset(current, arch) ?: return null
        val kept = File(workDir, "installed")
        fun good(dir: File): Boolean {
            val sums = File(dir, DesktopUpdateSigning.SUMS)
            val v = DesktopUpdateSigning.expected(sums.takeIf { it.isFile }?.readBytes(), DesktopUpdateSigning.signatures(sums), asset, DesktopUpdateKeys.trusted())
            return v is DesktopUpdateSigning.Verdict.Listed && DesktopUpdateSigning.matches(File(dir, asset), v.sha256)
        }
        if (good(kept)) return File(kept, asset) to File(kept, DesktopUpdateSigning.SUMS)
        return runCatching {
            val dir = UpdateFiles.privateDir(File(workDir, current))
            val sha = verifiedHash("server-v$current", asset, dir)
            val pkg = File(dir, asset)
            if (!DesktopUpdateSigning.matches(pkg, sha)) fetch("server-v$current", asset, pkg, sha) { _, _ -> }
            pkg to File(dir, DesktopUpdateSigning.SUMS)
        }.onFailure { log("no package of $current to go back to: ${it.message}") }.getOrNull()
    }

    private fun readyFile() = File(workDir, "ready.properties")

    /**
     * The update made ready earlier and still whole, if any: by this Trackhop, that is. Another one of
     * this user (another folder, another data folder) has the same update folder.
     */
    fun readyPlan(): UpdatePlan? {
        val plan = workDir?.let { UpdatePlan.load(readyFile()) } ?: return null
        val whole = mine(plan) && plan.from == current && mayFollow(plan.to, current) && when (plan.kind) {
            InstallKind.WINDOWS_MSI -> plan.pkg?.isFile == true
            else -> plan.staged?.isDirectory == true
        }
        return plan.takeIf { whole }
    }

    private fun mine(plan: UpdatePlan) = plan.kind == install?.kind && plan.root == install?.root && plan.dataDir == dataDir && plan.work == workDir

    // ---------------------------------------------------------------- hand-over

    /**
     * Starts the helper on [plan]; once it answers (all of it checked again) and
     * nothing runs any more, quits Trackhop. Throws [Refused], with Trackhop still running and nothing
     * changed, when it does not get there. [background]: the new version starts hidden in the tray.
     * [waitMs]: how long a sync or a task ([self] aside) that started meanwhile is waited for.
     */
    fun handOff(plan: UpdatePlan, background: Boolean, self: String? = null, waitMs: Long = 0, progress: (String) -> Unit = {}) {
        val work = workDir ?: throw Refused(T("desktop_update_why_helper"))
        val i = install ?: throw Refused(T("desktop_update_why_helper"))
        val (ack, closing, why) = listOf(DesktopUpdateHelper.ACK, DesktopUpdateHelper.CLOSING, DesktopUpdateHelper.WHY).map { File(work, it) }
        fun fail(key: String): Nothing {
            failedAt = plan.to to clock()
            throw Refused(T(key))
        }
        privately { UpdateFiles.privateDir(work) }
        if (helperRuns()) fail("desktop_update_busy")
        val planFile = File(work, DesktopUpdateHelper.PLAN)
        listOf(ack, closing, why, File(work, "helper.log")).forEach { it.delete() }
        val launcher = runCatching { io.helperCopy(i.root!!, i.os, File(work, "helper")) }
            .getOrElse { log("the helper could not be made ready: ${it.message}"); fail("desktop_update_why_helper") }
        plan.copy(pid = ProcessHandle.current().pid(), args = if (background) listOf("--background") else emptyList()).save(planFile)
        log("starting the helper (${launcher.path}) to install ${plan.to}")
        val process = io.launch(launcher, listOf("--update-helper", planFile.path)) ?: run {
            log("the helper did not start: Trackhop goes on with ${plan.from}")
            planFile.delete()
            UpdateFiles.deleteTree(File(work, "helper"))
            fail("desktop_update_why_helper")
        }
        val until = clock() + HANDSHAKE_MS
        while (!ack.isFile) {
            val ended = !process.isAlive
            if (why.isFile || clock() >= until || (ended && !ack.isFile)) {
                sendAway(process)
                planFile.delete()
                val key = why.takeIf { it.isFile }?.readText()?.trim()?.takeIf { it in DesktopUpdateTexts.WHYS }
                log("the helper did not go ahead (${key ?: if (ended) "it ended with ${process.exitValue()}" else "no answer"}): Trackhop goes on with ${plan.from}")
                // Made ready anew the next time.
                readyFile().delete()
                fail(key ?: "desktop_update_why_helper")
            }
            Thread.sleep(200)
        }
        // The helper waits for "closing": until then it has touched nothing and can be sent away.
        val patience = clock() + waitMs
        while (!idle(self)) {
            if (clock() >= patience) {
                sendAway(process)
                listOf(planFile, ack).forEach { it.delete() }
                log("a sync started meanwhile: the update waits")
                throw Refused(T("desktop_update_why_syncs"))
            }
            progress(waiting())
            Thread.sleep(1_000)
        }
        log("the helper answered: Trackhop closes to install ${plan.to}")
        readyFile().delete()
        closing.writeText("")
        quit()
    }

    /** Ends the helper, which has touched nothing yet: its launcher and the process that may have started. */
    private fun sendAway(helper: Process) {
        runCatching { helper.toHandle().descendants().forEach { it.destroyForcibly() } }
        helper.destroyForcibly()
    }

    /** True while a helper carries out an update (from this folder), told by the lock it holds. */
    fun helperRuns(work: File? = workDir): Boolean = work != null && UpdateFiles.locked(File(work, DesktopUpdateHelper.LOCK))

    /** No sync runs, nor any task but [self]. */
    private fun idle(self: String? = null) = SyncState.running.value.isEmpty() && Tasks.all().none { !it.done && it.id != self }

    private fun waiting() = T(if (SyncState.running.value.isNotEmpty()) "desktop_update_waiting_syncs" else "desktop_update_waiting_task")

    /** Waits until no sync and no other task runs (Update now), at most [maxMs]. */
    private suspend fun waitForQuiet(self: String?, maxMs: Long, progress: (String) -> Unit): Boolean {
        val until = clock() + maxMs
        while (!idle(self)) {
            if (clock() >= until) return false
            progress(waiting())
            delay(5_000)
        }
        return true
    }

    /** "Update now": a task with its own page; Trackhop closes once the update is ready. Null when one already runs. */
    fun updateNow(version: String, background: Boolean, owner: String = ""): Tasks.Task? {
        if (!busy.compareAndSet(false, true)) return null
        val task = Tasks.startOnce(TITLE, "/settings#updates", { log(it) }, owner) { t ->
            try {
                state?.forgive(version)
                log("Update now: $version")
                // Without an answer from GitHub the person's choice stands: the signature is checked all the same.
                if (stillOffered(version) == false) {
                    readyFile().delete()
                    throw Refused(T("desktop_update_gone"))
                }
                val plan = readyPlan()?.takeIf { it.to == version } ?: prepare(version, { t.progress = it })
                if (!waitForQuiet(t.id, SYNCS_MS) { t.progress = it }) throw Refused(T("desktop_update_why_syncs"))
                t.progress = T("desktop_update_closing", version)
                handOff(plan, background, t.id, SYNCS_MS) { t.progress = it }
                "<p>${Html.h(T("desktop_update_installing", version))}</p>"
            } finally {
                busy.set(false)
            }
        }
        if (task == null) busy.set(false)
        return task
    }

    // ---------------------------------------------------------------- automatic updates

    /** No sync and no task running, and the pages left alone for [QUIET_MS]. */
    internal fun quiet(now: Long): Boolean =
        idle() && now - PageActivity.last >= QUIET_MS

    /** When release [version] was published, from GitHub's API; null when it cannot be told. */
    @Volatile internal var publishedAt: (String) -> Long? = ::releasedAt

    private fun releasedAt(version: String): Long? = runCatching {
        val r = runBlocking { Http.send("GET", source.tag("server-v$version"), mapOf("Accept" to "application/vnd.github+json", "User-Agent" to "Trackhop")) }
        if (r.code != 200) null else parseJson(r.body)["published_at"].str?.let { java.time.Instant.parse(it).toEpochMilli() }
    }.getOrNull()

    /** [publishedAt], remembered; asked again at most hourly while it cannot be told. */
    private fun published(version: String, now: Long): Long? {
        published[version]?.let { return it }
        if (now - (publishedAskedAt[version] ?: 0) < 3_600_000L) return null
        publishedAskedAt[version] = now
        return publishedAt(version)?.also { published[version] = it }
    }

    /** Asked of GitHub at this moment: whether a version is the newest release still; null without an answer. */
    @Volatile internal var stillOffered: (String) -> Boolean? = ::askedNow

    private fun askedNow(version: String): Boolean? = runBlocking { kotlinx.coroutines.withTimeoutOrNull(20_000) { Updates.stillNewest(version) } }

    /**
     * Right before an automatic update closes Trackhop: a release taken back since it was made ready
     * (made a draft again, deleted, or passed by a newer one) is not installed; nor is any while GitHub
     * does not say.
     */
    private fun confirmed(version: String): Boolean = when (stillOffered(version)) {
        true -> true
        false -> false.also {
            log("Update automatically: $version is no longer the release to install: left")
            readyFile().delete()
        }
        null -> false.also {
            log("Update automatically: $version not installed: GitHub does not say whether it is still offered")
            failedAt = version to clock()
        }
    }

    /**
     * Each minute, from Desktop's own timer: copies what the helper did into the log and, with
     * "Update automatically" on, gets a new version ready in the background and installs it at a quiet
     * moment. A version that failed here, one released less than a day ago, or an .msi without a
     * way back, waits.
     */
    fun tick(now: Long = clock()) {
        importHelperLog()
        val st = state ?: return
        if (!automatic || !st.auto || !ready) return
        val a = Updates.available() ?: return
        if (a.version in st.failed || refusal(a.version) != null) return
        if (heldBack(st, a.version, now)) return
        // What failed in the background a little while ago waits (no signature yet, no network, no helper).
        failedAt?.let { (v, at) -> if (v == a.version && now - at < RETRY_MS) return }
        val plan = readyPlan()
        if (plan?.to == a.version) {
            if (!quiet(now) || !busy.compareAndSet(false, true)) return
            try {
                if (!confirmed(a.version)) return
                log("Update automatically: installing ${a.version} now that Trackhop is idle")
                handOff(plan, background = !shown())
            } catch (e: Refused) {
                log("Update automatically: ${a.version} not installed: ${e.message}")
            } finally {
                busy.set(false)
            }
            return
        }
        val at = published(a.version, now) ?: return
        if (now - at < MIN_AGE_MS) return
        if (!busy.compareAndSet(false, true)) return
        Thread({
            try {
                prepare(a.version, needWayBack = true)
            } catch (e: Exception) {
                failedAt = a.version to clock()
                log("Update automatically: ${a.version} not made ready: ${e.message}")
            } finally {
                busy.set(false)
            }
        }, "desktop-update").apply { isDaemon = true }.start()
    }

    /** An update that closed Trackhop and then did not begin (a full disk): a day's wait, not one restart after another. */
    private fun heldBack(st: DesktopUpdateState, version: String, now: Long) =
        st.result?.let { it.to == version && it.outcome == DesktopUpdateHelper.Outcome.NOT_STARTED.name && now - it.at < MIN_AGE_MS } == true

    /**
     * Before Trackhop serves its pages: with "Update automatically" on, an update made ready earlier is
     * installed now ("at the next start"). True when Trackhop is handing over and must not go on starting.
     */
    fun atStart(background: Boolean): Boolean {
        importHelperLog()
        val st = state ?: return false
        if (!automatic || !st.auto || !ready) return false
        val plan = readyPlan() ?: return false
        val a = Updates.available()
        if (a?.version != plan.to || plan.to in st.failed || heldBack(st, plan.to, clock()) || refusal(plan.to) != null || !confirmed(plan.to)) return false
        log("Update automatically: installing ${plan.to} at the start")
        return runCatching { handOff(plan, background) }.onFailure { log("not installed: ${it.message}") }.isSuccess
    }

    /**
     * Once Trackhop answers on [baseUrl]: its sign of life for the helper, and what the last update
     * left to say (the Notifications page for a version that did not start).
     */
    fun started(baseUrl: String, version: String = current) {
        val st = state ?: return
        // Nothing was ever updated here (nor can be): nothing to write.
        if (!ready && !st.used) return
        if (!DesktopApp.isRunning(baseUrl)) return log("no sign of life written: the pages do not answer")
        st.markStarted(StartedMark(version, ProcessHandle.current().pid(), clock()))
        if (helperRuns()) return
        interrupted()
        cleanUpLeftovers()
    }

    /**
     * An update whose helper is gone without an end (a power cut, the computer turned off): this
     * version runs, so whichever it is, that is how it ended.
     */
    private fun interrupted() {
        val file = File(workDir ?: return, DesktopUpdateHelper.PLAN)
        val plan = UpdatePlan.load(file) ?: return
        // Of another Trackhop of this user: its own start tells it.
        if (!mine(plan)) return
        log("the update from ${plan.from} to ${plan.to} was cut short; ${current} runs")
        val installed = current == plan.to
        state?.setResult(DesktopUpdateState.Result(
            (if (installed) DesktopUpdateHelper.Outcome.INSTALLED else DesktopUpdateHelper.Outcome.NOT_STARTED).name,
            plan.from, plan.to, clock(), if (installed) "desktop_update_result_installed" else "desktop_update_result_interrupted",
        ))
        listOf(file, File(workDir, DesktopUpdateHelper.ACK), File(workDir, DesktopUpdateHelper.CLOSING)).forEach { it.delete() }
        dataDir?.let { DataCopy(it, ::log).drop() }
    }

    /** Desktop, once its pages are served: the sign of life, then [tick] every minute, in the background. */
    fun watch(baseUrl: String) {
        if (!ready && state?.used != true) return
        Thread({
            runCatching { started(baseUrl) }.onFailure { log("sign of life: ${it.javaClass.simpleName}: ${it.message}") }
            if (!ready) return@Thread
            while (true) {
                runCatching { tick() }.onFailure { log("${it.javaClass.simpleName}: ${it.message}") }
                Thread.sleep(60_000)
            }
        }, "desktop-update-watch").apply { isDaemon = true }.start()
    }

    /** What earlier updates left: the unpacked folders of updates not installed, old downloads. Not while one is being made ready. */
    private fun cleanUpLeftovers() {
        val work = workDir ?: return
        if (!busy.compareAndSet(false, true)) return
        try { cleanUp(work) } finally { busy.set(false) }
    }

    private fun cleanUp(work: File) {
        if (!work.isDirectory) return
        val ready = UpdatePlan.load(readyFile())
        // An update of another Trackhop of this user, cut short: its previous version may be all it has.
        val other = UpdatePlan.load(File(work, DesktopUpdateHelper.PLAN))
        Beside(work, ::log).clean(listOfNotNull(ready?.staged?.parentFile, ready?.backup, other?.staged?.parentFile, other?.backup).toSet())
        work.listFiles { f -> f.isDirectory && f.name.firstOrNull()?.isDigit() == true }?.forEach { d ->
            if (d.name != ready?.to && d.name != current) UpdateFiles.deleteTree(d)
        }
    }

    /** Trackhop is being closed on purpose (Quit): a helper still watching its first seconds must not take that for a crash. */
    fun leaving() { state?.takeIf { it.used }?.let { st -> runCatching { st.markQuit(ProcessHandle.current().pid()) } } }

    /** Once the helper has ended: its lines into the log, the outcome on the Notifications page, what it left tidied. */
    @Synchronized fun importHelperLog() {
        val file = File(workDir ?: return, "helper.log")
        if (!file.isFile || helperRuns()) return
        HelperLog(file).read(0).first.forEach { Log.add("update", it) }
        file.delete()
        tellOutcome()
        cleanUpLeftovers()
    }

    /** A version that did not install or start: said on the Notifications page, once. */
    private fun tellOutcome() {
        val r = state?.result ?: return
        if (r.outcome == DesktopUpdateHelper.Outcome.INSTALLED.name || r.outcome == DesktopUpdateHelper.Outcome.NOT_STARTED.name) return
        val dir = dataDir ?: return
        runCatching { NotifyHistory.of(dir).addOnce("notice", "⚠️ " + DesktopUpdateTexts.t("desktop_update_not_installed", r.to), r.text, NotifTarget.Update("/settings#updates")) }
    }

    private fun log(line: String) = Log.add("update", line)

    private fun mb(bytes: Long) = "%.1f MB".format(bytes / 1_048_576.0)

    // ---------------------------------------------------------------- the real system

    object RealIo : Io {
        private val client by lazy {
            // Its own client, without the app's interceptors; https to https only (GitHub sends the file
            // from its storage host): never down to plain http.
            OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).followSslRedirects(false).build()
        }

        override fun download(url: String, to: File, max: Long, progress: (Long, Long) -> Unit) {
            val req = Request.Builder().url(url).header("User-Agent", "Trackhop").header("Accept", "application/octet-stream").build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                val body = r.body ?: throw java.io.IOException("no body")
                val total = body.contentLength()
                if (total > max) throw java.io.IOException("too large ($total bytes)")
                progress(0, maxOf(total, 0))
                body.byteStream().use { input ->
                    to.outputStream().use { out ->
                        val buf = ByteArray(1 shl 16)
                        var done = 0L
                        var told = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            done += n
                            if (done > max) throw java.io.IOException("larger than $max bytes")
                            out.write(buf, 0, n)
                            if (done - told > 2_000_000) { told = done; progress(done, maxOf(total, 0)) }
                        }
                    }
                }
            }
        }

        override fun unpack(kind: InstallKind, pkg: File, into: File, work: File): File = when (kind) {
            InstallKind.WINDOWS_ZIP -> unzip(pkg, into)
            InstallKind.LINUX_TARGZ -> untar(pkg, into)
            InstallKind.MAC_APP -> fromDmg(pkg, into, work)
            else -> throw IllegalArgumentException("$kind is not unpacked")
        }

        /** The .zip's `Trackhop/` folder, every entry kept inside [into]. */
        internal fun unzip(pkg: File, into: File): File {
            val base = into.canonicalFile.toPath()
            ZipInputStream(pkg.inputStream().buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name.replace('\\', '/')
                    if (!name.startsWith("Trackhop/")) throw java.io.IOException("unexpected entry in the .zip: $name")
                    val target = base.resolve(name).normalize()
                    if (!target.startsWith(base)) throw java.io.IOException("entry outside its folder in the .zip: $name")
                    if (e.isDirectory) Files.createDirectories(target)
                    else {
                        Files.createDirectories(target.parent)
                        Files.copy(zip, target, StandardCopyOption.REPLACE_EXISTING)
                    }
                }
            }
            return File(into, "Trackhop")
        }

        /** The .tar.gz's `Trackhop/` folder, by the system's tar (it keeps the launchers executable and the runtime's links). */
        internal fun untar(pkg: File, into: File): File {
            val list = command(listOf(UpdateFiles.tool("tar"), "-tzf", pkg.path))
            if (list.first != 0) throw java.io.IOException("the .tar.gz cannot be read")
            val bad = list.second.lines().filter { it.isNotBlank() }.firstOrNull { n -> !n.startsWith("Trackhop/") && n != "Trackhop" || n.split('/').any { it == ".." } }
            if (bad != null) throw java.io.IOException("unexpected entry in the .tar.gz: $bad")
            into.mkdirs()
            if (command(listOf(UpdateFiles.tool("tar"), "-xzf", pkg.path, "--no-same-owner", "-C", into.path)).first != 0) throw java.io.IOException("the .tar.gz could not be unpacked")
            return File(into, "Trackhop")
        }

        /**
         * The app from the .dmg: mounted read-only out of sight, copied with ditto (signature and links
         * kept), unmounted; quarantine taken off (the download is checked: Gatekeeper's first-run question
         * was answered for Trackhop already) and its ad-hoc signature checked whole (codesign).
         */
        internal fun fromDmg(pkg: File, into: File, work: File): File {
            val mount = File(work, "mount").apply { UpdateFiles.deleteTree(this); mkdirs() }
            if (command(listOf(UpdateFiles.tool("hdiutil"), "attach", "-nobrowse", "-readonly", "-noautoopen", "-mountpoint", mount.path, pkg.path)).first != 0) throw java.io.IOException("the .dmg could not be opened")
            val app = File(into, "Trackhop.app")
            try {
                val inside = mount.listFiles { f -> f.name.endsWith(".app") }?.firstOrNull() ?: throw java.io.IOException("no app in the .dmg")
                if (command(listOf(UpdateFiles.tool("ditto"), inside.path, app.path)).first != 0) throw java.io.IOException("the app could not be copied from the .dmg")
            } finally {
                command(listOf(UpdateFiles.tool("hdiutil"), "detach", mount.path, "-force"))
            }
            command(listOf(UpdateFiles.tool("xattr"), "-dr", "com.apple.quarantine", app.path))
            val sign = command(listOf(UpdateFiles.tool("codesign"), "--verify", "--deep", "--strict", app.path))
            if (sign.first != 0) throw java.io.IOException("the app's code signature does not check out: ${sign.second.trim().take(200)}")
            return app
        }

        override fun helperCopy(root: File, os: DesktopOs, into: File): File {
            val launcher = DesktopInstalls.launcherIn(File(into, root.name), os)
            // Made beside it and renamed once whole: a copy cut short (a full disk, a power cut) is never taken for one.
            val part = File(into.path + ".part")
            if (!UpdateFiles.deleteTree(into)) throw java.io.IOException("${into.path} is in the way")
            try {
                UpdateFiles.freshDir(part)
                copyApp(root, File(part, root.name))
                Files.move(part.toPath(), into.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } finally {
                UpdateFiles.deleteTree(part)
            }
            if (!launcher.isFile) throw java.io.IOException("could not copy ${root.path}")
            return launcher
        }

        /** The app's folder or bundle [from] copied to [to], links and permissions kept. */
        fun copyApp(from: File, to: File) {
            when (DesktopInstalls.os(System.getProperty("os.name"))) {
                DesktopOs.MAC -> {
                    if (command(listOf(UpdateFiles.tool("ditto"), from.path, to.path)).first != 0) throw java.io.IOException("ditto: could not copy ${from.path}")
                    // The running app, already opened here: its copy is not asked about again (quarantine off).
                    command(listOf(UpdateFiles.tool("xattr"), "-dr", "com.apple.quarantine", to.path))
                }
                DesktopOs.LINUX -> if (command(listOf(UpdateFiles.tool("cp"), "-a", from.path, to.path)).first != 0) throw java.io.IOException("cp: could not copy ${from.path}")
                else -> copyTree(from, to)
            }
        }

        private fun copyTree(from: File, to: File) {
            val src = from.toPath()
            Files.walk(src).use { s ->
                s.forEach { p ->
                    val t = to.toPath().resolve(src.relativize(p).toString())
                    if (Files.isDirectory(p)) Files.createDirectories(t) else Files.copy(p, t, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
                }
            }
        }

        override fun launch(launcher: File, args: List<String>): Process? = runCatching { UpdateFiles.trackhop(launcher, args).start() }.getOrNull()

        /** The room on [dir]'s disk, or on that of the folder above it that exists. */
        override fun free(dir: File): Long = generateSequence(dir.absoluteFile) { it.parentFile }.firstOrNull { it.isDirectory }?.usableSpace ?: 0

        /** Exit code and output of [cmd]; -1 when it could not run. */
        fun command(cmd: List<String>): Pair<Int, String> = runCatching {
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val out = String(p.inputStream.readBytes())
            p.waitFor() to out
        }.getOrDefault(-1 to "")
    }
}

/** When the computer's owner last asked for a page (LocalOwner; not another program, nor /health): an automatic update waits until the pages are left alone. */
internal object PageActivity {
    @Volatile var last: Long = 0
        private set

    fun seen() { last = System.currentTimeMillis() }

    internal fun reset(at: Long = 0) { last = at }
}

/** The SHA-256 of [bytes], lowercase hex. */
internal fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

private fun T(key: String, vararg args: Any) = DesktopUpdateTexts.t(key, *args)
