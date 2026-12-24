@file:OptIn(kotlin.native.concurrent.ObsoleteWorkersApi::class)

package java.util.concurrent

import com.xlollx.songport.ios.alone
import com.xlollx.songport.ios.newLock
import kotlin.native.concurrent.Worker

typealias CancellationException = kotlin.coroutines.cancellation.CancellationException

/** A lock for every access; the views (keys, values, entries) are copies for reading, as a walk through them must not see a change. */
class ConcurrentHashMap<K : Any, V : Any> : AbstractMutableMap<K, V>() {
    private val map = LinkedHashMap<K, V>()
    private val lock = newLock()
    override val size: Int get() = lock.alone { map.size }
    override fun isEmpty(): Boolean = size == 0
    override fun get(key: K): V? = lock.alone { map[key] }
    override fun containsKey(key: K): Boolean = lock.alone { map.containsKey(key) }
    override fun put(key: K, value: V): V? = lock.alone { map.put(key, value) }
    override fun remove(key: K): V? = lock.alone { map.remove(key) }
    override fun clear() = lock.alone { map.clear() }
    fun putIfAbsent(key: K, value: V): V? = lock.alone { map[key] ?: run { map[key] = value; null } }
    fun getOrPut(key: K, make: () -> V): V = get(key) ?: make().let { putIfAbsent(key, it) ?: it }
    fun computeIfAbsent(key: K, make: (K) -> V): V = lock.alone { map.getOrPut(key) { make(key) } }
    fun merge(key: K, value: V, join: (V, V) -> V?): V? = lock.alone {
        val now = map[key]?.let { join(it, value) } ?: if (map[key] == null) value else null
        if (now == null) map.remove(key) else map[key] = now
        now
    }
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> get() = object : AbstractMutableSet<MutableMap.MutableEntry<K, V>>() {
        private val copy = lock.alone { map.entries.map { Entry(it.key, it.value) } }
        override val size: Int get() = copy.size
        override fun add(element: MutableMap.MutableEntry<K, V>): Boolean = throw UnsupportedOperationException()
        override fun iterator() = object : MutableIterator<MutableMap.MutableEntry<K, V>> {
            private var i = 0
            override fun hasNext() = i < copy.size
            override fun next(): MutableMap.MutableEntry<K, V> = copy[i++]
            override fun remove() { this@ConcurrentHashMap.remove(copy[i - 1].key) }
        }
    }
    private inner class Entry(override val key: K, private var v: V) : MutableMap.MutableEntry<K, V> {
        override val value: V get() = v
        override fun setValue(newValue: V): V { val old = v; v = newValue; put(key, newValue); return old }
        override fun equals(other: Any?): Boolean = other is Map.Entry<*, *> && other.key == key && other.value == v
        override fun hashCode(): Int = key.hashCode() xor v.hashCode()
    }
    companion object { fun <T : Any> newKeySet(): MutableSet<T> = KeySet() }
    private class KeySet<T : Any> : AbstractMutableSet<T>() {
        private val map = ConcurrentHashMap<T, Boolean>()
        override val size: Int get() = map.size
        override fun contains(element: T): Boolean = map.containsKey(element)
        override fun add(element: T): Boolean = map.put(element, true) == null
        override fun remove(element: T): Boolean = map.remove(element) != null
        override fun clear() = map.clear()
        override fun iterator(): MutableIterator<T> = map.keys.iterator()
    }
}

enum class TimeUnit(private val ms: Long) {
    MILLISECONDS(1), SECONDS(1_000), MINUTES(60_000), HOURS(3_600_000), DAYS(86_400_000);
    fun toMillis(n: Long): Long = n * ms
}

fun interface Runnable { fun run() }
fun interface ThreadFactory { fun newThread(work: () -> Unit): java.lang.Thread }
interface Future<T> { fun get(): T = get(1, TimeUnit.DAYS); fun get(n: Long, unit: TimeUnit): T; fun cancel(running: Boolean): Boolean }
interface ScheduledFuture<T> : Future<T>
interface ExecutorService {
    fun execute(work: () -> Unit)
    fun <T> submit(work: () -> T): Future<T>
    val isShutdown: Boolean
    /** No new work from now on; what was given before is still done. */
    fun shutdown()
}
class RejectedExecutionException(message: String) : Exception(message)
interface ScheduledExecutorService : ExecutorService { fun schedule(work: () -> Unit, n: Long, unit: TimeUnit): ScheduledFuture<*> }
object Executors {
    fun newFixedThreadPool(n: Int): ExecutorService = Threads(n)
    fun newFixedThreadPool(n: Int, make: ThreadFactory): ExecutorService = Threads(n)
    fun newSingleThreadExecutor(make: ThreadFactory): ExecutorService = Threads(1)
    fun newSingleThreadScheduledExecutor(): ScheduledExecutorService = Threads(1)
}

