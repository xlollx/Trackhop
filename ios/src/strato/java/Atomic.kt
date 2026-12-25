@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package java.util.concurrent.atomic

import kotlin.concurrent.atomics.AtomicBoolean as KBoolean
import kotlin.concurrent.atomics.AtomicInt as KInt
import kotlin.concurrent.atomics.AtomicLong as KLong
import kotlin.concurrent.atomics.AtomicReference as KReference

open class AtomicBoolean(v: Boolean = false) {
    private val a = KBoolean(v)
    fun get(): Boolean = a.load()
    fun set(v: Boolean) = a.store(v)
    fun compareAndSet(from: Boolean, to: Boolean): Boolean = a.compareAndSet(from, to)
}
class AtomicInteger(v: Int = 0) {
    private val a = KInt(v)
    fun get(): Int = a.load()
    fun set(v: Int) = a.store(v)
    fun addAndGet(n: Int): Int = a.addAndFetch(n)
    fun incrementAndGet(): Int = a.addAndFetch(1)
    fun decrementAndGet(): Int = a.addAndFetch(-1)
    fun getAndIncrement(): Int = a.fetchAndAdd(1)
    fun getAndSet(v: Int): Int = a.exchange(v)
    fun accumulateAndGet(v: Int, join: (Int, Int) -> Int): Int { while (true) { val now = a.load(); val next = join(now, v); if (a.compareAndSet(now, next)) return next } }
    fun compareAndSet(from: Int, to: Int): Boolean = a.compareAndSet(from, to)
}
class AtomicLong(v: Long = 0) {
    private val a = KLong(v)
    fun get(): Long = a.load()
    fun set(v: Long) = a.store(v)
    fun addAndGet(n: Long): Long = a.addAndFetch(n)
    fun compareAndSet(from: Long, to: Long): Boolean = a.compareAndSet(from, to)
    fun incrementAndGet(): Long = a.addAndFetch(1)
}
class LongAdder { private val a = AtomicLong(); fun add(n: Long) { a.addAndGet(n) }; fun increment() = add(1); fun sum(): Long = a.get(); fun reset() = a.set(0); override fun toString() = sum().toString() }
fun <T> AtomicReference(): AtomicReference<T?> = AtomicReference(null)
class AtomicReference<T>(v: T) {
    private val a = KReference(v)
    fun get(): T = a.load()
    fun set(v: T) = a.store(v)
    fun getAndSet(v: T): T = a.exchange(v)
    fun compareAndSet(from: T, to: T): Boolean = a.compareAndSet(from, to)
}
