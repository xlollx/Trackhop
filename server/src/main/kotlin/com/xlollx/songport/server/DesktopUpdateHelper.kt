package com.xlollx.songport.server

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Properties

/**
 * The second half of a Desktop update, after Trackhop has quit: a copy of the version being
 * replaced, started as `Trackhop --update-helper <plan>` from Trackhop's update folder, so its own
 * files are never the ones replaced. It waits for Trackhop to end, puts the new version in place
 * ([Installer]), starts it and waits for its sign of life ([StartedMark], written once its pages
 * answer). No sign within [DesktopUpdateHelper.HEALTH_MS], or a new version that ends at once: the
 * previous version is put back and started again, and the version is not tried again by itself.
 * Every step goes to the helper's log, which the running Trackhop copies into its own ([HelperLog]).
 */
internal data class UpdatePlan(
    val kind: InstallKind,
    val os: DesktopOs,
    val from: String,
    val to: String,
    /** The Trackhop that quits for the update. */
    val pid: Long,
    /** What is replaced: the app's folder or bundle (the .msi's and the .deb's folder only to start it). */
    val root: File,
    /** Folder installs: the new version, unpacked beside [root]. */
    val staged: File? = null,
    /** Folder installs: where the current version waits while the new one proves it starts. */
    val backup: File? = null,
    /** .msi, .deb: the new package, and the current version's, to go back to. */
    val pkg: File? = null,
    val previousPkg: File? = null,
    /** The release's signed SHA256SUMS for [pkg], and the current release's for [previousPkg]: checked again just before installing. */
    val sums: File? = null,
    val previousSums: File? = null,
    /** .deb: how to become root ("pkexec", "sudo", or "" when Trackhop runs as root). */
    val elevate: String = "",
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
        put("root", root.path); put("staged", staged?.path); put("backup", backup?.path)
        put("pkg", pkg?.path); put("previousPkg", previousPkg?.path); put("sums", sums?.path); put("previousSums", previousSums?.path)
        put("elevate", elevate); put("dataDir", dataDir.path); put("work", work.path); put("args", args.joinToString("\n"))
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.outputStream().use { p.store(it, "Trackhop Desktop: the update the helper carries out") }
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    companion object {
        fun load(file: File): UpdatePlan? = runCatching {
            val p = Properties().apply { file.inputStream().use { load(it) } }
            fun f(k: String) = p.getProperty(k)?.takeIf { it.isNotEmpty() }?.let { File(it) }
            UpdatePlan(
                InstallKind.valueOf(p.getProperty("kind")), DesktopOs.valueOf(p.getProperty("os")), p.getProperty("from"), p.getProperty("to"),
                p.getProperty("pid").toLong(), File(p.getProperty("root")), f("staged"), f("backup"), f("pkg"), f("previousPkg"),
                f("sums"), f("previousSums"), p.getProperty("elevate").orEmpty(), File(p.getProperty("dataDir")), File(p.getProperty("work")),
                p.getProperty("args").orEmpty().split('\n').filter { it.isNotEmpty() },
            )
        }.getOrNull()
    }
}

/** A Trackhop's sign of life after a start: its version, process and time (DesktopUpdater.markStarted). */
internal data class StartedMark(val version: String, val pid: Long, val at: Long)

/**
 * What Desktop keeps about its updates, in the data folder (`desktop-update/`): the "Update
 * automatically" choice, the versions that did not start here, the last outcome, and the sign of life.
 */
internal class DesktopUpdateState(dataDir: File) {
    private val dir = File(dataDir, "desktop-update")
    private val file = File(dir, "state.properties")
    private val startedFile = File(dir, "started.properties")

    private fun props(f: File) = Properties().apply { runCatching { f.takeIf { it.isFile }?.inputStream()?.use { load(it) } } }

