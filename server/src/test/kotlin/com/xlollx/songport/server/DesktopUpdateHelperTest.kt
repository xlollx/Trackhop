package com.xlollx.songport.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The helper that installs an update once Trackhop has quit: each way it can go (installed, not
 * installed, rolled back, broken, not started), with a made-up clock, processes and installer; then
 * the folder swap on real files and the package installs with a made-up msiexec/apt.
 */
class DesktopUpdateHelperTest {
    @get:Rule val tmp = TemporaryFolder()

    /** The processes: the old Trackhop (pid 42) and what the helper starts, which write their sign of life as told. */
    private class Computer : HelperSystem {
        var time = 1_000_000L
        val alive = mutableSetOf<Long>()
        var mark: StartedMark? = null
        var nextPid = 100L
        val starts = mutableListOf<Pair<String, List<String>>>()
        /** What a start of the installed version does, by version: "up", "crash", "silent", "up-then-crash". */
        var installed = "0.9.0"
        val behaviour = mutableMapOf("0.9.0" to "up", "0.9.1" to "up")
        var killable = true
        private var crashOnNextSleep: Long? = null

        override fun now() = time
        override fun sleep(ms: Long) {
            time += ms
            crashOnNextSleep?.let { alive -= it; crashOnNextSleep = null }
        }
        override fun alive(pid: Long) = pid in alive
        override fun kill(pid: Long) { if (killable) alive -= pid }
        override fun started() = mark
        override fun start(launcher: File, args: List<String>): Long? {
            val pid = nextPid++
            starts += installed to args
            when (behaviour[installed]) {
                "up" -> { alive += pid; mark = StartedMark(installed, pid, time) }
                "up-then-crash" -> { alive += pid; mark = StartedMark(installed, pid, time); crashOnNextSleep = pid }
                "silent" -> alive += pid
                "crash" -> {}
                "nothing" -> return null
            }
            return pid
        }
    }

    /** Puts "0.9.1" in place or not, and "0.9.0" back or not. */
    private class Swap(val computer: Computer, val installs: Boolean = true, val restores: Boolean = true) : Installer {
        val calls = mutableListOf<String>()
        override fun install(): Boolean { calls += "install"; if (installs) computer.installed = "0.9.1"; return installs }
        override fun restore(): Boolean { calls += "restore"; if (restores) computer.installed = "0.9.0"; return restores }
        override fun finish() { calls += "finish" }
    }

    private fun plan(dir: File = tmp.root) = UpdatePlan(
        InstallKind.LINUX_TARGZ, DesktopOs.LINUX, "0.9.0", "0.9.1", 42, File(dir, "apps/Trackhop"),
        staged = File(dir, "apps/.trackhop-update-0.9.1/Trackhop"), backup = File(dir, "apps/.trackhop-previous-0.9.0"),
        dataDir = File(dir, "data"), work = File(dir, "work"), args = listOf("--background"),
    )

    private fun run(computer: Computer, swap: Installer, state: DesktopUpdateState = DesktopUpdateState(File(tmp.root, "data")), log: MutableList<String> = mutableListOf()) =
        DesktopUpdateHelper(plan(), computer, swap, state, { log += it }, healthMs = 60_000, exitMs = 30_000).run()

    @Test fun theNewVersionStartsAndStays() {
        val c = Computer().apply { alive += 42 }
        // The old Trackhop ends a moment after the helper starts.
        val swap = Swap(c)
        val state = DesktopUpdateState(File(tmp.root, "data"))
        val log = mutableListOf<String>()
        val outcome = DesktopUpdateHelper(plan(), object : HelperSystem by c {
            var waited = 0
            override fun alive(pid: Long) = if (pid == 42L) (waited++ < 3) else c.alive(pid)
        }, swap, state, { log += it }, healthMs = 60_000, exitMs = 30_000).run()
        assertEquals(DesktopUpdateHelper.Outcome.INSTALLED, outcome)
        assertEquals(listOf("install", "finish"), swap.calls)
        assertEquals(listOf("0.9.1" to listOf("--background")), c.starts)
        assertEquals(DesktopUpdateHelper.Outcome.INSTALLED.name, state.result!!.outcome)
        assertEquals(DesktopUpdateTexts.t("desktop_update_result_installed", "0.9.0", "0.9.1"), state.result!!.text)
        assertTrue(state.failed.isEmpty())
        assertTrue(log.joinToString("\n"), log.any { "0.9.1 started" in it })
    }

