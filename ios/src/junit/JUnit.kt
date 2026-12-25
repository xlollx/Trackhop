// The names of JUnit 4 the engine's tests import, on kotlin.test: the tests stay as they are.
package org.junit

import kotlinx.cinterop.toKString

typealias Test = kotlin.test.Test
typealias Before = kotlin.test.BeforeTest
typealias After = kotlin.test.AfterTest

object Assert {
    /** An Int and a Long that say the same number are the same for Java's assertEquals(long, long). */
    private fun wide(x: Any?, other: Any?): Any? = if (x is Int && other is Long) x.toLong() else x
    fun assertEquals(expected: Any?, actual: Any?) = kotlin.test.assertEquals(wide(expected, actual), wide(actual, expected))
    fun assertEquals(message: String?, expected: Any?, actual: Any?) = kotlin.test.assertEquals(wide(expected, actual), wide(actual, expected), message)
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
    fun assertEquals(expected: Float, actual: Float, delta: Float) = kotlin.test.assertEquals(expected, actual, delta)
    fun assertEquals(message: String?, expected: Float, actual: Float, delta: Float) = kotlin.test.assertEquals(expected, actual, delta, message)
    fun assertNotEquals(unexpected: Double, actual: Double, delta: Double) = kotlin.test.assertTrue(kotlin.math.abs(unexpected - actual) > delta, "$actual")
    fun assertSame(message: String?, expected: Any?, actual: Any?) = kotlin.test.assertSame(expected, actual, message)
    fun assertSame(expected: Any?, actual: Any?) = kotlin.test.assertSame(expected, actual)
    fun assertNotSame(unexpected: Any?, actual: Any?) = kotlin.test.assertNotSame(unexpected, actual)
    fun assertNotEquals(message: String?, unexpected: Any?, actual: Any?) = kotlin.test.assertNotEquals(unexpected, actual, message)
    fun assertArrayEquals(expected: ByteArray?, actual: ByteArray?) = kotlin.test.assertContentEquals(expected, actual)
    fun assertArrayEquals(message: String?, expected: ByteArray?, actual: ByteArray?) = kotlin.test.assertContentEquals(expected, actual, message)
    fun assertArrayEquals(expected: IntArray?, actual: IntArray?) = kotlin.test.assertContentEquals(expected, actual)
    fun <T> assertArrayEquals(expected: Array<T>?, actual: Array<T>?) = kotlin.test.assertContentEquals(expected, actual)
    @Suppress("UNCHECKED_CAST") fun <T : Throwable> assertThrows(kind: com.xlollx.songport.ios.JvmClass<T>, body: () -> Unit): T {
        val e = runCatching(body).exceptionOrNull() ?: kotlin.test.fail("nothing was thrown, not a ${kind.name}")
        if (!kind.isInstance(e)) kotlin.test.fail("not a ${kind.name}: $e")
        return e as T
    }
    fun <T : Throwable> assertThrows(message: String?, kind: com.xlollx.songport.ios.JvmClass<T>, body: () -> Unit): T = try { assertThrows(kind, body) } catch (e: AssertionError) { kotlin.test.fail("$message: ${e.message}") }
    fun fail(message: String? = null): Nothing = kotlin.test.fail(message)
}

// A program in the simulator starts from nowhere: the tests read files from android/core, where Gradle runs them.
@Suppress("unused") @OptIn(kotlin.experimental.ExperimentalNativeApi::class, kotlin.ExperimentalStdlibApi::class, kotlinx.cinterop.ExperimentalForeignApi::class) @kotlin.native.EagerInitialization
private val here = platform.posix.getenv("TRACKHOP_HERE")?.let { platform.posix.chdir(it.toKString()) }

// As android/core/build.gradle does for these tests: no lookups in the public catalogues.
@Suppress("unused") @OptIn(kotlin.experimental.ExperimentalNativeApi::class, kotlin.ExperimentalStdlibApi::class) @kotlin.native.EagerInitialization
private val catalogueLookupsOff = java.lang.System.setProperty("trackhop.catalogLookups", "off")

/** Android's way to say "not here": there is none in kotlin.test, so such a test says it and ends in a failure that can be told from the others. */
class NotHere(message: String?) : RuntimeException(message)
object Assume {
    fun assumeTrue(yes: Boolean) { if (!yes) throw NotHere("assumption") }
    fun assumeTrue(message: String?, yes: Boolean) { if (!yes) throw NotHere(message) }
    fun assumeFalse(yes: Boolean) = assumeTrue(!yes)
}
@Target(AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.FUNCTION) annotation class Rule
