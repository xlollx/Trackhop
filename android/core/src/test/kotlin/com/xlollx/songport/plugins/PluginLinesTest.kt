package com.xlollx.songport.plugins

import com.xlollx.songport.community.ReportText
import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.PrivateData
import com.xlollx.songport.data.Tokens
import com.xlollx.songport.model.PlaylistRef
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.Providers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.ZoneOffset

/** What every report says of the plugins, and what it must not: the head's lines, a home-made plugin's names, and the plugin app's own log. */
class PluginLinesTest {
    private val env = ContractEnv()
    private val full = PluginPolicy(PluginCatalog.Channel.FULL, anyWebByUrl = true, PluginPlatform.ANDROID, "2.5.0")
    private val store = PluginStore(File(env.dataDir, "plugins"), env.tokens)
    private val listed = WebManifests.of(id = "org.example.listed", play = true)
    private val own = WebManifests.of(id = "net.rossimarta.mixes", web = """{"base": "https://mixes.rossimarta.net/v1"}""")
        .let { (PluginManifests.parse(it.toJson().replace("\"${it.name}\"", "\"Marta Mixes\"")) as PluginManifests.Parsed.Ok).manifest }
    private val now = 1_766_400_000_000L

    @Before fun setUp() {
        PluginsSwitch.force = true
        val sources = PluginSources(store, WebPlugins(store, full, PluginNet.forTests()), full)
        Providers.pluginSources = { sources }
        store.install(PluginInstaller.Candidate(listed, listed.web.base, true), setOf(Capability.PLAYLISTS))
        store.install(PluginInstaller.Candidate(own, own.web.base, false), setOf(Capability.PLAYLISTS))
        BuiltInPlugins.all.getValue("org.trackhop.community").let { store.install(PluginInstaller.Candidate(it, it.web.base, true), setOf(Capability.REPORT)) }
    }

    @After fun tearDown() { PluginsSwitch.force = null; Providers.pluginSources = null }

    @Test fun thePublishedAreNamedAndOnesOwnIsOnlyThat() {
        assertEquals(
            listOf(
                "a plugin of the user: web, API 1, on, not asked since the start",
                "org.example.listed ${listed.version}: web, API 1, on, not asked since the start",
                "org.trackhop.community 1.0.0: built in, API 1, on, reports open",
            ),
            PluginLines.installed { true },
        )
        // One a backup says is of the list is not, until the list says so.
        store.remove(listed.id)
        store.restore(listOf(SavedPlugin(listed.id, listed.toJson(), listed.web.base!!, true, setOf("playlists"))), full)
        assertTrue(PluginLines.installed { false }.toString(), PluginLines.installed { false }.none { listed.id in it })
        assertTrue(PluginLines.installed { false }.any { it.startsWith("a plugin of the user: web, API 1, waits for the plugin list") })
        PluginsSwitch.force = false
        assertEquals(emptyList<String>(), PluginLines.installed { error("asked while plugins are off") })
    }

    @Test fun aPluginAppsVersionIsSaidAndAnOldOneIsPointedOut() {
        val id = "com.xlollx.songport.ytmbridge"
        assertEquals("1.15.6 (11506), $id, API 71, answers", PluginLines.app(PluginLines.App(id, "1.15.6", 11506, 71, 58)))
        assertEquals("add-on 1.4.0 (34), API 34, OLDER than this Trackhop expects (58), answers", PluginLines.app(PluginLines.App(id, "1.4.0", 34, 34, 58), named = false))
        assertEquals("1.15.6 (11506), $id, does not answer", PluginLines.app(PluginLines.App(id, "1.15.6", 11506, null, 58)))
    }

    /** The logs that leave by the older ways: Export the log, Report on GitHub, the server's diagnostics. */
    @Test fun onesOwnPluginIsNotNamedInAnyReport() {
        val clean = PrivateData.of(env)::clean
        val said = clean(
            """
            2026-12-22 09:00:00 [Plugins] plugin net.rossimarta.mixes tracks ok 120 ms
            2026-12-22 09:00:01 [engine] Marta Mixes: HTTP 500 at https://mixes.rossimarta.net/v1/playlists
              Friday: plugin.net.rossimarta.mixes -> spotify, key plugin:net.rossimarta.mixes
            2026-12-22 09:00:02 [Plugins] plugin org.example.listed tracks failed (TIMEOUT) 30000 ms
            2026-12-22 09:00:03 [Plugins] plugin it.bianchi.gone tracks ok 80 ms; source plugin.it.bianchi.gone
            Plugin: 1.15.6 (11506), com.xlollx.songport.ytmbridge, API 71
            """.trimIndent(),
        )
        for (p in listOf("marta", "mixes", "bianchi")) assertFalse("$p in:\n$said", said.contains(p, ignoreCase = true))
        for (p in listOf("plugin [a plugin] tracks ok 120 ms", "HTTP 500", "plugin org.example.listed tracks failed (TIMEOUT) 30000 ms", "Plugin: 1.15.6 (11506), com.xlollx.songport.ytmbridge, API 71")) assertTrue("$p not in:\n$said", p in said)
    }

