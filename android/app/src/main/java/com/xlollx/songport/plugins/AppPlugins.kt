package com.xlollx.songport.plugins

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.platform.AndroidEnv
import com.xlollx.songport.providers.BridgePlugin
import com.xlollx.songport.providers.PluginSigning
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
 * - Every build checks the plugin apps installed here against the registry the same way
 *   ([installedApps]); only the GitHub and F-Droid builds list or name them.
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

    private fun registryDir(ctx: Context) = File(AndroidEnv.of(ctx.applicationContext).dataDir, "plugin-registry")

    /** What is installed, each plugin's consent and key; each plugin's own folder under `plugins/<id>`. */
    fun store(ctx: Context): PluginStore = store ?: synchronized(this) {
        store ?: AndroidEnv.of(ctx.applicationContext).let { env -> PluginStore(File(env.dataDir, "plugins"), env.tokens) }.also { store = it }
    }

    fun catalog(ctx: Context): PluginCatalog = PluginCatalog(registryDir(ctx), policy.channel, policy.platform, policy.appVersion)

    fun trust(ctx: Context): PluginTrust = PluginTrust(registryDir(ctx))

    fun installer(): PluginInstaller = PluginInstaller(policy)

    /** The clients of the installed web plugins; their log lines go to the app's log (id, call, outcome, time only). */
    fun web(ctx: Context): WebPlugins = web ?: synchronized(this) {
        web ?: AndroidEnv.of(ctx.applicationContext).let { env -> WebPlugins(store(ctx), log = { env.log("Plugins", it) }) }.also { web = it }
    }

    /** An installed app that declares itself a plugin, with what the registry says about it. */
    class InstalledApp(val label: String, val packageName: String, val verdict: PluginTrust.Verdict)

    /**
     * The installed apps that declare themselves plugins, each checked against the registry's list
     * [apps] (Trackhop's own packages against the built-in list, as before). Off the main thread.
     */
    fun installedApps(ctx: Context, apps: List<PluginTrust.App>?): List<InstalledApp> {
        val pm = ctx.packageManager
        return BridgePlugin.installedPlugins(ctx).map { p ->
            val signers = PluginSigning.read(pm, p.packageName)
            val code = runCatching { PackageInfoCompat.getLongVersionCode(pm.getPackageInfo(p.packageName, 0)) }.getOrDefault(0L)
            InstalledApp(p.label, p.packageName, PluginTrust.verdict(apps, p.packageName, signers?.current.orEmpty(), signers?.past.orEmpty(), code))
        }
    }
}
