package com.xlollx.songport.server

import org.junit.rules.ExternalResource
import java.net.InetSocketAddress
import java.net.Socket

/**
 * A port where nobody answers, for as long as the test runs: a connection to it is refused at once. Held by a socket
 * that never listens. One taken and given back is anybody's: now and then the system gave it to the next server of the
 * same test, which answered.
 */
class ClosedPort : ExternalResource() {
    private val held = Socket()
    val port: Int get() { if (!held.isBound) held.bind(InetSocketAddress(0)); return held.localPort }
    override fun after() = held.close()
}
