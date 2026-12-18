package fr.hexoria.volt.ev.places

/** Reads Home or Work from where the phone stores them. Must be cheap and safe on the main thread. */
fun interface PlaceShortcutSource {
    fun get(kind: ShortcutKind): PlaceShortcut?
}

/**
 * Home and Work for screens that cannot depend on the phone UI (Android Auto, later CarPlay).
 * The app sets [source] at start; until then every place reads as not set.
 */
object PlaceShortcutProvider {
    @Volatile
    @JvmStatic
    var source: PlaceShortcutSource? = null

    /** Null when not set or unreadable: a broken store never blocks the car screen. */
    @JvmStatic
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    fun get(kind: ShortcutKind): PlaceShortcut? = try {
        source?.get(kind)
    } catch (e: RuntimeException) {
        null
    }
}

/** Tiles of the Android Auto map screen. */
enum class CarHomeTile { HOME, WORK, SEARCH, CATEGORIES, BOOKMARKS, SETTINGS }

/**
 * Which tiles the car map screen shows, in display order, within the host's grid limit.
 *
 * Home and Work come first so one tap starts route planning. A place not set yet keeps a tile only while there is
 * room (it tells the driver to set it on the phone). When the host allows fewer tiles, the least useful go first:
 * places not set, then categories, then bookmarks, then set places. Search and settings always stay.
 */
object CarHomeGrid {
    private val DISPLAY_ORDER = CarHomeTile.entries

    fun tiles(homeSet: Boolean, workSet: Boolean, maxItems: Int): List<CarHomeTile> {
        val dropOrder = buildList {
            if (!homeSet) add(CarHomeTile.HOME)
            if (!workSet) add(CarHomeTile.WORK)
            add(CarHomeTile.CATEGORIES)
            add(CarHomeTile.BOOKMARKS)
            if (homeSet) add(CarHomeTile.HOME)
            if (workSet) add(CarHomeTile.WORK)
        }
        val kept = DISPLAY_ORDER.toMutableList()
        for (tile in dropOrder) {
            if (kept.size <= maxItems) break
            kept.remove(tile)
        }
        return kept
    }
}