    private fun save(f: File, p: Properties) {
        dir.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.outputStream().use { p.store(it, "Trackhop Desktop: updates") }
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    @get:Synchronized val auto: Boolean get() = props(file).getProperty("auto") == "true"

    @Synchronized fun setAuto(on: Boolean) = save(file, props(file).apply { setProperty("auto", on.toString()) })

    /** The versions that did not install or start here: never tried again by themselves. */
    @get:Synchronized val failed: Set<String> get() = props(file).getProperty("failed").orEmpty().split(',').filter { it.isNotBlank() }.toSet()

    /** The last update: what happened, from which version to which, when, and in plain words. */
    data class Result(val outcome: String, val from: String, val to: String, val at: Long, val text: String)

    @get:Synchronized val result: Result? get() = props(file).let { p ->
        p.getProperty("result")?.let { Result(it, p.getProperty("resultFrom").orEmpty(), p.getProperty("resultTo").orEmpty(), p.getProperty("resultAt")?.toLongOrNull() ?: 0, p.getProperty("resultText").orEmpty()) }
    }

    @Synchronized fun setResult(r: Result) = save(file, props(file).apply {
        setProperty("result", r.outcome); setProperty("resultFrom", r.from); setProperty("resultTo", r.to)
        setProperty("resultAt", r.at.toString()); setProperty("resultText", r.text)
        // Not tried again by itself: a version that did not install or start (not one whose install never began).
        if (r.outcome in FAILED) setProperty("failed", (failed + r.to).joinToString(","))
    })

    /** A failed version tried again by hand (Update now): it leaves the list. */
    @Synchronized fun forgive(version: String) = save(file, props(file).apply { setProperty("failed", (failed - version).joinToString(",")) })

    fun markStarted(m: StartedMark) = save(startedFile, Properties().apply {
        setProperty("version", m.version); setProperty("pid", m.pid.toString()); setProperty("at", m.at.toString())
    })

    fun started(): StartedMark? {
        val p = props(startedFile)
        val v = p.getProperty("version") ?: return null
        return StartedMark(v, p.getProperty("pid")?.toLongOrNull() ?: 0, p.getProperty("at")?.toLongOrNull() ?: 0)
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
    /** The new version in place; false when it is not (what was changed is put back where it can be). */
    fun install(): Boolean

    /** The previous version back in place; false when it could not be. */
    fun restore(): Boolean

    /** After the new version started: what is no longer needed. */
    fun finish() {}
}

/** The processes and the clock, so tests run the whole flow with fakes. */
internal interface HelperSystem {
    fun now(): Long
    fun sleep(ms: Long)
    fun alive(pid: Long): Boolean
    fun kill(pid: Long)
    /** Starts [launcher] on its own; its process id, or null when it did not start. */
    fun start(launcher: File, args: List<String>): Long?
    fun started(): StartedMark?
}

internal class DesktopUpdateHelper(
    private val plan: UpdatePlan,
    private val sys: HelperSystem,
    private val installer: Installer,
    private val state: DesktopUpdateState,
    private val log: (String) -> Unit,
    private val healthMs: Long = HEALTH_MS,
    private val exitMs: Long = EXIT_MS,
) {
    enum class Outcome { INSTALLED, ROLLED_BACK, NOT_INSTALLED, BROKEN, NOT_STARTED }

    fun run(): Outcome {
        log("helper: ${plan.from} → ${plan.to} (${plan.kind.label}, ${plan.root.path})")
        if (!waitForExit(plan.pid)) {
            // Trackhop did not quit: nothing is touched, it goes on as it is.
            log("helper: Trackhop ${plan.from} did not quit: the update is left for later")
            return finish(Outcome.NOT_STARTED, text("desktop_update_result_not_started"))
        }
        val installed = runCatching { installer.install() }.getOrElse { log("helper: install: ${it.javaClass.simpleName}: ${it.message}"); false }
        if (!installed) {
            log("helper: ${plan.to} could not be installed: back to ${plan.from}")
            runCatching { installer.restore() }.onFailure { log("helper: restore: ${it.javaClass.simpleName}: ${it.message}") }
            finish(Outcome.NOT_INSTALLED, text("desktop_update_result_not_installed"))
            return if (startAndWait(plan.from)) Outcome.NOT_INSTALLED
            else finish(Outcome.BROKEN, text("desktop_update_result_broken_install"))
        }
        log("helper: ${plan.to} installed, starting it")
        if (startAndWait(plan.to)) {
            runCatching { installer.finish() }.onFailure { log("helper: clean-up: ${it.message}") }
            log("helper: ${plan.to} started: update done")
            return finish(Outcome.INSTALLED, text("desktop_update_result_installed"))
        }
        log("helper: ${plan.to} did not start: going back to ${plan.from}")
        val restored = runCatching { installer.restore() }.getOrElse { log("helper: restore: ${it.javaClass.simpleName}: ${it.message}"); false }
        if (!restored) {
            return finish(Outcome.BROKEN, text("desktop_update_result_broken_restore"))
        }
        finish(Outcome.ROLLED_BACK, text("desktop_update_result_rolled_back"))
        return if (startAndWait(plan.from)) Outcome.ROLLED_BACK
        else finish(Outcome.BROKEN, text("desktop_update_result_broken_after"))
    }

    /** A result in plain words: [plan]'s versions in it. */
    private fun text(key: String) = DesktopUpdateTexts.t(key, plan.from, plan.to)

    private fun finish(outcome: Outcome, text: String): Outcome {
        log("helper: $text")
        runCatching { state.setResult(DesktopUpdateState.Result(outcome.name, plan.from, plan.to, sys.now(), text)) }
            .onFailure { log("helper: the result could not be saved: ${it.message}") }
        return outcome
    }

    /** Waits for the old Trackhop to end; one that hangs on its way out is stopped. */
    private fun waitForExit(pid: Long): Boolean {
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
     * first, or the time running out, is a start that failed (the process is stopped).
     */
    private fun startAndWait(version: String): Boolean {
        val since = sys.now()
        val pid = sys.start(plan.launcher, plan.args)
        if (pid == null) {
            log("helper: ${plan.launcher.path} could not be started")
            return false
        }
        fun mark() = sys.started()?.takeIf { it.version == version && it.at >= since }
        while (sys.now() - since < healthMs) {
            val m = mark()
            if (m != null) return stays(m, pid, version)
            if (!sys.alive(pid)) {
                // A start that found another Trackhop answering hands over to it and ends: its sign counts.
                sys.sleep(1_000)
                mark()?.let { return stays(it, pid, version) }
                log("helper: Trackhop $version ended before it was up")
                return false
            }
            sys.sleep(1_000)
        }
        log("helper: Trackhop $version gave no sign of life in ${healthMs / 1000} s: stopping it")
        sys.kill(pid)
        return false
    }

    /** The process that gave the sign of life is still there a few seconds later (not one that fell over right after). */
    private fun stays(m: StartedMark, pid: Long, version: String): Boolean {
        if (m.pid != pid) return true
        sys.sleep(STABLE_MS)
        if (sys.alive(pid)) return true
        log("helper: Trackhop $version answered, then ended")
        return false
    }

    companion object {
        /** How long a new version has to answer: its first start can be slow (an antivirus reading every new file). */
        const val HEALTH_MS = 180_000L
        /** How long it must keep running once it answered. */
        const val STABLE_MS = 10_000L
        /** How long Trackhop has to quit. */
        const val EXIT_MS = 90_000L

        /** `Trackhop --update-helper <plan>`: the exit code says the outcome (0: installed). */
        fun main(planPath: String): Int {
            val planFile = File(planPath)
            val plan = UpdatePlan.load(planFile) ?: return 2
            val helperLog = HelperLog(File(plan.work, "helper.log"))
            // The handshake: the quitting Trackhop waits for this file before it goes.
            runCatching { File(plan.work, "helper.pid").writeText(ProcessHandle.current().pid().toString()) }
            val outcome = runCatching {
                DesktopUpdateHelper(plan, RealHelperSystem(plan.dataDir), installerFor(plan, helperLog::add), DesktopUpdateState(plan.dataDir), helperLog::add).run()
            }.getOrElse {
                helperLog.add("helper: ${it.javaClass.simpleName}: ${it.message}")
                runCatching {
                    DesktopUpdateState(plan.dataDir).setResult(
                        DesktopUpdateState.Result(Outcome.BROKEN.name, plan.from, plan.to, System.currentTimeMillis(), DesktopUpdateTexts.t("desktop_update_result_broken_after", plan.from, plan.to)),
                    )
                }
                Outcome.BROKEN
            }
            runCatching { planFile.delete() }
            runCatching { File(plan.work, "helper.pid").delete() }
            return if (outcome == Outcome.INSTALLED) 0 else 1
        }

        fun installerFor(plan: UpdatePlan, log: (String) -> Unit): Installer = when (plan.kind) {
            InstallKind.WINDOWS_ZIP, InstallKind.LINUX_TARGZ, InstallKind.MAC_APP ->
                if (plan.staged != null && plan.backup != null) FolderSwap(plan.root, plan.staged, plan.backup, log) else NoInstall(log)
            InstallKind.WINDOWS_MSI -> PackageInstall(plan, log, Msi())
            InstallKind.LINUX_DEB -> PackageInstall(plan, log, Deb(plan.elevate))
        }
    }

    /** A plan without what its kind needs: nothing is installed, and the current version starts again. */
    private class NoInstall(private val log: (String) -> Unit) : Installer {
        override fun install() = false.also { log("helper: the plan lacks the new version's folder") }
        override fun restore() = true
    }
}

/** The real processes. */
internal class RealHelperSystem(dataDir: File) : HelperSystem {
    private val state = DesktopUpdateState(dataDir)
    override fun now() = System.currentTimeMillis()
    override fun sleep(ms: Long) = Thread.sleep(ms)
    override fun alive(pid: Long) = ProcessHandle.of(pid).map { it.isAlive }.orElse(false)
    override fun kill(pid: Long) { ProcessHandle.of(pid).ifPresent { it.destroyForcibly() } }
    override fun started() = state.started()
    override fun start(launcher: File, args: List<String>): Long? = runCatching {
        ProcessBuilder(listOf(launcher.path) + args).directory(launcher.parentFile)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start().pid()
    }.getOrNull()
}

/**
 * The .zip, the .tar.gz and the macOS app: the folder (or bundle) swapped with the new one unpacked
 * beside it, by renames on the same disk, the current one kept aside until the new one has started.
 * Windows may hold a folder for a moment (an antivirus, Explorer): each rename is tried for a while.
 */
internal class FolderSwap(
    private val root: File,
    private val staged: File,
    private val backup: File,
    private val log: (String) -> Unit,
    private val retryMs: Long = 30_000,
) : Installer {
    override fun install(): Boolean {
        if (!staged.isDirectory) return false.also { log("helper: the new version is missing from ${staged.path}") }
        if (backup.exists() && !deleteTree(backup)) return false.also { log("helper: ${backup.path} is in the way and could not be removed") }
        if (!rename(root, backup)) return false
        if (!rename(staged, root)) {
            rename(backup, root)
            return false
        }
        return true
    }

    override fun restore(): Boolean {
        // Nothing moved yet (or put back already): the current version is where it was.
        if (!backup.exists()) return root.exists()
        if (root.exists()) {
            val failed = File(root.parentFile, ".trackhop-failed-${System.currentTimeMillis()}")
            if (!rename(root, failed)) return false
            deleteTree(failed)
        }
        return rename(backup, root)
    }

    override fun finish() {
        deleteTree(backup)
        // The emptied folder the new version was unpacked in.
        staged.parentFile?.takeIf { it.name.startsWith(".trackhop-update") }?.let { deleteTree(it) }
    }

    private fun rename(from: File, to: File): Boolean {
        val until = System.currentTimeMillis() + retryMs
        while (true) {
            val error = runCatching { Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE) }.exceptionOrNull() ?: return true
            if (System.currentTimeMillis() >= until) {
                log("helper: ${from.path} could not be moved to ${to.path}: ${error.javaClass.simpleName}: ${error.message}")
                return false
            }
            Thread.sleep(1_000)
        }
    }

    companion object {
        /** [dir] and all it holds, links not followed; true when it is gone. */
        fun deleteTree(dir: File): Boolean {
            if (!dir.exists() && !Files.isSymbolicLink(dir.toPath())) return true
            runCatching {
                Files.walk(dir.toPath()).use { s -> s.sorted(Comparator.reverseOrder()).forEach { p -> runCatching { Files.deleteIfExists(p) } } }
            }
            return !dir.exists()
        }
    }
}

/** How a package goes in: msiexec, or apt as root. */
internal interface PackageTool {
    /** The command that installs [pkg] (over a newer one too: going back). */
    fun command(pkg: File, log: File): List<String>
    fun succeeded(exit: Int): Boolean = exit == 0
    /** Worth trying again a little later (another install running). */
    fun busy(exit: Int): Boolean = false
    /** Ended without changing anything (a password prompt dismissed, another install running): nothing to put back. */
    fun untouched(exit: Int): Boolean = false
}

internal class Msi : PackageTool {
    // Per-user, no administrator: the .msi allows going back to an older version (jpackage's MajorUpgrade).
    override fun command(pkg: File, log: File) = listOf("msiexec", "/i", pkg.path, "/qn", "/norestart", "/l*v", log.path)
    // 3010 and 1641: installed, a restart asked for (not with Trackhop closed, but not a failure).
    override fun succeeded(exit: Int) = exit == 0 || exit == 3010 || exit == 1641
    // 1618: another installation is running (Windows Update).
    override fun busy(exit: Int) = exit == 1618
    // Cancelled, busy, the package unreadable, refused by policy: before anything was removed.
    override fun untouched(exit: Int) = exit in setOf(1602, 1618, 1619, 1620, 1625, -1)
}

internal class Deb(private val elevate: String) : PackageTool {
    // pkexec: 126 the password dialog dismissed, 127 not authorised; sudo -n: 1 a password needed. -1: not run at all.
    override fun untouched(exit: Int) = exit == -1 || (elevate == "pkexec" && (exit == 126 || exit == 127)) || (elevate == "sudo" && exit == 1)

    override fun command(pkg: File, log: File): List<String> {
        val apt = listOf("/usr/bin/apt-get", "install", "-y", "--allow-downgrades", "-o", "DPkg::Lock::Timeout=120", pkg.absolutePath)
        return when (elevate) {
            "pkexec" -> listOf("pkexec") + apt
            "sudo" -> listOf("sudo", "-n") + apt
            else -> apt
        }
    }
}

/**
 * The .msi and the .deb: installed by their own tool, checked once more against the signed
 * SHA256SUMS just before (what the tool reads is what was checked). Going back installs the current
 * version's package, kept from the last update or fetched with this one.
 */
internal class PackageInstall(
    private val plan: UpdatePlan,
    private val log: (String) -> Unit,
    private val tool: PackageTool,
    private val run: (List<String>) -> Int = { runCommand(it) },
    private val keys: () -> List<java.security.PublicKey> = DesktopUpdateKeys::trusted,
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
) : Installer {
    /** True once the tool ran on the new package and may have changed the install. */
    private var changed = false

    override fun install(): Boolean = put(plan.pkg, plan.sums, plan.to, installing = true)

    override fun restore(): Boolean {
        // The new package never went in (refused before, password prompt dismissed): the current version is still there.
        if (!changed) return true.also { log("helper: nothing was changed: ${plan.from} stays as it is") }
        if (plan.previousPkg == null) return false.also { log("helper: no package of ${plan.from} to go back to") }
        return put(plan.previousPkg, plan.previousSums, plan.from, installing = false)
    }

    override fun finish() {
        // The package now installed: the way back for the next update.
        val pkg = plan.pkg ?: return
        val kept = File(plan.work, "installed")
        runCatching {
            FolderSwap.deleteTree(kept)
            kept.mkdirs()
            Files.copy(pkg.toPath(), File(kept, pkg.name).toPath(), StandardCopyOption.REPLACE_EXISTING)
            plan.sums?.parentFile?.let { d ->
                listOf(DesktopUpdateSigning.SUMS, DesktopUpdateSigning.SIGNATURE).forEach { n ->
                    File(d, n).takeIf { it.isFile }?.let { Files.copy(it.toPath(), File(kept, n).toPath(), StandardCopyOption.REPLACE_EXISTING) }
                }
            }
        }.onFailure { log("helper: the installed package could not be kept: ${it.message}") }
    }

    private fun put(pkg: File?, sums: File?, version: String, installing: Boolean): Boolean {
        if (pkg == null || !pkg.isFile) return false.also { log("helper: the package of $version is missing") }
        val sig = sums?.let { File(it.parentFile, DesktopUpdateSigning.SIGNATURE) }
        val verdict = DesktopUpdateSigning.expected(sums?.takeIf { it.isFile }?.readBytes(), sig?.takeIf { it.isFile }?.readBytes(), pkg.name, keys())
        if (verdict !is DesktopUpdateSigning.Verdict.Listed || !DesktopUpdateSigning.matches(pkg, verdict.sha256)) {
            log("helper: ${pkg.name} failed its check just before installing: ${(verdict as? DesktopUpdateSigning.Verdict.Refused)?.reason ?: "SHA-256 differs"}")
            return false
        }
        val toolLog = File(plan.work, "install-$version.log")
        repeat(5) { attempt ->
            val cmd = tool.command(pkg, toolLog)
            log("helper: ${cmd.first()} … ${pkg.name}")
            val exit = run(cmd)
            if (installing && !tool.untouched(exit)) changed = true
            if (tool.succeeded(exit)) return true
            log("helper: ${cmd.first()} ended with $exit${if (tool.busy(exit)) " (another installation is running)" else ""}")
            if (!tool.busy(exit) || attempt == 4) return false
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
