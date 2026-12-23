package com.xlollx.songport.server

import java.io.File

/**
 * How this copy of Trackhop Desktop got onto the computer, and so who replaces it with a newer one:
 * Trackhop itself ([DesktopUpdater]) for the files people download from the release (the .msi, the
 * .zip, the macOS app, the .tar.gz), or the store or package manager that put it there.
 * Read from where it runs (jpackage's launcher path), the marks each manager leaves (its folders, its
 * database) and, for the .msi, Windows Installer's record of where the package was installed from.
 * In doubt it is never Trackhop's: the notice then links to the release, as before.
 */
internal enum class DesktopOs { WINDOWS, MAC, LINUX, OTHER }

internal enum class DesktopArch { X64, ARM64, OTHER }

/** The installs Trackhop updates by itself; each knows its release file. */
internal enum class InstallKind(val label: String) {
    WINDOWS_MSI("the Windows installer (.msi)"),
    WINDOWS_ZIP("the portable Windows .zip"),
    MAC_APP("the macOS app (.dmg)"),
    LINUX_TARGZ("the Linux .tar.gz");

    /** The file of release [version] for this install on [arch], as desktop.yml names it; null where none is made. */
    fun asset(version: String, arch: DesktopArch): String? {
        val base = "Trackhop-Desktop-v$version"
        return when (this) {
            // One Windows build, x64 (it also runs on Windows on ARM, emulated: its JVM says amd64 there).
            WINDOWS_MSI -> "$base-windows.msi".takeIf { arch == DesktopArch.X64 }
            WINDOWS_ZIP -> "$base-windows.zip".takeIf { arch == DesktopArch.X64 }
            MAC_APP -> when (arch) { DesktopArch.ARM64 -> "$base-macos-arm64.dmg"; DesktopArch.X64 -> "$base-macos-x64.dmg"; else -> null }
            LINUX_TARGZ -> when (arch) { DesktopArch.ARM64 -> "$base-linux-arm64.tar.gz"; DesktopArch.X64 -> "$base-linux.tar.gz"; else -> null }
        }
    }
}

/**
 * What was found. [kind] set: Trackhop updates it, replacing [root]. [managedBy] set: that manager
 * does (it is [Updates.updatedBy]). Neither: updated by hand, and [why] says why not by Trackhop.
 */
internal data class DesktopInstall(
    val os: DesktopOs,
    val arch: DesktopArch,
    val kind: InstallKind? = null,
    val managedBy: String? = null,
    /** The app's folder (.msi, .zip, .tar.gz) or its bundle (macOS): what an update replaces. */
    val root: File? = null,
    val why: String? = null,
) {
    /** The program to start once [root] is replaced. */
    val launcher: File? get() = root?.let { DesktopInstalls.launcherIn(it, os) }
}

/** What detection reads, so tests can give it any computer. */
internal interface InstallProbe {
    val osName: String
    val osArch: String
    /** jpackage's `jpackage.app-path`: the launcher this copy was started from ("" outside a package). */
    val appPath: String
    val javaHome: String
    val env: Map<String, String>
    val home: String
    fun exists(path: String): Boolean
    /** A small text file, or null. */
    fun read(path: String): String?
    /** The names in [dir], or none. */
    fun list(dir: String): List<String>
    /** True when this user may create and rename entries in [dir]. */
    fun writable(dir: String): Boolean
    /** True when Trackhop runs as root. */
    val root: Boolean get() = false
    /** Windows: what `reg query` prints for [key] (and [value]), or null when it fails. */
    fun reg(key: String, value: String? = null): String?
}

internal object DesktopInstalls {
    /** The .msi's upgrade code (server/desktop/package.sh): the same for every version. */
    const val MSI_UPGRADE_CODE = "5B8F3C1E-7A2D-4E9B-9C61-2F0D8A4B7E13"

    const val WINGET = "winget (winget upgrade xlollx.Trackhop)"
    const val CHOCOLATEY = "Chocolatey (choco upgrade trackhop)"
    const val SCOOP = "Scoop (scoop update trackhop)"
    const val HOMEBREW_CASK = "Homebrew (brew upgrade --cask trackhop)"
    const val AUR = "the AUR (your AUR helper, e.g. yay -Syu trackhop-bin)"
    const val PI_APPS = "Pi-Apps (its Updates)"
    const val NIX = "Nix (your system's configuration)"

