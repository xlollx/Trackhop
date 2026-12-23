package com.xlollx.songport.server

import com.xlollx.songport.data.AtomicFiles
import java.io.File
import java.io.StringWriter
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Properties
import java.util.concurrent.TimeUnit

/**
 * The second half of a Desktop update: a copy of the version being replaced, started as
 * `Trackhop --update-helper <plan>` from Trackhop's update folder, so its own files are never the ones
 * replaced. While Trackhop still runs it checks everything once more ([Installer.prepare]), and only
 * then lets Trackhop quit. It then copies the data
 * ([DataCopy]), puts the new version in place, starts it and waits for its sign of life ([StartedMark],
 * written once its pages answer). No sign within [DesktopUpdateHelper.HEALTH_MS], or a new version that
 * ends at once: the previous version and its data are put back and started again, and the version is
 * not tried again by itself. Every step goes to the helper's log, which the running Trackhop copies
 * into its own ([HelperLog]).
 */
internal data class UpdatePlan(
    val kind: InstallKind,
    val os: DesktopOs,
    val from: String,
    val to: String,
    /** The Trackhop that quits for the update. */
    val pid: Long,
    /** What is replaced: the app's folder or bundle (the .msi's only to start it). */
    val root: File,
    /** Folder installs: the new version, unpacked beside [root]. */
    val staged: File? = null,
    /** [staged] as it came out of the checked package ([UpdateFiles.fingerprint]): checked again just before the swap. */
    val stagedPrint: String? = null,
    /** Folder installs: where the current version waits while the new one proves it starts. */
    val backup: File? = null,
    /** .msi: the new package, and the current version's, to go back to. */
    val pkg: File? = null,
    val previousPkg: File? = null,
    /** The release's signed SHA256SUMS for [pkg], and the current release's for [previousPkg]: checked again just before installing. */
    val sums: File? = null,
    val previousSums: File? = null,
    val dataDir: File,
    /** The update folder: the helper's log, its pid, the packages. */
    val work: File,
    /** For the restarted Trackhop (--background when it was hidden in the tray). */
    val args: List<String> = emptyList(),
) {
    val launcher: File get() = DesktopInstalls.launcherIn(root, os)

    fun save(file: File) {
        val p = Properties()
        fun put(k: String, v: Any?) { if (v != null) p.setProperty(k, v.toString()) }
        put("kind", kind.name); put("os", os.name); put("from", from); put("to", to); put("pid", pid)
        put("root", root.path); put("staged", staged?.path); put("stagedPrint", stagedPrint); put("backup", backup?.path)
        put("pkg", pkg?.path); put("previousPkg", previousPkg?.path); put("sums", sums?.path); put("previousSums", previousSums?.path)
        put("dataDir", dataDir.path); put("work", work.path); put("args", args.joinToString("\n"))
        AtomicFiles.write(file, StringWriter().also { p.store(it, "Trackhop Desktop: the update the helper carries out") }.toString())
    }

    companion object {
        fun load(file: File): UpdatePlan? = runCatching {
            val p = Properties().apply { file.inputStream().use { load(it) } }
            fun f(k: String) = p.getProperty(k)?.takeIf { it.isNotEmpty() }?.let { File(it) }
            UpdatePlan(
                InstallKind.valueOf(p.getProperty("kind")), DesktopOs.valueOf(p.getProperty("os")), p.getProperty("from"), p.getProperty("to"),
                p.getProperty("pid").toLong(), File(p.getProperty("root")), f("staged"), p.getProperty("stagedPrint"), f("backup"), f("pkg"), f("previousPkg"),
                f("sums"), f("previousSums"), File(p.getProperty("dataDir")), File(p.getProperty("work")),
                p.getProperty("args").orEmpty().split('\n').filter { it.isNotEmpty() },
            )
        }.getOrNull()
    }
}

/** A Trackhop's sign of life after a start: its version, process and time; [quit]: the person closed it since. */
internal data class StartedMark(val version: String, val pid: Long, val at: Long, val quit: Boolean = false)

