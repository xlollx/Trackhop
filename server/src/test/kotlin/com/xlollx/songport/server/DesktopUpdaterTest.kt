package com.xlollx.songport.server

import com.sun.net.httpserver.HttpServer
import com.xlollx.songport.notify.NotifyHistory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyPair
import java.util.Properties

/**
 * Trackhop Desktop getting its update ready and handing over to the helper, against a made-up
 * GitHub and computer ([DesktopUpdater.Io]): what is downloaded and checked, what is refused, when an
 * automatic update goes ahead, and the pages' "Update now".
 */
class DesktopUpdaterTest {
    @get:Rule val tmp = TemporaryFolder()

    private val keys = DesktopUpdateSigningTest.keyPair()
    private lateinit var data: File
    private lateinit var work: File
    private lateinit var apps: File
    private lateinit var root: File
    private lateinit var io: Computer
    @Volatile private var quits = 0
    /** Whether GitHub still offers a version when asked right before the hand-over; null: no answer. */
    @Volatile private var offered: Boolean? = true
    private val asks = java.util.concurrent.CopyOnWriteArrayList<String>()

    private class Gone : Process() {
        override fun getOutputStream() = java.io.OutputStream.nullOutputStream()
        override fun getInputStream() = java.io.InputStream.nullInputStream()
        override fun getErrorStream() = java.io.InputStream.nullInputStream()
        override fun waitFor() = 0
        override fun exitValue() = 0
        override fun destroy() {}
        override fun isAlive() = false
    }

    /** GitHub (the files at each address) and the computer (unpacking, the helper), made up. */
    private inner class Computer : DesktopUpdater.Io {
        val files = mutableMapOf<String, ByteArray>()
        val asked = mutableListOf<String>()
        val cut = mutableSetOf<String>()
        val launched = mutableListOf<List<String>>()
        var helperAnswers = true
        var why: String? = null

        override fun download(url: String, to: File, max: Long, progress: (Long, Long) -> Unit) {
            asked += url
            if (url in cut) { to.parentFile?.mkdirs(); to.writeText("half"); throw java.io.IOException("unexpected end of stream") }
            val bytes = files[url] ?: throw java.io.IOException("HTTP 404")
            to.parentFile?.mkdirs()
            to.writeBytes(bytes)
            progress(bytes.size.toLong(), bytes.size.toLong())
        }

        override fun unpack(kind: InstallKind, pkg: File, into: File, work: File): File {
            val version = pkg.readText().substringAfter("trackhop ").trim()
            val dir = File(into, "Trackhop")
            File(dir, "lib/app").mkdirs()
            File(dir, "lib/app/songport-server-$version.jar").writeText(version)
            return dir
        }

        override fun helperCopy(root: File, os: DesktopOs, into: File): File =
            File(into, "Trackhop/bin/Trackhop").apply { parentFile.mkdirs(); writeText("copy") }

        override fun launch(launcher: File, args: List<String>): Process {
            launched += args
            // The helper's handshake: its pid in the update folder, or why it does not go ahead.
            if (why != null) File(work, "helper.why").writeText(why!!)
            else if (helperAnswers) File(work, "helper.pid").writeText("999999999")
            return Gone()
        }

        var free = Long.MAX_VALUE / 2
        override fun free(dir: File) = free
    }

    private fun download(version: String, name: String) = "https://github.com/xlollx/Trackhop/releases/download/server-v$version/$name"

    /** Release [version] on the made-up GitHub: its files, SHA256SUMS, and SHA256SUMS.sig by [signer] (none: unsigned). */
    private fun publish(version: String, vararg assets: String, signer: KeyPair? = keys) {
        val bodies = assets.associateWith { "trackhop $version".toByteArray() }
        bodies.forEach { (name, bytes) -> io.files[download(version, name)] = bytes }
        val sums = bodies.entries.joinToString("") { "${sha256Hex(it.value)}  ${it.key}\n" }.toByteArray()
        io.files[download(version, "SHA256SUMS")] = sums
        if (signer != null) io.files[download(version, "SHA256SUMS.sig")] = DesktopUpdateSigningTest.sign(sums, signer)
    }

    private fun tar(v: String) = "Trackhop-Desktop-v$v-linux.tar.gz"
    private fun msi(v: String) = "Trackhop-Desktop-v$v-windows.msi"
    private fun deb(v: String) = "Trackhop-Desktop-v$v-linux.deb"