    @Test fun aNewVersionThatEndsAtOnceIsTakenBack() {
        val c = Computer().apply { behaviour["0.9.1"] = "crash" }
        val swap = Swap(c)
        val state = DesktopUpdateState(File(tmp.root, "data"))
        assertEquals(DesktopUpdateHelper.Outcome.ROLLED_BACK, run(c, swap, state))
        assertEquals(listOf("install", "restore"), swap.calls)
        assertEquals(listOf("0.9.1", "0.9.0"), c.starts.map { it.first })
        assertEquals(setOf("0.9.1"), state.failed)
        assertEquals(DesktopUpdateTexts.t("desktop_update_result_rolled_back", "0.9.0", "0.9.1"), state.result!!.text)
    }

    @Test fun aNewVersionThatNeverAnswersIsStoppedAndTakenBack() {
        val c = Computer().apply { behaviour["0.9.1"] = "silent" }
        val swap = Swap(c)
        val log = mutableListOf<String>()
        assertEquals(DesktopUpdateHelper.Outcome.ROLLED_BACK, run(c, swap, log = log))
        // The silent one was stopped before the old one came back.
        assertFalse(c.alive(100))
        assertTrue(c.alive(101))
        assertTrue(log.joinToString("\n"), log.any { "no sign of life" in it })
    }

    @Test fun aNewVersionThatAnswersThenFallsOverIsTakenBack() {
        val c = Computer().apply { behaviour["0.9.1"] = "up-then-crash" }
        assertEquals(DesktopUpdateHelper.Outcome.ROLLED_BACK, run(c, Swap(c)))
        assertEquals(listOf("0.9.1", "0.9.0"), c.starts.map { it.first })
    }

    @Test fun anOldSignOfLifeDoesNotCount() {
        // A mark of 0.9.1 from before this start (an earlier try): not this start's.
        val c = Computer().apply { behaviour["0.9.1"] = "silent"; mark = StartedMark("0.9.1", 7, time - 5_000) }
        assertEquals(DesktopUpdateHelper.Outcome.ROLLED_BACK, run(c, Swap(c)))
    }

    @Test fun anInstallThatFailsLeavesTheCurrentVersionRunning() {
        val c = Computer()
        val swap = Swap(c, installs = false)
        val state = DesktopUpdateState(File(tmp.root, "data"))
        assertEquals(DesktopUpdateHelper.Outcome.NOT_INSTALLED, run(c, swap, state))
        assertEquals(listOf("install", "restore"), swap.calls)
        assertEquals(listOf("0.9.0"), c.starts.map { it.first })
        assertEquals(setOf("0.9.1"), state.failed)
    }

    @Test fun whenNothingStartsAnyMoreItSaysSo() {
        val c = Computer().apply { behaviour["0.9.1"] = "crash" }
        val state = DesktopUpdateState(File(tmp.root, "data"))
        assertEquals(DesktopUpdateHelper.Outcome.BROKEN, run(c, Swap(c, restores = false), state))
        assertEquals(DesktopUpdateTexts.t("desktop_update_result_broken_restore", "0.9.0", "0.9.1"), state.result!!.text)

        val c2 = Computer().apply { behaviour["0.9.1"] = "crash"; behaviour["0.9.0"] = "crash" }
        assertEquals(DesktopUpdateHelper.Outcome.BROKEN, run(c2, Swap(c2)))
    }

    @Test fun aTrackhopThatWillNotQuitIsLeftAsItIs() {
        val c = Computer().apply { alive += 42; killable = false }
        val swap = Swap(c)
        val state = DesktopUpdateState(File(tmp.root, "data"))
        assertEquals(DesktopUpdateHelper.Outcome.NOT_STARTED, run(c, swap, state))
        assertTrue(swap.calls.isEmpty())
        assertTrue(c.starts.isEmpty())
        // Not the version's fault: it may be tried again.
        assertTrue(state.failed.isEmpty())
        // One that ends once stopped: the update goes on.
        val c2 = Computer().apply { alive += 42 }
        assertEquals(DesktopUpdateHelper.Outcome.INSTALLED, run(c2, Swap(c2)))
    }

    @Test fun thePlanAndTheStateAreKeptOnDisk() {
        val p = plan().copy(pid = 1234, pkg = File(tmp.root, "x.msi"), elevate = "pkexec", args = emptyList())
        val f = File(tmp.root, "work/plan.properties")
        p.save(f)
        assertEquals(p, UpdatePlan.load(f))
        assertEquals(plan(), plan().also { it.save(f) }.let { UpdatePlan.load(f) })
        assertNull(UpdatePlan.load(File(tmp.root, "missing")))

        val state = DesktopUpdateState(File(tmp.root, "data"))
        assertFalse(state.auto)
        state.setAuto(true)
        assertTrue(DesktopUpdateState(File(tmp.root, "data")).auto)
        state.setResult(DesktopUpdateState.Result(DesktopUpdateHelper.Outcome.ROLLED_BACK.name, "0.9.0", "0.9.1", 1, "x"))
        state.setResult(DesktopUpdateState.Result(DesktopUpdateHelper.Outcome.NOT_STARTED.name, "0.9.0", "0.9.2", 2, "y"))
        assertEquals(setOf("0.9.1"), state.failed)
        state.forgive("0.9.1")
        assertTrue(state.failed.isEmpty())
        state.markStarted(StartedMark("0.9.1", 77, 123))
        assertEquals(StartedMark("0.9.1", 77, 123), state.started())
    }