    fun os(name: String): DesktopOs = when {
        name.startsWith("Windows", ignoreCase = true) -> DesktopOs.WINDOWS
        name.startsWith("Mac", ignoreCase = true) -> DesktopOs.MAC
        name.startsWith("Linux", ignoreCase = true) -> DesktopOs.LINUX
        else -> DesktopOs.OTHER
    }

    fun arch(name: String): DesktopArch = when (name.lowercase()) {
        "amd64", "x86_64", "x64" -> DesktopArch.X64
        "aarch64", "arm64" -> DesktopArch.ARM64
        else -> DesktopArch.OTHER
    }

    /** The launcher inside an app folder or bundle, as jpackage lays it out on [os]. */
    fun launcherIn(root: File, os: DesktopOs): File = when (os) {
        DesktopOs.WINDOWS -> File(root, "Trackhop.exe")
        DesktopOs.MAC -> File(root, "Contents/MacOS/Trackhop")
        else -> File(root, "bin/Trackhop")
    }

    /** The folder of the jars inside an app folder or bundle: where `songport-server-<version>.jar` is. */
    fun appDirIn(root: File, os: DesktopOs): File = when (os) {
        DesktopOs.WINDOWS -> File(root, "app")
        DesktopOs.MAC -> File(root, "Contents/app")
        else -> File(root, "lib/app")
    }

    /** This computer, as it is. */
    fun detect(store: Boolean): DesktopInstall = detect(SystemProbe, store)

    /** [store]: inside the Microsoft Store's package (Autostart.storePackage). */
    fun detect(p: InstallProbe, store: Boolean): DesktopInstall {
        val os = os(p.osName)
        val arch = arch(p.osArch)
        fun managed(by: String) = DesktopInstall(os, arch, managedBy = by)
        // The managers Trackhop knew before (Updates.desktopUpdater): the Store, Flathub, Snap, Homebrew, Scoop, Chocolatey.
        Updates.desktopUpdater(p.appPath, p.javaHome, p.env, store)?.let { return managed(it) }
        // Its files are then root's, and what it downloads would run as root.
        if (p.root) return DesktopInstall(os, arch, why = "Trackhop runs as root")
        if (p.appPath.isBlank()) return DesktopInstall(os, arch, why = "it does not run from an installed package (a build from the sources)")
        return when (os) {
            DesktopOs.WINDOWS -> windows(p, arch)
            DesktopOs.MAC -> mac(p, arch)
            DesktopOs.LINUX -> linux(p, arch)
            DesktopOs.OTHER -> DesktopInstall(os, arch, why = "Trackhop does not update itself on ${p.osName}")
        }
    }

    private fun windows(p: InstallProbe, arch: DesktopArch): DesktopInstall {
        val os = DesktopOs.WINDOWS
        val app = p.appPath.replace('/', '\\')
        val lower = app.lowercase()
        val root = app.substringBeforeLast('\\')
        val rootLower = root.lowercase()
        // winget's own folder for portable packages.
        if ("\\microsoft\\winget\\packages\\" in lower) return DesktopInstall(os, arch, managedBy = WINGET)
        // Scoop in a folder of its own (SCOOP set elsewhere): its two files beside the program.
        if (p.exists("$root\\manifest.json") && p.exists("$root\\install.json")) return DesktopInstall(os, arch, managedBy = SCOOP)
        val chocolatey = p.env["ChocolateyInstall"]?.takeIf { it.isNotBlank() } ?: "C:\\ProgramData\\chocolatey"
        val local = p.env["LOCALAPPDATA"]?.takeIf { it.isNotBlank() } ?: "${p.home}\\AppData\\Local"
        if (rootLower == "$local\\Trackhop".lowercase()) {
            // The .msi's folder. Chocolatey and winget install that same .msi: Chocolatey keeps its
            // package folder, and Windows Installer remembers where each installed the file from.
            if (p.exists("$chocolatey\\lib\\trackhop")) return DesktopInstall(os, arch, managedBy = CHOCOLATEY)
            // Not read: it may be a manager's, so it is not Trackhop's to replace.
            val source = msiSource(p)?.lowercase()
            return when {
                source.isNullOrBlank() -> DesktopInstall(os, arch, why = "Windows Installer's record of where it was installed from could not be read")
                "\\winget\\" in source -> DesktopInstall(os, arch, managedBy = WINGET)
                "\\chocolatey\\" in source -> DesktopInstall(os, arch, managedBy = CHOCOLATEY)
                else -> DesktopInstall(os, arch, InstallKind.WINDOWS_MSI, root = File(root))
            }
        }
        // The .zip, unpacked anywhere: replaced in place, so its folder must be this user's to change.
        val temp = listOfNotNull(p.env["TEMP"], p.env["TMP"]).filter { it.isNotBlank() }.map { it.lowercase().trimEnd('\\') + "\\" }
        if (temp.any { rootLower.startsWith(it) } || "\\temp\\" in rootLower) {
            return DesktopInstall(os, arch, why = "it runs from a temporary folder (opened inside the .zip?): unzip it to a folder of your own first")
        }
        val parent = root.substringBeforeLast('\\', "")
        if (parent.isEmpty() || !p.writable(parent) || !p.writable(root)) {
            return DesktopInstall(os, arch, why = "Trackhop may not change its own folder ($root)")
        }
        return DesktopInstall(os, arch, InstallKind.WINDOWS_ZIP, root = File(root))
    }

