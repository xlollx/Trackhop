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
 * the .zip, the macOS app, the .deb, the .tar.gz). [Updates] finds the new version, as before; then:
 *
 * 1. the release's `SHA256SUMS` and `SHA256SUMS.sig` are fetched and the signature checked against
 *    [DesktopUpdateKeys] (no trusted key, no signature, a wrong one: nothing more is downloaded);
 * 2. the file for this install and this processor is downloaded, its SHA-256 checked against the list;
 * 3. it is made ready beside the app (unpacked; for the .msi and the .deb, the current version's
 *    package is fetched too, checked the same way, to go back to);
 * 4. a copy of this version starts as the helper ([DesktopUpdateHelper]), answers, and Trackhop quits;
 *    the helper installs, starts the new version and goes back if it gives no sign of life.
 *
 * By hand from Settings › Updates ("Update now"), or with "Update automatically" (off until the person
 * turns it on): steps 1-3 in the background, step 4 when no sync or other task runs and the pages have
 * not been used for a while, or at the next start. A version that failed here is not tried again by
 * itself. Off altogether while [DesktopUpdateKeys] holds only its placeholder: then the notice links to
 * the release, as before. Everything goes to the log under "update".
 */
internal object DesktopUpdater {
    val TITLE: String get() = DesktopUpdateTexts.t("desktop_update_task")

    /** How long the pages must have been left alone before an automatic update closes Trackhop. */
    const val QUIET_MS = 10 * 60_000L

    /** An automatic update waits this long after the release: time to withdraw a bad one before it spreads. */
    const val MIN_AGE_MS = 24 * 3_600_000L

    /** The largest file Trackhop downloads for an update (the packages are about 100 MB). */
    private const val MAX_BYTES = 600L * 1024 * 1024

    /** How long the quitting Trackhop waits for the helper to say it runs. */
    private const val HANDSHAKE_MS = 60_000L

    /** After a failure in the background (no signature yet, no network, a helper that did not answer): the wait before trying again. */
    private const val RETRY_MS = 6 * 3_600_000L

    /** Where releases and their files come from: GitHub, or SONGPORT_UPDATE_SOURCE (desktop-update.yml's stand-in). */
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
        /** A copy of the app at [root], version [version], under [into] (kept for the next time); its launcher. */
        fun helperCopy(root: File, os: DesktopOs, into: File, version: String): File
        fun launch(launcher: File, args: List<String>): Process?
        /** .deb: how Trackhop becomes root here ("" already root, "pkexec", "sudo"), or null when it cannot. */
        fun elevation(): String?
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
    @Volatile private var helperLogRead = 0L
    /** [Io.elevation], asked once: `sudo -n` leaves a line in the system's log each time. */
    @Volatile private var elevationAsked: Pair<String?, Boolean>? = null
    /** When each release was published (GitHub's API asked once per version, at most hourly when it does not answer). */
    private val published = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile private var publishedAskedAt = 0L
    /** The version whose background preparation, or hand-over, last failed, and when. */
    @Volatile private var failedAt: Pair<String, Long>? = null

    val state: DesktopUpdateState? get() = dataDir?.let { DesktopUpdateState(it) }
    val work: File? get() = workDir

    /** Desktop's start: this computer's install, where data and downloads go, this version. */
    fun configure(install: DesktopInstall, dataDir: File, work: File, version: String, environment: Map<String, String> = emptyMap()) {
        this.install = install
        this.dataDir = dataDir
        this.workDir = work
        current = version.substringBefore(' ').trim()
        Source.of(environment["SONGPORT_UPDATE_SOURCE"])?.let { s ->
            source = s
            Updates.api = s.list
        }
    }

    /** Back to nothing (tests). */
    internal fun reset() {
        install = null; dataDir = null; workDir = null; current = ""; io = RealIo; source = Source.GITHUB
        quit = { kotlin.system.exitProcess(0) }; shown = { false }; clock = System::currentTimeMillis
        busy.set(false); helperLogRead = 0; elevationAsked = null; published.clear(); publishedAskedAt = 0; failedAt = null
        DesktopUpdateKeys.override = null
        publishedAt = ::releasedAt
    }