    private fun installed(kind: InstallKind = InstallKind.LINUX_TARGZ, os: DesktopOs = DesktopOs.LINUX) {
        DesktopUpdater.reset()
        io = Computer()
        DesktopUpdater.automaticOverride = true
        DesktopUpdater.stillOffered = { asks += it; offered }
        DesktopUpdater.io = io
        DesktopUpdateKeys.override = listOf(keys.public)
        DesktopUpdater.configure(DesktopInstall(os, DesktopArch.X64, kind, root = root), data, work, "0.9.0")
        DesktopUpdater.quit = { quits++ }
    }

    @Before fun setUp() {
        data = tmp.newFolder("data")
        work = File(tmp.root, "cache/updates")
        apps = tmp.newFolder("apps").toPath().toRealPath().toFile()
        root = File(apps, "Trackhop")
        File(root, "lib/app").mkdirs()
        File(root, "lib/app/songport-server-0.9.0.jar").writeText("0.9.0")
        Updates.reset()
        Updates.configure(data, "0.9.0", Html.Edition.DESKTOP, emptyMap())
        File(data, "updates.properties").writeText("latest=0.9.1\nurl=https\\://github.com/xlollx/Trackhop/releases/tag/server-v0.9.1\nchecked=1\n")
        PageActivity.reset()
        quits = 0
        offered = true
        asks.clear()
        installed()
    }

    @After fun tearDown() {
        DesktopUpdater.reset()
        Updates.reset()
        PageActivity.reset()
    }

    @Test fun aSignedReleaseIsCheckedDownloadedAndUnpackedBesideTheApp() {
        publish("0.9.1", tar("0.9.1"), deb("0.9.1"))
        assertNull(DesktopUpdater.refusal("0.9.1"))
        val plan = DesktopUpdater.prepare("0.9.1")
        assertEquals(File(apps, ".trackhop-update-0.9.1/Trackhop"), plan.staged)
        assertEquals(File(apps, ".trackhop-previous-0.9.0"), plan.backup)
        assertTrue(File(plan.staged, "lib/app/songport-server-0.9.1.jar").isFile)
        assertEquals(root, plan.root)
        assertEquals("0.9.0" to "0.9.1", plan.from to plan.to)
        // The signed list first; then only this computer's file.
        assertEquals(listOf(download("0.9.1", "SHA256SUMS"), download("0.9.1", "SHA256SUMS.sig"), download("0.9.1", tar("0.9.1"))), io.asked)
        assertEquals(plan, DesktopUpdater.readyPlan())
        // Asked again: the file already there is checked, not downloaded again.
        io.asked.clear()
        DesktopUpdater.prepare("0.9.1")
        assertFalse(io.asked.contains(download("0.9.1", tar("0.9.1"))))
    }

    @Test fun aChangedDownloadIsRefusedAndLeavesNothingBehind() {
        publish("0.9.1", tar("0.9.1"))
        io.files[download("0.9.1", tar("0.9.1"))] = "trackhop 0.9.1, with something added".toByteArray()
        val reason = refused { DesktopUpdater.prepare("0.9.1") }
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_hash", tar("0.9.1")), reason)
        assertFalse(File(apps, ".trackhop-update-0.9.1").exists())
        assertFalse(File(work, "0.9.1/${tar("0.9.1")}").exists())
        assertFalse(File(work, "0.9.1/${tar("0.9.1")}.part").exists())
        assertNull(DesktopUpdater.readyPlan())
    }

    @Test fun anUnsignedOrStrangelySignedReleaseIsNotEvenDownloaded() {
        publish("0.9.1", tar("0.9.1"), signer = null)
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_unsigned"), refused { DesktopUpdater.prepare("0.9.1") })
        publish("0.9.1", tar("0.9.1"), signer = DesktopUpdateSigningTest.keyPair())
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_bad_signature"), refused { DesktopUpdater.prepare("0.9.1") })
        io.files.remove(download("0.9.1", "SHA256SUMS"))
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_unsigned"), refused { DesktopUpdater.prepare("0.9.1") })
        assertFalse(io.asked.contains(download("0.9.1", tar("0.9.1"))))
        // Listed, but not this computer's file.
        publish("0.9.1", deb("0.9.1"))
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_not_listed", tar("0.9.1")), refused { DesktopUpdater.prepare("0.9.1") })
    }

    @Test fun withoutATrustedKeyNothingIsOfferedOrDownloaded() {
        DesktopUpdateKeys.override = emptyList()
        publish("0.9.1", tar("0.9.1"))
        assertFalse(DesktopUpdater.ready)
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_no_key"), DesktopUpdater.refusal("0.9.1"))
        refused { DesktopUpdater.prepare("0.9.1") }
        assertTrue(io.asked.isEmpty())
        // Where a package manager updates Trackhop, it says so.
        DesktopUpdater.configure(DesktopInstall(DesktopOs.LINUX, DesktopArch.X64, managedBy = DesktopInstalls.NIX), data, work, "0.9.0")
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_managed", DesktopInstalls.NIX), DesktopUpdater.refusal("0.9.1"))
    }