    @Test fun theHelpersLogIsReadALineAtATime() {
        val f = File(tmp.root, "helper.log")
        val log = HelperLog(f)
        log.add("one")
        log.add("two")
        val (first, end) = log.read(0)
        assertEquals(2, first.size)
        assertTrue(first[0].endsWith(" one"))
        f.appendText("half a li")
        assertEquals(emptyList<String>(), log.read(end).first)
        f.appendText("ne\n")
        assertTrue(log.read(end).first.single().endsWith("half a line"))
    }

    // ---------------------------------------------------------------- the folder swap, on real files

    private fun app(dir: File, version: String): File {
        File(dir, "lib/app").mkdirs()
        File(dir, "lib/app/songport-server-$version.jar").writeText(version)
        File(dir, "bin").mkdirs()
        File(dir, "bin/Trackhop").writeText("launcher $version")
        return dir
    }

    @Test fun theFolderIsSwappedAndTheOldOneKeptUntilTheNewOneStarted() {
        val root = app(File(tmp.root, "apps/Trackhop"), "0.9.0")
        val staged = app(File(tmp.root, "apps/.trackhop-update-0.9.1/Trackhop"), "0.9.1")
        val backup = File(tmp.root, "apps/.trackhop-previous-0.9.0")
        val swap = FolderSwap(root, staged, backup, {}, retryMs = 0)
        assertTrue(swap.install())
        assertTrue(File(root, "lib/app/songport-server-0.9.1.jar").isFile)
        assertTrue(File(backup, "lib/app/songport-server-0.9.0.jar").isFile)
        assertFalse(staged.exists())
        // Going back: the old one where it was, the new one gone.
        assertTrue(swap.restore())
        assertTrue(File(root, "lib/app/songport-server-0.9.0.jar").isFile)
        assertFalse(File(root, "lib/app/songport-server-0.9.1.jar").exists())
        assertFalse(backup.exists())
        assertEquals(listOf("Trackhop", ".trackhop-update-0.9.1"), File(tmp.root, "apps").list()!!.sorted().reversed())

        // Once more, to the end: the old one and the emptied folder go.
        app(staged, "0.9.1")
        assertTrue(swap.install())
        swap.finish()
        assertEquals(listOf("Trackhop"), File(tmp.root, "apps").list()!!.toList())
        assertTrue(File(root, "lib/app/songport-server-0.9.1.jar").isFile)
    }

    @Test fun aSwapWithoutItsNewFolderChangesNothing() {
        val root = app(File(tmp.root, "apps/Trackhop"), "0.9.0")
        val swap = FolderSwap(root, File(tmp.root, "apps/.trackhop-update-0.9.1/Trackhop"), File(tmp.root, "apps/.trackhop-previous-0.9.0"), {}, retryMs = 0)
        assertFalse(swap.install())
        assertTrue(swap.restore())
        assertTrue(File(root, "lib/app/songport-server-0.9.0.jar").isFile)
    }

    // ---------------------------------------------------------------- the .msi and the .deb

    private val keys = DesktopUpdateSigningTest.keyPair()

    /** A package and its signed SHA256SUMS in [dir]. */
    private fun release(dir: File, name: String, content: String, signer: java.security.KeyPair = keys): Pair<File, File> {
        dir.mkdirs()
        val pkg = File(dir, name).apply { writeText(content) }
        val sums = File(dir, DesktopUpdateSigning.SUMS).apply { writeText("${sha256Hex(content.toByteArray())}  $name\n") }
        File(dir, DesktopUpdateSigning.SIGNATURE).writeBytes(DesktopUpdateSigningTest.sign(sums.readBytes(), signer))
        return pkg to sums
    }

    private fun packagePlan(kind: InstallKind = InstallKind.WINDOWS_MSI, signer: java.security.KeyPair = keys, previous: Boolean = true): UpdatePlan {
        val (pkg, sums) = release(File(tmp.root, "work/0.9.1"), "Trackhop-Desktop-v0.9.1-windows.msi", "new", signer)
        val back = if (previous) release(File(tmp.root, "work/0.9.0"), "Trackhop-Desktop-v0.9.0-windows.msi", "old") else null
        return UpdatePlan(kind, DesktopOs.WINDOWS, "0.9.0", "0.9.1", 42, File(tmp.root, "Trackhop"), pkg = pkg, previousPkg = back?.first, sums = sums, previousSums = back?.second, dataDir = File(tmp.root, "data"), work = File(tmp.root, "work"))
    }

