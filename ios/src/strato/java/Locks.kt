package java.util.concurrent.locks

/** The one of the engine's own lock, with a wait that ends. */
class ReentrantLock {
    private val own = com.xlollx.songport.ios.newLock()
    fun lock() = own.lock()
    fun unlock() = own.unlock()
    fun tryLock(): Boolean = own.tryLock()
    fun tryLock(n: Long, unit: java.util.concurrent.TimeUnit): Boolean {
        val end = java.lang.System.currentTimeMillis() + unit.toMillis(n)
        while (!own.tryLock()) { if (java.lang.System.currentTimeMillis() >= end) return false; java.lang.Thread.sleep(5) }
        return true
    }
}