    @Test fun theMsiAlsoGetsThisVersionsPackageToGoBackTo() {
        installed(InstallKind.WINDOWS_MSI, DesktopOs.WINDOWS)
        publish("0.9.1", msi("0.9.1"))
        // 0.9.0's release came before signed updates: no way back. Update now goes ahead; an automatic update does not.
        publish("0.9.0", msi("0.9.0"), signer = null)
        assertNull(DesktopUpdater.prepare("0.9.1").previousPkg)
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_no_way_back", "0.9.0", "0.9.1"), refused { DesktopUpdater.prepare("0.9.1", needWayBack = true) })

        publish("0.9.0", msi("0.9.0"))
        val plan = DesktopUpdater.prepare("0.9.1", needWayBack = true)
        assertEquals(File(work, "0.9.1/${msi("0.9.1")}"), plan.pkg)
        assertEquals(File(work, "0.9.0/${msi("0.9.0")}"), plan.previousPkg)
        assertEquals(File(work, "0.9.0/SHA256SUMS"), plan.previousSums)
        assertNull(plan.staged)
        // The package the last update installed, kept by the helper, is used before any download.
        val kept = File(work, "installed").apply { mkdirs() }
        File(work, "0.9.0").listFiles()!!.forEach { it.copyTo(File(kept, it.name), overwrite = true) }
        File(work, "0.9.0").deleteRecursively()
        io.files.remove(download("0.9.0", msi("0.9.0")))
        assertEquals(File(kept, msi("0.9.0")), DesktopUpdater.prepare("0.9.1", needWayBack = true).previousPkg)
    }

    @Test fun whileTheKeyChangesTheSecondSignatureIsLookedAt() {
        // This version knows only the new key; the release is still signed by the old one first.
        publish("0.9.1", tar("0.9.1"), signer = DesktopUpdateSigningTest.keyPair())
        val sums = io.files.getValue(download("0.9.1", "SHA256SUMS"))
        io.files[download("0.9.1", "SHA256SUMS.sig2")] = DesktopUpdateSigningTest.sign(sums, keys)
        assertEquals("0.9.1", DesktopUpdater.prepare("0.9.1").to)
        // The second one is no way round the check.
        io.files[download("0.9.1", "SHA256SUMS.sig2")] = DesktopUpdateSigningTest.sign(sums, DesktopUpdateSigningTest.keyPair())
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_bad_signature"), refused { DesktopUpdater.prepare("0.9.1") })
    }

    @Test fun aReleaseTakenBackIsNotInstalledByItself() {
        publish("0.9.1", tar("0.9.1"))
        DesktopUpdater.state!!.setAuto(true)
        val later = System.currentTimeMillis() + DesktopUpdater.QUIET_MS + 1_000
        // Withdrawn after it was made ready: asked right before the hand-over, and left.
        DesktopUpdater.prepare("0.9.1")
        offered = false
        DesktopUpdater.tick(later)
        assertEquals(listOf("0.9.1"), asks.toList())
        assertEquals(0, quits)
        assertNull(DesktopUpdater.readyPlan())
        DesktopUpdater.prepare("0.9.1")
        assertFalse(DesktopUpdater.atStart(background = true))
        assertNull(DesktopUpdater.readyPlan())
        // GitHub does not answer: not now, and not asked every minute.
        DesktopUpdater.prepare("0.9.1")
        offered = null
        asks.clear()
        DesktopUpdater.tick(later)
        DesktopUpdater.tick(later + 60_000)
        assertEquals(1, asks.size)
        assertFalse(DesktopUpdater.atStart(background = true))
        assertEquals(0, quits)
        assertTrue(io.launched.isEmpty())
        // Update now: refused when it was taken back; without an answer the signature decides.
        offered = false
        val gone = DesktopUpdater.updateNow("0.9.1", background = false)!!
        waitFor("the update's task") { gone.done }
        assertTrue(gone.error.orEmpty(), gone.error.orEmpty().contains(DesktopUpdateTexts.t("desktop_update_gone")))
        assertEquals(0, quits)
        offered = null
        val now = DesktopUpdater.updateNow("0.9.1", background = false)!!
        waitFor("the update's task") { now.done }
        assertEquals(1, quits)
    }