    /** How the .deb gets installed here ([Io.elevation]), asked once. */
    private fun elevation(): String? = (elevationAsked ?: (io.elevation() to true).also { elevationAsked = it }).first

    /** Where the downloads, the helper's copy and its log go: a cache folder, never the (roaming) data folder. */
    fun workDir(env: Map<String, String>, os: DesktopOs, home: String): File = when (os) {
        DesktopOs.WINDOWS -> File(env["LOCALAPPDATA"]?.takeIf { it.isNotBlank() } ?: "$home\\AppData\\Local", "Trackhop-updates")
        DesktopOs.MAC -> File(home, "Library/Caches/Trackhop/updates")
        else -> File(env["XDG_CACHE_HOME"]?.takeIf { it.isNotBlank() } ?: "$home/.cache", "trackhop/updates")
    }

    /** True when Trackhop can update this install itself: a kind it knows, and a key to check releases with. */
    val ready: Boolean get() = install?.kind != null && DesktopUpdateKeys.trusted().isNotEmpty() && current.isNotEmpty() && current != "dev"

    /** Why "Update now" is not offered for [version] here; null when it is. */
    fun refusal(version: String): String? {
        val i = install ?: return T("desktop_update_why_not_desktop")
        val kind = i.kind ?: return i.managedBy?.let { T("desktop_update_why_managed", it) } ?: i.why ?: T("desktop_update_why_not_desktop")
        if (!ready) return T("desktop_update_why_no_key")
        if (kind.asset(version, i.arch) == null) return T("desktop_update_why_no_asset", kind.label)
        if (kind == InstallKind.LINUX_DEB && elevation() == null) return T("desktop_update_why_no_admin")
        return null
    }

    /** The .deb with a password to type: never installed while nobody is there. */
    fun asksPassword(): Boolean = install?.kind == InstallKind.LINUX_DEB && elevation() == "pkexec"

    // ---------------------------------------------------------------- download and check

    /** An update refused, with the reason in plain words. */
    class Refused(message: String) : Exception(message)

    /**
     * Downloads and checks [version] for this install and makes it ready: the plan the helper will
     * carry out (also saved, for an install at the next start). [needWayBack]: refuse an .msi or .deb
     * update when the current version's package cannot be had to go back to (automatic updates).
     */
    fun prepare(version: String, progress: (String) -> Unit = {}, needWayBack: Boolean = false): UpdatePlan {
        val i = install ?: throw Refused(T("desktop_update_why_not_desktop"))
        refusal(version)?.let { throw Refused(it) }
        val kind = i.kind!!
        val root = i.root!!
        val asset = kind.asset(version, i.arch)!!
        val work = workDir!!
        val tag = "server-v$version"
        val dir = File(work, version).apply { mkdirs() }
        log("preparing $version: ${kind.label}, $asset")
        progress(T("desktop_update_checking", version))
        val sums = File(dir, DesktopUpdateSigning.SUMS)
        val sha = verifiedHash(tag, asset, dir)
        val pkg = File(dir, asset)
        if (DesktopUpdateSigning.matches(pkg, sha)) log("$asset: already downloaded and checked")
        else fetch(tag, asset, pkg, sha) { done, total -> progress(T("desktop_update_downloading", version, mb(done) + if (total > 0) " / ${mb(total)}" else "")) }
        log("$asset: SHA-256 and signature checked")
        val plan = when (kind) {
            InstallKind.WINDOWS_MSI, InstallKind.LINUX_DEB -> {
                progress(T("desktop_update_way_back", current))
                val back = wayBack(kind, i.arch)
                if (back == null && needWayBack) throw Refused(T("desktop_update_why_no_way_back", current, version))
                if (back == null) log("no way back to $current for this update: if $version does not start, install $current again from its release")
                UpdatePlan(
                    kind, i.os, current, version, 0, root, pkg = pkg, previousPkg = back?.first, sums = sums, previousSums = back?.second,
                    elevate = if (kind == InstallKind.LINUX_DEB) elevation().orEmpty() else "", dataDir = dataDir!!, work = work,
                )
            }
            else -> {
                progress(T("desktop_update_unpacking", version))
                val staging = File(root.parentFile, ".trackhop-update-$version")
                FolderSwap.deleteTree(staging)
                staging.mkdirs()
                val staged = io.unpack(kind, pkg, staging, dir)
                val jar = File(DesktopInstalls.appDirIn(staged, i.os), "songport-server-$version.jar")
                if (!jar.isFile) {
                    FolderSwap.deleteTree(staging)
                    throw Refused(T("desktop_update_why_not_it", asset, version))
                }
                UpdatePlan(kind, i.os, current, version, 0, root, staged = staged, backup = File(root.parentFile, ".trackhop-previous-$current"), sums = sums, dataDir = dataDir!!, work = work)
            }
        }
        plan.save(readyFile())
        log("$version is ready to install")
        return plan
    }

