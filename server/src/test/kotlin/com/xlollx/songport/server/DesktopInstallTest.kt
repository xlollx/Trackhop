package com.xlollx.songport.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** How Trackhop Desktop was installed, read from a made-up computer: who updates it, and with which file. */
class DesktopInstallTest {
    private class Computer(
        override val osName: String,
        override val appPath: String,
        override val osArch: String = "amd64",
        override val env: Map<String, String> = emptyMap(),
        override val home: String = "/home/me",
        override val javaHome: String = "",
        val files: Set<String> = emptySet(),
        val texts: Map<String, String> = emptyMap(),
        val dirs: Map<String, List<String>> = emptyMap(),
        val writableDirs: Set<String> = emptySet(),
        val registry: Map<String, String> = emptyMap(),
        override val root: Boolean = false,
    ) : InstallProbe {
        override fun exists(path: String) = path in files || path in texts || path in dirs || path in writableDirs
        override fun read(path: String) = texts[path]
        override fun list(dir: String) = dirs[dir].orEmpty()
        override fun writable(dir: String) = dir in writableDirs
        override fun reg(key: String, value: String?) = registry[if (value == null) key else "$key|$value"]
    }

    private val local = "C:\\Users\\me\\AppData\\Local"
    private val winEnv = mapOf("LOCALAPPDATA" to local, "TEMP" to "$local\\Temp", "TMP" to "$local\\Temp")
    private fun windows(app: String, vararg more: Pair<String, String>, files: Set<String> = emptySet(), writable: Set<String> = emptySet(), registry: Map<String, String> = emptyMap()) =
        DesktopInstalls.detect(Computer("Windows 11", app, env = winEnv + more, home = "C:\\Users\\me", files = files, writableDirs = writable, registry = registry), store = false)

    // The registry as `reg query` prints it, for the .msi installed from [source].
    private fun msiRegistry(source: String): Map<String, String> {
        val upgrade = "HKCU\\Software\\Microsoft\\Installer\\UpgradeCodes\\E1C3F8B5D2A7B9E4C916F2D0A8B4E731"
        val product = "0A1B2C3D4E5F60718293A4B5C6D7E8F9"
        return mapOf(
            upgrade to "\r\nHKEY_CURRENT_USER\\Software\\Microsoft\\Installer\\UpgradeCodes\\E1C3F8B5D2A7B9E4C916F2D0A8B4E731\r\n    $product    REG_SZ    \r\n",
            "HKCU\\Software\\Microsoft\\Installer\\Products\\$product\\SourceList|LastUsedSource" to
                "\r\nHKEY_CURRENT_USER\\Software\\Microsoft\\Installer\\Products\\$product\\SourceList\r\n    LastUsedSource    REG_EXPAND_SZ    n;1;$source\r\n",
        )
    }

    @Test fun theMsiIsUpdatedByTrackhopUnlessWingetOrChocolateyPutItThere() {
        // Installed by hand from the Downloads folder.
        val msi = windows("$local\\Trackhop\\Trackhop.exe", registry = msiRegistry("C:\\Users\\me\\Downloads\\"))
        assertEquals(InstallKind.WINDOWS_MSI, msi.kind)
        assertEquals("$local\\Trackhop", msi.root!!.path)
        assertEquals("$local\\Trackhop\\Trackhop.exe", msi.launcher!!.path.replace('/', '\\'))
        assertNull(msi.managedBy)
        // The registry does not say (it cannot be read, or the source is not in it): it may be winget's, so not Trackhop's.
        val unread = windows("$local\\Trackhop\\Trackhop.exe")
        assertNull(unread.kind)
        assertNotNull(unread.why)
        assertNull(windows("$local\\Trackhop\\Trackhop.exe", registry = msiRegistry("").filterKeys { "LastUsedSource" !in it }).kind)

        val winget = windows("$local\\Trackhop\\Trackhop.exe", registry = msiRegistry("$local\\Temp\\WinGet\\xlollx.Trackhop.0.9.0\\"))
        assertNull(winget.kind)
        assertEquals(DesktopInstalls.WINGET, winget.managedBy)
        assertEquals(DesktopInstalls.CHOCOLATEY, windows("$local\\Trackhop\\Trackhop.exe", registry = msiRegistry("$local\\Temp\\chocolatey\\trackhop\\0.9.0\\")).managedBy)
        assertEquals(DesktopInstalls.CHOCOLATEY, windows("$local\\Trackhop\\Trackhop.exe", files = setOf("C:\\ProgramData\\chocolatey\\lib\\trackhop")).managedBy)
        assertEquals(DesktopInstalls.CHOCOLATEY, windows("$local\\Trackhop\\Trackhop.exe", "ChocolateyInstall" to "D:\\choco", files = setOf("D:\\choco\\lib\\trackhop")).managedBy)
    }