    @Test fun anUpdateMadeReadyByAnotherTrackhopOfThisUserIsNotThisOnes() {
        publish("0.9.1", tar("0.9.1"))
        DesktopUpdater.prepare("0.9.1")
        assertNotNull(DesktopUpdater.readyPlan())
        val here = DesktopUpdater.install!!
        // Another data folder, then another app folder: the same update folder.
        DesktopUpdater.configure(here, tmp.newFolder("data2"), work, "0.9.0")
        assertNull(DesktopUpdater.readyPlan())
        DesktopUpdater.configure(here.copy(root = File(apps, "Other/Trackhop")), data, work, "0.9.0")
        assertNull(DesktopUpdater.readyPlan())
        DesktopUpdater.configure(here, data, work, "0.9.0")
        assertNotNull(DesktopUpdater.readyPlan())
    }

    @Test fun theHelperIsAlwaysAFreshCopy() {
        org.junit.Assume.assumeTrue("the launcher is a Unix one", File.separatorChar == '/')
        val launcher = File(root, "bin/Trackhop").apply { parentFile.mkdirs(); writeText("launcher") }
        val into = File(UpdateFiles.privateDir(work), "helper")
        val copy = DesktopUpdater.RealIo.helperCopy(root, DesktopOs.LINUX, into)
        assertEquals("launcher", copy.readText())
        // Changed since, under the same names: made again from the app.
        copy.writeText("changed")
        File(into, "Trackhop/lib/app/more.jar").writeText("x")
        assertEquals("launcher", DesktopUpdater.RealIo.helperCopy(root, DesktopOs.LINUX, into).readText())
        assertFalse(File(into, "Trackhop/lib/app/more.jar").exists())
        assertTrue(launcher.isFile)
    }

    @Test fun updateAutomaticallyIsNotOfferedYet() {
        DesktopUpdater.automaticOverride = null
        org.junit.Assume.assumeFalse(DesktopUpdateKeys.testBuild)
        publish("0.9.1", tar("0.9.1"))
        // Even with the choice in the file (from a test build, or put there by hand).
        DesktopUpdater.state!!.setAuto(true)
        DesktopUpdater.prepare("0.9.1")
        assertFalse(DesktopUpdater.atStart(background = true))
        DesktopUpdater.tick(System.currentTimeMillis() + DesktopUpdater.QUIET_MS + 1_000)
        assertEquals(0, quits)
        assertTrue(asks.isEmpty())
        assertNull(DesktopUpdater.refusal("0.9.1"))
    }

    @Test fun theHelperTakesOverAndOnlyThenTrackhopQuits() {
        publish("0.9.1", tar("0.9.1"))
        val plan = DesktopUpdater.prepare("0.9.1")
        DesktopUpdater.handOff(plan, background = true)
        assertEquals(1, quits)
        assertTrue(File(work, "closing").isFile)
        val handed = UpdatePlan.load(File(work, "plan.properties"))!!
        assertEquals(ProcessHandle.current().pid(), handed.pid)
        assertEquals(listOf("--background"), handed.args)
        assertEquals(listOf(listOf("--update-helper", File(work, "plan.properties").path)), io.launched)
        assertNull(DesktopUpdater.readyPlan())

        // A helper that never answers: Trackhop stays.
        val again = DesktopUpdater.prepare("0.9.1")
        io.helperAnswers = false
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_helper"), refused { DesktopUpdater.handOff(again, background = false) })
        assertEquals(1, quits)
        assertFalse(File(work, "closing").exists())
        assertFalse(File(work, "plan.properties").exists())

        // One that says why it does not go ahead: made ready anew the next time.
        val third = DesktopUpdater.prepare("0.9.1")
        assertNotNull(DesktopUpdater.readyPlan())
        io.why = "desktop_update_why_changed"
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_changed"), refused { DesktopUpdater.handOff(third, background = false) })
        assertNull(DesktopUpdater.readyPlan())
        assertEquals(1, quits)
    }

    @Test fun aSyncThatStartsMeanwhileIsNotCutShort() {
        publish("0.9.1", tar("0.9.1"))
        val plan = DesktopUpdater.prepare("0.9.1")
        com.xlollx.songport.sync.SyncState.start("e2e-job")
        try {
            // An automatic update leaves it for later.
            assertEquals(DesktopUpdateTexts.t("desktop_update_why_syncs"), refused { DesktopUpdater.handOff(plan, background = true) })
            assertEquals(0, quits)
            assertFalse(File(work, "closing").exists())
            // Update now waits for its end.
            val t = Thread { Thread.sleep(1_500); com.xlollx.songport.sync.SyncState.finish("e2e-job") }.apply { start() }
            DesktopUpdater.handOff(plan, background = true, waitMs = 60_000) { assertEquals(0, quits) }
            assertEquals(1, quits)
            t.join()
        } finally {
            com.xlollx.songport.sync.SyncState.finish("e2e-job")
        }
    }