/** Threads of Kotlin/Native, each started when it is first needed; the work goes to the one with the least to do. */
private class Threads(n: Int) : ScheduledExecutorService {
    private val all = arrayOfNulls<Worker>(n)
    private val load = IntArray(n)
    private val lock = newLock()
    private var closed = false
    override val isShutdown: Boolean get() = lock.alone { closed }
    override fun shutdown() { if (lock.alone { !closed.also { closed = true } }) all.forEach { it?.requestTermination(processScheduledJobs = true) } }
    override fun execute(work: () -> Unit) { schedule(work, 0, TimeUnit.MILLISECONDS) }
    override fun <T> submit(work: () -> T): Future<T> = later(work, 0, TimeUnit.MILLISECONDS)
    override fun schedule(work: () -> Unit, n: Long, unit: TimeUnit): ScheduledFuture<*> = later(work, n, unit)
    private fun <T> later(work: () -> T, n: Long, unit: TimeUnit): ScheduledFuture<T> {
        if (isShutdown) throw RejectedExecutionException("shut down")
        val job = Job(work)
        val i = lock.alone { val i = load.indices.minBy { load[it] }; load[i]++; i }
        val w = lock.alone { all[i] ?: Worker.start().also { all[i] = it } }
        w.executeAfter(unit.toMillis(n) * 1000) { try { job.run() } finally { lock.alone { load[i]-- } } }
        return job
    }
    private class Job<T>(private val work: () -> T) : ScheduledFuture<T> {
        /** 0 waiting, 1 started, 2 done, 3 called off. */
        private val state = java.util.concurrent.atomic.AtomicInteger(0)
        private var made: Result<T>? = null
        private val lock = newLock()
        fun run() {
            if (!lock.alone { (state.get() == 0).also { if (it) state.set(1) } }) return
            made = runCatching(work)
            state.set(2)
        }
        override fun cancel(running: Boolean): Boolean = lock.alone { (state.get() == 0).also { if (it) state.set(3) } }
        override fun get(n: Long, unit: TimeUnit): T {
            var left = unit.toMillis(n)
            while (state.get() < 2) { if (left <= 0) throw Exception("not done in time"); java.lang.Thread.sleep(5); left -= 5 }
            return (made ?: throw CancellationException("called off")).getOrThrow()
        }
    }
}

class LinkedBlockingQueue
class TimeoutException(message: String? = null) : Exception(message)
class ExecutionException(cause: Throwable) : Exception(cause.message, cause)
/** A copy at each change: a walk through it never sees one. */
class CopyOnWriteArrayList<T> : AbstractMutableList<T>() {
    private var all: List<T> = emptyList()
    private val lock = newLock()
    override val size: Int get() = lock.alone { all }.size
    override fun get(index: Int): T = lock.alone { all }[index]
    override fun set(index: Int, element: T): T = lock.alone { val old = all[index]; all = all.toMutableList().also { it[index] = element }; old }
    override fun add(index: Int, element: T) = lock.alone { all = all.toMutableList().also { it.add(index, element) } }
    override fun removeAt(index: Int): T = lock.alone { val old = all[index]; all = all.toMutableList().also { it.removeAt(index) }; old }
    override fun iterator(): MutableIterator<T> { val now = lock.alone { all }; var i = 0; return object : MutableIterator<T> { override fun hasNext() = i < now.size; override fun next() = now[i++]; override fun remove() = throw UnsupportedOperationException() } }
}
/** A piece of work on a thread of its own, waited for up to a limit. */
class CompletableFuture<T> private constructor(work: () -> T) {
    private val done = java.util.concurrent.atomic.AtomicBoolean(); private var result: Result<T>? = null
    init { java.lang.Thread({ result = runCatching(work); done.set(true) }).start() }
    fun get(n: Long, unit: TimeUnit): T {
        val end = java.lang.System.currentTimeMillis() + unit.toMillis(n)
        while (!done.get()) { if (java.lang.System.currentTimeMillis() > end) throw TimeoutException(); java.lang.Thread.sleep(5) }
        return result!!.getOrElse { throw ExecutionException(it) }
    }
    companion object { fun <T> supplyAsync(work: () -> T) = CompletableFuture(work) }
}
/** As many threads as [max]; they stay: a few idle ones cost little, and an app has one engine. */
class ThreadPoolExecutor private constructor(threads: ExecutorService) : ExecutorService by threads {
    constructor(core: Int, max: Int, keep: Long, unit: TimeUnit, queue: LinkedBlockingQueue, make: ThreadFactory) : this(Threads(max))
    constructor(core: Int, max: Int, keep: Long, unit: TimeUnit, queue: LinkedBlockingQueue) : this(Threads(max))
    fun allowCoreThreadTimeOut(on: Boolean) = Unit
}
/** A door that opens once [n] have counted. */
class CountDownLatch(n: Int) {
    private val left = java.util.concurrent.atomic.AtomicInteger(n)
    val count: Long get() = left.get().coerceAtLeast(0).toLong()
    fun countDown() { left.decrementAndGet() }
    fun await() { while (left.get() > 0) java.lang.Thread.sleep(2) }
    fun await(n: Long, unit: TimeUnit): Boolean {
        val end = java.lang.System.nanoTime() + unit.toMillis(n) * 1_000_000
        while (left.get() > 0) { if (java.lang.System.nanoTime() > end) return false; java.lang.Thread.sleep(2) }
        return true
    }
}
