package com.xlollx.songport.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * The browser container's own program (the `browser` image, server/Dockerfile): it starts Chromium on
 * a virtual display when Trackhop asks, one at a time, and passes the bytes along. It understands
 * none of them, keeps none and logs none. One port, for Trackhop alone: every connection says a key
 * first, and the first key ever said is the only one taken from then on (kept beside the profiles).
 *
 * A connection is one thing: a line of JSON that says what ("op"), a line of answer, then the bytes of
 * the display ("window", or "display" beside a "driven" that is shown), of the browser's pipe ("read", "driven"), or of one of the browser's own
 * connections, which leave through Trackhop's gate ("gate": the container itself needs no network).
 */
internal class BrowserAgent(
    private val launcher: BrowserLauncher,
    private val home: File,
    /** The virtual display's program and what goes before its arguments. */
    private val displayServer: List<String>,
    private val givenKey: String? = null,
    private val displayEnvironment: Map<String, String> = emptyMap(),
    private val log: (String) -> Unit = ::println,
) : AutoCloseable {
    private val turn = Semaphore(1, true)
    /** Trackhop's connections waiting to carry one of the browser's, by the opening they were made for: never another person's. */
    private val gates = java.util.concurrent.ConcurrentHashMap<String, LinkedBlockingQueue<Socket>>()
    /** The opening whose browser runs now. */
    @Volatile private var opening: String? = null
    /** The picture of a browser that is driven and looked at ("driven" with "show"), for the connection that asks for it ("display"). */
    private val displays = java.util.concurrent.ConcurrentHashMap<String, Display>()
    @Volatile private var running: Process? = null
    private lateinit var door: ServerSocket
    private lateinit var way: ServerSocket
    private var number = 90

    val port: Int get() = door.localPort
    /** Chromium does not start without its sandbox unless it is told to: what it was told is how it is. */
    val sandboxed: Boolean = "--no-sandbox" !in launcher.extra
    /** The pages of the browser open now are in a process space of their own: its sandbox, seen from outside. */
    internal fun walled(): Boolean = running?.descendants()?.toList().orEmpty().any { p ->
        runCatching { File("/proc/${p.pid()}/status").readLines().first { it.startsWith("NSpid:") }.split(Regex("\\s+")).size > 2 }.getOrDefault(false)
    }

    fun start(bind: InetAddress?, port: Int): BrowserAgent {
        home.mkdirs()
        door = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(bind ?: InetAddress.getByName("0.0.0.0"), port), 32) }
        // The browser's way out: only it, in here, can reach this one.
        way = ServerSocket(0, 64, InetAddress.getLoopbackAddress())
        listen("browser-agent", door) { c -> if (!serve(c)) runCatching { c.close() } }
        listen("browser-way", way) { c -> c.use { leave(it) } }
        return this
    }

    private fun listen(name: String, socket: ServerSocket, serve: (Socket) -> Unit) = Thread({
        val busy = Semaphore(MAX_CONNECTIONS)
        while (!socket.isClosed) {
            val c = try { socket.accept() } catch (_: Exception) { break }
            if (!busy.tryAcquire()) { runCatching { c.close() }; continue }
            Thread({ try { serve(c) } catch (_: Exception) { runCatching { c.close() } } finally { busy.release() } }, name).apply { isDaemon = true }.start()
        }
    }, name).apply { isDaemon = true }.start()

    /** Taken: the key given at the start, else the first one ever said, kept in [home]. */
    private fun knows(key: String): Boolean = synchronized(this) {
        if (key.length < 32) return false
        val sum = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        val expected = if (givenKey != null) MessageDigest.getInstance("SHA-256").digest(givenKey.toByteArray()) else {
            val f = File(home, "trackhop.key")
            if (!f.exists()) f.writeBytes(sum)
            f.readBytes()
        }
        MessageDigest.isEqual(expected, sum)
    }

    /** True when the connection stays, waiting for the browser ("gate"); else it is done with. */
    private fun serve(c: Socket): Boolean {
        c.soTimeout = 10_000
        c.tcpNoDelay = true
        val input = c.getInputStream().buffered()
        val output = c.getOutputStream()
        val ask = runCatching { Json.parseToJsonElement(line(input) ?: return false).jsonObject }.getOrNull() ?: return false
        if (!knows(ask.text("key").orEmpty())) { Thread.sleep(500); say(output, "error" to "key"); return false }
        c.soTimeout = 0
        val op = ask.text("op").orEmpty()
        // A profile without a name would be the folder of them all.
        if (op in PROFILED && ask.text("profile")?.matches(PROFILE) != true) { say(output, "error" to "profile"); return false }
        when (op) {
            "hello" -> say(output, "ok" to true, "version" to version(), "sandbox" to sandboxed)
            "forget" -> {
                // The browser that was in it may still be writing its last files.
                if (!turn.tryAcquire(WAIT_S, TimeUnit.SECONDS)) { say(output, "error" to "busy"); return false }
                val gone = try { launcher.forget(ask.text("profile")!!) } finally { turn.release() }
                if (!gone) say(output, "error" to "forget") else say(output, "ok" to true)
            }
            "gate" -> {
                val of = ask.text("opening")?.takeIf { it.length in 16..64 } ?: run { say(output, "error" to "opening"); return false }
                if (gates.size >= MAX_OPENINGS && !gates.containsKey(of)) { say(output, "error" to "busy"); return false }
                say(output, "ok" to true)
                gates.getOrPut(of) { LinkedBlockingQueue() }.add(c)
                return true
            }
            "display" -> {
                val d = ask.text("opening")?.let { displays[it] } ?: run { say(output, "error" to "opening"); return false }
                d.connect().use { s -> say(output, "ok" to true); both(input, output, s.first, s.second) }
            }
            "window", "read", "driven" -> {
                val of = ask.text("opening")
                try {
                    if (!turn.tryAcquire(WAIT_S, TimeUnit.SECONDS)) { say(output, "error" to "busy"); return false }
                    try { opening = of; browser(op, ask, c, input, output) } finally { opening = null; turn.release() }
                } finally { of?.let { gates.remove(it)?.forEach { g -> runCatching { g.close() } } } }
            }
            else -> say(output, "error" to "op")
        }
        return false
    }

    private fun browser(op: String, ask: JsonObject, c: Socket, input: InputStream, output: OutputStream) {
        val profile = ask.text("profile")!!
        val start = WindowStart(
            ask.text("url")?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: "about:blank",
            ask.int("width").coerceIn(500, 1920), ask.int("height").coerceIn(400, 1600), ask.int("scale").coerceIn(1, 2),
            ask.text("language")?.takeIf { Regex("[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*").matches(it) }, ask.text("timeZone")?.takeIf { it in java.time.ZoneId.getAvailableZoneIds() },
        )
        var display: Display? = null
        try {
            if (op != "read") display = Display(start.width * start.scale, start.height * start.scale)
            val mode = when (op) { "window" -> BrowserLauncher.Mode.WINDOW; "read" -> BrowserLauncher.Mode.READ; else -> BrowserLauncher.Mode.DRIVEN }
            val process = launcher.start(mode, profile, start.takeIf { op != "read" }, "http://127.0.0.1:${way.localPort}".takeIf { op != "read" }, display?.name)
            // Closed by its user, or ended by itself: the connection ends too, and Trackhop knows.
            running = process
            process.onExit().thenRun { Thread.sleep(300); runCatching { c.close() } }
            val shown = ask.text("opening")?.takeIf { op == "driven" && ask.flag("show") == true }
            try {
                if (shown != null) displays[shown] = display!!
                say(output, "ok" to true)
                if (display != null && mode == BrowserLauncher.Mode.WINDOW) display.connect().use { s -> both(input, output, s.first, s.second) }
                else both(input, output, process.inputStream, process.outputStream)
            } finally { launcher.close(process, asked = mode != BrowserLauncher.Mode.WINDOW); running = null; shown?.let { displays.remove(it) } }
        } catch (e: Exception) {
            log("browser: ${e.javaClass.simpleName}")
            runCatching { say(output, "error" to "start") }
        } finally { display?.close() }
    }

    /** Bytes both ways until either side ends; [output]'s side is closed when [from] has no more to say. */
    private fun both(input: InputStream, output: OutputStream, from: InputStream, to: OutputStream) {
        Thread({ runCatching { HttpHead.copy(from, output) }; runCatching { output.close() } }, "browser-relay").apply { isDaemon = true }.start()
        runCatching { HttpHead.copy(input, to) }
    }

    /** One connection of the browser, carried by one of Trackhop's; refused when none comes. */
    private fun leave(c: Socket) {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            val waiting = gates[opening ?: return]
            val g = waiting?.poll(2, TimeUnit.SECONDS) ?: run { if (waiting == null) Thread.sleep(100); null } ?: continue
            // Asked and answered: one left behind by an opening that is over does not answer.
            val there = runCatching { g.soTimeout = 3_000; g.getOutputStream().write(1); g.getOutputStream().flush(); (g.getInputStream().read() == 1).also { g.soTimeout = 0 } }.getOrDefault(false)
            if (!there) { runCatching { g.close() }; continue }
            try { both(c.getInputStream(), c.getOutputStream(), g.getInputStream(), g.getOutputStream()) } finally { runCatching { g.close() } }
            return
        }
    }

    /** The virtual display: its picture on a socket file, no port, no clipboard, no other program on it. */
    private inner class Display(width: Int, height: Int) : AutoCloseable {
        private val file = File(home, "display").apply { mkdirs() }.let { File(it, "d${System.nanoTime().toString(36)}") }
        val name: String
        private val process: Process

        init {
            // A number whose last display has not left its lock behind.
            do { number = if (number > 190) 90 else number + 1 } while (File("/tmp/.X$number-lock").exists())
            name = ":$number"
            val command = displayServer + listOf(name, "-geometry", "${width}x$height", "-depth", "24", "-rfbunixpath", file.path, "-rfbunixmode", "0600", "-rfbport", "-1", "-SecurityTypes", "None",
                "-SendCutText=0", "-AcceptCutText=0", "-SendPrimary=0", "-SetPrimary=0", "-AcceptSetDesktopSize=0", "-nolisten", "tcp", "-nolisten", "local")
            process = ProcessBuilder(command).apply { environment().putAll(displayEnvironment) }.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            val deadline = System.currentTimeMillis() + 15_000
            while (!file.exists()) {
                if (!process.isAlive || System.currentTimeMillis() > deadline) { close(); throw IllegalStateException("no display") }
                Thread.sleep(50)
            }
            keyboard()
        }

        /** Room for the letters of other alphabets; a display that keeps its own keyboard still has the American one's. */
        private fun keyboard() = runCatching {
            val map = File(home, "display/keys.xkb")
            map.writeBytes(BrowserAgent::class.java.getResourceAsStream("/browser/keys.xkb")!!.use { it.readBytes() })
            ProcessBuilder("xkbcomp", "-w", "0", map.path, name).apply { environment().putAll(displayEnvironment) }.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor(5, TimeUnit.SECONDS)
        }

        fun connect(): Pipes {
            val ch = SocketChannel.open(StandardProtocolFamily.UNIX).also { it.connect(UnixDomainSocketAddress.of(file.toPath())) }
            return Pipes(ch)
        }

        override fun close() {
            process.destroy()
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly()
            file.delete()
        }
    }

    /** A socket file's two directions as streams: the JDK's own block each other when read and written at once. */
    private class Pipes(private val ch: SocketChannel) : AutoCloseable {
        val first: InputStream = object : InputStream() {
            override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xff }
            override fun read(b: ByteArray, off: Int, len: Int): Int = ch.read(ByteBuffer.wrap(b, off, len))
        }
        val second: OutputStream = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) { val buf = ByteBuffer.wrap(b, off, len); while (buf.hasRemaining()) ch.write(buf) }
        }
        override fun close() { runCatching { ch.close() } }
    }

    /** "Chromium 158.0.8127.88", asked once per start of the container: an update is a new container. */
    private val versionText: String? by lazy {
        runCatching {
            val p = ProcessBuilder(launcher.exe.path, "--version").redirectError(ProcessBuilder.Redirect.DISCARD).start()
            p.inputStream.bufferedReader().readText().trim().take(80).takeIf { p.waitFor(10, TimeUnit.SECONDS) && it.isNotEmpty() }
        }.getOrNull()
    }
    private fun version(): String? = versionText

    /** The container stops: a browser still open is closed as its user would, so its profile is whole. */
    override fun close() {
        runCatching { door.close() }; runCatching { way.close() }
        running?.let { launcher.close(it, waitSeconds = 5) }
    }

    companion object {
        private const val MAX_CONNECTIONS = 200
        private const val MAX_OPENINGS = 16
        /** How long an opening waits for the one before it to end. */
        private const val WAIT_S = 20L
        const val PORT = 9333
        private val PROFILED = setOf("window", "read", "driven", "forget")
        private val PROFILE = Regex("[A-Za-z0-9_-]{1,64}")

        fun line(input: InputStream, max: Int = 16 * 1024): String? {
            val b = java.io.ByteArrayOutputStream()
            while (true) { val c = input.read(); if (c < 0 || b.size() > max) return null; if (c == '\n'.code) return b.toString(Charsets.UTF_8); b.write(c) }
        }

        fun say(output: OutputStream, vararg pairs: Pair<String, Any?>) { output.write((jsonOf(*pairs).toString() + "\n").toByteArray()); output.flush() }

        private fun JsonObject.int(key: String): Int = (this[key] as? JsonPrimitive)?.intOrNull ?: 0

        /**
         * What a container asks of the command line. A container's /dev/shm is 64 MB and Chromium fails on a
         * big page there: its files go to /tmp. Chromium's own sandbox needs namespaces of its own, which
         * Docker's default rules refuse (seen with Docker 29): used where they are there; where they are not
         * the container is the only wall, and that is said ([sandboxLine], the connector's page).
         */
        private fun own(): List<String> = listOf("--disable-dev-shm-usage", "--disable-breakpad") + if (namespaces()) emptyList() else listOf("--no-sandbox")
        private fun namespaces(): Boolean = runCatching {
            ProcessBuilder("unshare", "--user", "--pid", "--fork", "true").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().let { it.waitFor(5, TimeUnit.SECONDS) && it.exitValue() == 0 }
        }.getOrDefault(false)

        internal fun sandboxLine(on: Boolean): String =
            if (on) "Chromium's own sandbox: on."
            else "Chromium's own sandbox: OFF, because this container's rules refuse it. A page that gets out of the browser is in this container. How to turn it on: https://trackhop.org/guide/docker#chromiums-own-sandbox"

        /**
         * `trackhop-entrypoint browser check`: a window opened here on an empty page of ours, its picture, its
         * closed profile read, then all of it gone. Null when it works, else what did not. Asks nothing of the network.
         */
        internal fun check(launcher: BrowserLauncher, home: File, displayServer: List<String>, say: (String) -> Unit = ::println): String? {
            val key = java.math.BigInteger(256, java.security.SecureRandom()).toString(36).padStart(50, '0')
            return BrowserAgent(launcher, home, displayServer, key, log = say).start(InetAddress.getLoopbackAddress(), 0).use { agent ->
                val place = RemoteBrowser("127.0.0.1:${agent.port}", key)
                val profile = "check"
                try {
                    place.startPage(null).use { first ->
                        place.window(profile, WindowStart(first.url, 1000, 700)).use { w ->
                            val end = System.currentTimeMillis() + 30_000
                            var who: BrowserIdentity? = null
                            while (who == null && w.open && System.currentTimeMillis() < end) who = first.identity(300)
                            if (who == null) return if (w.open) "the browser opened no page" else "the browser left at once"
                            if (w.display?.next(0, 10_000) == null) return "the display showed nothing"
                            say("The browser says it is: ${who.userAgent}")
                            if (agent.sandboxed && !agent.walled()) return "its sandbox should be on and is not"
                            say(sandboxLine(agent.sandboxed))
                        }
                    }
                    place.read(profile).use { it.cookies() }
                    null
                } catch (e: BrowserException) { e.message } finally { runCatching { place.forget(profile) } }
            }
        }

        /** The container's start (server/Dockerfile, `trackhop-browser`). */
        @JvmStatic
        fun main(args: Array<String>) {
            val env = System.getenv()
            val home = File(env["TRACKHOP_BROWSER_DATA"] ?: "/browser")
            val exe = File(env["TRACKHOP_BROWSER"] ?: "/usr/bin/chromium")
            val display = env["TRACKHOP_BROWSER_DISPLAY"] ?: "/usr/bin/Xtigervnc"
            if (!exe.isFile || !File(display).isFile) { println("This image has no browser: use ghcr.io/xlollx/trackhop:browser"); exitProcess(1) }
            val launcher = BrowserLauncher(exe, File(home, "profiles"), extra = own() + env["TRACKHOP_BROWSER_ARGS"]?.split(' ')?.filter { it.isNotBlank() }.orEmpty(), environment = mapOf("HOME" to home.path))
            if (args.firstOrNull() == "check") {
                val problem = check(launcher, home, listOf(display))
                println(if (problem == null) "The browser works here." else "The browser does not work here: $problem")
                exitProcess(if (problem == null) 0 else 1)
            }
            val agent = BrowserAgent(launcher, home, listOf(display), env["TRACKHOP_BROWSER_KEY"]?.trim()?.takeIf { it.isNotEmpty() })
                .start(env["TRACKHOP_BROWSER_BIND"]?.let { InetAddress.getByName(it) }, env["TRACKHOP_BROWSER_PORT"]?.toIntOrNull() ?: PORT)
            println("Trackhop browser: ready on port ${agent.port}, ${agent.version() ?: "version unknown"}. It starts a browser only when Trackhop asks.")
            println(sandboxLine(agent.sandboxed))
            Runtime.getRuntime().addShutdownHook(Thread { agent.close() })
            Thread.currentThread().join()
        }
    }
}

