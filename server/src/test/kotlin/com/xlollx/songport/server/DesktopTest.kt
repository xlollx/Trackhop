package com.xlollx.songport.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Trackhop Desktop: where its data goes, its settings, and a server that answers only to the loopback address. */
class DesktopTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun dataGoesToThePlatformsUserFolder() {
        assertEquals(File("C:\\Users\\me\\AppData\\Roaming", "Trackhop"), DesktopApp.dataDir(mapOf("APPDATA" to "C:\\Users\\me\\AppData\\Roaming"), "Windows 11", "C:\\Users\\me"))
        assertEquals(File("/home/me/.local/share", "trackhop"), DesktopApp.dataDir(emptyMap(), "Linux", "/home/me"))
        assertEquals(File("/xdg", "trackhop"), DesktopApp.dataDir(mapOf("XDG_DATA_HOME" to "/xdg"), "Linux", "/home/me"))
        assertEquals(File("/Users/me", "Library/Application Support/Trackhop"), DesktopApp.dataDir(emptyMap(), "Mac OS X", "/Users/me"))
    }

    @Test fun theTitleBarTakesThePagesBarWithTextThatReadsOnIt() {
        val dark = TitleBar.colors("21, 21, 23")!!
        assertEquals(0x171515, dark.caption)
        assertEquals(0xFFFFFF, dark.text)
        assertTrue(dark.dark)
        val light = TitleBar.colors("248,248,249")!!
        assertEquals(0x000000, light.text)
        assertFalse(light.dark)
        assertNull(TitleBar.colors("256,0,0"))
        assertNull(TitleBar.colors("1,2"))
        assertNull(TitleBar.colors("javascript:alert(1)"))
    }

    @Test fun everyStyleSaysTheColourOfItsBar() {
        assertTrue(Html.CSS.contains(":root{--bar:#000;"))
        for (style in Look.STYLES.map { it.first }) {
            val block = Html.CSS.substringAfter("html[data-style=$style][data-style]{").substringBefore("}")
            assertTrue(style, "--bar:" in block)
        }
    }

    @Test fun theStorePackageLeavesStartingWithTheComputerToWindows() {
        assertTrue(Autostart.storePackage("C:\\Program Files\\WindowsApps\\xlollx.TrackhopDesktop_1.5.2.0_x64__abc\\Trackhop.exe"))
        assertFalse(Autostart.storePackage("C:\\Users\\me\\AppData\\Local\\Trackhop\\Trackhop.exe"))
        assertFalse(Autostart.storePackage("/opt/trackhop/bin/Trackhop"))
    }

    @Test fun theCommandLineJoinsTheUsersPathOnce() {
        val reg = "\r\nHKEY_CURRENT_USER\\Environment\r\n    Path    REG_EXPAND_SZ    C:\\a;%USERPROFILE%\\bin\r\n\r\n"
        val path = CommandLinePath.parse(reg)
        assertEquals("C:\\a;%USERPROFILE%\\bin", path)
        assertEquals("", CommandLinePath.parse("ERROR: The system was unable to find the specified registry key or value."))
        val dir = "C:\\Users\\me\\AppData\\Local\\Trackhop"
        val added = CommandLinePath.with(path, dir, true)
        assertEquals("$path;$dir", added)
        assertTrue(CommandLinePath.contains(added, dir.lowercase() + "\\"))
        assertEquals(1, CommandLinePath.with(added, dir, true).split(';').count { it == dir })
        assertEquals(path, CommandLinePath.with(added, dir, false))
        assertEquals(dir, CommandLinePath.with("", dir, true))
        assertTrue(CommandLinePath.managed("C:\\Users\\me\\scoop\\apps\\trackhop\\current\\Trackhop.exe"))
        assertFalse(CommandLinePath.managed("C:\\Users\\me\\AppData\\Local\\Trackhop\\Trackhop.exe"))
    }

    @Test fun theStorePackageOffersOnlyTheOfficialConnections() {
        installServerConnectors(officialOnly = true)
        val ids = com.xlollx.songport.providers.Providers.services().map { it.id }
        assertTrue(ids.containsAll(listOf("spotify", "tidal", "subsonic", "jellyfin", "plex", "csv")))
        // No unofficial connector and no unofficial link source. A playlist file kept online (2.2) is no
        // service at all, read as any page is: in every build.
        assertTrue(com.xlollx.songport.providers.Providers.services().none { it is CookieConnector || (it.linkOnly && it !is com.xlollx.songport.providers.PlaylistUrlProvider) })
        assertTrue(com.xlollx.songport.providers.Providers.services().any { it is com.xlollx.songport.providers.PlaylistUrlProvider })
        installServerConnectors()
        assertTrue(com.xlollx.songport.providers.Providers.services().any { it is CookieConnector })
    }

    @Test fun signInsComeBackToTheLoopbackAddressAndThereIsNoPassword() {
        val c = DesktopApp.config(mapOf("SONGPORT_PASSWORD" to "x", "SONGPORT_LOCALE" to "it"))
        assertEquals("http://127.0.0.1:${DesktopApp.PORT}", c.baseUrl)
        assertEquals(DesktopApp.PORT, c.port)
        assertNull(c.password)
        assertEquals("it", c.locale)
    }

    /** A raw request, so the Host header is whatever the test says (as a rebinding page would send). */
    private fun request(port: Int, method: String, path: String, host: String, extra: String = ""): Int =
        Socket("127.0.0.1", port).use { s ->
            s.getOutputStream().write("$method $path HTTP/1.1\r\nHost: $host\r\n${extra}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            s.getInputStream().bufferedReader().readLine().split(' ')[1].toInt()
        }

    @Test fun answersOnlyRequestsAddressedToTheLoopbackAndQuitsFromThePage() {
        installServerConnectors()
        val env = ServerEnv(tmp.newFolder("data"), Strings(emptyMap()), "http://127.0.0.1:0")
        val quit = CountDownLatch(1)
        val server = Web(env, Runner(env), Auth(env), null, "test", Html.Edition.DESKTOP, onQuit = { quit.countDown() }).start(0, loopbackOnly = true)
        try {
            val port = server.address.port
            assertTrue(server.address.address.isLoopbackAddress)
            assertEquals(200, request(port, "GET", "/", "127.0.0.1:$port"))
            assertEquals(200, request(port, "GET", "/", "localhost:$port"))
            assertEquals(403, request(port, "GET", "/", "evil.example:$port"))
            assertEquals(403, request(port, "GET", "/health", "evil.example"))
            // Quitting is a POST from the page itself.
            assertEquals(404, request(port, "GET", "/quit", "127.0.0.1:$port"))
            assertEquals(403, request(port, "POST", "/quit", "127.0.0.1:$port", "Origin: http://evil.example\r\n"))
            assertFalse(quit.await(500, TimeUnit.MILLISECONDS))
            assertEquals(200, request(port, "POST", "/quit", "127.0.0.1:$port", "Origin: http://127.0.0.1:$port\r\n"))
            assertTrue(quit.await(5, TimeUnit.SECONDS))
        } finally {
            server.stop(0)
        }
    }

    @Test fun aPathNotReadWholeIsNeverWrittenBack() {
        val reg = "\r\nHKEY_CURRENT_USER\\Environment\r\n    Path    REG_EXPAND_SZ    C:\\Users\\Jérôme\\AppData\\Roaming\\npm;C:\\tools\r\n"
        assertEquals("C:\\Users\\Jérôme\\AppData\\Roaming\\npm;C:\\tools", CommandLinePath.readable(reg, 0))
        // Read in the wrong code page: the accented letters did not survive.
        assertNull(CommandLinePath.readable(reg.replace("é", "\uFFFD"), 0))
        assertNull(CommandLinePath.readable("ERROR: The system was unable to find the specified registry key or value.", 1))
        assertNull(CommandLinePath.readable("", 0))
    }

    @Test fun aSecondStartFindsTheDataFolderTaken() {
        val dir = tmp.newFolder("desktop-data")
        assertTrue(DesktopApp.lockDataDir(dir))
        assertFalse(DesktopApp.lockDataDir(dir))
        assertTrue(DesktopApp.lockDataDir(tmp.newFolder("another")))
    }

    @Test fun onGnomeTheClosedWindowIsMinimisedNotHidden() {
        assertTrue(DesktopApp.trayMayBeInvisible(mapOf("XDG_CURRENT_DESKTOP" to "ubuntu:GNOME"), "Linux"))
        assertTrue(DesktopApp.trayMayBeInvisible(mapOf("XDG_SESSION_TYPE" to "wayland"), "Linux"))
        assertFalse(DesktopApp.trayMayBeInvisible(mapOf("XDG_CURRENT_DESKTOP" to "KDE", "XDG_SESSION_TYPE" to "x11"), "Linux"))
        assertFalse(DesktopApp.trayMayBeInvisible(mapOf("XDG_CURRENT_DESKTOP" to "GNOME"), "Windows 11"))
    }

    @Test fun theLogTurnsOverMoreThanOnce() {
        Log.reset()
        val dir = tmp.newFolder("log")
        Log.init(dir)
        val log = File(dir, "songport.log")
        val before = File(dir, "songport.log.1")
        repeat(2) { turn ->
            log.writeText("x".repeat((Log.MAX_FILE + 1).toInt()))
            Log.add("test", "turn $turn")
            assertTrue("turn $turn: ${log.length()}", log.length() < 1_000)
            assertTrue(before.length() > Log.MAX_FILE)
        }
        Log.reset()
    }
}
