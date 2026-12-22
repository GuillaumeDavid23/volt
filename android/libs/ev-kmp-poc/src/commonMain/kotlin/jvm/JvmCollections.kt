@file:Suppress("PackageDirectoryMismatch", "unused")

package kotlin.collections

fun <K, V> MutableMap<K, V>.putIfAbsent(key: K, value: V): V? = this[key] ?: run {
    this[key] = value
    null
}

/** Same contract as java.util.Arrays.binarySearch. */
fun DoubleArray.binarySearch(element: Double, fromIndex: Int = 0, toIndex: Int = size): Int {
    var low = fromIndex
    var high = toIndex - 1
    while (low <= high) {
        val mid = (low + high) ushr 1
        val c = this[mid].compareTo(element)
        when {
            c < 0 -> low = mid + 1
            c > 0 -> high = mid - 1
            else -> return mid
        }
    }
    return -(low + 1)
}

fun <K, V : Any> MutableMap<K, V>.merge(key: K, value: V, remap: (V, V) -> V): V {
    val merged = this[key]?.let { remap(it, value) } ?: value
    this[key] = merged
    return merged
}

/** The access-ordered form of java.util.LinkedHashMap (least recently used first). */
@Suppress("FunctionName", "UNUSED_PARAMETER")
fun <K, V : Any> LinkedHashMap(capacity: Int, loadFactor: Float, accessOrder: Boolean): MutableMap<K, V> {
    require(accessOrder) { "Use LinkedHashMap(capacity)" }
    val map = LinkedHashMap<K, V>(capacity)
    return object : MutableMap<K, V> by map {
        override fun get(key: K): V? = map.remove(key)?.also { map[key] = it }

        override fun put(key: K, value: V): V? = map.remove(key).also { map[key] = value }
    }
}
