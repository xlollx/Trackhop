package com.xlollx.songport.plugins

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File

/**
 * Which app plugins (APKs) may be used: the registry's `trust.json`, signed like the index, lists
 * for each listed app plugin its package and the certificates it may be signed with. It holds no
 * names, descriptions or links, so every build (Google Play's too) can read it to check an app plugin
 * the user installed from outside, without ever holding anything that names or points to one.
 *
 * Trackhop's own packages (`com.xlollx.songport` and below: the app, Trackhop Bridge) are never taken
 * from here ([firstParty]): they keep the list built into the app (`PluginSigning.TRUSTED`), which
 * works offline and which no registry entry can widen.
 */
class PluginTrust(
    dir: File,
    keys: List<ByteArray> = PluginRegistry.keys(),
    net: PluginNet = PluginNet.shared,
    base: String = PluginRegistry.BASE,
    clock: () -> Long = System::currentTimeMillis,
) {
    /** One listed app plugin: [certificates] are upper-case SHA-256 hex. */
    data class App(val id: String, val packageName: String, val certificates: Set<String>, val minVersionCode: Long)

    /** What the registry says about an installed app that declares itself a plugin. */
    enum class Verdict {
        /** Listed, signed with a listed certificate (or rotated from one), recent enough. */
        VERIFIED,
        /** No listed plugin has this package: not used. */
        NOT_LISTED,
        /** Listed, but this copy is signed by someone else: not used. */
        OTHER_SIGNATURE,
        /** Listed and signed right, older than the registry asks: not used until updated. */
        TOO_OLD,
        /** One of Trackhop's own packages: decided by the built-in list, not by the registry. */
        FIRST_PARTY,
        /** No registry list to check against (no key in this build, or never downloaded). */
        UNKNOWN,
    }

    private val file = SignedFile(File(dir, "trust"), FILE, base, keys, net, clock, 300_000, PluginCatalog::generatedOf) { text ->
        val format = runCatching { (StrictJson.parse(text) as? JsonObject)?.get("trust") as? JsonPrimitive }.getOrNull()?.longOrNull
        when {
            format == null -> RegistryProblem.BAD_FILE
            format > FORMAT -> RegistryProblem.NEEDS_NEWER_APP
            else -> null
        }
    }

    /** The listed app plugins from the last good copy (null: none here). */
    fun cached(): List<App>? = file.cached()?.let { parse(it.text) }

    /** Asks the registry for a newer list when the copy is older than a day (or [force]). */
    suspend fun refresh(force: Boolean = false): Pair<List<App>?, RegistryProblem?> {
        val o = file.refresh(force, PluginRegistry.MAX_AGE_MS)
        return (o.loaded?.let { parse(it.text) }) to o.problem
    }

    companion object {
        const val FILE = "trust.json"
        const val FORMAT = 1L

        private val pkg = Regex("""[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+""")
        private val sha256 = Regex("""[0-9A-F]{64}""")
        private val id = Regex("""[a-z][a-z0-9]*(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+""")

        /** Trackhop's own packages: the app and Trackhop Bridge, never trusted through the registry. */
        fun firstParty(packageName: String): Boolean =
            packageName == "com.xlollx.songport" || packageName.startsWith("com.xlollx.songport.")

        /** [text] as the list of app plugins; entries that do not check, and Trackhop's own packages, are left out. */
        internal fun parse(text: String): List<App>? {
            val o = runCatching { StrictJson.parse(text) as? JsonObject }.getOrNull() ?: return null
            if ((o["trust"] as? JsonPrimitive)?.longOrNull != FORMAT) return null
            val apps = o["apps"] as? JsonArray ?: return null
            return apps.take(PluginCatalog.MAX_PLUGINS).mapNotNull { e ->
                val a = e as? JsonObject ?: return@mapNotNull null
                fun str(k: String) = (a[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
                val i = str("id")?.takeIf { id.matches(it) } ?: return@mapNotNull null
                val p = str("package")?.takeIf { it.length <= 100 && pkg.matches(it) && !firstParty(it) } ?: return@mapNotNull null
                val certs = (a["certificates"] as? JsonArray)?.mapNotNull { c ->
                    (c as? JsonPrimitive)?.takeIf { it.isString }?.content?.replace(":", "")?.uppercase()?.takeIf { sha256.matches(it) }
                }?.toSet()?.takeIf { it.isNotEmpty() && it.size <= 5 } ?: return@mapNotNull null
                val min = (a["minVersionCode"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull ?: 1L
                App(i, p, certs, min.coerceAtLeast(1))
            }
        }

        /**
         * The verdict on an installed app [packageName] signed by [current] (one, or several for an APK
         * with multiple signers; all must be listed) after a rotation from [past], at [versionCode],
         * against the listed [apps] (null: no list).
         */
        fun verdict(apps: List<App>?, packageName: String, current: Set<String>, past: Set<String>, versionCode: Long): Verdict {
            if (firstParty(packageName)) return Verdict.FIRST_PARTY
            apps ?: return Verdict.UNKNOWN
            val listed = apps.filter { it.packageName == packageName }
            if (listed.isEmpty()) return Verdict.NOT_LISTED
            val now = current.map { it.replace(":", "").uppercase() }.toSet()
            val before = past.map { it.replace(":", "").uppercase() }.toSet()
            val match = listed.firstOrNull { app ->
                now.isNotEmpty() && (if (now.size > 1) now.all { it in app.certificates } else now.single() in app.certificates || before.any { it in app.certificates })
            } ?: return Verdict.OTHER_SIGNATURE
            return if (versionCode < match.minVersionCode) Verdict.TOO_OLD else Verdict.VERIFIED
        }
    }
}