/** Trackhop's side of the browser container at [address] ("trackhop-browser:9333"). */
internal class RemoteBrowser(address: String, private val key: String, private val gate: ((() -> StartPage?) -> BrowserGate)? = null) : BrowserPlace {
    private val host = address.removePrefix("tcp://").substringBeforeLast(':', address).trim('[', ']')
    private val port = address.substringAfterLast(':', "").toIntOrNull() ?: BrowserAgent.PORT
    override val name: String get() = "browser container"
    override val shown: Boolean get() = true

    /** The page the window opening now starts from; one at a time, as the browser. */
    @Volatile private var starting: StartPage? = null

    private class Line(val socket: Socket, val input: InputStream, val output: OutputStream, val answer: JsonObject)

    private fun ask(op: String, vararg more: Pair<String, Any?>, timeoutMs: Int = 45_000): Line {
        val s = Socket(java.net.Proxy.NO_PROXY)
        try {
            s.connect(InetSocketAddress(host, port), 5_000)
            s.tcpNoDelay = true
            s.soTimeout = timeoutMs
            BrowserAgent.say(s.getOutputStream(), "key" to key, "op" to op, *more)
            val input = s.getInputStream().buffered(1 shl 16)
            val answer = Json.parseToJsonElement(BrowserAgent.line(input) ?: throw java.io.IOException("no answer")).jsonObject
            if ((answer["ok"] as? JsonPrimitive)?.booleanOrNull != true) {
                val why = (answer["error"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                throw BrowserException(when (why) { "busy" -> "browser_error_busy"; "key" -> "browser_error_key"; else -> "browser_error_start" }, "the browser container: $why")
            }
            s.soTimeout = 0
            return Line(s, input, s.getOutputStream(), answer)
        } catch (e: BrowserException) { runCatching { s.close() }; throw e
        } catch (e: Exception) { runCatching { s.close() }; throw BrowserException("browser_error_container", "the browser container does not answer (${e.javaClass.simpleName})") }
    }

    override fun version(): String? = hello()?.text("version")
    @Volatile override var sandboxed: Boolean? = null
        private set
    private fun hello(): JsonObject? = runCatching { ask("hello", timeoutMs = 12_000).let { l -> l.socket.close(); l.answer.also { sandboxed = it.flag("sandbox") } } }.getOrNull()

    /** At Trackhop's start: the container learns whose it is now, not at the first sign-in, and the log says how it is. */
    fun greet(log: (String) -> Unit) {
        Thread({
            repeat(20) {
                hello()?.let { h -> log("browser container: ${h.text("version") ?: "version unknown"}. ${if (h.flag("sandbox") == false) BrowserAgent.sandboxLine(false) else BrowserAgent.sandboxLine(true)}"); return@Thread }
                Thread.sleep(3_000)
            }
            log("the browser container does not answer: is it running?")
        }, "browser-greet").apply { isDaemon = true }.start()
    }

    private fun told(profile: String, start: WindowStart) = arrayOf<Pair<String, Any?>>(
        "profile" to profile, "url" to start.url, "width" to start.width.takeIf { it > 0 }.let { it ?: 1280 }, "height" to start.height.takeIf { it > 0 }.let { it ?: 800 },
        "scale" to start.scale, "language" to start.language, "timeZone" to start.timeZone,
    )

    override fun window(profile: String, start: WindowStart): PlainWindow {
        BrowserLocks.makeRoom()
        val gates = Gates()
        try {
            val l = ask("window", "opening" to gates.opening, *told(profile, start))
            val rfb = Rfb(l.input, l.output) { runCatching { l.socket.close() }; gates.close() }
            try { rfb.open() } catch (e: Exception) { rfb.close(); throw BrowserException("browser_error_start", "the display did not answer") }
            return object : PlainWindow {
                override val open: Boolean get() = !rfb.closed
                override val display: Rfb get() = rfb
                override fun close() = rfb.close()
            }
        } catch (e: Exception) { gates.close(); throw e }
    }

    override fun read(profile: String): BrowserSession {
        BrowserLocks.makeRoom()
        val l = ask("read", "profile" to profile)
        return BrowserSession(Cdp.pipe(l.input, l.output) { runCatching { l.socket.close() } }) {}
    }

    override fun driven(profile: String, start: WindowStart): BrowserSession = drive(profile, start, show = false).browser
    override fun guided(profile: String, start: WindowStart): GuidedWindow = drive(profile, start, show = true)

    private fun drive(profile: String, start: WindowStart, show: Boolean): GuidedWindow {
        BrowserLocks.makeRoom()
        val gates = Gates()
        try {
            val l = ask("driven", "opening" to gates.opening, "show" to show, *told(profile, start))
            val b = BrowserSession(Cdp.pipe(l.input, l.output) { runCatching { l.socket.close() }; gates.close() }) {}
            if (!show) return GuidedWindow(b, null)
            try {
                val d = ask("display", "opening" to gates.opening)
                return GuidedWindow(b, Rfb(d.input, d.output) { runCatching { d.socket.close() } }.also { it.open() })
            } catch (e: Exception) { b.close(); throw e }
        } catch (e: Exception) { gates.close(); throw e }
    }

    override fun forget(profile: String) { ask("forget", "profile" to profile).socket.close() }

    override fun startPage(next: String?): StartPage = StartPage(next).also { starting = it }

    /** The browser's connections, carried to the gate here for as long as one window is open: a few always wait. */
    private inner class Gates : AutoCloseable {
        val opening: String = java.math.BigInteger(160, java.security.SecureRandom()).toString(36).padStart(31, '0')
        private val rule = (gate ?: ::defaultGate).invoke { starting }
        private val open = java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()
        @Volatile private var over = false

        init { repeat(WAITING) { more() } }

        private fun more() {
            if (over) return
            Thread({
                val l = runCatching { ask("gate", "opening" to opening) }.getOrNull() ?: return@Thread
                open += l.socket
                if (over) { runCatching { l.socket.close() }; return@Thread }
                try {
                    val used = l.input.read() == 1
                    if (!over) more()
                    if (used) { l.output.write(1); l.output.flush(); rule.serve(l.input, l.output) }
                } catch (_: Exception) {
                } finally { open -= l.socket; runCatching { l.socket.close() } }
            }, "browser-gate").apply { isDaemon = true }.start()
        }

        override fun close() { over = true; open.forEach { runCatching { it.close() } } }
    }

    companion object {
        private const val WAITING = 8
        /** Trackhop's own names: no page shown in the browser gets to them, whatever they point to. */
        @Volatile var ownNames: Set<String> = emptySet()
        private fun defaultGate(start: () -> StartPage?) = BrowserGate(ownNames, start)

        /** The key the container knows this Trackhop by: the one given, else one made once and kept in the data folder. */
        fun keyIn(dataDir: File, given: String?): String = given?.trim()?.takeIf { it.isNotEmpty() } ?: run {
            val f = File(dataDir, "browser.key")
            runCatching { f.readText().trim() }.getOrNull()?.takeIf { it.length >= 32 } ?: java.math.BigInteger(256, java.security.SecureRandom()).toString(36).padStart(50, '0').also { writePrivate(f, it) }
        }
    }
}
