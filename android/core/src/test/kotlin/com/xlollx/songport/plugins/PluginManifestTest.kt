package com.xlollx.songport.plugins

import com.xlollx.songport.plugins.PluginManifests.Parsed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** The registry skeleton (plugins-registry/ in this repository): its fixtures are checked by the registry's CI too. */
internal object RegistryFiles {
    val root: File? = listOf("../../plugins-registry", "../plugins-registry", "plugins-registry").map(::File)
        .firstOrNull { File(it, "schema/manifest.schema.json").isFile }

    fun fixtures(kind: String): List<File> {
        val dir = File(root ?: return emptyList(), "tests/fixtures/$kind")
        return dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedBy { it.name }
    }
}

/**
 * A manifest is read field by field and refused whole on any problem: the same valid and invalid
 * files the registry's own checks (JSON Schema + tools/validate.py) run on, plus the details only
 * the app needs (what each field becomes).
 */
class PluginManifestTest {
    private fun parse(text: String) = PluginManifests.parse(text)
    private fun ok(text: String): PluginManifest = when (val p = parse(text)) {
        is Parsed.Ok -> p.manifest
        is Parsed.Invalid -> throw AssertionError("expected valid, got ${p.problems}")
    }

    private val demo: String get() = File(RegistryFiles.root, "tests/fixtures/valid/web-demo.json").readText()

    @Test fun everyValidFixtureIsAccepted() {
        val files = RegistryFiles.fixtures("valid")
        assumeTrue("registry skeleton present", files.isNotEmpty())
        files.forEach { f -> assertTrue("${f.name}: ${(parse(f.readText()) as? Parsed.Invalid)?.problems}", parse(f.readText()) is Parsed.Ok) }
    }

    @Test fun everyInvalidFixtureIsRefused() {
        val files = RegistryFiles.fixtures("invalid")
        assumeTrue("registry skeleton present", files.size > 40)
        files.forEach { f -> assertTrue("${f.name} should be refused", parse(f.readText()) is Parsed.Invalid) }
    }

    @Test fun aWebPluginReadsAsWritten() {
        assumeTrue(RegistryFiles.root != null)
        val m = ok(demo)
        assertEquals("org.trackhop.demo", m.id)
        assertEquals("1.0.0", m.version.toString())
        assertTrue(m.official && m.play)
        assertEquals(setOf(Capability.PLAYLISTS, Capability.LINKS, Capability.SEARCH), m.capabilities)
        assertEquals(PluginAuth.None, m.auth)
        assertEquals(WebSpec("https://demo.trackhop.org/plugin/v1", selfHosted = false, path = ""), m.web)
        assertEquals(setOf(PluginPlatform.ANDROID, PluginPlatform.DESKTOP, PluginPlatform.DOCKER), m.minAppVersion.keys)
        // Kept whole, and read back the same.
        assertEquals(m, ok(m.toJson()))
    }

    @Test fun anotherKindOfPluginIsNotForThisTrackhop() {
        val p = parse(Manifests.app("org.example.app")) as Parsed.Invalid
        assertTrue(p.problems.toString(), "kind: must be \"web\"" in p.problems)
        assertTrue(p.problems.toString(), "auth.type: \"none\" or \"key\"" in p.problems)
    }

    @Test fun aSelfHostedPluginHasNoFixedAddressAndAKey() {
        assumeTrue(RegistryFiles.root != null)
        val m = ok(File(RegistryFiles.root, "tests/fixtures/valid/web-selfhosted.json").readText())
        assertEquals(WebSpec(null, selfHosted = true, path = "/api/v1/plugin"), m.web)
        val key = m.auth as PluginAuth.Key
        assertEquals("Authorization", key.header)
        assertEquals("Bearer", key.scheme)
    }

    @Test fun unknownCapabilitiesAndFieldsAreSkippedNotRefused() {
        assumeTrue(RegistryFiles.root != null)
        val m = ok(File(RegistryFiles.root, "tests/fixtures/valid/web-unknown-fields.json").readText())
        assertEquals(setOf(Capability.PLAYLISTS), m.capabilities)
        assertTrue("kept for later versions", "somethingNew" in m.raw)
    }

