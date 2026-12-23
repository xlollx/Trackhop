package com.xlollx.songport.server

import org.eclipse.swt.SWT
import org.eclipse.swt.browser.Browser
import org.eclipse.swt.browser.BrowserFunction
import org.eclipse.swt.browser.LocationAdapter
import org.eclipse.swt.browser.LocationEvent
import org.eclipse.swt.browser.ProgressAdapter
import org.eclipse.swt.browser.ProgressEvent
import org.eclipse.swt.graphics.Image
import org.eclipse.swt.layout.FillLayout
import org.eclipse.swt.widgets.Display
import org.eclipse.swt.widgets.Menu
import org.eclipse.swt.widgets.MenuItem
import org.eclipse.swt.widgets.Shell
import org.eclipse.swt.widgets.TrayItem
import kotlin.system.exitProcess

/**
 * Trackhop Desktop's own window: the pages in a window of their own (SWT's Browser on the system's
 * web engine: Edge's WebView2 on Windows, WebKitGTK on Linux), with Trackhop's icon in the taskbar
 * and in the tray. Closing the window leaves Trackhop running in the tray, where it keeps the
 * scheduled syncs; where there is no tray, closing it quits. Links to other sites open in the
 * system's browser. Runs on the main thread until Trackhop quits.
 *
 * Only Desktop loads this class, and only when the SWT jar is there (package.sh adds it): Docker and
 * a plain build fall back to the system's browser.
 */
class DesktopWindow(private val url: String) {
    private val display = Display.getDefault().also { Display.setAppName("Trackhop") }
    private val icon = DesktopWindow::class.java.getResourceAsStream("/desktop/tray.png")?.use { Image(display, it) }
    private var shell: Shell? = null
    private var tray: TrayItem? = null

    /** Shows the window (made on first use); false when the system has no usable web engine. */
    fun show(): Boolean {
        shell?.takeIf { !it.isDisposed }?.let { it.isVisible = true; it.minimized = false; it.forceActive(); return true }
        val s = Shell(display)
        s.text = "Trackhop"
        icon?.let { s.image = it }
        s.layout = FillLayout()
        val browser = try {
            Browser(s, if (windows) SWT.EDGE else SWT.NONE)
        } catch (e: Throwable) {
            Log.add("desktop", "no web engine for a window (${e.message}): using the browser")
            s.dispose()
            return false
        }
        browser.addLocationListener(object : LocationAdapter() {
            override fun changing(event: LocationEvent) {
                // A sign-in leaves for the service and comes back to /callback: that stays here. A
                // link the page marks as external (see Html: data-external) goes to the browser.
                if (event.location.startsWith("trackhop-external:")) {
                    event.doit = false
                    DesktopApp.openBrowser(event.location.removePrefix("trackhop-external:"))
                }
            }
        })
        if (windows) followTitleBar(s, browser)
        browser.addOpenWindowListener { event ->
            // target=_blank: the system's browser gets it, through a browser that is never shown.
            val probe = Browser(Shell(display), if (windows) SWT.EDGE else SWT.NONE)
            probe.addLocationListener(object : LocationAdapter() {
                override fun changing(e: LocationEvent) {
                    e.doit = false
                    DesktopApp.openBrowser(e.location)
                    display.asyncExec { probe.shell.dispose() }
                }
            })
            event.browser = probe
        }
        s.addListener(SWT.Close) { event ->
            when {
                tray == null -> quit()
                // GNOME: the tray icon may not show; minimised, the window stays in the dock to come back to.
                DesktopApp.trayMayBeInvisible() -> { event.doit = false; s.minimized = true }
                else -> { event.doit = false; s.isVisible = false }
            }
        }
        // Through /unlock: this window is the owner's (LocalOwner), unlike other programs on 127.0.0.1.
        browser.url = LocalOwner.openUrl(url)
        s.setSize(1180, 820)
        s.open()
        shell = s
        return true
    }

