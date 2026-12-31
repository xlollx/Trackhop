@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package java.util

import com.xlollx.songport.ios.Monitor
import com.xlollx.songport.ios.daScrivere
import kotlin.native.identityHashCode

class UUID private constructor(private val u: kotlin.uuid.Uuid) {
    override fun toString(): String = u.toString()
    override fun equals(other: Any?): Boolean = other is UUID && other.u == u
    override fun hashCode(): Int = u.hashCode()
    companion object {
        fun nameUUIDFromBytes(b: ByteArray): UUID = UUID(kotlin.uuid.Uuid.fromByteArray(java.security.MessageDigest.getInstance("MD5").digest(b).also { it[6] = ((it[6].toInt() and 0x0f) or 0x30).toByte(); it[8] = ((it[8].toInt() and 0x3f) or 0x80).toByte() }))
 fun randomUUID(): UUID = UUID(kotlin.uuid.Uuid.random()) }
}

object Base64 {
    class Encoder(private val b: kotlin.io.encoding.Base64) {
        fun encodeToString(bytes: ByteArray): String = b.encode(bytes)
        fun withoutPadding(): Encoder = Encoder(b.withPadding(kotlin.io.encoding.Base64.PaddingOption.ABSENT))
        /** Three bytes make four letters: what is over waits for the next piece, or for the end. */
        fun wrap(out: java.io.OutputStream): java.io.OutputStream = object : java.io.OutputStream() {
            private val held = ByteArray(3 * 4096); private var n = 0; private var open = true
            private fun push() { if (n > 0) { out.write(b.encode(held, 0, n).encodeToByteArray()); n = 0 } }
            override fun write(b: Int) { held[n++] = b.toByte(); if (n == held.size) push() }
            override fun write(bytes: ByteArray, at: Int, length: Int) { var i = at; while (i < at + length) { val k = minOf(at + length - i, held.size - n); bytes.copyInto(held, n, i, i + k); n += k; i += k; if (n == held.size) push() } }
            override fun flush() = out.flush()
            override fun close() { if (open) { open = false; push(); out.close() } }
        }
    }
    class Decoder(private val b: kotlin.io.encoding.Base64) {
        fun decode(text: String): ByteArray = b.decode(text)
        fun decode(text: ByteArray): ByteArray = b.decode(text)
        /** A letter at a time from [input], no further than the padding, as Java's: what comes after it is still there to read. */
        fun wrap(input: java.io.InputStream): java.io.InputStream = object : java.io.InputStream() {
            private var bits = 0; private var letters = 0; private val made = ByteArray(3); private var at = 0; private var to = 0; private var ended = false
            private fun give(n: Int) { val v = bits shl (6 * (4 - letters)); for (i in 0 until n) made[i] = (v shr (16 - 8 * i)).toByte(); at = 0; to = n; bits = 0; letters = 0 }
            private fun more(): Boolean {
                while (at == to) {
                    if (ended) return false
                    val c = input.read()
                    if (c < 0 || c == '='.code) {
                        ended = true
                        if (letters == 1 || c >= 0 && (letters == 0 || letters == 2 && input.read() != '='.code)) throw java.io.IOException("Illegal base64 ending sequence: $letters")
                        give((letters - 1).coerceAtLeast(0)); continue
                    }
                    val v = LETTERS.indexOf(c.toChar()); if (v < 0) throw java.io.IOException("Illegal base64 character ${c.toString(16)}")
                    bits = (bits shl 6) or v; if (++letters == 4) give(3)
                }
                return true
            }
            override fun read(): Int = if (more()) made[at++].toInt() and 0xFF else -1
            override fun read(into: ByteArray, at: Int, length: Int): Int { var n = 0; while (n < length && more()) into[at + n++] = made[this.at++]; return if (n == 0 && length > 0) -1 else n }
            override fun close() = input.close()
        }
    }
    private const val LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val opt = kotlin.io.encoding.Base64.PaddingOption.PRESENT_OPTIONAL
    fun getEncoder() = Encoder(kotlin.io.encoding.Base64.Default)
    fun getUrlEncoder() = Encoder(kotlin.io.encoding.Base64.UrlSafe)
    fun getDecoder() = Decoder(kotlin.io.encoding.Base64.Default.withPadding(opt))
    /** Passes over what is not of the alphabet: line ends, spaces. */
    fun getMimeDecoder() = Mime()
    class Mime { fun decode(text: String): ByteArray = getDecoder().decode(text.filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it in "+/=" }) }
    fun getUrlDecoder() = Decoder(kotlin.io.encoding.Base64.UrlSafe.withPadding(opt))
}