    @Test fun aNewerFormatNeedsANewerAppAndSaysSo() {
        val p = parse("""{"manifest": 2, "id": "org.example.x"}""") as Parsed.Invalid
        assertTrue(p.newer)
        assertTrue(p.problems.single().contains("newer Trackhop"))
        assertFalse((parse("""{"manifest": 1}""") as Parsed.Invalid).newer)
    }

    @Test fun everyProblemIsListedNotOnlyTheFirst() {
        val p = parse("""{"manifest": 1, "id": "X", "kind": "web", "version": "1"}""") as Parsed.Invalid
        assertTrue(p.problems.toString(), p.problems.size >= 5)
        assertTrue(p.problems.any { it.startsWith("id:") })
        assertTrue(p.problems.any { it.startsWith("version:") })
        assertTrue(p.problems.any { it.startsWith("name:") })
    }

    @Test fun lenientJsonAndHugeTextsAreRefusedUnread() {
        assertTrue(parse("""{manifest: 1}""") is Parsed.Invalid)
        assertTrue(parse("""{"manifest": 1, "id": 'org.x.y'}""") is Parsed.Invalid)
        assertTrue(parse("""{"manifest": 1} // comment""") is Parsed.Invalid)
        assertTrue(parse(" ".repeat(PluginManifests.MAX_CHARS + 1)) is Parsed.Invalid)
        assertTrue(parse("""{"manifest": 1.0}""") is Parsed.Invalid)
    }

    @Test fun textsThatReorderOrHideCharactersAreRefused() {
        for (c in listOf(0x202E, 0x2067, 0x85, 0x0A, 0x2028, 0x2029, 0x200B, 0x200C, 0x2060, 0xFEFF, 0xAD, 0xE0041, 0xD800, 0x115F, 0x1160, 0x3164, 0xFFA0, 0x2800, 0x34F, 0x180B)) assertTrue(c.toString(16), PluginManifests.unsafe(c))
        for (c in listOf(0xE9, 0x97F3, 0x1F3B5, 0x20, 0xA0)) assertFalse(c.toString(16), PluginManifests.unsafe(c))
        assertFalse("emoji are two chars, one character", PluginManifests.hasUnsafe("Música 音 🎵"))
        // One line in the manifest is one line on the consent sheet.
        for (c in listOf("\u2028", "\u2029", "\u200b", "\ufeff")) assertTrue(parse(Manifests.web("org.example.x").replace("Plugin org.example.x", "Good${c}Not in the list? It is.")) is Parsed.Invalid)
    }

    @Test fun onlyTrackhopsOwnPluginsAreCalledTrackhop() {
        fun named(id: String, name: String) = parse(Manifests.web(id).replace("\"Plugin $id\"", "\"$name\""))
        assertTrue(named("org.trackhop.x", "Trackhop community") is Parsed.Ok)
        assertTrue(named("org.example.x", "TrackHop community") is Parsed.Invalid)
        assertTrue(parse(Manifests.web("org.example.x").replace("\"Tests\"", "\"Trackhop\"")) is Parsed.Invalid)
        // The same letters to the eye: Cyrillic, Greek, Cherokee, small capitals, full width, with an accent, a zero.
        for (n in listOf("\u0422rackhop", "Tr\u0430ckhop", "Trackho\u0440 community", "\u03A4rackh\u039Fp", "Trac\u043A\u04BB\u043Ep", "\u13A2rackhop", "\u1D1B\u0280\u1D00\u1D04\u1D0B\u029C\u1D0F\u1D18", "\uFF34rackhop", "Tr\u00E0ckhop", "Trackh0p"))
            assertTrue(n, named("org.example.x", n) is Parsed.Invalid)
        for (n in listOf("Трек хоп", "Track shop", "Μουσική", "トラック")) assertTrue(n, named("org.example.x", n) is Parsed.Ok)
    }

    @Test fun publicNamesOnlyForFixedAddresses() {
        assertTrue(PluginManifests.isPublicName("demo.trackhop.org"))
        assertFalse(PluginManifests.isPublicName("localhost"))
        assertFalse(PluginManifests.isPublicName("192.168.1.10"))
        assertFalse(PluginManifests.isPublicName("nas.local"))
        assertFalse(PluginManifests.isPublicName("10.0.0.1"))
        assertFalse(PluginManifests.isPublicName("printer"))
        assertFalse(PluginManifests.isPublicName("1.2.3.4"))
    }
}
