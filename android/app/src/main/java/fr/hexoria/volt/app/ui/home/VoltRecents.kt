package fr.hexoria.volt.app.ui.home

import app.organicmaps.sdk.search.SearchRecents

/** Recent searches of the search history (the same list as the search screen, same privacy setting). */
internal object VoltRecents {
    fun load(max: Int): List<String> {
        SearchRecents.refresh()
        return (0 until minOf(SearchRecents.getSize(), max)).map { SearchRecents.get(it) }.filter { it.isNotBlank() }
    }

    fun clear() = SearchRecents.clear()
}
