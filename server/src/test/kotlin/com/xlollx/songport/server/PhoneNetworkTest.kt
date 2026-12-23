package com.xlollx.songport.server

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/** Which network the computer is on, from what each system prints; Tailscale's answers; which tools a phone has; a server's address. */
class PhoneNetworkTest {
    private val askBefore = Tailnet.ask
    @After fun back() { Tailnet.ask = askBefore }

    @Test fun theRouterOnWindowsWhateverTheLanguage() {
        val route = "===========================================================================\r\nElenco interfacce\r\n 12...aa bb cc dd ee ff ......Intel(R) Wi-Fi 6\r\n\r\nIPv4 Tabella route\r\nRoute attive:\r\n" +
            "     Indirizzo rete             Mask          Gateway     Interfaccia Metrica\r\n          0.0.0.0          0.0.0.0      192.168.1.1     192.168.1.20     35\r\n" +
            "          0.0.0.0        128.0.0.0         10.8.0.1         10.8.0.2      3\r\n        127.0.0.0        255.0.0.0         On-link         127.0.0.1    331\r\nRoute permanenti:\r\n  Nessuna\r\n"
        assertEquals(listOf("192.168.1.1"), PhoneNetwork.gatewaysWindows(route))
        val arp = "\r\nInterfaccia: 192.168.1.20 --- 0xc\r\n  Indirizzo Internet    Indirizzo fisico      Tipo\r\n  192.168.1.1           A0-B1-c2-d3-e4-f5     dinamico\r\n  192.168.1.10          11-22-33-44-55-66     dinamico\r\n"
        assertEquals("a0:b1:c2:d3:e4:f5", PhoneNetwork.macIn(arp, "192.168.1.1"))
        assertNull(PhoneNetwork.macIn(arp, "192.168.1.2"))
    }

    @Test fun theRouterOnMac() {
        val netstat = "Routing tables\n\nInternet:\nDestination        Gateway            Flags               Netif Expire\ndefault            192.168.178.1      UGScg                 en0\ndefault            link#22            UCSIg           utun4\n127                127.0.0.1          UCS                   lo0\n"
        assertEquals(listOf("192.168.178.1"), PhoneNetwork.gatewaysMac(netstat))
        assertEquals("3c:a6:02:0f:01:9e", PhoneNetwork.macIn("? (192.168.178.1) at 3c:a6:2:f:1:9e on en0 ifscope [ethernet]\n", "192.168.178.1"))
        assertNull(PhoneNetwork.macIn("? (192.168.178.1) at (incomplete) on en0 ifscope [ethernet]\n", "192.168.178.1"))
        assertNull(PhoneNetwork.macIn("192.168.178.1 (192.168.178.1) -- no entry\n", "192.168.178.1"))
    }

    @Test fun theRouterOnLinux() {
        val route = "Iface\tDestination\tGateway \tFlags\tRefCnt\tUse\tMetric\tMask\t\tMTU\tWindow\tIRTT\nwlan0\t00000000\t0101A8C0\t0003\t0\t0\t600\t00000000\t0\t0\t0\ntun0\t00000000\t00000000\t0001\t0\t0\t50\t00000000\t0\t0\t0\nwlan0\t0001A8C0\t00000000\t0001\t0\t0\t600\t00FFFFFF\t0\t0\t0\n"
        assertEquals(listOf("192.168.1.1"), PhoneNetwork.gatewaysLinux(route))
        val arp = "IP address       HW type     Flags       HW address            Mask     Device\n192.168.1.1      0x1         0x2         a0:b1:c2:d3:e4:f5     *        wlan0\n192.168.1.9      0x1         0x0         00:00:00:00:00:00     *        wlan0\n"
        assertEquals("a0:b1:c2:d3:e4:f5", PhoneNetwork.macLinux(arp, "192.168.1.1"))
        assertNull(PhoneNetwork.macLinux(arp, "192.168.1.9"))
        assertEquals(emptyList<String>(), PhoneNetwork.gatewaysLinux(""))
    }

    @Test fun cableAndWifiAreOneNetworkACafeIsAnother() {
        val a = HomeNet("eth0", InetAddress.getByName("192.168.1.20"), "192.168.1.1", "a0:b1:c2:d3:e4:f5")
        assertEquals(a.id, a.copy(card = "wlan0", address = InetAddress.getByName("192.168.1.31")).id)
        assertFalse(a.id == a.copy(gatewayMac = "a0:b1:c2:d3:e4:f6").id)
        assertNull(a.copy(gatewayMac = null).id)
        assertEquals("192.168.1.x", a.label)
        assertTrue(PhoneNetwork.sameSubnet(InetAddress.getByName("172.20.10.2"), "172.20.10.1", 28))
        assertFalse(PhoneNetwork.sameSubnet(InetAddress.getByName("192.168.1.20"), "192.168.2.1", 24))
        for (card in listOf("docker0", "br-1a2b", "veth12", "tun0", "utun4", "wg0", "tailscale0", "vboxnet0", "virbr0")) assertTrue(card, PhoneNetwork.virtual(card, card))
        assertTrue(PhoneNetwork.virtual("eth7", "VirtualBox Host-Only Ethernet Adapter")); assertTrue(PhoneNetwork.virtual("net3", "WireGuard Tunnel"))
        for (card in listOf("eth0", "wlan0", "enp3s0", "en0", "br0", "wlp2s0")) assertFalse(card, PhoneNetwork.virtual(card, "Intel(R) Wi-Fi 6 AX201"))
        // Hyper-V moves the real card's address onto its own: told from WSL's by having a router, not by name.
        assertFalse(PhoneNetwork.virtual("eth9", "Hyper-V Virtual Ethernet Adapter #2"))
    }

