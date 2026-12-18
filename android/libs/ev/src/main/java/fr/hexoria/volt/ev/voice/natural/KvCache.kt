package fr.hexoria.volt.ev.voice.natural

/**
 * Keys and values of one transformer, per layer, laid out `[position][head][dim]` so that the first `length`
 * positions are one contiguous slice (what the `past_k{i}`/`past_v{i}` graph inputs take). The graphs return
 * the keys and values of the new positions only; [append] stores them.
 */
class KvCache(val layers: Int, private val rowSize: Int, capacity: Int) {
    private var capacity = capacity
    private var keys = Array(layers) { FloatArray(capacity * rowSize) }
    private var values = Array(layers) { FloatArray(capacity * rowSize) }

    var length: Int = 0
        private set

    fun keys(layer: Int): FloatArray = keys[layer]

    fun values(layer: Int): FloatArray = values[layer]

    /** Appends `rows` positions to every layer; [k] and [v] hold `layers` arrays of `rows * rowSize` floats. */
    fun append(k: List<FloatArray>, v: List<FloatArray>, rows: Int) {
        require(k.size == layers && v.size == layers) { "one key and value array per layer" }
        ensureCapacity(length + rows)
        for (l in 0 until layers) {
            System.arraycopy(k[l], 0, keys[l], length * rowSize, rows * rowSize)
            System.arraycopy(v[l], 0, values[l], length * rowSize, rows * rowSize)
        }
        length += rows
    }

    /** Drops everything after [newLength] (back to the voice prompt after an utterance). */
    fun truncate(newLength: Int) {
        require(newLength in 0..length) { "cannot grow by truncation" }
        length = newLength
    }

    /** Keeps the last [window] positions only (sliding attention of the Mimi decoder). */
    fun keepLast(window: Int) {
        if (length <= window) return
        val drop = length - window
        for (l in 0 until layers) {
            System.arraycopy(keys[l], drop * rowSize, keys[l], 0, window * rowSize)
            System.arraycopy(values[l], drop * rowSize, values[l], 0, window * rowSize)
        }
        length = window
    }

    private fun ensureCapacity(needed: Int) {
        if (needed <= capacity) return
        val grown = maxOf(needed, capacity * 2)
        keys = Array(layers) { keys[it].copyOf(grown * rowSize) }
        values = Array(layers) { values[it].copyOf(grown * rowSize) }
        capacity = grown
    }
}
