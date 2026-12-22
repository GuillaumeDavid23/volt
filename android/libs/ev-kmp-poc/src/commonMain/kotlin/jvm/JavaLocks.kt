@file:Suppress("PackageDirectoryMismatch", "unused")

package java.util.concurrent.locks

/** The OBD2 loop is single-threaded on iOS (CoreBluetooth callbacks): this only counts holds. */
class ReentrantLock {
    private var holds = 0
    val isHeldByCurrentThread: Boolean get() = holds > 0

    fun lock() {
        holds++
    }

    fun tryLock(): Boolean {
        holds++
        return true
    }

    fun unlock() {
        check(holds > 0) { "Not locked" }
        holds--
    }
}