class TimeZone private constructor(val id: String) { companion object { fun getDefault() = TimeZone(java.time.ZoneId.systemDefault().id) } }
class Date(val time: Long = java.lang.System.currentTimeMillis())
class Random(seed: Long = java.lang.System.nanoTime()) {
    // Java's own numbers for the same seed: what is drawn from one (Hopback's cards) is the same on every device.
    private var s = (seed xor 0x5DEECE66DL) and ((1L shl 48) - 1)
    private fun next(bits: Int): Int { s = (s * 0x5DEECE66DL + 0xBL) and ((1L shl 48) - 1); return (s ushr (48 - bits)).toInt() }
    fun nextInt(): Int = next(32)
    fun nextInt(until: Int): Int {
        require(until > 0) { "bound must be positive" }
        if (until and -until == until) return ((until * next(31).toLong()) shr 31).toInt()
        while (true) { val b = next(31); val v = b % until; if (b - v + (until - 1) >= 0) return v }
    }
    fun nextLong(): Long = (next(32).toLong() shl 32) + next(32)
    fun nextDouble(): Double = ((next(26).toLong() shl 27) + next(27)) * (1.0 / (1L shl 53))
    fun nextBoolean(): Boolean = next(1) != 0
    fun nextBytes(b: ByteArray) { var i = 0; while (i < b.size) { var r = nextInt(); repeat(4) { if (i < b.size) { b[i++] = r.toByte(); r = r shr 8 } } } }
}

class Locale(val language: String, val country: String = "", val script: String = "") {
    val displayCountry: String get() = getDisplayCountry(getDefault())
    val isO3Country: String get() = com.xlollx.songport.ios.threeLetters(country)
    fun getDisplayCountry(inLanguage: Locale): String = com.xlollx.songport.ios.countryName(country, inLanguage.toLanguageTag())
    fun getDisplayLanguage(inLanguage: Locale): String = com.xlollx.songport.ios.languageName(language, inLanguage.toLanguageTag())
    val displayLanguage: String get() = getDisplayLanguage(getDefault())
    fun getDisplayName(inLanguage: Locale): String = getDisplayLanguage(inLanguage) + if (country.isEmpty()) "" else " (${getDisplayCountry(inLanguage)})"
    override fun equals(other: Any?): Boolean = other is Locale && other.language == language && other.country == country && other.script == script
    override fun hashCode(): Int = language.hashCode() * 31 + country.hashCode()
    fun toLanguageTag(): String = listOf(language.ifEmpty { "und" }, script, country).filter { it.isNotEmpty() }.joinToString("-")
    override fun toString(): String = if (country.isEmpty()) language else "${language}_$country"
    companion object {
        val ROOT = Locale("")
        val ENGLISH = Locale("en")
        val US = Locale("en", "US"); val ITALY = Locale("it", "IT"); val JAPAN = Locale("ja", "JP"); val JAPANESE = Locale("ja"); val KOREA = Locale("ko", "KR")
        @kotlin.concurrent.Volatile private var set: Locale? = null
        fun getDefault(): Locale = set ?: com.xlollx.songport.ios.phoneLocale()
        fun setDefault(to: Locale) { set = to }
        /** "zh-Hant-TW": the writing has four letters, the country two (or three figures). */
        fun forLanguageTag(tag: String): Locale = tag.split('-', '_').let { p ->
            Locale(p[0].lowercase().let { if (it == "und") "" else it }, p.drop(1).firstOrNull { it.length == 2 || it.length == 3 && it.all(Char::isDigit) }.orEmpty().uppercase(),
                p.getOrNull(1)?.takeIf { it.length == 4 && it.all(Char::isLetter) }?.lowercase()?.replaceFirstChar { it.uppercase() }.orEmpty())
        }
        fun getAvailableLocales(): Array<Locale> = com.xlollx.songport.ios.languages().map { forLanguageTag(it) }.toTypedArray()
        fun getISOCountries(): Array<String> = com.xlollx.songport.ios.countries().toTypedArray()
    }
}

