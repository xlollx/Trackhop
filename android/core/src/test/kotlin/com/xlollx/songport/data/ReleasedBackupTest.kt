package com.xlollx.songport.data

import com.xlollx.songport.contract.ContractEnv
import com.xlollx.songport.net.json
import com.xlollx.songport.plugins.PluginsSwitch
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.sync.ServerKeys
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/**
 * Files of the released 2.4.6, written by its own code (src/test/resources/invisible: its state, its
 * `.trackhop` file with the history, its encrypted backup with two sign-ins): this version reads them
 * whole, and with plugins off, as every build is, it writes files with no field 2.4.6 does not have.
 */
class ReleasedBackupTest {
    private fun file(name: String) = File("src/test/resources/invisible/$name").readText()
    private val state = json.decodeFromString<StoreData>(file("store-2.4.6.json"))
    private val password = "correct horse battery"

    @After fun tearDown() { Providers.pluginSources = null }

    private fun assertRestored(env: ContractEnv, s: ConfigBackup.Summary) {
        assertEquals(state.jobs.size, s.syncs)
        assertEquals(0, s.plugins)
        val d = env.store.data
        assertEquals(state.jobs.map { listOf(it.id, it.name, it.source, it.target, it.schedule, it.at, it.mirrorRemovals) }, d.jobs.map { listOf(it.id, it.name, it.source, it.target, it.schedule, it.at, it.mirrorRemovals) })
        assertEquals(state.settings.connectors, d.settings.connectors)
        assertEquals(state.matchCache, d.matchCache)
        assertEquals(state.ignoredTracks, d.ignoredTracks)
    }

    @Test fun aSetUpOf246IsReadWhole() {
        val env = ContractEnv()
        val s = ConfigBackup.import(env, ConfigBackup.read(file("setup-2.4.6.trackhop")))
        assertRestored(env, s)
        assertEquals(state.reports.map { it.id }, env.store.data.reports.map { it.id })
    }

    @Test fun anEncryptedBackupOf246IsReadWithItsSignIns() {
        val env = ContractEnv()
        val opened = EncryptedBackup.unwrap(file("setup-2.4.6-encrypted.trackhop"), password.toCharArray())
        assertNull(opened.secrets.pluginKeys)
        val s = ConfigBackup.import(env, ConfigBackup.read(opened.plain))
        val r = EncryptedBackup.restore(env, opened.secrets, replace = false, webHere = null)
        assertRestored(env, s)
        assertEquals(2, r.signIns)
        assertEquals("refresh-of-the-test", env.tokens.get("spotify")!!.refreshToken)
        assertEquals("anna", env.tokens.get("subsonic")!!.extra["user"])
    }

    @Test fun aSetUpWrittenNowHasTheFieldsOf246AndOneMore() {
        assertFalse(PluginsSwitch.shown)
        val env = ContractEnv().apply { store.update { state } }
        // Even where a plugin was once installed, by a version that had them on.
        Providers.pluginSources = { error("asked for the plugins while they are off") }
        val now = ConfigBackup.export(env, "test", history = true)
        // One more since 2.6.0: which matches the engine found by itself. 2.4.6 reads past a field it does not know.
        assertEquals(json.parseToJsonElement(file("setup-2.4.6.trackhop")).jsonObject.keys + "autoMatches", json.parseToJsonElement(now).jsonObject.keys)
        val opened = EncryptedBackup.unwrap(EncryptedBackup.wrap(now, EncryptedBackup.collect(env), password.toCharArray()), password.toCharArray())
        assertNull(opened.secrets.pluginKeys)
        assertFalse(json.encodeToString(EncryptedBackup.Secrets.serializer(), opened.secrets).contains("plugin", ignoreCase = true))
    }

    /** The state of 2.4.5 as 2.4.6 left it: nothing to move a second time. */
    @Test fun theStateOf246IsAlreadyInOrder() = assertEquals(state, ServerKeys.normalized(state))
}
