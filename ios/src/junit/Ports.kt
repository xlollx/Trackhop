package java.net

/** Only to find a port nobody listens on: opened and closed. A test that wants to answer by hand on it stays out (elenchi/prove-fuori.txt). */
class ServerSocket(port: Int) : AutoCloseable {
    private val door = com.sun.net.httpserver.HttpServer.create(InetSocketAddress("127.0.0.1", port), 0).also { it.start() }
    val localPort: Int = door.address.port
    override fun close() = door.stop(0)
}

/** The system's proxies as Java asks for them: nobody asks here, and the tests see that nobody did. */
abstract class SocketAddress
abstract class ProxySelector {
    abstract fun select(uri: URI): List<Proxy>
    abstract fun connectFailed(uri: URI, sa: SocketAddress, e: java.io.IOException)
    companion object { private var now: ProxySelector? = null; fun getDefault(): ProxySelector? = now; fun setDefault(p: ProxySelector?) { now = p } }
}
