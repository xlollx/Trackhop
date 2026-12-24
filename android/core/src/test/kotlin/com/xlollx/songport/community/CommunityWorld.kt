package com.xlollx.songport.community

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.data.AtomicFiles
import com.xlollx.songport.plugins.BuiltInPlugins
import com.xlollx.songport.plugins.Capability
import com.xlollx.songport.plugins.PluginInstaller
import com.xlollx.songport.plugins.PluginStore
import com.xlollx.songport.plugins.PluginsSwitch
import java.io.File
import java.time.Instant

/** A device with the plugin added and reports open, at a time the test moves. */
class CommunityWorld(target: CommunityServer.Target, val now: LongArray = longArrayOf(System.currentTimeMillis())) : AutoCloseable {
    val env = ContractEnv()
    val store = PluginStore(File(env.dataDir, "plugins"), env.tokens)
    val community = Community(env, store) { now[0] }

    init {
        PluginsSwitch.force = true
        CommunityServer.force = target
        add()
        openUntil(now[0])
    }

    fun add() = BuiltInPlugins.all.getValue(Community.ID).let { store.install(PluginInstaller.Candidate(it, it.web.base, true), setOf(Capability.REPORT)) }

    fun openUntil(at: Long, report: Boolean = true) = AtomicFiles.write(File(store.dir, "${Community.ID}/status.json"), """{"v":1,"report":$report,"at":"${Instant.ofEpochMilli(at)}"}""")

    /** As if none had left today. */
    fun freshDay() { File(store.dir, "${Community.ID}/today").delete() }

    fun source(log: List<String> = emptyList(), version: String = "2.4.7", build: String = "play") =
        ReportText.Source(version, "Trackhop $version (247)", build, "Android 15 · samsung SM-S918B", { log })

    fun built(log: List<String> = listOf("2026-12-22 09:00:00 [engine] Viaggio: search failed"), choice: ReportText.Choice = ReportText.Choice()) = ReportText.build(env, source(log), choice, now[0])

    override fun close() { PluginsSwitch.force = null; CommunityServer.force = null }
}
