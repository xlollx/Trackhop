package com.xlollx.songport.flows

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.net.Http
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.plugins.AppPlugins
import com.xlollx.songport.plugins.PluginCatalog
import com.xlollx.songport.plugins.PluginRegistry
import com.xlollx.songport.plugins.PluginsSwitch
import com.xlollx.songport.shared.Ed25519
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.time.Instant
import java.util.Base64
import kotlin.concurrent.thread

/**
 * The web plugins as a person meets them: the page before its list can be read, the list of trackhop-plugins (a copy of
 * 30/12/2026, signed here with a key of the test), the yes of one, and the playlists of one on this phone as a source.
 */
@RunWith(AndroidJUnit4::class)
class WebPluginsFlowTest : FlowTest() {
    private val dir get() = File(AndroidEnv.of(app).dataDir, "plugin-registry")
    private val pluginStore get() = AppPlugins.store(app)
    private val seed = ByteArray(32) { (it + 1).toByte() }
    private var home: ServerSocket? = null

    /** Google Play's and AppGallery's builds: a list of their own. */
    private val STORE = com.xlollx.songport.BuildConfig.STORE_BUILD

    private fun plugins(on: Boolean?) = PluginsSwitch::class.java.getDeclaredField("force").apply { isAccessible = true }.set(null, on)

    private fun clear() { pluginStore.all().forEach { pluginStore.remove(it.id) }; dir.deleteRecursively() }

    @Before fun setUp() {
        plugins(true)
        clear()
        // Closed, but for the plugin this phone answers itself (home()).
        Http.onRequest = { host -> if (host != "127.0.0.1") { attemptedHosts += host; throw IOException("UI test: network is closed ($host)") } }
        store.update { StoreData(settings = baseSettings()) }
    }

    @After fun tearDownPlugins() {
        clear()
        AppPlugins.testCatalog = null
        home?.close()
        plugins(null)
    }

    /** The list on this phone's disk, checked just now, signed by [with]. */
    private fun list(with: ByteArray = seed) {
        val text = instr.context.assets.open("plugins-index.json").bufferedReader().readText().replace("GENERATED", Instant.now().toString())
            .let { if (!STORE) it else it.replace("\"channel\": \"full\"", "\"channel\": \"play\"").replace("\"official\": true", "\"official\": true, \"play\": true") }
        val channel = AppPlugins.policy.channel
        val at = File(dir, channel.name.lowercase()).apply { mkdirs() }
        File(at, channel.file).writeText(text)
        File(at, "${channel.file}.sig").writeText(Base64.getEncoder().encodeToString(Ed25519.sign(with, text.toByteArray())))
        File(at, "${channel.file}.meta.json").writeText("""{"checkedAt": ${System.currentTimeMillis()}, "url": "${PluginRegistry.BASE}/${channel.file}"}""")
        AppPlugins.testCatalog = { d, p -> PluginCatalog(d, p.channel, p.platform, p.appVersion, listOf(Ed25519.publicKey(seed))) }
    }

    /** A plugin somebody runs at home, here on the phone. */
    private fun home(): String {
        val manifest = """{"manifest": 1, "id": "org.example.home", "kind": "web", "name": "Home radio", "version": "1.0.0", "description": "The playlists of a radio at home.",
            "author": "Tests", "license": "MIT", "source": "https://github.com/example/home", "official": false, "notice": "Made for the tests.",
            "minAppVersion": {"android": "2.4.0", "desktop": "2.4.0", "docker": "2.4.0"}, "capabilities": {"playlists": true}, "auth": {"type": "none"}, "web": {"selfHosted": true}}"""
        val names = listOf("Morning", "Sunday jazz", "Songs of the week", "Late night")
        val s = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1")).also { home = it }
        thread(isDaemon = true, name = "home-plugin") {
            while (!s.isClosed) runCatching { s.accept() }.getOrNull()?.use { c ->
                runCatching {
                    val input = c.getInputStream().bufferedReader()
                    val path = input.readLine().split(' ')[1]
                    while (!input.readLine().isNullOrEmpty()) Unit
                    val body = when {
                        path.endsWith("/manifest.json") -> manifest
                        path.endsWith("/playlists.json") -> """{"playlists": [${names.withIndex().joinToString { (i, n) -> """{"id": "p$i", "name": "$n", "count": ${20 + i}}""" }}]}"""
                        else -> """{"playlist": {"id": "p0", "name": "Morning"}, "tracks": [{"id": "1", "title": "Song", "artists": ["Band"]}]}"""
                    }.toByteArray()
                    c.getOutputStream().run { write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(body); flush() }
                }
            }
        }
        return "http://127.0.0.1:${s.localPort}/home"
    }