    /**
     * Where Windows Installer installed this user's Trackhop .msi from (its LastUsedSource), found
     * through the upgrade code: a folder under %TEMP%\WinGet\ for winget, %TEMP%\chocolatey\ for
     * Chocolatey. Null when it cannot be read.
     */
    internal fun msiSource(p: InstallProbe): String? {
        val products = p.reg("HKCU\\Software\\Microsoft\\Installer\\UpgradeCodes\\${packedGuid(MSI_UPGRADE_CODE)}") ?: return null
        val codes = Regex("""^\s*([0-9A-Fa-f]{32})\s+REG_""", RegexOption.MULTILINE).findAll(products).map { it.groupValues[1] }.toList()
        return codes.firstNotNullOfOrNull { code ->
            p.reg("HKCU\\Software\\Microsoft\\Installer\\Products\\$code\\SourceList", "LastUsedSource")?.let { out ->
                Regex("""LastUsedSource\s+REG_(?:EXPAND_)?SZ\s+(.*)$""", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE)).find(out)?.groupValues?.get(1)?.trim()
            }
        }
    }

    /** A GUID as Windows Installer writes it in the registry ("packed"): each part reversed, the last bytes nibble by nibble. */
    fun packedGuid(guid: String): String {
        val g = guid.trim('{', '}').uppercase().split('-')
        require(g.size == 5 && g.joinToString("").length == 32) { "not a GUID: $guid" }
        fun pairs(s: String) = s.chunked(2).joinToString("") { it.reversed() }
        return g[0].reversed() + g[1].reversed() + g[2].reversed() + pairs(g[3]) + pairs(g[4])
    }

    private fun mac(p: InstallProbe, arch: DesktopArch): DesktopInstall {
        val os = DesktopOs.MAC
        // The cask moves the app into Applications; Homebrew keeps its Caskroom folder.
        val prefixes = listOfNotNull(p.env["HOMEBREW_PREFIX"], "/opt/homebrew", "/usr/local").filter { it.isNotBlank() }.distinct()
        if (prefixes.any { p.exists("$it/Caskroom/trackhop") }) return DesktopInstall(os, arch, managedBy = HOMEBREW_CASK)
        if (!p.appPath.contains(".app/")) return DesktopInstall(os, arch, why = "it does not run from an app bundle")
        val bundle = p.appPath.substringBefore(".app/") + ".app"
        if ("/apptranslocation/" in bundle.lowercase()) {
            return DesktopInstall(os, arch, why = "macOS runs it from a temporary copy (App Translocation): move Trackhop into Applications and open it from there")
        }
        if (bundle.startsWith("/Volumes/") && !p.writable(bundle)) {
            return DesktopInstall(os, arch, why = "it runs from the disk image: drag it into Applications first")
        }
        val parent = bundle.substringBeforeLast('/', "")
        if (parent.isEmpty() || !p.writable(parent) || !p.writable(bundle)) {
            return DesktopInstall(os, arch, why = "Trackhop may not change $bundle (installed by another user or an administrator)")
        }
        return DesktopInstall(os, arch, InstallKind.MAC_APP, root = File(bundle))
    }

    private fun linux(p: InstallProbe, arch: DesktopArch): DesktopInstall {
        val os = DesktopOs.LINUX
        val where = (p.appPath + "|" + p.javaHome).lowercase()
        if ("/nix/store/" in where) return DesktopInstall(os, arch, managedBy = NIX)
        if ("/linuxbrew/" in where) return DesktopInstall(os, arch, managedBy = "Homebrew (brew upgrade)")
        if (!p.env["APPIMAGE"].isNullOrBlank()) return DesktopInstall(os, arch, why = "there is no AppImage of Trackhop to update it with")
        val launcher = File(p.appPath)
        val root = launcher.parentFile?.parentFile ?: return DesktopInstall(os, arch, why = "it does not run from Trackhop's folder")
        // The .deb (dpkg lists the launcher among its files); Pi-Apps installs that .deb and updates it.
        val dpkg = p.read("/var/lib/dpkg/info/trackhop.list")
        if (dpkg != null && dpkg.lines().any { it.trim() == launcher.path }) {
            if (p.read("${p.home}/pi-apps/data/status/Trackhop")?.trim() == "installed") return DesktopInstall(os, arch, managedBy = PI_APPS)
            // Only root replaces it, and this version asks for no password: the notice links to the release.
            return DesktopInstall(os, arch, why = "it was installed from the .deb: the new one is installed over it by hand")
        }
        // The AUR's trackhop-bin, in /opt/trackhop too.
        if (root.path == "/opt/trackhop" && p.list("/var/lib/pacman/local").any { it.startsWith("trackhop-") }) return DesktopInstall(os, arch, managedBy = AUR)
        // The .tar.gz, unpacked anywhere: replaced in place, so its folder must be this user's to change.
        if (!p.exists(File(root, "lib/app").path)) return DesktopInstall(os, arch, why = "it does not run from Trackhop's folder")
        val parent = root.parent
        if (parent == null || !p.writable(parent) || !p.writable(root.path)) {
            return DesktopInstall(os, arch, why = "Trackhop may not change its own folder (${root.path})")
        }
        return DesktopInstall(os, arch, InstallKind.LINUX_TARGZ, root = root)
    }

    /** The real computer. */
    object SystemProbe : InstallProbe {
        override val osName: String get() = System.getProperty("os.name").orEmpty()
        override val osArch: String get() = System.getProperty("os.arch").orEmpty()
        override val appPath: String get() = System.getProperty("jpackage.app-path").orEmpty()
        override val javaHome: String get() = System.getProperty("java.home").orEmpty()
        override val env: Map<String, String> get() = System.getenv()
        override val home: String get() = System.getProperty("user.home").orEmpty()
        override val root: Boolean get() = File.separatorChar == '/' && (System.getProperty("user.name") == "root" ||
            runCatching { java.nio.file.Files.getAttribute(java.nio.file.Path.of("/proc/self"), "unix:uid") as Int == 0 }.getOrDefault(false))
        override fun exists(path: String) = runCatching { File(path).exists() }.getOrDefault(false)
        override fun read(path: String): String? = runCatching { File(path).takeIf { it.isFile && it.length() < 4_000_000 }?.readText() }.getOrNull()
        override fun list(dir: String): List<String> = runCatching { File(dir).list()?.toList() }.getOrNull().orEmpty()

        /**
         * On Windows tried for real, a file made and removed (its permissions alone say little); elsewhere
         * asked of the system (access): nothing is written into an app bundle, which macOS guards.
         */
        override fun writable(dir: String): Boolean {
            val d = File(dir)
            if (!d.isDirectory) return false
            if (File.separatorChar == '/') return runCatching { java.nio.file.Files.isWritable(d.toPath()) }.getOrDefault(false)
            return runCatching {
                val probe = File(d, ".trackhop-write-${ProcessHandle.current().pid()}")
                probe.writeText("")
                probe.delete()
            }.getOrDefault(false)
        }

        override fun reg(key: String, value: String?): String? = runCatching {
            val cmd = listOf(UpdateFiles.tool("reg"), "query", key) + (value?.let { listOf("/v", it) } ?: emptyList())
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val out = String(p.inputStream.readBytes())
            if (p.waitFor() == 0) out else null
        }.getOrNull()
    }
}
