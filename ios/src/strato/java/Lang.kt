package java.lang

import com.xlollx.songport.ios.daScrivere
import kotlin.math.pow
import kotlin.time.TimeSource

object System {
    private val start = TimeSource.Monotonic.markNow()
    /** Nobody types a password on a phone's terminal: there is none, as for a Java started without one. */
    fun console(): java.io.Console? = null
    val `in`: java.io.InputStream = java.io.ByteArrayInputStream(ByteArray(0))
    val out: java.io.PrintStream = java.io.PrintStream(java.io.Printed)
    val err: java.io.PrintStream = out
    fun currentTimeMillis(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()
    fun nanoTime(): Long = start.elapsedNow().inWholeNanoseconds
    /** What a report of a problem says of the device; "java.version" as the texts put it: "Java …". */
    private val properties = java.util.concurrent.ConcurrentHashMap(com.xlollx.songport.ios.device().let { (name, version, kind) ->
        mapOf("os.name" to name, "os.version" to version, "os.arch" to kind, "java.version" to "none (Kotlin/Native)", "java.vendor" to "")
    })
    fun getProperty(name: String): String? = properties[name]
    fun getenv(): Map<String, String> = emptyMap()
    fun getenv(name: String): String? = null
    @OptIn(kotlin.native.runtime.NativeRuntimeApi::class)
    fun gc() = kotlin.native.runtime.GC.collect()
    fun setProperty(name: String, value: String): String? = properties.put(name, value)
    fun clearProperty(name: String): String? = properties.remove(name)
    fun arraycopy(from: Any, at: Int, to: Any, toAt: Int, length: Int): Unit = when (from) {
        is ByteArray -> { from.copyInto(to as ByteArray, toAt, at, at + length); Unit }
        is CharArray -> { from.copyInto(to as CharArray, toAt, at, at + length); Unit }
        is IntArray -> { from.copyInto(to as IntArray, toAt, at, at + length); Unit }
        is LongArray -> { from.copyInto(to as LongArray, toAt, at, at + length); Unit }
        is DoubleArray -> { from.copyInto(to as DoubleArray, toAt, at, at + length); Unit }
        is BooleanArray -> { from.copyInto(to as BooleanArray, toAt, at, at + length); Unit }
        is Array<*> -> { @Suppress("UNCHECKED_CAST") (from as Array<Any?>).copyInto(to as Array<Any?>, toAt, at, at + length); Unit }
        else -> daScrivere("arraycopy of this array")
    }
}

/** A thread of Kotlin/Native (a Worker). It cannot be interrupted: nothing here waits without a limit. */
@OptIn(kotlin.native.concurrent.ObsoleteWorkersApi::class)
class Thread(val body: () -> Unit, val name: String) {
    constructor(body: () -> Unit) : this(body, "")
    /** The size of its stack is the system's own. */
    constructor(group: Any?, body: () -> Unit, name: String, stack: Long) : this(body, name)
    private var told: ((Thread, Throwable) -> Unit)? = null
    fun setUncaughtExceptionHandler(who: (Thread, Throwable) -> Unit) { told = who }
    fun stop(): Unit = throw UnsupportedOperationException("no thread is stopped from outside")
    var isDaemon: Boolean = false
    /** A wish that nothing here grants: the threads of Kotlin/Native are all alike. */
    var priority: Int = 5
    private var done: kotlin.native.concurrent.Future<Unit>? = null
    val isAlive: Boolean get() = done?.let { it.state == kotlin.native.concurrent.FutureState.SCHEDULED } ?: false
    fun run() = body()
    fun start() {
        val w = kotlin.native.concurrent.Worker.start(name = name)
        w.executeAfter(0) { try { body() } catch (e: Throwable) { told?.invoke(this, e) ?: println("thread $name: $e") } }
        done = w.requestTermination(processScheduledJobs = true)
    }
    fun join() { done?.result }
    fun join(ms: Long) { val end = System.currentTimeMillis() + ms; while (isAlive && System.currentTimeMillis() < end) sleep(5) }
    /** Of the thread itself (`Thread.currentThread().interrupt()`): remembered for [interrupted]. Of another one: nothing. */
    fun interrupt() { if (done == null) toldToStop = true }
    companion object {
        const val MIN_PRIORITY = 1
        fun sleep(ms: Long) { platform.posix.usleep((ms * 1000).toUInt()) }
        fun currentThread(): Thread = Thread {}
        /** Whether this thread was told to stop by [interrupt] on itself, the only way there is here; asking clears it, as on Java. */
        fun interrupted(): Boolean = toldToStop.also { toldToStop = false }
    }
}

@kotlin.native.concurrent.ThreadLocal private var toldToStop = false
@kotlin.native.concurrent.ThreadLocal private val ofThisThread = HashMap<Any, Any?>()
class ThreadLocal<T> {
    /** What a thread that was told nothing gets: on a phone there is one person, whose language every thread speaks. */
    @kotlin.concurrent.Volatile var elsewhere: () -> T? = { null }
    @Suppress("UNCHECKED_CAST") fun get(): T? = ofThisThread[this] as T? ?: elsewhere()
    fun set(v: T?) { if (v == null) ofThisThread.remove(this) else ofThisThread[this] = v }
    fun remove() { ofThisThread.remove(this) }
}

/** Another program: an iPhone starts none. */
abstract class Process {
    abstract val inputStream: java.io.InputStream; abstract val outputStream: java.io.OutputStream
    abstract val isAlive: Boolean
    abstract fun pid(): Long
    abstract fun waitFor(n: Long, unit: java.util.concurrent.TimeUnit): Boolean
    abstract fun destroyForcibly(): Process
    fun descendants(): List<Process> = emptyList()
}
class ProcessBuilder(private val command: List<String>) {
    constructor(vararg command: String) : this(command.toList())
    /** A property, so that `ProcessBuilder.Redirect.PIPE` is still written the same through an alias. */
    companion object { val Redirect get() = Redirects }
    object Redirects { val DISCARD = 0; val PIPE = 1 }
    private val around = HashMap<String, String>()
    fun environment(): MutableMap<String, String> = around
    fun redirectErrorStream(on: Boolean) = this
    fun redirectOutput(to: Int) = this
    fun redirectInput(from: Int) = this
    fun redirectError(to: Int) = this
    fun start(): Process = throw java.io.IOException("an iPhone starts no other program: ${command.firstOrNull()}")
}

/** What runs when the process ends: on a phone the system ends an app without telling it, so the app calls [atRest] when it leaves the screen. */
class Runtime private constructor() {
    private val hooks = ArrayList<Thread>()
    fun addShutdownHook(t: Thread) { hooks += t }
    fun removeShutdownHook(t: Thread): Boolean = hooks.remove(t)
    fun atRest() = hooks.toList().forEach { runCatching { it.run() } }
    fun halt(code: Int): Nothing = kotlin.system.exitProcess(code)
    /** What an app may use before iOS ends it is not told; the engine only sizes its uploads by it. */
    fun maxMemory(): Long = 512L shl 20
    /** Of those, what is in use after the last time it was looked over. */
    fun totalMemory(): Long = maxMemory()
    @OptIn(kotlin.native.runtime.NativeRuntimeApi::class, kotlin.ExperimentalStdlibApi::class)
    fun freeMemory(): Long = (maxMemory() - (kotlin.native.runtime.GC.lastGCInfo?.memoryUsageAfter?.values?.sumOf { it.totalObjectsSizeBytes } ?: 0L)).coerceAtLeast(0)
    fun availableProcessors(): Int = @OptIn(kotlin.experimental.ExperimentalNativeApi::class) Platform.getAvailableProcessors()
    companion object { private val one = Runtime(); fun getRuntime(): Runtime = one }
}

class InterruptedException(message: String? = null) : Exception(message)

object Math {
    fun floorMod(a: Int, b: Int): Int = a.mod(b)
    fun floorMod(a: Long, b: Long): Long = a.mod(b)
    fun floorDiv(a: Int, b: Int): Int = a.floorDiv(b)
    fun floorDiv(a: Long, b: Long): Long = a.floorDiv(b)
    fun round(v: Double): Long = kotlin.math.floor(v + 0.5).toLong()
    fun round(v: Float): Int = kotlin.math.floor(v + 0.5f).toInt()
    const val PI = kotlin.math.PI
    fun sqrt(v: Double): Double = kotlin.math.sqrt(v)
    fun acos(v: Double): Double = kotlin.math.acos(v)
    fun sin(v: Double): Double = kotlin.math.sin(v)
    fun cos(v: Double): Double = kotlin.math.cos(v)
    fun log(v: Double): Double = kotlin.math.ln(v)
    fun log10(v: Double): Double = kotlin.math.log10(v)
    fun pow(v: Double, n: Double): Double = v.pow(n)
    fun ceil(v: Double): Double = kotlin.math.ceil(v)
    fun floor(v: Double): Double = kotlin.math.floor(v)
    fun abs(v: Double): Double = kotlin.math.abs(v)
    fun abs(v: Float): Float = kotlin.math.abs(v)
    fun abs(v: Int): Int = kotlin.math.abs(v)
    fun abs(v: Long): Long = kotlin.math.abs(v)
    fun max(a: Int, b: Int): Int = maxOf(a, b)
    fun max(a: Long, b: Long): Long = maxOf(a, b)
    fun max(a: Double, b: Double): Double = maxOf(a, b)
    fun min(a: Int, b: Int): Int = minOf(a, b)
    fun min(a: Long, b: Long): Long = minOf(a, b)
    fun min(a: Double, b: Double): Double = minOf(a, b)
}

object Integer {
    fun toHexString(v: Int): String = v.toUInt().toString(16)
    fun bitCount(v: Int): Int = v.countOneBits()
}

object Character {
    /** A property, so that `Character.UnicodeScript.HAN` is still written the same through an alias. */
    val UnicodeScript get() = Scripts
    fun isHighSurrogate(c: Char): Boolean = c.isHighSurrogate()
    fun isLowSurrogate(c: Char): Boolean = c.isLowSurrogate()
    fun isSurrogate(c: Char): Boolean = c.isSurrogate()
    fun isLetterOrDigit(c: Char): Boolean = c.isLetterOrDigit()
    fun isLetterOrDigit(cp: Int): Boolean = isLetter(cp) || getType(cp) == 9
    fun digit(cp: Int, base: Int): Int = if (cp in 0..0xFFFF) cp.toChar().digitToIntOrNull(base) ?: -1 else -1
    fun digit(c: Char, base: Int): Int = c.digitToIntOrNull(base) ?: -1
    /** The kind of a character, with Java's own numbers. Past the first plane only what the engine tells apart: "format" (tags, music signs). */
    fun getType(cp: Int): Int = when {
        cp <= 0xFFFF -> getType(cp.toChar())
        cp == 0x110BD || cp == 0x110CD || cp in 0x13430..0x1343F || cp in 0x1BCA0..0x1BCA3 || cp in 0x1D173..0x1D17A || cp == 0xE0001 || cp in 0xE0020..0xE007F -> FORMAT.toInt()
        cp in 0xE0100..0xE01EF || cp in 0x1D167..0x1D169 || cp in 0x1D17B..0x1D182 -> NON_SPACING_MARK.toInt()
        cp in 0x20000..0x3FFFF -> OTHER_LETTER.toInt()
        else -> OTHER_SYMBOL.toInt()
    }
    fun getType(c: Char): Int = JAVA.getValue(c.category).toInt()
    private val JAVA = CharCategory.entries.zip(listOf<Byte>(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30)).toMap()
    const val NON_SPACING_MARK: Byte = 6; const val ENCLOSING_MARK: Byte = 7; const val COMBINING_SPACING_MARK: Byte = 8; const val OTHER_LETTER: Byte = 5
    const val LINE_SEPARATOR: Byte = 13; const val PARAGRAPH_SEPARATOR: Byte = 14; const val CONTROL: Byte = 15; const val FORMAT: Byte = 16; const val PRIVATE_USE: Byte = 18
    const val SURROGATE: Byte = 19; const val OTHER_SYMBOL: Byte = 28; const val UNASSIGNED: Byte = 0
    fun isLetter(c: Char): Boolean = c.isLetter()
    fun isLetter(cp: Int): Boolean = getType(cp) in 1..5
    fun isDigit(c: Char): Boolean = c.isDigit()
    fun isWhitespace(c: Char): Boolean = c.isWhitespace()
    fun isISOControl(c: Char): Boolean = c.isISOControl()
    fun isValidCodePoint(cp: Int): Boolean = cp in 0..0x10FFFF
    fun charCount(cp: Int): Int = if (cp > 0xFFFF) 2 else 1
    fun toChars(cp: Int): CharArray = if (cp <= 0xFFFF) charArrayOf(cp.toChar())
        else charArrayOf(((cp - 0x10000) shr 10).plus(0xD800).toChar(), ((cp - 0x10000) and 0x3FF).plus(0xDC00).toChar())
}

enum class Script { LATIN, GREEK, CYRILLIC, ARABIC, HEBREW, THAI, LAO, KHMER, MYANMAR, DEVANAGARI, HAN, HIRAGANA, KATAKANA, HANGUL, COMMON }

/** The writing system of a character, by its Unicode block (the ones the engine asks for). */
object Scripts {
    val LATIN = Script.LATIN; val GREEK = Script.GREEK; val CYRILLIC = Script.CYRILLIC; val ARABIC = Script.ARABIC
    val LAO = Script.LAO; val KHMER = Script.KHMER; val MYANMAR = Script.MYANMAR; val COMMON = Script.COMMON
    val HEBREW = Script.HEBREW; val THAI = Script.THAI; val DEVANAGARI = Script.DEVANAGARI; val HAN = Script.HAN
    val HIRAGANA = Script.HIRAGANA; val KATAKANA = Script.KATAKANA; val HANGUL = Script.HANGUL
    fun of(cp: Int): Script = when (cp) {
        in 0x370..0x3FF, in 0x1F00..0x1FFF -> Script.GREEK
        in 0x400..0x52F, in 0x1C80..0x1C8F, in 0x2DE0..0x2DFF, in 0xA640..0xA69F -> Script.CYRILLIC
        in 0x591..0x5F4 -> Script.HEBREW
        in 0x600..0x6FF, in 0x750..0x77F, in 0x8A0..0x8FF, in 0xFB50..0xFDFF, in 0xFE70..0xFEFC -> Script.ARABIC
        in 0x900..0x97F -> Script.DEVANAGARI
        in 0xE01..0xE5B -> Script.THAI
        in 0xE81..0xEDF -> Script.LAO
        in 0x1000..0x109F, in 0xA9E0..0xA9FE, in 0xAA60..0xAA7F -> Script.MYANMAR
        in 0x1780..0x17F9, in 0x19E0..0x19FF -> Script.KHMER
        in 0x3041..0x309F -> Script.HIRAGANA
        in 0x30A1..0x30FF, in 0x31F0..0x31FF, in 0xFF66..0xFF9D -> Script.KATAKANA
        in 0x1100..0x11FF, in 0x3131..0x318E, in 0xAC00..0xD7A3 -> Script.HANGUL
        0x3005, 0x3007, in 0x2E80..0x2FD5, in 0x3400..0x4DBF, in 0x4E00..0x9FFF, in 0xF900..0xFAFF, in 0x20000..0x3FFFF -> Script.HAN
        in 0x41..0x5A, in 0x61..0x7A, 0xAA, 0xBA, in 0xC0..0xD6, in 0xD8..0xF6, in 0xF8..0x2B8, in 0x1E00..0x1EFF -> Script.LATIN
        else -> Script.COMMON
    }
}

/** All that is asked of it here: a file packed with the app, by its name. */
object ClassLoader {
    /** The app's own files, and those of a second module under the same name, and the app's texts ("more/", "phone/", ios/pagine/build.gradle.kts). */
    fun getResources(path: String): List<java.net.URL> = listOf(path, "more/$path", "phone/$path").mapNotNull { p -> com.xlollx.songport.ios.resource(p)?.takeIf { it.isFile }?.let { java.net.URL(it) } }
}
