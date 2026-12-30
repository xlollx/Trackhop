package com.xlollx.songport.providers

import android.content.Context
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.android
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.model.Track
import com.xlollx.songport.net.arr
import com.xlollx.songport.net.get
import com.xlollx.songport.net.int
import com.xlollx.songport.net.long
import com.xlollx.songport.net.parseJson
import com.xlollx.songport.net.str
import com.xlollx.songport.sync.OwnFile
import com.xlollx.songport.sync.OwnFiles

/**
 * Discovery of a "connector plugin": a separately installed app that implements Trackhop's open
 * connector interface (a ContentProvider answering `call()` methods, plus login activities).
 *
 * The plugin advertises itself with an activity handling [ACTION] and a `<meta-data>` entry naming
 * its provider authority. Trackhop never bundles, downloads or installs a plugin: it only uses one
 * the user has already installed. The direct-download build may show where to get one; the Google
 * Play build does not link to anything and simply offers the services when a plugin is present.
 *
 * The GitHub and F-Droid build carries the same connectors inside ([BuiltIn]): every call and
 * sign-in then stays in this app, and an installed plugin is not used.
 */
object BridgePlugin {
    const val ACTION = "com.xlollx.songport.action.CONNECTOR"
    private const val META_AUTHORITY = "com.xlollx.songport.connector.authority"

    // Known implementation for plugin versions that predate the discovery action (full build only).
    private const val LEGACY_PACKAGE = "com.xlollx.songport.ytmbridge"
    private const val LEGACY_AUTHORITY = "com.xlollx.songport.ytmbridge.provider"

    /** True when the connectors are built into this app (GitHub and F-Droid build). */
    val builtIn: Boolean get() = BuiltIn.available

    /**
     * A plugin reporting this "version" (or more) in its status answers every method the built-in
     * connectors do: albums, artists, history, rename, delete, reorder, visibility, unplayable tracks.
     * Trackhop Bridge has done so since 1.4.0.
     */
    const val FULL_VERSION = 34

    // The version the plugin's last status call reported; 0 until one has answered.
    @Volatile private var pluginVersion = 0

    /** Every feature of the built-in connectors is available, built in or through the plugin. */
    val full: Boolean get() = builtIn || pluginVersion >= FULL_VERSION

    /**
     * A plugin reporting this "version" (or more) also browses setlist.fm for the store builds
     * ([SETLIST_ACTION]) and reads Vivaticket's gateway for Concerts (`vivaticket.read`), the two
     * features the GitHub and F-Droid build carries itself. Trackhop Bridge does so since 1.11.0 (58;
     * 57 went to the hotfix 1.10.3 and 56 is 1.10.2, both without them).
     */
    const val SITES_VERSION = 58

    /** A plugin reporting this "version" (or more) also lists YouTube Music's followed podcasts (`__podcasts__`): Trackhop Bridge 1.11.0. */
    const val YTM_PODCASTS_VERSION = 58

    /**
     * A plugin reporting this "version" (or more) also lists and changes Amazon Music's saved albums
     * and followed artists (`amazon.tracks`, `amazon.add`, `amazon.remove` with `__albums__` or
     * `__artists__`). They come with the same release as [SITES_VERSION], Trackhop Bridge 1.11.0, and
     * follow it.
     */
    const val AMAZON_LIBRARY_VERSION = SITES_VERSION

    /** The "version" the plugin's last status call reported, without asking (0 until one answered). */
    val reportedVersion: Int get() = pluginVersion

    /** The plugin's screen for setlist.fm, started for a result (see [SITES_VERSION]). */
    const val SETLIST_ACTION = "com.xlollx.songport.ytmbridge.SETLIST_BROWSE"

    /**
     * The "version" the connectors report: every feature when built in, 0 without a plugin, else
     * what the plugin's last status call said, asked now (`net.status`) when [ask] or when none has
     * answered yet. Blocks when it asks: never on the main thread.
     */
    fun version(ctx: Context, ask: Boolean = false): Int {
        if (builtIn) return Int.MAX_VALUE
        if (find(ctx) == null) return 0
        if (ask || pluginVersion == 0) runCatching { call(ctx, "net.status") }
        return pluginVersion
    }

    /** Where to get a plugin: nowhere to go when the connectors are built in, and never in the Play build. */
    val installUrl: String? = if (BuildConfig.PLUGIN_LINKS && !BuiltIn.available) "https://github.com/xlollx/Trackhop-Bridge/releases/latest" else null