    @Test fun theZipIsUpdatedWhereItsFolderIsTheUsers() {
        val zip = windows("D:\\Apps\\Trackhop\\Trackhop.exe", writable = setOf("D:\\Apps", "D:\\Apps\\Trackhop"))
        assertEquals(InstallKind.WINDOWS_ZIP, zip.kind)
        assertEquals("D:\\Apps\\Trackhop", zip.root!!.path)
        // Under Program Files, unzipped by an administrator: not this user's to change.
        val locked = windows("C:\\Program Files\\Trackhop\\Trackhop.exe")
        assertNull(locked.kind)
        assertNull(locked.managedBy)
        assertNotNull(locked.why)
        // Run from inside the .zip (Explorer unpacks it in a temporary folder).
        val temp = windows("$local\\Temp\\Temp1_Trackhop.zip\\Trackhop\\Trackhop.exe", writable = setOf("$local\\Temp\\Temp1_Trackhop.zip", "$local\\Temp\\Temp1_Trackhop.zip\\Trackhop"))
        assertNull(temp.kind)
        assertNotNull(temp.why)
    }

    @Test fun storesAndPackageManagersOnWindowsKeepTheirOwnUpdates() {
        assertEquals("the Microsoft Store", DesktopInstalls.detect(Computer("Windows 11", "C:\\Program Files\\WindowsApps\\Trackhop_1.0\\Trackhop.exe"), store = true).managedBy)
        assertEquals("Scoop (scoop update trackhop)", windows("C:\\Users\\me\\scoop\\apps\\trackhop\\current\\Trackhop.exe").managedBy)
        // Scoop in a folder of its own: its manifest and install record beside the program.
        assertEquals(DesktopInstalls.SCOOP, windows("D:\\scoopy\\trackhop\\current\\Trackhop.exe", files = setOf("D:\\scoopy\\trackhop\\current\\manifest.json", "D:\\scoopy\\trackhop\\current\\install.json")).managedBy)
        assertEquals(DesktopInstalls.WINGET, windows("$local\\Microsoft\\WinGet\\Packages\\xlollx.Trackhop_Microsoft.Winget.Source_8wekyb3d8bbwe\\Trackhop\\Trackhop.exe").managedBy)
    }