/**
 * What Desktop keeps about its updates, in the data folder (`desktop-update/`): the "Update
 * automatically" choice, the versions that did not start here, the last outcome, and the sign of life.
 */
internal class DesktopUpdateState(dataDir: File) {
    private val dir = File(dataDir, "desktop-update")
    private val file = File(dir, "state.properties")
    private val startedFile = File(dir, "started.properties")

    private fun props(f: File) = Properties().apply { runCatching { f.takeIf { it.isFile }?.inputStream()?.use { load(it) } } }

    private fun save(f: File, p: Properties) = AtomicFiles.write(f, StringWriter().also { p.store(it, "Trackhop Desktop: updates") }.toString())

    /** True once something was kept: an update, or the choice, was made here. */
    val used: Boolean get() = dir.isDirectory

    @get:Synchronized val auto: Boolean get() = props(file).getProperty("auto") == "true"

    @Synchronized fun setAuto(on: Boolean) = save(file, props(file).apply { setProperty("auto", on.toString()) })

    /** The versions that did not install or start here: never tried again by themselves. */
    @get:Synchronized val failed: Set<String> get() = props(file).getProperty("failed").orEmpty().split(',').filter { it.isNotBlank() }.toSet()

    /** The last update: what happened, from which version to which, when, and the text that says it (its key, so it is read in the person's language). */
    data class Result(val outcome: String, val from: String, val to: String, val at: Long, val key: String) {
        val text: String get() = DesktopUpdateTexts.t(key, from, to)
    }

    @get:Synchronized val result: Result? get() = props(file).let { p ->
        p.getProperty("result")?.let { Result(it, p.getProperty("resultFrom").orEmpty(), p.getProperty("resultTo").orEmpty(), p.getProperty("resultAt")?.toLongOrNull() ?: 0, p.getProperty("resultKey").orEmpty()) }
    }

    @Synchronized fun setResult(r: Result) = save(file, props(file).apply {
        setProperty("result", r.outcome); setProperty("resultFrom", r.from); setProperty("resultTo", r.to)
        setProperty("resultAt", r.at.toString()); setProperty("resultKey", r.key)
        // Not tried again by itself: a version that did not install or start (not one whose install never began).
        if (r.outcome in FAILED) setProperty("failed", (failed + r.to).joinToString(","))
    })

    /** A failed version tried again by hand (Update now): it leaves the list. */
    @Synchronized fun forgive(version: String) = save(file, props(file).apply { setProperty("failed", (failed - version).joinToString(",")) })

    fun markStarted(m: StartedMark) = save(startedFile, Properties().apply {
        setProperty("version", m.version); setProperty("pid", m.pid.toString()); setProperty("at", m.at.toString())
        if (m.quit) setProperty("quit", "true")
    })

    /** This process is being closed on purpose: a start so short is not one that failed. */
    fun markQuit(pid: Long) { started()?.takeIf { it.pid == pid }?.let { markStarted(it.copy(quit = true)) } }

    fun started(): StartedMark? {
        val p = props(startedFile)
        val v = p.getProperty("version") ?: return null
        return StartedMark(v, p.getProperty("pid")?.toLongOrNull() ?: 0, p.getProperty("at")?.toLongOrNull() ?: 0, p.getProperty("quit") == "true")
    }

    private companion object {
        val FAILED = setOf(DesktopUpdateHelper.Outcome.ROLLED_BACK.name, DesktopUpdateHelper.Outcome.NOT_INSTALLED.name, DesktopUpdateHelper.Outcome.BROKEN.name)
    }
}

/**
 * The helper's own log (`helper.log` in the update folder): written by the helper, copied line by
 * line into the app's log by whichever Trackhop runs next ([DesktopUpdater]), so it shows on the Log
 * page and in songport.log.
 */
internal class HelperLog(private val file: File) {
    private val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun add(line: String) {
        runCatching {
            file.parentFile?.mkdirs()
            file.appendText("${LocalDateTime.now().format(time)} $line\n")
        }
        println(line)
    }