    class Info(val packageName: String, val authority: Uri)

    @Volatile private var cache: Pair<Long, Info?>? = null

    fun find(ctx: Context): Info? {
        cache?.let { (at, info) -> if (System.currentTimeMillis() - at < 10_000) return info }
        val pm = ctx.packageManager
        // Any app can declare the action: only one signed by Trackhop or Trackhop Bridge is used (PluginSigning).
        val declared = runCatching { pm.queryIntentActivities(Intent(ACTION), PackageManager.GET_META_DATA) }.getOrDefault(emptyList())
            .map { PluginSigning.Candidate(it.activityInfo.packageName, it.activityInfo.metaData?.getString(META_AUTHORITY)) }
        val legacy = BuildConfig.PLUGIN_LINKS && runCatching { pm.getPackageInfo(LEGACY_PACKAGE, 0) }.isSuccess
        val info = PluginSigning.choose(declared, legacy, LEGACY_PACKAGE, trustedSigner(ctx))
            ?.let { Info(it.packageName, Uri.parse("content://${it.authority ?: LEGACY_AUTHORITY}")) }
        cache = System.currentTimeMillis() to info
        return info
    }

    /** Whether a package is signed as a plugin must be ([PluginSigning.trusted]), each package read once per lookup. */
    private fun trustedSigner(ctx: Context): (String) -> Boolean {
        val pm = ctx.packageManager
        val own = PluginSigning.read(pm, ctx.packageName)
        val seen = HashMap<String, Boolean>()
        // A release build never trusts the CI debug key; a plugin signed exactly as this app still is.
        val allowed = PluginSigning.allowed(BuildConfig.DEBUG)
        return { pkg -> seen.getOrPut(pkg) { PluginSigning.trusted(PluginSigning.read(pm, pkg), own, allowed) } }
    }

    fun installed(ctx: Context): Boolean = builtIn || find(ctx) != null

    /** An installed plugin as the plugins section shows it: its own name and version, nothing else. */
    class Installed(val packageName: String, val label: String, val version: String?)

