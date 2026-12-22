// Exceptions and files of java.io named by the shared files, for the native targets.
@file:Suppress("PackageDirectoryMismatch", "unused")

package java.io

open class IOException(message: String? = null, cause: Throwable? = null) : Exception(message, cause)

class FileNotFoundException(message: String? = null) : IOException(message)

/** iOS stores through Swift: the shared code only parses and formats the text. */
class File(@Suppress("UNUSED_PARAMETER") parent: File?, val name: String) {
    val parentFile: File? = parent
    val isFile: Boolean get() = unsupported()

    fun readText(): String = unsupported()

    fun writeText(@Suppress("UNUSED_PARAMETER") text: String): Unit = unsupported()

    fun renameTo(@Suppress("UNUSED_PARAMETER") other: File): Boolean = unsupported()

    fun delete(): Boolean = unsupported()

    private fun unsupported(): Nothing = throw UnsupportedOperationException("File access belongs to the iOS app: $name")
}