    @Test fun theMacAppIsUpdatedWhereItWasMovedToAndNotThroughHomebrew() {
        org.junit.Assume.assumeTrue("the paths are Unix ones", java.io.File.separatorChar == '/')
        fun mac(app: String, arch: String = "aarch64", writable: Set<String> = setOf("/Applications", "/Applications/Trackhop.app"), files: Set<String> = emptySet(), env: Map<String, String> = emptyMap()) =
            DesktopInstalls.detect(Computer("Mac OS X", app, osArch = arch, env = env, home = "/Users/me", writableDirs = writable, files = files), store = false)
        val app = mac("/Applications/Trackhop.app/Contents/MacOS/Trackhop")
        assertEquals(InstallKind.MAC_APP, app.kind)
        assertEquals(DesktopArch.ARM64, app.arch)
        assertEquals("/Applications/Trackhop.app", app.root!!.path)
        assertEquals("/Applications/Trackhop.app/Contents/MacOS/Trackhop", app.launcher!!.path)
        assertEquals(InstallKind.MAC_APP, mac("/Users/me/Applications/Trackhop.app/Contents/MacOS/Trackhop", "x86_64", setOf("/Users/me/Applications", "/Users/me/Applications/Trackhop.app")).kind)

        assertEquals(DesktopInstalls.HOMEBREW_CASK, mac("/Applications/Trackhop.app/Contents/MacOS/Trackhop", files = setOf("/opt/homebrew/Caskroom/trackhop")).managedBy)
        assertEquals(DesktopInstalls.HOMEBREW_CASK, mac("/Applications/Trackhop.app/Contents/MacOS/Trackhop", files = setOf("/usr/local/Caskroom/trackhop")).managedBy)
        assertNotNull(mac("/private/var/folders/x/T/AppTranslocation/ABC/d/Trackhop.app/Contents/MacOS/Trackhop").why)
        assertNotNull(mac("/Volumes/Trackhop/Trackhop.app/Contents/MacOS/Trackhop", writable = emptySet()).why)
        // Put in Applications by another user: not this one's to replace.
        val other = mac("/Applications/Trackhop.app/Contents/MacOS/Trackhop", writable = setOf("/Applications"))
        assertNull(other.kind)
        assertNotNull(other.why)
    }

    @Test fun onLinuxTheTarGzIsTrackhopsTheOthersAreNot() {
        org.junit.Assume.assumeTrue("the paths are Unix ones", java.io.File.separatorChar == '/')
        val dpkg = mapOf("/var/lib/dpkg/info/trackhop.list" to "/.\n/opt\n/opt/trackhop\n/opt/trackhop/bin\n/opt/trackhop/bin/Trackhop\n")
        fun linux(app: String, arch: String = "amd64", texts: Map<String, String> = emptyMap(), dirs: Map<String, List<String>> = emptyMap(), writable: Set<String> = emptySet(), env: Map<String, String> = emptyMap(), javaHome: String = "") =
            DesktopInstalls.detect(Computer("Linux", app, osArch = arch, env = env, texts = texts, dirs = dirs, writableDirs = writable, javaHome = javaHome), store = false)

        val deb = linux("/opt/trackhop/bin/Trackhop", texts = dpkg)
        // The .deb is root's: the notice links to the release, and Trackhop never asks for a password.
        assertNull(deb.kind)
        assertNull(deb.managedBy)
        assertNotNull(deb.why)
        assertEquals(DesktopInstalls.PI_APPS, linux("/opt/trackhop/bin/Trackhop", "aarch64", dpkg + ("/home/me/pi-apps/data/status/Trackhop" to "installed\n")).managedBy)
        assertEquals(DesktopInstalls.AUR, linux("/opt/trackhop/bin/Trackhop", dirs = mapOf("/var/lib/pacman/local" to listOf("glibc-2.40-1", "trackhop-bin-0.9.0-1"), "/opt/trackhop/lib/app" to emptyList())).managedBy)

        val tar = linux("/home/me/apps/Trackhop/bin/Trackhop", dirs = mapOf("/home/me/apps/Trackhop/lib/app" to emptyList()), writable = setOf("/home/me/apps", "/home/me/apps/Trackhop"))
        assertEquals(InstallKind.LINUX_TARGZ, tar.kind)
        assertEquals("/home/me/apps/Trackhop", tar.root!!.path)
        assertEquals(DesktopArch.X64, tar.arch)
        // Unpacked by root in /opt: not this user's to replace (and not the .deb either).
        assertNull(linux("/opt/Trackhop/bin/Trackhop", dirs = mapOf("/opt/Trackhop/lib/app" to emptyList())).kind)

        assertEquals("Flathub (your software centre)", linux("/app/bin/Trackhop", env = mapOf("FLATPAK_ID" to "org.trackhop.Trackhop")).managedBy)
        assertEquals("the Snap Store (your software centre)", linux("/snap/trackhop/12/bin/Trackhop", env = mapOf("SNAP_NAME" to "trackhop")).managedBy)
        assertEquals(DesktopInstalls.NIX, linux("/nix/store/abc-trackhop-0.9.0/lib/trackhop/bin/Trackhop").managedBy)
        assertEquals("Homebrew (brew upgrade)", linux("/home/linuxbrew/.linuxbrew/Cellar/trackhop/0.9.0/libexec/bin/Trackhop").managedBy)
        val appImage = linux("/tmp/.mount_Trackh/bin/Trackhop", env = mapOf("APPIMAGE" to "/home/me/Trackhop.AppImage"))
        assertNull(appImage.kind)
        assertNull(appImage.managedBy)
        assertNotNull(appImage.why)
    }