    /**
     * Every installed app that declares itself a plugin through [ACTION] and is signed as one must be
     * ([PluginSigning]); none in the GitHub/F-Droid build's view.
     */
    fun installedPlugins(ctx: Context): List<Installed> {
        val pm = ctx.packageManager
        val trusted = trustedSigner(ctx)
        return runCatching { pm.queryIntentActivities(Intent(ACTION), 0) }.getOrDefault(emptyList())
            .map { it.activityInfo.packageName }.distinct().filter(trusted)
            .map { p ->
                Installed(
                    p,
                    runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p),
                    runCatching { pm.getPackageInfo(p, 0).versionName }.getOrNull(),
                )
            }
    }
    fun packageName(ctx: Context): String? = if (builtIn) ctx.packageName else find(ctx)?.packageName

    /** One call to the connectors: in-process when built in, otherwise through the plugin's provider. */
    fun call(ctx: Context, method: String, arg: String? = null, extras: Bundle? = null): Bundle? =
        if (builtIn) BuiltIn.call(ctx, method, arg, extras)
        else remote(ctx, method, arg, extras)?.also {
            if (method == "status" || method.endsWith(".status")) {
                pluginVersion = it.getInt("version", 0)
                // A plugin that says `slots` (true or false) keys its sessions by slot; an older one says nothing.
                if (it.containsKey("slots")) pluginSlots = System.currentTimeMillis() to true
            }
            it.getString("error")?.let { e -> said(e) { ctx.getString(com.xlollx.songport.R.string.sign_in_need_plugin) }.takeIf { s -> s != e }?.let { s -> it.putString("error", s) } }
        }

    /**
     * The call through the plugin's provider, on a connection Android calls unstable: with the
     * stable one of `ContentResolver.call`, the system stops this app too when the plugin's process
     * ends in the middle of a call (the plugin is updated, or stops), with no message and a sync
     * left half done. Here it is an error like a lost connection ([whileItRuns]).
     */
    private fun remote(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? {
        // Any app can hold an address: the call goes to the plugin found, never to another app that answers there (as FullBackup does).
        val info = find(ctx) ?: return null
        val owner = runCatching { ctx.packageManager.resolveContentProvider(info.authority.authority.orEmpty(), 0)?.packageName }.getOrNull()
        if (owner != info.packageName) return null
        val client = ctx.contentResolver.acquireUnstableContentProviderClient(info.authority) ?: return null
        return try { whileItRuns { client.call(method, arg, extras) } } finally { client.close() }
    }

    /** [call]'s answer; the plugin's process ending in the middle of it is an error to try again after, not this app's end. */
    internal fun <T> whileItRuns(call: () -> T): T = try {
        call()
    } catch (e: android.os.RemoteException) {
        throw java.io.IOException("the connector plugin stopped during the call: try again in a moment", e)
    }

    /**
     * A plugin's [error] as the person reads it. A plugin from before this app's signing certificates
     * answers every call with "caller not allowed": said as what there is to do ([update], the text
     * that asks to update the plugin), not as it came.
     */
    internal fun said(error: String, update: () -> String): String = if (error == CALLER_NOT_ALLOWED) update() else error

    /** What a plugin answers an app whose signature it does not know. */
    private const val CALLER_NOT_ALLOWED = "caller not allowed"

    // Whether the plugin takes a slot, and when that was last learnt; null until a status call answered.
    @Volatile private var pluginSlots: Pair<Long, Boolean>? = null

    /**
     * True when the installed plugin keys its sessions by slot. A plugin from before slots would
     * serve the primary account to every slot, so an extra account is never asked of it: asked
     * through `net.status`, and asked again after a minute when it said no (it may be updated).
     */
    private fun pluginTakesSlots(ctx: Context): Boolean {
        pluginSlots?.let { (at, ok) -> if (ok || System.currentTimeMillis() - at < 60_000) return ok }
        val ok = runCatching { call(ctx, "net.status")?.containsKey("slots") == true }.getOrDefault(false)
        pluginSlots = System.currentTimeMillis() to ok
        return ok
    }

    /**
     * The same call for one account of the service: an extra account ([slot] "2", "3"…) travels as
     * the `slot` extra, which the connectors key their sessions by (see [WebAccounts]). The primary
     * account (slot "") sends exactly what it always sent, so connectors from before slots serve it;
     * an extra account is not sent to a plugin that would not tell it apart (an error says so instead).
     */
    fun call(ctx: Context, method: String, arg: String?, extras: Bundle?, slot: String): Bundle? {
        if (slot.isEmpty()) return call(ctx, method, arg, extras)
        if (!builtIn && !pluginTakesSlots(ctx)) return Bundle().apply { putString("error", ctx.getString(com.xlollx.songport.R.string.web_accounts_need_plugin)) }
        return call(ctx, method, arg, withSlot(extras, slot))
    }

    /**
     * Whether [p]'s web session is on this phone unencrypted, because its secure storage did not open: the
     * connectors' status says so (`plain`). A plugin from before this says nothing.
     */
    fun keptPlain(ctx: Context, p: MusicProvider): Boolean {
        val status = when (p) {
            is WebAccounts.Connector -> p.statusMethod
            is AmazonBridgeProvider -> "amazon.status"
            is SoundCloudBridgeProvider -> "soundcloud.status"
            else -> return false
        }
        return runCatching { call(ctx, status, null, null, p.slot)?.getBoolean("plain", false) == true }.getOrDefault(false)
    }

    /** [extras] with the `slot` extra when [slot] names an extra account; unchanged for the primary. */
    fun withSlot(extras: Bundle?, slot: String): Bundle? =
        if (slot.isEmpty()) extras else Bundle(extras ?: Bundle()).apply { putString(EXTRA_SLOT, slot) }

    /**
     * The [MusicProvider.readGate] of Spotify (web) and YouTube Music: the connectors fetch a playlist
     * of either under one lock (BridgeCore's `cachedTracks` and `cachedSpotifyTracks`), every account.
     */
    const val BRIDGE_GATE = "bridge"

    /** The extra naming the account in the connectors' calls and sign-ins, as the Bridge reads it. */
    const val EXTRA_SLOT = "slot"

    /** Asks the connectors to read a listing again rather than serve the one they keep (from the first page only). An older Bridge ignores it. */
    const val EXTRA_FRESH = "fresh"

    /** The extras of a `tracks` page from [offset]; [fresh]: the first page drops the listing kept for it ([MusicProvider.FreshRead]). */
    fun page(offset: Int, fresh: Boolean = false): Bundle = bundleOf(pageValues(offset, fresh))

    /** [page]'s extras as plain values, for a connector that makes its calls' Bundles itself ([bundleOf]). */
    fun pageValues(offset: Int, fresh: Boolean = false): Map<String, Any> =
        if (fresh && offset == 0) mapOf("offset" to offset, EXTRA_FRESH to true) else mapOf("offset" to offset)

    /** Which fetch of the playlist a `tracks` page is of; absent from an older Bridge. */
    const val LISTING = "listing"

    /**
     * Holds one read of a `tracks` listing to one listing. The connectors keep the last one they
     * fetched, so another read (or a write) may put a new one there between two pages of this one:
     * [changed] says so, and the read starts again from its first page.
     */
    class OneListing {
        private var listing: Int? = null
        private var restarts = 0

        /** The read started again: what it then gets is newer than its start, and is not asked for fresh once more. */
        val restarted: Boolean get() = restarts > 0

        /** Whether the page at [offset], of the fetch [said], is not of the listing the read started with. */
        fun changed(offset: Int, said: Int?): Boolean {
            if (offset == 0) listing = said
            if (said == listing) return false
            if (++restarts > MAX_RESTARTS) throw java.io.IOException("the playlist kept changing while it was read: try again in a moment")
            return true
        }

        fun changed(offset: Int, page: Bundle): Boolean = changed(offset, if (page.containsKey(LISTING)) page.getInt(LISTING) else null)
    }

    private const val MAX_RESTARTS = 5

    /** One answer of the connectors, read by key: their Bundle, or a test's. */
    internal interface Answer {
        fun has(key: String): Boolean
        fun string(key: String): String?
        /** Null when the answer has no [key]. */
        fun int(key: String): Int?
        /** Null when the answer has no [key]. */
        fun bool(key: String): Boolean?
        /** Empty when the answer has no [key]. */
        fun strings(key: String): List<String> = emptyList()
    }

    /** The connectors' Bundle [b], read by key. */
    internal fun answer(b: Bundle): Answer = object : Answer {
        override fun has(key: String) = b.containsKey(key)
        override fun string(key: String): String? = b.getString(key)
        override fun int(key: String): Int? = if (b.containsKey(key)) b.getInt(key) else null
        override fun bool(key: String): Boolean? = if (b.containsKey(key)) b.getBoolean(key) else null
        override fun strings(key: String): List<String> = b.getStringArray(key).orEmpty().toList()
    }

    /** [values] as the connectors read them in a call's extras: Int, Boolean, String and string array values. */
    fun bundleOf(values: Map<String, Any>): Bundle = Bundle().apply {
        for ((key, v) in values) when (v) {
            is Int -> putInt(key, v)
            is Boolean -> putBoolean(key, v)
            is String -> putString(key, v)
            is Array<*> -> putStringArray(key, Array(v.size) { v[it] as String })
            else -> throw IllegalArgumentException("$key: not a value the connectors read (${v.javaClass.simpleName})")
        }
    }

    /**
     * The Liked songs as the service counts them, from the [first] page of their listing: the
     * connectors' `likedTotal`, and `likedSkipped`, the entries listed that could not be read
     * ([MusicProvider.likedCount]). Null from a Bridge before the count, or where the service gave none.
     */
    fun likedCount(first: Bundle): LikedCount? =
        if (first.containsKey("likedTotal")) likedCount(first.getInt("likedTotal"), first.getString("likedSkipped")) else null

    /** [likedCount] from the two values: the total, and the skipped entries as the connectors write them (a JSON list, or none). */
    internal fun likedCount(total: Int, skippedJson: String?): LikedCount = LikedCount(total, parseJson(skippedJson ?: "[]").arr.map {
        Track(id = it["id"].str.orEmpty(), title = it["title"].str.orEmpty(), artists = it["artists"].arr.mapNotNull { a -> a.str }, album = it["album"].str.orEmpty())
    })

    /** The user's own files in a Spotify playlist, as the connectors' `ownFiles` lists them ([MusicProvider.ownFiles]); none from a Bridge before them. */
    internal fun ownFiles(filesJson: String?): List<OwnFile> = parseJson(filesJson ?: "[]").arr.mapNotNull {
        val t = OwnFiles.track(it["uri"].str.orEmpty(), it["title"].str, it["artists"].arr.mapNotNull { a -> a.str }, it["album"].str, it["durationMs"].long ?: 0, it["addedAt"].long ?: 0)
        t?.let { f -> OwnFile(f, it["before"].int ?: 0) }
    }

    /** The extra carrying a playlist's picture (a JPEG) to the connectors' `setCover` methods. */
    const val EXTRA_COVER = "jpeg"

    // Methods the installed plugin answered "unknown method" to, with the version it reported then.
    private val unknownMethods = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /**
     * Whether [method] may be asked: always when built in; of a plugin, unless it answered that it
     * does not know it, until it reports another version (an update).
     */
    fun knows(method: String): Boolean = builtIn || unknownMethods[method]?.let { it != pluginVersion } ?: true

    /** True when [error] is the connectors' "unknown method" for [method], which is then not asked again ([knows]). */
    fun refusedAsUnknown(method: String, error: String?): Boolean {
        if (error?.contains("unknown method") != true) return false
        unknownMethods[method] = pluginVersion
        return true
    }

    /**
     * Forgets the methods a plugin said it does not know ([refusedAsUnknown]): for tests, which share
     * this memory in one process and each start from a plugin that knows them all.
     */
    internal fun forgetUnknownMethods() = unknownMethods.clear()

    /**
     * A playlist's picture through the connectors' [method] (`setCover`, `spotify.setCover`,
     * `soundcloud.setCover`), with [call] the connector's own call. A plugin from before the
     * method answers "unknown method": no cover, and the method is not asked again ([knows]).
     */
    suspend fun setCover(method: String, playlistId: String, jpeg: ByteArray, call: (String, String, Bundle) -> Bundle) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                call(method, playlistId, Bundle().apply { putByteArray(EXTRA_COVER, jpeg) })
            } catch (e: com.xlollx.songport.model.ProviderException) {
                if (refusedAsUnknown(method, e.message)) throw com.xlollx.songport.model.ProviderException("the connector plugin does not set covers yet")
                throw e
            }
        }
    }

    /** Opens a connector's sign-in: the built-in screen, or the plugin's through its action; for an extra account, with its slot. */
    fun startLogin(ctx: Context, action: String, slot: String = "", extras: Map<String, String> = emptyMap()) {
        val intent = BuiltIn.loginIntent(ctx, action, slot) ?: Intent(action).setPackage(packageName(ctx) ?: return)
        if (slot.isNotEmpty()) intent.putExtra(EXTRA_SLOT, slot)
        extras.forEach { (k, v) -> intent.putExtra(k, v) }
        if (!launch { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
            // A plugin that answers for the service but has no sign-in screen for it (an older one): say so, never crash.
            runCatching { android.widget.Toast.makeText(ctx, com.xlollx.songport.R.string.sign_in_need_plugin, android.widget.Toast.LENGTH_LONG).show() }
        }
    }

    /** Runs [start]; false when no screen answers its intent, or the one that does is not open to this app. */
    internal fun launch(start: () -> Unit): Boolean = try {
        start(); true
    } catch (_: android.content.ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /**
     * Whether the connectors have a sign-in screen for [action]: always when built in; of a plugin,
     * when it declares the action (one may answer a service's status calls without the screen, e.g.
     * when its manifest lags behind its connectors). True when the phone cannot tell.
     */
    fun hasLogin(ctx: Context, action: String): Boolean {
        if (builtIn) return true
        val pkg = find(ctx)?.packageName ?: return false
        return runCatching { ctx.packageManager.resolveActivity(Intent(action).setPackage(pkg), PackageManager.MATCH_DEFAULT_ONLY) != null }.getOrDefault(true)
    }

    // The same, from the engine's Env (the web connectors implement the engine's MusicProvider).
    fun installed(env: Env): Boolean = installed(env.android)
    fun packageName(env: Env): String? = packageName(env.android)
    fun call(env: Env, method: String, arg: String? = null, extras: Bundle? = null): Bundle? = call(env.android, method, arg, extras)
    fun call(env: Env, method: String, arg: String?, extras: Bundle?, slot: String): Bundle? = call(env.android, method, arg, extras, slot)
    fun startLogin(env: Env, action: String, slot: String = "", extras: Map<String, String> = emptyMap()) = startLogin(env.android, action, slot, extras)
    fun hasLogin(env: Env, action: String): Boolean = hasLogin(env.android, action)
}
