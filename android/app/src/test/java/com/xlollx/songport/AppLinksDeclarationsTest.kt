package com.xlollx.songport

import com.xlollx.songport.providers.PluginSigning
import com.xlollx.songport.shared.Identity
import com.xlollx.songport.shared.Invite
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * What the verified App Links stand on, kept in step: the intent filter in the manifest (what Android
 * routes to the app), [AppLinks] (what the app takes), docs/.well-known/assetlinks.json (what the site
 * says about the app's signing certificates) and the Jekyll setting that publishes it. Each one reads a
 * file of the repository, from the module's folder (as RegexPortabilityTest does).
 */
class AppLinksDeclarationsTest {
    private val android = "http://schemas.android.com/apk/res/android"
    private val manifest = File("src/main/AndroidManifest.xml")
    private val assetlinks = File("../../docs/.well-known/assetlinks.json")
    private val jekyll = File("../../docs/_config.yml")

    private fun Element.attr(name: String): String = getAttributeNS(android, name)

    private fun Element.children(tag: String): List<Element> =
        (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>().filter { it.tagName == tag }

    /** Every intent filter of the manifest, with the activity (or alias) that declares it. */
    private fun filters(): List<Pair<Element, Element>> {
        assertTrue("$manifest is not where the tests expect it (they run from android/app)", manifest.isFile)
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(manifest)
        val out = ArrayList<Pair<Element, Element>>()
        val all = doc.getElementsByTagName("*")
        for (n in 0 until all.length) {
            val e = all.item(n) as Element
            if (e.tagName == "intent-filter") out += e to (e.parentNode as Element)
        }
        return out
    }

    private val Element.actions get() = children("action").map { it.attr("name") }.toSet()
    private val Element.categories get() = children("category").map { it.attr("name") }.toSet()
    private fun Element.data(a: String) = children("data").map { it.attr(a) }.filter { it.isNotEmpty() }.toSet()

    @Test fun oneFilterIsVerifiedAndItIsTheJoinAndTheConnectLinkAlone() {
        val verified = filters().filter { (f, _) -> f.attr("autoVerify") == "true" }
        assertEquals("one filter has autoVerify: https://trackhop.org/join and /connect", 1, verified.size)
        val (f, owner) = verified.single()
        assertEquals("MainActivity", owner.attr("name").removePrefix("."))
        assertEquals(setOf("android.intent.action.VIEW"), f.actions)
        assertEquals(setOf("android.intent.category.DEFAULT", "android.intent.category.BROWSABLE"), f.categories)
        assertEquals(setOf("https"), f.data("scheme"))
        // www.trackhop.org only redirects to trackhop.org, which a verification does not follow.
        assertEquals(setOf("trackhop.org"), f.data("host"))
        // The exact paths: the invite and the server's code travel after the "#", the site serves no /join/, and /open (Discover's
        // universal links) is a page for browsers until the app reads those.
        assertEquals(setOf("/join", "/connect"), f.data("path"))
        for (other in listOf("pathPrefix", "pathPattern", "pathAdvancedPattern", "pathSuffix", "port", "mimeType")) assertEquals(other, emptySet<String>(), f.data(other))
    }

    @Test fun whatTheFilterLetsInIsWhatTheAppTakes() {
        val (f, _) = filters().single { (f, _) -> f.attr("autoVerify") == "true" }
        val invite = Invite("0123456789abcdef", "Road trip", Identity.create().id, "Trackhop group").link()
        val address = f.data("scheme").single() + "://" + f.data("host").single() + "/join#" + invite.substringAfter('#')
        assertEquals(invite, address)
        assertEquals(AppLinks.Link.Join(address), AppLinks.of(address))
        val code = com.xlollx.songport.sync.ServerCode("https://music.example.org", "thc_" + "a".repeat(32))
        assertEquals(AppLinks.Link.Server(code), AppLinks.of("https://trackhop.org/connect#" + code.link().substringAfter('#')))
    }

    @Test fun theOtherLinksKeepTheirFilters() {
        val all = filters()
        val schemes = all.flatMap { (f, _) -> f.children("data").map { it.attr("scheme") to it.attr("host") } }.toSet()
        assertTrue("songport://callback is the OAuth redirect registered in the users' own keys", "songport" to "callback" in schemes)
        assertTrue("songport://join stays for the join page's button", "songport" to "join" in schemes)
        assertTrue("songport://connect for the connect page's button", "songport" to "connect" in schemes)
        assertTrue("the Google OAuth scheme stays", all.any { (f, owner) -> owner.attr("name").endsWith("AuthCallbackActivity") && f.data("scheme").any { it.startsWith("\${") } })
        // The music links (the alias the user turns on) are offered next to the services' own apps, never taken: no autoVerify.
        val music = all.single { (_, owner) -> owner.attr("name").endsWith("MusicLinkActivity") }.first
        assertEquals("", music.attr("autoVerify"))
    }

    @Test fun theSiteSaysWhichCertificatesSignTheApp() {
        assertTrue("$assetlinks is not where the tests expect it (they run from android/app)", assetlinks.isFile)
        val statements = Json.parseToJsonElement(assetlinks.readText()).jsonArray
        assertEquals(1, statements.size)
        val s = statements.single().jsonObject
        assertEquals(listOf("delegate_permission/common.handle_all_urls"), s["relation"]!!.jsonArray.map { it.jsonPrimitive.content })
        val target = s["target"]!!.jsonObject
        assertEquals("android_app", target["namespace"]!!.jsonPrimitive.content)
        // One package id for every build (full, fdroid, play, appgallery); the preview build is another app, not listed.
        assertEquals("com.xlollx.songport", target["package_name"]!!.jsonPrimitive.content)
        assertEquals(BuildConfig.APPLICATION_ID.removeSuffix(".preview"), target["package_name"]!!.jsonPrimitive.content)
        val listed = target["sha256_cert_fingerprints"]!!.jsonArray.map { it.jsonPrimitive.content }
        // As Android compares them: letter for letter, so upper-case hex with a colon between the bytes.
        for (fp in listed) assertTrue(fp, Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}").matches(fp))
        assertEquals("a fingerprint is listed twice", listed.size, listed.toSet().size)
        // Every certificate the app ships with (GitHub, F-Droid, AppGallery: the release key; Google Play: its signing keys,
        // the post-quantum one included), never the CI's debug key. PluginSigning keeps the same list for the plugins.
        val signing = PluginSigning.allowed(debug = false).map { it.chunked(2).joinToString(":") }.toSet()
        assertEquals(
            "docs/.well-known/assetlinks.json must list the same certificates as PluginSigning.TRUSTED, less the CI debug key: a signing key added or retired there is added or retired in the file too",
            signing, listed.toSet(),
        )
    }

    @Test fun jekyllPublishesTheDotFolder() {
        assertTrue("$jekyll is not where the tests expect it (they run from android/app)", jekyll.isFile)
        val lines = jekyll.readLines()
        val at = lines.indexOfFirst { it.trimEnd() == "include:" }
        assertTrue("docs/_config.yml has no include: list", at >= 0)
        val block = lines.drop(at + 1).takeWhile { it.isBlank() || it.startsWith(" ") || it.startsWith("\t") || it.startsWith("#") }
        assertTrue("include: must list .well-known (Jekyll skips dot folders)", block.any { it.trim().removePrefix("-").trim().trim('"', '\'') == ".well-known" })
        // No front matter: the site-wide defaults would wrap the JSON in the page layout.
        assertTrue(assetlinks.readText().trimStart().startsWith("["))
    }
}
