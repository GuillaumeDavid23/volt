package fr.hexoria.volt.app.maps

import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager

/** The maps on the phone that have a newer version, the ones the figure on the menu counts. Main thread only. */
internal object VoltMapUpdates {
    fun outdated(): Set<String> {
        if ((MapManager.nativeGetUpdateInfo(null)?.filesCount ?: 0) == 0) return emptySet()
        return buildSet { collect(CountryItem.getRootId(), this) }
    }

    private fun collect(root: String, into: MutableSet<String>) {
        val items = mutableListOf<CountryItem>()
        MapManager.nativeListItems(root, 0.0, 0.0, false, true, items)
        for (item in items) {
            when {
                item.isExpandable -> collect(item.id, into)

                // UPDATABLE also covers a missing terrain layer: only a newer map counts.
                item.status == CountryItem.STATUS_UPDATABLE && !MapManager.nativeHasLatestVersion(item.id) ->
                    into += item.id
            }
        }
    }
}
