package com.xlollx.songport.server

import java.awt.CheckboxMenuItem
import java.awt.Desktop
import java.awt.GraphicsEnvironment
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.io.File
import java.net.BindException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Locale
import javax.imageio.ImageIO
import javax.swing.JOptionPane
import kotlin.system.exitProcess

/**
 * Trackhop Desktop: the server's engine and pages as an app on the user's own computer
 * (Windows, Linux), packaged with its own Java runtime (.github/workflows/desktop.yml). No Docker,
 * no password: it listens on 127.0.0.1 only. An icon in the system tray opens the pages, starts it
 * with the computer, or quits; where there is no tray (GNOME without an extension) the browser
 * opens and the page's footer has "Quit". Started again while it runs, it opens the browser on the
 * running one. `--background` (the start with the computer) does not open the browser.
 */
object DesktopApp {
    /** A fixed port, so the redirect a user registers with Spotify & co. stays valid. */
    const val PORT = 8642

    /**
     * Where the data lives: the platform's per-user application data folder. On Windows the roaming
     * one: the MSI installs the program itself under %LOCALAPPDATA%\Trackhop.
     */
    fun dataDir(env: Map<String, String>, os: String = System.getProperty("os.name"), home: String = System.getProperty("user.home")): File = when {
        os.startsWith("Windows", ignoreCase = true) ->
            File(env["APPDATA"]?.takeIf { it.isNotBlank() } ?: "$home\\AppData\\Roaming", "Trackhop")
        os.startsWith("Mac", ignoreCase = true) -> File(home, "Library/Application Support/Trackhop")
        else -> File(env["XDG_DATA_HOME"]?.takeIf { it.isNotBlank() } ?: "$home/.local/share", "trackhop")
    }

    fun config(env: Map<String, String>): Config {
        // The system's language unless SONGPORT_LOCALE says otherwise.
        val withLocale = if (env["SONGPORT_LOCALE"].isNullOrBlank()) env + ("SONGPORT_LOCALE" to Locale.getDefault().toLanguageTag()) else env
        // 127.0.0.1 rather than localhost: Spotify accepts plain http only for the loopback address.
        return Config(withLocale - "SONGPORT_PASSWORD", dataDir(env).path, PORT, "127.0.0.1")
    }

    /** True when a Trackhop already answers on [baseUrl]. */
    fun isRunning(baseUrl: String): Boolean = runCatching {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()
        val res = client.send(HttpRequest.newBuilder(URI("$baseUrl/health")).timeout(Duration.ofSeconds(2)).GET().build(), HttpResponse.BodyHandlers.ofString())
        res.statusCode() == 200 && res.body().trim() == "ok"
    }.getOrDefault(false)

