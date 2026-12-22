@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package java.io

import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import platform.posix.stat

internal actual fun modifiedMs(path: String): Long = memScoped {
    alloc<stat>().let { if (stat(path, it.ptr) == 0) it.st_mtimespec.run { tv_sec * 1000L + tv_nsec / 1_000_000L } else 0L }
}
