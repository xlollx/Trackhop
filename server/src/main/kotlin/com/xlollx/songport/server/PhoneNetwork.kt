package com.xlollx.songport.server

import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * One address of this computer on a network with a router. [gatewayMac] is the router's own hardware
 * address, what tells a home from a café that hands out the same 192.168.1.x; null where it cannot be read.
 */
internal data class HomeNet(val card: String, val address: InetAddress, val gateway: String, val gatewayMac: String?, val prefix: Int = 24) {
    val ip: String get() = address.hostAddress
    /** This address on this card with this router, whoever the router really is. */
    val signature: String get() = "$card|$ip|$gateway"
    /** The network itself, the same through cable and Wi-Fi; null when it cannot be recognised. */
    val id: String? get() = gatewayMac?.let { PhoneNetwork.sha256("network\n$gateway\n$it") }
    /** "192.168.1.x", for a person. */
    val label: String get() = ip.substringBeforeLast('.') + ".x"
}

/** What the door asks about the network; the tests answer in its place. */
internal interface NetworkLook {
    /** Cheap: what changes when a cable, a Wi-Fi or a lease does. */
    fun signature(): String
    /** The addresses a phone of the same network could use, with their router looked up. */
    fun networks(): List<HomeNet>
}

/**
 * Which network this computer is on, from what the system says: Java knows the addresses but not the
 * router, so that comes from /proc (Linux) or from route, arp and netstat (Windows, macOS), whose
 * numbers read the same in every language. IPv4 only: a home's IPv6 addresses are often public ones.
 */
internal object PhoneNetwork : NetworkLook {
    /** Cards that are no way to a phone: containers, virtual machines, tunnels. */
    private val VIRTUAL_NAME = Regex("^(docker|br-|veth|virbr|vmnet|vboxnet|tun|tap|utun|wg|ppp|zt|tailscale|ham|awdl|llw|lxc|cni|flannel|podman)", RegexOption.IGNORE_CASE)
    private val VIRTUAL_TITLE = Regex("virtualbox|vmware|tap-|wintun|wireguard|tailscale|zerotier|openvpn|nordlynx|hamachi", RegexOption.IGNORE_CASE)
    private const val IP = """(\d{1,3}(?:\.\d{1,3}){3})"""
    private val os = System.getProperty("os.name").orEmpty()
    private val windows get() = os.startsWith("Windows", ignoreCase = true)
    private val mac get() = os.startsWith("Mac", ignoreCase = true)

    fun virtual(name: String, title: String?): Boolean = VIRTUAL_NAME.containsMatchIn(name) || VIRTUAL_TITLE.containsMatchIn(title.orEmpty())

    private class Own(val card: String, val address: Inet4Address, val prefix: Int)

