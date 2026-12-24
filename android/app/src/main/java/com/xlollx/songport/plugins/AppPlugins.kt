package com.xlollx.songport.plugins

import android.content.Context
import android.os.Build
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.community.Community
import com.xlollx.songport.community.ReportText
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.platform.AndroidEnv
import java.io.File

/**
 * The web plugins of this app (Settings › Web plugins): one store and one set of clients per
 * process, with the rules of this build (docs-dev/plugins-phase1.md).
 *
 * - The store builds (Google Play, AppGallery) read the store list (official web plugins with
 *   `play: true` only) and add a plugin by its address only if it is in that list, unless
 *   `PLUGINS_ANY_WEB_URL` is switched on for them in build.gradle (a build constant, never a user
 *   setting; off).
 * - The GitHub and F-Droid builds read the whole list and add any valid web plugin by its address.
 *
 * The plugin app next to Trackhop, and how the app finds and trusts it, has nothing to do with this
 * (BridgePlugin, PluginSigning): none of its accounts or syncs ever goes through here.
 */
object AppPlugins {
    val policy = PluginPolicy(
        channel = if (BuildConfig.STORE_BUILD) PluginCatalog.Channel.STORE else PluginCatalog.Channel.FULL,
        anyWebByUrl = BuildConfig.PLUGINS_ANY_WEB_URL,
        platform = PluginPlatform.ANDROID,
        appVersion = BuildConfig.VERSION_NAME,
    )

    @Volatile private var store: PluginStore? = null
    @Volatile private var web: WebPlugins? = null
    @Volatile private var sources: PluginSources? = null

    private fun registryDir(ctx: Context) = File(AndroidEnv.of(ctx.applicationContext).dataDir, "plugin-registry")

    /** What is installed, each plugin's consent and key; each plugin's own folder under `plugins/<id>`. */
    fun store(ctx: Context): PluginStore = store ?: synchronized(this) {
        store ?: AndroidEnv.of(ctx.applicationContext).let { env -> PluginStore(File(env.dataDir, "plugins"), env.tokens) }.also { store = it }
    }

    fun catalog(ctx: Context): PluginCatalog = PluginCatalog(registryDir(ctx), policy.channel, policy.platform, policy.appVersion)

    /**
     * The plugin list, asked again when its copy is a day old ([force]: now), and what is installed brought in
     * line with it: a plugin taken out of it stops, an update applies or waits. The daily work does it too
     * (Scheduler.applyPluginList), so nobody has to open the screen for a plugin to be stopped.
     */
    suspend fun refreshList(ctx: Context, force: Boolean = false, catalog: PluginCatalog = catalog(ctx)): PluginCatalog.Snapshot {
        val s = catalog.refresh(force)
        store(ctx).reconcile(s).forEach { AndroidEnv.of(ctx.applicationContext).log("Plugins", "$it: changed by the plugin list") }
        // With the list, once a day: whether the reports' database is open. A question to trackhop.org, with nothing about the person.
        community(ctx).refreshStatus()
        return s
    }

    fun installer(): PluginInstaller = PluginInstaller(policy)

    @Volatile private var community: Community? = null

    /** "Report a problem" (docs-dev/community-plugin.md): there only once its plugin, built in, is added. */
    fun community(ctx: Context): Community = community ?: synchronized(this) {
        community ?: Community(AndroidEnv.of(ctx.applicationContext), store(ctx)).also { community = it }
    }

    /** What this phone gives to the text of a report: fixed fields, and its log's lines. The Bridge's own log is not among them. */
    fun reportSource(ctx: Context) = ReportText.Source(
        version = BuildConfig.VERSION_NAME,
        product = "Trackhop ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        build = BuildConfig.FLAVOR,
        system = "Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}",
        log = { Diagnostics.lines(ctx.applicationContext, System.currentTimeMillis() - ReportText.SINCE_MS) },
    )

    /** At the app's start: a sync can read from the installed web plugins. Nothing is read or made until one asks, and none asks while they are switched off. */
    fun installSources(ctx: Context) {
        val app = ctx.applicationContext
        com.xlollx.songport.providers.Providers.pluginSources = {
            sources ?: synchronized(this) { sources ?: PluginSources(store(app), web(app), policy, list = { catalog(app).cached() }, onRestored = { com.xlollx.songport.sync.Scheduler.pluginListNow(app) }).also { sources = it } }
        }
    }

    /** The clients of the installed web plugins; their log lines go to the app's log (id, call, outcome, time only). */
    fun web(ctx: Context): WebPlugins = web ?: synchronized(this) {
        web ?: AndroidEnv.of(ctx.applicationContext).let { env -> WebPlugins(store(ctx), policy, log = { env.log("Plugins", it) }) }.also { web = it }
    }
}