    /** The lines after the first [from] bytes, and where they end. */
    fun read(from: Long): Pair<List<String>, Long> {
        val none = emptyList<String>() to from
        if (!file.isFile || file.length() <= from) return none
        return runCatching {
            java.io.RandomAccessFile(file, "r").use { f ->
                f.seek(from)
                val bytes = ByteArray((f.length() - from).coerceAtMost(1_000_000L).toInt())
                f.readFully(bytes)
                // Up to the last whole line: one being written stays for the next read.
                val end = bytes.lastIndexOf('\n'.code.toByte())
                if (end < 0) none else String(bytes, 0, end, Charsets.UTF_8).lines().filter { it.isNotBlank() } to from + end + 1
            }
        }.getOrDefault(none)
    }
}

/** Puts a version in place and takes it back: one for each kind of install. */
internal interface Installer {
    /**
     * Before Trackhop quits: everything checked and at hand. Null when it is; else
     * why not, by the text's key, with nothing changed and Trackhop still running.
     */
    fun prepare(): String? = null

    /** The new version in place; false when it is not (what was changed is put back where it can be). */
    fun install(): Boolean

    /**
     * The previous version back in place; false when it could not be. [force]: even where it looks
     * untouched (it was put back, and does not start).
     */
    fun restore(force: Boolean = false): Boolean

    /** After the new version started: what is no longer needed. */
    fun finish() {}

    /** At the very end, however it went. */
    fun close() {}
}

/** The processes, the clock and the data's lock, so tests run the whole flow with fakes. */
internal interface HelperSystem {
    fun now(): Long
    fun sleep(ms: Long)
    fun alive(pid: Long): Boolean
    /** Stops [pid] and what it started. */
    fun kill(pid: Long)
    /** Starts [launcher] on its own; its process id, or null when it did not start. */
    fun start(launcher: File, args: List<String>): Long?
    fun started(): StartedMark?
    /** Trackhop said that it quits now (no sync was running). */
    fun closing(): Boolean = true
    /** Takes the data folder, so that no Trackhop starts on it meanwhile; false when another one has it. */
    fun lockData(): Boolean = true
    fun unlockData() {}
}

