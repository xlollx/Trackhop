package com.xlollx.songport.plugins

import android.content.Context
import android.os.Build
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.community.Community
import com.xlollx.songport.community.ReportText
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.BridgePlugin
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

    /** A list signed with a test's own key (as ServerPlugins.testCatalog); null in the app. */
    @Volatile internal var testCatalog: ((File, PluginPolicy) -> PluginCatalog)? = null

    fun catalog(ctx: Context): PluginCatalog = testCatalog?.invoke(registryDir(ctx), policy) ?: PluginCatalog(registryDir(ctx), policy.channel, policy.platform, policy.appVersion)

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

    /** The web plugins and those built in, for a report's head; none while they are switched off. */
    fun reportLines(ctx: Context): List<String> = PluginLines.installed { community(ctx).open }

    /** What this phone gives to the text of a report: fixed fields, its log's lines, and on the store builds those of the plugin app. */
    fun reportSource(ctx: Context) = ReportText.Source(
        version = BuildConfig.VERSION_NAME,
        product = "Trackhop ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        build = BuildConfig.FLAVOR,
        system = "Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}",
        log = { Diagnostics.lines(ctx.applicationContext, System.currentTimeMillis() - ReportText.SINCE_MS) },
        // Without its id: this text is one the store builds show and send.
        plugins = { listOfNotNull(PluginReports.app(ctx)?.let { PluginLines.app(it) }) + reportLines(ctx) },
        addOn = { PluginReports.log(ctx) { Diagnostics.since(it, System.currentTimeMillis() - ReportText.SINCE_MS) } },
    )

    /** The plugin apps installed and signed as they must be, the one the connectors use first. */
    private fun apps(ctx: Context): List<PluginApp> {
        val used = BridgePlugin.find(ctx)?.packageName ?: return emptyList()
        val all = BridgePlugin.installedPlugins(ctx).sortedBy { it.packageName != used }
        // One from before the action that declares a plugin is used and not in that list.
        return (if (all.firstOrNull()?.packageName == used) emptyList() else listOf(PluginApp(used, used, ""))) + all.map { PluginApp(it.packageName, it.label, it.version.orEmpty()) }
    }

    /** At the app's start: a sync can read from the installed web plugins. Nothing is read or made until one asks, and none asks while they are switched off. */
    fun installSources(ctx: Context) {
        val app = ctx.applicationContext
        // The builds with the connectors inside have no plugin app to name or to miss.
        PluginApps.installed = if (BridgePlugin.builtIn) null else { _ -> apps(app) }
        com.xlollx.songport.providers.Providers.pluginSources = {
            sources ?: synchronized(this) { sources ?: PluginSources(store(app), web(app), policy, list = { catalog(app).cached() }, onRestored = { com.xlollx.songport.sync.Scheduler.pluginListNow(app) }).also { sources = it } }
        }
    }

    /** The clients of the installed web plugins; their log lines go to the app's log (id, call, outcome, time only). */
    fun web(ctx: Context): WebPlugins = web ?: synchronized(this) {
        web ?: AndroidEnv.of(ctx.applicationContext).let { env -> WebPlugins(store(ctx), policy, log = { env.log("Plugins", it) }) }.also { web = it }
    }
}