    /** [asset]'s SHA-256 from [tag]'s SHA256SUMS, once its signature is checked; refused otherwise. */
    private fun verifiedHash(tag: String, asset: String, dir: File): String {
        val sums = File(dir, DesktopUpdateSigning.SUMS)
        val sig = File(dir, DesktopUpdateSigning.SIGNATURE)
        for ((name, f) in listOf(DesktopUpdateSigning.SUMS to sums, DesktopUpdateSigning.SIGNATURE to sig)) {
            f.delete()
            runCatching { io.download(source.file(tag, name), f, 1_000_000) { _, _ -> } }
                .onFailure { log("$tag: no $name (${it.message})") }
        }
        return when (val v = DesktopUpdateSigning.expected(sums.takeIf { it.isFile }?.readBytes(), sig.takeIf { it.isFile }?.readBytes(), asset, DesktopUpdateKeys.trusted())) {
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
        io.download(url, part, MAX_BYTES, progress)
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
            val v = DesktopUpdateSigning.expected(File(dir, DesktopUpdateSigning.SUMS).takeIf { it.isFile }?.readBytes(), File(dir, DesktopUpdateSigning.SIGNATURE).takeIf { it.isFile }?.readBytes(), asset, DesktopUpdateKeys.trusted())
            return v is DesktopUpdateSigning.Verdict.Listed && DesktopUpdateSigning.matches(File(dir, asset), v.sha256)
        }
        if (good(kept)) return File(kept, asset) to File(kept, DesktopUpdateSigning.SUMS)
        return runCatching {
            val dir = File(workDir, current).apply { mkdirs() }
            val sha = verifiedHash("server-v$current", asset, dir)
            val pkg = File(dir, asset)
            if (!DesktopUpdateSigning.matches(pkg, sha)) fetch("server-v$current", asset, pkg, sha) { _, _ -> }
            pkg to File(dir, DesktopUpdateSigning.SUMS)
        }.onFailure { log("no package of $current to go back to: ${it.message}") }.getOrNull()
    }

    private fun readyFile() = File(workDir, "ready.properties")

    /** The update made ready earlier and still whole, if any. */
    fun readyPlan(): UpdatePlan? {
        val plan = workDir?.let { UpdatePlan.load(readyFile()) } ?: return null
        val whole = plan.from == current && when (plan.kind) {
            InstallKind.WINDOWS_MSI, InstallKind.LINUX_DEB -> plan.pkg?.isFile == true
            else -> plan.staged?.isDirectory == true
        }
        return plan.takeIf { whole }
    }

    // ---------------------------------------------------------------- hand-over

