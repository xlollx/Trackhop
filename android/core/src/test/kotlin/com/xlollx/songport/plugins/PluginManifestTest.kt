package com.xlollx.songport.plugins

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The manifest format 1: the docs' sample and schema, and what the validator refuses. */
class PluginManifestTest {
    companion object {
        val DOCS = File("../../docs/plugins")
        fun sample(): PluginIndex = PluginManifests.parseIndex(File(DOCS, "index.sample.json").readText())
    }

    private val web = sample().plugins.first { it.id == "org.example.charts" }
    private val app = sample().plugins.first { it.type == PluginManifests.TYPE_APP }

    private fun assertRefused(m: PluginManifest, words: String) {
        val p = PluginManifests.problems(m)
        assertTrue("expected a problem with \"$words\", got $p", p.any { words in it })
    }

    @Test fun theSampleIndexIsValid() {
        val index = sample()
        assertEquals(emptyList<String>(), PluginManifests.indexProblems(index))
        assertEquals(3, index.plugins.size)
        index.plugins.forEach { assertEquals(it.id, emptyList<String>(), PluginManifests.problems(it)) }
    }

    @Test fun theSchemaNamesEveryFieldOfTheModel() {
        val schema = Json.parseToJsonElement(File(DOCS, "manifest.schema.json").readText()).jsonObject
        val inSchema = schema["properties"]!!.jsonObject.keys
        val inModel = (0 until PluginManifest.serializer().descriptor.elementsCount).map { PluginManifest.serializer().descriptor.getElementName(it) }.toSet()
        assertEquals(inModel, inSchema)
    }

    @Test fun badWebManifestsAreRefused() {
        assertRefused(web.copy(manifestVersion = 2), "manifestVersion")
        assertRefused(web.copy(id = "Charts"), "reverse-DNS")
        assertRefused(web.copy(version = "1.0"), "version")
        assertRefused(web.copy(homepage = "http://example.org"), "homepage")
        assertRefused(web.copy(license = "my own licence"), "SPDX")
        assertRefused(web.copy(capabilities = emptyList()), "at least one capability")
        assertRefused(web.copy(capabilities = listOf("playlists.write")), "unknown capability")
        assertRefused(web.copy(endpoint = "http://charts.example.org/v1"), "endpoint")
        assertRefused(web.copy(endpoint = "https://charts.example.org:8443/v1"), "endpoint")
        assertRefused(web.copy(endpoint = "https://user:pw@charts.example.org/v1"), "endpoint")
        assertRefused(web.copy(endpoint = "https://elsewhere.example.org/v1"), "one of hosts")
        assertRefused(web.copy(hosts = listOf("charts.example.org", "127.0.0.1")), "DNS names")
        assertRefused(web.copy(hosts = listOf("charts.example.org", "*.example.org")), "DNS names")
        assertRefused(web.copy(hosts = listOf("charts.example.org", "localhost")), "DNS names")
        assertRefused(web.copy(capabilities = listOf("search")), "tracks.metadata")
        assertRefused(web.copy(packageName = "org.example.x"), "app plugins")
        assertRefused(web.copy(type = "script"), "type")
    }

    @Test fun badAppManifestsAreRefused() {
        assertRefused(app.copy(signature = null), "apkCertSha256")
        assertRefused(app.copy(signature = PluginSignature(listOf("AB:CD"))), "apkCertSha256")
        assertRefused(app.copy(packageName = null), "packageName")
        assertRefused(app.copy(play = true), "Google Play")
        assertRefused(app.copy(endpoint = "https://x.example.org"), "endpoint")
    }

    @Test fun eachBuildListsItsOwn() {
        val (charts, finder, appPlugin) = sample().plugins
        assertTrue(PluginManifests.listed(charts, PluginChannel.FULL) && PluginManifests.listed(finder, PluginChannel.FULL))
        assertTrue(PluginManifests.listed(charts, PluginChannel.STORE))
        assertFalse(PluginManifests.listed(finder, PluginChannel.STORE))
        assertFalse(PluginManifests.listed(charts, PluginChannel.OFFICIAL_ONLY))
        assertTrue(PluginManifests.listed(charts.copy(official = true), PluginChannel.OFFICIAL_ONLY))
        // App plugins are not listed in phase 1, anywhere.
        PluginChannel.entries.forEach { assertFalse(PluginManifests.listed(appPlugin, it)) }
    }

    @Test fun versions() {
        assertTrue(PluginManifests.compatible(web, "2.4.0"))
        assertTrue(PluginManifests.compatible(web, "2.10.1-preview"))
        assertFalse(PluginManifests.compatible(web, "2.3.9"))
        assertTrue(PluginManifests.compatible(web, "dev"))
        assertTrue(PluginManifests.compatible(web, ""))
    }

    @Test fun unknownFieldsOfANewerFormatAreIgnoredButTheVersionIsChecked() {
        val m = PluginManifests.parse("""{"manifestVersion": 2, "id": "org.example.x", "futureField": {"a": 1}}""")
        assertRefused(m, "manifestVersion")
    }

    @Test fun duplicateIdsInTheIndex() {
        val i = sample().let { it.copy(plugins = it.plugins + it.plugins.first()) }
        assertTrue(PluginManifests.indexProblems(i).any { "twice" in it })
        assertTrue(PluginManifests.indexProblems(i.copy(generated = "yesterday")).any { "generated" in it })
    }
}
