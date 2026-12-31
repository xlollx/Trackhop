package java.net

/** The system's proxies as Java asks for them: nobody asks here, and the tests see that nobody did. */
abstract class SocketAddress
abstract class ProxySelector {
    abstract fun select(uri: URI): List<Proxy>
    abstract fun connectFailed(uri: URI, sa: SocketAddress, e: java.io.IOException)
    companion object { private var now: ProxySelector? = null; fun getDefault(): ProxySelector? = now; fun setDefault(p: ProxySelector?) { now = p } }
}
