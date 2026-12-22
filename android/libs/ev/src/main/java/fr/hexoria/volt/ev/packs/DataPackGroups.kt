package fr.hexoria.volt.ev.packs

/** Splits an update into [DataPackTransaction]s: a core with the layers that require it, any other pack alone. */
object DataPackGroups {
    fun of(entries: List<DataPackEntry>): List<List<DataPackEntry>> {
        val ids = entries.map { it.id }.toSet()
        val layers = entries.filter { e -> e.requires.any { it in ids } }
        return entries.filter { it !in layers }.map { core -> listOf(core) + layers.filter { core.id in it.requires } }
    }
}
