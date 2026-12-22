@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package java.util.concurrent.atomic

import kotlin.concurrent.atomics.AtomicBoolean as KBoolean
import kotlin.concurrent.atomics.AtomicInt as KInt
import kotlin.concurrent.atomics.AtomicLong as KLong
import kotlin.concurrent.atomics.AtomicReference as KReference

class AtomicBoolean(v: Boolean = false) {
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
}
class AtomicLong(v: Long = 0) {
    private val a = KLong(v)
    fun get(): Long = a.load()
    fun set(v: Long) = a.store(v)
    fun addAndGet(n: Long): Long = a.addAndFetch(n)
    fun incrementAndGet(): Long = a.addAndFetch(1)
}
class AtomicReference<T>(v: T) {
    private val a = KReference(v)
    fun get(): T = a.load()
    fun set(v: T) = a.store(v)
}