    @Test fun thePackageIsCheckedAgainJustBeforeItIsInstalled() {
        val ran = mutableListOf<List<String>>()
        val plan = packagePlan()
        val install = PackageInstall(plan, {}, Msi(), run = { ran += it; 0 }, keys = { listOf(keys.public) }, pause = {})
        assertTrue(install.install())
        assertEquals("msiexec", ran.single()[0])
        assertEquals(listOf("/i", plan.pkg!!.path, "/qn", "/norestart"), ran.single().subList(1, 5))
        install.finish()
        // Kept as the way back for the next update, with its signed list.
        assertEquals(setOf("Trackhop-Desktop-v0.9.1-windows.msi", "SHA256SUMS", "SHA256SUMS.sig"), File(tmp.root, "work/installed").list()!!.toSet())

        // Changed on disk after it was downloaded: msiexec never sees it, and nothing needs putting back.
        val ran2 = mutableListOf<List<String>>()
        val tampered = packagePlan().also { it.pkg!!.writeText("new, changed") }
        val second = PackageInstall(tampered, {}, Msi(), run = { ran2 += it; 0 }, keys = { listOf(keys.public) }, pause = {})
        assertFalse(second.install())
        assertTrue(second.restore())
        assertTrue(ran2.isEmpty())
        // Signed by another key: the same.
        assertFalse(PackageInstall(packagePlan(signer = DesktopUpdateSigningTest.keyPair()), {}, Msi(), run = { ran2 += it; 0 }, keys = { listOf(keys.public) }, pause = {}).install())
        assertTrue(ran2.isEmpty())
    }

    @Test fun goingBackInstallsThePreviousPackageOnlyWhenSomethingChanged() {
        val plan = packagePlan()
        val ran = mutableListOf<List<String>>()
        // 1603 after the old version was removed: the previous package goes back in.
        val failed = PackageInstall(plan, {}, Msi(), run = { ran += it; if (it.contains(plan.pkg!!.path)) 1603 else 0 }, keys = { listOf(keys.public) }, pause = {})
        assertFalse(failed.install())
        assertTrue(failed.restore())
        assertEquals(listOf(plan.pkg!!.path, plan.previousPkg!!.path), ran.map { it[2] })

        // The password dialog dismissed (pkexec: 126): nothing was changed, no second dialog.
        val asked = mutableListOf<List<String>>()
        val dismissed = PackageInstall(plan.copy(kind = InstallKind.LINUX_DEB, elevate = "pkexec"), {}, Deb("pkexec"), run = { asked += it; 126 }, keys = { listOf(keys.public) }, pause = {})
        assertFalse(dismissed.install())
        assertTrue(dismissed.restore())
        assertEquals(1, asked.size)

        // Windows Installer busy (1618): tried again, then installed.
        var tries = 0
        val waits = mutableListOf<Long>()
        val busy = PackageInstall(plan, {}, Msi(), run = { if (++tries < 3) 1618 else 0 }, keys = { listOf(keys.public) }, pause = { waits += it })
        assertTrue(busy.install())
        assertEquals(listOf(20_000L, 20_000L), waits)

        // No previous package (a release from before signed updates): going back cannot be done.
        val noWayBack = PackageInstall(packagePlan(previous = false), {}, Msi(), run = { if (it.contains("/i")) 1603 else 0 }, keys = { listOf(keys.public) }, pause = {})
        assertFalse(noWayBack.install())
        assertFalse(noWayBack.restore())
    }

    @Test fun theDebGoesInThroughAptAsRoot() {
        val pkg = File("/tmp/x/Trackhop-Desktop-v0.9.1-linux.deb")
        val apt = listOf("/usr/bin/apt-get", "install", "-y", "--allow-downgrades", "-o", "DPkg::Lock::Timeout=120", pkg.absolutePath)
        assertEquals(listOf("pkexec") + apt, Deb("pkexec").command(pkg, File("log")))
        assertEquals(listOf("sudo", "-n") + apt, Deb("sudo").command(pkg, File("log")))
        assertEquals(apt, Deb("").command(pkg, File("log")))
        assertTrue(Deb("sudo").untouched(1))
        assertFalse(Deb("").untouched(100))
        assertTrue(Msi().succeeded(3010))
        assertTrue(Msi().untouched(1602))
        assertFalse(Msi().untouched(1603))
    }
}
