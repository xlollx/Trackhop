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
        /** Taken by another Trackhop; and whether the helper has it. */
        var dataTaken = false
        var dataHeld = false
        override fun lockData(): Boolean { if (!dataTaken) dataHeld = true; return !dataTaken }
        override fun unlockData() { dataHeld = false }
        /** What each start does to the data. */
        val writes = mutableMapOf<String, () -> Unit>()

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
            // The data folder is free for the Trackhop that starts.
            assertFalse(dataHeld)
            starts += installed to args
            writes[installed]?.invoke()
            when (behaviour[installed]) {
                "up" -> { alive += pid; mark = StartedMark(installed, pid, time) }
                "up-then-quit" -> { mark = StartedMark(installed, pid, time, quit = true) }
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
        override fun restore(force: Boolean): Boolean { calls += if (force) "restore again" else "restore"; if (restores) computer.installed = "0.9.0"; return restores }
        override fun close() { closed = true }
        var closed = false
        override fun finish() { calls += "finish" }
    }

    private fun plan(dir: File = tmp.root) = UpdatePlan(
        InstallKind.LINUX_TARGZ, DesktopOs.LINUX, "0.9.0", "0.9.1", 42, File(dir, "apps/Trackhop"),
        staged = File(dir, "apps/.trackhop-update-0.9.1/Trackhop"), backup = File(dir, "apps/.trackhop-previous-0.9.0"),
        stagedPrint = "x", dataDir = File(dir, "data"), work = File(dir, "work"), args = listOf("--background"),
    )

    private fun run(computer: Computer, swap: Installer, state: DesktopUpdateState = DesktopUpdateState(File(tmp.root, "data")), log: MutableList<String> = mutableListOf()) =
        DesktopUpdateHelper(plan(), computer, swap, state, copy(), { log += it }, healthMs = 60_000, exitMs = 30_000).run()

    private fun copy() = DataCopy(File(tmp.root, "data")) {}

    /** Some data: a store, a playlist, and the files that are not data. */
    private fun data(): File = File(tmp.root, "data").apply {
        File(this, "csv").mkdirs()
        File(this, "store.json").writeText("mine")
        File(this, "csv/list.csv").writeText("a,b")
        File(this, "songport.log").writeText("log")
        File(this, "trackhop.lock").writeText("")
    }

    @Test fun theNewVersionStartsAndStays() {
        val c = Computer().apply { alive += 42 }
        // The old Trackhop ends a moment after the helper starts.
        val swap = Swap(c)
        val state = DesktopUpdateState(File(tmp.root, "data"))
        val log = mutableListOf<String>()
        val outcome = DesktopUpdateHelper(plan(), object : HelperSystem by c {
            var waited = 0
            override fun alive(pid: Long) = if (pid == 42L) (waited++ < 3) else c.alive(pid)
        }, swap, state, copy(), { log += it }, healthMs = 60_000, exitMs = 30_000).run()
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

    @Test fun aVersionThatNeverAnsweredGivesTheDataBackAsItWas() {
        val data = data()
        val c = Computer().apply {
            behaviour["0.9.1"] = "crash"
            writes["0.9.1"] = { File(data, "store.json").writeText("theirs"); File(data, "csv/list.csv").delete(); File(data, "new.json").writeText("new"); File(data, "songport.log").appendText(", more") }
            writes["0.9.0"] = { assertEquals("mine", File(data, "store.json").readText()) }
        }
        val swap = Swap(c)
        assertEquals(DesktopUpdateHelper.Outcome.ROLLED_BACK, run(c, swap))
        assertEquals("mine", File(data, "store.json").readText())
        assertEquals("a,b", File(data, "csv/list.csv").readText())
        assertFalse(File(data, "new.json").exists())
        // The log goes on; what the version had written is put aside; the copy is gone.
        assertEquals("log, more", File(data, "songport.log").readText())
        assertEquals("theirs", File(data, "desktop-update/after/store.json").readText())
        assertEquals("new", File(data, "desktop-update/after/new.json").readText())
        assertFalse(File(data, "desktop-update/before").exists())
        assertTrue(swap.closed)
    }

    @Test fun aVersionThatAnsweredThenFellKeepsItsDataUnlessTheOldOneCannotUseIt() {
        val data = data()
        // It may have synced and renewed a sign-in: that stays.
        val c = Computer().apply { behaviour["0.9.1"] = "up-then-crash"; writes["0.9.1"] = { File(data, "store.json").writeText("synced") } }
        assertEquals(DesktopUpdateHelper.Outcome.ROLLED_BACK, run(c, Swap(c)))
        assertEquals("synced", File(data, "store.json").readText())
        // The old version does not start on it: then the data goes back too.
        File(data, "store.json").writeText("mine")
        val c2 = Computer().apply {
            behaviour["0.9.1"] = "up-then-crash"
            writes["0.9.1"] = { File(data, "store.json").writeText("unreadable") }
            writes["0.9.0"] = { behaviour["0.9.0"] = if (File(data, "store.json").readText() == "mine") "up" else "crash" }
        }
        assertEquals(DesktopUpdateHelper.Outcome.ROLLED_BACK, run(c2, Swap(c2)))
        assertEquals("mine", File(data, "store.json").readText())
    }

    @Test fun aCopyThatCannotBePutBackIsKept() {
        val data = data()
        // The new version left a folder, with something in it, where the store was.
        val c = Computer().apply {
            behaviour["0.9.1"] = "crash"
            writes["0.9.1"] = { File(data, "store.json").delete(); File(data, "store.json").mkdirs(); File(data, "store.json/x").writeText("x"); File(data, "store.json/y").mkdirs() }
        }
        assertEquals(DesktopUpdateHelper.Outcome.ROLLED_BACK, run(c, Swap(c)))
        assertEquals("mine", File(data, "desktop-update/before/store.json").readText())
    }

    @Test fun withoutACopyOfTheDataNothingIsInstalled() {
        val data = data()
        // "desktop-update" is a file: no copy can be made (as on a full disk).
        val state = DesktopUpdateState(File(tmp.root, "elsewhere"))
        File(data, "desktop-update").writeText("in the way")
        val c = Computer()
        val swap = Swap(c)
        assertEquals(DesktopUpdateHelper.Outcome.NOT_STARTED, run(c, swap, state))
        assertTrue(swap.calls.isEmpty())
        // This version runs again, and the new one may be tried later.
        assertEquals(listOf("0.9.0"), c.starts.map { it.first })
        assertEquals("desktop_update_result_no_copy", state.result!!.key)
        assertTrue(state.failed.isEmpty())
        assertEquals("mine", File(data, "store.json").readText())
    }

    @Test fun anotherTrackhopOnTheDataMeansNoUpdate() {
        val c = Computer().apply { dataTaken = true }
        val swap = Swap(c)
        assertEquals(DesktopUpdateHelper.Outcome.NOT_STARTED, run(c, swap))
        assertTrue(swap.calls.isEmpty())
        assertTrue(c.starts.isEmpty())
    }

    @Test fun aTrackhopThePersonClosesInItsFirstSecondsDidStart() {
        val c = Computer().apply { behaviour["0.9.1"] = "up-then-quit" }
        val swap = Swap(c)
        assertEquals(DesktopUpdateHelper.Outcome.INSTALLED, run(c, swap))
        assertEquals(listOf("install", "finish"), swap.calls)
    }

    @Test fun oneClosedAndOpenedAgainInItsFirstSecondsDidStartToo() {
        val c = Computer()
        val state = DesktopUpdateState(File(tmp.root, "data"))
        val again = object : HelperSystem by c {
            override fun started() = c.started()?.let { if (c.alive(it.pid)) it else it.copy(pid = 999, at = it.at + 5_000) }
            override fun alive(pid: Long) = pid == 999L || c.alive(pid)
        }
        c.behaviour["0.9.1"] = "up-then-crash"
        val swap = Swap(c)
        assertEquals(DesktopUpdateHelper.Outcome.INSTALLED, DesktopUpdateHelper(plan(), again, swap, state, copy(), {}).run())
        assertEquals(listOf("install", "finish"), swap.calls)
    }

    @Test fun anotherTrackhopIsStartedWithoutThisOnesLauncherMarks() {
        org.junit.Assume.assumeTrue("the marks are the Linux launcher's", File.separatorChar == '/')
        val mine = File(tmp.root, "Trackhop/lib/app").apply { mkdirs(); File(this, "Trackhop.cfg").writeText("x") }
        val env = mutableMapOf("_JPACKAGE_LAUNCHER" to "0", "LD_LIBRARY_PATH" to ":/usr/local/lib:${mine.path}", "HOME" to "/home/me")
        UpdateFiles.ownEnvironment(env)
        assertEquals(mapOf("LD_LIBRARY_PATH" to "/usr/local/lib", "HOME" to "/home/me"), env)
        val only = mutableMapOf("_JPACKAGE_LAUNCHER" to "0", "LD_LIBRARY_PATH" to ":${mine.path}")
        UpdateFiles.ownEnvironment(only)
        assertTrue(only.isEmpty())
        // The person's own setting, when no launcher touched it.
        val own = mutableMapOf("LD_LIBRARY_PATH" to ":/x")
        UpdateFiles.ownEnvironment(own)
        assertEquals(mapOf("LD_LIBRARY_PATH" to ":/x"), own)
    }

    @Test fun theVersionPutBackIsNeverStoppedForBeingSlow() {
        // A disk so full that no sign of life can be written: the person's Trackhop runs all the same.
        val c = Computer().apply { behaviour["0.9.1"] = "crash"; behaviour["0.9.0"] = "silent" }
        assertEquals(DesktopUpdateHelper.Outcome.ROLLED_BACK, run(c, Swap(c)))
        assertTrue(c.alive(101))
    }

    @Test fun nothingBeginsUntilTrackhopSaysItCloses() {
        // It waits for a sync, for minutes; then it closes.
        val c = Computer().apply { alive += 42 }
        val waiting = object : HelperSystem by c {
            override fun closing() = c.time > 1_000_000L + 20 * 60_000L
            override fun alive(pid: Long) = if (pid == 42L) !closing() else c.alive(pid)
        }
        val state = DesktopUpdateState(File(tmp.root, "data"))
        assertEquals(DesktopUpdateHelper.Outcome.INSTALLED, DesktopUpdateHelper(plan(), waiting, Swap(c), state, copy(), {}).run())
        // It ends without having said so (the person quit it meanwhile): left alone.
        val c2 = Computer()
        val swap = Swap(c2)
        assertEquals(DesktopUpdateHelper.Outcome.NOT_STARTED, DesktopUpdateHelper(plan(), object : HelperSystem by c2 { override fun closing() = false }, swap, state, copy(), {}).run())
        assertTrue(swap.calls.isEmpty())
        assertTrue(c2.starts.isEmpty())
    }

    @Test fun theHelperFollowsOnlyAPlanOfItsOwnVersionForANewerOne() {
        val work = File(tmp.root, "work")
        val file = File(work, "plan.properties")
        fun code(p: UpdatePlan, at: File = file, version: String = "0.9.0"): Int { p.save(at); return DesktopUpdateHelper.main(at.path, version) }
        // The unpacked version is not there: it says why, and Trackhop never closes.
        assertEquals(3, code(plan()))
        assertEquals("desktop_update_why_changed", File(work, "helper.why").readText())
        assertFalse(File(work, "helper.pid").exists())
        // An older version, the same one, a strange one, a plan of another version or from elsewhere: not even looked at.
        listOf("0.8.0", "0.9.0", "0.9.1/../../x", "1.0").forEach { assertEquals(it, 2, code(plan().copy(to = it))) }
        assertEquals(2, code(plan(), version = "0.9.1"))
        assertEquals(2, code(plan(), at = File(tmp.root, "plan.properties")))
        // Another helper at work.
        val lock = UpdateFiles.lock(File(work, "helper.lock"))!!
        assertTrue(DesktopUpdater.helperRuns(work))
        assertEquals(2, code(plan()))
        lock.release()
        assertFalse(DesktopUpdater.helperRuns(work))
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
        state.markQuit(78)
        assertFalse(state.started()!!.quit)
        state.markQuit(77)
        assertTrue(state.started()!!.quit)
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
        val swap = FolderSwap(root, staged, UpdateFiles.fingerprint(staged), backup, {}, retryMs = 0)
        assertNull(swap.prepare())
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
        val swap = FolderSwap(root, File(tmp.root, "apps/.trackhop-update-0.9.1/Trackhop"), "x", File(tmp.root, "apps/.trackhop-previous-0.9.0"), {}, retryMs = 0)
        assertFalse(swap.install())
        assertTrue(swap.restore())
        assertTrue(File(root, "lib/app/songport-server-0.9.0.jar").isFile)
    }

    @Test fun aFolderChangedSinceItsCheckIsNotSwappedIn() {
        val root = app(File(tmp.root, "apps/Trackhop"), "0.9.0")
        val staged = app(File(tmp.root, "apps/.trackhop-update-0.9.1/Trackhop"), "0.9.1")
        val print = UpdateFiles.fingerprint(staged)
        val swap = FolderSwap(root, staged, print, File(tmp.root, "apps/.trackhop-previous-0.9.0"), {}, retryMs = 0)
        val jar = File(staged, "lib/app/songport-server-0.9.1.jar")
        // One byte, a file more, a file less.
        val changes = listOf<Pair<() -> Unit, () -> Unit>>(
            { jar.writeText("0.9.2") } to { jar.writeText("0.9.1") },
            { File(staged, "lib/app/evil.jar").writeText("x") } to { File(staged, "lib/app/evil.jar").delete() },
            { File(staged, "bin/Trackhop").delete(); Unit } to { File(staged, "bin/Trackhop").writeText("launcher 0.9.1") },
        )
        changes.forEach { (change, undo) ->
            change()
            assertEquals("desktop_update_why_changed", swap.prepare())
            assertFalse(swap.install())
            assertTrue(File(root, "lib/app/songport-server-0.9.0.jar").isFile)
            undo()
            assertNull(swap.prepare())
        }
        assertTrue(swap.install())
    }

    @Test fun aSwapThatFailsHalfWayPutsTheCurrentVersionBackAtOnce() {
        val root = app(File(tmp.root, "apps/Trackhop"), "0.9.0")
        val staged = app(File(tmp.root, "apps/.trackhop-update-0.9.1/Trackhop"), "0.9.1")
        val backup = File(tmp.root, "apps/.trackhop-previous-0.9.0")
        // Windows holds the new folder (an antivirus): the second rename fails.
        var held = true
        val move = { a: File, b: File -> if (held && a == staged) throw java.io.IOException("in use"); java.nio.file.Files.move(a.toPath(), b.toPath()); Unit }
        val swap = FolderSwap(root, staged, UpdateFiles.fingerprint(staged), backup, {}, retryMs = 0, move = move)
        assertFalse(swap.install())
        assertTrue(File(root, "lib/app/songport-server-0.9.0.jar").isFile)
        assertFalse(backup.exists())
        assertTrue(swap.restore())
        held = false
        assertTrue(swap.install())
        assertTrue(File(root, "lib/app/songport-server-0.9.1.jar").isFile)
        // Going back when the old folder cannot be renamed either: it is copied.
        held = true
        val stuck = FolderSwap(root, staged, "x", backup, {}, retryMs = 0, move = { a, b -> if (a == backup) throw java.io.IOException("in use"); java.nio.file.Files.move(a.toPath(), b.toPath()) })
        assertTrue(stuck.restore())
        assertTrue(File(root, "lib/app/songport-server-0.9.0.jar").isFile)
        assertFalse(File(root, "lib/app/songport-server-0.9.1.jar").exists())
    }

    @Test fun theUpdateFolderIsThisUsersAlone() {
        org.junit.Assume.assumeTrue(File.separatorChar == '/')
        fun mode(f: File) = java.nio.file.attribute.PosixFilePermissions.toString(java.nio.file.Files.getPosixFilePermissions(f.toPath()))
        val dir = UpdateFiles.privateDir(File(tmp.root, "cache/updates"))
        assertEquals("rwx------", mode(dir))
        // One left open is closed again.
        java.nio.file.Files.setPosixFilePermissions(dir.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rwxrwxrwx"))
        assertEquals("rwx------", mode(UpdateFiles.privateDir(dir)))
        fun refused(f: File) = org.junit.Assert.assertThrows(java.io.IOException::class.java) { UpdateFiles.privateDir(f) }
        // Under a folder everyone may write to, someone could put another in its place.
        val open = File(tmp.root, "open").apply { mkdirs() }
        java.nio.file.Files.setPosixFilePermissions(open.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rwxrwxrwx"))
        refused(File(open, "updates"))
        val link = File(tmp.root, "link")
        java.nio.file.Files.createSymbolicLink(link.toPath(), dir.toPath())
        refused(link)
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

    /** The .msi's folder with [version] in it, or without any (null). */
    private fun installedApp(version: String?) {
        val root = File(tmp.root, "Trackhop").apply { deleteRecursively() }
        if (version == null) return
        File(root, "app").mkdirs()
        File(root, "Trackhop.exe").writeText("x")
        File(root, "app/songport-server-$version.jar").writeText("x")
    }

    private fun msi(plan: UpdatePlan, pause: (Long) -> Unit = {}, run: (List<String>) -> Int) = MsiInstall(plan, {}, { listOf(keys.public) }, run, pause) { "msiexec" }

    private fun packagePlan(kind: InstallKind = InstallKind.WINDOWS_MSI, signer: java.security.KeyPair = keys, previous: Boolean = true): UpdatePlan {
        val (pkg, sums) = release(File(tmp.root, "work/0.9.1"), "Trackhop-Desktop-v0.9.1-windows.msi", "new", signer)
        val back = if (previous) release(File(tmp.root, "work/0.9.0"), "Trackhop-Desktop-v0.9.0-windows.msi", "old") else null
        installedApp("0.9.0")
        return UpdatePlan(kind, DesktopOs.WINDOWS, "0.9.0", "0.9.1", 42, File(tmp.root, "Trackhop"), pkg = pkg, previousPkg = back?.first, sums = sums, previousSums = back?.second, dataDir = File(tmp.root, "data"), work = File(tmp.root, "work"))
    }

    @Test fun thePackageIsCheckedAgainJustBeforeItIsInstalled() {
        val ran = mutableListOf<List<String>>()
        val plan = packagePlan()
        val install = msi(plan) { ran += it; 0 }
        assertNull(install.prepare())
        assertTrue(install.install())
        assertEquals(listOf("msiexec", "/i", plan.pkg!!.path, "/qn", "/norestart"), ran.single().subList(0, 5))
        install.finish()
        // Kept as the way back for the next update, with its signed list.
        assertEquals(setOf("Trackhop-Desktop-v0.9.1-windows.msi", "SHA256SUMS", "SHA256SUMS.sig"), File(tmp.root, "work/installed").list()!!.toSet())

        val never = mutableListOf<List<String>>()
        fun refused(p: UpdatePlan) {
            val m = msi(p) { never += it; 0 }
            assertEquals("desktop_update_why_helper", m.prepare())
            assertFalse(m.install())
            assertTrue(m.restore())
            assertTrue(never.isEmpty())
        }
        // Changed on disk after it was downloaded; signed by another key; the signed package of another version.
        refused(packagePlan().also { it.pkg!!.writeText("new, changed") })
        refused(packagePlan(signer = DesktopUpdateSigningTest.keyPair()))
        refused(packagePlan().copy(to = "0.9.2"))
    }

    @Test fun goingBackInstallsThePreviousPackageOnlyWhenSomethingChanged() {
        val plan = packagePlan()
        val ran = mutableListOf<List<String>>()
        // 1603 after the old version was removed: the previous package goes back in.
        val failed = msi(plan) { ran += it; if (it.contains(plan.pkg!!.path)) { installedApp(null); 1603 } else 0 }
        assertFalse(failed.install())
        assertTrue(failed.restore())
        assertEquals(listOf(plan.pkg!!.path, plan.previousPkg!!.path), ran.map { it[2] })

        // 1603 and Windows Installer undid it: nothing to put back, unless this version then does not start.
        installedApp("0.9.0")
        ran.clear()
        val undone = msi(plan) { ran += it; if (it.contains(plan.pkg!!.path)) 1603 else 0 }
        assertFalse(undone.install())
        assertTrue(undone.restore())
        assertEquals(1, ran.size)
        assertTrue(undone.restore(force = true))
        assertEquals(plan.previousPkg!!.path, ran.last()[2])

        // Windows Installer busy (1618): tried again, then installed.
        var tries = 0
        val waits = mutableListOf<Long>()
        assertTrue(msi(plan, { waits += it }) { if (++tries < 3) 1618 else 0 }.install())
        assertEquals(listOf(20_000L, 20_000L), waits)

        // No previous package (a release from before signed updates): going back cannot be done.
        val noWayBack = msi(packagePlan(previous = false)) { installedApp(null); 1603 }
        assertFalse(noWayBack.install())
        assertFalse(noWayBack.restore())
    }

    /** root's script, made up: it answers each word as told, and says how it ended. */
    private class Root(val first: String?, val answers: Map<String, String?> = emptyMap(), val exit: Int? = null) : Conversation {
        val sent = mutableListOf<String>()
        var closed = false
        private val lines = ArrayDeque(listOfNotNull(first))
        override fun send(line: String) { sent += line; lines += "apt: Setting up trackhop"; answers[line]?.let { lines += it } }
        override fun read(ms: Long): String? = lines.removeFirstOrNull()
        override fun exit() = exit
        override fun close() { closed = true }
    }

    private fun debPlan(): UpdatePlan {
        val (pkg, sums) = release(File(tmp.root, "work/0.9.1"), "Trackhop-Desktop-v0.9.1-linux.deb", "new")
        val (back, backSums) = release(File(tmp.root, "work/0.9.0"), "Trackhop-Desktop-v0.9.0-linux.deb", "old")
        return UpdatePlan(InstallKind.LINUX_DEB, DesktopOs.LINUX, "0.9.0", "0.9.1", 42, File(tmp.root, "opt"), pkg = pkg, previousPkg = back, sums = sums, previousSums = backSums, elevate = "sudo", dataDir = File(tmp.root, "data"), work = File(tmp.root, "work"))
    }

    @Test fun theDebAsksForThePasswordOnceBeforeTrackhopCloses() {
        org.junit.Assume.assumeTrue("sudo and the .deb are Linux's", File.separatorChar == '/')
        val plan = debPlan()
        val asked = mutableListOf<List<String>>()
        fun deb(root: Root) = DebInstall(plan, {}, { listOf(keys.public) }) { asked += it; root }
        // Installed, did not start, went back: one password for both.
        val root = Root("ready", mapOf("go" to "installed", "back" to "restored"))
        val good = deb(root)
        assertNull(good.prepare())
        assertTrue(good.install())
        assertTrue(good.restore())
        good.close()
        assertEquals(listOf("go", "back"), root.sent)
        assertTrue(root.closed)
        assertEquals(1, asked.size)
        // Both packages with the SHA-256 their signed lists give, as arguments: the script itself never changes.
        assertEquals(listOf(plan.pkg!!.path, sha256Hex("new".toByteArray()), plan.previousPkg!!.path, sha256Hex("old".toByteArray())), asked.single().takeLast(4))
        assertEquals(DebInstall.SCRIPT, asked.single().let { it[it.size - 6] })

        // The dialog dismissed: nothing changed, Trackhop still runs.
        assertEquals("desktop_update_why_password", deb(Root(null, exit = 126)).prepare())
        // Changed under root's eyes: refused before anything.
        assertEquals("desktop_update_why_helper", deb(Root("differs", exit = 90)).prepare())
        // apt failed.
        val failed = deb(Root("ready", mapOf("go" to "failed", "back" to "lost")))
        assertNull(failed.prepare())
        assertFalse(failed.install())
        assertFalse(failed.restore())
    }

    @Test fun rootsScriptTakesOnlyThePackagesThatWereChecked() {
        org.junit.Assume.assumeTrue(File("/usr/bin/sha256sum").canExecute() && File("/bin/sh").canExecute())
        val plan = debPlan()
        fun leftovers() = File("/var/tmp").list { _, n -> n.startsWith("trackhop-update.") }!!.toSet()
        val before = leftovers()
        // Run as this user, up to "ready": nothing is installed.
        fun talk(vararg args: String): Pair<String?, Int?> {
            val c = RealConversation(listOf("/bin/sh", "-c", DebInstall.SCRIPT, "trackhop-update") + args)
            val said = c.read(20_000)
            c.close()
            return said to c.exit()
        }
        val new = sha256Hex("new".toByteArray())
        val old = sha256Hex("old".toByteArray())
        assertEquals("ready" to 0, talk(plan.pkg!!.path, new, plan.previousPkg!!.path, old))
        assertEquals("ready" to 0, talk(plan.pkg!!.path, new, "", ""))
        assertEquals("differs" to 90, talk(plan.pkg!!.path, old, "", ""))
        assertEquals("differs" to 90, talk(plan.pkg!!.path, new, plan.previousPkg!!.path, new))
        assertEquals("differs" to 90, talk(File(tmp.root, "no such file; touch x").path, new, "", ""))
        assertEquals(before, leftovers())
        assertEquals(listOf("/bin/sh", "-c", DebInstall.SCRIPT, "trackhop-update", plan.pkg!!.absolutePath, new, "", ""), DebInstall.command("", plan.pkg!!, new, null, null))
    }
}
