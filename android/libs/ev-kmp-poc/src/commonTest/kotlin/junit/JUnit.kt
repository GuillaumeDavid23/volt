// JUnit 4 names used by the tests of libs/ev, on top of kotlin.test.
@file:Suppress("PackageDirectoryMismatch")

package org.junit

typealias Test = kotlin.test.Test
typealias Before = kotlin.test.BeforeTest
typealias After = kotlin.test.AfterTest
typealias Ignore = kotlin.test.Ignore

object Assume {
    /** Unlike JUnit, a missing file fails: every native run has the whole repository. */
    fun assumeTrue(message: String, condition: Boolean) = kotlin.test.assertTrue(condition, message)

    fun assumeTrue(condition: Boolean) = kotlin.test.assertTrue(condition)
}

object Assert {
    fun assertThrows(expected: TestClass, block: () -> Unit) {
        val thrown = runCatching(block).exceptionOrNull() ?: kotlin.test.fail("Nothing thrown")
        kotlin.test.assertTrue(expected.type.isInstance(thrown), "$thrown")
    }

    fun assertEquals(expected: Any?, actual: Any?) = kotlin.test.assertEquals(expected, actual)

    fun assertEquals(expected: Long, actual: Long) = kotlin.test.assertEquals(expected, actual)

    fun assertEquals(message: String?, expected: Any?, actual: Any?) =
        kotlin.test.assertEquals(expected, actual, message)

    fun assertEquals(message: String?, expected: Long, actual: Long) =
        kotlin.test.assertEquals(expected, actual, message)

    fun assertEquals(expected: Double, actual: Double, delta: Double) = assertEquals(null, expected, actual, delta)

    fun assertEquals(message: String?, expected: Double, actual: Double, delta: Double) {
        if (expected.compareTo(actual) == 0) return
        if (!(kotlin.math.abs(expected - actual) <= delta)) kotlin.test.fail("${message.orEmpty()} expected $expected, got $actual (+/- $delta)")
    }

    fun assertEquals(expected: Float, actual: Float, delta: Float) = assertEquals(null, expected, actual, delta)

    fun assertEquals(message: String?, expected: Float, actual: Float, delta: Float) =
        assertEquals(message, expected.toDouble(), actual.toDouble(), delta.toDouble())

    fun assertNotEquals(unexpected: Double, actual: Double, delta: Double) =
        kotlin.test.assertTrue(kotlin.math.abs(unexpected - actual) > delta, "$actual")

    fun assertNotEquals(unexpected: Any?, actual: Any?) = kotlin.test.assertNotEquals(unexpected, actual)

    fun assertNotEquals(message: String?, unexpected: Any?, actual: Any?) =
        kotlin.test.assertNotEquals(unexpected, actual, message)

    fun assertTrue(condition: Boolean) = kotlin.test.assertTrue(condition)

    fun assertTrue(message: String?, condition: Boolean) = kotlin.test.assertTrue(condition, message)

    fun assertFalse(condition: Boolean) = kotlin.test.assertFalse(condition)

    fun assertFalse(message: String?, condition: Boolean) = kotlin.test.assertFalse(condition, message)

    fun assertNull(actual: Any?) = kotlin.test.assertNull(actual)

    fun assertNull(message: String?, actual: Any?) = kotlin.test.assertNull(actual, message)

    fun assertNotNull(actual: Any?) {
        kotlin.test.assertNotNull(actual)
    }

    fun assertNotNull(message: String?, actual: Any?) {
        kotlin.test.assertNotNull(actual, message)
    }

    fun assertSame(expected: Any?, actual: Any?) = kotlin.test.assertSame(expected, actual)

    fun assertArrayEquals(expected: ByteArray?, actual: ByteArray?) = kotlin.test.assertContentEquals(expected, actual)

    fun assertArrayEquals(expected: IntArray?, actual: IntArray?) = kotlin.test.assertContentEquals(expected, actual)

    fun assertArrayEquals(expected: DoubleArray, actual: DoubleArray, delta: Double) {
        kotlin.test.assertEquals(expected.size, actual.size)
        expected.indices.forEach { assertEquals("[$it]", expected[it], actual[it], delta) }
    }

    fun fail(message: String? = null): Nothing = kotlin.test.fail(message)
}