internal class DesktopUpdateHelper(
    private val plan: UpdatePlan,
    private val sys: HelperSystem,
    private val installer: Installer,
    private val state: DesktopUpdateState,
    private val data: DataCopy,
    private val log: (String) -> Unit,
    private val healthMs: Long = HEALTH_MS,
    private val exitMs: Long = EXIT_MS,
) {
    enum class Outcome { INSTALLED, ROLLED_BACK, NOT_INSTALLED, BROKEN, NOT_STARTED }

    /** How a start went: it answers and stays; it never answered; it answered, then ended. */
    private enum class Start { UP, SILENT, FELL }

    fun run(): Outcome = try { update() } finally {
        sys.unlockData()
        installer.close()
    }

    private fun update(): Outcome {
        log("helper: ${plan.from} → ${plan.to} (${plan.kind.label}, ${plan.root.path})")
        if (!waitForExit(plan.pid)) {
            // Trackhop did not quit: nothing is touched, it goes on as it is.
            log("helper: Trackhop ${plan.from} did not quit: the update is left for later")
            return finish(Outcome.NOT_STARTED, "desktop_update_result_not_started")
        }
        if (!lockData()) {
            log("helper: another Trackhop has the data folder: the update is left for later")
            return finish(Outcome.NOT_STARTED, "desktop_update_result_not_started")
        }
        if (!data.take()) {
            // The disk is full, most of all: no update without a way back for the data.
            finish(Outcome.NOT_STARTED, "desktop_update_result_no_copy")
            startPrevious()
            return Outcome.NOT_STARTED
        }
        val installed = runCatching { installer.install() }.getOrElse { log("helper: install: ${it.javaClass.simpleName}: ${it.message}"); false }
        if (!installed) {
            log("helper: ${plan.to} could not be installed: back to ${plan.from}")
            restoreProgram()
            finish(Outcome.NOT_INSTALLED, "desktop_update_result_not_installed")
            return if (startPrevious()) Outcome.NOT_INSTALLED.also { data.drop() }
            else finish(Outcome.BROKEN, "desktop_update_result_broken_install")
        }
        log("helper: ${plan.to} installed, starting it")
        val start = startAndWait(plan.to)
        if (start == Start.UP) {
            runCatching { installer.finish() }.onFailure { log("helper: clean-up: ${it.message}") }
            data.drop()
            log("helper: ${plan.to} started: update done")
            return finish(Outcome.INSTALLED, "desktop_update_result_installed")
        }
        if (!lockData() && start == Start.FELL) {
            // Opened again meanwhile, and it holds the data: it runs, and nothing is taken from under it.
            log("helper: ${plan.to} runs again: left as it is")
            return finish(Outcome.INSTALLED, "desktop_update_result_installed")
        }
        log("helper: ${plan.to} did not start: going back to ${plan.from}")
        // One that never answered did nothing for the person: whatever it wrote was its own changes to
        // the data. One that answered may have synced and renewed sign-ins: its data stays, unless the
        // previous version does not start on it.
        var whole = start != Start.SILENT || restoreData()
        if (!restoreProgram()) return finish(Outcome.BROKEN, "desktop_update_result_broken_restore")
        finish(Outcome.ROLLED_BACK, "desktop_update_result_rolled_back")
        // A copy that could not all be put back is not thrown away.
        if (startPrevious()) return Outcome.ROLLED_BACK.also { if (whole) data.drop() }
        if (start == Start.FELL) {
            log("helper: ${plan.from} does not start on the data ${plan.to} left: the data goes back too")
            lockData()
            whole = restoreData()
            if (startPrevious()) return Outcome.ROLLED_BACK.also { if (whole) data.drop() }
        }
        return finish(Outcome.BROKEN, "desktop_update_result_broken_after")
    }

    /** The data as it was, tried again for a while: on Windows a file may be held a moment longer. */
    private fun restoreData(): Boolean {
        repeat(4) { if (data.restore()) return true; sys.sleep(2_000) }
        return data.restore()
    }

    private fun restoreProgram(force: Boolean = false): Boolean =
        runCatching { installer.restore(force) }.getOrElse { log("helper: restore: ${it.javaClass.simpleName}: ${it.message}"); false }

    /** The version before, started again: with its program put back once more when it does not start as it was left. */
    private fun startPrevious(): Boolean {
        if (startAndWait(plan.from, last = true) == Start.UP) return true
        if (!lockData()) return true.also { log("helper: Trackhop was opened again meanwhile: left running") }
        return restoreProgram(force = true) && startAndWait(plan.from, last = true) == Start.UP
    }

    private fun lockData(): Boolean {
        val until = sys.now() + 15_000
        while (!sys.lockData()) {
            if (sys.now() >= until) return false
            sys.sleep(500)
        }
        return true
    }

    private fun finish(outcome: Outcome, key: String): Outcome {
        log("helper: ${DesktopUpdateTexts.t(key, plan.from, plan.to)}")
        runCatching { state.setResult(DesktopUpdateState.Result(outcome.name, plan.from, plan.to, sys.now(), key)) }
            .onFailure { log("helper: the result could not be saved: ${it.message}") }
        return outcome
    }

    /**
     * Waits for the old Trackhop to end: as long as it takes until it says it quits (it waits for its
     * syncs, [CLOSING_MS] at most), then [exitMs]; one that hangs on its way out is stopped.
     */
    private fun waitForExit(pid: Long): Boolean {
        val patience = sys.now() + CLOSING_MS
        while (sys.alive(pid) && !sys.closing()) {
            if (sys.now() >= patience) return false
            sys.sleep(250)
        }
        // Gone without a word: the person quit it, or it changed its mind. Not a moment to install anything.
        if (!sys.closing()) return false
        val until = sys.now() + exitMs
        while (sys.alive(pid)) {
            if (sys.now() >= until) {
                log("helper: Trackhop $pid still runs after ${exitMs / 1000} s: stopping it")
                sys.kill(pid)
                val hard = sys.now() + 10_000
                while (sys.alive(pid)) {
                    if (sys.now() >= hard) return false
                    sys.sleep(250)
                }
                return true
            }
            sys.sleep(250)
        }
        return true
    }

    /**
     * Starts the installed Trackhop and waits for its sign of life with [version]; a process that ends
     * first, or the time running out, is a start that failed (the process is stopped). [last]: the
     * version put back, never stopped: one that runs without having answered yet (a slow disk, or one so
     * full that the sign cannot be written) is still the person's Trackhop.
     */
    private fun startAndWait(version: String, last: Boolean = false): Start {
        val since = sys.now()
        sys.unlockData()
        val pid = sys.start(plan.launcher, plan.args)
        if (pid == null) {
            log("helper: ${plan.launcher.path} could not be started")
            return Start.SILENT
        }
        fun mark() = sys.started()?.takeIf { it.version == version && it.at >= since }
        while (sys.now() - since < healthMs) {
            val m = mark()
            if (m != null) return stays(m, version)
            if (!sys.alive(pid)) {
                // A start that found another Trackhop answering hands over to it and ends: its sign counts.
                sys.sleep(1_000)
                mark()?.let { return stays(it, version) }
                log("helper: Trackhop $version ended before it was up")
                return Start.SILENT
            }
            sys.sleep(1_000)
        }
        if (last) {
            log("helper: Trackhop $version runs, but gave no sign of life in ${healthMs / 1000} s: left running")
            return Start.UP
        }
        log("helper: Trackhop $version gave no sign of life in ${healthMs / 1000} s: stopping it")
        sys.kill(pid)
        return Start.SILENT
    }

    /** The process that gave the sign of life is still there a few seconds later; or the person closed it, and maybe opened it again. */
    private fun stays(m: StartedMark, version: String): Start {
        sys.sleep(STABLE_MS)
        if (sys.alive(m.pid) || sys.started()?.let { it.version == version && it.at >= m.at && (it.quit || sys.alive(it.pid)) } == true) return Start.UP
        log("helper: Trackhop $version answered, then ended")
        return Start.FELL
    }

    companion object {
        /** How long a new version has to answer: its first start can be slow (an antivirus reading every new file). */
        const val HEALTH_MS = 180_000L
        /** How long it must keep running once it answered. */
        const val STABLE_MS = 10_000L
        /** How long Trackhop has to quit, once it said it does. */
        const val EXIT_MS = 90_000L
        /** How long Trackhop may wait for its syncs before it quits (DesktopUpdater.SYNCS_MS and some). */
        const val CLOSING_MS = 40 * 60_000L

        // Files in the update folder, between Trackhop and its helper.
        /** Held (locked) by the helper as long as it runs: told by the system, so right after a power cut too. */
        const val LOCK = "helper.lock"
        /** Written by the helper once everything is ready: Trackhop may quit. */
        const val ACK = "helper.pid"
        /** Written by the helper that gives up before Trackhop quits: the text's key. */
        const val WHY = "helper.why"
        /** Written by Trackhop as it quits. */
        const val CLOSING = "closing"
        const val PLAN = "plan.properties"

        /** `Trackhop --update-helper <plan>`: the exit code says the outcome (0: installed). */
        fun main(planPath: String, version: String, work: File = DesktopUpdater.workDir(), root: Boolean = DesktopInstalls.SystemProbe.root): Int {
            // A build that trusts no key installs nothing, whoever starts it; nor does root.
            if (DesktopUpdateKeys.trusted().isEmpty() || root) return 2
            // Only this user's own update folder, and in it a plan of this very version, for a newer one.
            val planFile = File(planPath)
            fun real(f: File) = runCatching { f.toPath().toRealPath() }.getOrNull()
            if (real(work) == null || real(planFile) != real(work)!!.resolve(PLAN)) return 2
            if (runCatching { UpdateFiles.privateDir(work) }.isFailure) return 2
            val plan = UpdatePlan.load(planFile) ?: return 2
            if (real(plan.work) != real(work) || plan.from != version || !DesktopUpdater.mayFollow(plan.to, plan.from)) return 2
            // Trackhop may hold it for an instant while it looks (UpdateFiles.locked): tried a few times.
            val lock = (0 until 10).firstNotNullOfOrNull { UpdateFiles.lock(File(plan.work, LOCK)) ?: null.also { Thread.sleep(200) } } ?: return 2
            return try { carryOut(plan, planFile) } finally { runCatching { lock.release() }; runCatching { lock.acquiredBy().close() } }
        }

        private fun carryOut(plan: UpdatePlan, planFile: File): Int {
            val helperLog = HelperLog(File(plan.work, "helper.log"))
            val installer = installerFor(plan, helperLog::add)
            val why = runCatching { installer.prepare() }.getOrElse { helperLog.add("helper: ${it.javaClass.simpleName}: ${it.message}"); "desktop_update_why_helper" }
            if (why != null) {
                installer.close()
                AtomicFiles.write(File(plan.work, WHY), why)
                return 3
            }
            // The handshake: Trackhop waits for this file before it goes.
            AtomicFiles.write(File(plan.work, ACK), ProcessHandle.current().pid().toString())
            val state = DesktopUpdateState(plan.dataDir)
            val outcome = runCatching {
                DesktopUpdateHelper(plan, RealHelperSystem(plan), installer, state, DataCopy(plan.dataDir, helperLog::add), helperLog::add).run()
            }.getOrElse {
                helperLog.add("helper: ${it.javaClass.simpleName}: ${it.message}")
                runCatching { state.setResult(DesktopUpdateState.Result(Outcome.BROKEN.name, plan.from, plan.to, System.currentTimeMillis(), "desktop_update_result_broken_after")) }
                Outcome.BROKEN
            }
            listOf(planFile, File(plan.work, ACK), File(plan.work, CLOSING)).forEach { it.delete() }
            return if (outcome == Outcome.INSTALLED) 0 else 1
        }

        fun installerFor(plan: UpdatePlan, log: (String) -> Unit): Installer = when (plan.kind) {
            InstallKind.WINDOWS_ZIP, InstallKind.LINUX_TARGZ, InstallKind.MAC_APP ->
                if (plan.staged != null && plan.backup != null && plan.stagedPrint != null) FolderSwap(plan.root, plan.staged, plan.stagedPrint, plan.backup, Beside(plan.work, log), log) else NoInstall(log)
            InstallKind.WINDOWS_MSI -> MsiInstall(plan, log)
        }
    }

    /** A plan without what its kind needs: nothing is installed. */
    private class NoInstall(private val log: (String) -> Unit) : Installer {
        override fun prepare() = "desktop_update_why_helper".also { log("helper: the plan lacks the new version's folder") }
        override fun install() = false
        override fun restore(force: Boolean) = !force
    }
}