    /**
     * Windows: the title bar in the colour of the page's own bar ([TitleBar]), on every page it loads
     * and when the theme changes. Never a reason not to show the window: where Windows or SWT says no,
     * the bar stays as Windows draws it.
     */
    private fun followTitleBar(s: Shell, browser: Browser) {
        try {
            object : BrowserFunction(browser, "trackhopTitleBar") {
                override fun function(arguments: Array<out Any?>?): Any? {
                    (arguments?.firstOrNull() as? String)?.let { TitleBar.colors(it) }?.let { paintTitleBar(s, it) }
                    return null
                }
            }
            browser.addProgressListener(object : ProgressAdapter() {
                override fun completed(event: ProgressEvent) { runCatching { browser.execute(TitleBar.SCRIPT) } }
            })
        } catch (t: Throwable) {
            logLater("title bar: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private var titleBarFailed = false
    private val titleBarRefused = HashSet<Int>()

    /**
     * DWM's attributes on [s], each on its own (through SWT's own binding of DwmSetWindowAttribute, whose
     * boolean is the call's HRESULT, so true when Windows refused). A refusal is expected where an attribute
     * is not that Windows' (19 on newer ones, the colours on Windows 10): written down once per attribute,
     * and the others are still set. Logged off the window's thread: the log writes a file.
     */
    private fun paintTitleBar(s: Shell, c: TitleBar.Colors) {
        if (titleBarFailed || s.isDisposed) return
        try {
            val hwnd = s.javaClass.getField("handle").getLong(s)
            val os = Class.forName("org.eclipse.swt.internal.win32.OS")
            val set = os.getMethod("DwmSetWindowAttribute", java.lang.Long.TYPE, Integer.TYPE, IntArray::class.java, Integer.TYPE)
            fun attr(name: Int, value: Int) {
                val refused = set.invoke(null, hwnd, name, intArrayOf(value), 4) == true
                if (refused && titleBarRefused.add(name)) logLater("title bar: Windows refused attribute $name (expected where this Windows has no such attribute)")
            }
            val dark = if (c.dark) 1 else 0
            attr(TitleBar.DARK_MODE, dark)
            attr(TitleBar.DARK_MODE_OLD, dark)
            attr(TitleBar.CAPTION_COLOR, c.caption)
            attr(TitleBar.TEXT_COLOR, c.text)
        } catch (t: Throwable) {
            titleBarFailed = true
            logLater("title bar: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun logLater(message: String) = Thread { Log.add("desktop", message) }.apply { isDaemon = true }.start()

    /** The tray icon and its menu; false where the desktop has none. */
    fun installTray(): Boolean {
        val bar = display.systemTray ?: return false
        val item = TrayItem(bar, SWT.NONE)
        item.toolTipText = "Trackhop"
        icon?.let { item.image = it }
        val menu = Menu(Shell(display), SWT.POP_UP)
        fun entry(text: String, style: Int = SWT.PUSH, action: (MenuItem) -> Unit) =
            MenuItem(menu, style).apply { this.text = text; addListener(SWT.Selection) { action(this) } }
        entry("Open Trackhop") { if (!show()) DesktopApp.openBrowser(LocalOwner.openUrl(url)) }
        entry("Open in the browser") { DesktopApp.openBrowser(LocalOwner.openUrl(url)) }
        if (Autostart.available) entry("Start with the computer", SWT.CHECK) { Autostart.set(it.selection) }.selection = Autostart.enabled()
        if (CommandLinePath.available) entry("Use trackhop-cli in terminals", SWT.CHECK) { CommandLinePath.set(it.selection) }.selection = CommandLinePath.enabled()
        MenuItem(menu, SWT.SEPARATOR)
        entry("Quit Trackhop") { quit() }
        item.addListener(SWT.MenuDetect) { menu.isVisible = true }
        item.addListener(SWT.DefaultSelection) { if (!show()) DesktopApp.openBrowser(LocalOwner.openUrl(url)) }
        item.addListener(SWT.Selection) { if (!windows) if (!show()) DesktopApp.openBrowser(LocalOwner.openUrl(url)) }
        tray = item
        return true
    }

    /** True while the window is on screen (not only in the tray, not minimised): asked from another thread. */
    fun visible(): Boolean = runCatching {
        var v = false
        display.syncExec { v = shell?.let { !it.isDisposed && it.isVisible && !it.minimized } == true }
        v
    }.getOrDefault(false)

    /** [show] from any thread (a second start asking the running one). */
    fun showLater() = display.asyncExec { if (!show()) DesktopApp.openBrowser(LocalOwner.openUrl(url)) }

    /** The event loop, until Trackhop quits. */
    fun run() {
        while (!display.isDisposed) {
            // An error of a listener (SWT, the web engine) is written down and the loop goes on: ending
            // it left the server running with a dead tray icon and no window to bring back.
            try {
                if (!display.readAndDispatch()) display.sleep()
            } catch (t: Throwable) {
                Log.add("desktop", "window: ${t.javaClass.simpleName}: ${t.message}")
            }
        }
    }

    /** Called from any thread (the page's Quit button). */
    fun quit() {
        runCatching { display.asyncExec { tray?.dispose(); display.dispose() } }
        exitProcess(0)
    }


    private companion object {
        val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
    }
}
