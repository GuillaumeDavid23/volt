// The JUnit 4 rules used by the shared tests.
@file:Suppress("PackageDirectoryMismatch")

package org.junit.rules

import java.io.File
import java.nio.file.Files

class TemporaryFolder {
    val root: File by lazy { Files.createTempDirectory("volt").toFile() }

    fun newFolder(): File = Files.createTempDirectory("volt").toFile()

    fun newFolder(name: String): File = File(root, name).also { check(it.mkdirs()) { "Cannot create $it" } }
}