    private fun own(): List<Own> = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { runCatching { it.isUp && !it.isLoopback && !it.isPointToPoint && !virtual(it.name, it.displayName) }.getOrDefault(false) }
            .flatMap { card -> card.interfaceAddresses.asSequence().map { card to it } }
            .mapNotNull { (card, a) -> (a.address as? Inet4Address)?.takeIf { privateV4(it) }?.let { Own(card.name, it, a.networkPrefixLength.toInt()) } }
            .toList()
    }.getOrDefault(emptyList())

    override fun signature(): String = own().map { "${it.card}|${it.address.hostAddress}/${it.prefix}" }.sorted().joinToString(",")

    override fun networks(): List<HomeNet> {
        val mine = own()
        if (mine.isEmpty()) return emptyList()
        val gateways = gateways()
        return mine.mapNotNull { o ->
            val gw = gateways.firstOrNull { it != o.address.hostAddress && sameSubnet(o.address, it, o.prefix) } ?: return@mapNotNull null
            HomeNet(o.card, o.address, gw, macOf(gw), o.prefix)
        }
    }

    /** 10/8, 172.16/12 and 192.168/16: what a home's router hands out. Not 100.64/10, not link-local, not loopback. */
    fun privateV4(a: InetAddress?): Boolean = a is Inet4Address && a.isSiteLocalAddress

    /**
     * A device of [net] itself: an address of its own numbers. Not any private address (a container or a
     * virtual machine of this computer, a VPN, a second router's side), and not the router: what comes in
     * its name was passed on by it, from who knows where.
     */
    fun neighbour(net: HomeNet, peer: InetAddress): Boolean = privateV4(peer) && peer.hostAddress != net.gateway && sameSubnet(net.address, peer.hostAddress, net.prefix)

    fun sameSubnet(own: InetAddress, other: String, prefix: Int): Boolean {
        if (prefix !in 1..32) return false
        val a = bits(own.hostAddress) ?: return false
        val b = bits(other) ?: return false
        val mask = -1 shl (32 - prefix)
        return a and mask == b and mask
    }

    private fun bits(ip: String): Int? = ip.split('.').map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return null }
        .takeIf { it.size == 4 }?.fold(0) { acc, n -> (acc shl 8) or n }

    // ------------------------------------------------------------------ the router

    private fun gateways(): List<String> = when {
        windows -> gatewaysWindows(run(listOf(system32("route.exe"), "print", "-4")).orEmpty())
        mac -> gatewaysMac(run(listOf("/usr/sbin/netstat", "-rn", "-f", "inet")).orEmpty())
        else -> gatewaysLinux(runCatching { File("/proc/net/route").readText() }.getOrDefault(""))
    }.distinct()

    private fun macOf(gateway: String): String? {
        readMac(gateway)?.let { return it }
        // Nobody spoke to the router lately (just awake, just connected): one packet makes the system ask who it is.
        repeat(3) {
            runCatching { DatagramSocket().use { s -> s.send(DatagramPacket(ByteArray(1), 1, InetAddress.getByName(gateway), 9)) } }
            Thread.sleep(250)
            readMac(gateway)?.let { return it }
        }
        return null
    }

    private fun readMac(gateway: String): String? = when {
        windows -> macIn(run(listOf(system32("arp.exe"), "-a", gateway)).orEmpty(), gateway)
        mac -> macIn(run(listOf("/usr/sbin/arp", "-n", gateway)).orEmpty(), gateway)
        else -> macLinux(runCatching { File("/proc/net/arp").readText() }.getOrDefault(""), gateway)
    }

    /** `route print -4`: "0.0.0.0  0.0.0.0  192.168.1.1  192.168.1.20  35", whatever the language around it. */
    fun gatewaysWindows(output: String): List<String> =
        Regex("""^\s*0\.0\.0\.0\s+0\.0\.0\.0\s+$IP\s+$IP\s+\d+\s*$""", RegexOption.MULTILINE).findAll(output.replace("\r", "")).map { it.groupValues[1] }.toList()

    /** `netstat -rn -f inet`: "default  192.168.1.1  UGScg  en0". */
    fun gatewaysMac(output: String): List<String> =
        Regex("""^default\s+$IP\s""", RegexOption.MULTILINE).findAll(output).map { it.groupValues[1] }.toList()

    /** /proc/net/route: the lines to 0.0.0.0/0 through a router (flag 2), addresses in hexadecimal, last byte first. */
    fun gatewaysLinux(text: String): List<String> = text.lines().drop(1).mapNotNull { line ->
        val f = line.trim().split(Regex("\\s+"))
        if (f.size < 8 || f[1] != "00000000" || f[7] != "00000000") return@mapNotNull null
        if ((f[3].toIntOrNull(16) ?: 0) and 2 == 0) return@mapNotNull null
        val v = f[2].toLongOrNull(16) ?: return@mapNotNull null
        (0..3).joinToString(".") { ((v shr (8 * it)) and 0xff).toString() }
    }

    /** The hardware address on the line of `arp` that names [gateway]: "aa-bb-…" (Windows) or "a:b:…" (macOS). */
    fun macIn(output: String, gateway: String): String? = output.lines()
        .filter { Regex("""(?<![\d.])${Regex.escape(gateway)}(?![\d.])""").containsMatchIn(it) }
        .firstNotNullOfOrNull { Regex("""(?<![0-9A-Fa-f:-])([0-9A-Fa-f]{1,2}(?:[:-][0-9A-Fa-f]{1,2}){5})(?![0-9A-Fa-f:-])""").find(it) }
        ?.let { normalMac(it.groupValues[1]) }

    fun macLinux(text: String, gateway: String): String? = text.lines().drop(1).map { it.trim().split(Regex("\\s+")) }
        .firstOrNull { it.size >= 6 && it[0] == gateway && (it[2].removePrefix("0x").toIntOrNull(16) ?: 0) and 2 != 0 }?.let { normalMac(it[3]) }

    private fun normalMac(s: String): String? = s.split(':', '-').joinToString(":") { it.padStart(2, '0').lowercase() }
        .takeIf { it != "00:00:00:00:00:00" && it != "ff:ff:ff:ff:ff:ff" }

    // ------------------------------------------------------------------ small things

    /** This computer's name on the home network ("desk.local"), where it answers to one (Bonjour, Avahi, Windows 10+); null otherwise. */
    val localName: String? by lazy {
        val raw = when {
            windows -> System.getenv("COMPUTERNAME")
            mac -> run(listOf("/usr/sbin/scutil", "--get", "LocalHostName"))
            File("/run/avahi-daemon").isDirectory -> runCatching { File("/etc/hostname").readText() }.getOrNull()
            else -> null
        }
        localNameOf(raw)
    }

    fun localNameOf(raw: String?): String? = raw?.trim()?.lowercase()?.takeIf { Regex("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?").matches(it) }?.let { "$it.local" }

    private fun system32(exe: String) = File(System.getenv("SystemRoot")?.takeIf { it.isNotBlank() } ?: "C:\\Windows", "System32\\$exe").path

    /** What [cmd] writes, or null when it fails, is not there or takes longer than [ms]. */
    fun run(cmd: List<String>, ms: Long = 3_000, env: Map<String, String> = emptyMap()): String? {
        val p = runCatching { ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).apply { environment().putAll(env) }.start() }.getOrNull() ?: return null
        val out = java.util.concurrent.CompletableFuture<String>()
        Thread { runCatching { p.outputStream.close(); String(p.inputStream.readNBytes(2_000_000)) }.fold(out::complete, out::completeExceptionally) }.apply { isDaemon = true }.start()
        return try {
            val text = out.get(ms, TimeUnit.MILLISECONDS)
            if (p.waitFor(ms, TimeUnit.MILLISECONDS) && p.exitValue() == 0) text else null
        } catch (e: Exception) {
            null
        } finally {
            p.destroyForcibly()
        }
    }

    fun sha256(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