    @Test fun onlyANewerPlainVersionIsEverTaken() {
        // An older release, though signed with the right key; the same one; numbers that are not numbers.
        listOf("0.8.0", "0.9.0", "0.9.1-rc1", "../0.9.1", "0.9.1/..", "1.0", "", "0.9.999999").forEach { v ->
            publish(v, tar(v))
            assertEquals(v, DesktopUpdateTexts.t("desktop_update_why_not_newer", v, "0.9.0"), refused { DesktopUpdater.prepare(v) })
        }
        assertTrue(io.asked.isEmpty())
        // An old release's signed list and files under a new number: the names in the list say which version it is.
        publish("0.8.0", tar("0.8.0"))
        listOf("SHA256SUMS", "SHA256SUMS.sig").forEach { io.files[download("0.9.1", it)] = io.files.getValue(download("0.8.0", it)) }
        io.files[download("0.9.1", tar("0.9.1"))] = io.files.getValue(download("0.8.0", tar("0.8.0")))
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_not_listed", tar("0.9.1")), refused { DesktopUpdater.prepare("0.9.1") })
        // The right name around an older version's files.
        val old = "trackhop 0.8.0".toByteArray()
        val sums = "${sha256Hex(old)}  ${tar("0.9.1")}\n".toByteArray()
        io.files[download("0.9.1", tar("0.9.1"))] = old
        io.files[download("0.9.1", "SHA256SUMS")] = sums
        io.files[download("0.9.1", "SHA256SUMS.sig")] = DesktopUpdateSigningTest.sign(sums, keys)
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_unpack", tar("0.9.1")), refused { DesktopUpdater.prepare("0.9.1") })
        assertFalse(File(apps, ".trackhop-update-0.9.1").exists())
    }

    @Test fun aFullDiskOrADroppedDownloadLeavesNothingBehind() {
        publish("0.9.1", tar("0.9.1"))
        io.free = 1_000_000
        val space = refused { DesktopUpdater.prepare("0.9.1") }
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_space", "X").substringBefore("X"), space.take(DesktopUpdateTexts.t("desktop_update_why_space", "X").substringBefore("X").length))
        assertFalse(File(apps, ".trackhop-update-0.9.1").exists())
        File(work, "0.9.1").deleteRecursively()
        installed()
        publish("0.9.1", tar("0.9.1"))
        io.cut += download("0.9.1", tar("0.9.1"))
        assertEquals(DesktopUpdateTexts.t("desktop_update_why_download", tar("0.9.1")), refused { DesktopUpdater.prepare("0.9.1") })
        assertEquals(setOf("SHA256SUMS", "SHA256SUMS.sig"), File(work, "0.9.1").list()!!.toSet())
        assertNull(DesktopUpdater.readyPlan())
    }

    @Test fun withoutAKeyNothingIsWrittenNorLookedAt() {
        DesktopUpdater.reset()
        DesktopUpdateKeys.override = emptyList()
        val before = data.walk().toSet()
        DesktopUpdater.setUp(data, "0.9.0", store = false, env = mapOf("SONGPORT_UPDATE_SOURCE" to "https://elsewhere.example"))
        assertFalse(DesktopUpdater.atStart(background = true))
        DesktopUpdater.watch("http://127.0.0.1:1")
        DesktopUpdater.leaving()
        DesktopUpdater.tick()
        assertNull(DesktopUpdater.install)
        assertEquals(DesktopUpdater.Source.GITHUB, DesktopUpdater.source)
        assertEquals(before, data.walk().toSet())
        assertFalse(work.exists())
    }

