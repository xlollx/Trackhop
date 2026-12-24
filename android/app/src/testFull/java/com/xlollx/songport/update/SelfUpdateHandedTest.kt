package com.xlollx.songport.update

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Android's "Update the app?" left with Home: the screen said "Installing…" for good, with no button. */
class SelfUpdateHandedTest {
    private class NoPrefs : SharedPreferences {
        override fun edit(): SharedPreferences.Editor = throw UnsupportedOperationException()
        override fun getAll(): MutableMap<String, *> = HashMap<String, Any>()
        override fun getString(key: String, defValue: String?) = defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?) = defValues
        override fun getInt(key: String, defValue: Int) = defValue
        override fun getLong(key: String, defValue: Long) = defValue
        override fun getFloat(key: String, defValue: Float) = defValue
        override fun getBoolean(key: String, defValue: Boolean) = defValue
        override fun contains(key: String) = false
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }

    /** No install session is waiting: it expired, or Android dropped it. */
    private val ctx = object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = NoPrefs()
        override fun getApplicationContext(): Context = this
    }

    @After fun clean() { SelfUpdate.stepState.value = SelfUpdate.Step.Idle; UpdateState.installingUntil = 0 }

    @Test fun anInstallNobodyAnsweredGivesTheButtonBackAndLetsTheSyncsGo() {
        SelfUpdate.stepState.value = SelfUpdate.Step.Handed
        UpdateState.installingUntil = System.currentTimeMillis() + 60_000
        SelfUpdate.release(ctx)
        assertEquals(SelfUpdate.Step.Idle, SelfUpdate.step.value)
        assertFalse(UpdateState.installing)
    }

    @Test fun nothingElseIsTouched() {
        val working = SelfUpdate.Step.Working(SelfUpdate.Phase.DOWNLOADING)
        SelfUpdate.stepState.value = working
        UpdateState.installingUntil = System.currentTimeMillis() + 60_000
        SelfUpdate.release(ctx)
        assertEquals(working, SelfUpdate.step.value)
        assertTrue(UpdateState.installing)
    }
}
