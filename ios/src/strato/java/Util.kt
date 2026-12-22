@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package java.util

import com.xlollx.songport.ios.Monitor
import com.xlollx.songport.ios.daScrivere
import kotlin.native.identityHashCode

class UUID private constructor(private val u: kotlin.uuid.Uuid) {
    override fun toString(): String = u.toString()
    override fun equals(other: Any?): Boolean = other is UUID && other.u == u
    override fun hashCode(): Int = u.hashCode()
    companion object { fun randomUUID(): UUID = UUID(kotlin.uuid.Uuid.random()) }
}

object Base64 {
    class Encoder(private val b: kotlin.io.encoding.Base64) {
        fun encodeToString(bytes: ByteArray): String = b.encode(bytes)
        fun withoutPadding(): Encoder = Encoder(b.withPadding(kotlin.io.encoding.Base64.PaddingOption.ABSENT))
    }
    class Decoder(private val b: kotlin.io.encoding.Base64) { fun decode(text: String): ByteArray = b.decode(text) }
    private val opt = kotlin.io.encoding.Base64.PaddingOption.PRESENT_OPTIONAL
    fun getEncoder() = Encoder(kotlin.io.encoding.Base64.Default)
    fun getUrlEncoder() = Encoder(kotlin.io.encoding.Base64.UrlSafe)
    fun getDecoder() = Decoder(kotlin.io.encoding.Base64.Default.withPadding(opt))
    fun getUrlDecoder() = Decoder(kotlin.io.encoding.Base64.UrlSafe.withPadding(opt))
}

class Date(val time: Long = java.lang.System.currentTimeMillis())
class Random(seed: Long = java.lang.System.nanoTime()) {
    private val r = kotlin.random.Random(seed)
    fun nextInt(until: Int): Int = r.nextInt(until)
}

class Locale(val language: String, val country: String = "") {
    val displayCountry: String get() = getDisplayCountry(getDefault())
    val isO3Country: String get() = daScrivere("a country's three letters")
    fun getDisplayCountry(inLanguage: Locale): String = daScrivere("a country's name (NSLocale)")
    fun toLanguageTag(): String = if (country.isEmpty()) language else "$language-$country"
    override fun toString(): String = if (country.isEmpty()) language else "${language}_$country"
    companion object {
        val ROOT = Locale("")
        val ENGLISH = Locale("en")
        val US = Locale("en", "US")
        fun getDefault(): Locale = com.xlollx.songport.ios.phoneLocale()
        fun forLanguageTag(tag: String): Locale = Locale(tag.substringBefore('-'), tag.substringAfter('-', ""))
        fun getAvailableLocales(): Array<Locale> = daScrivere("the languages (NSLocale)")
        fun getISOCountries(): Array<String> = daScrivere("the countries (NSLocale)")
    }
}

class Currency private constructor(val currencyCode: String) { companion object { fun getInstance(of: Locale): Currency = daScrivere("a country's currency (NSLocale)") } }

class Calendar private constructor() {
    private val today = java.time.LocalDate.now()
    fun get(field: Int): Int = if (field == YEAR) today.year else today.monthValue - 1 // Java counts months from 0.
    companion object { const val YEAR = 1; const val MONTH = 2; fun getInstance() = Calendar() }
}

private fun Any.identityHash(): Int = this.identityHashCode()

/** Keys compared by being the same object, not by their content. */
class IdentityHashMap<K : Any, V>(size: Int = 16) {
    private class Id(val o: Any) {
        override fun hashCode(): Int = o.identityHash()
        override fun equals(other: Any?): Boolean = other is Id && other.o === o
    }
    private val map = HashMap<Id, V>(size)
    operator fun get(key: K): V? = map[Id(key)]
    operator fun set(key: K, value: V) { map[Id(key)] = value }
    fun getOrPut(key: K, make: () -> V): V = map.getOrPut(Id(key), make)
    fun containsKey(key: K): Boolean = Id(key) in map
}

/** Kotlin's own, that can also keep the last used at the end ([byUse]) and drop its oldest at each new entry. */
open class LinkedHashMap<K, V>(size: Int = 16, load: Float = 0.75f, private val byUse: Boolean = false) : AbstractMutableMap<K, V>() {
    constructor(from: Map<out K, V>) : this(from.size) { for ((k, v) in from) map[k] = v }
    private val map = kotlin.collections.LinkedHashMap<K, V>(size)
    protected open fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = false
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
        if (new) { val eldest = map.entries.first(); if (removeEldestEntry(eldest)) map.remove(eldest.key) }
        return was
    }
    override fun remove(key: K): V? = map.remove(key)
    override fun clear() = map.clear()
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = map.entries
}

interface SortedMap<K, V> : MutableMap<K, V>

/** Kept in order at each write: small maps only, as the engine's are. */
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

object Collections {
    private inline fun <R> alone(block: () -> R): R { Monitor.enter(); try { return block() } finally { Monitor.exit() } }
    fun <T> synchronizedList(l: MutableList<T>): MutableList<T> = object : AbstractMutableList<T>() {
        override val size: Int get() = alone { l.size }
        override fun get(index: Int): T = alone { l[index] }
        override fun set(index: Int, element: T): T = alone { l.set(index, element) }
        override fun add(index: Int, element: T) = alone { l.add(index, element) }
        override fun add(element: T): Boolean = alone { l.add(element) }
        override fun removeAt(index: Int): T = alone { l.removeAt(index) }
    }
    fun <K, V> synchronizedMap(m: MutableMap<K, V>): MutableMap<K, V> = object : AbstractMutableMap<K, V>() {
        override val size: Int get() = alone { m.size }
        override fun get(key: K): V? = alone { m[key] }
        override fun containsKey(key: K): Boolean = alone { m.containsKey(key) }
        override fun put(key: K, value: V): V? = alone { m.put(key, value) }
        override fun remove(key: K): V? = alone { m.remove(key) }
        override fun clear() = alone { m.clear() }
        override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = m.entries
    }
}