    private fun report(addOn: ReportText.AddOnLog?, choice: ReportText.Choice = ReportText.Choice(), log: List<String> = listOf("2025-12-22 09:00:00 [engine] ready")) = ReportText.build(
        env,
        ReportText.Source("2.5.0", "Trackhop 2.5.0 (250)", "play", "Android 15 · samsung SM-S918B", { log }, plugins = { listOf("add-on 1.15.6 (11506), API 71, answers") + PluginLines.installed { true } }, addOn = { addOn }),
        choice, now, ZoneOffset.UTC,
    )

    /** The plugin app writes its log for itself: cookies, accounts, names of playlists and all. */
    @Test fun thePluginAppsLogLeavesAsCleanAsTheRest() {
        env.tokens.set("spotify", Tokens("sp-t0ken-abcdef", userName = "Giulia Bianchi"))
        env.store.update { it.copy(jobs = listOf(SyncJob(id = "j", name = "Compleanno di Marta", source = PlaylistRef("spotify", "PLabcdef123456", "Festa a sorpresa"), target = PlaylistRef("ytm", "PLzz9988776655", "Per Marta 2026")))) }
        val at = "2025-12-22 09:00:00"
        val t = report(
            ReportText.AddOnLog(
                listOf(
                    "$at [ytm] addTracks 200 in 812 ms",
                    "$at [ytm] could not write Per Marta 2026 (PLzz9988776655) for Giulia Bianchi, giulia.bianchi@example.org",
                    "$at [spotify] cookie sp_dc=AQDx7_Lk2jh3g4KJHG4kjh3g4kjhg4; Authorization: Bearer BQC4x_abcdefghijklmnop1234567890",
                    "$at [amazon] browse failed: https://192.168.1.77:8443/x?token=s3cr3tvalue&limit=5 Compleanno di Marta",
                    "$at [deezer] bridge {\"error\":\"QUOTA\",\"email\":\"giulia.bianchi@example.org\",\"arl\":\"0a1b2c3d4e5f60718293a4b5\"}",
                    "$at [unheard] Giulia told us a secret",
                    "no line of a log at all: Giulia",
                    "$at [qobuz] \u202Eevil\u202C ok",
                ),
            ),
        )
        val out = t.text
        for (p in listOf("Marta", "Giulia", "Bianchi", "example.org", "PLzz", "AQDx7", "BQC4x", "192.168", "s3cr3t", "0a1b2c3d", "secret", "unheard", "Festa", "Bridge", "\u202E")) assertFalse("$p in:\n$out", out.contains(p, ignoreCase = true))
        for (p in listOf("\nLog of the add-on:\n", "[ytm] addTracks 200 in 812 ms", "[deezer] add-on {error: \"QUOTA\"}", "\nPlugins:\n  add-on 1.15.6 (11506), API 71, answers\n  a plugin of the user: web")) assertTrue("$p not in:\n$out", p in out)
    }

    @Test fun whyThereIsNoLogOfThePluginAppIsSaid() {
        assertTrue(report(ReportText.AddOnLog(emptyList(), "not available in this version")).text.endsWith("\n\nLog of the add-on:\n  (not available in this version)"))
        assertTrue(report(ReportText.AddOnLog(emptyList())).text.endsWith("\n  (nothing in the last 24 hours)"))
        assertFalse("add-on:" in report(null).text)
        assertFalse("without the log, neither is theirs", "Log" in report(ReportText.AddOnLog(listOf("2025-12-22 09:00:00 [ytm] x")), ReportText.Choice(includeLog = false)).text)
    }

    /** However much it writes, Trackhop's own newest lines keep their place and the text fits. */
    @Test fun aLongLogOfThePluginAppFits() {
        val much = List(5_000) { "2025-12-22 09:00:00 [ytm] ${"가".repeat(400)} $it" }
        val t = report(ReportText.AddOnLog(much), log = List(300) { "2025-12-22 09:00:00 [engine] ${"x y ".repeat(60)}$it" }).text
        assertTrue(t.length <= ReportText.MAX_CHARS && t.toByteArray().size <= ReportText.MAX_BYTES)
        assertEquals(ReportText.MAX_ADD_ON_LINES, t.substringAfter("\nLog of the add-on:\n").lines().size)
        assertTrue("[engine]" in t.substringAfter("\nLog:\n").substringBefore("\nLog of the add-on:\n"))
        assertTrue(t.substringAfter("\nLog:\n").substringBefore("\n\nLog of the add-on:\n").endsWith("299"))
    }
}
