package kotlin.concurrent

/** The JVM's own `thread { }`. */
fun thread(start: Boolean = true, isDaemon: Boolean = false, contextClassLoader: Any? = null, name: String? = null, priority: Int = -1, block: () -> Unit): java.lang.Thread =
    java.lang.Thread(block, name.orEmpty()).also { it.isDaemon = isDaemon; if (start) it.start() }