class Currency private constructor(val currencyCode: String) { companion object { fun getInstance(of: Locale): Currency = Currency(com.xlollx.songport.ios.currencyOf(of.country) ?: throw IllegalArgumentException()) } }

class Calendar private constructor() {
    private val today = java.time.LocalDate.now()
    fun get(field: Int): Int = if (field == YEAR) today.year else today.monthValue - 1 // Java counts months from 0.
    companion object { const val YEAR = 1; const val MONTH = 2; fun getInstance() = Calendar() }
}

private fun Any.identityHash(): Int = this.identityHashCode()

object AbstractMap { class SimpleImmutableEntry<K, V>(override val key: K, override val value: V) : Map.Entry<K, V> }

/** In order, and each once. For the few hundred that the engine puts in one. */
class TreeSet<T : Comparable<T>> : AbstractMutableSet<T>() {
    private val all = ArrayList<T>()
    override val size: Int get() = all.size
    override fun contains(element: T): Boolean = all.binarySearch(element) >= 0
    override fun add(element: T): Boolean { val i = all.binarySearch(element); if (i >= 0) return false; all.add(-i - 1, element); return true }
    override fun iterator(): MutableIterator<T> = all.iterator()
}

class BitSet {
    private var words = LongArray(4)
    fun set(n: Int) { if (n / 64 >= words.size) words = words.copyOf(maxOf(words.size * 2, n / 64 + 1)); words[n / 64] = words[n / 64] or (1L shl (n % 64)) }
    fun get(n: Int): Boolean = n / 64 < words.size && words[n / 64] ushr (n % 64) and 1L != 0L
}

/** Keys compared by being the same object, not by their content. */
class IdentityHashMap<K : Any, V>(size: Int = 16) : AbstractMutableMap<K, V>() {
    private class Id(val o: Any) {
        override fun hashCode(): Int = o.identityHash()
        override fun equals(other: Any?): Boolean = other is Id && other.o === o
    }
    private val map = kotlin.collections.LinkedHashMap<Id, V>(size)
    override val size: Int get() = map.size
    override fun get(key: K): V? = map[Id(key)]
    override fun put(key: K, value: V): V? = map.put(Id(key), value)
    override fun remove(key: K): V? = map.remove(Id(key))
    override fun containsKey(key: K): Boolean = Id(key) in map
    override fun clear() = map.clear()
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = object : AbstractMutableSet<MutableMap.MutableEntry<K, V>>() {
        override val size: Int get() = map.size
        override fun add(element: MutableMap.MutableEntry<K, V>): Boolean = throw UnsupportedOperationException()
        override fun iterator(): MutableIterator<MutableMap.MutableEntry<K, V>> { val i = map.entries.iterator(); return object : MutableIterator<MutableMap.MutableEntry<K, V>> {
            override fun hasNext() = i.hasNext()
            override fun next(): MutableMap.MutableEntry<K, V> { val e = i.next(); return object : MutableMap.MutableEntry<K, V> { @Suppress("UNCHECKED_CAST") override val key: K = e.key.o as K; override val value: V get() = e.value; override fun setValue(newValue: V): V = e.setValue(newValue) } }
            override fun remove() = i.remove()
        } }
    }
}
/** Java forgets an entry once nobody holds its key; here the oldest ones go past ten thousand. For caches only. */
class WeakHashMap<K, V> : LinkedHashMap<K, V>(byUse = true) { override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > 10_000 }
open class IllegalFormatException(message: String? = null) : IllegalArgumentException(message)

