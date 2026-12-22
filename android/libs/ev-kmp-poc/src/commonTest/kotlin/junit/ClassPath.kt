// javaClass.getResource(...).readText(), as the tests of libs/ev write it, on the resources compiled in the test.
@file:Suppress("PackageDirectoryMismatch", "UnusedReceiverParameter")

package kotlin

import testresources.testResources

class TestResource(private val text: String) {
    fun readText() = text
}

class TestClass {
    val classLoader: TestClass? get() = this

    fun getResource(name: String): TestResource? = testResources[name.removePrefix("/")]?.let(::TestResource)
}

val Any.javaClass: TestClass get() = TestClass()