    fun openBrowser(url: String) {
        val viaAwt = runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI(url)); true
            } else false
        }.getOrDefault(false)
        if (viaAwt) return
        val os = System.getProperty("os.name")
        val cmd = when {
            os.startsWith("Windows", ignoreCase = true) -> listOf("rundll32", "url.dll,FileProtocolHandler", url)
            os.startsWith("Mac", ignoreCase = true) -> listOf("open", url)
            else -> listOf("xdg-open", url)
        }
        runCatching { ProcessBuilder(cmd).start() }.onFailure { Log.add("desktop", "could not open the browser: ${it.message}; open $url") }
    }

    /** True when this build carries SWT (Desktop's packages do; Docker and tests do not). */
    val swtAvailable: Boolean get() = runCatching { Class.forName("org.eclipse.swt.widgets.Display") }.isSuccess

    /** Asks the Trackhop already running on [baseUrl] to show its window; false if it did not answer. */
    fun askToShow(baseUrl: String): Boolean = runCatching {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()
        val req = HttpRequest.newBuilder(URI("$baseUrl/show")).timeout(Duration.ofSeconds(3)).header("Origin", baseUrl).POST(HttpRequest.BodyPublishers.noBody()).build()
        client.send(req, HttpResponse.BodyHandlers.discarding()).statusCode() in 200..399
    }.getOrDefault(false)

    /** Waits up to [ms] for a Trackhop to answer on [baseUrl] (another start of it, still starting). */
    fun waitUntilRunning(baseUrl: String, ms: Long): Boolean {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            if (isRunning(baseUrl)) return true
            Thread.sleep(500)
        }
        return false
    }

    private val held = java.util.Collections.synchronizedList(ArrayList<java.nio.channels.FileLock>())

    /**
     * Takes the data folder for this process (`trackhop.lock` in it, released by the system when the
     * process ends, even by a crash): false when another start holds it, such as the start with the
     * computer while the person clicks the icon. Before anything reads the folder, so the second one
     * never marks the first one's runs as cut short. A folder where no lock can be made (read-only,
     * a file system without locks): true, and the start goes on as before.
     */
    fun lockDataDir(dir: File): Boolean {
        val channel = runCatching {
            dir.mkdirs()
            java.nio.channels.FileChannel.open(File(dir, "trackhop.lock").toPath(), java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE)
        }.getOrElse { return true }
        val lock = try {
            channel.tryLock()
        } catch (e: java.nio.channels.OverlappingFileLockException) {
            null
        } catch (e: java.io.IOException) {
            runCatching { channel.close() }
            return true
        }
        if (lock == null) { runCatching { channel.close() }; return false }
        held += lock
        return true
    }

    /**
     * GNOME (Ubuntu's desktop), or any Wayland session: SWT finds a tray there, but without an
     * extension GNOME shows no icon, and a hidden window could not be brought back. Closing the window
     * then minimises it instead of hiding it.
     */
    fun trayMayBeInvisible(env: Map<String, String> = System.getenv(), os: String = System.getProperty("os.name")): Boolean =
        os.startsWith("Linux", ignoreCase = true) &&
            (env["XDG_SESSION_TYPE"].equals("wayland", ignoreCase = true) || env["XDG_CURRENT_DESKTOP"].orEmpty().contains("GNOME", ignoreCase = true))

    fun error(message: String) {
        Log.add("desktop", message)
        if (!GraphicsEnvironment.isHeadless()) runCatching { JOptionPane.showMessageDialog(null, message, "Trackhop", JOptionPane.ERROR_MESSAGE) }
    }
}

/**
 * Starting with the computer: the launcher that jpackage made (its path is in `jpackage.app-path`),
 * registered in the user's Run key on Windows or as an XDG autostart entry on Linux. Not offered
 * when running from a plain build (no launcher to register), nor from the Microsoft Store's package
 * (under WindowsApps), which only sees its own copy of the Run key: there Windows' own switch for
 * the package's startup task does it (Settings › Apps › Startup).
 */