    @Test fun anUpdateCutShortByAPowerCutIsTidiedAtTheNextStart() {
        val health = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        health.createContext("/health") { ex -> ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("ok".toByteArray()) } }
        health.start()
        try {
            publish("0.9.1", tar("0.9.1"))
            val plan = DesktopUpdater.prepare("0.9.1")
            fun cutShort() {
                plan.copy(pid = 1).save(File(work, "plan.properties"))
                File(work, "helper.pid").writeText("1")
                File(work, "closing").writeText("")
                File(data, "desktop-update/before").mkdirs()
            }
            cutShort()
            DesktopUpdater.started("http://127.0.0.1:${health.address.port}")
            // Before the swap: this version is still the one that runs.
            assertEquals("desktop_update_result_interrupted", DesktopUpdater.state!!.result!!.key)
            assertTrue(DesktopUpdater.state!!.failed.isEmpty())
            assertFalse(File(work, "plan.properties").exists())
            assertFalse(File(data, "desktop-update/before").exists())
            // An automatic update waits a day before it closes Trackhop for that version again.
            DesktopUpdater.state!!.setAuto(true)
            assertFalse(DesktopUpdater.atStart(background = true))
            // After the swap: the new version runs, and that is the end of the update.
            cutShort()
            DesktopUpdater.configure(DesktopUpdater.install!!, data, work, "0.9.1")
            DesktopUpdater.started("http://127.0.0.1:${health.address.port}")
            assertEquals(DesktopUpdateHelper.Outcome.INSTALLED.name, DesktopUpdater.state!!.result!!.outcome)
        } finally {
            health.stop(0)
        }
    }

    private fun waitFor(what: String, check: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!check()) {
            if (System.currentTimeMillis() > until) fail("waited in vain: $what")
            Thread.sleep(50)
        }
    }

    @Test fun anAutomaticUpdateWaitsForADayOldReleaseAndAQuietMoment() {
        val now = System.currentTimeMillis()
        publish("0.9.1", tar("0.9.1"))
        // Off (the default): nothing.
        DesktopUpdater.publishedAt = { now - 3 * 86_400_000L }
        DesktopUpdater.tick(now)
        assertTrue(io.asked.isEmpty())
        DesktopUpdater.state!!.setAuto(true)

        // Released an hour ago: it waits.
        installed()
        publish("0.9.1", tar("0.9.1"))
        DesktopUpdater.publishedAt = { now - 3_600_000L }
        DesktopUpdater.tick(now)
        assertTrue(io.asked.isEmpty())

        // Two days old: made ready in the background...
        installed()
        publish("0.9.1", tar("0.9.1"))
        DesktopUpdater.publishedAt = { now - 2 * 86_400_000L }
        DesktopUpdater.tick(now)
        waitFor("the update made ready") { DesktopUpdater.readyPlan() != null }
        Thread.sleep(200)
        // ...and installed once the pages have been left alone for a while.
        PageActivity.seen()
        DesktopUpdater.tick(now)
        assertEquals(0, quits)
        DesktopUpdater.tick(System.currentTimeMillis() + DesktopUpdater.QUIET_MS + 1_000)
        assertEquals(1, quits)
        assertEquals(listOf("--background"), UpdatePlan.load(File(work, "plan.properties"))!!.args)
    }

    @Test fun aVersionThatFailedHereWaitsForUpdateNow() {
        val now = System.currentTimeMillis()
        publish("0.9.1", tar("0.9.1"))
        val state = DesktopUpdater.state!!
        state.setAuto(true)
        state.setResult(DesktopUpdateState.Result(DesktopUpdateHelper.Outcome.ROLLED_BACK.name, "0.9.0", "0.9.1", now, "desktop_update_result_rolled_back"))
        DesktopUpdater.publishedAt = { now - 3 * 86_400_000L }
        DesktopUpdater.tick(now + DesktopUpdater.QUIET_MS)
        assertTrue(io.asked.isEmpty())

        // Update now: tried again on purpose.
        val task = DesktopUpdater.updateNow("0.9.1", background = false)!!
        waitFor("the update's task") { task.done }
        assertNull(task.error)
        assertEquals(1, quits)
        assertTrue(state.failed.isEmpty())
        assertEquals(emptyList<String>(), UpdatePlan.load(File(work, "plan.properties"))!!.args)
    }

    @Test fun atTheNextStartAReadyUpdateGoesInFirst() {
        publish("0.9.1", tar("0.9.1"))
        DesktopUpdater.prepare("0.9.1")
        assertFalse(DesktopUpdater.atStart(background = true))
        DesktopUpdater.state!!.setAuto(true)
        assertTrue(DesktopUpdater.atStart(background = true))
        assertEquals(1, quits)
        assertEquals(listOf("--background"), UpdatePlan.load(File(work, "plan.properties"))!!.args)
        // Nothing ready: the start goes on.
        assertFalse(DesktopUpdater.atStart(background = false))
    }

    @Test fun theSignOfLifeIsWrittenOnceThePagesAnswer() {
        val health = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        health.createContext("/health") { ex -> ex.sendResponseHeaders(200, 2); ex.responseBody.use { it.write("ok".toByteArray()) } }
        health.start()
        try {
            val stale = Beside(UpdateFiles.privateDir(work)) {}.claim(File(apps, ".trackhop-previous-0.8.0")).apply { mkdirs() }
            val theirs = File(apps, ".trackhop-previous-mine").apply { mkdirs() }
            DesktopUpdater.started("http://127.0.0.1:${health.address.port}")
            val mark = DesktopUpdater.state!!.started()!!
            assertEquals("0.9.0", mark.version)
            assertEquals(ProcessHandle.current().pid(), mark.pid)
            // What an earlier update left beside the app goes.
            assertFalse(stale.exists())
            // Only what an update made: never by the name alone.
            assertTrue(theirs.isDirectory)
        } finally {
            health.stop(0)
        }
        val closed = Socket().use { s -> s.bind(InetSocketAddress("127.0.0.1", 0)); s.localPort }
        DesktopUpdateState(data).markStarted(StartedMark("old", 1, 1))
        DesktopUpdater.started("http://127.0.0.1:$closed")
        assertEquals("old", DesktopUpdater.state!!.started()!!.version)
    }

    @Test fun theHelpersLinesGoToTheLogAndAFailureToTheNotifications() {
        Log.reset()
        HelperLog(File(work, "helper.log")).apply { add("helper: 0.9.0 → 0.9.1"); add("helper: 0.9.1 did not start: going back to 0.9.0") }
        DesktopUpdater.state!!.setResult(DesktopUpdateState.Result(DesktopUpdateHelper.Outcome.ROLLED_BACK.name, "0.9.0", "0.9.1", 1, "desktop_update_result_rolled_back"))
        DesktopUpdater.importHelperLog()
        assertTrue(Log.recent().joinToString("\n"), Log.recent().any { it.contains("[update]") && it.contains("did not start") })
        assertFalse(File(work, "helper.log").exists())
        waitFor("the notification") { NotifyHistory.of(data).entries.value.any { it.title.contains("0.9.1") } }
    }

    @Test fun aStandInForGitHubIsHttpsOrThisComputer() {
        assertEquals("https://mirror.example/x/api/releases?per_page=30", DesktopUpdater.Source.of("https://mirror.example/x/")!!.list)
        assertEquals("http://127.0.0.1:8080/download/server-v1/a", DesktopUpdater.Source.of("http://127.0.0.1:8080")!!.file("server-v1", "a"))
        assertNull(DesktopUpdater.Source.of("http://mirror.example"))
        assertNull(DesktopUpdater.Source.of("http://127.0.0.1.evil.example"))
        assertNull(DesktopUpdater.Source.of(""))
        assertEquals(File("C:\\Users\\me\\AppData\\Local", "Trackhop-updates"), DesktopUpdater.workDir(mapOf("LOCALAPPDATA" to "C:\\Users\\me\\AppData\\Local"), DesktopOs.WINDOWS, "C:\\Users\\me"))
        assertEquals(File("/Users/me/Library/Caches/Trackhop/updates"), DesktopUpdater.workDir(emptyMap(), DesktopOs.MAC, "/Users/me"))
        assertEquals(File("/home/me/.cache/trackhop/updates"), DesktopUpdater.workDir(emptyMap(), DesktopOs.LINUX, "/home/me"))
        assertEquals(File("/x/trackhop/updates"), DesktopUpdater.workDir(mapOf("XDG_CACHE_HOME" to "/x"), DesktopOs.LINUX, "/home/me"))
    }

    @Test fun theZipAndTheTarGzUnpackOnlyInsideTheirFolder() {
        fun zip(vararg entries: String): File = File(tmp.root, "t${entries.size}${entries.first().length}.zip").apply {
            java.util.zip.ZipOutputStream(outputStream()).use { z -> entries.forEach { z.putNextEntry(java.util.zip.ZipEntry(it)); z.write(it.toByteArray()); z.closeEntry() } }
        }
        val out = tmp.newFolder("unzipped")
        val app = DesktopUpdater.RealIo.unzip(zip("Trackhop/app/songport-server-0.9.1.jar", "Trackhop/Trackhop.exe"), out)
        assertEquals(File(out, "Trackhop"), app)
        assertTrue(File(app, "app/songport-server-0.9.1.jar").isFile)
        unreadable { DesktopUpdater.RealIo.unzip(zip("Trackhop/../../evil.txt"), tmp.newFolder("u2")) }
        unreadable { DesktopUpdater.RealIo.unzip(zip("Other/x.txt"), tmp.newFolder("u3")) }
        assertFalse(File(tmp.root, "evil.txt").exists())

        // The .tar.gz goes through the system's tar (Linux, macOS).
        val src = tmp.newFolder("src")
        File(src, "Trackhop/lib/app").mkdirs()
        File(src, "Trackhop/lib/app/songport-server-0.9.1.jar").writeText("x")
        val tgz = File(tmp.root, "t.tar.gz")
        assertEquals(0, ProcessBuilder("tar", "-C", src.path, "-czf", tgz.path, "Trackhop").start().waitFor())
        val untarred = DesktopUpdater.RealIo.untar(tgz, tmp.newFolder("untarred"))
        assertTrue(File(untarred, "lib/app/songport-server-0.9.1.jar").isFile)
        File(src, "Other").mkdirs()
        val bad = File(tmp.root, "bad.tar.gz")
        assertEquals(0, ProcessBuilder("tar", "-C", src.path, "-czf", bad.path, "Trackhop", "Other").start().waitFor())
        unreadable { DesktopUpdater.RealIo.untar(bad, tmp.newFolder("untarred2")) }
    }

    private fun unreadable(block: () -> Unit) { org.junit.Assert.assertThrows(java.io.IOException::class.java) { block() } }

    private fun refused(block: () -> Unit): String {
        try {
            block()
        } catch (e: DesktopUpdater.Refused) {
            return e.message.orEmpty()
        }
        fail("not refused")
        throw AssertionError()
    }

    // ---------------------------------------------------------------- the pages

    @Test fun thePagesOfferUpdateNowOnlyWhereTrackhopCanAndOnlyToItsOwner() {
        publish("0.9.1", tar("0.9.1"))
        val env = ServerEnv(data, Strings(emptyMap()), "http://127.0.0.1:0")
        val server = Web(env, Runner(env), Auth(env), null, "0.9.0", Html.Edition.DESKTOP).start(0, loopbackOnly = true)
        try {
            val port = server.address.port
            val host = "127.0.0.1:$port"
            fun http(method: String, path: String, body: String = "", cookie: String? = null): Pair<String, String> =
                Socket("127.0.0.1", port).use { s ->
                    val head = "$method $path HTTP/1.1\r\nHost: $host\r\nOrigin: http://$host\r\n" + (cookie?.let { "Cookie: $it\r\n" } ?: "") +
                        "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n"
                    s.getOutputStream().write((head + body).toByteArray())
                    val text = String(s.getInputStream().readBytes())
                    text.substringBefore("\r\n\r\n") to text.substringAfter("\r\n\r\n")
                }
            fun location(headers: String) = Regex("(?im)^Location: (.*)$").find(headers)?.groupValues?.get(1)?.trim().orEmpty()

            val home = http("GET", "/").second
            assertTrue(home, home.contains("""name="action" value="desktop-update""""))
            assertTrue(home.contains(""">Update now</button>"""))
            val settings = http("GET", "/settings").second
            assertTrue(settings.contains(DesktopUpdateTexts.t("desktop_update_offer", "0.9.1").substringBefore(":")))
            // In the language the server speaks.
            Texts.source = Strings.load("it")
            assertTrue(http("GET", "/settings").second.contains("Aggiorna ora"))
            Texts.source = Strings(emptyMap())
            assertTrue(settings.contains("""name="auto""""))

            // Another program of the computer, without the owner's cookie: refused, and it does not put an automatic update off.
            assertEquals(0L, PageActivity.last)
            val stranger = http("POST", "/settings", "action=desktop-update&version=0.9.1")
            assertTrue(location(stranger.first), location(stranger.first).startsWith("/settings?err="))
            assertEquals(0, quits)

            val unlock = http("GET", LocalOwner.openUrl("http://$host").substringAfter(host))
            val cookie = Regex("(?im)^Set-Cookie: ([^;]+)").find(unlock.first)!!.groupValues[1]
            assertEquals(0L, PageActivity.last)
            http("GET", "/settings", cookie = cookie)
            assertTrue(PageActivity.last > 0)
            // Only the version the check found.
            assertTrue(location(http("POST", "/settings", "action=desktop-update&version=0.8.0", cookie).first).startsWith("/settings?err="))
            assertEquals("/settings?ok=Saved.#updates", location(http("POST", "/settings", "action=desktop-update-auto&auto=on", cookie).first))
            assertTrue(DesktopUpdater.state!!.auto)

            // Not offered yet (the first releases): no choice on the page, and none taken from a form.
            DesktopUpdater.automaticOverride = false
            assertFalse(http("GET", "/settings").second.contains("""name="auto""""))
            http("POST", "/settings", "action=desktop-update-auto&auto=on", cookie)
            assertFalse(DesktopUpdater.state!!.auto)

            val started = location(http("POST", "/settings", "action=desktop-update&version=0.9.1", cookie).first)
            assertTrue(started, started.startsWith("/tools/task/"))
            waitFor("the update's task") { quits == 1 }

            // No trusted key (the placeholder): the line links to the release, as before, and nothing is offered.
            DesktopUpdateKeys.override = emptyList()
            val plain = http("GET", "/").second
            assertFalse(plain.contains("desktop-update"))
            assertTrue(plain.contains("How to update"))
            assertFalse(http("GET", "/settings").second.contains("""name="auto""""))
        } finally {
            server.stop(0)
        }
    }
}
