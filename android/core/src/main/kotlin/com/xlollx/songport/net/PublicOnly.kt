package com.xlollx.songport.net

import com.xlollx.songport.plugins.PluginNet
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.net.UnknownHostException

/**
 * Pasted links that may lead to the internet only. On Desktop a phone let in over the network can paste a
 * link to a playlist, and this computer opens it: without this it would open, for the phone, its own
 * 127.0.0.1 pages, the router's, the NAS's. [applies] says for which addresses (none in the app and on a
 * server); for those, each address a name leads to is looked at when the call is made, so a name that
 * changes its answer does not pass, and at every redirect.
 */
object PublicOnly {
    /** Whether the link asked first, before any redirect, is held to it. */
    @Volatile var applies: (HttpUrl) -> Boolean = { false }

    class Refused(host: String) : UnknownHostException("$host is on the home network or on this computer: a link sent from a phone may only lead to the internet")

    /** The client for a call that starts at [url], or null when nothing holds it. Its redirects are for [Http.open] to follow. */
    fun clientFor(url: HttpUrl): OkHttpClient? = if (applies(url)) client else null

    private val client: OkHttpClient by lazy {
        // Never through a proxy: the name looked at would be the proxy's.
        Http.noRedirects.newBuilder().proxy(Proxy.NO_PROXY).dns(Names).addInterceptor { chain ->
            // A number written in the address is not looked up, so [Names] never sees it.
            val host = chain.request().url.host
            literal(host)?.let { if (!outside(it)) throw Refused(host) }
            chain.proceed(chain.request())
        }.build()
    }

    private object Names : Dns {
        override fun lookup(hostname: String): List<InetAddress> = Dns.SYSTEM.lookup(hostname).onEach { if (!outside(it)) throw Refused(hostname) }
    }

    /** The address [host] is, when it is one and not a name: nothing is looked up. */
    fun literal(host: String): InetAddress? =
        if (':' in host || host.isNotEmpty() && host.all { it.isDigit() || it == '.' }) runCatching { InetAddress.getByName(host) }.getOrNull() else null

    /** Whether [a] is on the internet: not a home's, not this computer's, not a neighbour's whose public address is of the same network. */
    fun outside(a: InetAddress): Boolean = a in forTests || PluginNet.isPublicAddress(a) && !near(a)

    /** Addresses the tests take for the internet. */
    @Volatile internal var forTests: Set<InetAddress> = emptySet()

    private fun near(a: InetAddress): Boolean = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence().flatMap { it.interfaceAddresses.asSequence() }
            .any { own -> sameNet(own.address.address, a.address, own.networkPrefixLength.toInt()) }
    }.getOrDefault(true)

    fun sameNet(own: ByteArray, other: ByteArray, prefix: Int): Boolean {
        if (own.size != other.size || prefix <= 0) return false
        return (0 until minOf(prefix, own.size * 8)).all { i -> (own[i / 8].toInt() xor other[i / 8].toInt()) and (0x80 shr (i % 8)) == 0 }
    }
}