/** `name=value` lines, as Java's: what the update check keeps. */
class Properties {
    private val all = LinkedHashMap<String, String>()
    fun getProperty(name: String): String? = all[name]
    fun getProperty(name: String, default: String): String = all[name] ?: default
    fun setProperty(name: String, value: String): Any? = all.put(name, value)
    fun load(input: java.io.InputStream) = load(input.reader())
    fun load(r: java.io.Reader) = r.forEachLine { l -> if (l.isNotBlank() && l.trimStart()[0] !in "#!") { val i = l.indexOfFirst { it == '=' || it == ':' }; if (i > 0) all[l.take(i).trim()] = l.drop(i + 1).trimStart().replace("\\:", ":").replace("\\=", "=").replace("\\\\", "\\") } }
    fun store(w: java.io.Writer, note: String?) { note?.let { w.write("#$it\n") }; for ((k, v) in all) w.write("$k=${v.replace("\\", "\\\\")}\n") }
}

/** Kotlin's own, that can also keep the last used at the end ([byUse]) and drop its oldest at each new entry. */
open class LinkedHashMap<K, V>(size: Int = 16, load: Float = 0.75f, private val byUse: Boolean = false) : AbstractMutableMap<K, V>() {
    constructor(from: Map<out K, V>) : this(from.size) { for ((k, v) in from) map[k] = v }
    private val map = kotlin.collections.LinkedHashMap<K, V>(size)
    protected open fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = false
    /** Java has one of these two; Kotlin lets who writes it for Java say either. */
    protected open fun removeEldestEntry(eldest: Map.Entry<K, V>?): Boolean = false
    protected open fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>): Boolean = false
    protected open fun removeEldestEntry(eldest: Map.Entry<K, V>): Boolean = false
    override val size: Int get() = map.size
    override fun containsKey(key: K): Boolean = map.containsKey(key)
    override fun get(key: K): V? {
        val v = map[key]
        if (byUse && map.containsKey(key)) { map.remove(key); @Suppress("UNCHECKED_CAST") map.put(key, v as V) }
        return v
    }
    override fun put(key: K, value: V): V? {
        val new = !map.containsKey(key)
        val old = if (byUse) map.remove(key) else null
        val was = map.put(key, value) ?: old
        if (new) { val eldest = map.entries.first(); if (removeEldestEntry(eldest) || removeEldestEntry(eldest as MutableMap.MutableEntry<K, V>?) || removeEldestEntry(eldest as Map.Entry<K, V>?) || removeEldestEntry(eldest as Map.Entry<K, V>)) map.remove(eldest.key) }
        return was
    }
    override fun remove(key: K): V? = map.remove(key)
    override fun clear() = map.clear()
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = map.entries
}

interface SortedMap<K, V> : MutableMap<K, V>

/** Kept in order at each write: small maps only, as the engine's are. */
/** In the keys' own order. */
fun <K : Comparable<K>, V> TreeMap(from: Map<K, V>): TreeMap<K, V> = TreeMap<K, V>(naturalOrder<K>()).also { it.putAll(from) }
class TreeMap<K, V>(private val order: Comparator<in K>) : AbstractMutableMap<K, V>(), SortedMap<K, V> {
    private val keysInOrder = ArrayList<K>()
    private val vals = ArrayList<V>()
    private fun at(key: K): Int = keysInOrder.binarySearch(key, order)
    override fun put(key: K, value: V): V? {
        val i = at(key)
        if (i >= 0) return vals.set(i, value)
        keysInOrder.add(-i - 1, key); vals.add(-i - 1, value); return null
    }
    override fun get(key: K): V? = at(key).let { if (it >= 0) vals[it] else null }
    override fun containsKey(key: K): Boolean = at(key) >= 0
    override fun remove(key: K): V? = at(key).let { if (it >= 0) { keysInOrder.removeAt(it); vals.removeAt(it) } else null }
    fun firstKey(): K = keysInOrder.first()
    fun lastKey(): K = keysInOrder.last()
    fun lastEntry(): Map.Entry<K, V>? = entries.lastOrNull()
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> = object : AbstractMutableSet<MutableMap.MutableEntry<K, V>>() {
        override val size: Int get() = keysInOrder.size
        override fun add(element: MutableMap.MutableEntry<K, V>): Boolean = put(element.key, element.value) != element.value
        override fun iterator() = object : MutableIterator<MutableMap.MutableEntry<K, V>> {
            private var i = 0
            override fun hasNext() = i < keysInOrder.size
            override fun next(): MutableMap.MutableEntry<K, V> = object : MutableMap.MutableEntry<K, V> {
                private val n = i++
                override val key: K = keysInOrder[n]
                override val value: V get() = vals[n]
                override fun setValue(newValue: V): V = vals.set(n, newValue)
            }
            override fun remove() { i--; keysInOrder.removeAt(i); vals.removeAt(i) }
        }
    }
}
fun <K : Comparable<K>, V> TreeMap(): TreeMap<K, V> = TreeMap(naturalOrder<K>())