    @Test fun runAsRootItIsNotUpdated() {
        org.junit.Assume.assumeTrue("the paths are Unix ones", java.io.File.separatorChar == '/')
        fun tar(root: Boolean) = DesktopInstalls.detect(Computer("Linux", "/srv/Trackhop/bin/Trackhop", dirs = mapOf("/srv/Trackhop/lib/app" to emptyList()), writableDirs = setOf("/srv", "/srv/Trackhop"), root = root), store = false)
        assertEquals(InstallKind.LINUX_TARGZ, tar(false).kind)
        assertNull(tar(true).kind)
        assertNotNull(tar(true).why)
    }

    @Test fun aBuildFromTheSourcesOrAnotherSystemIsNotUpdated() {
        val sources = DesktopInstalls.detect(Computer("Linux", ""), store = false)
        assertNull(sources.kind)
        assertNull(sources.managedBy)
        assertNotNull(sources.why)
        assertNull(DesktopInstalls.detect(Computer("FreeBSD", "/usr/local/trackhop/bin/Trackhop"), store = false).kind)
    }

    @Test fun eachInstallGetsItsOwnFileForItsProcessor() {
        val v = "0.9.1"
        assertEquals("Trackhop-Desktop-v0.9.1-windows.msi", InstallKind.WINDOWS_MSI.asset(v, DesktopArch.X64))
        assertEquals("Trackhop-Desktop-v0.9.1-windows.zip", InstallKind.WINDOWS_ZIP.asset(v, DesktopArch.X64))
        assertNull(InstallKind.WINDOWS_MSI.asset(v, DesktopArch.ARM64))
        assertEquals("Trackhop-Desktop-v0.9.1-macos-arm64.dmg", InstallKind.MAC_APP.asset(v, DesktopArch.ARM64))
        assertEquals("Trackhop-Desktop-v0.9.1-macos-x64.dmg", InstallKind.MAC_APP.asset(v, DesktopArch.X64))
        assertEquals("Trackhop-Desktop-v0.9.1-linux.tar.gz", InstallKind.LINUX_TARGZ.asset(v, DesktopArch.X64))
        assertEquals("Trackhop-Desktop-v0.9.1-linux-arm64.tar.gz", InstallKind.LINUX_TARGZ.asset(v, DesktopArch.ARM64))
        assertNull(InstallKind.LINUX_TARGZ.asset(v, DesktopArch.OTHER))
        assertEquals(DesktopArch.X64, DesktopInstalls.arch("x86_64"))
        assertEquals(DesktopArch.ARM64, DesktopInstalls.arch("aarch64"))
        assertEquals(DesktopArch.OTHER, DesktopInstalls.arch("riscv64"))
    }

    @Test fun theUpgradeCodeIsReadAsWindowsInstallerPacksIt() {
        assertEquals("E1C3F8B5D2A7B9E4C916F2D0A8B4E731", DesktopInstalls.packedGuid(DesktopInstalls.MSI_UPGRADE_CODE))
        assertEquals("E1C3F8B5D2A7B9E4C916F2D0A8B4E731", DesktopInstalls.packedGuid("{5b8f3c1e-7a2d-4e9b-9c61-2f0d8a4b7e13}"))
        val p = Computer("Windows 11", "x", registry = msiRegistry("C:\\Users\\me\\AppData\\Local\\Temp\\WinGet\\x\\"))
        assertEquals("C:\\Users\\me\\AppData\\Local\\Temp\\WinGet\\x\\", DesktopInstalls.msiSource(p)!!.substringAfter("n;1;"))
        assertNull(DesktopInstalls.msiSource(Computer("Windows 11", "x")))
    }
}