/** The real processes. */
internal class RealHelperSystem(private val plan: UpdatePlan) : HelperSystem {
    private val state = DesktopUpdateState(plan.dataDir)
    private var lock: FileLock? = null

    override fun now() = System.currentTimeMillis()
    override fun sleep(ms: Long) = Thread.sleep(ms)
    override fun alive(pid: Long) = ProcessHandle.of(pid).map { it.isAlive }.orElse(false)
    override fun kill(pid: Long) {
        ProcessHandle.of(pid).ifPresent { p ->
            // The launcher may have started the real one as its child: both go.
            val all = p.descendants().toList() + p
            all.forEach { it.destroyForcibly() }
            all.forEach { runCatching { it.onExit().get(10, TimeUnit.SECONDS) } }
        }
    }
    override fun started() = state.started()
    override fun closing() = File(plan.work, DesktopUpdateHelper.CLOSING).isFile

    /** DesktopApp.lockDataDir's lock; a disk without locks is as if it were taken, as there. */
    override fun lockData(): Boolean {
        if (lock != null) return true
        lock = runCatching { UpdateFiles.lock(File(plan.dataDir, "trackhop.lock")) }.getOrElse { return true }
        return lock != null
    }

    override fun unlockData() {
        lock?.let { l -> runCatching { l.release() }; runCatching { l.acquiredBy().close() } }
        lock = null
    }

