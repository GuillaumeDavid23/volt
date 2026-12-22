// Collections of java.util.concurrent named by the shared files. Not synchronised: on iOS each object stays on one
// thread (docs/volt/KMP.md).
@file:Suppress("PackageDirectoryMismatch", "unused")

package java.util.concurrent

/** Iterates on a copy, so a listener may remove itself while it is called. */
class CopyOnWriteArrayList<E> : AbstractMutableList<E>() {
    private var items: List<E> = emptyList()
    override val size: Int get() = items.size

    override fun get(index: Int): E = items[index]

    override fun iterator(): MutableIterator<E> = items.toMutableList().iterator()

    override fun add(index: Int, element: E) {
        items = items.toMutableList().apply { add(index, element) }
    }

    override fun removeAt(index: Int): E = items[index].also { items = items.toMutableList().apply { removeAt(index) } }

    override fun set(index: Int, element: E): E =
        items[index].also { items = items.toMutableList().apply { set(index, element) } }
}

class ConcurrentHashMap<K, V>(private val map: MutableMap<K, V> = HashMap()) : MutableMap<K, V> by map {
    fun putIfAbsent(key: K, value: V): V? = map[key] ?: run {
        map[key] = value
        null
    }
}