object Autostart {
    private val launcher: String? get() = System.getProperty("jpackage.app-path")?.takeIf { File(it).exists() }
    private val windows get() = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
    private val linux get() = System.getProperty("os.name").startsWith("Linux", ignoreCase = true)
    private const val RUN_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private val desktopFile get() = File(System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.config"), "autostart/trackhop.desktop")

    val available: Boolean get() = launcher.let { it != null && !storePackage(it) } && (windows || linux)

    /** The launcher's path is inside an installed MSIX package (`…\WindowsApps\<package>\…`). */
    internal fun storePackage(path: String): Boolean = path.replace('/', '\\').contains("\\WindowsApps\\", ignoreCase = true)

    fun enabled(): Boolean = when {
        windows -> run("reg", "query", RUN_KEY, "/v", "Trackhop") == 0
        linux -> desktopFile.exists()
        else -> false
    }

    fun set(on: Boolean) {
        val exe = launcher ?: return
        when {
            windows -> if (on) run("reg", "add", RUN_KEY, "/v", "Trackhop", "/t", "REG_SZ", "/d", "\"$exe\" --background", "/f")
                else run("reg", "delete", RUN_KEY, "/v", "Trackhop", "/f")
            linux -> if (on) {
                desktopFile.parentFile.mkdirs()
                desktopFile.writeText("[Desktop Entry]\nType=Application\nName=Trackhop\nExec=\"$exe\" --background\nIcon=trackhop\nX-GNOME-Autostart-enabled=true\n")
            } else desktopFile.delete()
        }
    }

    private fun run(vararg cmd: String): Int = runCatching {
        ProcessBuilder(*cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor()
    }.getOrDefault(-1)
}

/**
 * The command line on Windows' PATH (the tray's "Use trackhop-cli in terminals"): the launcher's
 * folder in the user's own PATH (`HKCU\Environment`, no administrator), so `trackhop-cli` works in a
 * new terminal. For the .msi and the .zip; Scoop and Chocolatey have their own `trackhop`, and the
 * Store's package has its alias, so none of those offer it.
 */
object CommandLinePath {
    private const val KEY = "HKCU\\Environment"
    private val launcher: String? get() = System.getProperty("jpackage.app-path")?.takeIf { File(it).exists() }
    private val windows get() = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
    private val dir: String? get() = launcher?.let { File(it).parent }

    val available: Boolean get() = launcher.let { it != null && !Autostart.storePackage(it) && !managed(it) } && windows

    /** Under Scoop's or Chocolatey's folders: their own shim does it. */
    internal fun managed(path: String): Boolean = path.replace('/', '\\').let { it.contains("\\scoop\\", true) || it.contains("\\chocolatey\\", true) }

    /** The value of `reg query … /v Path`'s output ("    Path    REG_EXPAND_SZ    C:\a;C:\b"), or "". */
    internal fun parse(output: String): String =
        Regex("""^\s*Path\s+REG_(?:EXPAND_)?SZ\s*(.*?)\s*$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)).find(output)?.groupValues?.get(1).orEmpty()

    internal fun contains(path: String, dir: String): Boolean = path.split(';').any { it.trim().trimEnd('\\').equals(dir.trimEnd('\\'), ignoreCase = true) }

    /** [path] with [dir] added (once, at the end) or taken out. */
    internal fun with(path: String, dir: String, on: Boolean): String {
        val rest = path.split(';').filter { it.isNotBlank() && !it.trim().trimEnd('\\').equals(dir.trimEnd('\\'), ignoreCase = true) }
        return (if (on) rest + dir else rest).joinToString(";")
    }

    /**
     * The user's PATH from `reg query`'s [output] and [exit] code, or null when it was not read whole:
     * an error, no Path line, or a character that did not survive the reading (U+FFFD). Written back
     * from a bad reading, the PATH of a user named "Jérôme" lost its accented folders, or was replaced
     * by Trackhop's folder alone.
     */
    internal fun readable(output: String, exit: Int): String? {
        if (exit != 0 || '\uFFFD' in output) return null
        if (!Regex("""^\s*Path\s+REG_(?:EXPAND_)?SZ""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)).containsMatchIn(output)) return null
        return parse(output)
    }

    /** Read in UTF-8 (`chcp 65001` first): reg's own output follows the console's code page, not Java's. */
    private fun current(): String? {
        val p = runCatching { ProcessBuilder("cmd", "/c", "chcp 65001 >nul & reg query $KEY /v Path").redirectErrorStream(true).start() }.getOrNull() ?: return null
        val out = String(p.inputStream.readBytes(), Charsets.UTF_8)
        return readable(out, p.waitFor())
    }

    fun enabled(): Boolean = dir?.let { d -> current()?.let { contains(it, d) } } ?: false

    fun set(on: Boolean) {
        val d = dir ?: return
        val now = current() ?: return Log.add("desktop", "your PATH could not be read whole: left as it is (add ${d} to it by hand)")
        val updated = with(now, d, on)
        runCatching {
            ProcessBuilder("reg", "add", KEY, "/v", "Path", "/t", "REG_EXPAND_SZ", "/d", updated, "/f")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor()
        }
    }
}