    override fun start(launcher: File, args: List<String>): Long? = runCatching { UpdateFiles.trackhop(launcher, args).start().pid() }.getOrNull()
}

/**
 * The .zip, the .tar.gz and the macOS app: the folder (or bundle) swapped with the new one unpacked
 * beside it, by two renames on the same disk, the current one kept aside until the new one has started.
 * The new folder goes in only with the fingerprint it had when it came out of the checked package.
 * Windows may hold a folder for a moment (an antivirus, Explorer): the swap is tried for a while, and
 * between two tries the current version is back in its place, never missing.
 */
internal class FolderSwap(
    private val root: File,
    private val staged: File,
    private val print: String,
    private val backup: File,
    private val beside: Beside,
    private val log: (String) -> Unit,
    private val retryMs: Long = 30_000,
    private val move: (File, File) -> Unit = { a, b -> Files.move(a.toPath(), b.toPath(), StandardCopyOption.ATOMIC_MOVE) },
) : Installer {
    /** The new version is [staged] still, file by file. */
    private fun same(): Boolean {
        val now = runCatching { UpdateFiles.fingerprint(staged) }.getOrNull()
        if (now != print) log("helper: the unpacked version is not the one that was checked (${staged.path}): not installed")
        return now == print
    }

    override fun prepare(): String? = if (same()) null else "desktop_update_why_changed"

    override fun install(): Boolean {
        if (runCatching { beside.claim(backup) }.isFailure) return false.also { log("helper: ${backup.path} is in the way and could not be removed") }
        // Checked now, with Trackhop closed: what is renamed in the next line is what was checked.
        if (!same()) return false
        return retrying("${staged.path} could not take the place of ${root.path}") {
            move(root, backup)
            try {
                move(staged, root)
            } catch (e: Exception) {
                if (!retrying("${root.path} could not be put back") { move(backup, root) }) return false
                throw e
            }
        }
    }

    override fun restore(force: Boolean): Boolean {
        // Nothing moved yet (or put back already): the current version is where it was.
        if (!backup.exists()) return root.exists() && !force
        if (root.exists()) {
            val failed = runCatching { beside.claim(File(root.parentFile, "${Beside.FAILED}${System.currentTimeMillis()}")) }.getOrElse { log("helper: ${it.message}"); return false }
            if (!retrying("${root.path} could not be taken out") { move(root, failed) }) return false
            beside.remove(failed)
        }
        if (retrying("${backup.path} could not be put back") { move(backup, root) }) return true
        // Held by some program: a copy of it will do.
        return runCatching { DesktopUpdater.RealIo.copyApp(backup, root); true }.getOrElse { log("helper: nor copied: ${it.message}"); false }
    }

    override fun finish() {
        beside.remove(backup)
        // The emptied folder the new version was unpacked in.
        staged.parentFile?.let { beside.remove(it) }
    }

    private inline fun retrying(what: String, step: () -> Unit): Boolean {
        val until = System.currentTimeMillis() + retryMs
        while (true) {
            try {
                step()
                return true
            } catch (e: Exception) {
                if (System.currentTimeMillis() >= until) {
                    log("helper: $what: ${e.javaClass.simpleName}: ${e.message}")
                    return false
                }
            }
            Thread.sleep(1_000)
        }
    }
}