    /**
     * Starts the helper on [plan] and quits Trackhop once it answers; false, with Trackhop still
     * running, when it did not. [background]: the new version starts hidden in the tray.
     */
    fun handOff(plan: UpdatePlan, background: Boolean): Boolean {
        val work = workDir ?: return false
        val i = install ?: return false
        val full = plan.copy(pid = ProcessHandle.current().pid(), args = if (background) listOf("--background") else emptyList())
        val planFile = File(work, "plan.properties")
        full.save(planFile)
        val ack = File(work, "helper.pid")
        ack.delete()
        File(work, "helper.log").delete()
        helperLogRead = 0
        val launcher = runCatching { io.helperCopy(i.root!!, i.os, File(work, "helper"), current) }
            .getOrElse { log("the helper could not be made ready: ${it.message}"); return false.also { failedAt = plan.to to clock() } }
        log("starting the helper (${launcher.path}) to install ${plan.to}")
        val process = io.launch(launcher, listOf("--update-helper", planFile.path)) ?: run {
            log("the helper did not start: Trackhop goes on with ${plan.from}")
            failedAt = plan.to to clock()
            return false
        }
        val until = clock() + HANDSHAKE_MS
        while (clock() < until) {
            if (ack.isFile) {
                log("the helper answered: Trackhop closes to install ${plan.to}")
                readyFile().delete()
                quit()
                return true
            }
            if (!process.isAlive) break
            Thread.sleep(200)
        }
        process.destroyForcibly()
        log("the helper did not answer: Trackhop goes on with ${plan.from}")
        failedAt = plan.to to clock()
        return false
    }

    /** Waits until no sync and no other task runs (Update now), at most [maxMs]. */
    private suspend fun waitForQuiet(self: String?, maxMs: Long, progress: (String) -> Unit): Boolean {
        val until = clock() + maxMs
        while (true) {
            val syncs = SyncState.running.value.size
            val tasks = Tasks.all().count { !it.done && it.id != self }
            if (syncs == 0 && tasks == 0) return true
            if (clock() >= until) return false
            progress(T(if (syncs > 0) "desktop_update_waiting_syncs" else "desktop_update_waiting_task"))
            delay(5_000)
        }
    }