    private fun openPlugins() {
        launch(tabIntent(MainActivity.TAB_SETTINGS))
        waitListed(s(R.string.plugins24_open))
        click(s(R.string.plugins24_open))
        waitText(s(R.string.plugins24_catalog))
    }

    /** Between the app's release and the list's, or with no internet: said, and the rest of the page works. */
    @Test fun withoutTheListThePageSaysWhy() {
        openPlugins()
        waitText(s(R.string.plugins26_list_unreachable), ms = 60_000)
        snapshot("plugins-en-0-no-list")
        assertTrue(exists(s(R.string.plugins24_add_address)))
    }

    /** A list somebody else signed is as good as none, and nothing of it shows. */
    @Test fun aListSignedByAnotherIsNotUsed() {
        list(with = ByteArray(32) { 9 })
        openPlugins()
        waitText(s(R.string.plugins26_list_unreachable), ms = 60_000)
        assertTrue(!exists("Songs by year"))
    }

    @Test fun fromTheListToASourceInEnglish() = walk("en")
    @Test fun fromTheListToASourceInItalian() = walk("it")

    private fun walk(language: String) {
        setLocale(language)
        list()
        openPlugins()
        waitText("Songs by year")
        snapshot("plugins-$language-1-page")
        waitListed("Songs by year")
        snapshot("plugins-$language-1b-list")
        click("Songs by year")
        waitText(s(R.string.plugins24_consent_title, "Songs by year"))
        snapshot("plugins-$language-2-consent")
        tap(compose.onAllNodes(hasClickAction() and hasText(s(R.string.plugins24_allow)) and hasAnyAncestor(isDialog())).onLast(), s(R.string.plugins24_allow))
        waitText(s(R.string.plugins24_installed))
        assertEquals(listOf("org.trackhop.songs-by-year"), pluginStore.all().map { it.id })

        // One by its address.
        val address = home()
        compose.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog())).onLast().performTextReplacement(address)
        // The last "Add" of the page: the first is Trackhop Community's.
        tap(compose.onAllNodes(hasClickAction() and hasText(s(R.string.plugins24_add)) and hasAnyAncestor(isDialog())).onLast(), s(R.string.plugins24_add))
        waitText(s(R.string.plugins24_consent_title, "Home radio"))
        assertTrue(exists(s(R.string.plugins24_unchecked)))
        snapshot("plugins-$language-3-by-address")
        tap(compose.onAllNodes(hasClickAction() and hasText(s(R.string.plugins24_allow)) and hasAnyAncestor(isDialog())).onLast(), s(R.string.plugins24_allow))
        waitFor("both added") { pluginStore.all().size == 2 }
        waitListed("Home radio")
        snapshot("plugins-$language-4-added")

        // Its playlists, where any service's are.
        launch(tabIntent(MainActivity.TAB_SYNCS))
        newSync()
        openSourcePicker()
        clickTile("Home radio")
        waitText("Sunday jazz")
        snapshot("plugins-$language-5-playlists")
        click("Sunday jazz")
        waitFor("the picker closed") { !exists("Late night") }
        assertTrue(exists("Sunday jazz"))
    }
}
