// The few java.util classes that the shared files of libs/ev use, for the native targets.
@file:Suppress("PackageDirectoryMismatch", "unused")

package java.util

class Locale(val language: String, val country: String = "") {
    override fun toString() = if (country.isEmpty()) language else "${language}_$country"

    override fun equals(other: Any?) = other is Locale && other.language == language && other.country == country

    override fun hashCode() = 31 * language.hashCode() + country.hashCode()

    companion object {
        val ROOT = Locale("")
        val ENGLISH = Locale("en")
        val US = Locale("en", "US")
        val UK = Locale("en", "GB")
        val FRENCH = Locale("fr")
        val FRANCE = Locale("fr", "FR")
        val GERMANY = Locale("de", "DE")

        private var default = ROOT

        fun getDefault(): Locale = default

        fun setDefault(locale: Locale) {
            default = locale
        }
    }
}

/** Binary heap with the sift order of the JDK, so equal priorities leave the queue in the same order as on Android. */
class PriorityQueue<E>(private val comparator: Comparator<in E>) {
    private val heap = ArrayList<E>()
    val size: Int get() = heap.size

    fun isEmpty() = heap.isEmpty()

    fun isNotEmpty() = heap.isNotEmpty()

    fun peek(): E? = heap.firstOrNull()

    fun add(e: E): Boolean {
        heap.add(e)
        var k = heap.lastIndex
        while (k > 0) {
            val parent = (k - 1) ushr 1
            if (comparator.compare(e, heap[parent]) >= 0) break
            heap[k] = heap[parent]
            k = parent
        }
        heap[k] = e
        return true
    }

    operator fun plusAssign(e: E) {
        add(e)
    }

    /** Fails when empty, where the JDK returns null: the callers check first. */
    fun poll(): E {
        if (heap.isEmpty()) throw NoSuchElementException("Empty queue")
        val top = heap[0]
        val last = heap.removeAt(heap.lastIndex)
        val n = heap.size
        if (n > 0) {
            var k = 0
            while (k < n ushr 1) {
                var child = 2 * k + 1
                if (child + 1 < n && comparator.compare(heap[child], heap[child + 1]) > 0) child++
                if (comparator.compare(last, heap[child]) <= 0) break
                heap[k] = heap[child]
                k = child
            }
            heap[k] = last
        }
        return top
    }
}

typealias ArrayDeque<E> = kotlin.collections.ArrayDeque<E>

class Date(val time: Long)

/** Only UTC, which needs no time zone data. */
class TimeZone private constructor() {
    companion object {
        private val UTC = TimeZone()

        fun getTimeZone(id: String): TimeZone {
            require(id == "UTC") { "Unsupported time zone $id" }
            return UTC
        }
    }
}
