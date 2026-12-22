// java.nio.file.Files.createTempDirectory, for the native tests.
@file:Suppress("PackageDirectoryMismatch")

package java.nio.file

import java.io.File
import kotlin.random.Random

class Path(private val file: File) {
    fun toFile() = file

    fun resolve(child: String) = Path(File(file, child))
}

object Files {
    fun createTempDirectory(prefix: String) = Path(File("/tmp/$prefix${Random.nextLong().toULong()}").apply { mkdirs() })
}
