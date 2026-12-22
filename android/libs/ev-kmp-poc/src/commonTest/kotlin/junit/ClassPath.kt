// The resources of libs/ev by their path in the repository, and the working directory that the tests expect.
@file:Suppress("PackageDirectoryMismatch", "UnusedReceiverParameter")
@file:OptIn(ExperimentalForeignApi::class, ExperimentalStdlibApi::class)

package kotlin

import java.io.File
import java.io.InputStream
import kotlin.native.EagerInitialization
import kotlin.reflect.KClass
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import platform.posix.chdir
import platform.posix.getenv

class TestResource(private val file: File) {
    fun readText() = file.readText()

    fun toURI() = file.path
}

data class TestClass(val type: KClass<*>) {
    val classLoader: TestClass? get() = this

    private fun file(name: String) = File("src/test/resources/${name.removePrefix("/")}").takeIf { it.exists() }

    fun getResource(name: String): TestResource? = file(name)?.let(::TestResource)

    fun getResourceAsStream(name: String): InputStream? = file(name)?.inputStream()
}

val Any.javaClass: TestClass get() = TestClass(this::class)

val KClass<*>.java: TestClass get() = TestClass(this)

/** libs/ev, like the Android tests. A simulator does not start in the directory of the build. */
@Suppress("unused", "DEPRECATION")
@EagerInitialization
private val inLibsEv = checkNotNull(getenv("VOLT_TEST_DIR")) { "VOLT_TEST_DIR" }.toKString().also {
    check(chdir(it) == 0) { "No test files in $it" }
}
