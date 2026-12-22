// The names of JUnit 4 the engine's tests import, on kotlin.test: the tests stay as they are.
package org.junit

typealias Test = kotlin.test.Test
typealias Before = kotlin.test.BeforeTest
typealias After = kotlin.test.AfterTest

object Assert {
    fun assertEquals(expected: Any?, actual: Any?) = kotlin.test.assertEquals(expected, actual)
    fun assertEquals(message: String?, expected: Any?, actual: Any?) = kotlin.test.assertEquals(expected, actual, message)
    fun assertEquals(expected: Double, actual: Double, delta: Double) = kotlin.test.assertEquals(expected, actual, delta)
    fun assertEquals(message: String?, expected: Double, actual: Double, delta: Double) = kotlin.test.assertEquals(expected, actual, delta, message)
    fun assertNotEquals(unexpected: Any?, actual: Any?) = kotlin.test.assertNotEquals(unexpected, actual)
    fun assertTrue(condition: Boolean) = kotlin.test.assertTrue(condition)
    fun assertTrue(message: String?, condition: Boolean) = kotlin.test.assertTrue(condition, message)
    fun assertFalse(condition: Boolean) = kotlin.test.assertFalse(condition)
    fun assertFalse(message: String?, condition: Boolean) = kotlin.test.assertFalse(condition, message)
    fun assertNull(actual: Any?) = kotlin.test.assertNull(actual)
    fun assertNull(message: String?, actual: Any?) = kotlin.test.assertNull(actual, message)
    fun assertNotNull(actual: Any?) { kotlin.test.assertNotNull(actual) }
    fun assertNotNull(message: String?, actual: Any?) { kotlin.test.assertNotNull(actual, message) }
    fun assertSame(expected: Any?, actual: Any?) = kotlin.test.assertSame(expected, actual)
    fun fail(message: String? = null): Nothing = kotlin.test.fail(message)
}

// As android/core/build.gradle does for these tests: no lookups in the public catalogues.
@Suppress("unused") @OptIn(kotlin.experimental.ExperimentalNativeApi::class, kotlin.ExperimentalStdlibApi::class) @kotlin.native.EagerInitialization
private val catalogueLookupsOff = java.lang.System.setProperty("trackhop.catalogLookups", "off")