/**
 * The .msi, by Windows Installer: per user, no administrator, from a folder only this user can write
 * to, checked just before. Going back installs the current version's package over it (jpackage's .msi
 * allows an older version).
 */
internal class MsiInstall(
    private val plan: UpdatePlan,
    private val log: (String) -> Unit,
    private val keys: () -> List<java.security.PublicKey> = DesktopUpdateKeys::trusted,
    private val run: (List<String>) -> Int = { runCommand(it) },
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
    private val msiexec: () -> String = { UpdateFiles.tool("msiexec") },
) : Installer {
    /** The SHA-256 [pkg] must have and has, by [sums] and its signature; null when it fails the check. */
    private fun checked(pkg: File?, sums: File?, version: String): String? {
        if (pkg == null || !pkg.isFile) return null.also { log("helper: the package of $version is missing") }
        // The package of that version and no other: its name, in the signed list, says it.
        if (pkg.name != plan.kind.asset(version, DesktopArch.X64) && pkg.name != plan.kind.asset(version, DesktopArch.ARM64)) return null.also { log("helper: ${pkg.name} is not the package of $version") }
        val list = sums?.takeIf { it.isFile }
        val verdict = DesktopUpdateSigning.expected(list?.readBytes(), list?.let { DesktopUpdateSigning.signatures(it) }.orEmpty(), pkg.name, keys())
        if (verdict is DesktopUpdateSigning.Verdict.Listed && DesktopUpdateSigning.matches(pkg, verdict.sha256)) return verdict.sha256
        log("helper: ${pkg.name} failed its check just before installing: ${(verdict as? DesktopUpdateSigning.Verdict.Refused)?.reason ?: "SHA-256 differs"}")
        return null
    }

    /** The program of the current version is still there, as before the package tool ran (it undoes what it could not finish). */
    private fun untouched(): Boolean =
        plan.launcher.isFile && File(DesktopInstalls.appDirIn(plan.root, plan.os), "songport-server-${plan.from}.jar").isFile

    override fun finish() {
        // The package now installed: the way back for the next update.
        val pkg = plan.pkg ?: return
        val kept = File(plan.work, "installed")
        runCatching {
            UpdateFiles.deleteTree(kept)
            kept.mkdirs()
            Files.copy(pkg.toPath(), File(kept, pkg.name).toPath(), StandardCopyOption.REPLACE_EXISTING)
            plan.sums?.parentFile?.let { d ->
                listOf(DesktopUpdateSigning.SUMS, DesktopUpdateSigning.SIGNATURE, DesktopUpdateSigning.SIGNATURE2).forEach { n ->
                    File(d, n).takeIf { it.isFile }?.let { Files.copy(it.toPath(), File(kept, n).toPath(), StandardCopyOption.REPLACE_EXISTING) }
                }
            }
        }.onFailure { log("helper: the installed package could not be kept: ${it.message}") }
    }

    override fun prepare(): String? = if (checked(plan.pkg, plan.sums, plan.to) != null) null else "desktop_update_why_helper"

    override fun install(): Boolean = put(plan.pkg, plan.sums, plan.to)

    override fun restore(force: Boolean): Boolean {
        // Windows Installer put the current version back itself, or never touched it.
        if (!force && untouched()) return true.also { log("helper: ${plan.from} is still in place") }
        if (plan.previousPkg == null) return false.also { log("helper: no package of ${plan.from} to go back to") }
        return put(plan.previousPkg, plan.previousSums, plan.from)
    }

    private fun put(pkg: File?, sums: File?, version: String): Boolean {
        if (checked(pkg, sums, version) == null) return false
        val cmd = listOf(msiexec(), "/i", pkg!!.path, "/qn", "/norestart", "/l*v", File(plan.work, "install-$version.log").path)
        repeat(5) { attempt ->
            log("helper: msiexec … ${pkg.name}")
            val exit = run(cmd)
            // 3010 and 1641: installed, a restart asked for (not with Trackhop closed, but not a failure).
            if (exit == 0 || exit == 3010 || exit == 1641) return true
            // 1618: another installation is running (Windows Update): tried again a little later.
            log("helper: msiexec ended with $exit${if (exit == 1618) " (another installation is running)" else ""}")
            if (exit != 1618 || attempt == 4) return false
            pause(20_000)
        }
        return false
    }

    companion object {
        fun runCommand(cmd: List<String>): Int = runCatching {
            ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor()
        }.getOrDefault(-1)
    }
}