    @Test fun theComputersNameAnswersOnlyIfItIsOne() {
        assertEquals("desk-1.local", PhoneNetwork.localNameOf("DESK-1\n"))
        for (bad in listOf(null, "", "a b", "a.b", "-a", "<b>", "a".repeat(64))) assertNull(PhoneNetwork.localNameOf(bad))
    }

    @Test fun tailscaleSaysItsNameAndWhatItServes() {
        val status = """{"BackendState":"Running","Self":{"DNSName":"Desk.tail1234.ts.net."},"CertDomains":["desk.tail1234.ts.net"]}"""
        fun serve(port: Int, funnel: Boolean) = """{"TCP":{"443":{"HTTPS":true}},"Web":{"desk.tail1234.ts.net:443":{"Handlers":{"/":{"Proxy":"http://127.0.0.1:$port"}}}}${if (funnel) ""","AllowFunnel":{"desk.tail1234.ts.net:443":true}""" else ""}}"""
        fun look(st: String?, sv: String?) = run { Tailnet.ask = { if (it.first() == "status") st else sv }; Tailnet.look(8643) }
        look(status, serve(8643, false))!!.let { assertEquals("desk.tail1234.ts.net", it.name); assertTrue(it.running && it.serves && it.https); assertFalse(it.funnel) }
        assertTrue(look(status, serve(8643, true))!!.funnel)
        assertFalse(look(status, serve(18643, false))!!.serves); assertFalse(look(status, serve(80, true))!!.funnel)
        assertFalse(look(status, "{}")!!.serves); assertFalse(look(status, null)!!.serves)
        assertFalse(look("""{"BackendState":"NeedsLogin","Self":null,"CertDomains":null}""", null)!!.running)
        assertNull(look(null, null)); assertNull(look("not json", null))
        assertEquals("a-b.tail1.ts.net", Tailnet.name(" https://A-b.tail1.ts.net/x "))
        for (bad in listOf(null, "", "ts.net", "desk.ts.net", "desk.tail1.ts.net.evil.example", "evil.example", "a b.tail1.ts.net", "*.tail1.ts.net")) assertNull(bad, Tailnet.name(bad))
        for (ok in listOf("100.64.0.1", "100.127.255.254", "fd7a:115c:a1e0::1")) assertTrue(ok, Tailnet.address(ok) != null)
        for (bad in listOf(null, "", "100.128.0.1", "100.63.0.1", "8.8.8.8", "fd7a:115c:a1e1::1", "192.168.1.1", "localhost", "100.64.0.1, 8.8.8.8")) assertNull(bad, Tailnet.address(bad))
    }

    /** A new tool has to be thought about: it goes in one of the two lists of PhoneRules, and until then a phone does not have it. */
    @Test fun everyToolIsAllowedOrRefusedOnPurpose() {
        val src = java.io.File("src/main/kotlin/com/xlollx/songport/server")
        fun branches(file: String, from: String) = src.resolve(file).readText().substringAfter(from).substringBefore("else ->").let { Regex("^\\s*((?:\"[a-z]+\"(?:, )?)+) ->", RegexOption.MULTILINE).findAll(it).flatMap { m -> Regex("[a-z]+").findAll(m.groupValues[1]).map { w -> w.value } }.toSet() }
        val tools = branches("Files.kt", "fun Web.tools(") + branches("DiscoverV2.kt", "fun Web.v2Tool(")
        assertTrue(tools.toString(), tools.size > 35 && "backup" in tools && "hopback" in tools)
        assertEquals("in neither list", emptySet<String>(), tools - PhoneRules.TOOLS - PhoneRules.TOOLS_REFUSED.keys)
        assertEquals("in a list, but no tool", emptySet<String>(), PhoneRules.TOOLS + PhoneRules.TOOLS_REFUSED.keys - tools)
    }

    @Test fun aServersAddressIsTheOneTheBrowserUses() {
        val base = "http://127.0.0.1:8080"
        assertEquals("http://192.168.1.20:8080", serverAddress("192.168.1.20:8080", null, base))
        assertEquals("http://nas:8080", serverAddress("nas:8080", null, base))
        assertEquals("https://t.example.org", serverAddress("t.example.org", "https", base))
        assertEquals("https://example.org/trackhop", serverAddress("example.org", null, "https://example.org/trackhop"))
        for (local in listOf(null, "localhost:8080", "127.0.0.1:8080", "[::1]:8080", "0.0.0.0:8080", "\"><script>", "a b")) assertNull(local, serverAddress(local, null, base))
    }
}
