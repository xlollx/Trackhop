package com.xlollx.songport.plugins

import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * Where a plugin at a fixed address, and the plugin list, are called: never at a device of the home. With IPv6 a printer
 * or a router has an address like any other of the internet's, in the part its provider gave the house, and nothing in it says so.
 */
class PluginNetAddressesTest {
    /** As the system's resolver may give it: an Inet6Address stays one, an IPv4 one inside it too. */
    private fun a(s: String): InetAddress = InetAddress.getByName(s)
    private fun v6(vararg parts: Int): InetAddress = Inet6Address.getByAddress(null, ByteArray(16) { i -> (parts[i / 2] shr (if (i % 2 == 0) 8 else 0)).toByte() }, -1)

    private fun called(vararg all: InetAddress): List<InetAddress> = PluginNet.Companion.PublicDns(object : Dns { override fun lookup(hostname: String) = all.toList() }).lookup("plugin.example.org")
    private fun refused(vararg all: InetAddress): String = assertThrows(all.joinToString { it.hostAddress!! }, UnknownHostException::class.java) { called(*all) }.message!!

    private val outside = a("185.199.108.153")

    @Test fun anAddressLikeAnyOtherMayBeADeviceOfTheHome() {
        for (home in listOf("2a02:6b67:d41e:9700:1a2b:3cff:fe4d:5e6f", "2003:e4:7f0f:1200::1", "2606:4700:4700::1111", "2001:db8::1")) {
            assertTrue(home, "IPv6" in refused(a(home)))
            assertEquals("the same name's other address", listOf(outside), called(a(home), outside))
        }
    }

    /** 6to4 says whose house it is in: the one whose public address it carries. Teredo is a computer behind a router. */
    @Test fun aTunnelLeadsHome() {
        for (tunnel in listOf("2002:5d29:0c07::1", "2002:5d29:0c07:1::c0a8:101", "2001:0:4136:e378:8000:63bf:3fff:fdd2", "2002:c0a8:0101::1")) refused(a(tunnel))
        assertEquals(listOf(outside), called(a("2002:5d29:0c07::1"), outside))
    }

    /** What is surely of the home refuses the whole name, whatever else it has. */
    @Test fun aHomeAddressRefusesTheName() {
        val sure = listOf(
            "::1", "::", "fe80::1", "fec0::1", "ff02::1", "fc00::1", "fd12:3456:789a::1", // this device, the link, the site, everybody, unique local
            "127.0.0.1", "10.0.0.2", "192.168.1.1", "172.16.0.1", "169.254.169.254", "100.64.0.1", "0.0.0.0",
            "64:ff9b::192.168.1.1", "64:ff9b::a9fe:a9fe", "64:ff9b:1::1", "64:ff9b:1::8.8.8.8", // NAT64 to a private one, and for local use
            "::192.168.1.1", "2002:c0a8:101::1",
        ).map(::a) + v6(0, 0, 0, 0, 0, 0xffff, 0xc0a8, 0x0101) + v6(0, 0, 0, 0, 0, 0xffff, 0x7f00, 1)
        for (home in sure) {
            assertTrue(refused(home), "private or local" in refused(home))
            assertTrue("with a public one beside it", "private or local" in refused(outside, home))
        }
    }

    /** The two forms that say themselves which IPv4 address they lead to: a network with IPv6 alone (NAT64) keeps its plugins. */
    @Test fun aPublicIpv4InsideIpv6IsCalled() {
        val nat64 = a("64:ff9b::185.199.108.153")
        assertTrue(nat64 is Inet6Address)
        assertEquals(listOf(nat64), called(nat64))
        assertEquals("in the order the system prefers", listOf(nat64, outside), called(nat64, a("2606:4700:4700::1111"), outside))
        val mapped = v6(0, 0, 0, 0, 0, 0xffff, 0xb9c7, 0x6c99)
        assertEquals(1, called(mapped).size)
        refused(a("::185.199.108.153"))
    }

    @Test fun ipv4IsAsBefore() {
        assertTrue(outside is Inet4Address)
        assertEquals(listOf(outside, a("185.199.109.153")), called(outside, a("185.199.109.153")))
    }
}
