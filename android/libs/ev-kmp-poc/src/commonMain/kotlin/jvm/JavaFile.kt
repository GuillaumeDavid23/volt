// java.io.File over POSIX, for the native targets.
@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER")
@file:OptIn(ExperimentalForeignApi::class)

package java.io

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.FILE
import platform.posix.PATH_MAX
import platform.posix.S_IFDIR
import platform.posix.S_IFMT
import platform.posix.S_IFREG
import platform.posix.closedir
import platform.posix.fclose
import platform.posix.ferror
import platform.posix.fflush
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fwrite
import platform.posix.getcwd
import platform.posix.mkdir
import platform.posix.opendir
import platform.posix.readdir
import platform.posix.remove
import platform.posix.rename
import platform.posix.stat
import platform.posix.timeval
import platform.posix.utimes

/** The name of this field of stat differs between Linux and Apple. */
internal expect fun modifiedMs(path: String): Long

class File(path: String) : Comparable<File> {
    constructor(parent: File?, child: String) : this(if (parent == null) child else "${parent.path}/$child")

    constructor(parent: String, child: String) : this("$parent/$child")

    val path: String = path.replace(Regex("/+"), "/").let { if (it.length > 1) it.removeSuffix("/") else it }
    val name: String get() = path.substringAfterLast('/')
    val nameWithoutExtension: String get() = name.substringBeforeLast('.')
    val extension: String get() = name.substringAfterLast('.', "")
    val parentFile: File?
        get() = when (val slash = path.lastIndexOf('/')) {
            -1 -> null
            0 -> if (path.length > 1) File("/") else null
            else -> File(path.substring(0, slash))
        }
    val absolutePath: String get() = if (path.startsWith("/")) path else "${workingDirectory()}/$path"
    val absoluteFile: File get() = File(absolutePath)
    val isFile: Boolean get() = mode() == S_IFREG.toInt()
    val isDirectory: Boolean get() = mode() == S_IFDIR.toInt()

    fun exists(): Boolean = mode() != null

    fun length(): Long = memScoped { alloc<stat>().let { if (stat(path, it.ptr) == 0) it.st_size.convert() else 0L } }

    fun lastModified(): Long = modifiedMs(path)

    fun setLastModified(ms: Long): Boolean = memScoped {
        val times = allocArray<timeval>(2)
        for (i in 0..1) {
            times[i].tv_sec = (ms / 1000).convert()
            times[i].tv_usec = (ms % 1000 * 1000).convert()
        }
        utimes(path, times) == 0
    }

    private fun mode(): Int? = memScoped {
        alloc<stat>().let { if (stat(path, it.ptr) == 0) it.st_mode.toInt() and S_IFMT.toInt() else null }
    }

    fun mkdir(): Boolean = mkdir(path, 0x1C0.convert()) == 0 // rwx for the owner only

    fun mkdirs(): Boolean {
        if (exists()) return false
        parentFile?.mkdirs()
        return mkdir()
    }

    /** Overwrites [other], atomically, like rename(2) and Android. */
    fun renameTo(other: File): Boolean = rename(path, other.path) == 0

    fun delete(): Boolean = remove(path) == 0

    fun deleteRecursively(): Boolean {
        listFiles()?.forEach { it.deleteRecursively() }
        return delete() || !exists()
    }

    fun list(): Array<String>? = listFiles()?.map { it.name }?.toTypedArray()

    fun resolve(child: String) = File(this, child)

    fun listFiles(): Array<File>? {
        val dir = opendir(path) ?: return null
        val files = ArrayList<File>()
        while (true) {
            val name = (readdir(dir) ?: break).pointed.d_name.toKString()
            if (name != "." && name != "..") files += File(this, name)
        }
        closedir(dir)
        return files.toTypedArray()
    }

    fun listFiles(filter: (File) -> Boolean): Array<File>? = listFiles()?.filter(filter)?.toTypedArray()

    fun inputStream() = FileInputStream(this)

    fun outputStream() = FileOutputStream(this)

    fun bufferedReader(charset: Charsets = Charsets.UTF_8) = inputStream().bufferedReader(charset)

    fun bufferedWriter(charset: Charsets = Charsets.UTF_8) = outputStream().bufferedWriter(charset)

    fun readBytes(): ByteArray = inputStream().use { it.readBytes() }

    fun readText(charset: Charsets = Charsets.UTF_8): String = readBytes().decodeToString()

    fun readLines(): List<String> = bufferedReader().readLines()

    fun <T> useLines(block: (Sequence<String>) -> T): T = bufferedReader().useLines(block)

    fun forEachLine(action: (String) -> Unit) = bufferedReader().forEachLine(action)

    fun writeBytes(bytes: ByteArray) = outputStream().use { it.write(bytes) }

    fun writeText(text: String, charset: Charsets = Charsets.UTF_8) = writeBytes(text.encodeToByteArray())

    fun appendText(text: String) = FileOutputStream(this, append = true).use { it.write(text.encodeToByteArray()) }

    override fun compareTo(other: File) = path.compareTo(other.path)

    override fun equals(other: Any?) = other is File && path == other.path

    override fun hashCode() = path.hashCode()

    override fun toString() = path

    private fun workingDirectory(): String =
        ByteArray(PATH_MAX).usePinned { getcwd(it.addressOf(0), PATH_MAX.convert())?.toKString() }.orEmpty()
}

private fun open(file: File, mode: String): CPointer<FILE> =
    (if (file.isDirectory) null else fopen(file.path, mode)) ?: throw FileNotFoundException(file.path)

class FileInputStream(private val file: File) : InputStream() {
    private var handle: CPointer<FILE>? = open(file, "rb")

    override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val from = handle ?: throw IOException("Stream closed")
        val n: Int = b.usePinned { fread(it.addressOf(off), 1.convert(), len.convert(), from) }.convert()
        if (n == 0 && ferror(from) != 0) throw IOException("Read error: $file")
        return if (n == 0) -1 else n
    }

    override fun close() {
        handle?.let { fclose(it) }
        handle = null
    }
}

class FileOutputStream(private val file: File, append: Boolean = false) : OutputStream() {
    private var handle: CPointer<FILE>? = open(file, if (append) "ab" else "wb")

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len == 0) return
        val to = handle ?: throw IOException("Stream closed")
        val n: Int = b.usePinned { fwrite(it.addressOf(off), 1.convert(), len.convert(), to) }.convert()
        if (n != len) throw IOException("Write error: $file")
    }

    override fun flush() {
        if (handle?.let { fflush(it) } ?: 0 != 0) throw IOException("Write error: $file")
    }

    // The last bytes reach the disk here: a full disk must not pass for a saved file.
    override fun close() {
        val open = handle ?: return
        handle = null
        if (fclose(open) != 0) throw IOException("Write error: $file")
    }
}