class Enumeration<T> internal constructor(internal val of: Iterator<T>)
object Collections {
    fun <T> enumeration(of: Collection<T>): Enumeration<T> = Enumeration(of.iterator())
    fun <T> shuffle(l: MutableList<T>, r: Random) { for (i in l.size downTo 2) { val j = r.nextInt(i); val t = l[i - 1]; l[i - 1] = l[j]; l[j] = t } }
    fun <T : Any> newSetFromMap(m: MutableMap<T, Boolean>): MutableSet<T> = object : AbstractMutableSet<T>() {
        override val size: Int get() = m.size
        override fun contains(element: T): Boolean = m.containsKey(element)
        override fun add(element: T): Boolean = m.put(element, true) == null
        override fun remove(element: T): Boolean = m.remove(element) != null
        override fun iterator(): MutableIterator<T> = m.keys.iterator()
    }
    // On the list itself, as Java's: who walks through it holds `synchronized(list)`.
    fun <T : Any> synchronizedSet(s: MutableSet<T>): MutableSet<T> = java.util.concurrent.ConcurrentHashMap.newKeySet<T>().also { it.addAll(s) }
    fun <T> synchronizedList(l: MutableList<T>): MutableList<T> = object : AbstractMutableList<T>() {
        override val size: Int get() = Monitor.alone(this) { l.size }
        override fun get(index: Int): T = Monitor.alone(this) { l[index] }
        override fun set(index: Int, element: T): T = Monitor.alone(this) { l.set(index, element) }
        override fun add(index: Int, element: T) = Monitor.alone(this) { l.add(index, element) }
        override fun add(element: T): Boolean = Monitor.alone(this) { l.add(element) }
        override fun removeAt(index: Int): T = Monitor.alone(this) { l.removeAt(index) }
    }
    fun <K, V> synchronizedMap(m: MutableMap<K, V>): MutableMap<K, V> = object : AbstractMutableMap<K, V>() {
        override val size: Int get() = Monitor.alone(this) { m.size }
        override fun get(key: K): V? = Monitor.alone(this) { m[key] }
        override fun containsKey(key: K): Boolean = Monitor.alone(this) { m.containsKey(key) }
        override fun put(key: K, value: V): V? = Monitor.alone(this) { m.put(key, value) }
        override fun remove(key: K): V? = Monitor.alone(this) { m.remove(key) }
        override fun clear() = Monitor.alone(this) { m.clear() }
        override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = m.entries
    }
}

class MissingResourceException(what: String) : RuntimeException("Couldn't find $what")

/** Java finds the parts of a program added by others by itself; here who starts the app names them ([add]). */
object ServiceLoader {
    private val known = ArrayList<Pair<String, Any>>()
    fun add(kind: String, one: Any) = Monitor.alone(this) { if (known.none { it.first == kind && it.second::class == one::class }) known += kind to one }
    fun <T> load(kind: com.xlollx.songport.ios.JvmClass<T>, from: java.lang.ClassLoader): List<T> {
        @Suppress("UNCHECKED_CAST") return known.filter { it.first == kind.name }.map { it.second as T }
    }
}