    /** "Update now": a task with its own page; Trackhop closes once the update is ready. Null when one already runs. */
    fun updateNow(version: String, background: Boolean, owner: String = ""): Tasks.Task? {
        if (!busy.compareAndSet(false, true)) return null
        val task = Tasks.startOnce(TITLE, "/settings#updates", { log(it) }, owner) { t ->
            try {
                state?.forgive(version)
                log("Update now: $version")
                val plan = readyPlan()?.takeIf { it.to == version } ?: prepare(version, { t.progress = it })
                if (!waitForQuiet(t.id, 30 * 60_000L) { t.progress = it }) throw Refused(T("desktop_update_why_syncs"))
                t.progress = T(if (plan.kind == InstallKind.LINUX_DEB && plan.elevate == "pkexec") "desktop_update_asks_password" else "desktop_update_closing", version)
                if (!handOff(plan, background)) throw Refused(T("desktop_update_why_helper"))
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
        SyncState.running.value.isEmpty() && Tasks.all().none { !it.done } && now - PageActivity.last >= QUIET_MS

    /** When release [version] was published, from GitHub's API; null when it cannot be told. */
    @Volatile internal var publishedAt: (String) -> Long? = ::releasedAt

    private fun releasedAt(version: String): Long? = runCatching {
        val r = runBlocking { Http.send("GET", source.tag("server-v$version"), mapOf("Accept" to "application/vnd.github+json", "User-Agent" to "Trackhop")) }
        if (r.code != 200) null else parseJson(r.body)["published_at"].str?.let { java.time.Instant.parse(it).toEpochMilli() }
    }.getOrNull()

    /** [publishedAt], remembered; asked again at most hourly while it cannot be told. */
    private fun published(version: String, now: Long): Long? {
        published[version]?.let { return it }
        if (now - publishedAskedAt < 3_600_000L) return null
        publishedAskedAt = now
        return publishedAt(version)?.also { published[version] = it }
    }

    /**
     * Each minute, from Desktop's own timer: copies the helper's last lines into the log and, with
     * "Update automatically" on, gets a new version ready in the background and installs it at a quiet
     * moment. A version that failed here, one released less than a day ago, or an .msi/.deb without a
     * way back, waits.
     */
    fun tick(now: Long = clock()) {
        importHelperLog()
        val st = state ?: return
        if (!st.auto || !ready) return
        val a = Updates.available() ?: return
        if (a.version in st.failed || refusal(a.version) != null) return
        // What failed in the background a little while ago waits (no signature yet, no network, no helper).
        failedAt?.let { (v, at) -> if (v == a.version && now - at < RETRY_MS) return }
        val plan = readyPlan()
        if (plan?.to == a.version) {
            // The .deb with a password prompt waits for the person (Settings says it is ready).
            if (asksPassword() || !quiet(now) || !busy.compareAndSet(false, true)) return
            try {
                log("Update automatically: installing ${a.version} now that Trackhop is idle")
                handOff(plan, background = !shown())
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

    /**
     * Before Trackhop serves its pages: with "Update automatically" on, an update made ready earlier is
     * installed now ("at the next start"). True when Trackhop is handing over and must not go on starting.
     */
    fun atStart(background: Boolean): Boolean {
        importHelperLog()
        val st = state ?: return false
        if (!st.auto || !ready) return false
        val plan = readyPlan() ?: return false
        val a = Updates.available()
        if (a?.version != plan.to || plan.to in st.failed || asksPassword() || refusal(plan.to) != null) return false
        log("Update automatically: installing ${plan.to} at the start")
        return handOff(plan, background)
    }

    /**
     * Once Trackhop answers on [baseUrl]: its sign of life for the helper, and what the last update
     * left to say (the Notifications page for a version that did not start).
     */
    fun started(baseUrl: String, version: String = current) {
        val st = state ?: return
        if (!DesktopApp.isRunning(baseUrl)) return log("no sign of life written: the pages do not answer")
        st.markStarted(StartedMark(version, ProcessHandle.current().pid(), clock()))
        cleanUpLeftovers()
    }

    /** Desktop, once its pages are served: the sign of life, then [tick] every minute, in the background. */
    fun watch(baseUrl: String) {
        Thread({
            runCatching { started(baseUrl) }.onFailure { log("sign of life: ${it.javaClass.simpleName}: ${it.message}") }
            while (true) {
                runCatching { tick() }.onFailure { log("${it.javaClass.simpleName}: ${it.message}") }
                Thread.sleep(60_000)
            }
        }, "desktop-update-watch").apply { isDaemon = true }.start()
    }

    /** What earlier updates left: the unpacked folders of updates not installed, old downloads. */
    private fun cleanUpLeftovers() {
        val i = install ?: return
        val work = workDir ?: return
        if (File(work, "helper.pid").isFile) return
        val ready = UpdatePlan.load(readyFile())
        val leftovers = listOf(".trackhop-update-", ".trackhop-previous-", ".trackhop-failed-")
        i.root?.parentFile?.listFiles { f -> leftovers.any { f.name.startsWith(it) } }?.forEach { d ->
            if (ready?.staged?.parentFile != d) FolderSwap.deleteTree(d)
        }
        work.listFiles { f -> f.isDirectory && f.name.firstOrNull()?.isDigit() == true }?.forEach { d ->
            if (d.name != ready?.to && d.name != current) FolderSwap.deleteTree(d)
        }
    }

    /** The helper's lines, into the log; the outcome, once, on the Notifications page. */
    @Synchronized fun importHelperLog() {
        val work = workDir ?: return
        val file = File(work, "helper.log")
        if (!file.isFile) return
        val (lines, end) = HelperLog(file).read(helperLogRead)
        lines.forEach { Log.add("update", it) }
        helperLogRead = end
        val helperGone = File(work, "helper.pid").let { pid -> !pid.isFile || pid.readText().trim().toLongOrNull()?.let { p -> ProcessHandle.of(p).map { it.isAlive }.orElse(false) } != true }
        if (helperGone) {
            HelperLog(file).read(helperLogRead).first.forEach { Log.add("update", it) }
            file.delete()
            helperLogRead = 0
            tellOutcome()
        }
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
                to.parentFile?.mkdirs()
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
                    if (!name.startsWith("Trackhop/")) throw Refused("unexpected entry in the .zip: $name")
                    val target = base.resolve(name).normalize()
                    if (!target.startsWith(base)) throw Refused("entry outside its folder in the .zip: $name")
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
            val list = command(listOf("tar", "-tzf", pkg.path))
            if (list.first != 0) throw Refused("the .tar.gz cannot be read")
            val bad = list.second.lines().filter { it.isNotBlank() }.firstOrNull { n -> !n.startsWith("Trackhop/") && n != "Trackhop" || n.split('/').any { it == ".." } }
            if (bad != null) throw Refused("unexpected entry in the .tar.gz: $bad")
            into.mkdirs()
            if (command(listOf("tar", "-xzf", pkg.path, "-C", into.path)).first != 0) throw Refused("the .tar.gz could not be unpacked")
            return File(into, "Trackhop")
        }

        /**
         * The app from the .dmg: mounted read-only out of sight, copied with ditto (signature and links
         * kept), unmounted; quarantine taken off (the download is checked: Gatekeeper's first-run question
         * was answered for Trackhop already) and its ad-hoc signature checked whole (codesign).
         */
        internal fun fromDmg(pkg: File, into: File, work: File): File {
            val mount = File(work, "mount").apply { FolderSwap.deleteTree(this); mkdirs() }
            if (command(listOf("hdiutil", "attach", "-nobrowse", "-readonly", "-noautoopen", "-mountpoint", mount.path, pkg.path)).first != 0) throw Refused("the .dmg could not be opened")
            val app = File(into, "Trackhop.app")
            try {
                val inside = mount.listFiles { f -> f.name.endsWith(".app") }?.firstOrNull() ?: throw Refused("no app in the .dmg")
                if (command(listOf("ditto", inside.path, app.path)).first != 0) throw Refused("the app could not be copied from the .dmg")
            } finally {
                command(listOf("hdiutil", "detach", mount.path, "-force"))
            }
            command(listOf("xattr", "-dr", "com.apple.quarantine", app.path))
            val sign = command(listOf("codesign", "--verify", "--deep", "--strict", app.path))
            if (sign.first != 0) throw Refused("the app's code signature does not check out: ${sign.second.trim().take(200)}")
            return app
        }

        override fun helperCopy(root: File, os: DesktopOs, into: File, version: String): File {
            val copy = File(into, root.name)
            val launcher = DesktopInstalls.launcherIn(copy, os)
            // The copy of this same version, from the last time: as good as new.
            if (launcher.isFile && File(DesktopInstalls.appDirIn(copy, os), "songport-server-$version.jar").isFile) return launcher
            FolderSwap.deleteTree(into)
            into.mkdirs()
            val ok = when (os) {
                // The running app, already opened here: its copy is not asked about again (quarantine off).
                DesktopOs.MAC -> command(listOf("ditto", root.path, copy.path)).first == 0 &&
                    command(listOf("xattr", "-dr", "com.apple.quarantine", copy.path)).let { true }
                DesktopOs.LINUX -> command(listOf("cp", "-a", root.path, copy.path)).first == 0
                else -> runCatching { copyTree(root, copy) }.isSuccess
            }
            if (!ok || !launcher.isFile) throw java.io.IOException("could not copy ${root.path}")
            return launcher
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

        override fun launch(launcher: File, args: List<String>): Process? = runCatching {
            ProcessBuilder(listOf(launcher.path) + args).directory(launcher.parentFile)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        }.getOrNull()

        override fun elevation(): String? = when {
            System.getProperty("user.name") == "root" -> ""
            // sudo without a password (-k: not one typed a moment ago): automatic updates need no one there.
            command(listOf("sudo", "-n", "-k", "true")).first == 0 -> "sudo"
            File("/usr/bin/pkexec").canExecute() && (System.getenv("DISPLAY") != null || System.getenv("WAYLAND_DISPLAY") != null) -> "pkexec"
            else -> null
        }

        /** Exit code and output of [cmd]; -1 when it could not run. */
        fun command(cmd: List<String>): Pair<Int, String> = runCatching {
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val out = String(p.inputStream.readBytes())
            p.waitFor() to out
        }.getOrDefault(-1 to "")
    }
}

/** When a page was last asked for (not /health): an automatic update waits until the pages are left alone. */
internal object PageActivity {
    @Volatile var last: Long = 0
        private set

    fun seen() { last = System.currentTimeMillis() }

    internal fun reset(at: Long = 0) { last = at }
}

/** The SHA-256 of [bytes], lowercase hex. */
internal fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

private fun T(key: String, vararg args: Any) = DesktopUpdateTexts.t(key, *args)