fun main(args: Array<String>) {
    // A copy of Trackhop installing an update for the one that just quit (DesktopUpdater): only that.
    if (args.size == 2 && args[0] == "--update-helper") {
        System.setProperty("java.awt.headless", "true")
        exitProcess(DesktopUpdateHelper.main(args[1], serverVersion()))
    }
    val background = "--background" in args
    val config = DesktopApp.config(System.getenv())
    // Already running (a second click on the icon): show it and leave.
    if (DesktopApp.isRunning(config.baseUrl)) {
        if (!background && !DesktopApp.askToShow(config.baseUrl)) DesktopApp.openBrowser(config.baseUrl)
        return
    }
    // Another start of Trackhop is under way (the start with the computer and a click at once): it
    // answers in a moment; this one only shows it.
    if (!DesktopApp.lockDataDir(config.dataDir)) {
        // An update is being installed: its helper has the folder, and starts Trackhop itself when it is done.
        if (DesktopUpdater.helperRuns(DesktopUpdater.workDir(System.getenv(), DesktopInstalls.os(System.getProperty("os.name")), System.getProperty("user.home")))) return
        if (DesktopApp.waitUntilRunning(config.baseUrl, 60_000)) {
            if (!background && !DesktopApp.askToShow(config.baseUrl)) DesktopApp.openBrowser(config.baseUrl)
            return
        }
        DesktopApp.error("Trackhop is already starting, or another Trackhop uses ${config.dataDir}. Wait a moment and open it again.")
        exitProcess(1)
    }
    var tray: TrayIcon? = null
    var window: DesktopWindow? = null
    val quit = {
        DesktopUpdater.leaving()
        window?.quit()
        tray?.let { t -> runCatching { SystemTray.getSystemTray().remove(t) } }
        exitProcess(0)
    }
    // Opened by this Trackhop: through /unlock, as the owner's browser (LocalOwner).
    val show = { window?.showLater() ?: DesktopApp.openBrowser(LocalOwner.openUrl(config.baseUrl)) }
    // The Microsoft Store's package offers only the official connections, as the app's Play build does.
    val store = Autostart.storePackage(System.getProperty("jpackage.app-path").orEmpty())
    Updates.configure(
        config.dataDir, serverVersion(), Html.Edition.DESKTOP, System.getenv(),
        Updates.desktopUpdater(System.getProperty("jpackage.app-path").orEmpty(), System.getProperty("java.home").orEmpty(), System.getenv(), store),
    )
    Log.init(config.dataDir)
    // Its own updates, where no store or package manager brings them and this build has a key to check them with.
    DesktopUpdater.setUp(config.dataDir, serverVersion(), store, System.getenv())
    // "Update automatically": an update made ready earlier is installed now, instead of this start.
    if (DesktopUpdater.atStart(background)) exitProcess(0)
    val app = launch(config, Html.Edition.DESKTOP, onQuit = quit, onShow = show, officialOnly = store)
    try {
        app.web.start(config.port, loopbackOnly = true)
    } catch (e: BindException) {
        // A Trackhop that answers there after all (one with another data folder): show it, no error.
        if (DesktopApp.isRunning(config.baseUrl)) {
            if (!background && !DesktopApp.askToShow(config.baseUrl)) DesktopApp.openBrowser(config.baseUrl)
            exitProcess(0)
        }
        DesktopApp.error("Trackhop could not start: port ${config.port} is used by another program. Close it, or set SONGPORT_PORT to another port.")
        exitProcess(1)
    }
    app.started(warnNoPassword = false)
    // Its sign of life for an update's helper, then the updates' minute (DesktopUpdater).
    DesktopUpdater.quit = quit
    DesktopUpdater.shown = { window?.visible() == true }
    DesktopUpdater.watch(config.baseUrl)
    // Its own window where the package carries SWT and the system has a web engine; else the browser.
    if (DesktopApp.swtAvailable && !GraphicsEnvironment.isHeadless()) {
        val w = runCatching { DesktopWindow(config.baseUrl) }.onFailure { Log.add("desktop", "no window: ${it.message}") }.getOrNull()
        if (w != null) {
            window = w
            val hasTray = w.installTray()
            if ((!background || !hasTray) && !w.show()) DesktopApp.openBrowser(LocalOwner.openUrl(config.baseUrl))
            w.run()
            return
        }
    }
    tray = installTray(config.baseUrl, quit)
    if (!background || tray == null) DesktopApp.openBrowser(LocalOwner.openUrl(config.baseUrl))
}

/** The tray icon and its menu, or null where the desktop has no tray. */
private fun installTray(url: String, quit: () -> Unit): TrayIcon? {
    if (GraphicsEnvironment.isHeadless() || !SystemTray.isSupported()) return null
    return runCatching {
        val image = DesktopApp::class.java.getResourceAsStream("/desktop/tray.png")!!.use { ImageIO.read(it) }
        val menu = PopupMenu()
        menu.add(MenuItem("Open Trackhop").apply { addActionListener { DesktopApp.openBrowser(LocalOwner.openUrl(url)) } })
        if (Autostart.available) {
            menu.add(CheckboxMenuItem("Start with the computer", Autostart.enabled()).apply {
                addItemListener { Autostart.set(state) }
            })
        }
        if (CommandLinePath.available) {
            menu.add(CheckboxMenuItem("Use trackhop-cli in terminals", CommandLinePath.enabled()).apply {
                addItemListener { CommandLinePath.set(state) }
            })
        }
        menu.addSeparator()
        menu.add(MenuItem("Quit Trackhop").apply { addActionListener { quit() } })
        TrayIcon(image, "Trackhop", menu).apply {
            isImageAutoSize = true
            addActionListener { DesktopApp.openBrowser(LocalOwner.openUrl(url)) }
            SystemTray.getSystemTray().add(this)
        }
    }.onFailure { Log.add("desktop", "no tray icon: ${it.message}") }.getOrNull()
}
