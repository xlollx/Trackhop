package com.xlollx.songport.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** [ServiceHosts] keeps up with the code: every host an address in the sources names is a service there. */
class ServiceHostsTest {
    /** Not a service: examples shown to people, the user's own server, hosts only the plugin talks to, and the reports' database (a report never quotes it). */
    private val others = Regex("""(^|\.)(example\.(org|com|net)|local|lan|ts\.net|tailscale\.com|slacker\.com|supabase\.co|kodi\.lan)$""")

    @Test fun everyHostInTheSourcesIsListed() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "android/core").isDirectory }
        val dirs = listOf("android/core/src/main", "android/app/src/main", "android/ytm/src/main", "android/bridge/src/main", "server/src/main").map { File(root, it) }.filter { it.isDirectory }
        val url = Regex("""\b(?:https?|wss?)://([A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*\.[a-z]{2,})(?=["'/:?#\s)<\\]|$)""")
        val found = dirs.flatMap { d -> d.walkTopDown().filter { it.extension == "kt" }.toList() }
            .flatMap { f -> url.findAll(f.readText()).map { it.groupValues[1].lowercase() to f.name }.toList() }
        assertTrue(found.size.toString(), found.size > 200)
        assertEquals(emptyList<Any>(), found.filter { (h, _) -> !ServiceHosts.known(h) && !others.containsMatchIn(h) }.distinct())
    }
}
